package com.computerstore.computer_store_backend.inventory.dto.response;

public record AdjustmentItemResponse(
        String id, String productId, String sku, String productName, String quantityDelta) { }
