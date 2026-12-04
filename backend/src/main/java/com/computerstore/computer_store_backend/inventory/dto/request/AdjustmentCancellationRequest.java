package com.computerstore.computer_store_backend.inventory.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdjustmentCancellationRequest(@NotBlank @Size(max = 500) String reason) {}
