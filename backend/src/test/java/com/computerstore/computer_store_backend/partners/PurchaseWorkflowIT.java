package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.partners.StaffManagementIT.Session;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import tools.jackson.databind.JsonNode;

import static com.computerstore.computer_store_backend.partners.StaffManagementIT.expect;
import static com.computerstore.computer_store_backend.partners.StaffManagementIT.fixture;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.*;

/** Purchase HTTP + MySQL transaction coverage using only a disposable local MySQL instance. */
class PurchaseWorkflowIT {
    private static final String BASE = "/api/v1/purchases";
    private static final String SCHEMA = ReportsOverviewIT.SCHEMA;
    @TempDir Path directory;

    @Test
    void draftValidationConfirmStockInAndCancelUseRealMysql() throws Exception {
        try (var mysql = database()) {
            var db = prepare(mysql);
            try (var app = app(mysql)) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var manager = new Session(port);
                var warehouse = new Session(port);
                manager.login("manager.purchase");
                warehouse.login("warehouse.purchase");

                expect(200, manager.read(BASE));
                expect(403, manager.write("POST", BASE, create("1", null)));
                expect(409, warehouse.write("POST", BASE, create("2", null)));
                expect(404, warehouse.write("POST", BASE, create("999", null)));

                var first = expect(201, warehouse.write("POST", BASE, create("1", " initial ")));
                String purchaseId = first.get("id").asString();
                var managerDetail = expect(200, manager.read(BASE + "/" + purchaseId));
                assertEquals("DRAFT", managerDetail.get("status").asString());
                assertEquals(0, managerDetail.get("allowedActions").size());
                expect(403, manager.write("POST", BASE + "/" + purchaseId + "/confirm", null));
                assertEquals("DRAFT", first.get("status").asString());
                assertEquals("initial", first.get("notes").asString());
                assertEquals("0", first.get("totalAmount").asString());

                var edited = expect(200, warehouse.write("PUT", BASE + "/" + purchaseId,
                        create("1", " corrected notes ")));
                assertEquals("corrected notes", edited.get("notes").asString());
                assertEquals("DRAFT", edited.get("status").asString());

                expect(400, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("1", "0", "10")));
                expect(400, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("1", "1", "1.5")));
                expect(400, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("1", "1", "10000000000000000000")));
                expect(409, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("3", "1", "10")));
                expect(404, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("999", "1", "10")));

                var afterFirst = expect(200, warehouse.write("POST", BASE + "/" + purchaseId + "/items",
                        item("1", "3", "100")));
                assertEquals("300", afterFirst.get("totalAmount").asString());
                var afterSecond = expect(200, warehouse.write("POST", BASE + "/" + purchaseId + "/items",
                        item("2", "2", "150")));
                assertEquals("600", afterSecond.get("totalAmount").asString());
                expect(409, warehouse.write("POST", BASE + "/" + purchaseId + "/items", item("1", "1", "10")));
                String firstLineId = afterSecond.get("items").get(0).get("id").asString();
                var lineUpdated = expect(200, warehouse.write("PUT", BASE + "/" + purchaseId + "/items/" + firstLineId,
                        item("1", "4", "100")));
                assertEquals("700", lineUpdated.get("totalAmount").asString());

                String emptyId = expect(201, warehouse.write("POST", BASE, create("1", null)))
                        .get("id").asString();
                expect(409, warehouse.write("POST", BASE + "/" + emptyId + "/confirm", null));
                assertEquals("DRAFT", status(db, emptyId));

                String cancelledId = expect(201, warehouse.write("POST", BASE, create("1", null)))
                        .get("id").asString();
                var cancelledItem = expect(200, warehouse.write("POST", BASE + "/" + cancelledId + "/items",
                        item("1", "2", "20"))).get("items").get(0).get("id").asString();
                warehouse.write("DELETE", BASE + "/" + cancelledId + "/items/" + cancelledItem, null);
                expect(200, warehouse.write("POST", BASE + "/" + cancelledId + "/cancel", Map.of("reason", "duplicate")));
                assertEquals("CANCELLED", status(db, cancelledId));
                assertEquals("5", quantity(db, 1));
                assertEquals("8", quantity(db, 2));
                assertEquals(0, count(db, "SELECT COUNT(*) FROM inventory_transaction"));

                var confirmed = expect(200, warehouse.write("POST", BASE + "/" + purchaseId + "/confirm", null));
                assertEquals("CONFIRMED", confirmed.get("status").asString());
                assertEquals("warehouse.purchase", confirmed.get("confirmedBy").asString());
                assertEquals("9", quantity(db, 1));
                assertEquals("10", quantity(db, 2));
                assertEquals(List.of("1:4:9", "2:2:10"), db.queryForList("""
                        SELECT CONCAT(pi.product_id, ':', t.quantity_delta, ':', t.quantity_after)
                        FROM inventory_transaction t JOIN purchase_item pi ON pi.id=t.purchase_item_id
                        WHERE pi.purchase_id=? AND t.transaction_type='PURCHASE_IN' ORDER BY pi.product_id
                        """, String.class, purchaseId));
                assertEquals(2, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction t JOIN purchase_item pi "
                        + "ON pi.id=t.purchase_item_id WHERE pi.purchase_id=? AND t.created_at=t.occurred_at",
                        Integer.class, purchaseId));
                expect(409, warehouse.write("PUT", BASE + "/" + purchaseId, create("1", "not editable")));
                expect(409, warehouse.write("POST", BASE + "/" + purchaseId + "/confirm", null));

                assertEquals("9", quantity(db, 1));
                assertEquals("10", quantity(db, 2));
                expect(409, warehouse.write("PUT", BASE + "/" + cancelledId, create("1", "not editable")));
                expect(409, warehouse.write("POST", BASE + "/" + cancelledId + "/confirm", null));
                assertEquals(2, count(db, "SELECT COUNT(*) FROM inventory_transaction"));
            }
        }
    }

    @Test
    void failedSecondStockInRollsBackPurchaseEveryBalanceAndLedgerRow() throws Exception {
        try (var mysql = database()) {
            var db = prepare(mysql);
            try (var app = app(mysql)) {
                var manager = new Session(((WebServerApplicationContext) app).getWebServer().getPort());
                manager.login("manager.purchase");
                var warehouse = new Session(((WebServerApplicationContext) app).getWebServer().getPort());
                warehouse.login("warehouse.purchase");
                String id = expect(201, warehouse.write("POST", BASE, create("1", "rollback fixture")))
                        .get("id").asString();
                warehouse.write("POST", BASE + "/" + id + "/items", item("1", "4", "20"));
                warehouse.write("POST", BASE + "/" + id + "/items", item("2", "6", "30"));

                List<String> beforeBalances = balances(db);
                long beforeLedger = count(db, "SELECT COUNT(*) FROM inventory_transaction");
                db.execute("CREATE TABLE purchase_failure_marker (first_balance BIGINT NOT NULL, first_ledger_count BIGINT NOT NULL) ENGINE=MyISAM");
                db.execute("""
                        CREATE TRIGGER reject_second_stockin BEFORE INSERT ON inventory_transaction
                        FOR EACH ROW BEGIN
                          IF NEW.product_id = 2 AND NEW.transaction_type = 'PURCHASE_IN' THEN
                            INSERT INTO purchase_failure_marker (first_balance, first_ledger_count)
                            SELECT i.quantity_on_hand, (SELECT COUNT(*) FROM inventory_transaction t
                              JOIN purchase_item pi ON pi.id=t.purchase_item_id
                              WHERE pi.purchase_id=(SELECT purchase_id FROM purchase_item WHERE id=NEW.purchase_item_id)
                                AND pi.product_id=1)
                            FROM inventory i WHERE i.product_id=1;
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'disposable second-line failure';
                          END IF;
                        END
                        """);
                try {
                    expect(500, warehouse.write("POST", BASE + "/" + id + "/confirm", null));
                } finally {
                    db.execute("DROP TRIGGER reject_second_stockin");
                }
                assertAll("Confirm failure must reach the second-line trigger and roll back the whole transaction",
                        () -> assertEquals(List.of("9:1"), db.queryForList(
                                "SELECT CONCAT(first_balance, ':', first_ledger_count) FROM purchase_failure_marker", String.class),
                                "The second-line trigger must observe the first line's flushed balance and ledger writes."),
                        () -> assertEquals("DRAFT", status(db, id)),
                        () -> assertEquals(beforeBalances, balances(db)),
                        () -> assertEquals(beforeLedger, count(db, "SELECT COUNT(*) FROM inventory_transaction")),
                        () -> assertEquals(0, count(db, "SELECT COUNT(*) FROM inventory_transaction t JOIN purchase_item pi "
                                + "ON pi.id=t.purchase_item_id WHERE pi.purchase_id=" + Long.parseLong(id))));
            }
        }
    }

    @Test
    void concurrentConfirmAppliesStockInExactlyOnce() throws Exception {
        try (var mysql = database()) {
            var db = prepare(mysql);
            try (var app = app(mysql)) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var first = new Session(port);
                var second = new Session(port);
                first.login("warehouse.purchase");
                second.login("warehouse.purchase");
                String id = expect(201, first.write("POST", BASE, create("1", "concurrency fixture")))
                        .get("id").asString();
                first.write("POST", BASE + "/" + id + "/items", item("1", "7", "40"));

                var firstRequest = first.request("POST", BASE + "/" + id + "/confirm", null, first.csrf());
                var secondRequest = second.request("POST", BASE + "/" + id + "/confirm", null, second.csrf());
                var a = first.sendAsync(firstRequest);
                var b = second.sendAsync(secondRequest);
                CompletableFuture.allOf(a, b).get(20, TimeUnit.SECONDS);
                var responses = List.of(a.join(), b.join());
                assertEquals(List.of(200, 409), responses.stream().map(response -> response.statusCode()).sorted().toList());
                var loser = responses.stream().filter(response -> response.statusCode() == 409).findFirst().orElseThrow();
                assertEquals("BUSINESS_CONFLICT", tools.jackson.databind.json.JsonMapper.builder().build()
                        .readTree(loser.body()).get("code").asString());
                assertEquals("CONFIRMED", status(db, id));
                assertEquals("12", quantity(db, 1));
                assertEquals(1, count(db, "SELECT COUNT(*) FROM inventory_transaction t JOIN purchase_item pi "
                        + "ON pi.id=t.purchase_item_id WHERE pi.purchase_id=" + Long.parseLong(id)));
            }
        }
    }

    private DisposableMysql database() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the installed Windows MySQL 8 server");
        return DisposableMysql.start(Path.of(home), directory);
    }

    private JdbcTemplate prepare(DisposableMysql mysql) throws Exception {
        var server = new JdbcTemplate(mysql.dataSource(""));
        mysql.verifyTarget(server);
        server.execute("CREATE DATABASE " + SCHEMA);
        var source = mysql.dataSource(SCHEMA);
        String ddl = new ClassPathResource("db/migration/V1__create_initial_schema.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String anchor = "  last_login_at DATETIME(6) NULL,";
        assertTrue(ddl.contains(anchor));
        ddl = ddl.replace(anchor, "  session_version BIGINT NOT NULL DEFAULT 0,\n" + anchor);
        try (var connection = source.getConnection()) {
            assertEquals(SCHEMA, connection.getCatalog());
            ScriptUtils.executeSqlScript(connection, new ByteArrayResource(ddl.getBytes(StandardCharsets.UTF_8)));
        }
        var db = new JdbcTemplate(source);
        fixture(db, "manager.purchase", "MANAGER");
        fixture(db, "warehouse.purchase", "WAREHOUSE_STAFF");
        for (String code : List.of("PURCHASE_READ", "PURCHASE_CREATE", "PURCHASE_UPDATE", "PURCHASE_CONFIRM", "PURCHASE_CANCEL")) {
            db.update("INSERT INTO permission (code,name,created_at,updated_at) VALUES (?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))", code, code);
            db.update("INSERT INTO role_permission (role_id,permission_id,created_at) "
                    + "SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p ON p.code=? "
                    + "WHERE (p.code='PURCHASE_READ' AND r.code IN ('MANAGER','WAREHOUSE_STAFF')) "
                    + "OR (p.code<>'PURCHASE_READ' AND r.code='WAREHOUSE_STAFF')", code);
        }
        db.update("INSERT INTO category (id,code,name,is_active,created_at,updated_at) "
                + "VALUES (1,'FIXTURE','Purchase fixture',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO supplier (id,code,name,is_active,created_at,updated_at) VALUES "
                + "(1,'ACTIVE','Active supplier',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(2,'INACTIVE','Inactive supplier',FALSE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("INSERT INTO product (id,sku,name,category_id,selling_price,min_stock_level,is_active,created_at,updated_at) VALUES "
                + "(1,'SKU-1','First product',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(2,'SKU-2','Second product',1,200,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),"
                + "(3,'SKU-INACTIVE','Inactive product',1,300,0,FALSE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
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
                "--csm.staff-management.enabled=true", "--server.address=127.0.0.1", "--server.port=0",
                "--logging.level.root=WARN");
    }

    private static Map<String, Object> create(String supplierId, String notes) {
        return notes == null ? Map.of("supplierId", supplierId) : Map.of("supplierId", supplierId, "notes", notes);
    }

    private static Map<String, Object> item(String productId, String quantity, String unitCost) {
        return Map.of("productId", productId, "quantity", quantity, "unitCost", unitCost);
    }

    private static String status(JdbcTemplate db, String purchaseId) {
        return db.queryForObject("SELECT status FROM purchase WHERE id=?", String.class, purchaseId);
    }

    private static String quantity(JdbcTemplate db, int productId) {
        return db.queryForObject("SELECT CAST(quantity_on_hand AS CHAR) FROM inventory WHERE product_id=?", String.class, productId);
    }

    private static List<String> balances(JdbcTemplate db) {
        return db.queryForList("SELECT CONCAT(product_id, ':', quantity_on_hand) FROM inventory ORDER BY product_id", String.class);
    }

    private static long count(JdbcTemplate db, String query) { return db.queryForObject(query, Long.class); }
}
