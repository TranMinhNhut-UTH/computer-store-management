package com.computerstore.computer_store_backend.purchasing.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public final class PurchaseResponses {
    private PurchaseResponses() { }

    public record Item(String id, String productId, String sku, String productName, String quantity,
            String unitCost, String lineTotal) { }

    public record Summary(String id, String documentNo, String status, String supplierId, String supplierName,
            String totalAmount, String createdBy, Instant createdAt, Instant updatedAt) { }

    public record Detail(String id, String documentNo, String status, String supplierId, String supplierName,
            String notes, List<Item> items, String totalAmount, String createdBy, String confirmedBy,
            String cancelledBy, Instant confirmedAt, Instant cancelledAt, Instant createdAt, Instant updatedAt,
            List<String> allowedActions) { }

    public record Page(List<Summary> items, int page, int size, long totalElements, int totalPages,
            List<String> allowedActions) { }
}
