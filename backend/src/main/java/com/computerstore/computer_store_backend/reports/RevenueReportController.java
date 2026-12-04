package com.computerstore.computer_store_backend.reports;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "csm.revenue-reports.enabled", havingValue = "true")
public class RevenueReportController {
    private final RevenueReportService reports;

    public RevenueReportController(RevenueReportService reports) {
        this.reports = reports;
    }

    @GetMapping("/api/v1/reports/revenue")
    public RevenueReport report(@RequestParam String fromDate, @RequestParam String toDate,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return reports.report(fromDate, toDate, page, size);
    }
}
