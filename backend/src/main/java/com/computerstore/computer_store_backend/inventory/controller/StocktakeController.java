package com.computerstore.computer_store_backend.inventory.controller;

import com.computerstore.computer_store_backend.inventory.dto.request.StocktakeCountRequest;
import com.computerstore.computer_store_backend.inventory.dto.request.StocktakeStartRequest;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakePageResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakeResponse;
import com.computerstore.computer_store_backend.inventory.service.StocktakeService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/stocktakes")
public class StocktakeController {
    private final StocktakeService stocktakes;

    public StocktakeController(StocktakeService stocktakes) { this.stocktakes = stocktakes; }

    @GetMapping
    public StocktakePageResponse list(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return stocktakes.list(page, size);
    }

    @GetMapping("/{id}")
    public StocktakeResponse detail(@PathVariable String id) {
        return stocktakes.detail(parseId(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping
    public ResponseEntity<StocktakeResponse> start(@Valid @RequestBody StocktakeStartRequest request) {
        List<Long> productIds = request.productIds().stream().map(id -> {
            if (id == null || !id.isTextual()) throw invalidId();
            return parseId(id.asString());
        }).toList();
        var created = stocktakes.start(request.stocktakeNo(), productIds, request.notes());
        StocktakeResponse response = stocktakes.detail(created.getId());
        return ResponseEntity.created(URI.create("/api/v1/stocktakes/" + response.id())).body(response);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    @PostMapping("/{id}/items/{productId}/count")
    public StocktakeResponse count(@PathVariable String id, @PathVariable String productId,
            @Valid @RequestBody StocktakeCountRequest request) {
        long stocktakeId = parseId(id);
        long selectedProduct = parseId(productId);
        var input = request.countedQuantity();
        if (!input.isTextual() || !input.asString().matches("0|[1-9][0-9]{0,18}")) throw invalidId();
        long quantity;
        try { quantity = Long.parseLong(input.asString()); }
        catch (NumberFormatException ignored) { throw invalidId(); }
        stocktakes.count(stocktakeId, selectedProduct, quantity);
        return stocktakes.detail(stocktakeId);
    }

    private static long parseId(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) throw invalidId();
        try { return Long.parseLong(value); }
        catch (NumberFormatException ignored) { throw invalidId(); }
    }

    private static BusinessException invalidId() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid stocktake identifier or quantity.");
    }
}
