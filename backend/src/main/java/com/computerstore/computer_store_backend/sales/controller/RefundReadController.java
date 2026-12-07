package com.computerstore.computer_store_backend.sales.controller;
import com.computerstore.computer_store_backend.sales.service.RefundReadService;
import com.computerstore.computer_store_backend.shared.error.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.*;
@RestController
@ConditionalOnProperty(name="csm.payment.enabled",havingValue="true")
public class RefundReadController {
    private final RefundReadService refunds;
    public RefundReadController(RefundReadService refunds){this.refunds=refunds;}
    @GetMapping("/api/v1/sales-orders/{id}/refunds")
    public RefundReadService.History history(@PathVariable String id,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return refunds.history(id(id),null,page,size);}
    @GetMapping("/api/v1/sales-orders/{id}/returns/{returnId}/refunds")
    public RefundReadService.History history(@PathVariable String id,@PathVariable String returnId,@RequestParam(defaultValue="0") int page,@RequestParam(defaultValue="20") int size){return refunds.history(id(id),id(returnId),page,size);}
    private static long id(String value){try{if(!value.matches("[1-9][0-9]{0,18}"))throw new NumberFormatException();return Long.parseLong(value);}catch(NumberFormatException invalid){throw new BusinessException(ErrorCode.VALIDATION_ERROR,"Invalid document ID.");}}
}
