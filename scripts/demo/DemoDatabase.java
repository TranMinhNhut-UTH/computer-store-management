import com.computerstore.computer_store_backend.operations.uat.v1.V21__uat_lifecycle_permissions;
import com.computerstore.computer_store_backend.operations.uat.v1.V21__uat_lifecycle_permissions;
import com.computerstore.computer_store_backend.operations.finalpolicy.v1.V20__final_v1_permissions;
import com.computerstore.computer_store_backend.operations.runtime.v1.V19__reconcile_foundational_permissions;
import com.mysql.cj.jdbc.MysqlDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;

/** Bootstrap for the isolated demo instance only. Run through demo.py. */
class DemoDatabase {
    private static final String SCHEMA = "csm_demo";
    static final String[] LOCATIONS = {
            "classpath:db/migration", "classpath:operations/session/v1", "classpath:operations/release/v1",
            "classpath:operations/salespolicy/v1"
    };
    private static final Set<String> RELEASE_GRANTS = Set.of(
            "MANAGER:PAYMENT_READ", "MANAGER:REPORT_REVENUE_READ", "MANAGER:REPORT_SALES_READ",
            "MANAGER:STOCKTAKE_READ", "MANAGER:ADJUSTMENT_READ", "MANAGER:ADJUSTMENT_APPROVE",
            "MANAGER:ADJUSTMENT_REJECT", "SALES_STAFF:PAYMENT_READ", "SALES_STAFF:PAYMENT_CREATE",
            "WAREHOUSE_STAFF:STOCKTAKE_READ", "WAREHOUSE_STAFF:STOCKTAKE_START",
            "WAREHOUSE_STAFF:STOCKTAKE_COUNT", "WAREHOUSE_STAFF:ADJUSTMENT_READ",
            "WAREHOUSE_STAFF:ADJUSTMENT_PROPOSE", "WAREHOUSE_STAFF:ADJUSTMENT_CANCEL");

    // Explicit approved reference grants, not history entries for the guarded V2-V11 migrations.
    private static final List<String> REFERENCE_GRANTS = List.of(
            "ADMIN:EMPLOYEE_READ EMPLOYEE_CREATE EMPLOYEE_UPDATE EMPLOYEE_LOCK EMPLOYEE_UNLOCK EMPLOYEE_ROLE_ASSIGN",
            "MANAGER:CATEGORY_READ CATEGORY_CREATE CATEGORY_UPDATE CATEGORY_DEACTIVATE PRODUCT_READ PRODUCT_CREATE PRODUCT_UPDATE PRODUCT_PRICE_UPDATE PRODUCT_DEACTIVATE SUPPLIER_READ SUPPLIER_CREATE SUPPLIER_UPDATE SUPPLIER_DEACTIVATE CUSTOMER_READ",
            "SALES_STAFF:CATEGORY_READ PRODUCT_READ CUSTOMER_READ CUSTOMER_CREATE CUSTOMER_UPDATE",
            "WAREHOUSE_STAFF:CATEGORY_READ PRODUCT_READ SUPPLIER_READ");

    static Set<String> expectedGrants() {
        var expected = new java.util.HashSet<>(RELEASE_GRANTS);
        expected.addAll(V19__reconcile_foundational_permissions.PAIRS);
        expected.addAll(V20__final_v1_permissions.PAIRS);
        expected.addAll(V21__uat_lifecycle_permissions.PAIRS);
        expected.addAll(V21__uat_lifecycle_permissions.PAIRS);
        for (String row : REFERENCE_GRANTS) {
            String[] parts = row.split(":");
            for (String code : parts[1].split(" ")) expected.add(parts[0] + ":" + code);
        }
        for (String role : List.of("MANAGER", "SALES_STAFF")) {
            for (String code : List.of("SALE_READ", "SALE_COMPLETE", "SALE_CANCEL", "PAYMENT_READ", "PAYMENT_CREATE",
                    "RETURN_CREATE", "RETURN_UPDATE", "RETURN_CANCEL", "REFUND_CREATE")) expected.add(role + ":" + code);
        }
        expected.add("MANAGER:RETURN_CONFIRM");
        return Set.copyOf(expected);
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Exception failure) {
            System.err.println("Demo database setup failed: " + failure.getClass().getSimpleName()
                    + (failure instanceof SQLException sql ? " / SQLSTATE " + sql.getSQLState() : ""));
            System.exit(1);
        }
    }

    private static void run(String[] args) throws Exception {
        check(args.length == 3 && args[0].matches("csm-demo-[a-f0-9]{32}"));
        Path data = Path.of(args[1]).toRealPath();
        boolean initialize = "init".equals(args[2]);
        check(initialize || "resume".equals(args[2]));
        var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String appPassword = input.readLine();
        String demoPassword = input.readLine();
        check(appPassword != null && appPassword.matches("[A-Za-z0-9]{32,64}"));
        String prefix = "jdbc:mysql://127.0.0.1/";
        String options = "?socketFactory=com.mysql.cj.protocol.NamedPipeSocketFactory&path="
                + URLEncoder.encode("\\\\.\\pipe\\" + args[0], StandardCharsets.UTF_8)
                + "&sslMode=DISABLED&connectTimeout=1000";
        var server = source(prefix + options);
        try (var c = server.getConnection(); var sql = c.createStatement()) {
            verify(c, args[0], data);
            if (initialize) sql.execute("CREATE DATABASE " + SCHEMA);
        }
        var db = source(prefix + SCHEMA + options);
        try (var c = db.getConnection()) {
            verify(c, args[0], data);
            check(SCHEMA.equals(scalar(c, "SELECT DATABASE()")));
        }
        var flyway = Flyway.configure().dataSource(db).schemas(SCHEMA).defaultSchema(SCHEMA)
                .locations(LOCATIONS).createSchemas(false).cleanDisabled(true)
                .baselineOnMigrate(false).outOfOrder(false).javaMigrations(new V19__reconcile_foundational_permissions(),new V20__final_v1_permissions(),new V21__uat_lifecycle_permissions()).target("21").load();
        check(java.util.Arrays.stream(flyway.info().all()).map(row -> row.getVersion().getVersion()).toList()
                .equals(List.of("1", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "21")));
        // An older demo may be upgraded with the actual V16-V18 SQL, never with production runners.
        var migrated = flyway.migrate();
        check(migrated.success && (initialize ? migrated.migrationsExecuted == 11
                : migrated.migrationsExecuted == 0 || migrated.migrationsExecuted == 1 || migrated.migrationsExecuted == 2 || migrated.migrationsExecuted == 3 || migrated.migrationsExecuted == 6));
        if (initialize) {
            check(demoPassword != null && demoPassword.length() >= 12
                    && demoPassword.getBytes(StandardCharsets.UTF_8).length <= 72);
            try (var c = db.getConnection()) {
                verify(c, args[0], data);
                seed(c, new BCryptPasswordEncoder().encode(demoPassword));
            }
        }
        flyway.validate();
        check(List.of("1", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "21").equals(java.util.Arrays.stream(flyway.info().applied())
                .map(row -> row.getVersion().getVersion()).toList()));
        try (var c = db.getConnection()) {
            verify(c, args[0], data);
            seedReferenceGrants(c);
            var found = new java.util.HashSet<String>();
            try (var sql = c.createStatement(); var rows = sql.executeQuery("""
                    SELECT CONCAT(r.code, ':', p.code)
                    FROM role_permission rp JOIN permission p ON p.id=rp.permission_id
                    JOIN app_role r ON r.id=rp.role_id
                    """)) {
                while (rows.next()) found.add(rows.getString(1));
            }
            check(expectedGrants().equals(found));
            long codeCount = expectedGrants().stream().map(pair -> pair.split(":")[1]).distinct().count();
            check(Long.toString(codeCount).equals(scalar(c, """
                    SELECT COUNT(*) FROM permission WHERE BINARY code = BINARY name AND description IS NULL
                    """)));
            try (var sql = c.createStatement()) {
                sql.execute("CREATE USER IF NOT EXISTS 'csm_demo_app'@'localhost' IDENTIFIED BY '" + appPassword + "'");
                sql.execute("ALTER USER 'csm_demo_app'@'localhost' IDENTIFIED BY '" + appPassword + "'");
                sql.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON csm_demo.* TO 'csm_demo_app'@'localhost'");
            }
        }
        System.out.println("Demo migrations 1, 12-21 validated; exact reference and workflow grants verified.");
    }

    static void seed(Connection c, String hash) throws SQLException {
        c.setAutoCommit(false);
        try (var user = c.prepareStatement("""
                INSERT INTO app_user(username,password_hash,full_name,created_at,updated_at)
                VALUES (?,?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                """); var role = c.prepareStatement("""
                INSERT INTO user_role(user_id,role_id,assigned_at)
                SELECT u.id,r.id,UTC_TIMESTAMP(6) FROM app_user u JOIN app_role r ON r.code=?
                WHERE u.username=?
                """); var sql = c.createStatement()) {
            for (var fixture : List.of("admin:ADMIN", "manager:MANAGER", "sales:SALES_STAFF", "warehouse:WAREHOUSE_STAFF")) {
                var identity = fixture.split(":");
                String name = identity[0] + ".demo";
                user.setString(1, name);
                user.setString(2, hash);
                user.setString(3, name);
                user.executeUpdate();
                role.setString(1, identity[1]);
                role.setString(2, name);
                role.executeUpdate();
            }
            sql.executeUpdate("""
                    INSERT INTO category(id,code,name,is_active,created_at,updated_at)
                    VALUES(1,'DEMO','Demo',TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                    """);
            for (int id = 1; id <= 4; id++) {
                sql.executeUpdate("""
                        INSERT INTO product(id,sku,name,category_id,selling_price,min_stock_level,is_active,created_at,updated_at)
                        VALUES(%d,'DEMO-%d','Demo product %d',1,1000,1,TRUE,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                        """.formatted(id, id, id));
                sql.executeUpdate("""
                        INSERT INTO inventory(product_id,quantity_on_hand,created_at,updated_at)
                        VALUES(%d,10,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))
                        """.formatted(id));
            }
            sql.executeUpdate("INSERT INTO supplier(code,name,created_at,updated_at) VALUES('DEMO','Demo supplier',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            sql.executeUpdate("INSERT INTO customer(code,full_name,created_at,updated_at) VALUES('DEMO','Demo customer',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6))");
            c.commit();
        } catch (SQLException | RuntimeException failure) {
            c.rollback();
            throw failure;
        } finally {
            c.setAutoCommit(true);
        }
    }

    static void seedReferenceGrants(Connection c) throws SQLException {
        c.setAutoCommit(false);
        try (var catalog = c.prepareStatement("""
                INSERT INTO permission(code,name,created_at,updated_at)
                SELECT ?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6) WHERE NOT EXISTS(SELECT 1 FROM permission WHERE code=?)
                """); var grant = c.prepareStatement("""
                INSERT INTO role_permission(role_id,permission_id,created_at)
                SELECT r.id,p.id,UTC_TIMESTAMP(6) FROM app_role r JOIN permission p
                WHERE r.code=? AND p.code=? AND BINARY p.name=BINARY p.code AND p.description IS NULL
                  AND NOT EXISTS(SELECT 1 FROM role_permission rp WHERE rp.role_id=r.id AND rp.permission_id=p.id)
                """)) {
            for (String row : REFERENCE_GRANTS) {
                String[] parts = row.split(":");
                for (String code : parts[1].split(" ")) {
                    catalog.setString(1, code); catalog.setString(2, code); catalog.setString(3, code);
                    catalog.executeUpdate();
                    grant.setString(1, parts[0]); grant.setString(2, code); grant.executeUpdate();
                }
            }
            c.commit();
        } catch (SQLException | RuntimeException failure) {
            c.rollback(); throw failure;
        } finally { c.setAutoCommit(true); }
    }

    private static void verify(Connection c, String pipe, Path data) throws Exception {
        check("1".equals(scalar(c, "SELECT @@skip_networking")));
        check(pipe.equals(scalar(c, "SELECT @@socket")));
        check(data.equals(Path.of(scalar(c, "SELECT @@datadir")).toRealPath()));
        check(scalar(c, "SELECT VERSION()").startsWith("8.0."));
    }

    private static MysqlDataSource source(String url) {
        var source = new MysqlDataSource();
        source.setURL(url);
        source.setUser("root");
        return source;
    }

    private static String scalar(Connection c, String query) throws SQLException {
        try (var sql = c.createStatement(); var row = sql.executeQuery(query)) {
            check(row.next());
            return row.getString(1);
        }
    }

    private static void check(boolean expected) {
        if (!expected) throw new IllegalStateException("Unexpected demo database state.");
    }
}
