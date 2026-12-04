package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.sales.entity.Payment;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import com.computerstore.computer_store_backend.sales.repository.PaymentRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.PAYMENT_CREATE;

@Service
public class PaymentService {
    private static final Pattern POSITIVE_VND = Pattern.compile("[1-9][0-9]{0,18}");

    private final SalesOrderRepository orders;
    private final PaymentRepository payments;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final UtcTimeProvider time;

    public PaymentService(SalesOrderRepository orders, PaymentRepository payments, AppUserRepository users,
            PermissionPolicy permissions, UtcTimeProvider time) {
        this.orders = orders;
        this.payments = payments;
        this.users = users;
        this.permissions = permissions;
        this.time = time;
    }

    /**
     * Standalone collection command. Sales/Refund writers must also hold the order row
     * lock when changing the order or its financial aggregates.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecordedPayment recordPayment(long orderId, String amount, PaymentMethod method) {
        var actor = permissions.requirePermission(PAYMENT_CREATE.code());
        if (orderId <= 0 || amount == null || !POSITIVE_VND.matcher(amount).matches() || method == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid payment request.");
        }
        var value = new BigDecimal(amount);
        var order = orders.findByIdForUpdate(orderId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Sales order was not found."));
        if (order.getStatus() != SalesOrderStatus.CONFIRMED && order.getStatus() != SalesOrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Sales order cannot receive payments.");
        }

        var paid = zeroIfEmpty(payments.sumRecorded(orderId, PaymentRecordStatus.RECORDED))
                .subtract(zeroIfEmpty(payments.sumRefunded(orderId)));
        var due = order.getTotalAmount()
                .subtract(zeroIfEmpty(payments.sumReturnedValue(orderId, SalesReturnStatus.CONFIRMED)));
        var outstanding = due.subtract(paid);
        if (paid.signum() < 0 || due.signum() < 0 || value.compareTo(outstanding) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Payment exceeds the available amount due.");
        }

        var now = time.now();
        var payment = BeanUtils.instantiateClass(Payment.class);
        payment.setPaymentNo("PAY-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT));
        payment.setOrder(order);
        payment.setMethod(method);
        payment.setAmount(value);
        payment.setStatus(PaymentRecordStatus.RECORDED);
        payment.setPaidAt(now);
        payment.setRecordedBy(users.getReferenceById(actor.userId()));
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        payments.saveAndFlush(payment);
        return new RecordedPayment(payment.getPaymentNo(), paid.add(value).toPlainString(),
                outstanding.subtract(value).toPlainString());
    }

    private static BigDecimal zeroIfEmpty(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    public record RecordedPayment(String paymentNo, String paidAmount, String outstandingAmount) {}
}
