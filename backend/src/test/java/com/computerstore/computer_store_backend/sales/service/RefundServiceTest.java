package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.sales.entity.*;
import com.computerstore.computer_store_backend.sales.repository.*;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RefundServiceTest {
    private final SalesOrderRepository orders = mock(SalesOrderRepository.class);
    private final SalesReturnRepository returns = mock(SalesReturnRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final PaymentRefundRepository refunds = mock(PaymentRefundRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PermissionPolicy policy = mock(PermissionPolicy.class);
    private final UtcTimeProvider time = new UtcTimeProvider(
            Clock.fixed(Instant.parse("2026-12-04T01:02:03.000000999Z"), ZoneOffset.UTC));
    private final RefundService service = new RefundService(orders, returns, payments, refunds, users, policy, time);
    private SalesOrder order;
    private Payment payment;
    private AppUser actor;

    @BeforeEach void prepare() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        actor = mock(AppUser.class);
        when(actor.getId()).thenReturn(7L);
        when(users.getReferenceById(7L)).thenReturn(actor);
        when(policy.requirePermission("SALE_CANCEL")).thenReturn(new CurrentActor(7L, "fixture"));
        when(policy.requirePermission("RETURN_CONFIRM")).thenReturn(new CurrentActor(7L, "fixture"));
        order = entity(SalesOrder.class, 1);
        order.setStatus(SalesOrderStatus.COMPLETED);
        order.setTotalAmount(decimal("100"));
        order.setCreatedBy(actor);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        payment = entity(Payment.class, 4);
        payment.setPaymentNo("PAY-FIXTURE");
        payment.setOrder(order);
        payment.setAmount(decimal("100"));
        payment.setStatus(PaymentRecordStatus.RECORDED);
        payment.setMethod(PaymentMethod.CARD);
        when(payments.findByIdAndOrderForUpdate(4L, 1L)).thenReturn(Optional.of(payment));
        when(payments.sumRecorded(1L, PaymentRecordStatus.RECORDED)).thenReturn(decimal("100"));
        draft(2, "30");
    }

    @AfterEach void cleanup() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(null);
    }

    @Test void partialReturnsCanRefundTheSamePaymentOncePerReturn() {
        var first = service.refundForReturn(1, 2, allocation("30")).getFirst();
        when(refunds.sumForPayment(4L)).thenReturn(decimal("30"));
        when(payments.sumRefunded(1L)).thenReturn(decimal("30"));
        when(payments.sumReturnedValue(1L, SalesReturnStatus.CONFIRMED)).thenReturn(decimal("30"));
        draft(3, "70");
        var finalRefund = service.refundForReturn(1, 3, allocation("70")).getFirst();
        assertEquals("30", first.amount());
        assertEquals("70", finalRefund.amount());
        assertNotEquals(first.refundNo(), finalRefund.refundNo());

        var rows = ArgumentCaptor.forClass(PaymentRefund.class);
        verify(refunds, times(2)).saveAndFlush(rows.capture());
        var row = rows.getValue();
        assertSame(payment, row.getPayment());
        assertSame(actor, row.getRefundedBy());
        assertEquals(3L, row.getSalesReturn().getId());
        assertEquals(PaymentMethod.CARD, row.getMethod());
        assertEquals(LocalDateTime.parse("2026-12-04T01:02:03"), row.getRefundedAt());
        assertEquals(row.getRefundedAt(), row.getCreatedAt());
        assertEquals(PaymentRecordStatus.RECORDED, payment.getStatus());
    }

    @Test void cancellationRefundsEntireRemainingRecordedAmountExactly() {
        order.setStatus(SalesOrderStatus.CONFIRMED);
        payment.setAmount(decimal("9999999999999999999"));
        when(payments.findRecordedForUpdate(1L)).thenReturn(List.of(payment));
        var result = service.refundForCancellation(1, " Cancel before handover ").getFirst();
        assertEquals("9999999999999999999", result.amount());
        assertEquals("PAY-FIXTURE", result.paymentNo());
        var row = ArgumentCaptor.forClass(PaymentRefund.class);
        verify(refunds).saveAndFlush(row.capture());
        assertNull(row.getValue().getSalesReturn());
        assertEquals("Cancel before handover", row.getValue().getReason());
    }

    @ParameterizedTest @ValueSource(strings = {"0", "-1", "0.1", "10000000000000000000"})
    void rejectsInvalidAmount(String amount) {
        reject(ErrorCode.VALIDATION_ERROR, () -> service.refundForReturn(1, 2, allocation(amount)));
    }

    @Test void refundCannotExceedOriginalPaymentBalance() {
        when(refunds.sumForPayment(4L)).thenReturn(decimal("80"));
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
    }

    @Test void fullyRefundedPaymentCannotBeRefundedAgain() {
        when(refunds.sumForPayment(4L)).thenReturn(decimal("100"));
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
    }

    @Test void rejectsAmountThatDoesNotMatchReturnLines() {
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("20")));
    }

    @Test void rejectsVoidedPayment() {
        payment.setStatus(PaymentRecordStatus.VOIDED);
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
    }

    @Test void rejectsMissingOrForeignPayment() {
        reject(ErrorCode.RESOURCE_NOT_FOUND,
                () -> service.refundForReturn(1, 2, List.of(new RefundService.Allocation(99, "30"))));
    }

    @Test void rejectsReturnOfUnpaidOrderAndCancellationOfCompletedOrder() {
        when(payments.sumRecorded(1L, PaymentRecordStatus.RECORDED)).thenReturn(decimal("99"));
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForCancellation(1, "cancel"));
    }

    @Test void rejectsDuplicateOperationsBeforeWriting() {
        when(refunds.existsBySalesReturn_Id(2L)).thenReturn(true);
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
        order.setStatus(SalesOrderStatus.CONFIRMED);
        when(refunds.existsByPayment_Order_IdAndSalesReturnIsNull(1L)).thenReturn(true);
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForCancellation(1, "cancel"));
    }

    @Test void rejectsForeignReturnLinesBeforeReadingAllocations() {
        when(refunds.countForeignLines(2L)).thenReturn(1L);
        reject(ErrorCode.BUSINESS_CONFLICT, () -> service.refundForReturn(1, 2, allocation("30")));
        verify(payments, never()).findByIdAndOrderForUpdate(anyLong(), anyLong());
    }

    @Test void deniedTransitionDoesNotTouchOrder() {
        when(policy.requirePermission("RETURN_CONFIRM"))
                .thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED, "Access is denied."));
        reject(ErrorCode.ACCESS_DENIED, () -> service.refundForReturn(1, 2, allocation("30")));
        verifyNoInteractions(orders);
    }

    @Test void zeroRefundSkipsOnlyRefundGrantForCancellationAndReturn() {
        when(policy.requirePermission("REFUND_CREATE"))
                .thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED, "Access is denied."));
        order.setStatus(SalesOrderStatus.CONFIRMED);
        when(payments.findRecordedForUpdate(1L)).thenReturn(List.of());
        assertTrue(service.refundForCancellation(1, "No money collected").isEmpty());
        verify(policy).requireSalesDocumentScope("SALE_CANCEL", 7L);
        order.setStatus(SalesOrderStatus.COMPLETED);
        draft(2, "0");
        assertTrue(service.refundForReturn(1, 2, List.of()).isEmpty());
        verify(policy).requireSalesDocumentScope("RETURN_CONFIRM", 7L, 7L);
        verify(policy, never()).requirePermission("REFUND_CREATE");
        verify(refunds, never()).saveAndFlush(any());
    }

    @Test void positiveReturnAndCancellationRequireRefundGrantBeforeWrites() {
        when(policy.requirePermission("REFUND_CREATE"))
                .thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED, "Access is denied."));
        reject(ErrorCode.ACCESS_DENIED, () -> service.refundForReturn(1, 2, allocation("30")));
        order.setStatus(SalesOrderStatus.CONFIRMED);
        when(payments.findRecordedForUpdate(1L)).thenReturn(List.of(payment));
        reject(ErrorCode.ACCESS_DENIED, () -> service.refundForCancellation(1, "Cancellation"));
        verify(policy).requireSalesDocumentScope("RETURN_CONFIRM", 7L, 7L);
        verify(policy).requireSalesDocumentScope("SALE_CANCEL", 7L);
    }

    @Test void requiresReadCommittedFromTheCaller() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        assertThrows(IllegalStateException.class, () -> service.refundForCancellation(1, "cancel"));
        verifyNoInteractions(orders, refunds);
    }

    private void draft(long id, String value) {
        var draft = entity(SalesReturn.class, id);
        draft.setOrder(order);
        draft.setStatus(SalesReturnStatus.DRAFT);
        draft.setCreatedBy(actor);
        draft.setReason("Return fixture");
        when(returns.findById(id)).thenReturn(Optional.of(draft));
        when(refunds.sumReturnValue(id)).thenReturn(decimal(value));
    }

    private void reject(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(BusinessException.class, action).code());
        verify(refunds, never()).saveAndFlush(any(PaymentRefund.class));
    }

    private static List<RefundService.Allocation> allocation(String amount) {
        return List.of(new RefundService.Allocation(4, amount));
    }

    private static BigDecimal decimal(String amount) { return new BigDecimal(amount); }

    private static <T> T entity(Class<T> type, long id) {
        var entity = BeanUtils.instantiateClass(type);
        ReflectionTestUtils.setField(entity, "id", id);
        return entity;
    }
}
