package com.computerstore.computer_store_backend.sales.service;
import com.computerstore.computer_store_backend.identity.authorization.*;
import com.computerstore.computer_store_backend.sales.repository.*;
import com.computerstore.computer_store_backend.shared.error.*;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import java.time.*;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly=true)
public class RefundReadService {
    private final PaymentRefundRepository refunds;private final SalesOrderRepository orders;
    private final SalesReturnRepository returns;private final PermissionPolicy policy;
    public RefundReadService(PaymentRefundRepository refunds,SalesOrderRepository orders,SalesReturnRepository returns,PermissionPolicy policy){this.refunds=refunds;this.orders=orders;this.returns=returns;this.policy=policy;}
    public record Receipt(String refundNo,String amount,String method,Instant refundedAt,String orderId,String orderNo,String paymentNo,String returnId,String returnNo){}
    public record History(List<Receipt> items,int page,int size,long totalElements,int totalPages){}
    public History history(long orderId,Long returnId,int page,int size) {
        var actor=policy.requirePermission(PermissionCode.REFUND_READ.code());
        if(orderId<=0 || returnId!=null && returnId<=0)throw invalid();
        var order=orders.findById(orderId).orElseThrow(RefundReadService::missing);
        policy.requireSalesDocumentScope(PermissionCode.REFUND_READ.code(),order.getCreatedBy().getId());
        if(returnId!=null) {
            var record=returns.findById(returnId).orElseThrow(RefundReadService::missing);
            if(!record.getOrder().getId().equals(orderId))throw missing();
            policy.requireSalesDocumentScope(PermissionCode.REFUND_READ.code(),order.getCreatedBy().getId(),record.getCreatedBy().getId());
        }
        boolean manager=policy.hasRole(PermissionCode.REFUND_READ,EmployeeRole.MANAGER);
        var pageable=ListPagination.request(page,size,"id",RefundReadService::invalid);
        var result=refunds.readHistory(orderId,returnId,manager?null:actor.userId(),pageable);
        return new History(result.map(r->new Receipt(r.getRefundNo(),r.getAmount().toPlainString(),r.getMethod().name(),r.getRefundedAt().toInstant(ZoneOffset.UTC),order.getId().toString(),order.getOrderNo(),r.getPayment().getPaymentNo(),r.getSalesReturn()==null?null:r.getSalesReturn().getId().toString(),r.getSalesReturn()==null?null:r.getSalesReturn().getReturnNo())).getContent(),result.getNumber(),result.getSize(),result.getTotalElements(),result.getTotalPages());
    }
    private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR,"Invalid refund read request.");}
    private static BusinessException missing(){return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND,"Document was not found.");}
}
