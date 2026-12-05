package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.service.PaymentService;
import com.computerstore.computer_store_backend.sales.service.RefundService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundWorkflowIT {
    @TempDir Path directory;

    @Test void refundUsesCallerTransactionAndSerializesWithOtherMoneyWrites() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the Windows MySQL 8 installation");
        try (var mysql = DisposableMysql.start(Path.of(home), directory)) {
            var db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
            db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
            StaffManagementIT.fixture(db, "refund.fixture", "SALES_STAFF");
            ReportsOverviewIT.seed(db);
            seedOrdersAndReturns(db);
            var source = mysql.dataSource(ReportsOverviewIT.SCHEMA);
            try (var app = new SpringApplication(ComputerStoreBackendApplication.class, FixturePolicy.class).run(
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                var refund = app.getBean(RefundService.class);
                var payment = app.getBean(PaymentService.class);
                var transactionalDb = app.getBean(JdbcTemplate.class);
                long actorId = db.queryForObject("select id from app_user where username='refund.fixture'", Long.class);
                var policy = app.getBean(PermissionPolicy.class);
                when(policy.requirePermission("SALE_CANCEL")).thenReturn(new CurrentActor(actorId, "refund.fixture"));
                when(policy.requirePermission("RETURN_CONFIRM")).thenReturn(new CurrentActor(actorId, "refund.fixture"));
                when(policy.requirePermission("REFUND_CREATE")).thenReturn(new CurrentActor(actorId, "refund.fixture"));
                when(policy.requirePermission("PAYMENT_CREATE")).thenReturn(new CurrentActor(actorId, "refund.fixture"));
                when(policy.requirePermission("PAYMENT_READ")).thenReturn(new CurrentActor(actorId, "refund.fixture"));

                var tx = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                assertThrows(IllegalTransactionStateException.class,
                        () -> refund.refundForCancellation(1, "No caller transaction"));

                payment.recordPayment(1, "60", PaymentMethod.CASH, UUID.randomUUID());
                tx.executeWithoutResult(status -> {
                    assertEquals("60", refund.refundForCancellation(1, "Rollback fixture").getFirst().amount());
                    cancelOrder(transactionalDb);
                    assertEquals(1L, countRefunds(transactionalDb, 1));
                    status.setRollbackOnly();
                });
                assertEquals(0L, countRefunds(db, 1));
                assertEquals("CONFIRMED", db.queryForObject("select status from sales_order where id=1", String.class));

                var ready = new CyclicBarrier(3);
                try (var pool = Executors.newFixedThreadPool(3)) {
                    var c1 = pool.submit(() -> raceCancel(ready, tx, refund, transactionalDb));
                    var c2 = pool.submit(() -> raceCancel(ready, tx, refund, transactionalDb));
                    var collection = pool.submit(() -> {
                        ready.await(10, TimeUnit.SECONDS);
                        try {
                            payment.recordPayment(1, "40", PaymentMethod.CASH, UUID.randomUUID());
                            return true;
                        } catch (BusinessException error) {
                            assertEquals(ErrorCode.BUSINESS_CONFLICT, error.code());
                            return false;
                        }
                    });
                    assertNotEquals(c1.get(20, TimeUnit.SECONDS), c2.get(20, TimeUnit.SECONDS));
                    var collected = collection.get(20, TimeUnit.SECONDS);
                    assertEquals(collected ? "100" : "60", db.queryForObject("""
                            SELECT SUM(r.amount) FROM payment_refund r JOIN payment p ON p.id=r.payment_id
                            WHERE p.order_id=1 AND r.return_id IS NULL
                            """, String.class));
                    assertEquals(collected ? 2L : 1L, countRefunds(db, 1));
                }

                var paymentId = db.queryForObject("select id from payment where order_id=2", Long.class);
                var otherPaymentId = db.queryForObject("select min(id) from payment where order_id=1", Long.class);
                var invalidPayment = assertThrows(BusinessException.class, () -> tx.execute(status ->
                        refund.refundForReturn(2, 21, List.of(new RefundService.Allocation(otherPaymentId, "50")))));
                assertEquals(ErrorCode.RESOURCE_NOT_FOUND, invalidPayment.code());
                for (long returnId : List.of(23L, 24L)) {
                    String amount = returnId == 23 ? "50" : "100";
                    var invalidReturn = assertThrows(BusinessException.class, () -> tx.execute(status ->
                            refund.refundForReturn(2, returnId, List.of(new RefundService.Allocation(paymentId, amount)))));
                    assertEquals(ErrorCode.BUSINESS_CONFLICT, invalidReturn.code());
                    assertEquals("Return lines must belong to the original sales order.", invalidReturn.publicDetail());
                }
                assertEquals(0L, countRefunds(db, 2));
                for (long returnId : List.of(21L, 22L)) {
                    tx.executeWithoutResult(status -> {
                        var result = refund.refundForReturn(2, returnId, List.of(new RefundService.Allocation(paymentId, "50")));
                        assertEquals("50", result.getFirst().amount());
                        transactionalDb.update("""
                                UPDATE sales_return SET status='CONFIRMED',confirmed_by=created_by,confirmed_at=UTC_TIMESTAMP(6)
                                WHERE id=?
                                """, returnId);
                    });
                }
                assertEquals(2L, countRefunds(db, 2));
                assertEquals("100", db.queryForObject("""
                        SELECT SUM(amount) FROM payment_refund WHERE return_id IN (21,22)
                        """, String.class));
                var error = assertThrows(BusinessException.class,
                        () -> payment.recordPayment(2, "1", PaymentMethod.CASH, UUID.randomUUID()));
                assertEquals(ErrorCode.BUSINESS_CONFLICT, error.code());
                db.update("""
                        UPDATE sales_return SET status='CONFIRMED',confirmed_by=created_by,confirmed_at=UTC_TIMESTAMP(6)
                        WHERE id=24
                        """);
                var invalidBalance = assertThrows(BusinessException.class, () -> payment.history(2, 0, 20));
                assertEquals(ErrorCode.BUSINESS_CONFLICT, invalidBalance.code());
                assertEquals(2L, countRefunds(db, 2));
            }
        }
    }

    private static boolean raceCancel(CyclicBarrier barrier, TransactionTemplate tx, RefundService refund,
            JdbcTemplate db) throws Exception {
        barrier.await(10, TimeUnit.SECONDS);
        try {
            tx.executeWithoutResult(status -> {
                refund.refundForCancellation(1, "Concurrent cancellation fixture");
                cancelOrder(db);
            });
            return true;
        } catch (BusinessException error) {
            assertEquals(ErrorCode.BUSINESS_CONFLICT, error.code());
            return false;
        }
    }

    private static void cancelOrder(JdbcTemplate db) {
        db.update("""
                UPDATE sales_order SET status='CANCELLED',cancelled_at=UTC_TIMESTAMP(6),
                    cancelled_by=created_by,cancel_reason='Fixture cancellation' WHERE id=1
                """);
    }

    private static long countRefunds(JdbcTemplate db, int orderId) {
        return db.queryForObject("""
                SELECT COUNT(*) FROM payment_refund r JOIN payment p ON p.id=r.payment_id WHERE p.order_id=?
                """, Long.class, orderId);
    }

    private static void seedOrdersAndReturns(JdbcTemplate db) {
        db.update("""
                INSERT INTO sales_order (id,order_no,status,created_by,confirmed_by,confirmed_at,
                    completed_at,completed_by,total_amount,created_at,updated_at)
                SELECT 1,'RF-CANCEL','CONFIRMED',id,id,UTC_TIMESTAMP(6),NULL,NULL,100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                FROM app_user WHERE username='refund.fixture'
                UNION ALL
                SELECT 2,'RF-RETURN','COMPLETED',id,id,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),id,100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                FROM app_user WHERE username='refund.fixture'
                """);
        db.update("""
                INSERT INTO payment (payment_no,order_id,amount,method,status,paid_at,recorded_by,created_at,updated_at)
                SELECT 'RF-SEED-PAYMENT',id,100,'CARD','RECORDED',UTC_TIMESTAMP(6),created_by,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                FROM sales_order WHERE id=2
                """);
        db.update("""
                INSERT INTO sales_order_item (id,order_id,product_id,sku_snapshot,product_name_snapshot,
                    quantity,unit_price,line_total,created_at,updated_at)
                SELECT 20,2,id,sku,name,2,50,100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM product WHERE sku='P1'
                """);
        db.update("""
                INSERT INTO sales_order_item (id,order_id,product_id,sku_snapshot,product_name_snapshot,
                    quantity,unit_price,line_total,created_at,updated_at)
                SELECT 10,1,id,sku,name,2,50,100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM product WHERE sku='P1'
                """);
        for (int id : List.of(21, 22, 23, 24)) {
            db.update("""
                    INSERT INTO sales_return (id,return_no,order_id,status,reason,created_by,created_at,updated_at)
                    SELECT ?,?,id,'DRAFT','Fixture return',created_by,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM sales_order WHERE id=2
                    """, id, "RF-DRAFT-" + id);
            if (id != 23) returnLine(db, id, 20);
            if (id >= 23) returnLine(db, id, 10);
        }
    }

    private static void returnLine(JdbcTemplate db, int returnId, int orderItemId) {
        db.update("""
                INSERT INTO sales_return_item (return_id,sales_order_item_id,quantity,restock_quantity,
                    unit_refund_amount,created_at,updated_at) VALUES (?,?,1,0,50,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """, returnId, orderItemId);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class FixturePolicy {
        @Bean @Primary
        PermissionPolicy fixturePermissionPolicy() {
            // Persistence-only fixture. SalesPolicyIT exercises the real migrated authorization chain.
            return mock(PermissionPolicy.class);
        }
    }
}
