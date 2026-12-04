package com.computerstore.computer_store_backend.sales.dto;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class SalesOrderRequests {
    private SalesOrderRequests() { }

    public record Create(String customerId, String notes) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales order field.");
        }
    }

    public record Update(String customerId, String notes) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales order field.");
        }
    }

    public record Item(@NotBlank String productId, @NotBlank String quantity) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales order item field.");
        }
    }

    public record Cancel(@NotBlank @Size(max = 500) String reason) {
        @JsonAnySetter
        public void rejectUnknown(String field, Object value) {
            throw new IllegalArgumentException("Unsupported sales order cancellation field.");
        }
    }
}
