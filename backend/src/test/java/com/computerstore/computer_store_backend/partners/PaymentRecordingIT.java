package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.service.PaymentService;
import com.computerstore.computer_store_backend.sales.service.RefundService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.nio.file.Path;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static com.computerstore.computer_store_backend.partners.StaffManagementIT.expect;

class PaymentRecordingIT {
    @TempDir Path directory;

    @Test void recordsUnderOrderLockAndLeavesNoPaymentOnDatabaseFailure() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the Windows MySQL 8 installation");
        try (var mysql = DisposableMysql.start(Path.of(home), directory)) {
            var db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
            db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
            StaffManagementIT.fixture(db, "payment.fixture", "SALES_STAFF");
            db.update("""
                    INSERT INTO permission (id,code,name,created_at,updated_at)
                    VALUES (1,'PAYMENT_CREATE','PAYMENT_CREATE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    """);
            db.update("""
                    INSERT INTO role_permission (role_id,permission_id,created_at)
                    SELECT id,1,UTC_TIMESTAMP(6) FROM app_role WHERE code='SALES_STAFF'
                    """);
            StaffManagementIT.fixture(db, "payment.manager", "MANAGER");
            StaffManagementIT.fixture(db, "payment.admin", "ADMIN");
            StaffManagementIT.fixture(db, "payment.other", "SALES_STAFF");
            db.update("""
                    INSERT INTO permission (id,code,name,created_at,updated_at)
                    VALUES (2,'PAYMENT_READ','PAYMENT_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    """);
            db.update("""
                    INSERT INTO role_permission (role_id,permission_id,created_at)
                    SELECT id,2,UTC_TIMESTAMP(6) FROM app_role WHERE code IN ('MANAGER','SALES_STAFF')
                    """);
            db.update("""
                    INSERT INTO sales_order
                      (id,order_no,status,created_by,confirmed_by,confirmed_at,total_amount,created_at,updated_at)
                    SELECT 1,'ORDER-FIXTURE','CONFIRMED',id,id,UTC_TIMESTAMP(6),100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                      FROM app_user WHERE username='payment.fixture'
                    """);
            db.update("""
                    INSERT INTO payment
                      (payment_no,order_id,amount,method,status,paid_at,recorded_by,voided_at,voided_by,
                       void_reason,created_at,updated_at)
                    SELECT 'VOID-FIXTURE',1,90,'CASH','VOIDED',UTC_TIMESTAMP(6),id,UTC_TIMESTAMP(6),id,
                           'Entry error',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                      FROM app_user WHERE username='payment.fixture'
                    """);

            var source = mysql.dataSource(ReportsOverviewIT.SCHEMA);
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--csm.payment.enabled=true", "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                var service = app.getBean(PaymentService.class);
                var authentication = app.getBean(AuthenticationManager.class);
                var actor = authenticate(authentication);
                var partial = asActor(actor, () -> service.recordPayment(1, "20", PaymentMethod.CASH));
                assertEquals("20", partial.paidAmount());
                assertEquals("80", partial.outstandingAmount());

                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try (var executor = Executors.newFixedThreadPool(2)) {
                    Callable<String> charge = () -> {
                        var workerActor = authenticate(authentication);
                        ready.countDown();
                        assertTrue(start.await(10, TimeUnit.SECONDS));
                        try {
                            return asActor(workerActor,
                                    () -> service.recordPayment(1, "60", PaymentMethod.CASH)).paidAmount();
                        } catch (BusinessException error) {
                            return error.code().name();
                        }
                    };
                    var first = executor.submit(charge);
                    var second = executor.submit(charge);
                    try {
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(List.of("80", ErrorCode.BUSINESS_CONFLICT.name()), List.of(
                                first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS))
                                .stream().sorted().toList());
                    } finally {
                        start.countDown();
                        executor.shutdownNow();
                    }
                }

                db.execute("""
                        CREATE TRIGGER payment_test_failure AFTER INSERT ON payment FOR EACH ROW
                        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Forced payment persistence failure'
                        """);
                var rollbackKey = UUID.randomUUID();
                try {
                    assertThrows(DataAccessException.class,
                            () -> asActor(actor, () -> service.recordPayment(1, "20", PaymentMethod.CASH, rollbackKey)));
                } finally {
                    db.execute("DROP TRIGGER payment_test_failure");
                }
                assertEquals(2, db.queryForObject(
                        "SELECT COUNT(*) FROM payment WHERE order_id=1 AND status='RECORDED'", Integer.class));
                assertEquals("80", db.queryForObject(
                        "SELECT SUM(amount) FROM payment WHERE order_id=1 AND status='RECORDED'", String.class));
                assertEquals("CONFIRMED", db.queryForObject("SELECT status FROM sales_order WHERE id=1", String.class));
                assertEquals("0", asActor(actor, () -> service.recordPayment(1, "20", PaymentMethod.CASH, rollbackKey))
                        .outstandingAmount());
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                verifyHttpAndRetries(db, port);
                db.update("""
                        INSERT INTO permission (code,name,created_at,updated_at)
                        VALUES ('REFUND_CREATE','REFUND_CREATE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                        """);
                db.update("""
                        INSERT INTO role_permission (role_id,permission_id,created_at)
                        SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r CROSS JOIN permission p
                        WHERE r.code='SALES_STAFF' AND p.code='REFUND_CREATE'
                        """);
                var refund = app.getBean(RefundService.class);
                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                var denied = assertThrows(BusinessException.class, () -> asActor(actor,
                        () -> tx.execute(status -> refund.refundForCancellation(1, "Provisional grant fixture"))));
                assertEquals(ErrorCode.ACCESS_DENIED, denied.code());
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM payment_refund", Long.class));
                var sales = new StaffManagementIT.Session(port);
                sales.login("payment.fixture");
                expect(403, sales.write("POST", "/api/v1/sales-orders/1/refunds", Map.of()));
            }
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                int port = ((WebServerApplicationContext) app).getWebServer().getPort();
                var sales = new StaffManagementIT.Session(port);
                sales.login("payment.fixture");
                expect(403, sales.read("/api/v1/sales-orders/1/payments"));
                expect(403, sales.write("POST", "/api/v1/sales-orders/1/payments",
                        Map.of("amount", "1", "method", "CASH")));
                var capabilities = expect(200, sales.read("/api/v1/auth/ui-capabilities")).get("permissions");
                assertFalse(capabilities.toString().contains("PAYMENT_"));
            }
        }
    }

    private static void verifyHttpAndRetries(JdbcTemplate db, int port) throws Exception {
        db.update("""
                INSERT INTO sales_order (id,order_no,status,created_by,confirmed_by,confirmed_at,total_amount,created_at,updated_at)
                SELECT 9007199254740993,'ORDER-HTTP','CONFIRMED',created_by,confirmed_by,confirmed_at,
                       9999999999999999999,created_at,updated_at FROM sales_order WHERE id=1
                """);
        String path = "/api/v1/sales-orders/9007199254740993/payments";
        var anonymous = new StaffManagementIT.Session(port);
        var sales = new StaffManagementIT.Session(port);
        var second = new StaffManagementIT.Session(port);
        var manager = new StaffManagementIT.Session(port);
        var admin = new StaffManagementIT.Session(port);
        var other = new StaffManagementIT.Session(port);
        expect(401, anonymous.read(path));
        sales.login("payment.fixture");
        second.login("payment.fixture");
        manager.login("payment.manager");
        admin.login("payment.admin");
        other.login("payment.other");
        assertEquals(Set.of("PAYMENT_READ", "PAYMENT_CREATE"), paymentCapabilities(sales));
        assertEquals(Set.of("PAYMENT_READ"), paymentCapabilities(manager));
        assertTrue(paymentCapabilities(admin).isEmpty());
        expect(403, admin.read(path));
        // A global capability does not grant access to a specific order.
        expect(200, manager.read(path));
        expect(403, other.read(path));
        var key = UUID.randomUUID();
        var body = Map.of("amount", "9007199254740993", "method", "CARD");
        expect(401, send(anonymous, post(anonymous, path, body, key, true)));
        expect(403, send(manager, post(manager, path, body, key, true)));
        expect(403, send(other, post(other, path, body, key, true)));
        expect(403, send(sales, post(sales, path, body, key, false)));
        expect(400, sales.write("POST", path, body));
        expect(400, send(sales, post(sales, path, Map.of("amount", 10, "method", "CARD"), key, true)));
        expect(400, send(sales, post(sales, path, Map.of("amount", "10", "method", "CARD", "actorId", "2"), key, true)));

        var firstRequest = post(sales, path, body, key, true);
        var secondRequest = post(second, path, body, key, true);
        var a = sales.sendAsync(firstRequest);
        var b = second.sendAsync(secondRequest);
        var responses = List.of(a.get(15, TimeUnit.SECONDS), b.get(15, TimeUnit.SECONDS));
        assertEquals(List.of(200, 201), responses.stream().map(HttpResponse::statusCode).sorted().toList());
        var created = expect(201, responses.stream().filter(r -> r.statusCode() == 201).findFirst().orElseThrow());
        var replay = expect(200, send(sales, post(sales, path, body, key, true)));
        assertEquals(created.get("paymentNo").asString(), replay.get("paymentNo").asString());
        assertTrue(replay.get("replayed").asBoolean());
        expect(409, send(sales, post(sales, path, Map.of("amount", "1", "method", "CARD"), key, true)));
        expect(409, send(sales, post(sales, path, Map.of("amount", "9007199254740993", "method", "CASH"), key, true)));
        expect(201, send(sales, post(sales, path, body, UUID.randomUUID(), true)));

        var history = expect(200, sales.read(path + "?size=1"));
        assertEquals("9007199254740993", history.get("orderId").asString());
        assertTrue(history.get("orderId").isString());
        assertEquals("18014398509481986", history.get("paidAmount").asString());
        assertTrue(history.get("paidAmount").isString());
        assertEquals(2L, history.get("totalElements").asLong());
        var payment = history.get("items").get(0);
        assertTrue(payment.get("amount").isString());
        assertTrue(payment.get("paidAt").asString().endsWith("Z"));
        var fields = List.of("paymentNo", "amount", "method", "status", "paidAt");
        assertEquals(fields.size(), payment.size());
        assertTrue(fields.stream().allMatch(payment::has));
        assertEquals("payment.fixture", db.queryForObject("""
                SELECT u.username FROM payment p JOIN app_user u ON p.recorded_by=u.id WHERE p.payment_no=?
                """, String.class, created.get("paymentNo").asString()));
        db.update("UPDATE sales_order SET total_amount=18014398509481986 WHERE id=9007199254740993");
        expect(200, send(sales, post(sales, path, body, key, true)));
        expect(409, send(sales, post(sales, path, body, UUID.randomUUID(), true)));
        db.update("UPDATE sales_order SET created_by=(SELECT id FROM app_user WHERE username='payment.other'), "
                + "status='COMPLETED', completed_at=UTC_TIMESTAMP(6), completed_by=confirmed_by WHERE id=9007199254740993");
        expect(403, send(sales, post(sales, path, body, key, true)));
        expect(409, send(other, post(other, path, body, key, true)));
        db.update("UPDATE sales_order SET created_by=confirmed_by WHERE id=9007199254740993");
        expect(200, send(sales, post(sales, path, body, key, true)));
        db.update("UPDATE sales_order SET total_amount=101 WHERE id=1");
        expect(201, send(sales, post(sales, path.replace("9007199254740993", "1"),
                Map.of("amount", "1", "method", "CARD"), key, true)));
    }

    private static Set<String> paymentCapabilities(StaffManagementIT.Session session) throws Exception {
        var capabilities = expect(200, session.read("/api/v1/auth/ui-capabilities")).get("permissions");
        var codes = new HashSet<String>();
        for (var capability : capabilities) {
            if (capability.asString().startsWith("PAYMENT_")) codes.add(capability.asString());
        }
        return codes;
    }

    private static HttpRequest post(StaffManagementIT.Session session, String path, Object body, UUID key,
            boolean csrf) throws Exception {
        return HttpRequest.newBuilder(session.request("POST", path, body, csrf ? session.csrf() : null),
                (name, value) -> true).header("Idempotency-Key", key.toString()).build();
    }

    private static HttpResponse<String> send(StaffManagementIT.Session session, HttpRequest request) throws Exception {
        return session.client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static Authentication authenticate(AuthenticationManager authentication) {
        return authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                "payment.fixture", StaffManagementIT.PASSWORD));
    }

    private static <T> T asActor(Authentication authentication, Callable<T> action) throws Exception {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        try {
            return action.call();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
