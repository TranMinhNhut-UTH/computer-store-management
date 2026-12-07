package com.computerstore.computer_store_backend.operations.uat.v1;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UatPolicyMigrationRunnerTest {
 @Test void exactFourCodesAndFourManagerGrantsPreserveV20()throws Exception {
  assertEquals(-1557248784,new V21__uat_lifecycle_permissions().getChecksum());
  assertEquals(Set.of("CATEGORY_REACTIVATE","PRODUCT_REACTIVATE","SUPPLIER_REACTIVATE","CUSTOMER_REACTIVATE"),V21__uat_lifecycle_permissions.CODES);
  assertEquals(4,V21__uat_lifecycle_permissions.PAIRS.size());assertTrue(V21__uat_lifecycle_permissions.PAIRS.stream().allMatch(p->p.startsWith("MANAGER:")));
  var grants=UatPolicyMigrationRunner.approvedGrants();assertEquals(85,grants.size());assertEquals(61,grants.stream().map(p->p.split(":")[1]).distinct().count());
  assertTrue(grants.containsAll(com.computerstore.computer_store_backend.operations.finalpolicy.v1.FinalPolicyMigrationRunner.approvedGrants()));
  assertFalse(grants.contains("WAREHOUSE_STAFF:RETURN_READ"));assertFalse(grants.stream().anyMatch(p->p.endsWith(":PAYMENT_VOID")));
 }
 @Test void optInAndExactTargetRequiredBeforeConnection(){
  String[] flags={"--apply-approved-uat-v1","--confirm-target=computer_store_dev"};assertDoesNotThrow(()->UatPolicyMigrationRunner.requireApproval(flags,UatPolicyMigrationRunner.URL));
  for(String url:new String[]{null,"jdbc:mysql://127.0.0.1:3306/computer_store",UatPolicyMigrationRunner.URL+"?x=1"})assertThrows(RuntimeException.class,()->UatPolicyMigrationRunner.requireApproval(flags,url));
  assertThrows(RuntimeException.class,()->UatPolicyMigrationRunner.requireApproval(new String[]{},UatPolicyMigrationRunner.URL));
  assertFalse(V21__uat_lifecycle_permissions.class.isAnnotationPresent(org.springframework.stereotype.Component.class));
 }
}
