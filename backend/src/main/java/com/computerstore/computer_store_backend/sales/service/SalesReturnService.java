package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.sales.dto.SalesReturnRequests;
import com.computerstore.computer_store_backend.sales.dto.SalesReturnResponses;
import com.computerstore.computer_store_backend.sales.entity.PaymentRecordStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderItem;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.entity.SalesReturn;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnItem;
import com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus;
import com.computerstore.computer_store_backend.sales.repository.PaymentRefundRepository;
import com.computerstore.computer_store_backend.sales.repository.PaymentRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderItemRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesReturnItemRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesReturnRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.*;
import static com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus.*;

@Service
@Transactional(readOnly = true)
public class SalesReturnService {
    private static final String POSITIVE_INTEGER = "[1-9][0-9]{0,18}";
    private static final String ID = "[1-9][0-9]{0,18}";
    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final HexFormat HEX = HexFormat.of().withUpperCase();
    private static final List<PermissionCode> ACTIONS =
            List.of(RETURN_CREATE, RETURN_UPDATE, RETURN_CONFIRM, RETURN_CANCEL);

    private final SalesOrderRepository orders;
    private final SalesOrderItemRepository orderItems;
    private final SalesReturnRepository returns;
    private final SalesReturnItemRepository returnItems;
    private final PaymentRepository payments;
    private final PaymentRefundRepository refundsRepository;
    private final RefundService refunds;
    private final InventoryOperationsService inventory;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final UtcTimeProvider time;

    public SalesReturnService(SalesOrderRepository orders, SalesOrderItemRepository orderItems,
            SalesReturnRepository returns, SalesReturnItemRepository returnItems, PaymentRepository payments,
            PaymentRefundRepository refundsRepository, RefundService refunds, InventoryOperationsService inventory,
            AppUserRepository users, PermissionPolicy permissions, UtcTimeProvider time) {
        this.orders = orders;
        this.orderItems = orderItems;
        this.returns = returns;
        this.returnItems = returnItems;
        this.payments = payments;
        this.refundsRepository = refundsRepository;
        this.refunds = refunds;
        this.inventory = inventory;
        this.users = users;
        this.permissions = permissions;
        this.time = time;
    }

    public List<SalesReturnResponses.Detail> list(String orderId) {
        permissions.requirePermission(RETURN_READ.code());
        long parsedOrderId = id(orderId);
        var order = orders.findById(parsedOrderId).orElseThrow(SalesReturnService::notFound);
        requireScope(RETURN_READ.code(), order, null);
        return returns.findAllByOrder_IdOrderByCreatedAtDescIdDesc(parsedOrderId).stream()
                .map(saleReturn -> response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                        saleReturn.getId())))
                .toList();
    }

    public SalesReturnResponses.Detail detail(String orderId, String returnId) {
        permissions.requirePermission(RETURN_READ.code());
        var order = orders.findById(id(orderId)).orElseThrow(SalesReturnService::notFound);
        var saleReturn = returns.findById(id(returnId)).orElseThrow(SalesReturnService::notFound);
        requireOrder(order, saleReturn);
        requireScope(RETURN_READ.code(), order, saleReturn);
        return response(saleReturn,
                returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                        saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail create(String orderId, SalesReturnRequests.Create input) {
        CurrentActor actor = permissions.requirePermission(RETURN_CREATE.code());
        SalesOrder order = lockedOrder(id(orderId));
        permissions.requireSalesDocumentScope(RETURN_CREATE.code(), order.getCreatedBy().getId());
        ensureEligibleOrder(order);
        String reason = validText(input.reason(), 500);
        LocalDateTime now = time.now();
        SalesReturn saleReturn = BeanUtils.instantiateClass(SalesReturn.class);
        saleReturn.setReturnNo("RT-" + UUID.randomUUID().toString().toUpperCase(Locale.ROOT));
        saleReturn.setOrder(order);
        saleReturn.setStatus(DRAFT);
        saleReturn.setReason(reason);
        saleReturn.setCreatedBy(users.getReferenceById(actor.userId()));
        saleReturn.setCreatedAt(now);
        saleReturn.setUpdatedAt(now);
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, List.of());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail update(String orderId, String returnId, SalesReturnRequests.Update input) {
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        permissions.requirePermission(RETURN_UPDATE.code());
        permissions.requireSalesDocumentScope(RETURN_UPDATE.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        ensureEligibleOrder(order);
        saleReturn.setReason(validText(input.reason(), 500));
        saleReturn.setUpdatedAt(time.now());
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail addItem(String orderId, String returnId, SalesReturnRequests.Item input) {
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        permissions.requirePermission(RETURN_UPDATE.code());
        permissions.requireSalesDocumentScope(RETURN_UPDATE.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        ensureEligibleOrder(order);
        long orderItemId = id(input.salesOrderItemId());
        if (returnItems.existsBySalesReturn_IdAndSalesOrderItem_Id(saleReturn.getId(), orderItemId)) {
            throw conflict("The sales order item is already on this return.");
        }
        SalesOrderItem orderItem = orderItems.findByIdAndOrder_Id(orderItemId, order.getId())
                .orElseThrow(() -> notFound());
        SalesReturnItem line = newLine(saleReturn, orderItem, input, null);
        returnItems.saveAndFlush(line);
        saleReturn.setUpdatedAt(line.getUpdatedAt());
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail updateItem(String orderId, String returnId, String itemId,
            SalesReturnRequests.Item input) {
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        permissions.requirePermission(RETURN_UPDATE.code());
        permissions.requireSalesDocumentScope(RETURN_UPDATE.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        ensureEligibleOrder(order);
        SalesReturnItem line = returnItems.findByIdAndSalesReturn_Id(id(itemId), saleReturn.getId())
                .orElseThrow(SalesReturnService::notFound);
        SalesOrderItem orderItem = orderItems.findByIdAndOrder_Id(id(input.salesOrderItemId()), order.getId())
                .orElseThrow(SalesReturnService::notFound);
        if (!line.getSalesOrderItem().getId().equals(orderItem.getId())
                && returnItems.existsBySalesReturn_IdAndSalesOrderItem_Id(saleReturn.getId(), orderItem.getId())) {
            throw conflict("The sales order item is already on this return.");
        }
        applyLine(line, orderItem, input, saleReturn.getId());
        saleReturn.setUpdatedAt(line.getUpdatedAt());
        returnItems.saveAndFlush(line);
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail deleteItem(String orderId, String returnId, String itemId) {
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        permissions.requirePermission(RETURN_UPDATE.code());
        permissions.requireSalesDocumentScope(RETURN_UPDATE.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        SalesReturnItem line = returnItems.findByIdAndSalesReturn_Id(id(itemId), saleReturn.getId())
                .orElseThrow(SalesReturnService::notFound);
        returnItems.delete(line);
        returnItems.flush();
        saleReturn.setUpdatedAt(time.now());
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail cancel(String orderId, String returnId, SalesReturnRequests.Cancel input) {
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        CurrentActor actor = permissions.requirePermission(RETURN_CANCEL.code());
        permissions.requireSalesDocumentScope(RETURN_CANCEL.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        String reason = validText(input.reason(), 500);
        LocalDateTime now = time.now();
        saleReturn.setStatus(SalesReturnStatus.CANCELLED);
        saleReturn.setCancelledBy(users.getReferenceById(actor.userId()));
        saleReturn.setCancelledAt(now);
        saleReturn.setCancelReason(reason);
        saleReturn.setUpdatedAt(now);
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public SalesReturnResponses.Detail confirm(String orderId, String returnId) {
        CurrentActor actor = permissions.requirePermissionForRole(RETURN_CONFIRM, EmployeeRole.MANAGER);
        SalesOrder order = lockedOrder(id(orderId));
        SalesReturn saleReturn = lockedReturn(id(returnId));
        requireOrder(order, saleReturn);
        permissions.requireSalesDocumentScope(RETURN_CONFIRM.code(), order.getCreatedBy().getId(),
                saleReturn.getCreatedBy().getId());
        requireDraft(saleReturn);
        ensureEligibleOrder(order);
        List<SalesReturnItem> lines = returnItems.findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(
                saleReturn.getId());
        if (lines.isEmpty()) throw invalid();
        validateReservation(order, saleReturn, lines);

        BigDecimal value = lines.stream()
                .map(line -> line.getUnitRefundAmount().multiply(BigDecimal.valueOf(line.getQuantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<RefundService.Allocation> allocations = value.signum() == 0 ? List.of()
                : allocateRefund(order.getId(), value);
        refunds.refundForReturn(order.getId(), saleReturn.getId(), allocations);

        LocalDateTime now = time.now();
        for (SalesReturnItem line : lines) {
            if (line.getRestockQuantity() > 0) {
                inventory.applyReturnIn(line, actor, now);
            }
        }
        saleReturn.setStatus(SalesReturnStatus.CONFIRMED);
        saleReturn.setConfirmedBy(users.getReferenceById(actor.userId()));
        saleReturn.setConfirmedAt(now);
        saleReturn.setUpdatedAt(now);
        returns.saveAndFlush(saleReturn);
        return response(saleReturn, lines);
    }

    private SalesReturnItem newLine(SalesReturn saleReturn, SalesOrderItem orderItem,
            SalesReturnRequests.Item input, Long excludeReturnId) {
        SalesReturnItem line = BeanUtils.instantiateClass(SalesReturnItem.class);
        line.setSalesReturn(saleReturn);
        applyLine(line, orderItem, input, excludeReturnId);
        return line;
    }

    private void applyLine(SalesReturnItem line, SalesOrderItem orderItem,
            SalesReturnRequests.Item input, Long excludeReturnId) {
        long quantity = positive(input.quantity());
        long restockQuantity = nonNegative(input.restockQuantity());
        if (restockQuantity > quantity) throw invalid();
        long reserved = zero(returnItems.sumReservedQuantity(orderItem.getId(), excludeReturnId));
        long remaining = orderItem.getQuantity() - reserved;
        if (remaining <= 0 || quantity > remaining) {
            throw conflict("Return quantity exceeds the quantity remaining on the original sales line.");
        }
        LocalDateTime now = time.now();
        line.setSalesOrderItem(orderItem);
        line.setQuantity(quantity);
        line.setRestockQuantity(restockQuantity);
        line.setUnitRefundAmount(orderItem.getUnitPrice());
        line.setCreatedAt(line.getCreatedAt() == null ? now : line.getCreatedAt());
        line.setUpdatedAt(now);
    }

    private void validateReservation(SalesOrder order, SalesReturn saleReturn, List<SalesReturnItem> lines) {
        for (SalesReturnItem line : lines) {
            if (!order.getId().equals(line.getSalesOrderItem().getOrder().getId())) {
                throw conflict("Return lines must belong to the original sales order.");
            }
            long reservedByOthers = zero(returnItems.sumReservedQuantity(line.getSalesOrderItem().getId(),
                    saleReturn.getId()));
            if (reservedByOthers + line.getQuantity() > line.getSalesOrderItem().getQuantity()) {
                throw conflict("Return quantity exceeds the quantity remaining on the original sales line.");
            }
        }
    }

    private List<RefundService.Allocation> allocateRefund(long orderId, BigDecimal amount) {
        BigDecimal remaining = amount;
        List<RefundService.Allocation> result = new ArrayList<>();
        for (var payment : payments.findRecordedForUpdate(orderId)) {
            BigDecimal paidBack = zero(refundsRepository.sumForPayment(payment.getId()));
            BigDecimal available = payment.getAmount().subtract(paidBack);
            if (available.signum() <= 0) continue;
            BigDecimal allocation = available.min(remaining);
            if (allocation.signum() > 0) {
                result.add(new RefundService.Allocation(payment.getId(),
                        allocation.toBigIntegerExact().toString()));
                remaining = remaining.subtract(allocation);
            }
            if (remaining.signum() == 0) break;
        }
        if (remaining.signum() != 0) {
            throw conflict("The remaining recorded payments cannot cover this return refund.");
        }
        return List.copyOf(result);
    }

    private void ensureEligibleOrder(SalesOrder order) {
        if (order.getStatus() != SalesOrderStatus.COMPLETED || order.getCompletedAt() == null) {
            throw conflict("Returns require a completed sales order.");
        }
        LocalDate completionDate = order.getCompletedAt().toInstant(ZoneOffset.UTC)
                .atZone(BUSINESS_ZONE).toLocalDate();
        var cutoff = completionDate.plusDays(7).atStartOfDay(BUSINESS_ZONE).toInstant();
        if (!time.now().toInstant(ZoneOffset.UTC).isBefore(cutoff)) {
            throw conflict("The seven-calendar-day return window has expired.");
        }
        if (payments.countForeignReturnLines(order.getId(), SalesReturnStatus.CONFIRMED) != 0) {
            throw conflict("Existing return lines must belong to the original sales order.");
        }
        BigDecimal paid = zero(payments.sumRecorded(order.getId(), PaymentRecordStatus.RECORDED))
                .subtract(zero(payments.sumRefunded(order.getId())));
        BigDecimal due = order.getTotalAmount()
                .subtract(zero(payments.sumReturnedValue(order.getId(), SalesReturnStatus.CONFIRMED)));
        if (due.signum() < 0 || paid.compareTo(due) != 0) {
            throw conflict("The completed sales order must be fully paid before a return.");
        }
    }

    private SalesOrder lockedOrder(long orderId) {
        return orders.findByIdForUpdate(orderId).orElseThrow(SalesReturnService::notFound);
    }

    private SalesReturn lockedReturn(long returnId) {
        return returns.findByIdForUpdate(returnId).orElseThrow(SalesReturnService::notFound);
    }

    private void requireScope(String code, SalesOrder order, SalesReturn saleReturn) {
        if (saleReturn == null) {
            permissions.requireSalesDocumentScope(code, order.getCreatedBy().getId());
        } else {
            permissions.requireSalesDocumentScope(code, order.getCreatedBy().getId(),
                    saleReturn.getCreatedBy().getId());
        }
    }

    private static void requireOrder(SalesOrder order, SalesReturn saleReturn) {
        if (!order.getId().equals(saleReturn.getOrder().getId())) throw notFound();
    }

    private static void requireDraft(SalesReturn saleReturn) {
        if (saleReturn.getStatus() != DRAFT) throw conflict("Only a draft return can be changed.");
    }

    private SalesReturnResponses.Detail response(SalesReturn saleReturn, List<SalesReturnItem> lines) {
        SalesOrder order = saleReturn.getOrder();
        var actions = new ArrayList<>(permissions.availableActions(RETURN_READ, ACTIONS.toArray(PermissionCode[]::new)));
        if (!permissions.hasRole(RETURN_CONFIRM, EmployeeRole.MANAGER)) {
            actions.remove(RETURN_CONFIRM.code());
        }
        if (saleReturn.getStatus() != DRAFT) {
            actions.remove(RETURN_UPDATE.code());
            actions.remove(RETURN_CANCEL.code());
            actions.remove(RETURN_CONFIRM.code());
        }
        if (saleReturn.getStatus() == DRAFT) actions.remove(RETURN_CREATE.code());
        BigDecimal total = BigDecimal.ZERO;
        List<SalesReturnResponses.Item> items = new ArrayList<>(lines.size());
        for (SalesReturnItem line : lines) {
            BigDecimal lineValue = line.getUnitRefundAmount().multiply(BigDecimal.valueOf(line.getQuantity()));
            total = total.add(lineValue);
            long previouslyReturned = zero(returnItems.sumConfirmedQuantity(line.getSalesOrderItem().getId()));
            if (saleReturn.getStatus() == SalesReturnStatus.CONFIRMED) {
                previouslyReturned = Math.max(0, previouslyReturned - line.getQuantity());
            }
            var source = line.getSalesOrderItem();
            items.add(new SalesReturnResponses.Item(line.getId().toString(), source.getId().toString(),
                    source.getProduct().getId().toString(), source.getSkuSnapshot(), source.getProductNameSnapshot(),
                    source.getQuantity().toString(), Long.toString(previouslyReturned),
                    line.getQuantity().toString(), line.getRestockQuantity().toString(),
                    line.getUnitRefundAmount().toPlainString(), lineValue.toPlainString()));
        }
        return new SalesReturnResponses.Detail(saleReturn.getId().toString(), saleReturn.getReturnNo(),
                order.getId().toString(), order.getOrderNo(), saleReturn.getStatus().name(), saleReturn.getReason(),
                List.copyOf(items), total.toPlainString(), saleReturn.getCreatedBy().getUsername(),
                saleReturn.getConfirmedBy() == null ? null : saleReturn.getConfirmedBy().getUsername(),
                instant(saleReturn.getConfirmedAt()),
                saleReturn.getCancelledBy() == null ? null : saleReturn.getCancelledBy().getUsername(),
                instant(saleReturn.getCancelledAt()), saleReturn.getCancelReason(), instant(saleReturn.getCreatedAt()),
                instant(saleReturn.getUpdatedAt()), List.copyOf(actions));
    }

    private static java.time.Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static long id(String value) {
        if (value == null || !value.matches(ID)) throw invalid();
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) throw invalid();
            return parsed;
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static long positive(String value) {
        if (value == null || !value.matches(POSITIVE_INTEGER)) throw invalid();
        try {
            long parsed = Long.parseLong(value);
            if (parsed <= 0) throw invalid();
            return parsed;
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static long nonNegative(String value) {
        if (value == null || !value.matches("0|[1-9][0-9]{0,18}")) throw invalid();
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static String validText(String value, int maxLength) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > maxLength) {
            throw invalid();
        }
        return value.strip();
    }

    private static long zero(Long value) { return value == null ? 0L : value; }
    private static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid sales return request.");
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Sales return or order was not found.");
    }

    private static BusinessException conflict(String message) {
        return new BusinessException(ErrorCode.BUSINESS_CONFLICT, message);
    }
}
