package com.computerstore.computer_store_backend.partners;

import com.computerstore.computer_store_backend.operations.runtime.v1.*;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

class RuntimePermissionIT {
    @TempDir Path directory;
    @Test void realMysqlConflictsRollbackIdempotencyAndFourRoleSecurity() throws Exception {
        try(var mysql=SupplierPermissionRolloutIT.DisposableMysql.start(Path.of(System.getProperty("csm.mysql.home")),directory)) {
            var server=new JdbcTemplate(mysql.dataSource(""));mysql.verifyTarget(server);
            server.execute("CREATE DATABASE "+ReportsOverviewIT.SCHEMA);
            var source=mysql.dataSource(ReportsOverviewIT.SCHEMA);var db=new JdbcTemplate(source);
            String[] locations={"classpath:db/migration","classpath:operations/session/v1","classpath:operations/release/v1","classpath:operations/salespolicy/v1"};
            var base=Flyway.configure().dataSource(source).locations(locations).cleanDisabled(true).target("18").load();
            assertEquals(8,base.migrate().migrationsExecuted); // Real V1/V12-V18; no invented V2-V11 history.
            assertThrows(Exception.class,()->{try(var c=source.getConnection()){RuntimePermissionMigrationRunner.verifyHistory(c,18);}});
            for(String pair:RuntimePermissionMigrationRunner.approvedGrants())if(!V19__reconcile_foundational_permissions.PAIRS.contains(pair)) {
                String[] v=pair.split(":");
                db.update("INSERT INTO permission(code,name,created_at,updated_at) SELECT ?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) WHERE NOT EXISTS(SELECT 1 FROM permission WHERE code=?)",v[1],v[1],v[1]);
                db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code=? AND p.code=? AND NOT EXISTS(SELECT 1 FROM role_permission rp WHERE rp.role_id=r.id AND rp.permission_id=p.id)",v[0],v[1]);
            }
            var baseline=snapshot(db);
            db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('INVENTORY_READ','Conflict',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            var before=snapshot(db);assertThrows(Exception.class,()->apply(source));assertEquals(before,snapshot(db));db.update("DELETE FROM permission WHERE code='INVENTORY_READ'");
            db.update("UPDATE app_role SET code='UNKNOWN_FIXTURE' WHERE code='WAREHOUSE_STAFF'");
            before=snapshot(db);assertThrows(Exception.class,()->apply(source));assertEquals(before,snapshot(db));db.update("UPDATE app_role SET code='WAREHOUSE_STAFF' WHERE code='UNKNOWN_FIXTURE'");
            db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('RETURN_READ','RETURN_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code='WAREHOUSE_STAFF' AND p.code='RETURN_READ'");
            before=snapshot(db);assertThrows(Exception.class,()->apply(source));assertEquals(before,snapshot(db));
            db.update("DELETE rp FROM role_permission rp JOIN permission p ON p.id=rp.permission_id WHERE p.code='RETURN_READ'");db.update("DELETE FROM permission WHERE code='RETURN_READ'");assertEquals(baseline,snapshot(db));
            db.execute("""
                CREATE TRIGGER fail_v19 BEFORE INSERT ON role_permission FOR EACH ROW
                BEGIN
                  IF (SELECT code FROM app_role WHERE id=NEW.role_id)='MANAGER'
                  AND EXISTS(SELECT 1 FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id WHERE r.code='ADMIN' AND p.code='INVENTORY_READ')
                  AND (SELECT COUNT(*) FROM permission WHERE code IN ('INVENTORY_READ','INVENTORY_LEDGER_READ','PURCHASE_READ','PURCHASE_CREATE','PURCHASE_UPDATE','PURCHASE_CONFIRM','PURCHASE_CANCEL','SALE_CREATE','SALE_UPDATE','SALE_CONFIRM','RETURN_READ'))=11
                  THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V19 injected after real writes'; END IF;
                END
                """);
            var error=assertThrows(Exception.class,()->apply(source));assertTrue(error.toString().contains("V19 injected after real writes"));assertEquals(baseline,snapshot(db));db.execute("DROP TRIGGER fail_v19");
            db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('INVENTORY_READ','INVENTORY_READ','2026-01-01','2026-01-01')");
            db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,'2026-01-01' FROM app_role r JOIN permission p WHERE r.code='ADMIN' AND p.code='INVENTORY_READ'");
            var compatible=snapshot(db);
            var flyway=Flyway.configure().dataSource(source).locations(locations).javaMigrations(new V19__reconcile_foundational_permissions()).cleanDisabled(true).target("19").load();
            var validationSnapshot=snapshot(db);
            var validation=flyway.validateWithResult();
            assertFalse(validation.validationSuccessful,"Standalone validate must reproduce the pre-rollout failure");
            assertEquals(1,validation.invalidMigrations.size());assertEquals("19",validation.invalidMigrations.getFirst().version);
            assertEquals(org.flywaydb.core.api.CoreErrorCode.RESOLVED_VERSIONED_MIGRATION_NOT_APPLIED,validation.invalidMigrations.getFirst().errorDetails.errorCode);
            assertEquals(validationSnapshot,snapshot(db),"Standalone validation must not perform migration DML");
            assertEquals("V19 VALIDATION version=19 code=RESOLVED_VERSIONED_MIGRATION_NOT_APPLIED\n",RuntimePermissionMigrationRunner.sanitizedValidation(validation));
            System.out.println("REPRODUCED: standalone validate rejects pending V19, no permission/grant/history changes");
            RuntimePermissionMigrationRunner.migrateV19(flyway);flyway.validate();
            assertEquals(-1747038565,db.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='19' AND success=1",Integer.class));
            try(var c=source.getConnection()){RuntimePermissionMigrationRunner.verifyGrants(c,true);}
            assertTrue(snapshot(db).get("permission").containsAll(compatible.get("permission")));assertTrue(snapshot(db).get("role_permission").containsAll(compatible.get("role_permission")));
            var complete=snapshot(db);assertEquals(0,flyway.migrate().migrationsExecuted);apply(source);assertEquals(complete,snapshot(db));
            for(String role:List.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF"))StaffManagementIT.fixture(db,"v19."+role.toLowerCase(Locale.ROOT),role);
            db.update("INSERT INTO category (id,code,name,created_at,updated_at) VALUES (901,'SEARCH','Search fixture',NOW(6),NOW(6))");
            db.update("""
                INSERT INTO product (id,sku,name,category_id,selling_price,is_active,min_stock_level,created_at,updated_at)
                VALUES (901,'CPU-1','Linh kiện',901,1,TRUE,2,NOW(6),NOW(6)),
                       (902,'MEM-2','CPU phụ kiện',901,1,TRUE,2,NOW(6),NOW(6)),
                       (903,'CPU-3','Sản phẩm ẩn',901,1,FALSE,2,NOW(6),NOW(6)),
                       (904,'USB-4','Bộ chuyển',901,1,TRUE,2,NOW(6),NOW(6))
                """);
            db.update("""
                INSERT INTO inventory (product_id,quantity_on_hand,created_at,updated_at)
                VALUES (901,0,NOW(6),NOW(6)), (902,5,NOW(6),NOW(6)), (903,0,NOW(6),NOW(6)), (904,1,NOW(6),NOW(6))
                """);
            try(var app=StaffManagementIT.runApp(mysql,0)) {
                int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
                StaffManagementIT.expect(401,new StaffManagementIT.Session(port).read("/api/v1/inventory/balances"));
                for(String role:List.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF")) {
                    var session=new StaffManagementIT.Session(port);session.login("v19."+role.toLowerCase(Locale.ROOT));
                    String balances = "/api/v1/inventory/balances";
                    assertEquals(3, StaffManagementIT.expect(200,session.read(balances)).get("totalElements").asInt());
                    var matches = StaffManagementIT.expect(200,session.read(balances+"?q=cpu&size=1&page=1"));
                    assertEquals(2, matches.get("totalElements").asInt());
                    assertEquals("MEM-2", matches.get("items").get(0).get("sku").asText());
                    for (String filter : List.of("LOW", "OUT")) {
                        var filtered = StaffManagementIT.expect(200,session.read(balances+"?q=cpu&filter="+filter));
                        assertEquals(1, filtered.get("totalElements").asInt());
                        assertEquals("CPU-1", filtered.get("items").get(0).get("sku").asText());
                    }
                    boolean warehouseRead=role.equals("MANAGER")||role.equals("WAREHOUSE_STAFF");
                    StaffManagementIT.expect(warehouseRead?200:403,session.read("/api/v1/inventory/movements"));
                    StaffManagementIT.expect(warehouseRead?200:403,session.read("/api/v1/purchases"));
                    StaffManagementIT.expect(role.equals("MANAGER")?200:403,session.read("/api/v1/reports/overview"));
                    StaffManagementIT.expect(404,session.read("/api/v1/reports/inventory/products/999999"));
                    var caps=StaffManagementIT.expect(200,session.read("/api/v1/auth/ui-capabilities")).get("permissions");var codes=new HashSet<String>();caps.forEach(x->codes.add(x.asString()));
                    assertTrue(codes.contains("INVENTORY_READ"));for(String pair:V19__reconcile_foundational_permissions.PAIRS){String[] v=pair.split(":");if(v[0].equals(role))assertTrue(codes.contains(v[1]),pair);}
                    assertEquals(role.equals("MANAGER")||role.equals("SALES_STAFF"),codes.contains("RETURN_READ"));assertEquals(role.equals("WAREHOUSE_STAFF"),codes.contains("PURCHASE_CREATE"));assertEquals(role.equals("SALES_STAFF"),codes.contains("SALE_CREATE"));
                }
            }
        }
    }
    private static void apply(javax.sql.DataSource source) throws Exception {
        try(var c=source.getConnection()){c.setAutoCommit(false);try{V19__reconcile_foundational_permissions.apply(c);c.commit();}catch(Exception failure){c.rollback();throw failure;}}
    }
    private static Map<String,List<Map<String,Object>>> snapshot(JdbcTemplate db) {
        var result=new TreeMap<String,List<Map<String,Object>>>();for(String table:List.of("app_role","permission","role_permission","app_user","user_role","flyway_schema_history"))result.put(table,db.queryForList("SELECT * FROM "+table+" ORDER BY 1"));return result;
    }
}
