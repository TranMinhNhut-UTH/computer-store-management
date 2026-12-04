package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.service.PaymentService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import static org.junit.jupiter.api.Assertions.*;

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

            try (var app = StaffManagementIT.runApp(mysql, 0)) {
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
                try {
                    assertThrows(DataAccessException.class,
                            () -> asActor(actor, () -> service.recordPayment(1, "20", PaymentMethod.CASH)));
                } finally {
                    db.execute("DROP TRIGGER payment_test_failure");
                }
                assertEquals(2, db.queryForObject(
                        "SELECT COUNT(*) FROM payment WHERE order_id=1 AND status='RECORDED'", Integer.class));
                assertEquals("80", db.queryForObject(
                        "SELECT SUM(amount) FROM payment WHERE order_id=1 AND status='RECORDED'", String.class));
                assertEquals("CONFIRMED", db.queryForObject("SELECT status FROM sales_order WHERE id=1", String.class));
                assertEquals("0", asActor(actor, () -> service.recordPayment(1, "20", PaymentMethod.CASH))
                        .outstandingAmount());
            }
        }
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
