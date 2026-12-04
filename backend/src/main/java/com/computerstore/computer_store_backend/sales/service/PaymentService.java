package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.sales.entity.Payment;
import com.computerstore.computer_store_backend.sales.entity.PaymentMethod;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import com.computerstore.computer_store_backend.sales.repository.PaymentRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.PAYMENT_CREATE;
import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.PAYMENT_READ;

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
        return recordPayment(orderId, amount, method, null, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecordedPayment recordPayment(long orderId, String amount, PaymentMethod method, UUID requestKey) {
        return recordPayment(orderId, amount, method, requestKey, true);
    }

    private RecordedPayment recordPayment(long orderId, String amount, PaymentMethod method,
            UUID requestKey, boolean retryable) {
        var actor = permissions.requirePermission(PAYMENT_CREATE.code());
        if (orderId <= 0 || amount == null || !POSITIVE_VND.matcher(amount).matches() || method == null
                || (retryable && (requestKey == null || requestKey.version() != 4 || requestKey.variant() != 2))) {
            throw invalid();
        }
        var value = new BigDecimal(amount);
        var order = orders.findByIdForUpdate(orderId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Sales order was not found."));
        requireOwnOrder(order, actor.userId());
        String paymentNo = retryable ? retryNumber(orderId, requestKey)
                : "PAY-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT);
        if (retryable) {
            var previous = payments.findByPaymentNo(paymentNo);
            if (previous.isPresent()) {
                var payment = previous.get();
                if (!order.getId().equals(payment.getOrder().getId())
                        || !actor.userId().equals(payment.getRecordedBy().getId())
                        || value.compareTo(payment.getAmount()) != 0 || method != payment.getMethod()) {
                    throw new BusinessException(ErrorCode.BUSINESS_CONFLICT,
                            "Payment request key was already used with different payment details.");
                }
                return receipt(payment, balanceOf(orderId, order), true);
            }
        }
        if (order.getStatus() != SalesOrderStatus.CONFIRMED && order.getStatus() != SalesOrderStatus.COMPLETED) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Sales order cannot receive payments.");
        }

        var balance = balanceOf(orderId, order);
        if (balance.paid().signum() < 0 || balance.due().signum() < 0
                || value.compareTo(balance.outstanding()) > 0) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Payment exceeds the available amount due.");
        }

        var now = time.now();
        var payment = BeanUtils.instantiateClass(Payment.class);
        payment.setPaymentNo(paymentNo);
        payment.setOrder(order);
        payment.setMethod(method);
        payment.setAmount(value);
        payment.setStatus(PaymentRecordStatus.RECORDED);
        payment.setPaidAt(now);
        payment.setRecordedBy(users.getReferenceById(actor.userId()));
        payment.setCreatedAt(now);
        payment.setUpdatedAt(now);
        payments.saveAndFlush(payment);
        return receipt(payment, new Balance(balance.due(), balance.paid().add(value)), false);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PaymentPage history(long orderId, int page, int size) {
        var actor = permissions.requirePermission(PAYMENT_READ.code());
        if (orderId <= 0) throw invalid();
        var paging = ListPagination.request(page, size, "paidAt", PaymentService::invalid);
        var order = orders.findById(orderId).orElseThrow(
                () -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Sales order was not found."));
        requireOwnOrder(order, actor.userId());
        var balance = balanceOf(orderId, order);
        var history = payments.findAllByOrder_Id(orderId, paging);
        return new PaymentPage(Long.toString(orderId), order.getStatus(), order.getTotalAmount().toPlainString(),
                balance.paid().toPlainString(), outstandingAmount(order, balance),
                history.map(PaymentService::item).getContent(), history.getNumber(), history.getSize(),
                history.getTotalElements(), history.getTotalPages());
    }

    private Balance balanceOf(long orderId, SalesOrder order) {
        if (payments.countForeignReturnLines(orderId, SalesReturnStatus.CONFIRMED) != 0) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT,
                    "Payment balance cannot be calculated because return lines do not match the order.");
        }
        var paid = zeroIfEmpty(payments.sumRecorded(orderId, PaymentRecordStatus.RECORDED))
                .subtract(zeroIfEmpty(payments.sumRefunded(orderId)));
        var due = order.getTotalAmount()
                .subtract(zeroIfEmpty(payments.sumReturnedValue(orderId, SalesReturnStatus.CONFIRMED)));
        return new Balance(due, paid);
    }

    // Conservative D10/D12 working scope until the group approves a broader document policy.
    private static void requireOwnOrder(SalesOrder order, Long actorId) {
        if (order.getCreatedBy() == null || !actorId.equals(order.getCreatedBy().getId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, ErrorCode.ACCESS_DENIED.detail());
        }
    }

    private static RecordedPayment receipt(Payment payment, Balance balance, boolean replayed) {
        return new RecordedPayment(payment.getPaymentNo(), balance.paid().toPlainString(),
                outstandingAmount(payment.getOrder(), balance), item(payment), replayed);
    }

    private static String outstandingAmount(SalesOrder order, Balance balance) {
        return order.getStatus() == SalesOrderStatus.CANCELLED ? null : balance.outstanding().toPlainString();
    }

    private static PaymentItem item(Payment payment) {
        return new PaymentItem(payment.getPaymentNo(), payment.getAmount().toPlainString(),
                payment.getMethod(), payment.getStatus(), payment.getPaidAt().toInstant(ZoneOffset.UTC));
    }

    private static String retryNumber(long orderId, UUID requestKey) {
        try {
            var digest = MessageDigest.getInstance("SHA-256")
                    .digest((orderId + ":" + requestKey).getBytes(StandardCharsets.US_ASCII));
            return "PAY-R-" + HexFormat.of().withUpperCase().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 is unavailable.", error);
        }
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid payment request.");
    }

    private static BigDecimal zeroIfEmpty(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private record Balance(BigDecimal due, BigDecimal paid) {
        BigDecimal outstanding() { return due.subtract(paid); }
    }

    public record PaymentItem(String paymentNo, String amount, PaymentMethod method,
            PaymentRecordStatus status, Instant paidAt) {}

    public record RecordedPayment(String paymentNo, String paidAmount, String outstandingAmount,
            PaymentItem payment, boolean replayed) {}

    public record PaymentPage(String orderId, SalesOrderStatus orderStatus, String orderTotal,
            String paidAmount, String outstandingAmount, List<PaymentItem> items, int page, int size,
            long totalElements, int totalPages) {}
}
