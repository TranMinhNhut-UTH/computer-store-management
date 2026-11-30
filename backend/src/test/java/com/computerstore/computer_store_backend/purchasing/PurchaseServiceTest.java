package com.computerstore.computer_store_backend.purchasing;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActorService;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.partners.entity.Supplier;
import com.computerstore.computer_store_backend.partners.repository.SupplierRepository;
import com.computerstore.computer_store_backend.partners.service.SupplierService;
import com.computerstore.computer_store_backend.purchasing.dto.PurchaseRequests;
import com.computerstore.computer_store_backend.purchasing.entity.Purchase;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseItem;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseStatus;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseItemRepository;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseRepository;
import com.computerstore.computer_store_backend.purchasing.service.PurchaseService;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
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

class PurchaseServiceTest {
    private final PurchaseRepository purchases = mock(PurchaseRepository.class);
    private final PurchaseItemRepository items = mock(PurchaseItemRepository.class);
    private final SupplierRepository suppliers = mock(SupplierRepository.class);
    private final SupplierService supplierGuard = mock(SupplierService.class);
    private final ProductRepository products = mock(ProductRepository.class);
    private final InventoryRepository inventories = mock(InventoryRepository.class);
    private final InventoryOperationsService inventoryOperations = mock(InventoryOperationsService.class);
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final PermissionPolicy permissions = mock(PermissionPolicy.class);
    private final CurrentActorService actors = mock(CurrentActorService.class);
    private final UtcTimeProvider time = new UtcTimeProvider(Clock.fixed(Instant.parse("2026-11-30T10:00:00Z"), ZoneOffset.UTC));
    private final EntityManager entities = mock(EntityManager.class);
    private PurchaseService service;
    private Supplier supplier;
    private AppUser user;

    @BeforeEach
    void setUp() {
        reset(purchases, items, suppliers, supplierGuard, products, inventories, inventoryOperations,
                users, permissions, actors, entities);
        service = new PurchaseService(purchases, items, suppliers, supplierGuard, products, inventories,
                inventoryOperations, users, permissions, actors, time, entities);
        supplier = BeanUtils.instantiateClass(Supplier.class);
        ReflectionTestUtils.setField(supplier, "id", 7L);
        supplier.setName("Fixture Supplier");
        user = BeanUtils.instantiateClass(AppUser.class);
        user.setUsername("manager.fixture");
        when(actors.requireActor()).thenReturn(new CurrentActor(42L, "manager.fixture"));
        when(users.getReferenceById(42L)).thenReturn(user);
        when(suppliers.findById(7L)).thenReturn(Optional.of(supplier));
        when(permissions.availableActions(any(), any())).thenReturn(List.of("PURCHASE_UPDATE"));
    }

    @Test
    void createBuildsDraftWithNormalizedNotesAndZeroTotal() {
        when(purchases.saveAndFlush(any(Purchase.class))).thenAnswer(call -> {
            Purchase saved = call.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 11L);
            return saved;
        });

        var result = service.create(new PurchaseRequests.Create("7", "  first delivery  "));

        var captor = org.mockito.ArgumentCaptor.forClass(Purchase.class);
        verify(purchases).saveAndFlush(captor.capture());
        var saved = captor.getValue();
        assertEquals(PurchaseStatus.DRAFT, saved.getStatus());
        assertEquals("first delivery", saved.getNotes());
        assertEquals(0, saved.getTotalAmount().signum());
        assertSame(supplier, saved.getSupplier());
        assertSame(user, saved.getCreatedBy());
        assertEquals("11", result.id());
        assertEquals("DRAFT", result.status());
    }

    @Test
    void createRejectsMissingSupplierAndDelegatesInactiveSupplierGuard() {
        when(suppliers.findById(999L)).thenReturn(Optional.empty());
        assertEquals(ErrorCode.RESOURCE_NOT_FOUND, assertThrows(BusinessException.class,
                () -> service.create(new PurchaseRequests.Create("999", null))).code());

        doThrow(new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Supplier is inactive.")).when(supplierGuard)
                .requireActiveForPurchase(7L, null);
        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                () -> service.create(new PurchaseRequests.Create("7", null))).code());
        verify(purchases, never()).saveAndFlush(any());
    }

    @Test
    void itemValidationRejectsUnsupportedQuantityAndUnitCostBeforeDatabaseAccess() {
        for (var input : List.of(
                new PurchaseRequests.Item("9", "0", "10"),
                new PurchaseRequests.Item("9", "-1", "10"),
                new PurchaseRequests.Item("9", "9223372036854775808", "10"),
                new PurchaseRequests.Item("9", "1", "1.5"),
                new PurchaseRequests.Item("9", "1", "-1"),
                new PurchaseRequests.Item("9", "1", "10000000000000000000"))) {
            assertEquals(ErrorCode.VALIDATION_ERROR, assertThrows(BusinessException.class,
                    () -> service.addItem("1", input)).code());
        }
        verifyNoInteractions(purchases, items, products, inventories);
    }

    @Test
    void addItemRejectsInactiveProductAndMissingInventory() {
        Purchase draft = purchase(PurchaseStatus.DRAFT);
        Product inactive = product(9L, false);
        when(entities.getReference(Purchase.class, 1L)).thenReturn(draft);
        when(purchases.findByIdForUpdate(1L)).thenReturn(Optional.of(draft));
        when(entities.getReference(Product.class, 9L)).thenReturn(inactive);
        when(products.findForUpdate(9L)).thenReturn(Optional.of(inactive));
        when(entities.getReference(Product.class, 10L)).thenReturn(product(10L, true));
        when(products.findForUpdate(10L)).thenReturn(Optional.of(product(10L, true)));
        when(inventories.existsByProductId(10L)).thenReturn(false);

        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                () -> service.addItem("1", new PurchaseRequests.Item("9", "1", "10"))).code());
        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                () -> service.addItem("1", new PurchaseRequests.Item("10", "1", "10"))).code());
        verify(items, never()).saveAndFlush(any(PurchaseItem.class));
    }

    @Test
    void updateRejectsConfirmedAndCancelledPurchases() {
        for (PurchaseStatus state : List.of(PurchaseStatus.CONFIRMED, PurchaseStatus.CANCELLED)) {
            Purchase persisted = purchase(state);
            when(purchases.findById(1L)).thenReturn(Optional.of(persisted));
            when(entities.getReference(Purchase.class, 1L)).thenReturn(persisted);
            when(purchases.findByIdForUpdate(1L)).thenReturn(Optional.of(persisted));

            assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class,
                    () -> service.update("1", new PurchaseRequests.Update("7", null))).code());
        }
        verify(purchases, never()).saveAndFlush(any(Purchase.class));
    }

    private Purchase purchase(PurchaseStatus status) {
        Purchase row = BeanUtils.instantiateClass(Purchase.class);
        ReflectionTestUtils.setField(row, "id", 1L);
        row.setSupplier(supplier);
        row.setCreatedBy(user);
        row.setStatus(status);
        row.setTotalAmount(java.math.BigDecimal.ZERO);
        row.setCreatedAt(time.now());
        row.setUpdatedAt(row.getCreatedAt());
        return row;
    }

    private Product product(long id, boolean active) {
        Product row = BeanUtils.instantiateClass(Product.class);
        ReflectionTestUtils.setField(row, "id", id);
        row.setActive(active);
        row.setSku("SKU-" + id);
        row.setName("Product " + id);
        return row;
    }
}
