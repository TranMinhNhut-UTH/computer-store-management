package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.PaymentRefund;
import java.math.BigDecimal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRefundRepository extends JpaRepository<PaymentRefund, Long> {
    boolean existsByPayment_Order_IdAndSalesReturnIsNull(long orderId);

    boolean existsBySalesReturn_Id(long returnId);

    @Query("""
            select count(i) from SalesReturnItem i where i.salesReturn.id = :returnId
            and i.salesOrderItem.order.id <> i.salesReturn.order.id
            """)
    long countForeignLines(@Param("returnId") long returnId);

    @Query("select sum(r.amount) from PaymentRefund r where r.payment.id = :paymentId")
    BigDecimal sumForPayment(@Param("paymentId") long paymentId);

    @Query("select sum(i.unitRefundAmount * i.quantity) from SalesReturnItem i where i.salesReturn.id = :returnId")
    BigDecimal sumReturnValue(@Param("returnId") long returnId);
    @Query(value="""
        select r from PaymentRefund r join fetch r.payment p join fetch p.order o
        left join fetch r.salesReturn sr left join sr.createdBy creator
        where o.id=:orderId and (:returnId is null or sr.id=:returnId)
        and (:actorId is null or sr.id is null or creator.id=:actorId)
        """,countQuery="""
        select count(r) from PaymentRefund r join r.payment p left join r.salesReturn sr left join sr.createdBy creator
        where p.order.id=:orderId and (:returnId is null or sr.id=:returnId)
        and (:actorId is null or sr.id is null or creator.id=:actorId)
        """)
    org.springframework.data.domain.Page<PaymentRefund> readHistory(@Param("orderId") long orderId,
        @Param("returnId") Long returnId,@Param("actorId") Long actorId,org.springframework.data.domain.Pageable pageable);

}
