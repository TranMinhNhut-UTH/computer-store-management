package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.service.InventoryLifecycleService;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsServiceImpl;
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
            seed(db);
            var source = mysql.dataSource(ReportsOverviewIT.SCHEMA);
            try (var app = SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url=" + source.getURL(), "--spring.datasource.username=root",
                    "--spring.datasource.password=", "--spring.flyway.enabled=false", "--spring.jpa.hibernate.ddl-auto=validate",
                    "--server.address=127.0.0.1", "--server.port=0", "--logging.level.root=WARN")) {
                var stocktakes = app.getBean(StocktakeService.class);
                var operations = app.getBean(InventoryOperationsServiceImpl.class);
                var stocktakeItems = app.getBean(StocktakeItemRepository.class);
                var stocktakeRepository = app.getBean(StocktakeRepository.class);
                var purchaseItems = app.getBean(PurchaseItemRepository.class);
                var authentication = app.getBean(AuthenticationManager.class);
                Authentication actor = authenticate(authentication);
                long actorId = db.queryForObject("SELECT id FROM app_user WHERE username='stocktake.fixture'", Long.class);
                CurrentActor currentActor = new CurrentActor(actorId, "stocktake.fixture");
                var transactions = new TransactionTemplate(app.getBean(PlatformTransactionManager.class));

                // Real HTTP/filter-chain coverage: anonymous is 401, manager is read-only,
                // Warehouse can start and count.
                int port = ((org.springframework.boot.web.server.context.WebServerApplicationContext) app)
                        .getWebServer().getPort();
                String stocktakePath = "/api/v1/stocktakes";
                assertEquals(401, new StaffManagementIT.Session(port).read(stocktakePath).statusCode());
                var warehouseHttp = new StaffManagementIT.Session(port);
                warehouseHttp.login("stocktake.fixture");
                var managerHttp = new StaffManagementIT.Session(port);
                managerHttp.login("manager.stocktake");
                StaffManagementIT.expect(200, warehouseHttp.read(stocktakePath));
                StaffManagementIT.expect(403, managerHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-MANAGER-DENIED", "productIds", List.of("9"))));
                assertEquals(403, warehouseHttp.send("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-CSRF-DENIED", "productIds", List.of("9")), null).statusCode());
                assertEquals(400, warehouseHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-NUMERIC-ID", "productIds", List.of(9))).statusCode());
                var httpStarted = StaffManagementIT.expect(201, warehouseHttp.write("POST", stocktakePath,
                        java.util.Map.of("stocktakeNo", "ST-HTTP", "productIds", List.of("9"))));
                String httpStocktakeId = httpStarted.get("id").asString();
                assertEquals("6", httpStarted.get("items").get(0).get("systemQuantity").asString());
                assertEquals(400, warehouseHttp.write("POST", stocktakePath + "/" + httpStocktakeId + "/items/9/count",
                        java.util.Map.of("countedQuantity", 7)).statusCode());
                var httpCounted = StaffManagementIT.expect(200, warehouseHttp.write("POST",
                        stocktakePath + "/" + httpStocktakeId + "/items/9/count",
                        java.util.Map.of("countedQuantity", "6")));
                assertEquals("COMPLETED", httpCounted.get("status").asString());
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
                asActor(actor, () -> stocktakes.count(exact.getId(), 9L, 6L));
                asActor(actor, () -> transactions.execute(status -> {
                    operations.applyPurchaseIn(purchaseItems.findById(4L).orElseThrow(), currentActor,
                            java.time.LocalDateTime.now());
                    return null;
                }));
                assertEquals(7L, db.queryForObject("SELECT quantity_on_hand FROM inventory WHERE product_id=9", Long.class));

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
            }
        }
    }

    private static void seed(JdbcTemplate db) {
        db.update("""
                INSERT INTO permission (code,name,created_at,updated_at) VALUES
                ('STOCKTAKE_READ','STOCKTAKE_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                ('STOCKTAKE_START','STOCKTAKE_START',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                ('STOCKTAKE_COUNT','STOCKTAKE_COUNT',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """);
        db.update("""
                INSERT INTO role_permission (role_id,permission_id,created_at)
                SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p
                WHERE (r.code='WAREHOUSE_STAFF' AND p.code IN
                    ('STOCKTAKE_READ','STOCKTAKE_START','STOCKTAKE_COUNT'))
                   OR (r.code='MANAGER' AND p.code IN ('STOCKTAKE_READ'))
                """);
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
                       (4,4,9,'Product 9','ST-9',1,10,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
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

    private static Authentication authenticate(AuthenticationManager manager) {
        return authenticate(manager, "stocktake.fixture");
    }

    private static Authentication authenticate(AuthenticationManager manager, String username) {
        return manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(
                username, StaffManagementIT.PASSWORD));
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
