package com.computerstore.computer_store_backend.sales.controller;
import org.springframework.web.bind.annotation.*;
import com.computerstore.computer_store_backend.sales.service.ReturnInboxService;
@RestController public class ReturnInboxController {
 private final ReturnInboxService inbox;public ReturnInboxController(ReturnInboxService inbox){this.inbox=inbox;}
 @GetMapping("/api/v1/returns") public ReturnInboxService.Page list(@RequestParam(required=false) String status,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return inbox.list(status,page,size);}
}
