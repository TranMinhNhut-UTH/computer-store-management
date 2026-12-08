package com.computerstore.computer_store_backend.sales.dto;

import java.time.Instant;
import java.util.List;

public final class SalesOrderResponses {
    private SalesOrderResponses() { }

    public record Item(String id, String productId, String sku, String productName, String quantity,
            String unitPrice, String lineTotal) { }

    public record Summary(String id, String orderNo, String status, String customerId,
            String customerName, String totalAmount, String createdBy, Instant createdAt, Instant updatedAt, String creatorFullName) { }

    public record Detail(String id, String orderNo, String status, String customerId, String customerName,
            String notes, List<Item> items, String totalAmount, String createdBy, String confirmedBy,
            Instant confirmedAt, String completedBy, Instant completedAt, String cancelledBy,
            Instant cancelledAt, String cancelReason, Instant createdAt, Instant updatedAt,
            List<String> allowedActions, String creatorFullName) { }

    public record Page(List<Summary> items, int page, int size, long totalElements, int totalPages,
            List<String> allowedActions) { }
}
