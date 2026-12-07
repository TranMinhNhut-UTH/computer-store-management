import com.mysql.cj.jdbc.MysqlDataSource;
import com.computerstore.computer_store_backend.operations.category.v1.*;
import com.computerstore.computer_store_backend.operations.product.v1.*;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import java.nio.file.*;
import java.sql.*;
import java.security.MessageDigest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Reusable native backup restore verification extracted from the verified V13-V18 preflight helper.
 * No production runner, credentials, backup paths, history or source revision are embedded here.
 */
class IsolatedRestore {
 static final String SCHEMA="computer_store_dev";
 static class Blocked extends RuntimeException { Blocked(String reason){super(reason);} }
 static void restore(Path home,Path backup,Path dump,Map<String,String> expected) throws Exception {
  Path work=Files.createDirectory(backup.resolve("isolated-restore")),data=Files.createDirectory(work.resolve("data"));
  Path exe=home.resolve("bin/mysqld.exe");
  finish(new ProcessBuilder(exe.toString(),"--no-defaults","--no-monitor","--basedir="+home,"--datadir="+data,"--initialize-insecure","--console").redirectErrorStream(true).redirectOutput(work.resolve("initialize.log").toFile()).start(),120);
  String pipe="csm-preflight-"+UUID.randomUUID();
  Process server=new ProcessBuilder(exe.toString(),"--no-defaults","--no-monitor","--basedir="+home,"--datadir="+data,"--skip-networking","--named-pipe","--socket="+pipe,"--mysqlx=OFF","--event-scheduler=OFF","--console").redirectErrorStream(true).redirectOutput(work.resolve("server.log").toFile()).start();
  String options="?socketFactory=com.mysql.cj.protocol.NamedPipeSocketFactory&path="+URLEncoder.encode("\\\\.\\pipe\\"+pipe,StandardCharsets.UTF_8)+"&sslMode=DISABLED&connectTimeout=1000";
  MysqlDataSource isolated=source("jdbc:mysql://127.0.0.1/"+options,"root","");boolean verified=false;
  try {
   long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(90);boolean ready=false;
   while(server.isAlive() && System.nanoTime()<deadline) {
    try(var c=isolated.getConnection()){verifyIsolated(c,data,pipe);verified=true;ready=true;break;}
    catch(SQLException waiting){Thread.sleep(200);}
   }
   check(ready,"Isolated server not ready");
   var loader=new ProcessBuilder(home.resolve("bin/mysql.exe").toString(),"--no-defaults","--protocol=PIPE","--socket="+pipe,"--user=root","--skip-password","--binary-mode","--default-character-set=utf8mb4").redirectInput(dump.toFile()).redirectErrorStream(true).redirectOutput(work.resolve("restore.log").toFile());
   loader.environment().remove("MYSQL_PWD");loader.environment().put("MYSQL_TEST_LOGIN_FILE",work.resolve("no-login-file").toString());finish(loader.start(),300);
   isolated=source("jdbc:mysql://127.0.0.1/"+SCHEMA+options,"root","");
   try(var c=isolated.getConnection()){verifyIsolated(c,data,pipe);readOnly(c);check(expected.equals(snapshot(c)),"Restored rows/history/grants/accounts differ");c.rollback();}
  } finally {
   try {if(verified && server.isAlive()) {try(var c=isolated.getConnection()){verifyIsolated(c,data,pipe);try(var st=c.createStatement()){st.execute("SHUTDOWN");}}catch(SQLException disconnected){/* Own process must still exit below. */}}}
   finally {if(!server.waitFor(15,TimeUnit.SECONDS))check(server.destroyForcibly().waitFor(10,TimeUnit.SECONDS),"Own isolated server failed to stop");}
  }
 }
 static void verifyIsolated(Connection c,Path data,String pipe)throws Exception {
  try(var st=c.createStatement();var r=st.executeQuery("SELECT @@datadir,@@socket,@@skip_networking,VERSION(),@@port")) {
   check(r.next() && Path.of(r.getString(1)).toRealPath().equals(data.toRealPath()) && pipe.equals(r.getString(2)) && r.getInt(3)==1 && "8.0.46".equals(r.getString(4)) && r.getInt(5)==0,"Unexpected isolated restore target");
  }
 }
 static Map<String,String> snapshot(Connection c)throws Exception {
  Map<String,String> result=new TreeMap<>();List<String> tables=new ArrayList<>();
  try(var st=c.createStatement();var r=st.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name")){while(r.next())tables.add(r.getString(1));}
  for(String table:tables) {
   check(table.matches("[a-z0-9_]+"),"Unexpected table identifier");
   var md=MessageDigest.getInstance("SHA-256");long count=0;
   List<String> primary=new ArrayList<>();
   try(var st=c.createStatement();var r=st.executeQuery("SELECT column_name FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='"+table+"' AND constraint_name='PRIMARY' ORDER BY ordinal_position")){while(r.next())primary.add("`"+r.getString(1)+"`");}
   check(!primary.isEmpty(),"A base table lacks a deterministic primary key");
   try(var st=c.createStatement(ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)) {
    st.setFetchSize(Integer.MIN_VALUE);
    try(var r=st.executeQuery("SELECT * FROM `"+table+"` ORDER BY "+String.join(",",primary))) {
     int n=r.getMetaData().getColumnCount();
     while(r.next()) {count++;for(int i=1;i<=n;i++){String value=r.getString(i);String encoded=value==null?"NULL;":value.length()+":"+value+";";md.update(encoded.getBytes(StandardCharsets.UTF_8));}}
    }
   }
   // Private in-memory fingerprints include password hashes. Never print/export these fingerprints or row values.
   result.put(table,count+":"+HexFormat.of().formatHex(md.digest()));
  }
  return result;
 }
 static void readOnly(Connection c)throws SQLException {try(var st=c.createStatement()){st.execute("SET SESSION time_zone='+00:00'");}c.setReadOnly(true);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);}
 static int number(Connection c,String sql)throws SQLException {try(var st=c.createStatement();var r=st.executeQuery(sql)){r.next();return r.getInt(1);}}
 static MysqlDataSource source(String url,String user,String password){var s=new MysqlDataSource();s.setURL(url);s.setUser(user);s.setPassword(password);return s;}
 static void finish(Process p,int seconds)throws Exception {try{check(p.waitFor(seconds,TimeUnit.SECONDS) && p.exitValue()==0,"Native tool failed");}finally{if(p.isAlive())check(p.destroyForcibly().waitFor(10,TimeUnit.SECONDS),"Own tool did not stop");}}
 static String fileHash(Path file)throws Exception{var md=MessageDigest.getInstance("SHA-256");try(var in=Files.newInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}return HexFormat.of().formatHex(md.digest());}
 static String required(String name){String s=System.getenv(name);check(s!=null&&!s.isBlank(),"Missing credential/configuration");return s;}
 static void check(boolean condition,String reason){if(!condition)throw new Blocked(reason);}
}
