package com.computerstore.computer_store_backend.identity.controller;

import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.RoleResolutionService;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.beans.factory.annotation.Value;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.*;

@RestController
public class UiCapabilitiesController {
    private static final List<PermissionCode> UI_CODES = List.of(
            CATEGORY_READ, CATEGORY_CREATE, CATEGORY_UPDATE, CATEGORY_DEACTIVATE,
            PRODUCT_READ, PRODUCT_CREATE, PRODUCT_PRICE_UPDATE, SUPPLIER_READ, CUSTOMER_READ,
            CUSTOMER_DEACTIVATE, CATEGORY_REACTIVATE, PRODUCT_REACTIVATE, SUPPLIER_REACTIVATE, CUSTOMER_REACTIVATE,
            INVENTORY_READ, INVENTORY_LEDGER_READ, PURCHASE_READ, PURCHASE_CREATE,
            SALE_READ, SALE_CREATE, SALE_UPDATE, SALE_CONFIRM, SALE_COMPLETE, SALE_CANCEL,
            RETURN_READ, RETURN_CREATE, RETURN_UPDATE, RETURN_CONFIRM, RETURN_CANCEL,
            PURCHASE_UPDATE, PURCHASE_CONFIRM, PURCHASE_CANCEL);
    private static final List<PermissionCode> INVENTORY_WORKFLOW_CODES = List.of(
            STOCKTAKE_READ, STOCKTAKE_START, STOCKTAKE_COUNT,
            ADJUSTMENT_READ, ADJUSTMENT_PROPOSE, ADJUSTMENT_APPROVE, ADJUSTMENT_REJECT, ADJUSTMENT_CANCEL);
    private final RoleResolutionService roles;
    private final boolean staffManagement;
    @Value("${csm.payment.enabled:false}")
    private boolean payment;
    @Value("${csm.revenue-reports.enabled:false}")
    private boolean revenueReports;
    @Value("${csm.inventory-workflows.enabled:false}")
    private boolean inventoryWorkflows;

    public UiCapabilitiesController(RoleResolutionService roles,
            @Value("${csm.staff-management.enabled:false}") boolean staffManagement) {
        this.roles = roles;
        this.staffManagement = staffManagement;
    }

    @GetMapping("/api/v1/auth/ui-capabilities")
    public UiCapabilities capabilities() {
        var access = roles.resolveCurrent();
        var codes = staffManagement && access.roles().contains(EmployeeRole.ADMIN)
                ? Stream.concat(UI_CODES.stream(), Stream.of(EMPLOYEE_READ, ROLE_READ, PERMISSION_READ)) : UI_CODES.stream();
        if (payment) codes = Stream.concat(codes, Stream.of(PAYMENT_READ, PAYMENT_CREATE, REFUND_READ));
        if (inventoryWorkflows) codes = Stream.concat(codes, INVENTORY_WORKFLOW_CODES.stream());
        if (revenueReports && access.roles().contains(EmployeeRole.MANAGER)) {
            codes = Stream.concat(codes, Stream.of(REPORT_REVENUE_READ, REPORT_SALES_READ));
        }
        return new UiCapabilities(codes
                .filter(code -> !code.code().endsWith("_REACTIVATE") || access.roles().contains(EmployeeRole.MANAGER))
                .filter(code -> code.status() == PermissionCode.Status.APPROVED)
                .filter(code -> (code != ROLE_READ && code != PERMISSION_READ) || access.roles().contains(EmployeeRole.ADMIN))
                .filter(code -> code != CUSTOMER_DEACTIVATE || access.roles().contains(EmployeeRole.MANAGER))
                .filter(code -> code != ADJUSTMENT_REJECT || access.roles().contains(EmployeeRole.MANAGER))
                .filter(code -> code != ADJUSTMENT_CANCEL || access.roles().contains(EmployeeRole.WAREHOUSE_STAFF))
                .filter(code -> code != RETURN_CONFIRM || access.roles().contains(EmployeeRole.MANAGER))
                .map(PermissionCode::code)
                .filter(access.permissionCodes()::contains)
                .toList());
    }

    public record UiCapabilities(List<String> permissions) { }
}
