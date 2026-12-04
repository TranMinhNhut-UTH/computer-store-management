package com.computerstore.computer_store_backend.inventory.dto.response;

import java.time.Instant;
import java.util.List;

public record AdjustmentResponse(
        String id, String adjustmentNo, String status, String reason,
        String proposedById, String proposedBy, String approvedBy, Instant proposedAt, Instant approvedAt,
        String stocktakeId, String stocktakeNo, List<AdjustmentItemResponse> items,
        String rejectedBy, Instant rejectedAt, String rejectionReason,
        String recountStocktakeId, String recountStocktakeNo, String cancellationReason) { }
