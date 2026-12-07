package com.computerstore.computer_store_backend.partners;

import java.nio.file.*;
import java.net.URLClassLoader;
import java.util.*;
import javax.tools.ToolProvider;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

class RuntimePermissionRestoreIT {
    @TempDir Path directory;
    @Test void reusedNativeRestoreHelperRestoresDumpOnlyIntoOwnedOfflineMysql() throws Exception {
        Path home=Path.of(System.getProperty("csm.mysql.home"));Path primary=Files.createDirectory(directory.resolve("primary"));
        try(var mysql=SupplierPermissionRolloutIT.DisposableMysql.start(home,primary)) {
            var server=new JdbcTemplate(mysql.dataSource(""));mysql.verifyTarget(server);
            // Same schema NAME on the owned TCP-disabled server; never development port 3306.
            server.execute("CREATE DATABASE computer_store_dev");
            var source=new MysqlDataSource();source.setURL(mysql.dataSource("").getURL().replace("/?","/computer_store_dev?"));source.setUser("root");source.setPassword("");
            assertTrue(source.getURL().contains("NamedPipeSocketFactory"));
            assertEquals(1,Flyway.configure().dataSource(source).locations("classpath:db/migration").cleanDisabled(true).load().migrate().migrationsExecuted);
            var db=new JdbcTemplate(source);db.update("INSERT INTO app_user(username,password_hash,full_name,created_at,updated_at) VALUES('restore.fixture','NOT_A_REAL_HASH','Restore fixture',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            Path classes=Files.createDirectory(directory.resolve("compiled"));Path helper=Path.of("../scripts/operations/IsolatedRestore.java");
            assertEquals(0,ToolProvider.getSystemJavaCompiler().run(null,null,null,"-cp",System.getProperty("java.class.path"),"-d",classes.toString(),helper.toString()));
            try(var loader=new URLClassLoader(new java.net.URL[]{classes.toUri().toURL()},getClass().getClassLoader())) {
                var type=loader.loadClass("IsolatedRestore");var snapshot=type.getDeclaredMethod("snapshot",java.sql.Connection.class);assertTrue(snapshot.trySetAccessible());
                var readOnly=type.getDeclaredMethod("readOnly",java.sql.Connection.class);assertTrue(readOnly.trySetAccessible());
                // Flyway installed_on is TIMESTAMP; compare both sides with the verifier's UTC session.
                Object expected;try(var c=source.getConnection()){readOnly.invoke(null,c);expected=snapshot.invoke(null,c);c.rollback();}
                Path dump=directory.resolve("backup.sql");
                var command=new ProcessBuilder(home.resolve("bin/mysqldump.exe").toString(),"--no-defaults","--protocol=PIPE","--socket="+mysql.pipe(),"--user=root","--skip-password","--single-transaction","--no-tablespaces","--set-gtid-purged=OFF","--default-character-set=utf8mb4","--result-file="+dump,"--databases","computer_store_dev").redirectError(ProcessBuilder.Redirect.DISCARD);
                command.environment().remove("MYSQL_PWD");command.environment().put("MYSQL_TEST_LOGIN_FILE",directory.resolve("nonexistent-login-file").toString());
                var process=command.start();try{assertTrue(process.waitFor(60,java.util.concurrent.TimeUnit.SECONDS));assertEquals(0,process.exitValue());}finally{if(process.isAlive())process.destroyForcibly().waitFor(10,java.util.concurrent.TimeUnit.SECONDS);}
                assertTrue(Files.size(dump)>0);assertTrue(Files.readString(dump).contains("-- Dump completed on "));
                var restore=type.getDeclaredMethod("restore",Path.class,Path.class,Path.class,Map.class);assertTrue(restore.trySetAccessible());
                assertDoesNotThrow(()->restore.invoke(null,home,Files.createDirectory(directory.resolve("restore-proof")),dump,expected));
                try(var c=source.getConnection()){readOnly.invoke(null,c);assertTrue(expected.equals(snapshot.invoke(null,c)),"Original isolated source rows changed");c.rollback();}
            }
        }
    }
}
