package com.computerstore.computer_store_backend.partners;
import com.computerstore.computer_store_backend.operations.runtime.v1.*;
import com.computerstore.computer_store_backend.operations.finalpolicy.v1.*;
import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.SpringApplication;
import static org.junit.jupiter.api.Assertions.*;

class FinalPolicyIT {
 @TempDir Path directory;
 @Test void finalGrantsAndThreeFeaturesEnforceRealSecurityAndReadScopes()throws Exception {
  try(var mysql=SupplierPermissionRolloutIT.DisposableMysql.start(Path.of(System.getProperty("csm.mysql.home")),directory)) {
   var server=new JdbcTemplate(mysql.dataSource(""));mysql.verifyTarget(server);server.execute("CREATE DATABASE "+ReportsOverviewIT.SCHEMA);
   var source=mysql.dataSource(ReportsOverviewIT.SCHEMA);var db=new JdbcTemplate(source);
   String[] locations={"classpath:db/migration","classpath:operations/session/v1","classpath:operations/release/v1","classpath:operations/salespolicy/v1"};
   var before20=Flyway.configure().dataSource(source).locations(locations).javaMigrations(new V19__reconcile_foundational_permissions()).target("19").cleanDisabled(true).load();
   assertEquals(9,before20.migrate().migrationsExecuted); // Actual V1/V12-V19; no false V2-V11 history.
   for(String pair:RuntimePermissionMigrationRunner.approvedGrants()) {
    String[] x=pair.split(":");
    db.update("INSERT INTO permission(code,name,created_at,updated_at) SELECT ?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) WHERE NOT EXISTS(SELECT 1 FROM permission WHERE code=?)",x[1],x[1],x[1]);
    db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code=? AND p.code=? AND NOT EXISTS(SELECT 1 FROM role_permission rp WHERE rp.role_id=r.id AND rp.permission_id=p.id)",x[0],x[1]);
   }
   var original=snapshot(db);
   db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('ROLE_READ','Conflict',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
   var conflict=snapshot(db);assertThrows(Exception.class,()->apply(source));assertEquals(conflict,snapshot(db));db.update("DELETE FROM permission WHERE code='ROLE_READ'");
   db.update("INSERT INTO permission(code,name,created_at,updated_at) VALUES('REFUND_READ','REFUND_READ',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
   db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code='WAREHOUSE_STAFF' AND p.code='REFUND_READ'");
   conflict=snapshot(db);assertThrows(Exception.class,()->apply(source));assertEquals(conflict,snapshot(db));
   db.update("DELETE rp FROM role_permission rp JOIN permission p ON p.id=rp.permission_id WHERE p.code='REFUND_READ'");db.update("DELETE FROM permission WHERE code='REFUND_READ'");
   assertEquals(original,snapshot(db));
   db.execute("""
    CREATE TRIGGER fail_v20 BEFORE INSERT ON role_permission FOR EACH ROW
    BEGIN
     IF (SELECT code FROM app_role WHERE id=NEW.role_id)='MANAGER'
     AND EXISTS(SELECT 1 FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id WHERE r.code='ADMIN' AND p.code='ROLE_READ')
     AND (SELECT COUNT(*) FROM permission WHERE code IN ('ROLE_READ','PERMISSION_READ','CUSTOMER_DEACTIVATE','REFUND_READ'))=4
     THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='V20 after registration and grants'; END IF;
    END
    """);
   var failure=assertThrows(Exception.class,()->apply(source));assertTrue(failure.toString().contains("V20 after registration and grants"));assertEquals(original,snapshot(db));db.execute("DROP TRIGGER fail_v20");
   var flyway=Flyway.configure().dataSource(source).locations(locations).javaMigrations(new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions()).target("20").cleanDisabled(true).load();
   FinalPolicyMigrationRunner.migrateV20(flyway);flyway.validate();
   try(var c=source.getConnection()){FinalPolicyMigrationRunner.verifyGrants(c,true);}
   assertEquals(-63371400,db.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='20' AND success=1",Integer.class));
   var migrated=snapshot(db);apply(source);assertEquals(migrated,snapshot(db));assertEquals(0,flyway.migrate().migrationsExecuted);
   assertTrue(migrated.get("permission").containsAll(original.get("permission")));assertTrue(migrated.get("role_permission").containsAll(original.get("role_permission")));assertTrue(migrated.get("flyway_schema_history").containsAll(original.get("flyway_schema_history")));
   for(String role:List.of("admin:ADMIN","manager:MANAGER","sales:SALES_STAFF","other:SALES_STAFF","warehouse:WAREHOUSE_STAFF")){String[] x=role.split(":");StaffManagementIT.fixture(db,"final."+x[0],x[1]);}
   long sales=user(db,"sales"),other=user(db,"other"),manager=user(db,"manager");
   // Projection-only refund fixtures; this test does not claim to re-test refund writer workflows.
   refundFixtures(db,sales,other,manager);
   try(var app=SpringApplication.run(ComputerStoreBackendApplication.class,"--spring.datasource.url="+source.getURL(),"--spring.datasource.username=root","--spring.datasource.password=","--spring.flyway.enabled=false","--spring.jpa.hibernate.ddl-auto=validate","--csm.staff-management.enabled=true","--csm.payment.enabled=true","--server.address=127.0.0.1","--server.port=0","--logging.level.root=WARN")) {
    int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();
    var anon=new StaffManagementIT.Session(port);StaffManagementIT.expect(401,anon.read("/api/v1/roles"));StaffManagementIT.expect(401,anon.read("/api/v1/sales-orders/100/refunds"));
    Map<String,StaffManagementIT.Session> sessions=new HashMap<>();
    for(String actor:List.of("admin","manager","sales","other","warehouse")){var session=new StaffManagementIT.Session(port);session.login("final."+actor);sessions.put(actor,session);
     StaffManagementIT.expect(actor.equals("admin")?200:403,session.read("/api/v1/roles"));
     var caps=StaffManagementIT.expect(200,session.read("/api/v1/auth/ui-capabilities")).get("permissions");var advertised=new HashSet<String>();caps.forEach(x->advertised.add(x.asString()));
     assertEquals(actor.equals("admin"),advertised.contains("ROLE_READ"));assertEquals(actor.equals("admin"),advertised.contains("PERMISSION_READ"));assertEquals(actor.equals("manager"),advertised.contains("CUSTOMER_DEACTIVATE"));assertEquals(actor.equals("manager")||actor.equals("sales")||actor.equals("other"),advertised.contains("REFUND_READ"));
     var catalog=StaffManagementIT.expect(actor.equals("admin")?200:403,session.read("/api/v1/permissions"));if(actor.equals("admin")){assertEquals(60,catalog.get("items").size());assertFalse(catalog.toString().contains("password"));}
     StaffManagementIT.expect(403,session.write("POST","/api/v1/roles",Map.of("code","EXTRA")));
     StaffManagementIT.expect(actor.equals("manager")||actor.equals("sales")?200:403,session.read("/api/v1/sales-orders/100/refunds"));
    }
    var moneyBefore=db.queryForList("SELECT * FROM payment ORDER BY id");var refundsBefore=db.queryForList("SELECT * FROM payment_refund ORDER BY id");
    var s=sessions.get("sales");var m=sessions.get("manager");
    StaffManagementIT.expect(403,s.read("/api/v1/sales-orders/101/refunds"));
    var managerRows=StaffManagementIT.expect(200,m.read("/api/v1/sales-orders/102/refunds"));assertEquals(2,managerRows.get("totalElements").asInt());
    var salesRows=StaffManagementIT.expect(200,s.read("/api/v1/sales-orders/102/refunds"));assertEquals(1,salesRows.get("totalElements").asInt());
    assertEquals("REF-OWN",salesRows.get("items").get(0).get("refundNo").asString());assertEquals("9007199254740993",salesRows.get("items").get(0).get("amount").asString());
    assertFalse(salesRows.toString().contains("reason"));assertFalse(salesRows.toString().contains("refundedBy"));
    StaffManagementIT.expect(403,s.read("/api/v1/sales-orders/102/returns/201/refunds"));
    StaffManagementIT.expect(200,m.read("/api/v1/sales-orders/102/returns/201/refunds"));
    StaffManagementIT.expect(404,s.read("/api/v1/sales-orders/100/returns/200/refunds"));
    StaffManagementIT.expect(400,m.read("/api/v1/sales-orders/102/refunds?size=101"));
    StaffManagementIT.expect(403,m.write("POST","/api/v1/sales-orders/102/refunds",Map.of()));
    var customer=StaffManagementIT.expect(201,s.write("POST","/api/v1/customers",Map.of("code","FINAL-C","fullName","Fixture","notes","Keep history")));
    String id=customer.get("id").asString(),path="/api/v1/customers/"+id+"/deactivate";
    var draft=StaffManagementIT.expect(201,s.write("POST","/api/v1/sales-orders",Map.of("customerId",id)));
    StaffManagementIT.expect(403,m.send("POST",path,Map.of(),null));
    for(String actor:List.of("sales","admin","warehouse"))StaffManagementIT.expect(403,sessions.get(actor).write("POST",path,Map.of()));
    var disabled=StaffManagementIT.expect(200,m.write("POST",path,Map.of()));assertFalse(disabled.get("active").asBoolean());assertEquals(customer.get("createdAt"),disabled.get("createdAt"));
    int countBefore=db.queryForObject("SELECT COUNT(*) FROM sales_order",Integer.class);
    StaffManagementIT.expect(409,s.write("POST","/api/v1/sales-orders",Map.of("customerId",id)));
    assertEquals(countBefore,db.queryForObject("SELECT COUNT(*) FROM sales_order",Integer.class));
    StaffManagementIT.expect(409,m.write("POST",path,Map.of()));
    var persisted=StaffManagementIT.expect(200,s.read("/api/v1/customers/"+id));assertEquals("Keep history",persisted.get("contact").get("notes").asString());
    assertEquals(Long.valueOf(id),db.queryForObject("SELECT customer_id FROM sales_order WHERE id=?",Long.class,Long.valueOf(draft.get("id").asString())));
    assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM payment_refund WHERE amount<=0",Integer.class));
    String lockId=StaffManagementIT.expect(201,s.write("POST","/api/v1/customers",Map.of("code","LOCK-C","fullName","Lock fixture"))).get("id").asString();
    try(var held=source.getConnection();var worker=java.util.concurrent.Executors.newSingleThreadExecutor()) {
     held.setAutoCommit(false);
     try(var lock=held.prepareStatement("SELECT is_active FROM customer WHERE id=? FOR UPDATE")) {
      lock.setLong(1,Long.parseLong(lockId));try(var row=lock.executeQuery()){assertTrue(row.next());assertTrue(row.getBoolean(1));}
      var request=worker.submit(()->m.write("POST","/api/v1/customers/"+lockId+"/deactivate",Map.of()));
      boolean waiting=false;long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
      try {
       while(System.nanoTime()<deadline && !request.isDone()) {
        waiting=db.queryForObject("SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks b ON b.ENGINE_LOCK_ID=w.BLOCKING_ENGINE_LOCK_ID WHERE b.OBJECT_SCHEMA=DATABASE() AND b.OBJECT_NAME='customer'",Long.class)>0;
        if(waiting)break;Thread.sleep(20); // Bounded observable-lock wait, not an arbitrary race delay.
       }
      } finally {held.commit();}
      assertTrue(waiting,"Deactivate must wait on the same customer row anchor as Sales");StaffManagementIT.expect(200,request.get(15,java.util.concurrent.TimeUnit.SECONDS));
     }
    }
    StaffManagementIT.expect(409,s.write("POST","/api/v1/sales-orders",Map.of("customerId",lockId)));
    assertEquals(moneyBefore,db.queryForList("SELECT * FROM payment ORDER BY id"));assertEquals(refundsBefore,db.queryForList("SELECT * FROM payment_refund ORDER BY id"));
   }
  }
 }
 private static long user(JdbcTemplate db,String key){return db.queryForObject("SELECT id FROM app_user WHERE username=?",Long.class,"final."+key);}
 private static void refundFixtures(JdbcTemplate db,long sales,long other,long manager) {
  for(long id:List.of(100L,101L,102L))db.update("INSERT INTO sales_order(id,order_no,status,total_amount,created_by,created_at,updated_at) VALUES(?,?,'DRAFT',9007199254740994,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id,"FIX-"+id,id==101?other:sales);
  db.update("UPDATE sales_order SET status='CANCELLED',cancelled_by=?,cancelled_at=UTC_TIMESTAMP(6),cancel_reason='Fixture' WHERE id IN (100,101)",sales);
  db.update("UPDATE sales_order SET status='COMPLETED',confirmed_by=?,confirmed_at=UTC_TIMESTAMP(6),completed_by=?,completed_at=UTC_TIMESTAMP(6) WHERE id=102",sales,sales);
  for(long id:List.of(100L,101L,102L))db.update("INSERT INTO payment(id,payment_no,order_id,amount,method,status,paid_at,recorded_by,created_at,updated_at) VALUES(?,?,?,9007199254740994,'CASH','RECORDED',UTC_TIMESTAMP(6),?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id+200,"PM-"+id,id,sales);
  for(long id:List.of(200L,201L))db.update("INSERT INTO sales_return(id,return_no,order_id,status,reason,created_by,created_at,updated_at) VALUES(?,?,102,'DRAFT','Private reason',?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))",id,"RT-"+id,id==200?sales:manager);
  db.update("UPDATE sales_return SET status='CONFIRMED',confirmed_by=?,confirmed_at=UTC_TIMESTAMP(6) WHERE id IN (200,201)",manager);
  db.update("INSERT INTO payment_refund(refund_no,payment_id,amount,method,refunded_at,refunded_by,reason,created_at) VALUES('REF-CANCEL',300,1,'CASH',UTC_TIMESTAMP(6),?,'Private',UTC_TIMESTAMP(6))",sales);
  for(long id:List.of(200L,201L))db.update("INSERT INTO payment_refund(refund_no,payment_id,return_id,amount,method,refunded_at,refunded_by,reason,created_at) VALUES(?,302,?,?,'CASH',UTC_TIMESTAMP(6),?,'Private',UTC_TIMESTAMP(6))",id==200?"REF-OWN":"REF-MANAGER",id,id==200?"9007199254740993":"1",manager);
 }
 private static void apply(javax.sql.DataSource source)throws Exception {try(var c=source.getConnection()){c.setAutoCommit(false);try{V20__final_v1_permissions.apply(c);c.commit();}catch(Exception e){c.rollback();throw e;}}}
 private static Map<String,List<Map<String,Object>>> snapshot(JdbcTemplate db){var map=new TreeMap<String,List<Map<String,Object>>>();for(String table:List.of("permission","role_permission","flyway_schema_history"))map.put(table,db.queryForList("SELECT * FROM "+table+" ORDER BY id".replace("id",table.equals("flyway_schema_history")?"installed_rank":"id")));return map;}
}
