package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.sales.service.PaymentService;
import com.computerstore.computer_store_backend.sales.service.RefundService;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import static org.junit.jupiter.api.Assertions.*;

class SalesPolicyIT {
    @TempDir Path directory;

    @Test void approvedMatrixScopeAndRefundGatesUseMigratedMysqlGrants() throws Exception {
        try (var mysql = SupplierPermissionRolloutIT.DisposableMysql.start(
                Path.of(System.getProperty("csm.mysql.home")), directory)) {
            var db = ReportsOverviewIT.initializeWithoutFlyway(mysql);
            db.execute("ALTER TABLE app_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0");
            var release = Flyway.configure().dataSource(db.getDataSource()).locations("classpath:operations/release/v1")
                    .baselineVersion("12").baselineOnMigrate(true).load();
            release.migrate();
            StaffManagementIT.fixture(db,"policy.sales","SALES_STAFF");
            StaffManagementIT.fixture(db,"policy.manager","MANAGER");
            StaffManagementIT.fixture(db,"policy.admin","ADMIN");
            StaffManagementIT.fixture(db,"policy.warehouse","WAREHOUSE_STAFF");
            ReportsOverviewIT.seed(db);
            long salesId = db.queryForObject("SELECT id FROM app_user WHERE username='policy.sales'",Long.class);
            long managerId = db.queryForObject("SELECT id FROM app_user WHERE username='policy.manager'",Long.class);
            db.update("""
                    INSERT INTO sales_order(id,order_no,status,created_by,confirmed_by,confirmed_at,total_amount,created_at,updated_at)
                    VALUES(1,'POLICY-1','CONFIRMED',?,?,UTC_TIMESTAMP(6),100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)),
                          (2,'POLICY-2','CONFIRMED',?,?,UTC_TIMESTAMP(6),100,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    """,salesId,salesId,managerId,managerId);
            db.update("""
                    INSERT INTO sales_order(id,order_no,status,created_by,confirmed_by,confirmed_at,total_amount,created_at,updated_at)
                    SELECT 4,'POLICY-HTTP','CONFIRMED',created_by,confirmed_by,confirmed_at,total_amount,created_at,updated_at
                    FROM sales_order WHERE id=1
                    """);
            var before = db.queryForList("SELECT * FROM permission ORDER BY id");
            var originalGrants = db.queryForList("SELECT * FROM role_permission ORDER BY id");
            db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('SALE_COMPLETE','Conflict',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            var conflictSnapshot = db.queryForList("SELECT * FROM permission ORDER BY id");
            assertThrows(org.springframework.jdbc.datasource.init.ScriptException.class, () -> script(db, 16));
            assertEquals(conflictSnapshot, db.queryForList("SELECT * FROM permission ORDER BY id"));
            db.update("DELETE FROM permission WHERE code='SALE_COMPLETE'");
            var rollout = Flyway.configure().dataSource(db.getDataSource())
                    .locations("classpath:operations/release/v1","classpath:operations/salespolicy/v1").load();
            assertEquals(3,rollout.migrate().migrationsExecuted);
            rollout.validate();
            assertEquals(886683154, rollout.info().all()[4].getResolvedChecksum());
            assertEquals(781752451, rollout.info().all()[5].getResolvedChecksum());
            assertEquals("18",rollout.info().all()[6].getVersion().getVersion());
            assertEquals(0,rollout.migrate().migrationsExecuted);
            var permissionsSnapshot = db.queryForList("SELECT * FROM permission ORDER BY id");
            var grantsSnapshot = db.queryForList("SELECT * FROM role_permission ORDER BY id");
            assertTrue(grantsSnapshot.containsAll(originalGrants));
            assertEquals(8, permissionsSnapshot.size() - before.size());
            assertEquals(Set.of("SALE_COMPLETE", "SALE_CANCEL", "RETURN_CREATE", "RETURN_UPDATE",
                    "RETURN_CONFIRM", "RETURN_CANCEL", "REFUND_CREATE", "SALE_READ"),
                    permissionsSnapshot.stream().filter(row -> !before.contains(row))
                            .map(row -> (String) row.get("code")).collect(java.util.stream.Collectors.toSet()));
            script(db, 16);
            script(db, 17);
            script(db, 18);
            assertEquals(permissionsSnapshot, db.queryForList("SELECT * FROM permission ORDER BY id"));
            assertEquals(grantsSnapshot, db.queryForList("SELECT * FROM role_permission ORDER BY id"));
            db.update("""
                    INSERT INTO role_permission(role_id,permission_id,created_at)
                    SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p
                    WHERE r.code='ADMIN' AND p.code='SALE_COMPLETE'
                    """);
            var forbiddenSnapshot = db.queryForList("SELECT * FROM role_permission ORDER BY id");
            assertThrows(org.springframework.jdbc.datasource.init.ScriptException.class, () -> script(db, 17));
            assertEquals(forbiddenSnapshot, db.queryForList("SELECT * FROM role_permission ORDER BY id"));
            db.update("""
                    DELETE rp FROM role_permission rp JOIN app_role r ON r.id=rp.role_id
                    JOIN permission p ON p.id=rp.permission_id WHERE r.code='ADMIN' AND p.code='SALE_COMPLETE'
                    """);
            assertEquals(before,db.queryForList("SELECT * FROM permission WHERE id<=? ORDER BY id",before.size()));
            Set<String> codes = Set.of("SALE_COMPLETE","SALE_CANCEL","PAYMENT_READ","PAYMENT_CREATE","SALE_READ",
                    "RETURN_CREATE","RETURN_UPDATE","RETURN_CONFIRM","RETURN_CANCEL","REFUND_CREATE");
            var pairs=db.queryForList("""
                    SELECT CONCAT(r.code,':',p.code) FROM role_permission rp
                    JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id
                    """,String.class);
            assertEquals(19, pairs.stream().filter(pair -> codes.contains(pair.substring(pair.indexOf(':') + 1))).count());
            for(var role: List.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF")) {
                for(var code:codes) assertEquals(role.equals("MANAGER")
                        || role.equals("SALES_STAFF") && !code.equals("RETURN_CONFIRM"),pairs.contains(role+":"+code));
            }
            try(var app=SpringApplication.run(ComputerStoreBackendApplication.class,
                    "--spring.datasource.url="+mysql.dataSource(ReportsOverviewIT.SCHEMA).getURL(),
                    "--spring.datasource.username=root","--spring.datasource.password=",
                    "--spring.flyway.enabled=false","--spring.jpa.hibernate.ddl-auto=validate",
                    "--csm.payment.enabled=true",
                    "--server.address=127.0.0.1","--server.port=0","--logging.level.root=WARN")) {
                int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
                StaffManagementIT.expect(401,new StaffManagementIT.Session(port).read("/api/v1/sales-orders/1/payments"));
                var auth=app.getBean(AuthenticationManager.class);
                var policy=app.getBean(PermissionPolicy.class);
                var payment=app.getBean(PaymentService.class);
                var refund=app.getBean(RefundService.class);
                var tx=new TransactionTemplate(app.getBean(PlatformTransactionManager.class));
                tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
                for(var role: List.of("admin","manager","sales","warehouse")){
                    var browser=new StaffManagementIT.Session(port);
                    browser.login("policy."+role);
                    boolean paymentRole=role.equals("manager") || role.equals("sales");
                    var advertised=StaffManagementIT.expect(200,browser.read("/api/v1/auth/ui-capabilities")).get("permissions");
                    var capabilitySet=new java.util.HashSet<String>();
                    advertised.forEach(value -> capabilitySet.add(value.asString()));
                    assertEquals(paymentRole,capabilitySet.contains("SALE_READ"));
                    assertEquals(paymentRole,capabilitySet.contains("PAYMENT_CREATE"));
                    assertEquals(paymentRole,capabilitySet.contains("PAYMENT_READ"));
                    var projection=StaffManagementIT.expect(paymentRole?200:403,browser.read("/api/v1/sales-orders/1/payments"));
                    if(paymentRole) {
                        assertFalse(projection.has("createdBy"));
                        assertFalse(projection.has("customer"));
                    }
                    StaffManagementIT.expect(role.equals("manager")?200:403,browser.read("/api/v1/sales-orders/2/payments"));
                    StaffManagementIT.expect(role.equals("manager")||role.equals("sales")?200:403,
                            browser.read("/api/v1/sales-orders/1"));
                    var ordersPage=browser.read("/api/v1/sales-orders?page=0&size=20");
                    if(role.equals("manager")) assertEquals(3,StaffManagementIT.expect(200,ordersPage)
                            .get("totalElements").asInt());
                    else if(role.equals("sales")) assertEquals(3,StaffManagementIT.expect(200,ordersPage)
                            .get("totalElements").asInt());
                    else StaffManagementIT.expect(403,ordersPage);
                    var token=auth.authenticate(UsernamePasswordAuthenticationToken.unauthenticated("policy."+role,StaffManagementIT.PASSWORD));
                    SecurityContextHolder.getContext().setAuthentication(token);
                    try {
                        for(var code:codes){
                            boolean permitted=role.equals("manager") || role.equals("sales")&&!code.equals("RETURN_CONFIRM");
                            if(permitted) policy.requireSalesDocumentScope(code,role.equals("sales")?salesId:managerId);
                            else assertThrows(BusinessException.class,()->policy.requireSalesDocumentScope(code,salesId));
                        }
                        if(role.equals("manager")){
                            var body=java.util.Map.of("amount","1","method","CASH");
                            String path="/api/v1/sales-orders/4/payments";
                            StaffManagementIT.expect(403,browser.send("POST",path,body,null));
                            var request=java.net.http.HttpRequest.newBuilder(browser.request("POST",path,body,browser.csrf()),
                                    (name,value)->true).header("Idempotency-Key",java.util.UUID.randomUUID().toString()).build();
                            StaffManagementIT.expect(201,browser.client.send(request,java.net.http.HttpResponse.BodyHandlers.ofString()));
                            policy.requireSalesDocumentScope("RETURN_CONFIRM",managerId,managerId);
                            policy.requireSalesDocumentScope("RETURN_CONFIRM",salesId,salesId);
                            var key=java.util.UUID.randomUUID();
                            payment.recordPayment(1,"20",PaymentMethod.CASH,key);
                            assertTrue(payment.recordPayment(1,"20",PaymentMethod.CASH,key).replayed());
                            assertEquals("20",payment.history(1,0,20).paidAmount());
                            db.update("""
                                    DELETE rp FROM role_permission rp JOIN app_role r ON r.id=rp.role_id
                                    JOIN permission p ON p.id=rp.permission_id WHERE r.code='MANAGER' AND p.code='REFUND_CREATE'
                                    """);
                            assertThrows(BusinessException.class,()->tx.execute(status->refund.refundForCancellation(1,"Cancel")));
                            assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM payment_refund",Long.class));
                            assertTrue(tx.execute(status->refund.refundForCancellation(2,"No money")).isEmpty());
                            db.update("""
                                    INSERT INTO role_permission(role_id,permission_id,created_at)
                                    SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p
                                    WHERE r.code='MANAGER' AND p.code='REFUND_CREATE'
                                    """);
                            tx.execute(status->{refund.refundForCancellation(1,"Rollback");status.setRollbackOnly();return null;});
                            assertEquals(0L,db.queryForObject("SELECT COUNT(*) FROM payment_refund",Long.class));
                            assertEquals("20",tx.execute(status->refund.refundForCancellation(1,"Cancel")).getFirst().amount());
                            // The return creator is this Manager; the sale belongs to Sales.
                            db.update("""
                                    INSERT INTO sales_order(id,order_no,status,created_by,confirmed_by,confirmed_at,completed_by,completed_at,total_amount,created_at,updated_at)
                                    VALUES(3,'POLICY-RETURN','COMPLETED',?,?,UTC_TIMESTAMP(6),?,UTC_TIMESTAMP(6),50,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                                    """,salesId,salesId,salesId);
                            db.update("""
                                    INSERT INTO sales_order_item(id,order_id,product_id,sku_snapshot,product_name_snapshot,quantity,unit_price,line_total,created_at,updated_at)
                                    SELECT 3,3,id,sku,name,1,50,50,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) FROM product WHERE sku='P1'
                                    """);
                            db.update("""
                                    INSERT INTO sales_return(id,return_no,order_id,status,reason,created_by,created_at,updated_at)
                                    VALUES(3,'POLICY-RETURN',3,'DRAFT','Approved return',?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                                    """,managerId);
                            db.update("""
                                    INSERT INTO sales_return_item(return_id,sales_order_item_id,quantity,restock_quantity,unit_refund_amount,created_at,updated_at)
                                    VALUES(3,3,1,0,50,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                                    """);
                            payment.recordPayment(3,"50",PaymentMethod.CARD,java.util.UUID.randomUUID());
                            long paymentId=db.queryForObject("SELECT id FROM payment WHERE order_id=3",Long.class);
                            assertEquals("50",tx.execute(status->refund.refundForReturn(3,3,
                                    List.of(new RefundService.Allocation(paymentId,"50")))).getFirst().amount());
                            assertEquals(managerId,db.queryForObject("SELECT refunded_by FROM payment_refund WHERE return_id=3",Long.class));
                            assertNotNull(db.queryForObject("SELECT refunded_at FROM payment_refund WHERE return_id=3",java.sql.Timestamp.class));
                        } else if(role.equals("sales")){
                            assertThrows(BusinessException.class,()->payment.history(2,0,20));
                            assertThrows(BusinessException.class,()->policy.requireSalesDocumentScope("RETURN_UPDATE",salesId,managerId));
                        }
                    } finally {SecurityContextHolder.clearContext();}
                }
            }
        }
    }

    private static void script(org.springframework.jdbc.core.JdbcTemplate db, int version) throws Exception {
        String file = switch (version) {
            case 16 -> "V16__register_sales_return_permissions.sql";
            case 17 -> "V17__grant_sales_return_permissions.sql";
            case 18 -> "V18__grant_sales_order_read_scope.sql";
            default -> throw new IllegalArgumentException("Unexpected sales policy migration.");
        };
        try(var connection=db.getDataSource().getConnection()) {
            org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(connection,
                    new org.springframework.core.io.ClassPathResource("operations/salespolicy/v1/"+file));
        }
    }
}
