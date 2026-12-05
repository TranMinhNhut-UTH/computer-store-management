package com.computerstore.computer_store_backend.sales.dto;

import java.time.Instant;
import java.util.List;

public final class SalesReturnResponses {
    private SalesReturnResponses() { }

    public record Item(String id, String salesOrderItemId, String productId, String sku, String productName,
            String soldQuantity, String previouslyReturnedQuantity, String quantity, String restockQuantity,
            String unitRefundAmount, String lineRefundAmount) { }

    public record Detail(String id, String returnNo, String orderId, String orderNo, String status,
            String reason, List<Item> items, String totalRefundAmount, String createdBy,
            String confirmedBy, Instant confirmedAt, String cancelledBy, Instant cancelledAt,
            String cancelReason, Instant createdAt, Instant updatedAt, List<String> allowedActions) { }
}
