package com.computerstore.computer_store_backend.purchasing.controller;

import com.computerstore.computer_store_backend.purchasing.dto.PurchaseRequests;
import com.computerstore.computer_store_backend.purchasing.dto.PurchaseResponses;
import com.computerstore.computer_store_backend.purchasing.service.PurchaseService;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/purchases")
public class PurchaseController {
    private final PurchaseService purchases;

    public PurchaseController(PurchaseService purchases) { this.purchases = purchases; }

    @GetMapping
    public PurchaseResponses.Page list(@RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return purchases.list(status, from, to, page, size);
    }

    @GetMapping("/{id}")
    public PurchaseResponses.Detail detail(@PathVariable String id) { return purchases.detail(id); }

    @PostMapping
    public ResponseEntity<PurchaseResponses.Detail> create(@Valid @RequestBody PurchaseRequests.Create input) {
        var created = purchases.create(input);
        return ResponseEntity.created(URI.create("/api/v1/purchases/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public PurchaseResponses.Detail update(@PathVariable String id, @Valid @RequestBody PurchaseRequests.Update input) {
        return purchases.update(id, input);
    }

    @PostMapping("/{id}/items")
    public PurchaseResponses.Detail addItem(@PathVariable String id, @Valid @RequestBody PurchaseRequests.Item input) {
        return purchases.addItem(id, input);
    }

    @PutMapping("/{id}/items/{itemId}")
    public PurchaseResponses.Detail updateItem(@PathVariable String id, @PathVariable String itemId,
            @Valid @RequestBody PurchaseRequests.Item input) {
        return purchases.updateItem(id, itemId, input);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public PurchaseResponses.Detail deleteItem(@PathVariable String id, @PathVariable String itemId) {
        return purchases.deleteItem(id, itemId);
    }

    @PostMapping("/{id}/confirm")
    public PurchaseResponses.Detail confirm(@PathVariable String id) { return purchases.confirm(id); }

    @PostMapping("/{id}/cancel")
    public PurchaseResponses.Detail cancel(@PathVariable String id, @Valid @RequestBody PurchaseRequests.Cancel input) {
        return purchases.cancel(id, input);
    }
}
