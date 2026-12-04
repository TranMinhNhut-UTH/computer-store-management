package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentStatus;
import com.computerstore.computer_store_backend.inventory.service.InventoryLifecycleService;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsServiceImpl;
import com.computerstore.computer_store_backend.inventory.service.InventoryAdjustmentService;
import com.computerstore.computer_store_backend.inventory.service.StocktakeService;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeRepository;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseItem;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseItemRepository;
import com.computerstore.computer_store_backend.partners.SupplierPermissionRolloutIT.DisposableMysql;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

class StocktakeWorkflowIT {
    @TempDir Path directory;

    @Test
    void snapshotsAndGuardsAreSerializedAndFailuresRollBackOnDisposableMysql() throws Exception {
        String home = System.getProperty("csm.mysql.home");
        assertNotNull(home, "Set csm.mysql.home to the installed Windows MySQL 8 server");
        try (var mysql = DisposableMysql.start(Path.of(home), directory)) {
            JdbcTemplate db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
            db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
            StaffManagementIT.fixture(db, "stocktake.fixture", "WAREHOUSE_STAFF");
            StaffManagementIT.fixture(db, "manager.stocktake", "MANAGER");
            StaffManagementIT.fixture(db, "manager.stocktake2", "MANAGER");
            StaffManagementIT.fixture(db, "sales.release", "SALES_STAFF");
            var flyway = org.flywaydb.core.Flyway.configure().dataSource(db.getDataSource())
                    .locations("classpath:operations/release/v1").baselineVersion("12").baselineOnMigrate(true)
                    .createSchemas(false).load();
            assertEquals(3, flyway.migrate().migrationsExecuted);
            flyway.validate();
            assertEquals(0, flyway.migrate().migrationsExecuted);
            assertEquals(12L, db.queryForObject("SELECT COUNT(*) FROM permission WHERE name=code AND description IS NULL", Long.class));
            assertEquals(15L, db.queryForObject("SELECT COUNT(*) FROM role_permission", Long.class));
            assertEquals(java.util.Set.of(
                    "MANAGER:PAYMENT_READ", "MANAGER:REPORT_REVENUE_READ", "MANAGER:REPORT_SALES_READ",
                    "MANAGER:STOCKTAKE_READ", "MANAGER:ADJUSTMENT_READ", "MANAGER:ADJUSTMENT_APPROVE",
                    "MANAGER:ADJUSTMENT_REJECT", "SALES_STAFF:PAYMENT_READ", "SALES_STAFF:PAYMENT_CREATE",
                    "WAREHOUSE_STAFF:STOCKTAKE_READ", "WAREHOUSE_STAFF:STOCKTAKE_START",
                    "WAREHOUSE_STAFF:STOCKTAKE_COUNT", "WAREHOUSE_STAFF:ADJUSTMENT_READ",
                    "WAREHOUSE_STAFF:ADJUSTMENT_PROPOSE", "WAREHOUSE_STAFF:ADJUSTMENT_CANCEL"),
                    java.util.Set.copyOf(db.queryForList("""
                        SELECT CONCAT(r.code, ':', p.code) FROM role_permission rp
                        JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id
                        """, String.class)));
            assertEquals(0L, db.queryForObject("""
                    SELECT COUNT(*) FROM role_permission rp JOIN app_role r ON r.id=rp.role_id
                    JOIN permission p ON p.id=rp.permission_id
                    WHERE r.code='ADMIN' OR p.code LIKE 'REFUND_%'
                    """, Long.class));
            seed(db);
            var source = mysql.dataSource(ReportsOverviewIT.SCHEMA);
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--csm.inventory-workflows.enabled=true", "--csm.payment.enabled=true",
                    "--csm.revenue-reports.enabled=true", "--server.address=127.0.0.1", "--server.port=0",
                    "--logging.level.root=WARN")) {
                var stocktakes = app.getBean(StocktakeService.class);
                var adjustments = app.getBean(InventoryAdjustmentService.class);
                var operations = app.getBean(InventoryOperationsServiceImpl.class);
                var stocktakeItems = app.getBean(StocktakeItemRepository.class);
                var stocktakeRepository = app.getBean(StocktakeRepository.class);
                var purchaseItems = app.getBean(PurchaseItemRepository.class);
                var authentication = app.getBean(AuthenticationManager.class);
                Authentication actor = authenticate(authentication);
                Authentication manager = authenticate(authentication, "manager.stocktake");
                Authentication manager2 = authenticate(authentication, "manager.stocktake2");
                long actorId = db.queryForObject("SELECT id FROM app_user WHERE username='stocktake.fixture'", Long.class);
                CurrentActor currentActor = new CurrentActor(actorId, "stocktake.fixture");
                long managerId = db.queryForObject("SELECT id FROM app_user WHERE username='manager.stocktake'", Long.class);
                CurrentActor managerActor = new CurrentActor(managerId, "manager.stocktake");
                var transactions = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));

                // Real HTTP/filter-chain coverage: anonymous is 401, manager is read-only,
                // Warehouse can start/count/propose, and a distinct Manager can approve.
                int port = ((org.springframework.boot.web.server.context.WebServerApplicationContext) app)
                        .getWebServer().getPort();
                String stocktakePath = "/api/v1/stocktakes";
                String adjustmentPath = "/api/v1/adjustments";
                assertEquals(401, new StaffManagementIT.Session(port).read(stocktakePath).statusCode());
                var warehouseHttp = new StaffManagementIT.Session(port);
                warehouseHttp.login("stocktake.fixture");
                var managerHttp = new StaffManagementIT.Session(port);
                managerHttp.login("manager.stocktake");
                var salesHttp = new StaffManagementIT.Session(port);
                salesHttp.login("sales.release");
                var salesCapabilities = StaffManagementIT.expect(200,
                        salesHttp.read("/api/v1/auth/ui-capabilities")).get("permissions").toString();
                assertTrue(salesCapabilities.contains("\"PAYMENT_READ\"") && salesCapabilities.contains("\"PAYMENT_CREATE\""));
                var managerCapabilities = StaffManagementIT.expect(200,
                        managerHttp.read("/api/v1/auth/ui-capabilities")).get("permissions").toString();
                assertTrue(managerCapabilities.contains("\"PAYMENT_READ\"") && managerCapabilities.contains("\"ADJUSTMENT_REJECT\""));
                assertFalse(managerCapabilities.contains("\"PAYMENT_CREATE\""));
                String revenuePath = "/api/v1/reports/revenue?fromDate=2026-12-01&toDate=2026-12-04";
                StaffManagementIT.expect(200, managerHttp.read(revenuePath));
                assertEquals(403, salesHttp.read(revenuePath).statusCode());
                var warehouseCapabilities = StaffManagementIT.expect(200,
                        warehouseHttp.read("/api/v1/auth/ui-capabilities")).get("permissions");
                assertTrue(warehouseCapabilities.toString().contains("\"STOCKTAKE_START\""));
                assertTrue(warehouseCapabilities.toString().contains("\"ADJUSTMENT_PROPOSE\""));
                assertFalse(warehouseCapabilities.toString().contains("\"ADJUSTMENT_APPROVE\""));
                StaffManagementIT.expect(200, warehouseHttp.read(stocktakePath));
                StaffManagementIT.expect(403, managerHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-MANAGER-DENIED", "productIds", List.of("9"))));
                assertEquals(403, warehouseHttp.send("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-CSRF-DENIED", "productIds", List.of("9")), null).statusCode());
                assertEquals(400, warehouseHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-NUMERIC-ID", "productIds", List.of(9))).statusCode());
                var httpStarted = StaffManagementIT.expect(201, warehouseHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-HTTP-ADJ", "productIds", List.of("9"))));
                String httpStocktakeId = httpStarted.get("id").asString();
                assertEquals("6", httpStarted.get("items").get(0).get("systemQuantity").asString());
                assertEquals(400, warehouseHttp.write("POST", stocktakePath + "/" + httpStocktakeId + "/items/9/count",
                        java.util.Map.of("countedQuantity", 7)).statusCode());
                var httpCounted = StaffManagementIT.expect(200, warehouseHttp.write("POST",
                        stocktakePath + "/" + httpStocktakeId + "/items/9/count",
                        java.util.Map.of("countedQuantity", "7")));
                assertEquals("PENDING_APPROVAL", httpCounted.get("status").asString());
                var httpProposal = StaffManagementIT.expect(201, warehouseHttp.write("POST",
                        adjustmentPath + "/from-stocktakes/" + httpStocktakeId,
                        java.util.Map.of("adjustmentNo", "ADJ-HTTP-1", "reason", "HTTP variance")));
                assertEquals("1", httpProposal.get("items").get(0).get("quantityDelta").asString());
                StaffManagementIT.expect(403, warehouseHttp.write("POST",
                        adjustmentPath + "/" + httpProposal.get("id").asString() + "/approve", null));
                var httpApproved = StaffManagementIT.expect(200, managerHttp.write("POST",
                        adjustmentPath + "/" + httpProposal.get("id").asString() + "/approve", null));
                assertEquals("APPROVED", httpApproved.get("status").asString());
                var resolved = StaffManagementIT.expect(200, warehouseHttp.read(stocktakePath + "/" + httpStocktakeId));
                assertEquals("COMPLETED", resolved.get("status").asString());
                assertEquals("RELEASED", resolved.get("items").get(0).get("restrictionStatus").asString());
                assertEquals(7L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=9", Long.class));

                // A committed movement before Start is part of the snapshot.
                asActor(actor, () -> transactions.execute(status -> {
                    PurchaseItem sourceItem = purchaseItems.findById(1L).orElseThrow();
                    operations.applyPurchaseIn(sourceItem, currentActor, java.time.LocalDateTime.now());
                    return null;
                }));
                var started = asActor(actor, () -> stocktakes.start("ST-BEFORE", List.of(1L), null));
                StocktakeItem snapshot = stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(started.getId()).getFirst();
                assertEquals(8L, snapshot.getSystemQuantity(), "Snapshot must include the committed +3 movement.");

                // An uncounted line and then a counted variance remain locked until the workflow resolves it.
                var blocked = assertThrows(BusinessException.class, () -> asActor(actor, () -> transactions.execute(status -> {
                    operations.applyPurchaseIn(purchaseItems.findById(2L).orElseThrow(), currentActor,
                            java.time.LocalDateTime.now());
                    return null;
                })));
                assertEquals(ErrorCode.BUSINESS_CONFLICT, blocked.code());
                asActor(actor, () -> stocktakes.count(started.getId(), 1L, 9L));
                var varianceBlocked = assertThrows(BusinessException.class, () -> asActor(actor, () -> transactions.execute(status -> {
                    operations.applyPurchaseIn(purchaseItems.findById(2L).orElseThrow(), currentActor,
                            java.time.LocalDateTime.now());
                    return null;
                })));
                assertEquals(ErrorCode.BUSINESS_CONFLICT, varianceBlocked.code());
                assertEquals(8L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=1", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE purchase_item_id=2", Long.class));

                // A variance from a closed stocktake is historical and must not lock the SKU forever.
                asActor(actor, () -> transactions.execute(status -> {
                    operations.applyPurchaseIn(purchaseItems.findById(3L).orElseThrow(), currentActor,
                            java.time.LocalDateTime.now());
                    return null;
                }));
                assertEquals(7L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=8", Long.class));

                // An exact count resolves the active item and releases only that SKU.
                var exact = asActor(actor, () -> stocktakes.start("ST-EXACT", List.of(9L), null));
                // The preceding approved adjustment raised product 9 from six to seven.
                // Count the current snapshot exactly so this stocktake really releases the SKU.
                asActor(actor, () -> stocktakes.count(exact.getId(), 9L, 7L));
                asActor(actor, () -> transactions.execute(status -> {
                    operations.applyPurchaseIn(purchaseItems.findById(4L).orElseThrow(), currentActor,
                            java.time.LocalDateTime.now());
                    return null;
                }));
                assertEquals(8L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=9", Long.class));

                // A counted variance remains locked. Warehouse proposes exact counted-minus-snapshot deltas;
                // a distinct Manager atomically approves balance, ledger and stocktake lifecycle.
                var adjustmentStocktake = asActor(actor, () -> stocktakes.start("ST-ADJ", List.of(2L, 4L), null));
                asActor(actor, () -> stocktakes.count(adjustmentStocktake.getId(), 2L, 10L));
                asActor(actor, () -> stocktakes.count(adjustmentStocktake.getId(), 4L, 2L));
                assertEquals("PENDING_APPROVAL", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class,
                        adjustmentStocktake.getId()));
                assertEquals(8L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=2", Long.class));
                assertEquals(3L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=4", Long.class));
                var proposal = asActor(actor, () -> adjustments.proposeFromStocktake(adjustmentStocktake.getId(),
                        new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                                "ADJ-ST-1", "verified count variance")));
                assertEquals(InventoryAdjustmentStatus.PENDING, proposal.getStatus());
                assertEquals(2L, db.queryForObject("SELECT COUNT(*) FROM inventory_adjustment_item WHERE adjustment_id=?", Long.class,
                        proposal.getId()));
                var selfApproval = assertThrows(BusinessException.class, () -> asActor(actor, () -> adjustments.approve(proposal.getId())));
                assertEquals(ErrorCode.ACCESS_DENIED, selfApproval.code());

                // Two managers race the same pending proposal: its header lock allows exactly one commit.
                var readyApproval = new CountDownLatch(2);
                var releaseApproval = new CountDownLatch(1);
                try (var executor = Executors.newFixedThreadPool(2)) {
                    Callable<String> approve1 = () -> concurrentApprove(manager, adjustments, proposal.getId(), readyApproval, releaseApproval);
                    Callable<String> approve2 = () -> concurrentApprove(manager2, adjustments, proposal.getId(), readyApproval, releaseApproval);
                    var first = executor.submit(approve1);
                    var second = executor.submit(approve2);
                    try {
                        assertTrue(readyApproval.await(10, TimeUnit.SECONDS));
                        releaseApproval.countDown();
                        var outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                        assertEquals(1, outcomes.stream().filter("APPROVED"::equals).count());
                        assertEquals(1, outcomes.stream().filter(ErrorCode.BUSINESS_CONFLICT.name()::equals).count());
                    } finally {
                        releaseApproval.countDown();
                        executor.shutdownNow();
                    }
                }
                assertEquals("APPROVED", db.queryForObject("SELECT status FROM inventory_adjustment WHERE id=?", String.class,
                        proposal.getId()));
                assertEquals("COMPLETED", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class,
                        adjustmentStocktake.getId()));
                assertEquals(10L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=2", Long.class));
                assertEquals(2L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=4", Long.class));
                assertEquals(2L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction t JOIN inventory_adjustment_item i ON i.id=t.adjustment_item_id WHERE i.adjustment_id=?", Long.class,
                        proposal.getId()));

                // A second-item database failure happens after the first line's inventory and ledger writes;
                // the marker is nontransactional, while all business state must roll back together.
                var rollbackStocktake = asActor(actor, () -> stocktakes.start("ST-ADJ-ROLLBACK", List.of(8L, 9L), null));
                asActor(actor, () -> stocktakes.count(rollbackStocktake.getId(), 8L, 8L));
                asActor(actor, () -> stocktakes.count(rollbackStocktake.getId(), 9L, 10L));
                var rollbackProposal = asActor(actor, () -> adjustments.proposeFromStocktake(rollbackStocktake.getId(),
                        new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                                "ADJ-ST-ROLLBACK", "controlled rollback")));
                db.execute("CREATE TABLE adjustment_failure_marker (prior_movements BIGINT NOT NULL) ENGINE=MyISAM");
                db.execute("""
                        CREATE TRIGGER reject_second_adjustment_movement BEFORE INSERT ON inventory_transaction
                        FOR EACH ROW BEGIN
                          IF NEW.product_id=9 AND NEW.adjustment_item_id IS NOT NULL THEN
                            INSERT INTO adjustment_failure_marker
                              SELECT COUNT(*) FROM inventory_transaction WHERE product_id=8 AND adjustment_item_id IS NOT NULL;
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='controlled second adjustment movement failure';
                          END IF;
                        END
                        """);
                try {
                    assertThrows(DataAccessException.class,
                            () -> asActor(manager, () -> adjustments.approve(rollbackProposal.getId())));
                } finally {
                    db.execute("DROP TRIGGER reject_second_adjustment_movement");
                }
                assertEquals(1L, db.queryForObject("SELECT prior_movements FROM adjustment_failure_marker", Long.class));
                assertEquals("PENDING", db.queryForObject("SELECT status FROM inventory_adjustment WHERE id=?", String.class,
                        rollbackProposal.getId()));
                assertEquals("PENDING_APPROVAL", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class,
                        rollbackStocktake.getId()));
                assertEquals(7L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=8", Long.class));
                assertEquals(8L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=9", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction t JOIN inventory_adjustment_item i ON i.id=t.adjustment_item_id WHERE i.adjustment_id=?", Long.class,
                        rollbackProposal.getId()));

                // A purchase movement racing approval either sees the restriction or runs after approval.
                var competingProposal = asActor(actor, () -> adjustments.proposeFromStocktake(started.getId(),
                        new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                                "ADJ-MOVEMENT-RACE", "resolve first fixture variance")));
                var readyMovement = new CountDownLatch(2);
                var releaseMovement = new CountDownLatch(1);
                try (var executor = Executors.newFixedThreadPool(2)) {
                    var approval = executor.submit(() -> concurrentApprove(manager, adjustments,
                            competingProposal.getId(), readyMovement, releaseMovement));
                    var movement = executor.submit(() -> {
                        readyMovement.countDown();
                        assertTrue(releaseMovement.await(10, TimeUnit.SECONDS));
                        try {
                            return asActor(actor, () -> transactions.execute(status -> {
                                operations.applyPurchaseIn(purchaseItems.findById(2L).orElseThrow(), currentActor,
                                        java.time.LocalDateTime.now());
                                return "RECORDED";
                            }));
                        } catch (BusinessException error) {
                            assertEquals(ErrorCode.BUSINESS_CONFLICT, error.code());
                            return "BLOCKED";
                        }
                    });
                    try {
                        assertTrue(readyMovement.await(10, TimeUnit.SECONDS));
                        releaseMovement.countDown();
                        assertEquals("APPROVED", approval.get(20, TimeUnit.SECONDS));
                        boolean recorded = "RECORDED".equals(movement.get(20, TimeUnit.SECONDS));
                        assertEquals(recorded ? 11L : 9L,
                                db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=1", Long.class));
                        assertEquals(recorded ? 1L : 0L, db.queryForObject(
                                "SELECT COUNT(*) FROM inventory_transaction WHERE purchase_item_id=2", Long.class));
                        assertEquals(1L, db.queryForObject("""
                                SELECT COUNT(*) FROM inventory_transaction t
                                JOIN inventory_adjustment_item i ON i.id=t.adjustment_item_id
                                WHERE i.adjustment_id=? AND t.quantity_delta=1 AND t.quantity_after=9
                                """, Long.class, competingProposal.getId()));
                    } finally {
                        releaseMovement.countDown();
                        executor.shutdownNow();
                    }
                }

                // Two starts on overlapping products, with reversed input order, serialize on ordered balance locks.
                var ready = new CountDownLatch(2);
                var release = new CountDownLatch(1);
                var sequence = new AtomicInteger();
                try (var executor = Executors.newFixedThreadPool(2)) {
                    Callable<String> contender = () -> {
                        int slot = sequence.incrementAndGet();
                        ready.countDown();
                        assertTrue(release.await(10, TimeUnit.SECONDS));
                        try {
                            return asActor(actor, () -> "OK:" + stocktakes.start("ST-RACE-" + slot,
                                    slot == 1 ? List.of(4L, 2L) : List.of(2L, 4L), null).getStocktakeNo());
                        } catch (BusinessException error) {
                            return error.code().name();
                        }
                    };
                    var first = executor.submit(contender);
                    var second = executor.submit(contender);
                    try {
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        release.countDown();
                        var outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                        assertEquals(1, outcomes.stream().filter(value -> value.startsWith("OK:")).count());
                        assertEquals(1, outcomes.stream().filter(ErrorCode.BUSINESS_CONFLICT.name()::equals).count());
                        assertEquals(2L, db.queryForObject("SELECT COUNT(*) FROM stocktake_item i JOIN stocktake s ON s.id=i.stocktake_id WHERE s.stocktake_no LIKE 'ST-RACE-%'", Long.class));
                        assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE stocktake_no LIKE 'ST-RACE-%'", Long.class));
                    } finally {
                        release.countDown();
                        executor.shutdownNow();
                    }
                }

                // Missing balances fail before document or item writes, including mixed valid/missing input.
                var missing = assertThrows(BusinessException.class,
                        () -> asActor(actor, () -> stocktakes.start("ST-MISSING", List.of(3L, 5L), null)));
                assertEquals(ErrorCode.RESOURCE_NOT_FOUND, missing.code());
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE stocktake_no='ST-MISSING'", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake_item i JOIN stocktake s ON s.id=i.stocktake_id WHERE s.stocktake_no='ST-MISSING'", Long.class));

                // Balance initialization racing Start may win or lose the row lock, but Start must
                // either snapshot the committed row or leave no document/item behind.
                var initializer = app.getBean(InventoryLifecycleService.class);
                var products = app.getBean(ProductRepository.class);
                var initReady = new CountDownLatch(2);
                var initRelease = new CountDownLatch(1);
                try (var executor = Executors.newFixedThreadPool(2)) {
                    var initTask = executor.submit(() -> {
                        initReady.countDown();
                        assertTrue(initRelease.await(10, TimeUnit.SECONDS));
                        return initializer.initializeForNewProduct(products.findById(3L).orElseThrow()).getQuantityOnHand();
                    });
                    var startTask = executor.submit(() -> {
                        initReady.countDown();
                        assertTrue(initRelease.await(10, TimeUnit.SECONDS));
                        try {
                            return asActor(actor, () -> "CREATED:" + stocktakes.start("ST-INIT-RACE", List.of(3L), null).getId());
                        } catch (BusinessException error) {
                            return error.code().name();
                        }
                    });
                    try {
                        assertTrue(initReady.await(10, TimeUnit.SECONDS));
                        initRelease.countDown();
                        assertEquals(0L, initTask.get(20, TimeUnit.SECONDS));
                        String outcome = startTask.get(20, TimeUnit.SECONDS);
                        if (outcome.startsWith("CREATED:")) {
                            assertEquals(0L, db.queryForObject("SELECT system_quantity FROM stocktake_item i JOIN stocktake s ON s.id=i.stocktake_id WHERE s.stocktake_no='ST-INIT-RACE'", Long.class));
                        } else {
                            assertEquals(ErrorCode.RESOURCE_NOT_FOUND.name(), outcome);
                            assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE stocktake_no='ST-INIT-RACE'", Long.class));
                            assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake_item i JOIN stocktake s ON s.id=i.stocktake_id WHERE s.stocktake_no='ST-INIT-RACE'", Long.class));
                        }
                        assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM inventory WHERE product_id=3", Long.class));
                    } finally {
                        initRelease.countDown();
                        executor.shutdownNow();
                    }
                }

                // MyISAM marker proves the first item's insert was visible before the second line failed.
                db.execute("CREATE TABLE stocktake_failure_marker (prior_items BIGINT NOT NULL) ENGINE=MyISAM");
                db.execute("""
                        CREATE TRIGGER reject_second_stocktake_item BEFORE INSERT ON stocktake_item
                        FOR EACH ROW BEGIN
                          IF NEW.product_id=7 THEN
                            INSERT INTO stocktake_failure_marker SELECT COUNT(*) FROM stocktake_item WHERE stocktake_id=NEW.stocktake_id;
                            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='controlled second stocktake item failure';
                          END IF;
                        END
                        """);
                try {
                    assertThrows(DataAccessException.class,
                            () -> asActor(actor, () -> stocktakes.start("ST-ROLLBACK", List.of(6L, 7L), null)));
                } finally {
                    db.execute("DROP TRIGGER reject_second_stocktake_item");
                }
                assertEquals(1L, db.queryForObject("SELECT prior_items FROM stocktake_failure_marker", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE stocktake_no='ST-ROLLBACK'", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake_item i JOIN stocktake s ON s.id=i.stocktake_id WHERE s.stocktake_no='ST-ROLLBACK'", Long.class));
                assertEquals(0, stocktakeRepository.findAll().stream()
                        .filter(document -> document.getStocktakeNo().equals("ST-ROLLBACK")).count());

                var original = asActor(actor, () -> stocktakes.start("ST-REJECT", List.of(6L, 7L), null));
                asActor(actor, () -> stocktakes.count(original.getId(), 6L, 3L));
                asActor(actor, () -> stocktakes.count(original.getId(), 7L, 4L));
                var old = asActor(actor, () -> adjustments.proposeFromStocktake(original.getId(),
                        new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                                "ADJ-CANCEL", "cancel this proposal")));
                String oldPath = adjustmentPath + "/" + old.getId();
                assertEquals(403, managerHttp.write("POST", oldPath + "/cancel", java.util.Map.of("reason", "No")).statusCode());
                StaffManagementIT.expect(200, warehouseHttp.write("POST", oldPath + "/cancel", java.util.Map.of("reason", "Replace")));
                assertEquals("PENDING_APPROVAL", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class, original.getId()));
                var replacement = asActor(actor, () -> adjustments.proposeFromStocktake(original.getId(),
                        new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                                "ADJ-REPLACE", "replacement")));
                String rejectPath = adjustmentPath + "/" + replacement.getId() + "/reject";
                var request = java.util.Map.of("reason", "Miscount", "recountStocktakeNo", "ST-RECOUNT");
                assertEquals(400, managerHttp.write("POST", rejectPath, java.util.Map.of("reason", " ")).statusCode());
                assertEquals(403, warehouseHttp.write("POST", rejectPath, request).statusCode());
                assertEquals(403, managerHttp.send("POST", rejectPath, request, null).statusCode());
                assertEquals(409, managerHttp.write("POST",
                        adjustmentPath + "/" + httpProposal.get("id").asString() + "/reject", request).statusCode());

                db.execute("""
                        CREATE TRIGGER reject_audit_failure BEFORE INSERT ON inventory_adjustment_rejection
                        FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='controlled audit failure'
                        """);
                try {
                    assertThrows(DataAccessException.class, () -> asActor(manager, () -> adjustments.reject(
                            replacement.getId(), new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest(
                                    "Miscount", "ST-RECOUNT"))));
                } finally {
                    db.execute("DROP TRIGGER reject_audit_failure");
                }
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE stocktake_no='ST-RECOUNT'", Long.class));
                assertEquals("PENDING_APPROVAL", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class, original.getId()));
                assertEquals("PENDING", db.queryForObject("SELECT status FROM inventory_adjustment WHERE id=?", String.class, replacement.getId()));

                var rejected = StaffManagementIT.expect(200, managerHttp.write("POST", rejectPath, request));
                assertEquals("REJECTED", rejected.get("status").asString());
                assertEquals("Miscount", rejected.get("rejectionReason").asString());
                assertEquals("manager.stocktake", rejected.get("rejectedBy").asString());
                assertNotNull(java.time.Instant.parse(rejected.get("rejectedAt").asString()));
                String recountId = rejected.get("recountStocktakeId").asString();
                assertEquals("CANCELLED", db.queryForObject("SELECT status FROM stocktake WHERE id=?", String.class, original.getId()));
                assertEquals(List.of(6L), db.queryForList("SELECT product_id FROM stocktake_item WHERE stocktake_id=?", Long.class, recountId));
                assertEquals(2L, db.queryForObject("SELECT system_quantity FROM stocktake_item WHERE stocktake_id=?", Long.class, recountId));
                assertEquals(2L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=6", Long.class));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE product_id=6", Long.class));
                assertEquals(409, managerHttp.write("POST", rejectPath, request).statusCode());
                assertEquals(409, managerHttp.write("POST", adjustmentPath + "/" + replacement.getId() + "/approve", null).statusCode());
                assertEquals(409, warehouseHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-DUPLICATE", "productIds", List.of("6"))).statusCode());
                var recounted = StaffManagementIT.expect(200, warehouseHttp.write("POST",
                        stocktakePath + "/" + recountId + "/items/6/count", java.util.Map.of("countedQuantity", "2")));
                assertEquals("COMPLETED", recounted.get("status").asString());

                var race6 = pendingAdjustment(actor, stocktakes, adjustments, "TRANSFER", 6L, 3L);
                var transfer = race(List.of(
                        () -> asActor(manager, () -> adjustments.reject(race6, rejection("ST-TRANSFER-A"))).getStatus().name(),
                        () -> asActor(manager2, () -> adjustments.reject(race6, rejection("ST-TRANSFER-B"))).getStatus().name(),
                        () -> asActor(actor, () -> transactions.execute(status -> {
                            operations.applyPurchaseIn(purchaseItems.findById(5L).orElseThrow(), currentActor,
                                    java.time.LocalDateTime.now());
                            return "RECORDED";
                        }))));
                assertEquals(1L, transfer.stream().filter("REJECTED"::equals).count());
                assertEquals(2L, transfer.stream().filter("BUSINESS_CONFLICT"::equals).count());
                assertEquals(1L, db.queryForObject("SELECT COUNT(*) FROM inventory_adjustment_rejection WHERE adjustment_id=?",
                        Long.class, race6));
                assertEquals(0L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE product_id=6", Long.class));

                var race7 = pendingAdjustment(actor, stocktakes, adjustments, "DECISION", 7L, 5L);
                var decisions = race(List.of(
                        () -> asActor(manager, () -> adjustments.approve(race7)).getStatus().name(),
                        () -> asActor(manager2, () -> adjustments.reject(race7, rejection("ST-DECISION-RECOUNT"))).getStatus().name()));
                assertEquals(1L, decisions.stream().filter("BUSINESS_CONFLICT"::equals).count());
                boolean approved = decisions.contains("APPROVED");
                assertTrue(approved || decisions.contains("REJECTED"));
                assertEquals(approved ? 5L : 4L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=7", Long.class));
                assertEquals(approved ? 1L : 0L, db.queryForObject("SELECT COUNT(*) FROM inventory_transaction WHERE product_id=7", Long.class));
                assertEquals(approved ? 0L : 1L, db.queryForObject(
                        "SELECT COUNT(*) FROM inventory_adjustment_rejection WHERE adjustment_id=?", Long.class, race7));
            }
        }
    }

    private static void seed(JdbcTemplate db) {
        db.update("INSERT INTO category (id,code,name,is_active,created_at,updated_at) VALUES "
                + "(1,'STOCKTAKE','Stocktake fixture',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("""
                INSERT INTO product (id,sku,name,category_id,selling_price,min_stock_level,is_active,created_at,updated_at) VALUES
                (1,'ST-1','Product 1',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (2,'ST-2','Product 2',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (3,'ST-3','Product 3',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (4,'ST-4','Product 4',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (5,'ST-5','Product 5',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (6,'ST-6','Product 6',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (7,'ST-7','Product 7',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (8,'ST-8','Product 8',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (9,'ST-9','Product 9',1,100,0,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("""
                INSERT INTO inventory (product_id,quantity_on_hand,created_at,updated_at) VALUES
                (1,5,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),(2,8,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (4,3,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),(6,2,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (7,4,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),(8,4,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                (9,6,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("INSERT INTO supplier (id,code,name,is_active,created_at,updated_at) VALUES "
                + "(1,'ST-SUP','Stocktake fixture',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
        db.update("""
                INSERT INTO purchase (id,document_no,supplier_id,status,created_by,total_amount,created_at,updated_at)
                SELECT ids.id,ids.document_no,1,'DRAFT',u.id,0,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                FROM app_user u CROSS JOIN (
                  SELECT 1 id,'ST-PURCHASE-1' document_no UNION ALL
                  SELECT 2,'ST-PURCHASE-2' UNION ALL SELECT 3,'ST-PURCHASE-3' UNION ALL SELECT 4,'ST-PURCHASE-4'
                ) ids WHERE u.username='stocktake.fixture'
                """);
        db.update("""
                INSERT INTO purchase_item
                  (id,purchase_id,product_id,product_name_snapshot,sku_snapshot,quantity,unit_cost,line_total,created_at,updated_at)
                VALUES (1,1,1,'Product 1','ST-1',3,10,30,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (2,2,1,'Product 1','ST-1',2,10,20,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (3,3,8,'Product 8','ST-8',3,10,30,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (4,4,9,'Product 9','ST-9',1,10,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                       (5,1,6,'Product 6','ST-6',1,10,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("""
                INSERT INTO stocktake (id,stocktake_no,status,performed_by,started_at,completed_at,created_at,updated_at)
                SELECT 90,'ST-CLOSED','COMPLETED',id,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
                FROM app_user WHERE username='stocktake.fixture'
                """);
        db.update("""
                INSERT INTO stocktake_item
                  (stocktake_id,product_id,system_quantity,snapshot_at,counted_quantity,counted_at,created_at,updated_at)
                VALUES (90,8,3,UTC_TIMESTAMP(6),2,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
    }

    private static long pendingAdjustment(Authentication actor, StocktakeService stocktakes,
            InventoryAdjustmentService adjustments, String suffix, long product, long counted) throws Exception {
        var source = asActor(actor, () -> stocktakes.start("ST-" + suffix, List.of(product), null));
        asActor(actor, () -> stocktakes.count(source.getId(), product, counted));
        return asActor(actor, () -> adjustments.proposeFromStocktake(source.getId(),
                new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest(
                        "ADJ-" + suffix, "Controlled race"))).getId();
    }

    private static com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest
            rejection(String recountNo) {
        return new com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest(
                "Controlled recount", recountNo);
    }

    private static List<String> race(List<Callable<String>> actions) throws Exception {
        var ready = new CountDownLatch(actions.size());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(actions.size())) {
            var futures = actions.stream().map(action -> executor.submit(() -> {
                ready.countDown();
                assertTrue(start.await(10, TimeUnit.SECONDS));
                try {
                    return action.call();
                } catch (BusinessException failure) {
                    return failure.code().name();
                }
            })).toList();
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
                start.countDown();
                var outcomes = new java.util.ArrayList<String>();
                for (var future : futures) outcomes.add(future.get(20, TimeUnit.SECONDS));
                return outcomes;
            } finally {
                start.countDown();
                executor.shutdownNow();
            }
        }
    }

    private static Authentication authenticate(AuthenticationManager manager) {
        return authenticate(manager, "stocktake.fixture");
    }

    private static Authentication authenticate(AuthenticationManager manager, String username) {
        return manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                username, StaffManagementIT.PASSWORD));
    }

    private static String concurrentApprove(Authentication actor, InventoryAdjustmentService adjustments,
            long adjustmentId, CountDownLatch ready, CountDownLatch release) throws Exception {
        ready.countDown();
        assertTrue(release.await(10, TimeUnit.SECONDS));
        try { return asActor(actor, () -> { adjustments.approve(adjustmentId); return "APPROVED"; }); }
        catch (BusinessException error) { return error.code().name(); }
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
