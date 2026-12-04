package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.partners.StaffManagementIT.Session;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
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
                sales.login("sales.order");
                otherSales.login("sales.other");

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
                expect(403, sales.write("POST", BASE + "/" + orderId + "/cancel",
                        Map.of("reason", "permission is pending")));
                assertEquals("CONFIRMED", status(db, orderId));
                assertEquals(List.of("1:1", "2:6"), balances(db));
                assertEquals(2, movements(db, orderId));
                expect(409, sales.write("PUT", BASE + "/" + orderId, Map.of("notes", "no longer editable")));
                expect(409, sales.write("DELETE", BASE + "/" + orderId + "/items/" + secondItemId, null));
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
        for (String code : List.of("SALE_READ", "SALE_CREATE", "SALE_UPDATE", "SALE_CONFIRM", "SALE_CANCEL")) {
            db.update("INSERT INTO permission (code,name,created_at,updated_at) VALUES (?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",
                    code, code);
            db.update("INSERT INTO role_permission (role_id,permission_id,created_at) "
                    + "SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p "
                    + "WHERE r.code='SALES_STAFF' AND p.code=?", code);
        }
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
}
