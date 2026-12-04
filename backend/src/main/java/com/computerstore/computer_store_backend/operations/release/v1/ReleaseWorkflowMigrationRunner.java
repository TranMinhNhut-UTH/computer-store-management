package com.computerstore.computer_store_backend.operations.release.v1;

import com.computerstore.computer_store_backend.operations.category.v1.V2__register_category_permissions;
import com.computerstore.computer_store_backend.operations.category.v1.V3__grant_category_permissions;
import com.computerstore.computer_store_backend.operations.product.v1.V4__register_product_permissions;
import com.computerstore.computer_store_backend.operations.product.v1.V5__grant_product_permissions;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Manual, local-only rollout. No Spring startup or default migration discovery. */
public final class ReleaseWorkflowMigrationRunner {
    private static final String SCHEMA = "computer_store_dev";
    private static final String URL = "jdbc:mysql://127.0.0.1:3306/" + SCHEMA;

    private ReleaseWorkflowMigrationRunner() {}

    public static void main(String[] args) {
        try {
            require(args.length == 2 && Set.of(args).equals(
                    Set.of("--apply-release-workflows", "--confirm-target=" + SCHEMA)));
            require(URL.equals(System.getenv("DB_URL")));
            var source = new DriverManagerDataSource(URL, credential("DB_USERNAME"), credential("DB_PASSWORD"));
            var db = new JdbcTemplate(source);
            require(SCHEMA.equals(db.queryForObject("SELECT DATABASE()", String.class))
                    && db.queryForObject("SELECT @@port", Integer.class) == 3306
                    && db.queryForObject("SELECT VERSION()", String.class).startsWith("8.0."));
            var flyway = Flyway.configure().dataSource(source).schemas(SCHEMA).defaultSchema(SCHEMA)
                    .locations("classpath:db/migration", "classpath:operations/supplier/v1",
                            "classpath:operations/customer/v1", "classpath:operations/staff/v1",
                            "classpath:operations/session/v1", "classpath:operations/release/v1")
                    .javaMigrations(new V2__register_category_permissions(), new V3__grant_category_permissions(),
                            new V4__register_product_permissions(), new V5__grant_product_permissions())
                    .target("15").createSchemas(false).baselineOnMigrate(false).outOfOrder(false)
                    .cleanDisabled(true).validateOnMigrate(true).placeholderReplacement(false).load();
            verifyHistory(flyway, false);
            require(db.queryForObject("""
                    SELECT COUNT(*) FROM permission WHERE code IN (
                      'ADJUSTMENT_APPROVE','ADJUSTMENT_CANCEL','ADJUSTMENT_PROPOSE','ADJUSTMENT_READ','ADJUSTMENT_REJECT',
                      'PAYMENT_CREATE','PAYMENT_READ','REPORT_REVENUE_READ','REPORT_SALES_READ',
                      'STOCKTAKE_COUNT','STOCKTAKE_READ','STOCKTAKE_START')
                    """, Long.class) == 0);
            require(db.queryForObject("""
                    SELECT COUNT(*) FROM information_schema.tables
                    WHERE table_schema=DATABASE() AND table_name='inventory_adjustment_rejection'
                    """, Long.class) == 0);
            require(db.queryForObject("""
                    SELECT COUNT(*) FROM app_role WHERE code IN ('MANAGER','SALES_STAFF','WAREHOUSE_STAFF')
                    """, Long.class) == 3);
            var result = flyway.migrate();
            require(result.success && result.migrationsExecuted == 3);
            verifyHistory(flyway, true);
            flyway.validate();
            System.out.println("PASS: V13 through V15 applied and validated.");
        } catch (Exception failure) {
            System.err.println("Release rollout stopped. Verify target, schema and Flyway history before any retry.");
            System.exit(1);
        }
    }

    private static void verifyHistory(Flyway flyway, boolean applied) {
        var rows = flyway.info().all();
        require(rows.length == 15);
        for (int i = 0; i < rows.length; i++) {
            var row = rows[i];
            boolean success = i < 12 || applied;
            require(row.getVersion() != null && Integer.toString(i + 1).equals(row.getVersion().getVersion())
                    && row.getState() == (success ? MigrationState.SUCCESS : MigrationState.PENDING)
                    && row.getResolvedChecksum() != null
                    && (!success || row.getResolvedChecksum().equals(row.getAppliedChecksum())));
        }
    }

    private static String credential(String key) {
        String value = System.getenv(key);
        require(value != null && !value.isBlank());
        return value;
    }

    private static void require(boolean valid) {
        if (!valid) throw new IllegalStateException("Unexpected release rollout state.");
    }
}
