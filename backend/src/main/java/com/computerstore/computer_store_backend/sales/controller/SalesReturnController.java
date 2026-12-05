package com.computerstore.computer_store_backend.sales.controller;

import com.computerstore.computer_store_backend.sales.dto.SalesReturnRequests;
import com.computerstore.computer_store_backend.sales.dto.SalesReturnResponses;
import com.computerstore.computer_store_backend.sales.service.SalesReturnService;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/sales-orders/{orderId}/returns")
public class SalesReturnController {
    private final SalesReturnService returns;

    public SalesReturnController(SalesReturnService returns) {
        this.returns = returns;
    }

    @GetMapping
    public List<SalesReturnResponses.Detail> list(@PathVariable String orderId) {
        return returns.list(orderId);
    }

    @PostMapping
    public ResponseEntity<SalesReturnResponses.Detail> create(@PathVariable String orderId,
            @Valid @RequestBody SalesReturnRequests.Create input) {
        var created = returns.create(orderId, input);
        return ResponseEntity.created(URI.create("/api/v1/sales-orders/" + orderId
                + "/returns/" + created.id())).body(created);
    }

    @GetMapping("/{returnId}")
    public SalesReturnResponses.Detail detail(@PathVariable String orderId, @PathVariable String returnId) {
        return returns.detail(orderId, returnId);
    }

    @PutMapping("/{returnId}")
    public SalesReturnResponses.Detail update(@PathVariable String orderId, @PathVariable String returnId,
            @Valid @RequestBody SalesReturnRequests.Update input) {
        return returns.update(orderId, returnId, input);
    }

    @PostMapping("/{returnId}/items")
    public SalesReturnResponses.Detail addItem(@PathVariable String orderId, @PathVariable String returnId,
            @Valid @RequestBody SalesReturnRequests.Item input) {
        return returns.addItem(orderId, returnId, input);
    }

    @PutMapping("/{returnId}/items/{itemId}")
    public SalesReturnResponses.Detail updateItem(@PathVariable String orderId, @PathVariable String returnId,
            @PathVariable String itemId, @Valid @RequestBody SalesReturnRequests.Item input) {
        return returns.updateItem(orderId, returnId, itemId, input);
    }

    @DeleteMapping("/{returnId}/items/{itemId}")
    public SalesReturnResponses.Detail deleteItem(@PathVariable String orderId, @PathVariable String returnId,
            @PathVariable String itemId) {
        return returns.deleteItem(orderId, returnId, itemId);
    }

    @PostMapping("/{returnId}/cancel")
    public SalesReturnResponses.Detail cancel(@PathVariable String orderId, @PathVariable String returnId,
            @Valid @RequestBody SalesReturnRequests.Cancel input) {
        return returns.cancel(orderId, returnId, input);
    }

    @PostMapping("/{returnId}/confirm")
    public SalesReturnResponses.Detail confirm(@PathVariable String orderId, @PathVariable String returnId) {
        return returns.confirm(orderId, returnId);
    }
}
