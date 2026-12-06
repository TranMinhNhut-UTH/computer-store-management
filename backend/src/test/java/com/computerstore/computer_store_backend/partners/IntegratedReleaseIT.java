package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import static com.computerstore.computer_store_backend.partners.StaffManagementIT.expect;
import static org.junit.jupiter.api.Assertions.*;

/** All sales, payments and returns are produced through HTTP writers, never fixture SQL. */
class IntegratedReleaseIT {
    @TempDir Path directory;
    private static final String SALES = "/api/v1/sales-orders";

    @Test void reconcilesRealWritersAcrossVietnamMidnightAndRollsBackRefundAndInventoryTogether() throws Exception {
        try (var mysql = SupplierPermissionRolloutIT.DisposableMysql.start(
                Path.of(System.getProperty("csm.mysql.home")), directory)) {
            var db = prepare(mysql);
            try (var app = new SpringApplication(ComputerStoreBackendApplication.class, TestClock.class).run(
                    "--spring.datasource.url=" + mysql.dataSource(ReportsOverviewIT.SCHEMA).getURL(),
                    "--spring.datasource.username=root", "--spring.datasource.password=",
                    "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--csm.payment.enabled=true", "--csm.revenue-reports.enabled=true",
                    "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var clock = app.getBean(MutableClock.class);
                var sales = login(port, "sales");
                var manager = login(port, "manager");
                var warehouse = login(port, "warehouse");
                var other = login(port, "other");
                var admin = login(port, "admin");
                expect(401, new StaffManagementIT.Session(port).read(SALES));
                expect(403, admin.read(SALES));
                expect(403, warehouse.read(SALES));
                String purchase = expect(201, warehouse.write("POST", "/api/v1/purchases", Map.of("supplierId", "1"))).get("id").asString();
                for (String product : List.of("1", "2")) expect(200, warehouse.write("POST", "/api/v1/purchases/" + purchase + "/items",
                        Map.of("productId", product, "quantity", "50", "unitCost", "50")));
                expect(200, warehouse.write("POST", "/api/v1/purchases/" + purchase + "/confirm", null));

                JsonNode order = order(sales, "2", "1");
                String id = order.get("id").asString();
                expect(403, other.read(SALES + "/" + id));
                expect(403, other.read(SALES + "/" + id + "/payments"));
                UUID key = UUID.randomUUID();
                expect(201, pay(sales, id, "100", key));
                expect(200, pay(sales, id, "100", key));
                expect(409, pay(sales, id, "101", key));
                expect(200, manager.write("POST", SALES + "/" + id + "/complete", null));
                assertEquals("300", expect(200, manager.read(SALES + "/" + id + "/payments")).get("outstandingAmount").asString());
                assertEquals(LocalDateTime.parse("2026-12-01T16:59:59"),
                        db.queryForObject("SELECT completed_at FROM sales_order WHERE id=?", LocalDateTime.class, id));
                summary(manager, "2026-12-01", "400", "0", "400", "3", "0", "3");

                clock.now = Instant.parse("2026-12-01T17:00:00Z");
                sales = login(port, "sales"); manager = login(port, "manager"); other = login(port, "other");
                expect(201, pay(manager, id, "150", UUID.randomUUID()));
                expect(201, pay(manager, id, "150", UUID.randomUUID()));
                assertEquals("0", expect(200, manager.read(SALES + "/" + id + "/payments")).get("outstandingAmount").asString());
                String path = SALES + "/" + id + "/returns";
                String returned = expect(201, sales.write("POST", path, Map.of("reason", "Two lines, one restocked"))).get("id").asString();
                for (int i = 0; i < 2; i++) expect(200, sales.write("POST", path + "/" + returned + "/items",
                        Map.of("salesOrderItemId", order.get("items").get(i).get("id").asString(),
                                "quantity", "1", "restockQuantity", i == 0 ? "0" : "1")));
                expect(403, sales.write("POST", path + "/" + returned + "/confirm", null));
                expect(403, other.read(path + "/" + returned));
                var balances = db.queryForList("SELECT * FROM inventory ORDER BY id");
                var ledger = db.queryForList("SELECT * FROM inventory_transaction ORDER BY id");
                var returnBefore = db.queryForList("SELECT * FROM sales_return WHERE id=?", returned);
                db.execute("""
                        CREATE TRIGGER integrated_return_failure BEFORE INSERT ON inventory_transaction FOR EACH ROW
                        BEGIN IF NEW.transaction_type='RETURN_IN' AND EXISTS(SELECT 1 FROM payment_refund)
                        THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Controlled rollback after refund writes'; END IF; END
                        """);
                try { expect(500, manager.write("POST", path + "/" + returned + "/confirm", null)); }
                finally { db.execute("DROP TRIGGER integrated_return_failure"); }
                assertEquals(returnBefore, db.queryForList("SELECT * FROM sales_return WHERE id=?", returned));
                assertEquals(balances, db.queryForList("SELECT * FROM inventory ORDER BY id"));
                assertEquals(ledger, db.queryForList("SELECT * FROM inventory_transaction ORDER BY id"));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM payment_refund", Long.class));

                var manager2 = login(port, "manager");
                String confirm = path + "/" + returned + "/confirm";
                var a = manager.sendAsync(manager.request("POST", confirm, null, manager.csrf()));
                var b = manager2.sendAsync(manager2.request("POST", confirm, null, manager2.csrf()));
                assertEquals(List.of(200, 409), List.of(a.get(15, TimeUnit.SECONDS).statusCode(), b.get(15, TimeUnit.SECONDS).statusCode()).stream().sorted().toList());
                assertEquals(3L, db.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE return_id=?", Long.class, returned));
                assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE transaction_type='RETURN_IN'", Long.class));
                expect(409, manager.write("POST", confirm, null));

                String unpaidCancel = order(sales, "1", null).get("id").asString();
                expect(200, manager.write("POST", SALES + "/" + unpaidCancel + "/cancel", Map.of("reason", "No money collected")));
                String paidCancel = order(sales, "2", null).get("id").asString();
                expect(201, pay(sales, paidCancel, "50", UUID.randomUUID()));
                expect(201, pay(sales, paidCancel, "50", UUID.randomUUID()));
                expect(200, manager.write("POST", SALES + "/" + paidCancel + "/cancel", Map.of("reason", "Refund collected money")));
                expect(409, manager.write("POST", SALES + "/" + paidCancel + "/cancel", Map.of("reason", "Duplicate")));
                summary(manager, "2026-12-02", "0", "300", "-300", "0", "2", "-2");
                assertEquals("400", scalar(db, "SELECT CAST(SUM(amount) AS CHAR) FROM payment_refund"));

                clock.now = Instant.parse("2026-12-02T17:00:00Z");
                manager = login(port, "manager");
                String ownReturn = expect(201, manager.write("POST", path, Map.of("reason", "Manager self-created return"))).get("id").asString();
                expect(200, manager.write("POST", path + "/" + ownReturn + "/items", Map.of(
                        "salesOrderItemId", order.get("items").get(0).get("id").asString(), "quantity", "1", "restockQuantity", "0")));
                expect(200, manager.write("POST", path + "/" + ownReturn + "/confirm", null));
                assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM sales_return WHERE id=? AND confirmed_by=created_by AND confirmed_at IS NOT NULL", Long.class, ownReturn));
                summary(manager, "2026-12-03", "0", "100", "-100", "0", "1", "-1");
                var all = expect(200, manager.read("/api/v1/reports/revenue?fromDate=2026-12-01&toDate=2026-12-03"));
                assertEquals("0", all.get("summary").get("netRevenue").asString());
                assertEquals("0", all.get("summary").get("netQuantity").asString());
                assertEquals("400", scalar(db, "SELECT CAST(SUM(total_amount) AS CHAR) FROM sales_order WHERE status='COMPLETED'"));
                assertEquals("500", scalar(db, "SELECT CAST(SUM(amount) AS CHAR) FROM payment_refund"));
                assertEquals("500", scalar(db, "SELECT CAST(SUM(amount) AS CHAR) FROM payment WHERE status='RECORDED'"));
                assertEquals("400", scalar(db, "SELECT CAST(SUM(ri.quantity*ri.unit_refund_amount) AS CHAR) FROM sales_return_item ri JOIN sales_return r ON r.id=ri.return_id WHERE r.status='CONFIRMED'"));
                assertEquals("1", scalar(db, "SELECT CAST(SUM(restock_quantity) AS CHAR) FROM sales_return_item"));
                for (String[] cash : new String[][]{{"2026-11-30 17:00:00","2026-12-01 17:00:00","100","0"},
                        {"2026-12-01 17:00:00","2026-12-02 17:00:00","400","400"},
                        {"2026-12-02 17:00:00","2026-12-03 17:00:00","0","100"}}) {
                    assertEquals(cash[2], db.queryForObject("SELECT CAST(COALESCE(SUM(amount),0) AS CHAR) FROM payment WHERE paid_at>=? AND paid_at<?",String.class,cash[0],cash[1]));
                    assertEquals(cash[3], db.queryForObject("SELECT CAST(COALESCE(SUM(amount),0) AS CHAR) FROM payment_refund WHERE refunded_at>=? AND refunded_at<?",String.class,cash[0],cash[1]));
                }
                assertEquals(List.of(48L,50L), db.queryForList("SELECT quantity_on_hand FROM inventory ORDER BY product_id", Long.class));
                var inventory = expect(200, manager.read("/api/v1/reports/inventory?filter=ALL"));
                assertEquals(2, inventory.get("items").size());
                assertEquals("98", inventory.get("summary").get("totalQuantity").asString());

                // P07 on another real document: immediately before cutoff accepted, at cutoff denied.
                clock.now = Instant.parse("2026-12-03T01:00:00Z");
                sales = login(port, "sales"); manager = login(port, "manager");
                var windowOrder = order(sales, "1", null);
                String windowId = windowOrder.get("id").asString();
                expect(201, pay(sales, windowId, "100", UUID.randomUUID()));
                expect(200, sales.write("POST", SALES + "/" + windowId + "/complete", null));
                clock.now = Instant.parse("2026-12-09T16:59:59Z");
                sales = login(port, "sales");
                String windowPath = SALES + "/" + windowId + "/returns";
                String windowReturn = expect(201, sales.write("POST", windowPath, Map.of("reason", "P07 boundary"))).get("id").asString();
                expect(200, sales.write("POST", windowPath + "/" + windowReturn + "/items", Map.of(
                        "salesOrderItemId", windowOrder.get("items").get(0).get("id").asString(), "quantity", "1", "restockQuantity", "1")));
                clock.now = Instant.parse("2026-12-09T17:00:00Z");
                manager = login(port, "manager");
                expect(409, manager.write("POST", windowPath + "/" + windowReturn + "/confirm", null));
                assertEquals("DRAFT", db.queryForObject("SELECT status FROM sales_return WHERE id=?", String.class, windowReturn));
            }
        }
    }

    private static JsonNode order(StaffManagementIT.Session sales, String first, String second) throws Exception {
        String id = expect(201, sales.write("POST", SALES, Map.of())).get("id").asString();
        expect(200, sales.write("POST", SALES + "/" + id + "/items", Map.of("productId", "1", "quantity", first)));
        if (second != null) expect(200, sales.write("POST", SALES + "/" + id + "/items", Map.of("productId", "2", "quantity", second)));
        return expect(200, sales.write("POST", SALES + "/" + id + "/confirm", null));
    }
    private static StaffManagementIT.Session login(int port, String role) throws Exception {
        var session = new StaffManagementIT.Session(port); session.login("integrated." + role); return session;
    }
    private static java.net.http.HttpResponse<String> pay(StaffManagementIT.Session session, String id, String amount, UUID key) throws Exception {
        var request = java.net.http.HttpRequest.newBuilder(session.request("POST", SALES + "/" + id + "/payments",
                Map.of("amount", amount, "method", "CASH"), session.csrf()), (name,value) -> true)
                .header("Idempotency-Key", key.toString()).build();
        return session.client.send(request, java.net.http.HttpResponse.BodyHandlers.ofString());
    }
    private static String scalar(JdbcTemplate db, String sql) { return db.queryForObject(sql, String.class); }
    private static void summary(StaffManagementIT.Session manager, String date, String... expected) throws Exception {
        var summary = expect(200, manager.read("/api/v1/reports/revenue?fromDate=" + date + "&toDate=" + date)).get("summary");
        String[] fields = {"grossRevenue","returnValue","netRevenue","quantitySold","quantityReturned","netQuantity"};
        for(int i=0;i<fields.length;i++) assertEquals(expected[i],summary.get(fields[i]).asString(), date+":"+fields[i]);
    }
    private static JdbcTemplate prepare(SupplierPermissionRolloutIT.DisposableMysql mysql) throws Exception {
        var db = ReportsOverviewIT.initialize(mysql);
        Flyway.configure().dataSource(db.getDataSource()).locations("classpath:db/migration", "classpath:operations/session/v1",
                "classpath:operations/release/v1", "classpath:operations/salespolicy/v1").load().migrate();
        for (String role : List.of("sales:SALES_STAFF", "other:SALES_STAFF", "manager:MANAGER", "warehouse:WAREHOUSE_STAFF", "admin:ADMIN")) {
            var parts=role.split(":"); StaffManagementIT.fixture(db,"integrated."+parts[0],parts[1]);
        }
        for(String row : List.of("SALES_STAFF:SALE_CREATE SALE_UPDATE SALE_CONFIRM RETURN_READ", "MANAGER:RETURN_READ PRODUCT_READ CATEGORY_READ SUPPLIER_READ CUSTOMER_READ",
                "WAREHOUSE_STAFF:PURCHASE_READ PURCHASE_CREATE PURCHASE_UPDATE PURCHASE_CONFIRM PURCHASE_CANCEL")) {
            String[] parts=row.split(":");
            for(String code:parts[1].split(" ")) {
                db.update("INSERT INTO permission(code,name,created_at,updated_at) SELECT ?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) WHERE NOT EXISTS(SELECT 1 FROM permission WHERE code=?)", code,code,code);
                db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code=? AND p.code=?",parts[0],code);
            }
        }
        db.update("INSERT INTO category(id,code,name,created_at,updated_at) VALUES(1,'INTEGRATED','Reference',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO supplier(id,code,name,created_at,updated_at) VALUES(1,'INTEGRATED','Reference',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        for(int id=1;id<=2;id++) {
            db.update("INSERT INTO product(id,sku,name,category_id,selling_price,created_at,updated_at) VALUES(?,?,'Reference',1,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id,"INTEGRATED-"+id,id*100);
            db.update("INSERT INTO inventory(product_id,quantity_on_hand,created_at,updated_at) VALUES(?,0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id);
        }
        return db;
    }
    @TestConfiguration(proxyBeanMethods = false) static class TestClock {
        @Bean @Primary MutableClock acceptanceClock() { return new MutableClock(); }
    }
    static class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-01T16:59:59Z");
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return Clock.fixed(now,zone); }
        public Instant instant() { return now; }
    }
}
