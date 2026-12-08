package com.computerstore.computer_store_backend.sales.service;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActorService;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryTransactionRepository;
import com.computerstore.computer_store_backend.inventory.entity.InventoryTransactionType;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.partners.entity.Customer;
import com.computerstore.computer_store_backend.partners.repository.CustomerRepository;
import com.computerstore.computer_store_backend.partners.service.CustomerService;
import com.computerstore.computer_store_backend.sales.dto.SalesOrderRequests;
import com.computerstore.computer_store_backend.sales.dto.SalesOrderResponses;
import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderItem;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderItemRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.*;
import static com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus.*;

@Service
@Transactional(readOnly = true)
public class SalesOrderService {
    private static final String UNSIGNED_DECIMAL = "0|[1-9][0-9]{0,18}";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999999999");
    private static final List<PermissionCode> ACTIONS =
            List.of(SALE_CREATE, SALE_UPDATE, SALE_CONFIRM, SALE_COMPLETE, SALE_CANCEL);

    private final SalesOrderRepository orders;
    private final SalesOrderItemRepository items;
    private final ProductRepository products;
    private final InventoryRepository inventories;
    private final InventoryOperationsService inventoryOperations;
    private final InventoryTransactionRepository inventoryTransactions;
    private final RefundService refunds;
    private final CustomerRepository customers;
    private final CustomerService customerGuard;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final CurrentActorService actors;
    private final UtcTimeProvider time;
    private final EntityManager entities;

    public SalesOrderService(SalesOrderRepository orders, SalesOrderItemRepository items, ProductRepository products,
            InventoryRepository inventories, InventoryOperationsService inventoryOperations,
            InventoryTransactionRepository inventoryTransactions, RefundService refunds,
            CustomerRepository customers, CustomerService customerGuard, AppUserRepository users,
            PermissionPolicy permissions, CurrentActorService actors, UtcTimeProvider time, EntityManager entities) {
        this.orders = orders;
        this.items = items;
        this.products = products;
        this.inventories = inventories;
        this.inventoryOperations = inventoryOperations;
        this.inventoryTransactions = inventoryTransactions;
        this.refunds = refunds;
        this.customers = customers;
        this.customerGuard = customerGuard;
        this.users = users;
        this.permissions = permissions;
        this.actors = actors;
        this.time = time;
        this.entities = entities;
    }

    public SalesOrderResponses.Page list(String status, LocalDateTime from, LocalDateTime to, int page, int size) {
        var actions = permissions.availableActions(SALE_READ, ACTIONS.toArray(PermissionCode[]::new));
        if (from != null && to != null && !from.isBefore(to)) throw invalid();
        CurrentActor actor = actors.requireActor();
        var pagination = ListPagination.request(page, size, "createdAt", SalesOrderService::invalid);
        var parsedStatus = status(status);
        var result = permissions.hasRole(SALE_READ, EmployeeRole.MANAGER)
                ? orders.searchAll(parsedStatus, from, to, pagination)
                : orders.searchOwn(actor.userId(), parsedStatus, from, to, pagination);
        return new SalesOrderResponses.Page(result.getContent().stream().map(SalesOrderService::summary).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages(), actions);
    }

    public SalesOrderResponses.Page list(String status, LocalDateTime from, LocalDateTime to, int page, int size, String q, String creator) {
        if ((q == null || q.isBlank()) && (creator == null || creator.isBlank())) return list(status,from,to,page,size);
        var actions=permissions.availableActions(SALE_READ,ACTIONS.toArray(PermissionCode[]::new));
        var actor=actors.requireActor();
        boolean manager=permissions.hasRole(SALE_READ,EmployeeRole.MANAGER);
        if (!manager) permissions.requireSalesDocumentScope(SALE_READ.code(),actor.userId());
        if (!manager && creator != null && !creator.isBlank()) throw new BusinessException(ErrorCode.ACCESS_DENIED,ErrorCode.ACCESS_DENIED.detail());
        if (from != null && to != null && !from.isBefore(to)) throw invalid();
        var result=orders.searchFiltered(manager?null:actor.userId(),pattern(creator),pattern(q),status(status),from,to,ListPagination.request(page,size,"createdAt",SalesOrderService::invalid));
        return new SalesOrderResponses.Page(result.map(SalesOrderService::summary).getContent(),result.getNumber(),result.getSize(),result.getTotalElements(),result.getTotalPages(),actions);
    }
    private static String pattern(String value) {
        var clean=text(value,200);return clean==null?null:"%"+clean.toLowerCase(Locale.ROOT).replace("!","!!").replace("%","!%").replace("_","!_")+"%";
    }

    public SalesOrderResponses.Detail detail(String id) {
        permissions.requirePermission(SALE_READ.code());
        long orderId = id(id);
        SalesOrder order = orders.findById(orderId).orElseThrow(SalesOrderService::notFound);
        permissions.requireSalesDocumentScope(SALE_READ.code(), order.getCreatedBy().getId());
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId));
    }

    @Transactional
    public SalesOrderResponses.Detail create(SalesOrderRequests.Create input) {
        CurrentActor actor = permissions.requirePermission(SALE_CREATE.code());
        if (input == null) throw invalid();
        Long customerId = optionalId(input.customerId());
        String notes = text(input.notes(), 1000);
        Customer customer = activeCustomer(customerId);
        LocalDateTime now = time.now();

        SalesOrder order = BeanUtils.instantiateClass(SalesOrder.class);
        order.setOrderNo("SAL-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT));
        order.setCustomer(customer);
        order.setStatus(DRAFT);
        order.setCreatedBy(users.getReferenceById(actor.userId()));
        order.setNotes(notes);
        order.setTotalAmount(BigDecimal.ZERO);
        order.setCreatedAt(now);
        order.setUpdatedAt(now);
        return detail(orders.saveAndFlush(order), List.of());
    }

    @Transactional
    public SalesOrderResponses.Detail update(String id, SalesOrderRequests.Update input) {
        CurrentActor actor = permissions.requirePermission(SALE_UPDATE.code());
        if (input == null) throw invalid();
        long orderId = id(id);
        Long customerId = optionalId(input.customerId());
        String notes = text(input.notes(), 1000);
        SalesOrder order = locked(orderId);
        requireOwnOrder(order, actor.userId());
        requireDraft(order);
        Customer customer = customerId != null && order.getCustomer() != null
                && customerId.equals(order.getCustomer().getId())
                ? order.getCustomer() : activeCustomer(customerId);
        order.setCustomer(customer);
        order.setNotes(notes);
        order.setUpdatedAt(time.now());
        return detail(orders.saveAndFlush(order), items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId));
    }

    @Transactional
    public SalesOrderResponses.Detail addItem(String id, SalesOrderRequests.Item input) {
        CurrentActor actor = permissions.requirePermission(SALE_UPDATE.code());
        long orderId = id(id);
        ItemValues values = itemValues(input);
        SalesOrder order = locked(orderId);
        requireOwnOrder(order, actor.userId());
        requireDraft(order);
        Product product = activeProduct(values.productId());
        if (items.existsByOrder_IdAndProduct_Id(orderId, product.getId())) {
            throw conflict("A product can appear only once on a sales order.");
        }
        SalesOrderItem item = BeanUtils.instantiateClass(SalesOrderItem.class);
        item.setOrder(order);
        applyItem(item, product, values.quantity());
        items.saveAndFlush(item);
        refreshTotal(order);
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId));
    }

    @Transactional
    public SalesOrderResponses.Detail updateItem(String id, String itemId, SalesOrderRequests.Item input) {
        CurrentActor actor = permissions.requirePermission(SALE_UPDATE.code());
        long orderId = id(id);
        long lineId = id(itemId);
        ItemValues values = itemValues(input);
        SalesOrder order = locked(orderId);
        requireOwnOrder(order, actor.userId());
        requireDraft(order);
        SalesOrderItem item = items.findByIdAndOrder_Id(lineId, orderId).orElseThrow(SalesOrderService::notFound);
        Product product = activeProduct(values.productId());
        if (!product.getId().equals(item.getProduct().getId())
                && items.existsByOrder_IdAndProduct_Id(orderId, product.getId())) {
            throw conflict("A product can appear only once on a sales order.");
        }
        applyItem(item, product, values.quantity());
        items.saveAndFlush(item);
        refreshTotal(order);
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId));
    }

    @Transactional
    public SalesOrderResponses.Detail deleteItem(String id, String itemId) {
        CurrentActor actor = permissions.requirePermission(SALE_UPDATE.code());
        long orderId = id(id);
        long lineId = id(itemId);
        SalesOrder order = locked(orderId);
        requireOwnOrder(order, actor.userId());
        requireDraft(order);
        SalesOrderItem item = items.findByIdAndOrder_Id(lineId, orderId).orElseThrow(SalesOrderService::notFound);
        items.delete(item);
        items.flush();
        refreshTotal(order);
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId));
    }

    @Transactional
    public SalesOrderResponses.Detail confirm(String id) {
        CurrentActor actor = permissions.requirePermission(SALE_CONFIRM.code());
        long orderId = id(id);
        SalesOrder order = locked(orderId);
        requireOwnOrder(order, actor.userId());
        requireDraft(order);
        List<SalesOrderItem> sourceItems = items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId);
        if (sourceItems.isEmpty()) throw conflict("A sales order needs at least one item before confirmation.");

        List<Long> productIds = sourceItems.stream().map(item -> item.getProduct().getId()).distinct().sorted().toList();
        for (Long productId : productIds) {
            Product product = lockedProduct(productId);
            if (!Boolean.TRUE.equals(product.getActive())) throw conflict("An inactive product cannot be sold.");
            if (!inventories.existsByProductId(productId)) throw conflict("The inventory row is missing for a sales product.");
            sourceItems.stream().filter(item -> item.getProduct().getId().equals(productId))
                    .forEach(item -> applyItem(item, product, item.getQuantity()));
        }
        items.saveAllAndFlush(sourceItems);
        refreshTotal(order);

        LocalDateTime now = time.now();
        inventoryOperations.applySaleOut(sourceItems, actor, now);
        order.setStatus(CONFIRMED);
        order.setConfirmedBy(users.getReferenceById(actor.userId()));
        order.setConfirmedAt(now);
        order.setUpdatedAt(now);
        orders.saveAndFlush(order);
        return detail(order, sourceItems);
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public SalesOrderResponses.Detail cancel(String id, SalesOrderRequests.Cancel input) {
        CurrentActor actor = permissions.requirePermission(SALE_CANCEL.code());
        if (input == null) throw invalid();
        String reason = text(input.reason(), 500);
        if (reason == null) throw invalid();

        long orderId = id(id);
        SalesOrder order = locked(orderId);
        permissions.requireSalesDocumentScope(SALE_CANCEL.code(), order.getCreatedBy().getId());
        if (order.getStatus() == COMPLETED || order.getStatus() == CANCELLED) {
            throw conflict("A completed or cancelled sales order cannot be cancelled.");
        }

        if (order.getStatus() == CONFIRMED) {
            List<SalesOrderItem> sourceItems = items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId);
            var saleOuts = inventoryTransactions.findSaleOutsByOrderId(orderId, InventoryTransactionType.SALE_OUT);
            if (sourceItems.isEmpty() || sourceItems.size() != saleOuts.size()) {
                throw conflict("The confirmed order does not have a complete stock-out ledger.");
            }
            for (int index = 0; index < sourceItems.size(); index++) {
                var source = sourceItems.get(index);
                var movement = saleOuts.get(index);
                if (!source.getId().equals(movement.getSalesOrderItem().getId())
                        || !source.getProduct().getId().equals(movement.getProduct().getId())
                        || movement.getQuantityDelta() != -source.getQuantity()) {
                    throw conflict("The confirmed order stock-out ledger does not match its sale lines.");
                }
            }
            refunds.refundForCancellation(orderId, reason);
            LocalDateTime now = time.now();
            for (var saleOut : saleOuts) {
                inventoryOperations.applySaleCancel(saleOut, reason, actor, now);
            }
        }

        LocalDateTime now = time.now();
        order.setStatus(CANCELLED);
        order.setCancelledBy(users.getReferenceById(actor.userId()));
        order.setCancelledAt(now);
        order.setCancelReason(reason);
        order.setUpdatedAt(now);
        orders.saveAndFlush(order);
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId), List.of());
    }

    @Transactional(isolation = org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    public SalesOrderResponses.Detail complete(String id) {
        CurrentActor actor = permissions.requirePermission(SALE_COMPLETE.code());
        long orderId = id(id);
        SalesOrder order = locked(orderId);
        permissions.requireSalesDocumentScope(SALE_COMPLETE.code(), order.getCreatedBy().getId());
        if (order.getStatus() != CONFIRMED) {
            throw conflict("Only a confirmed sales order can be completed at handover.");
        }
        LocalDateTime now = time.now();
        order.setStatus(COMPLETED);
        order.setCompletedBy(users.getReferenceById(actor.userId()));
        order.setCompletedAt(now);
        order.setUpdatedAt(now);
        orders.saveAndFlush(order);
        return detail(order, items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(orderId), List.of());
    }

    private Customer activeCustomer(Long customerId) {
        if (customerId == null) return null;
        customerGuard.requireActiveForSale(customerId);
        return customers.findById(customerId).orElseThrow(SalesOrderService::notFound);
    }

    private SalesOrder locked(long id) {
        entities.detach(entities.getReference(SalesOrder.class, id));
        return orders.findByIdForUpdate(id).orElseThrow(SalesOrderService::notFound);
    }

    private Product lockedProduct(long id) {
        entities.detach(entities.getReference(Product.class, id));
        return products.findForUpdate(id).orElseThrow(SalesOrderService::notFound);
    }

    private Product activeProduct(long id) {
        Product product = lockedProduct(id);
        if (!Boolean.TRUE.equals(product.getActive())) throw conflict("An inactive product cannot be selected.");
        if (!inventories.existsByProductId(id)) throw conflict("The inventory row is missing for this product.");
        return product;
    }

    private void refreshTotal(SalesOrder order) {
        BigDecimal total = items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(order.getId()).stream()
                .map(SalesOrderItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        amount(total.toPlainString());
        order.setTotalAmount(total);
        order.setUpdatedAt(time.now());
        orders.saveAndFlush(order);
    }

    private void applyItem(SalesOrderItem item, Product product, long quantity) {
        BigDecimal price = product.getSellingPrice();
        BigDecimal lineTotal = price.multiply(BigDecimal.valueOf(quantity));
        amount(lineTotal.toPlainString());
        LocalDateTime now = time.now();
        item.setProduct(product);
        item.setProductNameSnapshot(product.getName());
        item.setSkuSnapshot(product.getSku());
        item.setBrandSnapshot(product.getBrandName());
        item.setModelSnapshot(product.getModelCode());
        item.setQuantity(quantity);
        item.setUnitPrice(price);
        item.setLineTotal(lineTotal);
        if (item.getCreatedAt() == null) item.setCreatedAt(now);
        item.setUpdatedAt(now);
    }

    private SalesOrderResponses.Detail detail(SalesOrder order, List<SalesOrderItem> orderItems) {
        List<String> actions = switch (order.getStatus()) {
            case DRAFT -> permissions.availableActions(SALE_READ, ACTIONS.toArray(PermissionCode[]::new)).stream()
                    .filter(action -> !SALE_COMPLETE.code().equals(action)).toList();
            case CONFIRMED -> permissions.availableActions(SALE_READ, ACTIONS.toArray(PermissionCode[]::new)).stream()
                    .filter(action -> SALE_COMPLETE.code().equals(action) || SALE_CANCEL.code().equals(action))
                    .toList();
            case COMPLETED, CANCELLED -> List.of();
        };
        return detail(order, orderItems, actions);
    }

    private SalesOrderResponses.Detail detail(SalesOrder order, List<SalesOrderItem> orderItems,
            List<String> actions) {
        Customer customer = order.getCustomer();
        return new SalesOrderResponses.Detail(order.getId().toString(), order.getOrderNo(), order.getStatus().name(),
                customer == null ? null : customer.getId().toString(), customer == null ? null : customer.getFullName(),
                order.getNotes(), orderItems.stream().map(SalesOrderService::itemResponse).toList(),
                order.getTotalAmount().toPlainString(), order.getCreatedBy().getUsername(),
                order.getConfirmedBy() == null ? null : order.getConfirmedBy().getUsername(),
                instant(order.getConfirmedAt()),
                order.getCompletedBy() == null ? null : order.getCompletedBy().getUsername(),
                instant(order.getCompletedAt()),
                order.getCancelledBy() == null ? null : order.getCancelledBy().getUsername(),
                instant(order.getCancelledAt()), order.getCancelReason(),
                instant(order.getCreatedAt()), instant(order.getUpdatedAt()), actions, order.getCreatedBy().getFullName());
    }

    private static SalesOrderResponses.Summary summary(SalesOrder order) {
        Customer customer = order.getCustomer();
        return new SalesOrderResponses.Summary(order.getId().toString(), order.getOrderNo(), order.getStatus().name(),
                customer == null ? null : customer.getId().toString(), customer == null ? null : customer.getFullName(),
                order.getTotalAmount().toPlainString(), order.getCreatedBy().getUsername(),
                instant(order.getCreatedAt()), instant(order.getUpdatedAt()), order.getCreatedBy().getFullName());
    }

    private static SalesOrderResponses.Item itemResponse(SalesOrderItem item) {
        return new SalesOrderResponses.Item(item.getId().toString(), item.getProduct().getId().toString(),
                item.getSkuSnapshot(), item.getProductNameSnapshot(), item.getQuantity().toString(),
                item.getUnitPrice().toPlainString(), item.getLineTotal().toPlainString());
    }

    private static ItemValues itemValues(SalesOrderRequests.Item input) {
        if (input == null) throw invalid();
        return new ItemValues(id(input.productId()), positiveLong(input.quantity()));
    }

    private static long positiveLong(String value) {
        long parsed = unsignedLong(value);
        if (parsed == 0) throw invalid();
        return parsed;
    }

    private static BigDecimal amount(String value) {
        if (value == null || !value.matches(UNSIGNED_DECIMAL)) throw invalid();
        BigDecimal result = new BigDecimal(value);
        if (result.compareTo(MAX_AMOUNT) > 0) throw invalid();
        return result;
    }

    private static long unsignedLong(String value) {
        if (value == null || !value.matches(UNSIGNED_DECIMAL)) throw invalid();
        try { return Long.parseLong(value); }
        catch (NumberFormatException ignored) { throw invalid(); }
    }

    private static long id(String value) {
        long parsed = unsignedLong(value);
        if (parsed == 0) throw invalid();
        return parsed;
    }

    private static Long optionalId(String value) {
        return value == null || value.isBlank() ? null : id(value);
    }

    private static String text(String value, int limit) {
        if (value == null) return null;
        String trimmed = value.strip();
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(trimmed)
                || trimmed.codePointCount(0, trimmed.length()) > limit) throw invalid();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static SalesOrderStatus status(String value) {
        if (value == null || value.isBlank()) return null;
        try { return SalesOrderStatus.valueOf(value); }
        catch (IllegalArgumentException ignored) { throw invalid(); }
    }

    private static void requireDraft(SalesOrder order) {
        if (order.getStatus() != DRAFT) throw conflict("Only a DRAFT sales order can be changed or confirmed.");
    }

    private static void requireOwnOrder(SalesOrder order, Long actorId) {
        if (order.getCreatedBy() == null || !actorId.equals(order.getCreatedBy().getId())) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED, ErrorCode.ACCESS_DENIED.detail());
        }
    }

    private static java.time.Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid sales order request.");
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "The sales order resource was not found.");
    }

    private static BusinessException conflict(String detail) {
        return new BusinessException(ErrorCode.BUSINESS_CONFLICT, detail);
    }

    private record ItemValues(long productId, long quantity) { }
}
