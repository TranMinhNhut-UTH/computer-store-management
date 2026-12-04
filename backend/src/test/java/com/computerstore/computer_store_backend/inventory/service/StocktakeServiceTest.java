package com.computerstore.computer_store_backend.inventory.service;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.entity.Inventory;
import com.computerstore.computer_store_backend.inventory.entity.Stocktake;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeStatus;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class StocktakeServiceTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 5, 6, 7, 123456000);
    private static final CurrentActor ACTOR = new CurrentActor(17L, "warehouse.stocktake");

    @Mock private StocktakeRepository stocktakes;
    @Mock private StocktakeItemRepository items;
    @Mock private InventoryRepository inventory;
    @Mock private AppUserRepository users;
    @Mock private PermissionPolicy permissions;
    private StocktakeService service;

    @BeforeEach
    void setUp() {
        service = new StocktakeService(stocktakes, items, inventory, users, permissions,
                new UtcTimeProvider(Clock.fixed(Instant.parse("2026-12-04T05:06:07.123456Z"), ZoneOffset.UTC)));
        lenient().when(permissions.requirePermission("STOCKTAKE_START")).thenReturn(ACTOR);
        lenient().when(permissions.requirePermission("STOCKTAKE_COUNT")).thenReturn(ACTOR);
    }

    @Test
    void startsSortedSnapshotWithActorAndExactUtcTimestamps() {
        var one = balance(1L, 4L, true);
        var two = balance(2L, 9L, true);
        when(inventory.findAllByProductIdInForUpdate(List.of(1L, 2L))).thenReturn(List.of(one, two));
        when(stocktakes.saveAndFlush(any(Stocktake.class))).thenAnswer(call -> {
            var saved = call.getArgument(0, Stocktake.class);
            ReflectionTestUtils.setField(saved, "id", 70L);
            return saved;
        });
        when(users.getReferenceById(17L)).thenReturn(null);

        Stocktake result = service.start(" st-001 ", List.of(2L, 1L), "cycle count");

        assertEquals("ST-001", result.getStocktakeNo());
        assertEquals(StocktakeStatus.IN_PROGRESS, result.getStatus());
        assertEquals(NOW, result.getStartedAt());
        assertEquals(NOW, result.getCreatedAt());
        assertEquals(NOW, result.getUpdatedAt());
        @SuppressWarnings("unchecked") ArgumentCaptor<List<StocktakeItem>> snapshots =
                ArgumentCaptor.forClass(List.class);
        verify(items).saveAllAndFlush(snapshots.capture());
        assertEquals(List.of(1L, 2L), snapshots.getValue().stream().map(i -> i.getProduct().getId()).toList());
        assertEquals(List.of(4L, 9L), snapshots.getValue().stream().map(StocktakeItem::getSystemQuantity).toList());
        assertTrue(snapshots.getValue().stream().allMatch(i -> NOW.equals(i.getSnapshotAt())
                && NOW.equals(i.getCreatedAt()) && NOW.equals(i.getUpdatedAt())
                && i.getCountedAt() == null && i.getCountedQuantity() == null));
        verify(inventory).findAllByProductIdInForUpdate(List.of(1L, 2L));
        verify(items).findUnresolvedActiveStocktakeItemIdsForUpdate(1L);
        verify(items).findUnresolvedActiveStocktakeItemIdsForUpdate(2L);
    }

    @Test
    void rejectsDuplicateIdsBeforeLockingOrWriting() {
        var error = assertThrows(BusinessException.class, () -> service.start("ST-1", List.of(1L, 1L), null));
        assertEquals(ErrorCode.VALIDATION_ERROR, error.code());
        verifyNoInteractions(inventory, stocktakes, items);
    }

    @Test
    void rejectsInvalidProductIdsAndDocumentFields() {
        assertEquals(ErrorCode.VALIDATION_ERROR,
                assertThrows(BusinessException.class, () -> service.start("ST-1", List.of(0L), null)).code());
        assertEquals(ErrorCode.VALIDATION_ERROR,
                assertThrows(BusinessException.class, () -> service.start("bad / no", List.of(1L), null)).code());
        assertEquals(ErrorCode.VALIDATION_ERROR,
                assertThrows(BusinessException.class, () -> service.start("ST-1", List.of(1L), "x".repeat(1001))).code());
        verifyNoInteractions(inventory, stocktakes, items);
    }

    @Test
    void rejectsMissingOrInactiveProductsAndMissingBalancesWithoutPartialWrites() {
        when(inventory.findAllByProductIdInForUpdate(List.of(1L, 2L))).thenReturn(List.of(balance(1L, 5L, true)));
        var missing = assertThrows(BusinessException.class, () -> service.start("ST-1", List.of(1L, 2L), null));
        assertEquals(ErrorCode.RESOURCE_NOT_FOUND, missing.code());
        verifyNoInteractions(stocktakes);
        verify(items, never()).saveAllAndFlush(any());

        reset(inventory, stocktakes, items);
        when(inventory.findAllByProductIdInForUpdate(List.of(3L))).thenReturn(List.of(balance(3L, 0L, false)));
        var inactive = assertThrows(BusinessException.class, () -> service.start("ST-2", List.of(3L), null));
        assertEquals(ErrorCode.BUSINESS_CONFLICT, inactive.code());
        verifyNoInteractions(stocktakes);
        verify(items, never()).saveAllAndFlush(any());
    }

    @Test
    void rejectsActiveStocktakeConflictBeforeCreatingDocument() {
        when(inventory.findAllByProductIdInForUpdate(List.of(1L))).thenReturn(List.of(balance(1L, 5L, true)));
        when(items.findUnresolvedActiveStocktakeItemIdsForUpdate(1L)).thenReturn(List.of(99L));
        var error = assertThrows(BusinessException.class, () -> service.start("ST-1", List.of(1L), null));
        assertEquals(ErrorCode.BUSINESS_CONFLICT, error.code());
        verifyNoInteractions(stocktakes);
        verify(items, never()).saveAllAndFlush(any());
    }

    @Test
    void countsWithoutChangingSnapshotAndCalculatesPositiveNegativeAndZeroVariance() {
        var stocktake = stocktake(70L, StocktakeStatus.IN_PROGRESS);
        var balance = balance(1L, 12L, true);
        var item = item(stocktake, balance.getProduct(), 10L, null);
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(inventory.findByProductIdForUpdate(1L)).thenReturn(Optional.of(balance));
        when(items.findAllByStocktake_IdOrderByProduct_Id(70L)).thenReturn(List.of(item));

        StocktakeItem counted = service.count(70L, 1L, 13L);
        assertEquals(10L, counted.getSystemQuantity());
        assertEquals(13L, counted.getCountedQuantity());
        assertEquals(3L, StocktakeService.discrepancy(counted));
        assertEquals(NOW, counted.getCountedAt());
        assertEquals(NOW, counted.getUpdatedAt());
        assertEquals(NOW, stocktake.getUpdatedAt());
        assertEquals(StocktakeStatus.PENDING_APPROVAL, stocktake.getStatus());
        assertNull(stocktake.getCompletedAt());

        assertEquals(-2L, StocktakeService.discrepancy(item(stocktake, balance.getProduct(), 10L, 8L)));
        assertEquals(0L, StocktakeService.discrepancy(item(stocktake, balance.getProduct(), 10L, 10L)));
        verify(items).save(item);
        verify(stocktakes).save(stocktake);
        assertEquals(12L, balance.getQuantityOnHand(), "Counting must not modify the live inventory balance.");
    }

    @Test
    void exactCountCompletesDocumentAndReleasesTheSku() {
        var stocktake = stocktake(70L, StocktakeStatus.IN_PROGRESS);
        var balance = balance(1L, 12L, true);
        var item = item(stocktake, balance.getProduct(), 10L, null);
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(inventory.findByProductIdForUpdate(1L)).thenReturn(Optional.of(balance));
        when(items.findAllByStocktake_IdOrderByProduct_Id(70L)).thenReturn(List.of(item));

        service.count(70L, 1L, 10L);

        assertEquals(StocktakeStatus.COMPLETED, stocktake.getStatus());
        assertEquals(NOW, stocktake.getCompletedAt());
        assertEquals(12L, balance.getQuantityOnHand());
        verify(stocktakes).save(stocktake);
    }

    @Test
    void rejectsInvalidQuantityMissingItemAndNonInProgressDocument() {
        assertEquals(ErrorCode.VALIDATION_ERROR,
                assertThrows(BusinessException.class, () -> service.count(70L, 1L, -1L)).code());
        var terminal = stocktake(70L, StocktakeStatus.COMPLETED);
        when(inventory.findByProductIdForUpdate(1L)).thenReturn(Optional.of(balance(1L, 4L, true)));
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(terminal));
        assertEquals(ErrorCode.BUSINESS_CONFLICT,
                assertThrows(BusinessException.class, () -> service.count(70L, 1L, 3L)).code());
        verify(inventory).findByProductIdForUpdate(1L);
        verifyNoInteractions(items);
    }

    @Test
    void rejectsRecountAndCannotCalculateDiscrepancyBeforeCount() {
        var stocktake = stocktake(70L, StocktakeStatus.IN_PROGRESS);
        var balance = balance(1L, 12L, true);
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(inventory.findByProductIdForUpdate(1L)).thenReturn(Optional.of(balance));
        when(items.findAllByStocktake_IdOrderByProduct_Id(70L))
                .thenReturn(List.of(item(stocktake, balance.getProduct(), 10L, 11L)));
        assertEquals(ErrorCode.BUSINESS_CONFLICT,
                assertThrows(BusinessException.class, () -> service.count(70L, 1L, 12L)).code());
        assertThrows(BusinessException.class,
                () -> StocktakeService.discrepancy(item(stocktake, balance.getProduct(), 10L, null)));
        verify(items, never()).save(any());
    }

    private static Inventory balance(long productId, long quantity, boolean active) {
        Product product = BeanUtils.instantiateClass(Product.class);
        ReflectionTestUtils.setField(product, "id", productId);
        product.setActive(active);
        Inventory inventory = BeanUtils.instantiateClass(Inventory.class);
        inventory.setProduct(product);
        inventory.setQuantityOnHand(quantity);
        return inventory;
    }

    private static Stocktake stocktake(long id, StocktakeStatus status) {
        var result = BeanUtils.instantiateClass(Stocktake.class);
        ReflectionTestUtils.setField(result, "id", id);
        result.setStatus(status);
        return result;
    }

    private static StocktakeItem item(Stocktake stocktake, Product product, long system, Long counted) {
        var result = BeanUtils.instantiateClass(StocktakeItem.class);
        result.setStocktake(stocktake);
        result.setProduct(product);
        result.setSystemQuantity(system);
        result.setCountedQuantity(counted);
        result.setCountedAt(counted == null ? null : NOW);
        return result;
    }
}
