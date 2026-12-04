package com.computerstore.computer_store_backend.inventory.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AdjustmentProposalRequest(
        @NotBlank @Size(max = 40) String adjustmentNo,
        @NotBlank @Size(max = 500) String reason) { }
