package com.computerstore.computer_store_backend.sales.controller;

import com.computerstore.computer_store_backend.sales.dto.SalesOrderRequests;
import com.computerstore.computer_store_backend.sales.dto.SalesOrderResponses;
import com.computerstore.computer_store_backend.sales.service.SalesOrderService;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.LocalDateTime;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/sales-orders")
public class SalesOrderController {
    private final SalesOrderService orders;

    public SalesOrderController(SalesOrderService orders) { this.orders = orders; }

    @GetMapping
    public SalesOrderResponses.Page list(@RequestParam(required = false) String status,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size, @RequestParam(required=false) String q, @RequestParam(required=false) String creator) {
        return (q==null||q.isBlank()) && (creator==null||creator.isBlank()) ? orders.list(status,from,to,page,size) : orders.list(status, from, to, page, size, q, creator);
    }

    @GetMapping("/{id}")
    public SalesOrderResponses.Detail detail(@PathVariable String id) { return orders.detail(id); }

    @PostMapping
    public ResponseEntity<SalesOrderResponses.Detail> create(@Valid @RequestBody SalesOrderRequests.Create input) {
        var created = orders.create(input);
        return ResponseEntity.created(URI.create("/api/v1/sales-orders/" + created.id())).body(created);
    }

    @PutMapping("/{id}")
    public SalesOrderResponses.Detail update(@PathVariable String id,
            @Valid @RequestBody SalesOrderRequests.Update input) {
        return orders.update(id, input);
    }

    @PostMapping("/{id}/items")
    public SalesOrderResponses.Detail addItem(@PathVariable String id,
            @Valid @RequestBody SalesOrderRequests.Item input) {
        return orders.addItem(id, input);
    }

    @PutMapping("/{id}/items/{itemId}")
    public SalesOrderResponses.Detail updateItem(@PathVariable String id, @PathVariable String itemId,
            @Valid @RequestBody SalesOrderRequests.Item input) {
        return orders.updateItem(id, itemId, input);
    }

    @DeleteMapping("/{id}/items/{itemId}")
    public SalesOrderResponses.Detail deleteItem(@PathVariable String id, @PathVariable String itemId) {
        return orders.deleteItem(id, itemId);
    }

    @PostMapping("/{id}/confirm")
    public SalesOrderResponses.Detail confirm(@PathVariable String id) { return orders.confirm(id); }

    @PostMapping("/{id}/complete")
    public SalesOrderResponses.Detail complete(@PathVariable String id) { return orders.complete(id); }

    @PostMapping("/{id}/cancel")
    public SalesOrderResponses.Detail cancel(@PathVariable String id,
            @Valid @RequestBody SalesOrderRequests.Cancel input) {
        return orders.cancel(id, input);
    }
}
