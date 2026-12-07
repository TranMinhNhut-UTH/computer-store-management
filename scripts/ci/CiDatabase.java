import com.computerstore.computer_store_backend.operations.uat.v1.V21__uat_lifecycle_permissions;
import com.computerstore.computer_store_backend.operations.uat.v1.V21__uat_lifecycle_permissions;
import com.computerstore.computer_store_backend.operations.finalpolicy.v1.V20__final_v1_permissions;
import com.computerstore.computer_store_backend.operations.runtime.v1.V19__reconcile_foundational_permissions;
import com.mysql.cj.jdbc.MysqlDataSource;
import java.nio.file.*;
import java.security.SecureRandom;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Explicit bootstrap for the disposable GitHub Linux service; not a production migration runner. */
class CiDatabase {
    public static void main(String[] args) throws Exception {
        check(Arrays.equals(args, new String[]{"--bootstrap-isolated-github-ci"}));
        check("true".equals(System.getenv("GITHUB_ACTIONS")) && "true".equals(System.getenv("CI")));
        String runId = System.getenv("GITHUB_RUN_ID");
        check(runId != null && runId.matches("[0-9]+"));
        String jdbc = "jdbc:mysql://127.0.0.1:33306/csm_ci";
        check(jdbc.equals(System.getenv("CI_DB_URL")));
        var source = new MysqlDataSource();
        source.setURL("jdbc:mysql://127.0.0.1:33306/?sslMode=DISABLED&allowPublicKeyRetrieval=true");
        source.setUser("root"); source.setPassword(""); // Only the fresh loopback-bound service, never local development.
        try (var c = source.getConnection(); var sql = c.createStatement()) {
            try(var row=sql.executeQuery("SELECT VERSION(),@@port,@@datadir")) {
                check(row.next() && row.getString(1).startsWith("8.0.46") && row.getInt(2)==3306
                        && row.getString(3).startsWith("/var/lib/mysql"));
            }
            try(var row=sql.executeQuery("SELECT COUNT(*) FROM information_schema.schemata WHERE schema_name='csm_ci'")) {
                check(row.next() && row.getInt(1)==0);
            }
            sql.execute("CREATE DATABASE csm_ci");
        }
        source.setURL(jdbc + "?sslMode=DISABLED&allowPublicKeyRetrieval=true");
        var flyway=Flyway.configure().dataSource(source).locations(DemoDatabase.LOCATIONS)
                .createSchemas(false).cleanDisabled(true).baselineOnMigrate(false).outOfOrder(false).javaMigrations(new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions(),new V21__uat_lifecycle_permissions()).target("21").load();
        check(flyway.migrate().migrationsExecuted==11);
        flyway.validate();
        check(Arrays.stream(flyway.info().applied()).map(m->m.getVersion().getVersion()).toList()
                .equals(List.of("1","12","13","14","15","16","17","18","19","20","21","21")));
        String password=random(), appPassword=random();
        try(var c=source.getConnection()) {
            DemoDatabase.seed(c,new BCryptPasswordEncoder().encode(password));
            DemoDatabase.seedReferenceGrants(c);
            var pairs=new HashSet<String>();
            try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT CONCAT(r.code,':',p.code) FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id")) {
                while(rows.next()) pairs.add(rows.getString(1));
            }
            check(pairs.equals(DemoDatabase.expectedGrants()));
            try(var sql=c.createStatement()) {
                sql.execute("CREATE USER 'csm_ci_app'@'%' IDENTIFIED BY '"+appPassword+"'");
                sql.execute("GRANT SELECT,INSERT,UPDATE,DELETE ON csm_ci.* TO 'csm_ci_app'@'%'");
            }
        }
        // Runtime-only secrets: GitHub masking plus its private environment file, never artifacts or CLI args.
        System.out.println("::add-mask::"+password); System.out.println("::add-mask::"+appPassword);
        Path proof=Path.of(System.getenv("RUNNER_TEMP"),"csm-ci-attestation.json");
        Files.writeString(proof,"{\"schema\":\"csm_ci\",\"jdbc\":\""+jdbc+"\",\"runId\":\""+runId+"\",\"baseUrl\":\"http://127.0.0.1:18082\"}");
        Files.writeString(Path.of(System.getenv("GITHUB_ENV")),"CSM_TEST_PASSWORD="+password+"\nCI_APP_DB_PASSWORD="+appPassword
                +"\nCSM_CI_ATTESTATION="+proof+"\n",StandardOpenOption.APPEND);
        System.out.println("PASS: isolated csm_ci, eleven truthful migrations, exact grants and reference-only fixtures.");
    }
    private static String random() { byte[] b=new byte[24];new SecureRandom().nextBytes(b);return HexFormat.of().formatHex(b); }
    private static void check(boolean valid) { if(!valid) throw new IllegalStateException("Unexpected isolated CI bootstrap state"); }
}
