package com.computerstore.computer_store_backend.partners;
import com.computerstore.computer_store_backend.ComputerStoreBackendApplication;
import com.computerstore.computer_store_backend.operations.runtime.v1.*;
import com.computerstore.computer_store_backend.operations.finalpolicy.v1.*;
import com.computerstore.computer_store_backend.operations.uat.v1.*;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
class UatPhase1IT {
 @TempDir Path directory;
 @Test void lifecycleStaffFiltersAndV21RemainTransactionalAndScoped()throws Exception {
  try(var mysql=SupplierPermissionRolloutIT.DisposableMysql.start(Path.of(System.getProperty("csm.mysql.home")),directory)) {
   var server=new JdbcTemplate(mysql.dataSource(""));mysql.verifyTarget(server);server.execute("CREATE DATABASE "+ReportsOverviewIT.SCHEMA);
   var source=mysql.dataSource(ReportsOverviewIT.SCHEMA);var db=new JdbcTemplate(source);
   String[] locations={"classpath:db/migration","classpath:operations/session/v1","classpath:operations/release/v1","classpath:operations/salespolicy/v1"};
   var flyway=Flyway.configure().dataSource(source).locations(locations).javaMigrations(new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions()).target("20").cleanDisabled(true).load();assertEquals(10,flyway.migrate().migrationsExecuted);
   for(String pair:FinalPolicyMigrationRunner.approvedGrants()) {var x=pair.split(":");db.update("INSERT INTO permission(code,name,created_at,updated_at) SELECT ?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) WHERE NOT EXISTS(SELECT 1 FROM permission WHERE code=?)",x[1],x[1],x[1]);db.update("INSERT INTO role_permission(role_id,permission_id,created_at) SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p WHERE r.code=? AND p.code=? AND NOT EXISTS(SELECT 1 FROM role_permission rp WHERE rp.role_id=r.id AND rp.permission_id=p.id)",x[0],x[1]);}
   for(String mapping:List.of("admin:ADMIN","manager:MANAGER","sales:SALES_STAFF","other:SALES_STAFF","warehouse:WAREHOUSE_STAFF")){var x=mapping.split(":");StaffManagementIT.fixture(db,"uat."+x[0],x[1]);}
   var usersBefore=db.queryForList("SELECT * FROM app_user ORDER BY id");
   var oldHistory=db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank");
   db.update("INSERT INTO user_role(user_id,role_id,assigned_at) SELECT u.id,r.id,UTC_TIMESTAMP(6) FROM app_user u JOIN app_role r WHERE u.username='uat.other' AND r.code='MANAGER'");
   try(var c=source.getConnection()){c.setAutoCommit(false);assertThrows(Exception.class,()->V21__uat_lifecycle_permissions.apply(c));c.rollback();}
   assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM permission WHERE code LIKE '%REACTIVATE'",Integer.class));
   db.update("DELETE ur FROM user_role ur JOIN app_user u ON u.id=ur.user_id JOIN app_role r ON r.id=ur.role_id WHERE u.username='uat.other' AND r.code='MANAGER'");
   db.execute("CREATE TRIGGER fail_v21 BEFORE INSERT ON role_permission FOR EACH ROW BEGIN IF (SELECT code FROM permission WHERE id=NEW.permission_id)='PRODUCT_REACTIVATE' THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='controlled V21 rollback'; END IF; END");
   try(var c=source.getConnection()){c.setAutoCommit(false);assertThrows(Exception.class,()->V21__uat_lifecycle_permissions.apply(c));c.rollback();}finally{db.execute("DROP TRIGGER fail_v21");}
   assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM permission WHERE code LIKE '%REACTIVATE'",Integer.class));
   flyway=Flyway.configure().dataSource(source).locations(locations).javaMigrations(new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions(),new V21__uat_lifecycle_permissions()).target("21").cleanDisabled(true).load();UatPolicyMigrationRunner.migrateV21(flyway);flyway.validate();
   try(var c=source.getConnection()){UatPolicyMigrationRunner.verifyGrants(c,true);c.setAutoCommit(false);V21__uat_lifecycle_permissions.apply(c);c.commit();}
   assertEquals(-1557248784,db.queryForObject("SELECT checksum FROM flyway_schema_history WHERE version='21' AND success=1",Integer.class));
   assertEquals(usersBefore,db.queryForList("SELECT * FROM app_user ORDER BY id"));assertTrue(db.queryForList("SELECT * FROM flyway_schema_history ORDER BY installed_rank").containsAll(oldHistory));
   try(var app=SpringApplication.run(ComputerStoreBackendApplication.class,"--spring.datasource.url="+source.getURL(),"--spring.datasource.username=root","--spring.datasource.password=","--spring.flyway.enabled=false","--spring.jpa.hibernate.ddl-auto=validate","--csm.staff-management.enabled=true","--csm.payment.enabled=true","--csm.inventory-workflows.enabled=true","--server.address=127.0.0.1","--server.port=0","--logging.level.root=WARN")){
    int port=((org.springframework.boot.web.server.context.WebServerApplicationContext)app).getWebServer().getPort();var sessions=new HashMap<String,StaffManagementIT.Session>();for(String role:List.of("admin","manager","sales","other","warehouse")){var s=new StaffManagementIT.Session(port);s.login("uat."+role);sessions.put(role,s);}
    var m=sessions.get("manager");var s=sessions.get("sales");var admin=sessions.get("admin");
    var cat=StaffManagementIT.expect(201,m.write("POST","/api/v1/categories",Map.of("code","UAT-CAT","name","UAT category")));String cid=cat.get("id").asString();
    var product=StaffManagementIT.expect(201,m.write("POST","/api/v1/products",Map.of("information",Map.of("sku","UAT-P","name","UAT Product","categoryId",cid,"minStockLevel","1"),"sellingPrice","100000")));String pid=product.get("id").asString();
    StaffManagementIT.expect(409,m.write("POST","/api/v1/categories/"+cid+"/deactivate",Map.of()));
    StaffManagementIT.expect(200,m.write("POST","/api/v1/products/"+pid+"/deactivate",Map.of()));
    StaffManagementIT.expect(200,m.write("POST","/api/v1/categories/"+cid+"/deactivate",Map.of()));
    StaffManagementIT.expect(409,m.write("POST","/api/v1/products/"+pid+"/reactivate",Map.of()));
    String path="/api/v1/categories/"+cid+"/reactivate";
    StaffManagementIT.expect(401,new StaffManagementIT.Session(port).read("/api/v1/categories"));
    StaffManagementIT.expect(403,m.send("POST",path,Map.of(),null));
    for(String denied:List.of("admin","sales","warehouse"))StaffManagementIT.expect(403,sessions.get(denied).write("POST",path,Map.of()));
    StaffManagementIT.expect(200,m.write("POST",path,Map.of()));
    // Category -> Product serialization: a concurrent reactivation waits for the held category anchor.
    try(var held=source.getConnection();var executor=java.util.concurrent.Executors.newSingleThreadExecutor()){
     held.setAutoCommit(false);try(var lock=held.prepareStatement("SELECT id FROM category WHERE id=? FOR UPDATE")){lock.setLong(1,Long.parseLong(cid));try(var result=lock.executeQuery()){assertTrue(result.next());}}
     var future=executor.submit(()->m.write("POST","/api/v1/products/"+pid+"/reactivate",Map.of()));boolean waiting=false;long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
     try{while(System.nanoTime()<deadline&&!future.isDone()){waiting=db.queryForObject("SELECT COUNT(*) FROM performance_schema.data_lock_waits w JOIN performance_schema.data_locks b ON b.ENGINE_LOCK_ID=w.BLOCKING_ENGINE_LOCK_ID WHERE b.OBJECT_SCHEMA=DATABASE() AND b.OBJECT_NAME='category'",Long.class)>0;if(waiting)break;Thread.sleep(20);}}finally{held.commit();}
     assertTrue(waiting);StaffManagementIT.expect(200,future.get(15,java.util.concurrent.TimeUnit.SECONDS));
    }
    StaffManagementIT.expect(409,m.write("POST","/api/v1/categories/"+cid+"/deactivate",Map.of()));assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM inventory WHERE product_id=? AND quantity_on_hand=0",Integer.class,Long.valueOf(pid)));
    for(String module:List.of("suppliers","customers")){
     var actor=module.equals("customers")?s:m;var body=module.equals("customers")?Map.of("code","UAT-CUS","fullName","UAT Customer"):Map.of("code","UAT-SUP","name","UAT Supplier");
     var row=StaffManagementIT.expect(201,actor.write("POST","/api/v1/"+module,body));String id=row.get("id").asString();
     StaffManagementIT.expect(200,m.write("POST","/api/v1/"+module+"/"+id+"/deactivate",Map.of()));
     StaffManagementIT.expect(403,s.write("POST","/api/v1/"+module+"/"+id+"/reactivate",Map.of()));
     var active=StaffManagementIT.expect(200,m.write("POST","/api/v1/"+module+"/"+id+"/reactivate",Map.of()));assertTrue(active.get("active").asBoolean());assertEquals(row.get("createdAt"),active.get("createdAt"));
    }
    var input=new HashMap<String,Object>(Map.of("username","uat.new","fullName","Fixture Contact","email","new@example.test","phone","0900000000","password",StaffManagementIT.PASSWORD,"roles",List.of("SALES_STAFF")));
    for(String field:List.of("email","phone")){var bad=new HashMap<>(input);bad.remove(field);StaffManagementIT.expect(400,admin.write("POST","/api/v1/employees",bad));}
    var bad=new HashMap<>(input);bad.put("roles",List.of("MANAGER","SALES_STAFF"));StaffManagementIT.expect(400,admin.write("POST","/api/v1/employees",bad));
    var created=StaffManagementIT.expect(201,admin.write("POST","/api/v1/employees",input));String eid=created.get("id").asString();
    StaffManagementIT.expect(400,admin.write("PUT","/api/v1/employees/"+eid,Map.of("fullName","Fixture Contact","email","","phone","0900000000")));
    var replaced=StaffManagementIT.expect(200,admin.write("PUT","/api/v1/employees/"+eid+"/roles",Map.of("roles",List.of("MANAGER"))));assertEquals(1,replaced.get("roles").size());assertEquals("MANAGER",replaced.get("roles").get(0).asString());
    // Real readers retain ownership and pagination; creator is projected from server user data.
    var one=StaffManagementIT.expect(201,s.write("POST","/api/v1/sales-orders",Map.of("notes","Own fixture")));StaffManagementIT.expect(201,sessions.get("other").write("POST","/api/v1/sales-orders",Map.of("notes","Other fixture")));
    assertEquals(1,StaffManagementIT.expect(200,s.read("/api/v1/sales-orders?q=SAL-&size=1")).get("totalElements").asInt());
    assertEquals(2,StaffManagementIT.expect(200,m.read("/api/v1/sales-orders?q=SAL-&size=1")).get("totalElements").asInt());
    assertEquals(1,StaffManagementIT.expect(200,m.read("/api/v1/sales-orders?creator=uat.sales")).get("totalElements").asInt());
    StaffManagementIT.expect(403,s.read("/api/v1/sales-orders?creator=uat.other"));StaffManagementIT.expect(400,m.read("/api/v1/sales-orders?q=SAL-&size=101"));
    assertEquals("uat.sales",StaffManagementIT.expect(200,s.read("/api/v1/sales-orders/"+one.get("id").asString())).get("creatorFullName").asString());
    StaffManagementIT.expect(200,m.read("/api/v1/returns?status=DRAFT"));StaffManagementIT.expect(403,sessions.get("warehouse").read("/api/v1/returns"));
    assertEquals("0",StaffManagementIT.expect(200,s.read("/api/v1/dashboard/debt")).get("outstandingAmount").asString());
    StaffManagementIT.expect(403,admin.read("/api/v1/dashboard/debt"));StaffManagementIT.expect(200,m.read("/api/v1/dashboard/pending-adjustments"));
    var warehouse=sessions.get("warehouse");
    assertEquals(0,StaffManagementIT.expect(200,warehouse.read("/api/v1/dashboard/open-stocktakes")).get("totalElements").asInt());
    assertEquals(0,StaffManagementIT.expect(200,warehouse.read("/api/v1/dashboard/my-adjustments")).get("totalElements").asInt());
    StaffManagementIT.expect(403,admin.read("/api/v1/dashboard/open-stocktakes"));
    StaffManagementIT.expect(403,admin.read("/api/v1/dashboard/my-adjustments"));
   }
  }
 }
}
