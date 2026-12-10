package com.computerstore.computer_store_backend.reports;
import com.computerstore.computer_store_backend.identity.authorization.*;
import com.computerstore.computer_store_backend.shared.error.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
public class DashboardService {
 private final JdbcTemplate db;private final PermissionPolicy policy;
 public DashboardService(JdbcTemplate db,PermissionPolicy policy){this.db=db;this.policy=policy;}
 public record Debt(String outstandingAmount){}
 public record Count(long totalElements){}
 public Debt debt(){
  var actor=policy.requirePermission(PermissionCode.PAYMENT_READ.code());policy.requireSalesDocumentScope(PermissionCode.PAYMENT_READ.code(),actor.userId());
  boolean manager=policy.hasRole(PermissionCode.PAYMENT_READ,EmployeeRole.MANAGER);
  // Same due-minus-paid contract as PaymentService, aggregate each child independently.
  var value=db.queryForObject("""
   SELECT COALESCE(SUM(o.total_amount
    - COALESCE((SELECT SUM(i.unit_refund_amount*i.quantity) FROM sales_return_item i JOIN sales_return r ON r.id=i.return_id WHERE r.order_id=o.id AND r.status='CONFIRMED'),0)
    - COALESCE((SELECT SUM(p.amount) FROM payment p WHERE p.order_id=o.id AND p.status='RECORDED'),0)
    + COALESCE((SELECT SUM(f.amount) FROM payment_refund f JOIN payment p ON p.id=f.payment_id WHERE p.order_id=o.id),0)),0)
   FROM sales_order o WHERE o.status IN ('CONFIRMED','COMPLETED') AND (? IS NULL OR o.created_by=?)
   """,java.math.BigDecimal.class,manager?null:actor.userId(),manager?null:actor.userId());
  return new Debt(value.toPlainString());
 }
 public record Pending(long totalElements){}
 public Pending adjustments(){policy.requirePermissionForRole(PermissionCode.ADJUSTMENT_READ,EmployeeRole.MANAGER);return new Pending(db.queryForObject("SELECT COUNT(*) FROM inventory_adjustment WHERE status='PENDING'",Long.class));}
 public Count openStocktakes(){policy.requirePermission(PermissionCode.STOCKTAKE_READ.code());return new Count(db.queryForObject("SELECT COUNT(*) FROM stocktake WHERE status='IN_PROGRESS'",Long.class));}
 public Count myAdjustments(){var actor=policy.requirePermission(PermissionCode.ADJUSTMENT_READ.code());return new Count(db.queryForObject("SELECT COUNT(*) FROM inventory_adjustment WHERE proposed_by=?",Long.class,actor.userId()));}
}
