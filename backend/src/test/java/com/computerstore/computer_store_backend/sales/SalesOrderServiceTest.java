package com.computerstore.computer_store_backend.sales;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActorService;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.entity.InventoryTransaction;
import com.computerstore.computer_store_backend.inventory.entity.InventoryTransactionType;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryTransactionRepository;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.partners.repository.CustomerRepository;
import com.computerstore.computer_store_backend.partners.service.CustomerService;
import com.computerstore.computer_store_backend.sales.dto.SalesOrderRequests;
import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderItem;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderItemRepository;
import com.computerstore.computer_store_backend.sales.repository.SalesOrderRepository;
import com.computerstore.computer_store_backend.sales.service.SalesOrderService;
import com.computerstore.computer_store_backend.sales.service.RefundService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SalesOrderServiceTest {
    private final SalesOrderRepository orders = mock(SalesOrderRepository.class);
    private final SalesOrderItemRepository items = mock(SalesOrderItemRepository.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final InventoryTransactionRepository inventoryTransactions = mock(InventoryTransactionRepository.class);
    private final InventoryOperationsService inventoryOperations = mock(InventoryOperationsService.class);
    private final RefundService refunds = mock(RefundService.class);
    private final CustomerRepository customers = mock(CustomerRepository.class);
    private final CustomerService customerGuard = mock(CustomerService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PermissionPolicy permissions = mock(PermissionPolicy.class);
    private final CurrentActorService actors = mock(CurrentActorService.class);
    private final UtcTimeProvider time =
            new UtcTimeProvider(Clock.fixed(Instant.parse("2026-12-01T10:00:00Z"), ZoneOffset.UTC));
    private final EntityManager entities = mock(EntityManager.class);
    private final CurrentActor actor = new CurrentActor(42L, "sales.fixture");
    private final AppUser user = BeanUtils.instantiateClass(AppUser.class);
    private SalesOrderService service;

    @BeforeEach
    void setUp() {
        reset(orders, items, products, inventories, inventoryTransactions, inventoryOperations, refunds,
                customers, customerGuard, users,
                permissions, actors, entities);
        service = new SalesOrderService(orders, items, products, inventories, inventoryOperations,
                inventoryTransactions, refunds, customers, customerGuard, users, permissions, actors, time, entities);
        ReflectionTestUtils.setField(user, "id", 42L);
        user.setUsername("sales.fixture");
        when(permissions.requirePermission(anyString())).thenReturn(actor);
        when(permissions.availableActions(any(PermissionCode.class), any(PermissionCode[].class)))
                .thenReturn(List.of("SALE_UPDATE", "SALE_CONFIRM", "SALE_CANCEL"));
        when(actors.requireActor()).thenReturn(actor);
        when(users.getReferenceById(42L)).thenReturn(user);
    }

    @Test
    void createBuildsWalkInDraftWithZeroTotal() {
        when(orders.saveAndFlush(any(SalesOrder.class))).thenAnswer(call -> {
            SalesOrder saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 11L);
            return saved;
        });

        var result = service.create(new SalesOrderRequests.Create(null, "  counter sale  "));

        var captor = org.mockito.ArgumentCaptor.forClass(SalesOrder.class);
        verify(orders).saveAndFlush(captor.capture());
        SalesOrder saved = captor.getValue();
        assertEquals(SalesOrderStatus.DRAFT, saved.getStatus());
        assertEquals("counter sale", saved.getNotes());
        assertNull(saved.getCustomer());
        assertEquals(BigDecimal.ZERO, saved.getTotalAmount());
        assertSame(user, saved.getCreatedBy());
        assertEquals("11", result.id());
    }

    @Test
    void itemRejectsInvalidQuantityBeforeDatabaseAccess() {
        for (String quantity : List.of("0", "-1", "1.5", "9223372036854775808")) {
            assertEquals(ErrorCode.VALIDATION_ERROR, assertThrows(BusinessException.class,
                    () -> service.addItem("1", new SalesOrderRequests.Item("9", quantity))).code());
        }
        verifyNoInteractions(orders, items, products, inventories);
    }

    @Test
    void confirmSnapshotsLatestProductPriceAndAppliesStockOutBeforeTransition() {
        SalesOrder order = order();
        Product product = product();
        SalesOrderItem item = item(order, product);
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of(item));
        when(entities.getReference(Product.class, 9L)).thenReturn(product);
        when(products.findForUpdate(9L)).thenReturn(Optional.of(product));
        when(inventories.existsByProductId(9L)).thenReturn(true);
        when(orders.saveAndFlush(any(SalesOrder.class))).thenAnswer(call -> call.getArgument(0));
        when(items.saveAllAndFlush(anyList())).thenAnswer(call -> call.getArgument(0));
        doAnswer(call -> {
            assertEquals(SalesOrderStatus.DRAFT, order.getStatus());
            assertEquals(new BigDecimal("125"), item.getUnitPrice());
            assertEquals(new BigDecimal("250"), order.getTotalAmount());
            return List.of();
        }).when(inventoryOperations).applySaleOut(anyList(), eq(actor), any(LocalDateTime.class));

        var result = service.confirm("1");

        assertEquals(SalesOrderStatus.CONFIRMED, order.getStatus());
        assertEquals(time.now(), order.getConfirmedAt());
        assertEquals("250", result.totalAmount());
        verify(inventoryOperations).applySaleOut(eq(List.of(item)), eq(actor), eq(time.now()));
        verify(orders, times(2)).saveAndFlush(order);
    }

    @Test
    void confirmRejectsInactiveProductsWithoutWritingStock() {
        SalesOrder order = order();
        Product inactive = product();
        inactive.setActive(false);
        SalesOrderItem item = item(order, inactive);
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of(item));
        when(entities.getReference(Product.class, 9L)).thenReturn(inactive);
        when(products.findForUpdate(9L)).thenReturn(Optional.of(inactive));

        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                () -> service.confirm("1")).code());
        verifyNoInteractions(inventoryOperations);
    }

    @Test
    void cancelDraftRecordsReasonWithoutRefundOrStockMovement() {
        SalesOrder order = order();
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(order)).thenReturn(order);
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of());

        var result = service.cancel("1", new SalesOrderRequests.Cancel("  customer changed mind  "));

        assertEquals(SalesOrderStatus.CANCELLED, order.getStatus());
        assertEquals("customer changed mind", order.getCancelReason());
        assertEquals(time.now(), order.getCancelledAt());
        assertSame(user, order.getCancelledBy());
        assertEquals("CANCELLED", result.status());
        verify(permissions).requireSalesDocumentScope("SALE_CANCEL", 42L);
        verifyNoInteractions(refunds, inventoryTransactions, inventoryOperations);
    }

    @Test
    void managerCanCancelAnotherUsersDraftThroughApprovedDocumentScope() {
        SalesOrder order = order();
        CurrentActor managerActor = new CurrentActor(43L, "manager.fixture");
        AppUser manager = user(43L, "manager.fixture");
        when(permissions.requirePermission("SALE_CANCEL")).thenReturn(managerActor);
        when(users.getReferenceById(43L)).thenReturn(manager);
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(order)).thenReturn(order);
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of());

        var result = service.cancel("1", new SalesOrderRequests.Cancel("manager exception handling"));

        assertEquals("CANCELLED", result.status());
        assertSame(manager, order.getCancelledBy());
        verify(permissions).requireSalesDocumentScope("SALE_CANCEL", 42L);
        verify(permissions, never()).availableActions(any(PermissionCode.class), any(PermissionCode[].class));
        verifyNoInteractions(refunds, inventoryTransactions, inventoryOperations);
    }

    @Test
    void cancelConfirmedRefundsThenReversesEverySaleOut() {
        SalesOrder order = order();
        order.setStatus(SalesOrderStatus.CONFIRMED);
        order.setConfirmedBy(user);
        order.setConfirmedAt(time.now());
        SalesOrderItem item = item(order, product());
        InventoryTransaction saleOut = BeanUtils.instantiateClass(InventoryTransaction.class);
        saleOut.setTransactionType(InventoryTransactionType.SALE_OUT);
        saleOut.setSalesOrderItem(item);
        saleOut.setProduct(item.getProduct());
        saleOut.setQuantityDelta(-item.getQuantity());
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(order)).thenReturn(order);
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of(item));
        when(inventoryTransactions.findSaleOutsByOrderId(1L, InventoryTransactionType.SALE_OUT))
                .thenReturn(List.of(saleOut));

        var result = service.cancel("1", new SalesOrderRequests.Cancel("customer changed mind"));

        assertEquals(SalesOrderStatus.CANCELLED, order.getStatus());
        assertEquals(time.now(), order.getCancelledAt());
        assertEquals("customer changed mind", order.getCancelReason());
        verify(permissions).requireSalesDocumentScope("SALE_CANCEL", 42L);
        verify(refunds).refundForCancellation(1L, "customer changed mind");
        verify(inventoryOperations).applySaleCancel(saleOut, "customer changed mind", actor, time.now());
        assertEquals("CANCELLED", result.status());
    }

    @Test
    void completeConfirmedOrderRecordsHandoverEvenWhenUnpaid() {
        SalesOrder order = order();
        order.setStatus(SalesOrderStatus.CONFIRMED);
        order.setConfirmedBy(user);
        order.setConfirmedAt(time.now());
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(order)).thenReturn(order);
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of());

        var result = service.complete("1");

        assertEquals(SalesOrderStatus.COMPLETED, order.getStatus());
        assertEquals(time.now(), order.getCompletedAt());
        assertSame(user, order.getCompletedBy());
        assertEquals("COMPLETED", result.status());
        verify(permissions).requireSalesDocumentScope("SALE_COMPLETE", 42L);
        verifyNoInteractions(refunds, inventoryTransactions, inventoryOperations);
        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                () -> service.cancel("1", new SalesOrderRequests.Cancel("too late"))).code());
    }

    @Test
    void completeUsesReadCommittedTransactionIsolation() throws Exception {
        var transaction = SalesOrderService.class.getMethod("complete", String.class)
                .getAnnotation(org.springframework.transaction.annotation.Transactional.class);

        assertNotNull(transaction);
        assertEquals(org.springframework.transaction.annotation.Isolation.READ_COMMITTED, transaction.isolation());
    }

    @Test
    void managerCanCompleteAnotherUsersOrderThroughApprovedDocumentScope() {
        SalesOrder order = order();
        order.setStatus(SalesOrderStatus.CONFIRMED);
        CurrentActor managerActor = new CurrentActor(43L, "manager.fixture");
        AppUser manager = user(43L, "manager.fixture");
        when(permissions.requirePermission("SALE_COMPLETE")).thenReturn(managerActor);
        when(users.getReferenceById(43L)).thenReturn(manager);
        when(entities.getReference(SalesOrder.class, 1L)).thenReturn(order);
        when(orders.findByIdForUpdate(1L)).thenReturn(Optional.of(order));
        when(orders.saveAndFlush(order)).thenReturn(order);
        when(items.findAllByOrder_IdOrderByProduct_IdAscIdAsc(1L)).thenReturn(List.of());

        var result = service.complete("1");

        assertEquals("COMPLETED", result.status());
        assertSame(manager, order.getCompletedBy());
        verify(permissions).requireSalesDocumentScope("SALE_COMPLETE", 42L);
        verify(permissions, never()).availableActions(any(PermissionCode.class), any(PermissionCode[].class));
    }

    private SalesOrder order() {
        SalesOrder row = BeanUtils.instantiateClass(SalesOrder.class);
        ReflectionTestUtils.setField(row, "id", 1L);
        row.setStatus(SalesOrderStatus.DRAFT);
        row.setCreatedBy(user);
        row.setTotalAmount(BigDecimal.ZERO);
        row.setCreatedAt(time.now());
        row.setUpdatedAt(time.now());
        return row;
    }

    private static AppUser user(long id, String username) {
        AppUser row = BeanUtils.instantiateClass(AppUser.class);
        ReflectionTestUtils.setField(row, "id", id);
        row.setUsername(username);
        return row;
    }

    private Product product() {
        Product row = BeanUtils.instantiateClass(Product.class);
        ReflectionTestUtils.setField(row, "id", 9L);
        row.setSku("SKU-9");
        row.setName("Product 9");
        row.setBrandName("Brand");
        row.setModelCode("Model");
        row.setSellingPrice(new BigDecimal("125"));
        row.setActive(true);
        return row;
    }

    private SalesOrderItem item(SalesOrder order, Product product) {
        SalesOrderItem row = BeanUtils.instantiateClass(SalesOrderItem.class);
        ReflectionTestUtils.setField(row, "id", 17L);
        row.setOrder(order);
        row.setProduct(product);
        row.setQuantity(2L);
        row.setUnitPrice(BigDecimal.ZERO);
        row.setLineTotal(BigDecimal.ZERO);
        row.setCreatedAt(time.now());
        row.setUpdatedAt(time.now());
        return row;
    }
}
