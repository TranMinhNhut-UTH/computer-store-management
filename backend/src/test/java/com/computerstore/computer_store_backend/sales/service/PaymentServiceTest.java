package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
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
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.BeanUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentServiceTest {
    private final SalesOrderRepository orders = mock(SalesOrderRepository.class);
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PermissionPolicy permissions = mock(PermissionPolicy.class);
    private final UtcTimeProvider time = new UtcTimeProvider(
            Clock.fixed(Instant.parse("2026-01-01T17:20:30.123456789Z"), ZoneId.of("Asia/Ho_Chi_Minh")));
    private final PaymentService service = new PaymentService(orders, payments, users, permissions, time);

    @BeforeEach void actor() {
        when(permissions.requirePermission("PAYMENT_CREATE")).thenReturn(new CurrentActor(8L, "sales"));
    }

    @Test void partialPaymentWritesActorStatusAndUtcAuditValues() {
        var order = order(SalesOrderStatus.CONFIRMED, "100");
        var user = mock(AppUser.class);
        when(users.getReferenceById(8L)).thenReturn(user);
        var result = service.recordPayment(1, "40", PaymentMethod.CASH);
        assertEquals("40", result.paidAmount());
        assertEquals("60", result.outstandingAmount());
        var captured = ArgumentCaptor.forClass(Payment.class);
        verify(payments).saveAndFlush(captured.capture());
        var payment = captured.getValue();
        assertEquals(payment.getPaymentNo(), result.paymentNo());
        assertTrue(result.paymentNo().matches("PAY-[0-9A-F]{32}"));
        assertSame(order, payment.getOrder());
        assertSame(user, payment.getRecordedBy());
        assertEquals(PaymentRecordStatus.RECORDED, payment.getStatus());
        assertEquals(PaymentMethod.CASH, payment.getMethod());
        assertEquals(new BigDecimal("40"), payment.getAmount());
        var utc = LocalDateTime.parse("2026-01-01T17:20:30.123456");
        assertEquals(utc, payment.getPaidAt());
        assertEquals(utc, payment.getCreatedAt());
        assertEquals(utc, payment.getUpdatedAt());
        assertNull(payment.getVoidedAt());
    }

    @Test void completedOrderCanReceiveFullPaymentWithExactVndPrecision() {
        order(SalesOrderStatus.COMPLETED, "9999999999999999999");
        var result = service.recordPayment(1, "9999999999999999999", PaymentMethod.BANK_TRANSFER);
        assertEquals("9999999999999999999", result.paidAmount());
        assertEquals("0", result.outstandingAmount());
    }

    @Test void additionalPartialPaymentUsesOnlyPreviouslyRecordedAmounts() {
        order(SalesOrderStatus.CONFIRMED, "100");
        when(payments.sumRecorded(1, PaymentRecordStatus.RECORDED)).thenReturn(new BigDecimal("60"));
        var result = service.recordPayment(1, "15", PaymentMethod.CARD);
        assertEquals("75", result.paidAmount());
        assertEquals("25", result.outstandingAmount());
        var sequence = inOrder(orders, payments);
        sequence.verify(orders).findByIdForUpdate(1L);
        sequence.verify(payments).sumRecorded(1, PaymentRecordStatus.RECORDED);
        sequence.verify(payments).sumRefunded(1);
        sequence.verify(payments).sumReturnedValue(1, SalesReturnStatus.CONFIRMED);
        sequence.verify(payments).saveAndFlush(any(Payment.class));
    }

    @Test void refundForConfirmedReturnDoesNotReopenASettledBalance() {
        order(SalesOrderStatus.COMPLETED, "100");
        when(payments.sumRecorded(1, PaymentRecordStatus.RECORDED)).thenReturn(new BigDecimal("100"));
        when(payments.sumRefunded(1)).thenReturn(new BigDecimal("20"));
        when(payments.sumReturnedValue(1, SalesReturnStatus.CONFIRMED)).thenReturn(new BigDecimal("20"));
        assertCode(ErrorCode.BUSINESS_CONFLICT, () -> service.recordPayment(1, "1", PaymentMethod.CASH));
        verify(payments, never()).saveAndFlush(any(Payment.class));
    }

    @ParameterizedTest @NullSource
    @ValueSource(strings = {"0", "-1", "1.2", "01", "1e3", "10000000000000000000"})
    void rejectsInvalidAmountWithoutReadingOrWritingSales(String amount) {
        assertCode(ErrorCode.VALIDATION_ERROR, () -> service.recordPayment(1, amount, PaymentMethod.CASH));
        verifyNoInteractions(orders, payments, users);
    }

    @Test void rejectsMissingOrder() {
        assertCode(ErrorCode.RESOURCE_NOT_FOUND, () -> service.recordPayment(1, "5", PaymentMethod.CASH));
        verifyNoInteractions(payments, users);
    }

    @Test void malformedConfirmedReturnPreventsPaymentBalanceAndRecording() {
        var existing = order(SalesOrderStatus.COMPLETED, "100");
        when(orders.findById(1L)).thenReturn(Optional.of(existing));
        when(permissions.requirePermission("PAYMENT_READ")).thenReturn(new CurrentActor(8L, "sales"));
        when(payments.countForeignReturnLines(1L, SalesReturnStatus.CONFIRMED)).thenReturn(1L);
        assertCode(ErrorCode.BUSINESS_CONFLICT, () -> service.history(1, 0, 20));
        assertCode(ErrorCode.BUSINESS_CONFLICT, () -> service.recordPayment(1, "1", PaymentMethod.CASH));
        verify(payments, never()).saveAndFlush(any());
    }

    @ParameterizedTest @EnumSource(value = SalesOrderStatus.class, names = {"DRAFT", "CANCELLED"})
    void rejectsNonPayableOrder(SalesOrderStatus status) {
        order(status, "100");
        assertCode(ErrorCode.BUSINESS_CONFLICT, () -> service.recordPayment(1, "5", PaymentMethod.CASH));
        verifyNoInteractions(payments, users);
    }

    @ParameterizedTest @ValueSource(strings = {"80", "100"})
    void rejectsOverpaymentAndAdditionalPaymentOnFullyPaidOrder(String alreadyPaid) {
        order(SalesOrderStatus.COMPLETED, "100");
        when(payments.sumRecorded(1, PaymentRecordStatus.RECORDED)).thenReturn(new BigDecimal(alreadyPaid));
        assertCode(ErrorCode.BUSINESS_CONFLICT, () -> service.recordPayment(1, "21", PaymentMethod.CASH));
        verify(payments, never()).saveAndFlush(any(Payment.class));
    }

    @Test void permissionDenialStopsBeforeReadingTheOrder() {
        when(permissions.requirePermission("PAYMENT_CREATE"))
                .thenThrow(new BusinessException(ErrorCode.ACCESS_DENIED, "Access is denied."));
        assertCode(ErrorCode.ACCESS_DENIED, () -> service.recordPayment(1, "5", PaymentMethod.CASH));
        verifyNoInteractions(orders, payments, users);
    }

    private SalesOrder order(SalesOrderStatus status, String total) {
        var order = BeanUtils.instantiateClass(SalesOrder.class);
        var owner = mock(AppUser.class);
        when(owner.getId()).thenReturn(8L);
        order.setCreatedBy(owner);
        order.setStatus(status);
        order.setTotalAmount(new BigDecimal(total));
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        return order;
    }

    private static void assertCode(ErrorCode code, org.junit.jupiter.api.function.Executable action) {
        assertEquals(code, assertThrows(BusinessException.class, action).code());
    }
}
