package com.computerstore.computer_store_backend.reports;

import java.util.List;

public record RevenueReport(Summary summary, List<ProductTotals> items, int page, int size,
        long totalElements, long totalPages) {
    public record Summary(String grossRevenue, String returnValue, String netRevenue,
            String quantitySold, String quantityReturned, String netQuantity) {}

    public record ProductTotals(String productId, String sku, String productName,
            String quantitySold, String quantityReturned, String netQuantity) {}
}
