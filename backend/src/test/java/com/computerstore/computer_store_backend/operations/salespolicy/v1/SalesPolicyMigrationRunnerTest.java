package com.computerstore.computer_store_backend.operations.salespolicy.v1;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SalesPolicyMigrationRunnerTest {
    @Test void migrationsAreNotOnTheDefaultStartupLocation() {
        var resources = getClass().getClassLoader();
        for (String file : new String[]{"V16__register_sales_return_permissions.sql", "V17__grant_sales_return_permissions.sql"}) {
            assertNull(resources.getResource("db/migration/" + file));
            assertNotNull(resources.getResource("operations/salespolicy/v1/" + file));
        }
    }

    @Test void exactFlagsAndTargetAreRequiredBeforeConnecting() {
        String[] flags = {"--apply-approved-sales-policy", "--confirm-target=computer_store_dev"};
        String url = "jdbc:mysql://127.0.0.1:3306/computer_store_dev";
        assertDoesNotThrow(() -> SalesPolicyMigrationRunner.requireApproval(flags, url));
        for (String[] invalid : new String[][]{{}, {flags[0]}, {flags[1]}, {flags[0], flags[0]},
                {flags[0], flags[1], "--force"}}) {
            assertThrows(RuntimeException.class, () -> SalesPolicyMigrationRunner.requireApproval(invalid, url));
        }
        for (String invalid : new String[]{null, url + "?createDatabaseIfNotExist=true",
                url.replace("127.0.0.1", "localhost"), url.replace("computer_store_dev", "computer_store")}) {
            assertThrows(RuntimeException.class, () -> SalesPolicyMigrationRunner.requireApproval(flags, invalid));
        }
    }
}
