package com.computerstore.computer_store_backend.inventory.dto.response;

import java.time.Instant;

public record StocktakeItemResponse(
        String id, String productId, String sku, String productName,
        String systemQuantity, String countedQuantity, String variance,
        Instant snapshotAt, Instant countedAt, String restrictionStatus) { }
