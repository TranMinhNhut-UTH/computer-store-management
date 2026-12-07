package com.computerstore.computer_store_backend.identity.authorization;

import java.util.Optional;

/**
 * Final approved V1 catalog; runtime database grants are still required.
 * DENIED codes cannot be activated by a mistaken database grant.
 */
public enum PermissionCode {
    // Identity / Employee
    EMPLOYEE_READ(Module.IDENTITY_EMPLOYEE, Status.APPROVED),
    EMPLOYEE_CREATE(Module.IDENTITY_EMPLOYEE, Status.APPROVED),
    EMPLOYEE_UPDATE(Module.IDENTITY_EMPLOYEE, Status.APPROVED),
    EMPLOYEE_LOCK(Module.IDENTITY_EMPLOYEE, Status.APPROVED),
    EMPLOYEE_UNLOCK(Module.IDENTITY_EMPLOYEE, Status.APPROVED),
    EMPLOYEE_ROLE_ASSIGN(Module.IDENTITY_EMPLOYEE, Status.APPROVED),

    // Role / Permission
    ROLE_READ(Module.ROLE_PERMISSION, Status.APPROVED),
    PERMISSION_READ(Module.ROLE_PERMISSION, Status.APPROVED),

    // Category
    CATEGORY_READ(Module.CATEGORY, Status.APPROVED),
    CATEGORY_CREATE(Module.CATEGORY, Status.APPROVED),
    CATEGORY_UPDATE(Module.CATEGORY, Status.APPROVED),
    CATEGORY_DEACTIVATE(Module.CATEGORY, Status.APPROVED),
    CATEGORY_REACTIVATE(Module.CATEGORY, Status.APPROVED),

    // Product
    PRODUCT_READ(Module.PRODUCT, Status.APPROVED),
    PRODUCT_CREATE(Module.PRODUCT, Status.APPROVED),
    PRODUCT_UPDATE(Module.PRODUCT, Status.APPROVED),
    PRODUCT_PRICE_UPDATE(Module.PRODUCT, Status.APPROVED),
    PRODUCT_DEACTIVATE(Module.PRODUCT, Status.APPROVED),
    PRODUCT_REACTIVATE(Module.PRODUCT, Status.APPROVED),

    // Supplier / Customer
    SUPPLIER_READ(Module.SUPPLIER, Status.APPROVED),
    SUPPLIER_CREATE(Module.SUPPLIER, Status.APPROVED),
    SUPPLIER_UPDATE(Module.SUPPLIER, Status.APPROVED),
    SUPPLIER_DEACTIVATE(Module.SUPPLIER, Status.APPROVED),
    SUPPLIER_REACTIVATE(Module.SUPPLIER, Status.APPROVED),
    CUSTOMER_READ(Module.CUSTOMER, Status.APPROVED),
    CUSTOMER_CREATE(Module.CUSTOMER, Status.APPROVED),
    CUSTOMER_UPDATE(Module.CUSTOMER, Status.APPROVED),
    CUSTOMER_DEACTIVATE(Module.CUSTOMER, Status.APPROVED),
    CUSTOMER_REACTIVATE(Module.CUSTOMER, Status.APPROVED),

    // Purchasing
    PURCHASE_READ(Module.PURCHASING, Status.APPROVED),
    PURCHASE_CREATE(Module.PURCHASING, Status.APPROVED),
    PURCHASE_UPDATE(Module.PURCHASING, Status.APPROVED),
    PURCHASE_CONFIRM(Module.PURCHASING, Status.APPROVED),
    PURCHASE_CANCEL(Module.PURCHASING, Status.APPROVED),

    // Inventory / Ledger / Stocktake / Adjustment
    INVENTORY_READ(Module.INVENTORY, Status.APPROVED),
    INVENTORY_LEDGER_READ(Module.INVENTORY_LEDGER, Status.APPROVED),
    STOCKTAKE_READ(Module.STOCKTAKE, Status.APPROVED),
    STOCKTAKE_START(Module.STOCKTAKE, Status.APPROVED),
    STOCKTAKE_COUNT(Module.STOCKTAKE, Status.APPROVED),
    ADJUSTMENT_READ(Module.INVENTORY_ADJUSTMENT, Status.APPROVED),
    ADJUSTMENT_PROPOSE(Module.INVENTORY_ADJUSTMENT, Status.APPROVED),
    ADJUSTMENT_APPROVE(Module.INVENTORY_ADJUSTMENT, Status.APPROVED),
    ADJUSTMENT_REJECT(Module.INVENTORY_ADJUSTMENT, Status.APPROVED),
    ADJUSTMENT_CANCEL(Module.INVENTORY_ADJUSTMENT, Status.APPROVED),

    // Sales / Payment / Return / Refund
    SALE_READ(Module.SALES, Status.APPROVED),
    SALE_CREATE(Module.SALES, Status.APPROVED),
    SALE_UPDATE(Module.SALES, Status.APPROVED),
    SALE_CONFIRM(Module.SALES, Status.APPROVED),
    SALE_COMPLETE(Module.SALES, Status.APPROVED),
    SALE_CANCEL(Module.SALES, Status.APPROVED),
    PAYMENT_READ(Module.PAYMENT, Status.APPROVED),
    PAYMENT_CREATE(Module.PAYMENT, Status.APPROVED),
    PAYMENT_VOID(Module.PAYMENT, Status.DENIED),
    RETURN_READ(Module.RETURN, Status.APPROVED),
    RETURN_CREATE(Module.RETURN, Status.APPROVED),
    RETURN_UPDATE(Module.RETURN, Status.APPROVED),
    RETURN_CONFIRM(Module.RETURN, Status.APPROVED),
    RETURN_CANCEL(Module.RETURN, Status.APPROVED),
    REFUND_READ(Module.REFUND, Status.APPROVED),
    REFUND_CREATE(Module.REFUND, Status.APPROVED),

    // Reports
    REPORT_REVENUE_READ(Module.REPORTS, Status.APPROVED),
    REPORT_SALES_READ(Module.REPORTS, Status.APPROVED),
    REPORT_INVENTORY_READ(Module.REPORTS, Status.DENIED),
    REPORT_LOW_STOCK_READ(Module.REPORTS, Status.DENIED);

    public enum Status {
        APPROVED,
        DENIED
    }

    public enum Module {
        IDENTITY_EMPLOYEE, ROLE_PERMISSION, CATEGORY, PRODUCT, SUPPLIER, CUSTOMER,
        PURCHASING, INVENTORY, INVENTORY_LEDGER, STOCKTAKE, INVENTORY_ADJUSTMENT,
        SALES, PAYMENT, RETURN, REFUND, REPORTS
    }

    private final Module module;
    private final Status status;

    PermissionCode(Module module, Status status) {
        this.module = module;
        this.status = status;
    }

    public String code() { return name(); }
    public Module module() { return module; }
    public Status status() { return status; }

    /** Exact lookup only; never normalize a misspelled or client-provided code into a permission. */
    public static Optional<PermissionCode> fromCode(String code) {
        if (code == null) return Optional.empty();
        try {
            return Optional.of(valueOf(code));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }
}
