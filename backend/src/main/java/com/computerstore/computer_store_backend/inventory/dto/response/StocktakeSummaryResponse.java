package com.computerstore.computer_store_backend.inventory.dto.response;

import java.time.Instant;

public record StocktakeSummaryResponse(
        String id, String stocktakeNo, String status, String performedBy,
        Instant startedAt, Instant completedAt) { }
