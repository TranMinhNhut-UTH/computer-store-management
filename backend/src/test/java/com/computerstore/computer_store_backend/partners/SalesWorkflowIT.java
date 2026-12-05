package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.partners.StaffManagementIT.Session;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import static com.computerstore.computer_store_backend.partners.StaffManagementIT.expect;
import static com.computerstore.computer_store_backend.partners.StaffManagementIT.fixture;
import static org.junit.jupiter.api.Assertions.*;

/** Sales HTTP, locking and transaction coverage against disposable MySQL 8. */
class SalesWorkflowIT {
    private static final String BASE = "/api/v1/sales-orders";
    private static final String SCHEMA = ReportsOverviewIT.SCHEMA;

    @TempDir Path directory;

    @Test
    void draftConfirmationStockOutAndOwnershipUseRealMysql() throws Exception {
        try (var mysql = database()) {
            JdbcTemplate db = prepare(mysql);
            try (var app = app(mysql)) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var sales = new Session(port);
                var otherSales = new Session(port);
                var manager = new Session(port);
                var admin = new Session(port);
                var warehouse = new Session(port);
                sales.login("sales.order");
                otherSales.login("sales.other");
                manager.login("sales.manager");
                admin.login("sales.admin");
                warehouse.login("sales.warehouse");

                expect(401, new Session(port).read(BASE));
                expect(200, sales.read(BASE));
                expect(404, sales.write("POST", BASE + "/1/confirm", null));

                var created = expect(201, sales.write("POST", BASE, Map.of("notes", "walk-in")));
                String orderId = created.get("id").asString();
                assertEquals("DRAFT", created.get("status").asString());
                assertTrue(created.get("customerId").isNull());
                assertEquals("0", created.get("totalAmount").asString());
                expect(403, otherSales.read(BASE + "/" + orderId));
                expect(403, otherSales.write("PUT", BASE + "/" + orderId, Map.of("notes", "foreign")));

                var updated = expect(200, sales.write("PUT", BASE + "/" + orderId,
                        Map.of("notes", "updated walk-in")));
                assertEquals("updated walk-in", updated.get("notes").asString());
                expect(400, sales.write("POST", BASE + "/" + orderId + "/items",
                        Map.of("productId", "1", "quantity", "0")));
                expect(400, sales.write("POST", BASE + "/" + orderId + "/items",
                        Map.of("productId", "1", "quantity", "1", "unitPrice", "1")));
                expect(409, sales.write("POST", BASE + "/" + orderId + "/items",
                        Map.of("productId", "3", "quantity", "1")));
                expect(404, sales.write("POST", BASE + "/" + orderId + "/items",
                        Map.of("productId", "999", "quantity", "1")));

                var firstLine = expect(200, sales.write("POST", BASE + "/" + orderId + "/items",
                        item("1", "3")));
                assertEquals("300", firstLine.get("totalAmount").asString());
                String firstItemId = firstLine.get("items").get(0).get("id").asString();
                var secondLine = expect(200, sales.write("POST", BASE + "/" + orderId + "/items",
                        item("2", "2")));
                assertEquals("700", secondLine.get("totalAmount").asString());
                String secondItemId = secondLine.get("items").get(1).get("id").asString();
                var changedLine = expect(200, sales.write("PUT", BASE + "/" + orderId + "/items/" + firstItemId,
                        item("1", "4")));
                assertEquals("800", changedLine.get("totalAmount").asString());

                var page = expect(200, sales.read(BASE + "?status=DRAFT&page=0&size=1"));
                assertEquals(1, page.get("items").size());
                assertEquals(1, page.get("size").asInt());
                assertEquals(1, page.get("totalElements").asInt());
                var beyond = expect(200, sales.read(BASE + "?status=COMPLETED"));
                assertEquals(0, beyond.get("items").size());
                expect(400, sales.read(BASE + "?page=-1"));

                String deleteOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                var deleteLine = expect(200, sales.write("POST", BASE + "/" + deleteOrder + "/items", item("1", "1")));
                String deleteItemId = deleteLine.get("items").get(0).get("id").asString();
                var empty = expect(200, sales.write("DELETE", BASE + "/" + deleteOrder + "/items/" + deleteItemId, null));
                assertEquals(0, empty.get("items").size());
                assertEquals("0", empty.get("totalAmount").asString());
                expect(409, sales.write("POST", BASE + "/" + deleteOrder + "/confirm", null));
                assertEquals("DRAFT", status(db, deleteOrder));
                var cancelledDraft = expect(200, sales.write("POST", BASE + "/" + deleteOrder + "/cancel",
                        Map.of("reason", "customer changed mind")));
                assertEquals("CANCELLED", cancelledDraft.get("status").asString());
                assertEquals("customer changed mind", cancelledDraft.get("cancelReason").asString());
                assertEquals(0, movements(db, deleteOrder));
                expect(409, sales.write("POST", BASE + "/" + deleteOrder + "/cancel",
                        Map.of("reason", "duplicate request")));

                String shortOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                sales.write("POST", BASE + "/" + shortOrder + "/items", item("1", "2"));
                sales.write("POST", BASE + "/" + shortOrder + "/items", item("2", "9"));
                expect(409, sales.write("POST", BASE + "/" + shortOrder + "/confirm", null));
                assertEquals("DRAFT", status(db, shortOrder));
                assertEquals(List.of("1:5", "2:8"), balances(db));
                assertEquals(0, movements(db, shortOrder));

                String lockedOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                sales.write("POST", BASE + "/" + lockedOrder + "/items", item("1", "1"));
                seedOpenStocktake(db);
                expect(409, sales.write("POST", BASE + "/" + lockedOrder + "/confirm", null));
                assertEquals("DRAFT", status(db, lockedOrder));
                assertEquals(List.of("1:5", "2:8"), balances(db));
                db.update("DELETE FROM stocktake_item WHERE stocktake_id=1");
                db.update("DELETE FROM stocktake WHERE id=1");

                db.update("UPDATE product SET selling_price=150 WHERE id=1");
                db.execute("""
                        CREATE TRIGGER reject_second_sale_out BEFORE INSERT ON inventory_transaction
                        FOR EACH ROW BEGIN
                          IF NEW.product_id = 2 AND NEW.transaction_type = 'SALE_OUT' THEN
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'disposable second-line failure';
                          END IF;
                        END
                        """);
                try {
                    expect(500, sales.write("POST", BASE + "/" + orderId + "/confirm", null));
                } finally {
                    db.execute("DROP TRIGGER reject_second_sale_out");
                }
                assertEquals("DRAFT", status(db, orderId));
                assertEquals("800", total(db, orderId));
                assertEquals(List.of("1:5", "2:8"), balances(db));
                assertEquals(0, movements(db, orderId));

                var confirmed = expect(200, sales.write("POST", BASE + "/" + orderId + "/confirm", null));
                assertEquals("CONFIRMED", confirmed.get("status").asString());
                assertEquals("1000", confirmed.get("totalAmount").asString());
                assertEquals("150", confirmed.get("items").get(0).get("unitPrice").asString());
                assertEquals(List.of("1:-4:1", "2:-2:6"), db.queryForList("""
                        SELECT CONCAT(t.product_id, ':', t.quantity_delta, ':', t.quantity_after)
                        FROM inventory_transaction t JOIN sales_order_item i ON i.id=t.sales_order_item_id
                        WHERE i.order_id=? ORDER BY t.product_id
                        """, String.class, orderId));
                expect(409, sales.write("POST", BASE + "/" + orderId + "/confirm", null));
                assertEquals("CONFIRMED", status(db, orderId));
                assertEquals(List.of("1:1", "2:6"), balances(db));
                assertEquals(2, movements(db, orderId));
                var cancelledConfirmed = expect(200, sales.write("POST", BASE + "/" + orderId + "/cancel",
                        Map.of("reason", "zero refund cancellation")));
                assertEquals("CANCELLED", cancelledConfirmed.get("status").asString());
                assertEquals("zero refund cancellation", cancelledConfirmed.get("cancelReason").asString());
                assertEquals(List.of("1:5", "2:8"), balances(db));
                assertEquals(2, movements(db, orderId));
                assertEquals(2, reversals(db, orderId));
                expect(409, sales.write("POST", BASE + "/" + orderId + "/cancel",
                        Map.of("reason", "duplicate cancellation")));
                assertEquals(List.of("1:5", "2:8"), balances(db));
                assertEquals(2, movements(db, orderId));
                assertEquals(2, reversals(db, orderId));
                expect(409, sales.write("PUT", BASE + "/" + orderId, Map.of("notes", "no longer editable")));
                expect(409, sales.write("DELETE", BASE + "/" + orderId + "/items/" + secondItemId, null));

                String handoverOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                sales.write("POST", BASE + "/" + handoverOrder + "/items", item("1", "1"));
                expect(200, sales.write("POST", BASE + "/" + handoverOrder + "/confirm", null));
                expect(403, otherSales.write("POST", BASE + "/" + handoverOrder + "/complete", null));
                expect(403, otherSales.write("POST", BASE + "/" + handoverOrder + "/cancel",
                        Map.of("reason", "foreign order")));
                assertEquals("CONFIRMED", expect(200, manager.read(BASE + "/" + handoverOrder))
                        .get("status").asString());
                var managerOrders = expect(200, manager.read(BASE + "?page=0&size=100"));
                assertTrue(java.util.stream.StreamSupport.stream(managerOrders.get("items").spliterator(), false)
                        .anyMatch(item -> handoverOrder.equals(item.get("id").asString())));
                var completed = expect(200, manager.write("POST", BASE + "/" + handoverOrder + "/complete", null));
                assertEquals("COMPLETED", completed.get("status").asString());
                assertEquals("sales.manager", completed.get("completedBy").asString());
                assertFalse(completed.get("completedAt").isNull());
                expect(409, manager.write("POST", BASE + "/" + handoverOrder + "/complete", null));
                expect(409, manager.write("POST", BASE + "/" + handoverOrder + "/cancel",
                        Map.of("reason", "already handed over")));
                assertEquals("COMPLETED", status(db, handoverOrder));
                assertEquals(1, movements(db, handoverOrder));

                String managerCancelOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                expect(403, otherSales.write("POST", BASE + "/" + managerCancelOrder + "/cancel",
                        Map.of("reason", "foreign draft")));
                var managerCancelledDraft = expect(200, manager.write("POST",
                        BASE + "/" + managerCancelOrder + "/cancel", Map.of("reason", "manager exception")));
                assertEquals("CANCELLED", managerCancelledDraft.get("status").asString());
                assertEquals("sales.manager", managerCancelledDraft.get("cancelledBy").asString());
                expect(403, admin.write("POST", BASE + "/" + managerCancelOrder + "/cancel",
                        Map.of("reason", "unauthorized")));
                expect(403, warehouse.write("POST", BASE + "/" + managerCancelOrder + "/cancel",
                        Map.of("reason", "unauthorized")));

                String paidOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                sales.write("POST", BASE + "/" + paidOrder + "/items", item("1", "1"));
                sales.write("POST", BASE + "/" + paidOrder + "/items", item("2", "1"));
                var paidOrderConfirmed = expect(200, sales.write("POST", BASE + "/" + paidOrder + "/confirm", null));
                assertEquals("350", paidOrderConfirmed.get("totalAmount").asString());
                seedPayment(db, paidOrder, "350");

                expect(403, sales.write("POST", BASE + "/" + paidOrder + "/cancel",
                        Map.of("reason", "refund permission not granted")));
                assertEquals("CONFIRMED", status(db, paidOrder));
                assertEquals(0, refunds(db, paidOrder));
                assertEquals(List.of("1:3", "2:7"), balances(db));
                assertEquals(0, reversals(db, paidOrder));

                grantSalesRefund(db);
                db.execute("""
                        CREATE TRIGGER reject_second_sale_cancel BEFORE INSERT ON inventory_transaction
                        FOR EACH ROW BEGIN
                          IF NEW.product_id = 2 AND NEW.transaction_type = 'SALE_CANCEL_IN' THEN
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'disposable reversal failure';
                          END IF;
                        END
                        """);
                try {
                    expect(500, sales.write("POST", BASE + "/" + paidOrder + "/cancel",
                            Map.of("reason", "rollback fixture")));
                } finally {
                    db.execute("DROP TRIGGER reject_second_sale_cancel");
                }
                assertEquals("CONFIRMED", status(db, paidOrder));
                assertEquals(0, refunds(db, paidOrder));
                assertEquals(List.of("1:3", "2:7"), balances(db));
                assertEquals(0, reversals(db, paidOrder));

                var cancelledPaidOrder = expect(200, sales.write("POST", BASE + "/" + paidOrder + "/cancel",
                        Map.of("reason", "customer refund")));
                assertEquals("CANCELLED", cancelledPaidOrder.get("status").asString());
                assertEquals(1, refunds(db, paidOrder));
                assertEquals("350", refundTotal(db, paidOrder));
                assertEquals(List.of("1:4", "2:8"), balances(db));
                assertEquals(2, reversals(db, paidOrder));
                expect(409, sales.write("POST", BASE + "/" + paidOrder + "/cancel",
                        Map.of("reason", "duplicate paid cancellation")));
                assertEquals(1, refunds(db, paidOrder));
                assertEquals(2, reversals(db, paidOrder));

                String raceOrder = expect(201, sales.write("POST", BASE, Map.of())).get("id").asString();
                sales.write("POST", BASE + "/" + raceOrder + "/items", item("1", "1"));
                expect(200, sales.write("POST", BASE + "/" + raceOrder + "/confirm", null));
                seedPayment(db, raceOrder, "150");
                var firstSession = new Session(port);
                var secondSession = new Session(port);
                firstSession.login("sales.order");
                secondSession.login("sales.order");
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try (var pool = Executors.newFixedThreadPool(2)) {
                    var first = pool.submit(() -> cancelAtSameTime(firstSession, raceOrder, ready, start));
                    var second = pool.submit(() -> cancelAtSameTime(secondSession, raceOrder, ready, start));
                    assertTrue(ready.await(10, TimeUnit.SECONDS));
                    start.countDown();
                    assertEquals(List.of(200, 409), List.of(first.get(20, TimeUnit.SECONDS),
                            second.get(20, TimeUnit.SECONDS)).stream().sorted().toList());
                }
                assertEquals("CANCELLED", status(db, raceOrder));
                assertEquals(1, refunds(db, raceOrder));
                assertEquals("150", refundTotal(db, raceOrder));
                assertEquals(1, reversals(db, raceOrder));
                assertEquals(List.of("1:4", "2:8"), balances(db));
            }
        }
    }

    private DisposableMysql database() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the installed Windows MySQL 8 server");
        return DisposableMysql.start(Path.of(home), directory);
    }

    private JdbcTemplate prepare(DisposableMysql mysql) throws Exception {
        JdbcTemplate db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
        db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
        fixture(db, "sales.order", "SALES_STAFF");
        fixture(db, "sales.other", "SALES_STAFF");
        fixture(db, "sales.manager", "MANAGER");
        fixture(db, "sales.admin", "ADMIN");
        fixture(db, "sales.warehouse", "WAREHOUSE_STAFF");
        for (String code : List.of("SALE_READ", "SALE_CREATE", "SALE_UPDATE", "SALE_CONFIRM", "SALE_COMPLETE",
                "SALE_CANCEL")) {
            db.update("INSERT INTO permission (code,name,created_at,updated_at) VALUES (?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",
                    code, code);
            db.update("INSERT INTO role_permission (role_id,permission_id,created_at) "
                    + "SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p "
                    + "WHERE r.code='SALES_STAFF' AND p.code=?", code);
        }
        for (String code : List.of("SALE_COMPLETE", "SALE_CANCEL")) {
            db.update("INSERT INTO role_permission (role_id,permission_id,created_at) "
                    + "SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p "
                    + "WHERE r.code='MANAGER' AND p.code=?", code);
        }
        db.update("INSERT INTO role_permission (role_id,permission_id,created_at) "
                + "SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p "
                + "WHERE r.code='MANAGER' AND p.code='SALE_READ'");
        db.update("INSERT INTO permission (code,name,created_at,updated_at) "
                + "VALUES ('REFUND_CREATE','REFUND_CREATE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO category (id,code,name,is_active,created_at,updated_at) "
                + "VALUES (1,'SALES_FIXTURE','Sales fixture',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO product (id,sku,name,category_id,selling_price,min_stock_level,is_active,created_at,updated_at) VALUES "
                + "(1,'SALE-SKU-1','First product',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(2,'SALE-SKU-2','Second product',1,200,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(3,'SALE-INACTIVE','Inactive product',1,300,0,FALSE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO inventory (product_id,quantity_on_hand,created_at,updated_at) VALUES "
                + "(1,5,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),(2,8,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(3,0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        return db;
    }

    private static org.springframework.context.ConfigurableApplicationContext app(DisposableMysql mysql) {
        var source = mysql.dataSource(SCHEMA);
        return SpringApplication.run(ComputerStoreBackendApplication.class,
                "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN");
    }

    private static Map<String, String> item(String productId, String quantity) {
        return Map.of("productId", productId, "quantity", quantity);
    }

    private static void seedOpenStocktake(JdbcTemplate db) {
        long actorId = db.queryForObject("SELECT id FROM app_user WHERE username='sales.order'", Long.class);
        db.update("INSERT INTO stocktake (id,stocktake_no,status,performed_by,started_at,created_at,updated_at) "
                + "VALUES (1,'ST-SALES-LOCK','IN_PROGRESS',?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", actorId);
        db.update("INSERT INTO stocktake_item (id,stocktake_id,product_id,system_quantity,snapshot_at,created_at,updated_at) "
                + "VALUES (1,1,1,5,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
    }

    private static String status(JdbcTemplate db, String id) {
        return db.queryForObject("SELECT status FROM sales_order WHERE id=?", String.class, id);
    }

    private static String total(JdbcTemplate db, String id) {
        return db.queryForObject("SELECT CAST(total_amount AS CHAR) FROM sales_order WHERE id=?", String.class, id);
    }

    private static List<String> balances(JdbcTemplate db) {
        return db.queryForList("SELECT CONCAT(product_id, ':', quantity_on_hand) FROM inventory WHERE product_id IN (1,2) ORDER BY product_id",
                String.class);
    }

    private static long movements(JdbcTemplate db, String id) {
        return db.queryForObject("SELECT COUNT(*) FROM inventory_transaction t "
                + "JOIN sales_order_item i ON i.id=t.sales_order_item_id WHERE i.order_id=?", Long.class, id);
    }

    private static long reversals(JdbcTemplate db, String id) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM inventory_transaction reversal
                JOIN inventory_transaction original ON original.id=reversal.reversal_of_transaction_id
                JOIN sales_order_item item ON item.id=original.sales_order_item_id
                WHERE item.order_id=?
                """, Long.class, id);
    }

    private static void seedPayment(JdbcTemplate db, String orderId, String amount) {
        long actorId = db.queryForObject("SELECT id FROM app_user WHERE username='sales.order'", Long.class);
        db.update("""
                INSERT INTO payment (payment_no,order_id,amount,method,status,paid_at,recorded_by,created_at,updated_at)
                VALUES (?, ?, ?, 'CASH', 'RECORDED', UTC_TIMESTAMP(6), ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """, "SALE-IT-PAY-" + orderId, Long.valueOf(orderId), amount, actorId);
    }

    private static void grantSalesRefund(JdbcTemplate db) {
        db.update("""
                INSERT INTO role_permission(role_id,permission_id,created_at)
                SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p
                WHERE r.code='SALES_STAFF' AND p.code='REFUND_CREATE'
                """);
    }

    private static int cancelAtSameTime(Session session, String orderId, CountDownLatch ready,
            CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Concurrent cancellation did not start.");
        return session.write("POST", BASE + "/" + orderId + "/cancel",
                Map.of("reason", "concurrent cancellation")).statusCode();
    }

    private static long refunds(JdbcTemplate db, String orderId) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM payment_refund refund
                JOIN payment payment ON payment.id=refund.payment_id
                WHERE payment.order_id=? AND refund.return_id IS NULL
                """, Long.class, Long.valueOf(orderId));
    }

    private static String refundTotal(JdbcTemplate db, String orderId) {
        return db.queryForObject("""
                SELECT CAST(SUM(refund.amount) AS CHAR) FROM payment_refund refund
                JOIN payment payment ON payment.id=refund.payment_id
                WHERE payment.order_id=? AND refund.return_id IS NULL
                """, String.class, Long.valueOf(orderId));
    }
}
