package com.computerstore.computer_store_backend.operations.runtime.v1;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RuntimePermissionMigrationRunnerTest {
    @Test void exactApprovalAndTargetBeforeConnection() {
        String[] args={"--apply-approved-runtime-permissions","--confirm-target=computer_store_dev"};
        assertDoesNotThrow(()->RuntimePermissionMigrationRunner.requireApproval(args,RuntimePermissionMigrationRunner.URL));
        for(String[] invalid:new String[][]{{},{args[0]},{args[1]},{args[0],args[0]},{args[0],args[1],"--force"}})
            assertThrows(RuntimeException.class,()->RuntimePermissionMigrationRunner.requireApproval(invalid,RuntimePermissionMigrationRunner.URL));
        for(String url:new String[]{null,RuntimePermissionMigrationRunner.URL+"?x=1",RuntimePermissionMigrationRunner.URL.replace("127.0.0.1","localhost"),"jdbc:mysql://127.0.0.1:3306/computer_store"})
            assertThrows(RuntimeException.class,()->RuntimePermissionMigrationRunner.requireApproval(args,url));
    }
    @Test void immutableExactApprovedPayloadAndNoStartupDiscovery() throws Exception {
        var migration=new V19__reconcile_foundational_permissions();
        assertEquals(-1747038565,migration.getChecksum());assertTrue(migration.canExecuteInTransaction());
        assertEquals(11,V19__reconcile_foundational_permissions.CODES.size());
        var expected=new TreeSet<String>();
        for(String role:List.of("ADMIN","MANAGER","SALES_STAFF","WAREHOUSE_STAFF"))expected.add(role+":INVENTORY_READ");
        for(String code:List.of("INVENTORY_LEDGER_READ","PURCHASE_READ"))for(String role:List.of("MANAGER","WAREHOUSE_STAFF"))expected.add(role+":"+code);
        for(String code:List.of("PURCHASE_CREATE","PURCHASE_UPDATE","PURCHASE_CONFIRM","PURCHASE_CANCEL"))expected.add("WAREHOUSE_STAFF:"+code);
        for(String code:List.of("SALE_CREATE","SALE_UPDATE","SALE_CONFIRM"))expected.add("SALES_STAFF:"+code);
        expected.add("MANAGER:RETURN_READ");expected.add("SALES_STAFF:RETURN_READ");
        assertEquals(expected,new TreeSet<>(V19__reconcile_foundational_permissions.PAIRS));
        assertEquals(17,expected.size());assertFalse(expected.contains("WAREHOUSE_STAFF:RETURN_READ"));
        assertEquals(Set.of("ADMIN:INVENTORY_READ"),expected.stream().filter(x->x.startsWith("ADMIN:")).collect(java.util.stream.Collectors.toSet()));
        var approved=RuntimePermissionMigrationRunner.approvedGrants();assertEquals(76,approved.size());assertTrue(approved.containsAll(expected));
        assertNull(getClass().getResource("/db/migration/V19__reconcile_foundational_permissions.sql"));
        assertFalse(migration.getClass().isAnnotationPresent(org.springframework.stereotype.Component.class));
    }
    @Test void frozenSupportingManifestsCannotDrift() throws Exception {
        var expected=Map.of("approved-grants.tsv",-132783223,"v19-grants.tsv",917784752,"history-v1-v18.tsv",-1221987835);
        for(var entry:expected.entrySet()) {
            try(var stream=getClass().getResourceAsStream("/operations/runtime/v1/"+entry.getKey())) {
                assertNotNull(stream);String text=new String(stream.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8).replace("\r\n","\n");
                var crc=new java.util.zip.CRC32();crc.update(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));assertEquals(entry.getValue(),(int)crc.getValue(),entry.getKey());
            }
        }
    }

    @Test void failureDiagnosticsKeepTechnicalCodesAndExcludeSensitiveMessages() {
        var sql=new java.sql.SQLException("password=do-not-print; token=hidden; INSERT private-row", "45000",1644);
        var failure=new org.flywaydb.core.api.FlywayException("secret connection URL",sql);
        String summary=RuntimePermissionMigrationRunner.sanitizedFailure(failure);
        assertTrue(summary.contains("FlywayException"));assertTrue(summary.contains("SQLException"));
        assertTrue(summary.contains("sqlState=45000"));assertTrue(summary.contains("vendorCode=1644"));
        for(String forbidden:List.of("password","do-not-print","token","hidden","INSERT","private-row","secret","URL"))assertFalse(summary.contains(forbidden),forbidden);
    }

}
