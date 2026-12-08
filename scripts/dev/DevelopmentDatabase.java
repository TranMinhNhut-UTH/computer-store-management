import com.mysql.cj.jdbc.MysqlDataSource;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.zip.CRC32;

/** Read-only SQL checks + native backup only. No migration, grant mutation, seed SQL or account writes. */
class DevelopmentDatabase {
 static final String URL="jdbc:mysql://127.0.0.1:3306/computer_store_dev";
 static void require(boolean yes,String reason){if(!yes)throw new Blocked(reason);}
 static class Blocked extends RuntimeException{Blocked(String reason){super(reason);}}
 public static void main(String[] args) {
  try {
   require(args.length==4&&Set.of("check","backup","preserve").contains(args[0]),"Invalid guard mode");
   Path repo=Path.of(args[1]).toRealPath();
   require(URL.equals(System.getenv("DB_URL")),"Only exact 127.0.0.1:3306/computer_store_dev is accepted");
   var source=new MysqlDataSource();source.setURL(URL);source.setUser(env("DB_USERNAME"));source.setPassword(env("DB_PASSWORD"));
   verifySources(repo);
   try(var c=source.getConnection()){readonly(c);history(c,repo);grants(c,repo);c.rollback();}
   if(args[0].equals("check")){System.out.println("PASS: development target/schema and V1-V21 checksums; no migrations executed");return;}
   require(args[3].matches("[A-Z][A-Z0-9]{1,9}"),"Invalid seed prefix");
   Path state=Path.of(args[2]).toAbsolutePath().normalize();Files.createDirectories(state);
   require(!state.toRealPath().startsWith(repo),"Seed state/backups must be outside repository");
   Path info=state.resolve("backup.properties");
   if(args[0].equals("preserve")){verifyExisting(source,state,info,args[3],repo);sampleCounts(source,state,args[3]);System.out.println("PASS: ALL original rows, user passwords/roles/audit and V1-V21 history SAME");return;}
   try(var c=source.getConnection()){readonly(c);grants(c,repo);c.rollback();}
   if(Files.exists(info)){verifyExisting(source,state,info,args[3],repo);proof(state,load(info));System.out.println("PASS: resume backup SHA256 and original rows verified");return;}
   Path marker=state.resolve("backup.in-progress");Files.createFile(marker); // A failed backup requires investigation, never an automatic overwrite/retry.
   Properties protectedRows;
   try(var c=source.getConnection()){readonly(c);protectedRows=freeze(c,null);c.rollback();}
   Path root=Path.of(System.getProperty("user.home"),"CSM-Backups");Files.createDirectories(root);
   require(!root.toRealPath().startsWith(repo),"Backup must be outside Git");
   Path backup=Files.createDirectory(root.resolve("computer_store_dev_uat_post_v21_"+LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"))+"_"+UUID.randomUUID()));
   Path dump=backup.resolve("computer_store_dev.sql.partial");
   var pb=new ProcessBuilder(Path.of(env("CSM_MYSQL_HOME"),"bin/mysqldump.exe").toString(),"--no-defaults","--protocol=TCP","--host=127.0.0.1","--port=3306","--user="+env("DB_USERNAME"),"--single-transaction","--quick","--no-tablespaces","--set-gtid-purged=OFF","--routines","--events","--triggers","--default-character-set=utf8mb4","--dump-date","--result-file="+dump,"--databases","computer_store_dev").redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
   pb.environment().remove("DB_PASSWORD");pb.environment().put("MYSQL_PWD",env("DB_PASSWORD"));pb.environment().put("MYSQL_TEST_LOGIN_FILE",backup.resolve("no-login-file").toString());
   var proc=pb.start();try{require(proc.waitFor(300,TimeUnit.SECONDS)&&proc.exitValue()==0,"Backup failed; do not seed");}finally{if(proc.isAlive())proc.destroyForcibly().waitFor(10,TimeUnit.SECONDS);}
   require(Files.size(dump)>0,"Empty backup");
   int markers=0,uses=0;boolean complete=false;
   try(var reader=Files.newBufferedReader(dump)){String line;while((line=reader.readLine())!=null){if(line.startsWith("-- Current Database: ")){require(line.equals("-- Current Database: `computer_store_dev`"),"Wrong dump target");markers++;}if(line.startsWith("USE ")){require(line.equals("USE `computer_store_dev`;"),"Wrong dump schema");uses++;}if(line.startsWith("-- Dump completed on "))complete=true;}}
   require(markers==1&&uses==1&&complete,"Dump completion/target check failed");
   Path finalDump=backup.resolve("computer_store_dev.sql");Files.move(dump,finalDump);
   String hash=hash(finalDump);Files.writeString(backup.resolve("SHA256.txt"),hash+"\n");
   try(var c=source.getConnection()){readonly(c);require(protectedRows.equals(freeze(c,protectedRows)),"Original rows changed while backing up; stop other writers");c.rollback();}
   try(var out=Files.newOutputStream(state.resolve("protected-rows.properties"),StandardOpenOption.CREATE_NEW)){protectedRows.store(out,"Private original-row fingerprints, not password hashes; never publish");}
   Properties metadata=new Properties();metadata.setProperty("target",URL);metadata.setProperty("history","21");metadata.setProperty("prefix",args[3]);metadata.setProperty("dataset",hash(repo.resolve("scripts/seed/dataset.json")));metadata.setProperty("dump",finalDump.toString());metadata.setProperty("sha256",hash);
   try(var out=Files.newOutputStream(info,StandardOpenOption.CREATE_NEW)){metadata.store(out,"Verified post-V21 backup before first seed mutation");}
   proof(state,metadata);Files.delete(marker);
   System.out.println("PASS: fresh post-V21 backup (structural/SHA verified; restore rehearsal NOT performed): "+finalDump);
  }catch(Throwable error){System.err.println("BLOCKED: "+(error instanceof Blocked?error.getMessage():error.getClass().getSimpleName())+". No automatic migration/grant/reset/restore.");System.exit(1);}
 }
 static String env(String key){String v=System.getenv(key);require(v!=null&&!v.isBlank(),"Missing secure connection configuration");return v;}
 static void readonly(Connection c)throws SQLException{try(var s=c.createStatement()){s.execute("SET SESSION time_zone='+00:00'");}c.setReadOnly(true);c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setAutoCommit(false);}
 static void history(Connection c,Path repo)throws Exception {
  try(var s=c.createStatement();var r=s.executeQuery("SELECT DATABASE(),@@port,VERSION()")){require(r.next()&&"computer_store_dev".equals(r.getString(1))&&r.getInt(2)==3306&&r.getString(3).startsWith("8.0."),"Wrong MySQL target");}
  List<String> expected=Files.readAllLines(repo.resolve("scripts/seed/history.tsv"));int i=0;
  try(var s=c.createStatement();var r=s.executeQuery("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank")){while(r.next()){require(i<expected.size()&&(r.getString(1)+"\t"+r.getInt(2)).equals(expected.get(i))&&r.getBoolean(3),"V1-V21 history/checksum mismatch");i++;}}require(i==21,"Require exactly V1-V21 SUCCESS");
  try(var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='app_user' AND column_name='session_version' AND column_type='bigint' AND is_nullable='NO' AND column_default='0'")){r.next();require(r.getInt(1)==1,"V12 column mismatch");}
  try(var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='inventory_adjustment_rejection' AND engine='InnoDB'")){r.next();require(r.getInt(1)==1,"V13 table missing");}
 }
 static void verifySources(Path repo)throws Exception {
  Map<Integer,Integer> expected=new TreeMap<>();for(String line:Files.readAllLines(repo.resolve("scripts/seed/history.tsv"))){var v=line.split("\t");expected.put(Integer.valueOf(v[0]),Integer.valueOf(v[1]));}
  try(var files=Files.walk(repo.resolve("backend/src/main/resources"))){for(Path p:files.filter(Files::isRegularFile).filter(p->p.getFileName().toString().matches("V[0-9]+__.*[.]sql")).toList()){int v=Integer.parseInt(p.getFileName().toString().split("__")[0].substring(1));var crc=new CRC32();var lines=Files.readAllLines(p);for(int n=0;n<lines.size();n++){String line=lines.get(n);if(n==0&&line.startsWith("\uFEFF"))line=line.substring(1);crc.update(line.getBytes(StandardCharsets.UTF_8));}require(Objects.equals(expected.get(v),(int)crc.getValue()),"Historical SQL differs from approved checksum manifest");}}
 }
 static void grants(Connection c,Path repo)throws Exception {
  Set<String> actual=new HashSet<>();try(var s=c.createStatement();var r=s.executeQuery("SELECT CONCAT(r.code,':',p.code) FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id")){while(r.next())actual.add(r.getString(1));}
  List<String> missing=new ArrayList<>();for(String line:Files.readAllLines(repo.resolve("scripts/seed/required-grants.tsv"))){String pair=line.replace('\t',':');if(!actual.contains(pair))missing.add(pair);}require(missing.isEmpty(),"Missing approved runtime grants: "+String.join(", ",missing));require(actual.equals(new HashSet<>(Files.readAllLines(repo.resolve("scripts/seed/required-grants.tsv")).stream().map(x->x.replace('\t',':')).toList())),"Unapproved runtime grants; stop without revoking");
  Set<String> codes=new HashSet<>();for(String pair:actual)codes.add(pair.split(":")[1]);
  Set<String> seen=new HashSet<>();try(var st=c.createStatement();var r=st.executeQuery("SELECT code,name,description FROM permission")){while(r.next()){require(codes.contains(r.getString(1)) && r.getString(1).equals(r.getString(2)) && r.getString(3)==null && seen.add(r.getString(1)),"Unexpected permission catalog metadata");}}require(seen.equals(codes) && seen.size()==61,"Expected 61 canonical permissions");
 }
 static void verifyExisting(MysqlDataSource source,Path state,Path info,String prefix,Path repo)throws Exception {
  Properties p=load(info);require("21".equals(p.getProperty("history")),"Old backup state is not a post-V21 backup; review without deleting manifests");require(URL.equals(p.getProperty("target"))&&prefix.equals(p.getProperty("prefix"))&&hash(repo.resolve("scripts/seed/dataset.json")).equals(p.getProperty("dataset")),"Backup/state/dataset identity mismatch");require(hash(Path.of(p.getProperty("dump"))).equals(p.getProperty("sha256")),"Backup checksum changed");Properties rows=load(state.resolve("protected-rows.properties"));try(var c=source.getConnection()){readonly(c);history(c,repo);require(rows.equals(freeze(c,rows)),"Original rows/passwords/roles/data DIFFERENT; stop, do not reset or restore");c.rollback();}
 }
 static String quote(String s){return "\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"";}
 static void proof(Path state,Properties p)throws Exception {
  Files.writeString(state.resolve("backup-proof.json"),"{\"target\":"+quote(URL)+",\"prefix\":"+quote(p.getProperty("prefix"))+",\"history\":21,\"datasetSha256\":"+quote(p.getProperty("dataset"))+",\"dump\":"+quote(p.getProperty("dump"))+",\"sha256\":"+quote(p.getProperty("sha256"))+"}",StandardCharsets.UTF_8);
 }
 static void sampleCounts(MysqlDataSource source,Path state,String prefix)throws Exception {
  Map<String,String> queries=new LinkedHashMap<>();String code=" LIKE '"+prefix+"-%'",orders="o.notes LIKE '"+prefix+" SALE %'";
  queries.put("categories","SELECT COUNT(*) FROM category WHERE code"+code);queries.put("products","SELECT COUNT(*) FROM product WHERE sku"+code);
  queries.put("suppliers","SELECT COUNT(*) FROM supplier WHERE code"+code);queries.put("customers","SELECT COUNT(*) FROM customer WHERE code"+code);
  queries.put("newEmployees","SELECT COUNT(*) FROM app_user WHERE username LIKE '"+prefix.toLowerCase(Locale.ROOT)+".%'");
  queries.put("purchases","SELECT COUNT(*) FROM purchase WHERE notes LIKE '"+prefix+" PURCHASE %'");queries.put("salesOrders","SELECT COUNT(*) FROM sales_order o WHERE "+orders);
  queries.put("returns","SELECT COUNT(*) FROM sales_return r JOIN sales_order o ON o.id=r.order_id WHERE "+orders);
  queries.put("stocktakes","SELECT COUNT(*) FROM stocktake WHERE stocktake_no"+code);queries.put("adjustments","SELECT COUNT(*) FROM inventory_adjustment WHERE adjustment_no"+code);
  queries.put("ledgerRows","SELECT COUNT(*) FROM inventory_transaction t JOIN product p ON p.id=t.product_id WHERE p.sku"+code);
  queries.put("paymentRows","SELECT COUNT(*) FROM payment p JOIN sales_order o ON o.id=p.order_id WHERE "+orders);
  queries.put("refundRows","SELECT COUNT(*) FROM payment_refund r JOIN payment p ON p.id=r.payment_id JOIN sales_order o ON o.id=p.order_id WHERE "+orders);
  List<Integer> expected=List.of(8,40,6,20,4,8,20,3,3,2,80,14,3);List<String> results=new ArrayList<>();boolean all=true;int i=0;
  try(var c=source.getConnection()){readonly(c);for(var e:queries.entrySet()){try(var st=c.createStatement();var r=st.executeQuery(e.getValue())){r.next();int actual=r.getInt(1);all&=actual==expected.get(i++);results.add(quote(e.getKey())+":"+actual);}}c.rollback();}
  Files.writeString(state.resolve("sql-verification.json"),"{\"protectedOriginalRows\":\"SAME\",\"countsMatchExpected\":"+all+",\"sampleCounts\":{"+String.join(",",results)+"}}",StandardCharsets.UTF_8);
  System.out.println("SQL sample counts: "+String.join(",",results));
  if(Files.exists(state.resolve("manifest.json"))&&Files.readString(state.resolve("manifest.json")).contains("\"complete\": true"))require(all,"SQL sample counts differ from API verification");
 }
 static Properties load(Path p)throws Exception{Properties v=new Properties();try(var in=Files.newInputStream(p)){v.load(in);}return v;}
 static Properties freeze(Connection c,Properties previous)throws Exception {
  Properties result=new Properties();List<String> tables=new ArrayList<>();try(var s=c.createStatement();var r=s.executeQuery("SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_type='BASE TABLE' ORDER BY table_name")){while(r.next())tables.add(r.getString(1));}
  for(String table:tables){require(table.matches("[a-z0-9_]+"),"Unexpected table identifier");List<String> pk=new ArrayList<>();try(var s=c.createStatement();var r=s.executeQuery("SELECT column_name FROM information_schema.key_column_usage WHERE table_schema=DATABASE() AND table_name='"+table+"' AND constraint_name='PRIMARY' ORDER BY ordinal_position")){while(r.next())pk.add(r.getString(1));}require(!pk.isEmpty(),"Missing deterministic primary key");
   String bound=previous==null?null:previous.getProperty(table+".bound");if(previous!=null&&bound==null){continue;}if(bound==null){try(var s=c.createStatement();var r=s.executeQuery("SELECT COALESCE(MAX(`"+pk.get(0)+"`),0) FROM `"+table+"`")){r.next();bound=r.getString(1);}}require(bound.matches("[0-9]+"),"Unexpected primary-key cutoff");
   var digest=MessageDigest.getInstance("SHA-256");long count=0;try(var s=c.createStatement(ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)){s.setFetchSize(Integer.MIN_VALUE);try(var r=s.executeQuery("SELECT * FROM `"+table+"` WHERE `"+pk.get(0)+"` <= "+bound+" ORDER BY "+String.join(",",pk))){int cols=r.getMetaData().getColumnCount();while(r.next()){count++;for(int i=1;i<=cols;i++){String value=r.getString(i);digest.update((value==null?"NULL;":value.length()+":"+value+";").getBytes(StandardCharsets.UTF_8));}}}}
   result.setProperty(table+".bound",bound);result.setProperty(table+".digest",count+":"+HexFormat.of().formatHex(digest.digest()));
  }return result;
 }
 static String hash(Path file)throws Exception{var md=MessageDigest.getInstance("SHA-256");try(var in=Files.newInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)md.update(b,0,n);}return HexFormat.of().formatHex(md.digest());}
}
