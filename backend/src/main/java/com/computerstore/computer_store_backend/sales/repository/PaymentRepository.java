package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.Payment;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByPaymentNo(String paymentNo);

    @Query(value = "select * from payment where id = :id and order_id = :orderId for update", nativeQuery = true)
    Optional<Payment> findByIdAndOrderForUpdate(@Param("id") long id, @Param("orderId") long orderId);

    @Query(value = "select * from payment where order_id = :orderId and status = 'RECORDED' order by id for update",
            nativeQuery = true)
    List<Payment> findRecordedForUpdate(@Param("orderId") long orderId);

    Page<Payment> findAllByOrder_Id(long orderId, Pageable pageable);

    @Query("select sum(p.amount) from Payment p where p.order.id = :orderId and p.status = :status")
    BigDecimal sumRecorded(@Param("orderId") long orderId, @Param("status") PaymentRecordStatus status);

    @Query("select sum(r.amount) from PaymentRefund r where r.payment.order.id = :orderId")
    BigDecimal sumRefunded(@Param("orderId") long orderId);

    @Query("""
            select count(i) from SalesReturnItem i
            where i.salesReturn.order.id = :orderId and i.salesReturn.status = :status
            and i.salesOrderItem.order.id <> i.salesReturn.order.id
            """)
    long countForeignReturnLines(@Param("orderId") long orderId, @Param("status") SalesReturnStatus status);

    @Query("""
            select sum(i.unitRefundAmount * i.quantity) from SalesReturnItem i
            where i.salesReturn.order.id = :orderId and i.salesReturn.status = :status
            """)
    BigDecimal sumReturnedValue(@Param("orderId") long orderId, @Param("status") SalesReturnStatus status);
}
