package com.computerstore.computer_store_backend.sales.service;
import com.computerstore.computer_store_backend.identity.authorization.*;
import com.computerstore.computer_store_backend.sales.repository.SalesReturnRepository;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import com.computerstore.computer_store_backend.shared.error.*;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
@Service @Transactional(readOnly=true)
public class ReturnInboxService {
 private final SalesReturnRepository returns;private final PermissionPolicy policy;
 public ReturnInboxService(SalesReturnRepository returns,PermissionPolicy policy){this.returns=returns;this.policy=policy;}
 public record Row(String id,String returnNo,String orderId,String orderNo,String status,String createdBy,java.time.Instant createdAt){}
 public record Page(List<Row> items,int page,int size,long totalElements,int totalPages){}
 public Page list(String status,int page,int size){
  var actor=policy.requirePermission(PermissionCode.RETURN_READ.code());policy.requireSalesDocumentScope(PermissionCode.RETURN_READ.code(),actor.userId());
  SalesReturnStatus state=null;try{if(status!=null&&!status.isBlank())state=SalesReturnStatus.valueOf(status);}catch(IllegalArgumentException e){throw invalid();}
  var result=returns.inbox(policy.hasRole(PermissionCode.RETURN_READ,EmployeeRole.MANAGER)?null:actor.userId(),state,ListPagination.request(page,size,"createdAt",ReturnInboxService::invalid));
  return new Page(result.map(r->new Row(r.getId().toString(),r.getReturnNo(),r.getOrder().getId().toString(),r.getOrder().getOrderNo(),r.getStatus().name(),r.getCreatedBy().getFullName(),r.getCreatedAt().toInstant(java.time.ZoneOffset.UTC))).getContent(),result.getNumber(),result.getSize(),result.getTotalElements(),result.getTotalPages());
 }
 private static BusinessException invalid(){return new BusinessException(ErrorCode.VALIDATION_ERROR,ErrorCode.VALIDATION_ERROR.detail());}
}
