package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.sales.entity.Payment;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.PaymentRefund;
import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturn;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import com.computerstore.computer_store_backend.sales.repository.PaymentRefundRepository;
import com.computerstore.computer_store_backend.sales.repository.PaymentRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesReturnRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.REFUND_CREATE;

@Service
public class RefundService {
    private static final Pattern POSITIVE_VND = Pattern.compile("[1-9][0-9]{0,18}");
    private static final HexFormat HEX = HexFormat.of().withUpperCase();

    private final SalesOrderRepository orders;
    private final SalesReturnRepository returns;
    private final PaymentRepository payments;
    private final PaymentRefundRepository refunds;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final UtcTimeProvider time;

    public RefundService(SalesOrderRepository orders, SalesReturnRepository returns, PaymentRepository payments,
            PaymentRefundRepository refunds, AppUserRepository users, PermissionPolicy permissions, UtcTimeProvider time) {
        this.orders = orders;
        this.returns = returns;
        this.payments = payments;
        this.refunds = refunds;
        this.users = users;
        this.permissions = permissions;
        this.time = time;
    }

    /** Checks transition rights/scope even for zero money. Caller cancels/reverses stock in this transaction. */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<RefundReceipt> refundForCancellation(long orderId, String reason) {
        var actor = permissions.requirePermission("SALE_CANCEL");
        var order = lockedOrder(orderId);
        permissions.requireSalesDocumentScope("SALE_CANCEL", order.getCreatedBy().getId());
        if (order.getStatus() != SalesOrderStatus.CONFIRMED) {
            throw conflict("Only a confirmed order can be refunded for cancellation.");
        }
        if (refunds.existsByPayment_Order_IdAndSalesReturnIsNull(orderId)) {
            throw conflict("The order already has a cancellation refund.");
        }
        var candidates = new ArrayList<RefundLine>();
        for (var payment : payments.findRecordedForUpdate(orderId)) {
            var remaining = remaining(payment);
            if (remaining.signum() > 0) candidates.add(new RefundLine(payment, remaining));
        }
        if (!candidates.isEmpty()) {
            permissions.requirePermission(REFUND_CREATE.code());
            permissions.requireSalesDocumentScope(REFUND_CREATE.code(), order.getCreatedBy().getId());
        }
        return persist(orderId, null, validReason(reason), actor, candidates);
    }

    /**
     * Caller validates the return, including its window and quantities, locks the order first,
     * and confirms/restocks the same draft in this transaction after the refund.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<RefundReceipt> refundForReturn(long orderId, long returnId, List<Allocation> allocations) {
        var actor = permissions.requirePermission("RETURN_CONFIRM");
        var order = lockedOrder(orderId);
        if (returnId <= 0 || allocations == null) throw invalid();
        var saleReturn = returns.findById(returnId).orElseThrow(() -> missing("Sales return was not found."));
        if (!order.getId().equals(saleReturn.getOrder().getId())) {
            throw conflict("Sales return does not belong to this order.");
        }
        permissions.requireSalesDocumentScope("RETURN_CONFIRM", order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        if (order.getStatus() != SalesOrderStatus.COMPLETED || saleReturn.getStatus() != SalesReturnStatus.DRAFT) {
            throw conflict("Refund requires a draft return for a completed order.");
        }
        if (refunds.existsBySalesReturn_Id(returnId)) throw conflict("The return already has a refund.");
        if (refunds.countForeignLines(returnId) != 0
                || payments.countForeignReturnLines(orderId, SalesReturnStatus.CONFIRMED) != 0) {
            throw conflict("Return lines must belong to the original sales order.");
        }
        var paid = zero(payments.sumRecorded(orderId, PaymentRecordStatus.RECORDED))
                .subtract(zero(payments.sumRefunded(orderId)));
        var due = order.getTotalAmount()
                .subtract(zero(payments.sumReturnedValue(orderId, SalesReturnStatus.CONFIRMED)));
        if (due.signum() < 0 || paid.compareTo(due) != 0) {
            throw conflict("The order must be fully paid before a return refund.");
        }

        var byPayment = new TreeMap<Long, BigDecimal>();
        for (var allocation : allocations) {
            if (allocation == null || allocation.paymentId() <= 0 || allocation.amount() == null
                    || !POSITIVE_VND.matcher(allocation.amount()).matches()
                    || byPayment.putIfAbsent(allocation.paymentId(), new BigDecimal(allocation.amount())) != null) {
                throw invalid();
            }
        }

        var total = byPayment.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        var returnValue = zero(refunds.sumReturnValue(returnId));
        if (total.compareTo(returnValue) != 0 || total.compareTo(due) > 0) {
            throw conflict("Refund allocations must match the value of the return.");
        }
        if (total.signum() > 0) {
            permissions.requirePermission(REFUND_CREATE.code());
            permissions.requireSalesDocumentScope(REFUND_CREATE.code(), order.getCreatedBy().getId(),
                    saleReturn.getCreatedBy().getId());
        }
        var candidates = new ArrayList<RefundLine>();
        for (var entry : byPayment.entrySet()) {
            var payment = payments.findByIdAndOrderForUpdate(entry.getKey(), orderId)
                    .orElseThrow(() -> missing("Payment was not found."));
            if (!order.getId().equals(payment.getOrder().getId())
                    || payment.getStatus() != PaymentRecordStatus.RECORDED) {
                throw conflict("Only recorded payments on this order can be refunded.");
            }
            if (entry.getValue().compareTo(remaining(payment)) > 0) {
                throw conflict("Refund exceeds the amount remaining on the original payment.");
            }
            candidates.add(new RefundLine(payment, entry.getValue()));
        }
        return persist(orderId, saleReturn, validReason(saleReturn.getReason()), actor, candidates);
    }

    private SalesOrder lockedOrder(long orderId) {
        if (!Integer.valueOf(TransactionDefinition.ISOLATION_READ_COMMITTED)
                .equals(TransactionSynchronizationManager.getCurrentTransactionIsolationLevel())) {
            throw new IllegalStateException("Refund requires a READ_COMMITTED caller transaction.");
        }
        if (orderId <= 0) throw invalid();
        var order = orders.findByIdForUpdate(orderId).orElseThrow(() -> missing("Sales order was not found."));
        return order;
    }

    private BigDecimal remaining(Payment payment) {
        var remaining = payment.getAmount().subtract(zero(refunds.sumForPayment(payment.getId())));
        if (remaining.signum() < 0) throw conflict("Invalid refund balance on the original payment.");
        return remaining;
    }

    private List<RefundReceipt> persist(long orderId, SalesReturn saleReturn, String reason, CurrentActor actor,
            List<RefundLine> candidates) {
        if (candidates.isEmpty()) return List.of();
        var now = time.now();
        var user = users.getReferenceById(actor.userId());
        var result = new ArrayList<RefundReceipt>();
        for (var candidate : candidates) {
            var payment = candidate.payment();
            String number = (saleReturn == null ? "RF-C-" + HEX.toHexDigits(orderId)
                    : "RF-R-" + HEX.toHexDigits(saleReturn.getId().longValue()))
                    + HEX.toHexDigits(payment.getId().longValue());
            var refund = BeanUtils.instantiateClass(PaymentRefund.class);
            refund.setRefundNo(number);
            refund.setPayment(payment);
            refund.setSalesReturn(saleReturn);
            refund.setAmount(candidate.amount());
            refund.setMethod(payment.getMethod());
            refund.setReason(reason);
            refund.setRefundedBy(user);
            refund.setRefundedAt(now);
            refund.setCreatedAt(now);
            refunds.saveAndFlush(refund);
            result.add(new RefundReceipt(number, payment.getPaymentNo(), candidate.amount().toPlainString()));
        }
        return List.copyOf(result);
    }

    private static String validReason(String reason) {
        if (reason == null || reason.isBlank() || reason.codePointCount(0, reason.length()) > 500) throw invalid();
        return reason.strip();
    }

    private static BigDecimal zero(BigDecimal amount) {
        return amount == null ? BigDecimal.ZERO : amount;
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid refund request.");
    }

    private static BusinessException missing(String detail) {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, detail);
    }

    private static BusinessException conflict(String detail) {
        return new BusinessException(ErrorCode.BUSINESS_CONFLICT, detail);
    }

    private record RefundLine(Payment payment, BigDecimal amount) {}

    public record Allocation(long paymentId, String amount) {}

    public record RefundReceipt(String refundNo, String paymentNo, String amount) {}
}
