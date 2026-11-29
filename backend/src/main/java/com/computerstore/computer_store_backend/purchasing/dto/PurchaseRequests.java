package com.computerstore.computer_store_backend.purchasing.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;

public final class PurchaseRequests {
    private PurchaseRequests() { }

    public record Create(String supplierId, String notes) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) { throw new IllegalArgumentException("Unsupported purchase field."); }
    }

    public record Update(String supplierId, String notes) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) { throw new IllegalArgumentException("Unsupported purchase field."); }
    }

    public record Item(String productId, @NotBlank String quantity, @NotBlank String unitCost) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) { throw new IllegalArgumentException("Unsupported purchase item field."); }
    }

    public record Cancel(@NotBlank String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) { throw new IllegalArgumentException("Unsupported purchase cancellation field."); }
    }
}
