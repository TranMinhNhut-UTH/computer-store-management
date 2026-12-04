package com.computerstore.computer_store_backend.inventory.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import tools.jackson.databind.JsonNode;

public record StocktakeStartRequest(
        @NotNull String stocktakeNo,
        @NotEmpty List<@NotNull JsonNode> productIds,
        @Size(max = 1000) String notes) { }
