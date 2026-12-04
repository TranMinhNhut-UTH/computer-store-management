package com.computerstore.computer_store_backend.inventory.controller;

import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentCancellationRequest;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentPageResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentResponse;
import com.computerstore.computer_store_backend.inventory.service.InventoryAdjustmentService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import jakarta.validation.Valid;
import java.net.URI;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/adjustments")
public class InventoryAdjustmentController {
    private final InventoryAdjustmentService adjustments;

    public InventoryAdjustmentController(InventoryAdjustmentService adjustments) { this.adjustments = adjustments; }

    @GetMapping
    public AdjustmentPageResponse list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return adjustments.list(page, size);
    }

    @GetMapping("/{id}")
    public AdjustmentResponse detail(@PathVariable String id) { return adjustments.detail(parseId(id)); }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping("/from-stocktakes/{stocktakeId}")
    public ResponseEntity<AdjustmentResponse> propose(@PathVariable String stocktakeId,
            @Valid @RequestBody AdjustmentProposalRequest request) {
        var created = adjustments.proposeFromStocktake(parseId(stocktakeId), request);
        AdjustmentResponse response = adjustments.detail(created.getId());
        return ResponseEntity.created(URI.create("/api/v1/adjustments/" + response.id())).body(response);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping("/{id}/approve")
    public AdjustmentResponse approve(@PathVariable String id) {
        var approved = adjustments.approve(parseId(id));
        return adjustments.detail(approved.getId());
    }

    private static long parseId(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw invalidId();
        try { return Long.parseLong(value); }
        catch (NumberFormatException ignored) { throw invalidId(); }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping("/{id}/reject")
    public AdjustmentResponse reject(@PathVariable String id, @Valid @RequestBody AdjustmentRejectionRequest request) {
        long parsed = parseId(id);
        adjustments.reject(parsed, request);
        return adjustments.detail(parsed);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping("/{id}/cancel")
    public AdjustmentResponse cancel(@PathVariable String id, @Valid @RequestBody AdjustmentCancellationRequest request) {
        long parsed = parseId(id);
        adjustments.cancel(parsed, request.reason());
        return adjustments.detail(parsed);
    }

    private static BusinessException invalidId() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid adjustment identifier.");
    }
}
