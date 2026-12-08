package com.computerstore.computer_store_backend.reports;
import org.springframework.web.bind.annotation.*;
@RestController public class DashboardController {
 private final DashboardService service;public DashboardController(DashboardService service){this.service=service;}
 @GetMapping("/api/v1/dashboard/debt") public DashboardService.Debt debt(){return service.debt();}
 @GetMapping("/api/v1/dashboard/pending-adjustments") public DashboardService.Pending pending(){return service.adjustments();}
}
