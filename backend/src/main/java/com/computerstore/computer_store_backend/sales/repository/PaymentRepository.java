package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.Payment;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import java.math.BigDecimal;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    @Query("select sum(p.amount) from Payment p where p.order.id = :orderId and p.status = :status")
    BigDecimal sumRecorded(@Param("orderId") long orderId, @Param("status") PaymentRecordStatus status);

    @Query("select sum(r.amount) from PaymentRefund r where r.payment.order.id = :orderId")
    BigDecimal sumRefunded(@Param("orderId") long orderId);

    @Query("""
            select sum(i.unitRefundAmount * i.quantity) from SalesReturnItem i
            where i.salesReturn.order.id = :orderId and i.salesReturn.status = :status
            """)
    BigDecimal sumReturnedValue(@Param("orderId") long orderId, @Param("status") SalesReturnStatus status);
}
