package com.computerstore.computer_store_backend.inventory.dto.request;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.JsonNode;

public record StocktakeCountRequest(
        @NotNull JsonNode countedQuantity) { }
