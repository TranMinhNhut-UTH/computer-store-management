package com.computerstore.computer_store_backend.operations.uat.v1;
import com.computerstore.computer_store_backend.operations.finalpolicy.v1.*;
import com.computerstore.computer_store_backend.operations.runtime.v1.*;

import com.computerstore.computer_store_backend.operations.category.v1.*;
import com.computerstore.computer_store_backend.operations.product.v1.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Manual V21 only. No Spring registration or implicit startup execution. */
public final class UatPolicyMigrationRunner {
    public static final String URL="jdbc:mysql://127.0.0.1:3306/computer_store_dev";
    private UatPolicyMigrationRunner() {}
    public static void main(String[] args) {
        String phase="APPROVAL";
        try {
            requireApproval(args,System.getenv("DB_URL"));
            phase="TARGET_HISTORY_GRANTS";
            var source=new DriverManagerDataSource(URL,credential("DB_USERNAME"),credential("DB_PASSWORD"));
            try(var c=source.getConnection()) {
                try(var sql=c.createStatement();var row=sql.executeQuery("SELECT DATABASE(),@@port,VERSION()")) {
                    check(row.next() && "computer_store_dev".equals(row.getString(1)) && row.getInt(2)==3306 && row.getString(3).startsWith("8.0."));
                }
                verifyHistory(c,20);verifyGrants(c,false);
            }
            phase="FLYWAY_MIGRATE_VALIDATION";
            var flyway=configuration(source);migrateV21(flyway);
            phase="POST_MIGRATION_READBACK";
            try(var c=source.getConnection()){verifyHistory(c,21);verifyGrants(c,true);}
            flyway.validate();
            System.out.println("PASS: V21 checksum -1557248784; 4 new codes / 4 exact pairs; 61 total codes / 85 exact approved grants.");
        } catch(Exception failure) {
            System.err.println("V21 FAILURE phase="+phase+" "+sanitizedFailure(failure));
            System.err.println("V21 rollout stopped. Inspect actual history/grants; no retry, repair, baseline or restore.");
            System.exit(1);
        }
    }
    public static void migrateV21(Flyway flyway) {
        // migrate() performs strict validateOnMigrate while accepting pending migrations.
        // Standalone validate() rejects the intentionally pending V21 before any DML.
        try {
            var result=flyway.migrate();check(result.success && result.migrationsExecuted==1);
        } catch(org.flywaydb.core.api.FlywayException failure) {
            if(failure.getErrorCode()==org.flywaydb.core.api.CoreErrorCode.VALIDATE_ERROR) {
                // Read-only diagnostics, NOT another migration attempt. Never print Flyway's raw messages.
                try {System.err.print(sanitizedValidation(flyway.validateWithResult()));}
                catch(Exception diagnosticFailure) {System.err.println("V21 VALIDATION_DIAGNOSTIC "+sanitizedFailure(diagnosticFailure));}
            }
            throw failure;
        }
    }
    public static String sanitizedValidation(org.flywaydb.core.api.output.ValidateResult result) {
        var output=new StringBuilder();
        for(var invalid:result.invalidMigrations) {
            String version=invalid.version!=null && invalid.version.matches("[0-9]+(?:[._][0-9]+)*")?invalid.version:"UNKNOWN";
            String code=invalid.errorDetails.errorCode instanceof Enum<?> value?value.name():"UNKNOWN";
            output.append("V21 VALIDATION version=").append(version).append(" code=").append(code).append('\n');
        }
        return output.toString();
    }
    public static String sanitizedFailure(Throwable failure) {
        var result=new StringBuilder();int depth=0;
        for(Throwable cause=failure;cause!=null && depth++<8;cause=cause.getCause()) {
            if(!result.isEmpty())result.append(" <- ");
            result.append(cause.getClass().getSimpleName());
            if(cause instanceof org.flywaydb.core.api.FlywayException f && f.getErrorCode() instanceof Enum<?> code)
                result.append(" flywayCode=").append(code.name());
            if(cause instanceof SQLException sql) {
                String state=sql.getSQLState();if(state!=null && state.matches("[A-Z0-9]{5}"))result.append(" sqlState=").append(state);
                result.append(" vendorCode=").append(sql.getErrorCode());
            }
        }
        return result.toString(); // Never exception messages, SQL text, URLs, credentials or row values.
    }
    public static void requireApproval(String[] args,String url) {
        check(args.length==2 && Set.of(args).equals(Set.of("--apply-approved-uat-v1","--confirm-target=computer_store_dev")) && URL.equals(url));
    }
    public static Flyway configuration(DataSource source) {
        return Flyway.configure().dataSource(source).schemas("computer_store_dev").defaultSchema("computer_store_dev")
            .locations("classpath:db/migration","classpath:operations/supplier/v1","classpath:operations/customer/v1",
                "classpath:operations/staff/v1","classpath:operations/session/v1","classpath:operations/release/v1","classpath:operations/salespolicy/v1")
            .javaMigrations(new V2__register_category_permissions(),new V3__grant_category_permissions(),
                new V4__register_product_permissions(),new V5__grant_product_permissions(),new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions(),new V21__uat_lifecycle_permissions())
            .target("21").createSchemas(false).baselineOnMigrate(false).outOfOrder(false).cleanDisabled(true)
            .validateOnMigrate(true).placeholderReplacement(false).load();
    }
    public static void verifyHistory(Connection c,int expected) throws Exception {
        check(expected==20 || expected==21);
        String text=resource("history-v1-v20.tsv");var checksums=new ArrayList<Integer>();
        for(String line:text.lines().toList()) {String[] values=line.split("\t");check(Integer.parseInt(values[0])==checksums.size()+1);checksums.add(Integer.valueOf(values[1]));}
        check(checksums.size()==20);checksums.add(-1557248784);
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT version,checksum,success FROM flyway_schema_history ORDER BY installed_rank")) {
            int count=0;while(rows.next()){check(count<expected && Integer.toString(count+1).equals(rows.getString(1)) && checksums.get(count).equals(rows.getObject(2)) && rows.getBoolean(3));count++;}check(count==expected);
        }
    }
    public static Set<String> approvedGrants() throws Exception {
        var pairs=new TreeSet<String>();for(String line:resource("approved-grants.tsv").lines().toList())check(pairs.add(line.replace('\t',':')));
        check(pairs.size()==85);return Set.copyOf(pairs);
    }
    public static void verifyGrants(Connection c,boolean complete) throws Exception {
        var expected=approvedGrants();var actual=new HashSet<String>();
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT r.code,p.code FROM role_permission rp JOIN app_role r ON r.id=rp.role_id JOIN permission p ON p.id=rp.permission_id")) {
            while(rows.next())check(actual.add(rows.getString(1)+":"+rows.getString(2)));
        }
        check(expected.containsAll(actual)); // Never revoke or silently adopt an unapproved mapping.
        var mandatory=new HashSet<>(expected);if(!complete)mandatory.removeAll(V21__uat_lifecycle_permissions.PAIRS);
        check(actual.containsAll(mandatory));
        var codes=new HashSet<String>();for(String pair:expected)codes.add(pair.split(":")[1]);
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT code,name,description FROM permission")) {
            var found=new HashSet<String>();while(rows.next()){check(codes.contains(rows.getString(1)) && rows.getString(1).equals(rows.getString(2)) && rows.getString(3)==null);check(found.add(rows.getString(1)));}
            if(complete)check(found.equals(codes) && found.size()==61);
        }
        try(var sql=c.createStatement();var rows=sql.executeQuery("SELECT code FROM app_role")) {
            var roles=new HashSet<String>();while(rows.next())check(roles.add(rows.getString(1)));check(roles.equals(Set.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF")));
        }
        if(complete) {check(actual.equals(expected));V21__uat_lifecycle_permissions.verify(c);}
    }

    private static String resource(String name) throws Exception {
        try(var stream=UatPolicyMigrationRunner.class.getResourceAsStream("/operations/uat/v1/"+name)) {check(stream!=null);return new String(stream.readAllBytes(),StandardCharsets.UTF_8);}
    }
    private static String credential(String key){String value=System.getenv(key);check(value!=null&&!value.isBlank());return value;}
    private static void check(boolean valid){if(!valid)throw new IllegalStateException("Unexpected V21 target/history/grants");}
}
