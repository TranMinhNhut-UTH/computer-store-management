package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;

import static com.computerstore.computer_store_backend.partners.StaffManagementIT.expect;
import static org.junit.jupiter.api.Assertions.*;

class RevenueReportIT {
    private static final String PATH = "/api/v1/reports/revenue";
    private static final String A = "2026-12-01";
    private static final String B = "2026-12-02";
    private static final String C = "2026-12-03";
    @TempDir Path directory;

    @Test void reconcilesRevenueAndQuantitiesSeparatelyFromCashOnDisposableMysql() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the Windows MySQL 8 installation");
        try (var mysql = DisposableMysql.start(Path.of(home), directory)) {
            var db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
            db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
            seed(db);
            var source = mysql.dataSource(ReportsOverviewIT.SCHEMA);
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--csm.revenue-reports.enabled=true", "--server.address=127.0.0.1", "--server.port=0",
                    "--logging.level.root=WARN")) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var manager = new StaffManagementIT.Session(port);
                var staff = new StaffManagementIT.Session(port);
                expect(401, new StaffManagementIT.Session(port).read(period(A)));
                manager.login("report.manager");
                staff.login("report.staff");
                db.update("DELETE FROM role_permission WHERE permission_id=2 AND role_id IN (SELECT id FROM app_role WHERE code='MANAGER')");
                expect(403, manager.read(period(A)));
                assertEquals(Set.of("REPORT_REVENUE_READ"), revenueCapabilities(manager));
                db.update("INSERT INTO role_permission (role_id,permission_id,created_at) SELECT id,2,UTC_TIMESTAMP(6) FROM app_role WHERE code='MANAGER'");
                assertEquals(Set.of("REPORT_REVENUE_READ", "REPORT_SALES_READ"), revenueCapabilities(manager));
                expect(403, staff.read(period(A)));
                assertTrue(revenueCapabilities(staff).isEmpty());
                expect(400, manager.read(PATH + "?fromDate=" + B + "&toDate=" + A));
                expect(400, manager.read(period(A) + "&size=101"));

                var sale = expect(200, manager.read(period(A) + "&size=1"));
                summary(sale, "9007199254741000", "0", "9007199254741000", "4", "0", "4");
                assertEquals(2, sale.get("totalElements").asInt());
                assertEquals("P1", sale.get("items").get(0).get("sku").asString());
                var page2 = expect(200, manager.read(period(A) + "&size=1&page=1"));
                assertEquals("P2", page2.get("items").get(0).get("sku").asString());
                var beyondPage = expect(200, manager.read(period(A) + "&size=1&page=5"));
                assertTrue(beyondPage.get("items").isEmpty());
                assertEquals(2, beyondPage.get("totalElements").asInt());

                var returned = expect(200, manager.read(period(B)));
                summary(returned, "0", "6004799503160670", "-6004799503160670", "0", "3", "-3");
                assertEquals("2", returned.get("items").get(0).get("quantityReturned").asString());
                assertEquals("1", returned.get("items").get(1).get("quantityReturned").asString());

                var cashOnly = expect(200, manager.read(period(C)));
                summary(cashOnly, "0", "0", "0", "0", "0", "0");
                assertTrue(cashOnly.get("items").isEmpty());
                var all = expect(200, manager.read(PATH + "?fromDate=" + A + "&toDate=" + C));
                summary(all, "9007199254741000", "6004799503160670", "3002399751580330", "4", "3", "1");

                var repository = app.getBean("revenueReportRepository");
                cash(repository, A, "9007199254741000", "0", "9007199254741000");
                cash(repository, B, "50", "0", "50");
                cash(repository, C, "0", "6004799503160720", "-6004799503160720");
                cash(repository, "2026-12-04", "0", "0", "0");
                verifyVietnamMidnightBoundaries(db, manager);
                db.update("""
                        INSERT INTO sales_return_item (return_id,sales_order_item_id,quantity,restock_quantity,
                            unit_refund_amount,created_at,updated_at)
                        VALUES (21,31,1,0,70,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                        """);
                var conflict = expect(409, manager.read(period(B)));
                assertEquals("BUSINESS_CONFLICT", conflict.get("code").asString());
                expect(409, manager.read(PATH + "?fromDate=" + A + "&toDate=" + C));
                summary(expect(200, manager.read(period(A))), "9007199254741000", "0",
                        "9007199254741000", "4", "0", "4");
            }
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var manager = new StaffManagementIT.Session(port);
                manager.login("report.manager");
                expect(403, manager.read(period(A)));
                assertTrue(revenueCapabilities(manager).isEmpty());
            }
        }
    }

    private static void verifyVietnamMidnightBoundaries(JdbcTemplate db, StaffManagementIT.Session manager)
            throws Exception {
        db.update("""
                INSERT INTO sales_order (id,order_no,status,created_by,confirmed_by,confirmed_at,
                    completed_by,completed_at,total_amount,created_at,updated_at)
                SELECT 51,'BEFORE-START','COMPLETED',created_by,confirmed_by,confirmed_at,
                    completed_by,'2026-12-09 16:59:59.999999',5,created_at,updated_at FROM sales_order WHERE id=1
                UNION ALL SELECT 52,'AT-START','COMPLETED',created_by,confirmed_by,confirmed_at,
                    completed_by,'2026-12-09 17:00:00',10,created_at,updated_at FROM sales_order WHERE id=1
                UNION ALL SELECT 53,'BEFORE-END','COMPLETED',created_by,confirmed_by,confirmed_at,
                    completed_by,'2026-12-10 16:59:59.999999',20,created_at,updated_at FROM sales_order WHERE id=1
                UNION ALL SELECT 54,'AT-END','COMPLETED',created_by,confirmed_by,confirmed_at,
                    completed_by,'2026-12-10 17:00:00',40,created_at,updated_at FROM sales_order WHERE id=1
                """);
        db.update("""
                INSERT INTO sales_order_item (order_id,product_id,sku_snapshot,product_name_snapshot,
                    quantity,unit_price,line_total,created_at,updated_at)
                SELECT o.id,i.product_id,i.sku_snapshot,i.product_name_snapshot,1,o.total_amount,o.total_amount,
                    o.created_at,o.updated_at FROM sales_order o CROSS JOIN sales_order_item i
                WHERE o.id BETWEEN 51 AND 54 AND i.id=11
                """);
        summary(expect(200, manager.read(period("2026-12-09"))), "5", "0", "5", "1", "0", "1");
        summary(expect(200, manager.read(period("2026-12-10"))), "30", "0", "30", "2", "0", "2");
        summary(expect(200, manager.read(period("2026-12-11"))), "40", "0", "40", "1", "0", "1");
    }

    private static Set<String> revenueCapabilities(StaffManagementIT.Session session) throws Exception {
        var capabilities = expect(200, session.read("/api/v1/auth/ui-capabilities")).get("permissions");
        var codes = new HashSet<String>();
        for (var capability : capabilities) {
            String code = capability.asString();
            if ("REPORT_REVENUE_READ".equals(code) || "REPORT_SALES_READ".equals(code)) codes.add(code);
        }
        return codes;
    }

    private static String period(String day) {
        return PATH + "?fromDate=" + day + "&toDate=" + day;
    }

    private static void summary(JsonNode report, String gross, String returned, String net,
            String soldQty, String returnQty, String netQty) {
        var summary = report.get("summary");
        assertEquals(gross, summary.get("grossRevenue").asString());
        assertTrue(summary.get("grossRevenue").isString());
        assertEquals(returned, summary.get("returnValue").asString());
        assertEquals(net, summary.get("netRevenue").asString());
        assertEquals(soldQty, summary.get("quantitySold").asString());
        assertEquals(returnQty, summary.get("quantityReturned").asString());
        assertEquals(netQty, summary.get("netQuantity").asString());
        assertFalse(summary.has("collected"));
    }

    private static void cash(Object repository, String day, String collected, String refunded, String net)
            throws ClassNotFoundException {
        var period = Class.forName("com.computerstore.computer_store_backend.reports.RevenuePeriod");
        Object range = ReflectionTestUtils.invokeMethod(period, "parse", day, day);
        Object totals = ReflectionTestUtils.invokeMethod(repository, "cash", range);
        for (var entry : java.util.Map.of("collected", collected, "refunded", refunded, "net", net).entrySet()) {
            BigDecimal value = ReflectionTestUtils.invokeMethod(totals, entry.getKey());
            assertEquals(entry.getValue(), value.toPlainString());
        }
    }

    private static void seed(JdbcTemplate db) {
        StaffManagementIT.fixture(db, "report.manager", "MANAGER");
        StaffManagementIT.fixture(db, "report.staff", "SALES_STAFF");
        db.update("""
                INSERT INTO permission (id,code,name,created_at,updated_at) VALUES
                  (1,'REPORT_REVENUE_READ','REPORT_REVENUE_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                  (2,'REPORT_SALES_READ','REPORT_SALES_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("""
                INSERT INTO role_permission (role_id,permission_id,created_at)
                SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p
                WHERE r.code IN ('MANAGER','SALES_STAFF')
                """);
        ReportsOverviewIT.seed(db);
        long actor = db.queryForObject("SELECT id FROM app_user WHERE username='report.manager'", Long.class);
        db.update("""
                INSERT INTO sales_order
                    (id,order_no,status,created_by,confirmed_by,confirmed_at,completed_by,completed_at,
                     cancelled_by,cancelled_at,cancel_reason,total_amount,created_at,updated_at)
                VALUES
                    (1,'SALE-A','COMPLETED',?,?,'2026-11-30 16:00:00',?,'2026-11-30 17:00:00',
                     NULL,NULL,NULL,9007199254741000,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                    (2,'DRAFT','DRAFT',?,NULL,NULL,NULL,NULL,NULL,NULL,NULL,80,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                    (3,'UNFINISHED','CONFIRMED',?,?,'2026-11-30 19:00:00',NULL,NULL,NULL,NULL,NULL,70,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                    (4,'CANCELLED','CANCELLED',?,?,'2026-12-01 17:00:00',NULL,NULL,?,'2026-12-02 17:00:00','Fixture',
                     50,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, actor,actor,actor,actor,actor,actor,actor,actor,actor);
        db.update("""
                INSERT INTO sales_order_item (id,order_id,product_id,sku_snapshot,product_name_snapshot,quantity,
                    unit_price,line_total,created_at,updated_at)
                SELECT 11,1,id,sku,name,3,3002399751580330,9007199254740990,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                  FROM product WHERE sku='P1'
                UNION ALL SELECT 12,1,id,sku,name,1,10,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM product WHERE sku='P2'
                UNION ALL SELECT 31,3,id,sku,name,1,70,70,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM product WHERE sku='P3'
                """);
        db.update("""
                INSERT INTO sales_return (id,return_no,order_id,status,reason,created_by,confirmed_by,confirmed_at,created_at,updated_at)
                VALUES (21,'RETURN-B1',1,'CONFIRMED','Fixture',?,?,'2026-12-01 17:00:00',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (22,'RETURN-B2',1,'CONFIRMED','Fixture',?,?,'2026-12-02 16:59:59.999999',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (23,'RETURN-DRAFT',1,'DRAFT','Fixture',?,NULL,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, actor,actor,actor,actor,actor);
        db.update("""
                INSERT INTO sales_return_item (return_id,sales_order_item_id,quantity,restock_quantity,
                    unit_refund_amount,created_at,updated_at)
                VALUES (21,11,1,0,3002399751580330,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (21,12,1,1,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (22,11,1,1,3002399751580330,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (23,11,1,0,3002399751580330,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("""
                INSERT INTO payment (id,payment_no,order_id,amount,method,status,paid_at,recorded_by,
                    voided_at,voided_by,void_reason,created_at,updated_at)
                VALUES (1,'PAY-A1',1,6004799503160660,'CARD','RECORDED','2026-11-30 17:00:00',?,NULL,NULL,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (2,'PAY-A2',1,3002399751580340,'CASH','RECORDED','2026-12-01 16:59:59.999999',?,NULL,NULL,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (3,'PAY-VOID',1,30,'CASH','VOIDED','2026-12-01 10:00:00',?,UTC_TIMESTAMP(6),?,'Fixture',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (4,'PAY-CANCEL',4,50,'CASH','RECORDED','2026-12-01 17:00:00',?,NULL,NULL,NULL,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, actor,actor,actor,actor,actor);
        db.update("""
                INSERT INTO payment_refund (refund_no,payment_id,return_id,amount,method,refunded_at,refunded_by,reason,created_at)
                VALUES ('RF-R1',2,21,3002399751580340,'CASH','2026-12-02 17:00:00',?,'Return',UTC_TIMESTAMP(6)),
                       ('RF-R2',1,22,3002399751580330,'CARD','2026-12-03 16:59:59.999999',?,'Return',UTC_TIMESTAMP(6)),
                       ('RF-CANCEL',4,NULL,50,'CASH','2026-12-03 16:59:59.999999',?,'Cancel',UTC_TIMESTAMP(6))
                """, actor,actor,actor);
    }
}
