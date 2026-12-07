package com.computerstore.computer_store_backend.operations.finalpolicy.v1;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class FinalPolicyMigrationRunnerTest {
 @Test void exactImmutableFourCodesFivePairsAndNoDeniedMappings()throws Exception {
  assertEquals(-63371400,new V20__final_v1_permissions().getChecksum());
  assertEquals(Set.of("ROLE_READ","PERMISSION_READ","CUSTOMER_DEACTIVATE","REFUND_READ"),V20__final_v1_permissions.CODES);
  assertEquals(Set.of("ADMIN:ROLE_READ","ADMIN:PERMISSION_READ","MANAGER:CUSTOMER_DEACTIVATE","MANAGER:REFUND_READ","SALES_STAFF:REFUND_READ"),Set.copyOf(V20__final_v1_permissions.PAIRS));
  var grants=FinalPolicyMigrationRunner.approvedGrants();assertEquals(81,grants.size());
  assertTrue(grants.containsAll(com.computerstore.computer_store_backend.operations.runtime.v1.RuntimePermissionMigrationRunner.approvedGrants()));
  for(String pair:grants)assertFalse(pair.endsWith(":PAYMENT_VOID") || pair.endsWith(":REPORT_INVENTORY_READ") || pair.endsWith(":REPORT_LOW_STOCK_READ"));
 }
 @Test void strictApprovalAndTarget() {
  String[] flags={"--apply-approved-final-v1","--confirm-target=computer_store_dev"};
  assertDoesNotThrow(()->FinalPolicyMigrationRunner.requireApproval(flags,FinalPolicyMigrationRunner.URL));
  for(String[] invalid:new String[][]{{},{flags[0]},{flags[1]},{flags[0],flags[0]},{flags[0],flags[1],"--force"}})assertThrows(RuntimeException.class,()->FinalPolicyMigrationRunner.requireApproval(invalid,FinalPolicyMigrationRunner.URL));
  for(String url:new String[]{null,FinalPolicyMigrationRunner.URL+"?x=1",FinalPolicyMigrationRunner.URL.replace("127.0.0.1","localhost"),"jdbc:mysql://127.0.0.1:3306/computer_store"})assertThrows(RuntimeException.class,()->FinalPolicyMigrationRunner.requireApproval(flags,url));
 }
 @Test void noAutomaticDiscovery() {
  assertFalse(V20__final_v1_permissions.class.isAnnotationPresent(org.springframework.stereotype.Component.class));
  assertNull(getClass().getResource("/db/migration/V20__final_v1_permissions.sql"));
 }
}
