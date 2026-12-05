package com.computerstore.computer_store_backend.operations.salespolicy.v1;

import com.computerstore.computer_store_backend.operations.category.v1.V2__register_category_permissions;
import com.computerstore.computer_store_backend.operations.category.v1.V3__grant_category_permissions;
import com.computerstore.computer_store_backend.operations.product.v1.V4__register_product_permissions;
import com.computerstore.computer_store_backend.operations.product.v1.V5__grant_product_permissions;
import java.util.Set;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** Manual rollout only; neither a Spring bean nor a default-discovery migration. */
public final class SalesPolicyMigrationRunner {
    private static final String SCHEMA = "computer_store_dev";
    private static final String URL = "jdbc:mysql://127.0.0.1:3306/" + SCHEMA;
    private SalesPolicyMigrationRunner() {}

    public static void main(String[] args) {
        try {
            requireApproval(args, System.getenv("DB_URL"));
            var source = new DriverManagerDataSource(URL, credential("DB_USERNAME"), credential("DB_PASSWORD"));
            var db = new JdbcTemplate(source);
            require(SCHEMA.equals(db.queryForObject("SELECT DATABASE()", String.class))
                    && db.queryForObject("SELECT @@port", Integer.class) == 3306
                    && db.queryForObject("SELECT VERSION()", String.class).startsWith("8.0."));
            var flyway = Flyway.configure().dataSource(source).schemas(SCHEMA).defaultSchema(SCHEMA)
                    .locations("classpath:db/migration", "classpath:operations/supplier/v1",
                            "classpath:operations/customer/v1", "classpath:operations/staff/v1",
                            "classpath:operations/session/v1", "classpath:operations/release/v1",
                            "classpath:operations/salespolicy/v1")
                    .javaMigrations(new V2__register_category_permissions(), new V3__grant_category_permissions(),
                            new V4__register_product_permissions(), new V5__grant_product_permissions())
                    .target("18").createSchemas(false).baselineOnMigrate(false).outOfOrder(false)
                    .cleanDisabled(true).validateOnMigrate(true).placeholderReplacement(false).load();
            verifyHistory(flyway, false);
            var result = flyway.migrate();
            require(result.success && result.migrationsExecuted == 3);
            verifyHistory(flyway, true);
            flyway.validate();
            System.out.println("PASS: V16/V17/V18 applied and validated. Verify grants before enabling callers.");
        } catch (Exception failure) {
            System.err.println("Sales policy rollout stopped. Inspect target, history and grants before any retry.");
            System.exit(1);
        }
    }

    static void requireApproval(String[] args, String url) {
        require(args.length == 2 && Set.of(args).equals(Set.of(
                "--apply-approved-sales-policy", "--confirm-target=" + SCHEMA)));
        require(URL.equals(url));
    }

    private static void verifyHistory(Flyway flyway, boolean applied) {
        var rows = flyway.info().all();
        require(rows.length == 18);
        for (int i = 0; i < rows.length; i++) {
            var row = rows[i];
            boolean success = i < 15 || applied;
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
        if (!valid) throw new IllegalStateException("Unexpected approved sales policy state.");
    }
}
