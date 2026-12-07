import com.mysql.cj.jdbc.MysqlDataSource;
import com.computerstore.computer_store_backend.operations.runtime.v1.*;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Operator-only V19 orchestration: exact preflight, fresh backup, isolated restore, at most one runner execution. */
class RuntimePermissionRollout {
 public static void main(String[] args) {
  String phase="preflight";Path report=null;
  try {
   boolean apply=Arrays.equals(args,new String[]{"--apply-v19","--writers-stopped"});
   DevelopmentDatabase.require(apply || Arrays.equals(args,new String[]{"--preflight-v19","--writers-stopped"}),"Explicit mode and writer freeze required");
   DevelopmentDatabase.require(DevelopmentDatabase.URL.equals(DevelopmentDatabase.env("DB_URL")),"Wrong exact target");
   Path repo=Path.of(DevelopmentDatabase.env("CSM_ROLLOUT_REPO")).toRealPath();DevelopmentDatabase.verifySources(repo);sourceUnchanged(repo);
   Path home=Path.of(DevelopmentDatabase.env("CSM_MYSQL_HOME")).toRealPath();
   var source=new MysqlDataSource();source.setURL(DevelopmentDatabase.URL);source.setUser(DevelopmentDatabase.env("DB_USERNAME"));source.setPassword(DevelopmentDatabase.env("DB_PASSWORD"));
   Map<String,String> before;Properties protectedRows;String schema;
   try(var c=source.getConnection()) {
    DevelopmentDatabase.readonly(c);verifyLive(c);RuntimePermissionMigrationRunner.verifyHistory(c,18);RuntimePermissionMigrationRunner.verifyGrants(c,false);
    before=IsolatedRestore.snapshot(c);protectedRows=DevelopmentDatabase.freeze(c,null);schema=schema(c);c.rollback();
   }
   Path root=Path.of(System.getProperty("user.home"),"CSM-Backups");Files.createDirectories(root);
   DevelopmentDatabase.require(!root.toRealPath().startsWith(repo),"Backup must be outside repository");
   Path backup=Files.createDirectory(root.resolve("computer_store_dev_pre_v19_"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))+"_"+UUID.randomUUID()));
   report=backup.resolve("rollout-result.txt");Files.writeString(report,"V19 preflight started; no credentials or account fields exported.\n");
   phase="fresh backup";Path partial=backup.resolve("computer_store_dev.sql.partial");
   var dump=new ProcessBuilder(home.resolve("bin/mysqldump.exe").toString(),"--no-defaults","--protocol=TCP","--host=127.0.0.1","--port=3306","--user="+DevelopmentDatabase.env("DB_USERNAME"),"--single-transaction","--quick","--no-tablespaces","--set-gtid-purged=OFF","--routines","--events","--triggers","--default-character-set=utf8mb4","--dump-date","--result-file="+partial,"--databases","computer_store_dev").redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
   dump.environment().remove("DB_PASSWORD");dump.environment().put("MYSQL_PWD",DevelopmentDatabase.env("DB_PASSWORD"));dump.environment().put("MYSQL_TEST_LOGIN_FILE",backup.resolve("no-login-file").toString());IsolatedRestore.finish(dump.start(),300);
   verifyDump(partial);Path complete=backup.resolve("computer_store_dev.sql");Files.move(partial,complete);
   String hash=DevelopmentDatabase.hash(complete);Files.writeString(backup.resolve("SHA256.txt"),hash+"\n");
   phase="isolated restore";IsolatedRestore.restore(home,backup,complete,before);
   try(var c=source.getConnection()) {
    DevelopmentDatabase.readonly(c);verifyLive(c);RuntimePermissionMigrationRunner.verifyHistory(c,18);RuntimePermissionMigrationRunner.verifyGrants(c,false);
    DevelopmentDatabase.require(before.equals(IsolatedRestore.snapshot(c)) && schema.equals(schema(c)),"Live data/schema changed during backup; stop");c.rollback();
   }
   DevelopmentDatabase.require(hash.equals(DevelopmentDatabase.hash(complete)),"Backup changed");
   Files.writeString(report,"PASS: live V1-V18 checksums, permitted grants, frozen data; fresh backup SHA-256 "+hash+"; isolated MySQL 8.0.46 restore ALL table fingerprints MATCH.\n",StandardOpenOption.APPEND);
   if(!apply){Files.writeString(report,"V19 NOT RUN. Keep writers frozen; invoke explicit -Apply for a new guarded run.\n",StandardOpenOption.APPEND);System.out.println("PREFLIGHT PASS; V19 NOT RUN. Evidence: "+report);return;}
   phase="V19 execution ONCE";sourceUnchanged(repo);
   var runner=new ProcessBuilder(Path.of(System.getProperty("java.home"),"bin/java.exe").toString(),"-cp",System.getProperty("java.class.path"),RuntimePermissionMigrationRunner.class.getName(),"--apply-approved-runtime-permissions","--confirm-target=computer_store_dev").redirectErrorStream(true);
   runRunner(runner,report); // Never retry or repair, even if history insertion fails after DML commit.
   phase="read-back";
   try(var c=source.getConnection()) {
    DevelopmentDatabase.readonly(c);RuntimePermissionMigrationRunner.verifyHistory(c,19);RuntimePermissionMigrationRunner.verifyGrants(c,true);
    DevelopmentDatabase.require(protectedRows.equals(DevelopmentDatabase.freeze(c,protectedRows)),"Original rows/accounts/passwords/audit DIFFERENT");
    var after=IsolatedRestore.snapshot(c);for(String table:before.keySet())if(!Set.of("permission","role_permission","flyway_schema_history").contains(table))DevelopmentDatabase.require(before.get(table).equals(after.get(table)),"Business/account data changed");
    DevelopmentDatabase.require(schema.equals(schema(c)),"Unexpected schema change");c.rollback();
   }
   Files.writeString(report,"PASS: V19 SUCCESS checksum -1747038565; 11 codes/17 foundational pairs; full runtime 53 codes/76 grants; all original rows/passwords/roles/audit SAME; schema SAME. No seed/startup.\n",StandardOpenOption.APPEND);
   System.out.println("ROLLOUT PASS. Evidence: "+report);
  } catch(Throwable failure) {
   String reason=(failure instanceof DevelopmentDatabase.Blocked || failure instanceof IsolatedRestore.Blocked)?failure.getMessage():"Inspect target/history/grants and private tool evidence";
   String message="STOP at "+phase+" ("+failure.getClass().getSimpleName()+"): "+reason+". No retry, repair, baseline or source restore.";
   try{if(report!=null)Files.writeString(report,message+"\n",StandardOpenOption.APPEND);}catch(Exception ignored){}
   System.err.println(message);System.exit(1);
  }
 }
 static void runRunner(ProcessBuilder builder,Path report)throws Exception {
  Process process=builder.start();var reader=java.util.concurrent.Executors.newSingleThreadExecutor();
  var output=reader.submit(()->{
   try(var lines=new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))) {
    String line;while((line=lines.readLine())!=null)if(line.startsWith("V19 FAILURE phase=") || line.startsWith("V19 VALIDATION ") || line.startsWith("V19 VALIDATION_DIAGNOSTIC ") || line.startsWith("PASS: V19 ")) {
     Files.writeString(report,line+"\n",StandardOpenOption.APPEND);System.out.println(line);
    }
   }return null;
  });
  try {IsolatedRestore.finish(process,120);output.get(10,java.util.concurrent.TimeUnit.SECONDS);}
  finally {try{output.get(10,java.util.concurrent.TimeUnit.SECONDS);}finally{reader.shutdownNow();}}
 }
 static void sourceUnchanged(Path repo)throws Exception {
  var process=new ProcessBuilder("git","-C",repo.toString(),"rev-parse","HEAD").redirectError(ProcessBuilder.Redirect.DISCARD).start();
  String head=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).trim();IsolatedRestore.finish(process,10);
  DevelopmentDatabase.require(head.equals(DevelopmentDatabase.env("CSM_ROLLOUT_SOURCE_HEAD")),"Source revision changed");
  process=new ProcessBuilder("git","-C",repo.toString(),"status","--porcelain","--untracked-files=no").redirectError(ProcessBuilder.Redirect.DISCARD).start();
  String changes=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);IsolatedRestore.finish(process,10);
  DevelopmentDatabase.require(changes.isBlank(),"Tracked source changed");
 }
 static void verifyLive(Connection c)throws Exception {
  try(var sql=c.createStatement();var row=sql.executeQuery("SELECT DATABASE(),@@port,VERSION()")){DevelopmentDatabase.require(row.next() && "computer_store_dev".equals(row.getString(1)) && row.getInt(2)==3306 && row.getString(3).startsWith("8.0."),"Wrong live target");}
  DevelopmentDatabase.require(IsolatedRestore.number(c,"SELECT COUNT(*) FROM information_schema.user_privileges WHERE privilege_type='PROCESS' AND REPLACE(grantee,CHAR(39),'')=CURRENT_USER()")>0,"PROCESS privilege required to verify all writers; do not bypass");
  DevelopmentDatabase.require(IsolatedRestore.number(c,"SELECT COUNT(*) FROM information_schema.processlist WHERE DB=DATABASE() AND ID<>CONNECTION_ID()")==0,"Stop all other database clients/writers");
  DevelopmentDatabase.require(IsolatedRestore.number(c,"SELECT COUNT(*) FROM information_schema.events WHERE event_schema=DATABASE() AND status='ENABLED'")==0,"Enabled database event violates freeze");
 }
 static String schema(Connection c)throws Exception {
  StringBuilder result=new StringBuilder();try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT table_name,column_name,column_type,is_nullable,column_default,extra FROM information_schema.columns WHERE table_schema=DATABASE() ORDER BY table_name,ordinal_position")){while(rows.next())for(int i=1;i<=6;i++)result.append(rows.getString(i)).append('\n');}return result.toString();
 }
 static void verifyDump(Path file)throws Exception {
  DevelopmentDatabase.require(Files.size(file)>0,"Empty dump");int markers=0,uses=0;boolean done=false;
  try(var reader=Files.newBufferedReader(file)){String line;while((line=reader.readLine())!=null){if(line.startsWith("-- Current Database: ")){DevelopmentDatabase.require(line.equals("-- Current Database: `computer_store_dev`"),"Wrong dump target");markers++;}if(line.startsWith("USE ")){DevelopmentDatabase.require(line.equals("USE `computer_store_dev`;"),"Wrong dump schema");uses++;}if(line.startsWith("-- Dump completed on "))done=true;}}
  DevelopmentDatabase.require(markers==1 && uses==1 && done,"Dump markers invalid");
 }
}
