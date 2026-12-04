package com.computerstore.computer_store_backend.reports;

import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.RoleResolutionService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.REPORT_REVENUE_READ;
import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.REPORT_SALES_READ;

@Service
public class RevenueReportService {
    private final RoleResolutionService roles;
    private final RevenueReportRepository reports;

    RevenueReportService(RoleResolutionService roles, RevenueReportRepository reports) {
        this.roles = roles;
        this.reports = reports;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public RevenueReport report(String fromDate, String throughDate, int page, int size) {
        var access = roles.resolveCurrent();
        if (!access.roles().contains(EmployeeRole.MANAGER)
                || !access.permissionCodes().contains(REPORT_REVENUE_READ.code())
                || !access.permissionCodes().contains(REPORT_SALES_READ.code())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, ErrorCode.ACCESS_DENIED.detail());
        }
        var period = RevenuePeriod.parse(fromDate, throughDate);
        var paging = ListPagination.request(page, size, "sku",
                () -> new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid revenue report pagination."));
        var revenue = reports.revenue(period);
        var products = reports.productTotals(period, paging);
        return new RevenueReport(new RevenueReport.Summary(
                revenue.gross().toPlainString(), revenue.returned().toPlainString(), revenue.net().toPlainString(),
                products.sold().toPlainString(), products.returned().toPlainString(),
                products.sold().subtract(products.returned()).toPlainString()),
                products.items(), page, size, products.count(), Math.ceilDiv(products.count(), size));
    }
}
