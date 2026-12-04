package com.computerstore.computer_store_backend.inventory.dto.response;

import java.time.Instant;
import java.util.List;

public record StocktakeResponse(
        String id, String stocktakeNo, String status, String performedBy,
        Instant startedAt, Instant completedAt, String notes,
        List<StocktakeItemResponse> items) { }
