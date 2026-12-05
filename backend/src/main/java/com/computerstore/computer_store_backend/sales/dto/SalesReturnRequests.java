package com.computerstore.computer_store_backend.sales.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class SalesReturnRequests {
    private SalesReturnRequests() { }

    public record Create(@NotBlank @Size(max = 500) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales return field.");
        }
    }

    public record Update(@NotBlank @Size(max = 500) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales return field.");
        }
    }

    public record Item(@NotBlank String salesOrderItemId, @NotBlank String quantity,
            @NotBlank String restockQuantity) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales return item field.");
        }
    }

    public record Cancel(@NotBlank @Size(max = 500) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales return cancellation field.");
        }
    }
}
