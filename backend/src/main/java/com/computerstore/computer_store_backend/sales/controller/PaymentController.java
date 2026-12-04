package com.computerstore.computer_store_backend.sales.controller;

import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.service.PaymentService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

@RestController
@ConditionalOnProperty(name = "csm.payment.enabled", havingValue = "true")
@RequestMapping("/api/v1/sales-orders/{id}/payments")
public class PaymentController {
    private final PaymentService payments;

    public PaymentController(PaymentService payments) {
        this.payments = payments;
    }

    @GetMapping
    public PaymentService.PaymentPage history(@PathVariable String id,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return payments.history(orderId(id), page, size);
    }

    @PostMapping
    public ResponseEntity<PaymentService.RecordedPayment> record(@PathVariable String id,
            @RequestHeader("Idempotency-Key") String requestKey, @RequestBody JsonNode body) {
        if (!body.isObject() || body.size() != 2
                || !body.path("amount").isString() || !body.path("method").isString()
                || !requestKey.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")) {
            throw invalid();
        }
        PaymentMethod method;
        try {
            method = PaymentMethod.valueOf(body.get("method").asString());
        } catch (IllegalArgumentException error) {
            throw invalid();
        }
        var result = payments.recordPayment(orderId(id), body.get("amount").asString(), method,
                UUID.fromString(requestKey));
        return ResponseEntity.status(result.replayed() ? HttpStatus.OK : HttpStatus.CREATED).body(result);
    }

    private static long orderId(String id) {
        if (!id.matches("[1-9][0-9]{0,18}")) throw invalid();
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException error) {
            throw invalid();
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid payment request.");
    }
}
