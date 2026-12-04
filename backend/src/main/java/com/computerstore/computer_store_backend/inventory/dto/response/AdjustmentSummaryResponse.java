package com.computerstore.computer_store_backend.inventory.dto.response;

import java.time.Instant;

public record AdjustmentSummaryResponse(
        String id, String adjustmentNo, String status, String reason,
        String proposedBy, Instant proposedAt, String stocktakeId) { }
