package com.computerstore.computer_store_backend.inventory.service;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.entity.AppUser;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest;
import com.computerstore.computer_store_backend.inventory.entity.Inventory;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustment;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentItem;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentStatus;
import com.computerstore.computer_store_backend.inventory.entity.Stocktake;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeStatus;
import com.computerstore.computer_store_backend.inventory.repository.InventoryAdjustmentItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryAdjustmentRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeRepository;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryAdjustmentServiceTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 4, 7, 8, 9, 123456000);
    private static final CurrentActor WAREHOUSE = new CurrentActor(10L, "warehouse");
    private static final CurrentActor MANAGER = new CurrentActor(20L, "manager");

    @Mock InventoryAdjustmentRepository adjustments;
    @Mock InventoryAdjustmentItemRepository adjustmentItems;
    @Mock StocktakeRepository stocktakes;
    @Mock StocktakeItemRepository stocktakeItems;
    @Mock InventoryRepository inventories;
    @Mock AppUserRepository users;
    @Mock PermissionPolicy permissions;
    @Mock InventoryOperationsService inventoryOperations;
    @Mock EntityManager entities;
    @Mock StocktakeService snapshotWriter;
    @Mock com.computerstore.computer_store_backend.inventory.repository.AdjustmentRejectionRepository rejections;
    private InventoryAdjustmentService service;

    @BeforeEach
    void setUp() {
        service = new InventoryAdjustmentService(adjustments, adjustmentItems, stocktakes, stocktakeItems,
                inventories, users, permissions,
                new UtcTimeProvider(Clock.fixed(Instant.parse("2026-12-04T07:08:09.123456Z"), ZoneOffset.UTC)),
                inventoryOperations, entities, snapshotWriter, rejections);
        lenient().when(permissions.requirePermission("ADJUSTMENT_PROPOSE")).thenReturn(WAREHOUSE);
        lenient().when(permissions.requirePermission("ADJUSTMENT_APPROVE")).thenReturn(MANAGER);
    }

    @Test
    void rejectRequiresReasonAndRejectsTheProposerEvenIfTheActorHasManagerPermission() {
        when(permissions.requirePermissionForRole(PermissionCode.ADJUSTMENT_REJECT, EmployeeRole.MANAGER))
                .thenReturn(MANAGER);
        assertEquals(ErrorCode.VALIDATION_ERROR, assertThrows(BusinessException.class, () ->
                service.reject(80L, new AdjustmentRejectionRequest(" ", "ST-RECOUNT"))).code());
        verifyNoInteractions(adjustments);

        var own = adjustment(80, null, InventoryAdjustmentStatus.PENDING, MANAGER.userId());
        when(adjustments.findByIdForUpdate(80L)).thenReturn(Optional.of(own));
        assertEquals(ErrorCode.ACCESS_DENIED, assertThrows(BusinessException.class, () ->
                service.reject(80L, new AdjustmentRejectionRequest("Miscount", null))).code());
        assertEquals(InventoryAdjustmentStatus.PENDING, own.getStatus());
        verifyNoInteractions(rejections, snapshotWriter, inventories, inventoryOperations);
    }

    @Test
    void proposalCapturesOnlyCountedVarianceAndDoesNotTouchInventory() {
        Stocktake stocktake = stocktake(70, StocktakeStatus.PENDING_APPROVAL);
        StocktakeItem up = stocktakeItem(stocktake, 2, 5, 7);
        StocktakeItem down = stocktakeItem(stocktake, 1, 10, 8);
        StocktakeItem exact = stocktakeItem(stocktake, 3, 4, 4);
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(70L)).thenReturn(List.of(down, up, exact));
        when(adjustments.existsByStocktake_IdAndStatusNot(70L, InventoryAdjustmentStatus.CANCELLED)).thenReturn(false);
        when(adjustments.existsByAdjustmentNo("ADJ-70")).thenReturn(false);
        when(users.getReferenceById(10L)).thenReturn(user(10L));
        when(adjustments.saveAndFlush(any(InventoryAdjustment.class))).thenAnswer(call -> {
            var saved = call.getArgument(0, InventoryAdjustment.class);
            ReflectionTestUtils.setField(saved, "id", 80L);
            return saved;
        });

        InventoryAdjustment result = service.proposeFromStocktake(70L,
                new AdjustmentProposalRequest(" adj-70 ", " recount variance "));

        assertEquals("ADJ-70", result.getAdjustmentNo());
        assertEquals("recount variance", result.getReason());
        assertEquals(InventoryAdjustmentStatus.PENDING, result.getStatus());
        assertEquals(NOW, result.getProposedAt());
        assertEquals(WAREHOUSE.userId(), result.getProposedBy().getId());
        @SuppressWarnings("unchecked") var captor = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(adjustmentItems).saveAllAndFlush(captor.capture());
        List<InventoryAdjustmentItem> rows = (List<InventoryAdjustmentItem>) captor.getValue();
        assertEquals(List.of(1L, 2L), rows.stream().map(row -> row.getProduct().getId()).toList());
        assertEquals(List.of(-2L, 2L), rows.stream().map(InventoryAdjustmentItem::getQuantityDelta).toList());
        assertTrue(rows.stream().allMatch(row -> NOW.equals(row.getCreatedAt()) && NOW.equals(row.getUpdatedAt())));
        verifyNoInteractions(inventories, inventoryOperations);
    }

    @Test
    void approvalByDifferentManagerAtomicallyCompletesStocktakeAndInvokesMovementForEachDelta() {
        Stocktake stocktake = stocktake(70, StocktakeStatus.PENDING_APPROVAL);
        InventoryAdjustment adjustment = adjustment(80, stocktake, InventoryAdjustmentStatus.PENDING, 10L);
        Product product = product(2);
        InventoryAdjustmentItem row = adjustmentItem(adjustment, product, 2);
        StocktakeItem source = stocktakeItem(stocktake, 2, 5, 7);
        when(adjustments.findByIdForUpdate(80L)).thenReturn(Optional.of(adjustment));
        when(adjustmentItems.findAllByAdjustmentIdOrderByProductId(80L)).thenReturn(List.of(row));
        when(inventories.findAllByProductIdInForUpdate(List.of(2L))).thenReturn(List.of(balance(product, 5L)));
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(70L)).thenReturn(List.of(source));
        when(users.getReferenceById(20L)).thenReturn(user(20L));

        InventoryAdjustment result = service.approve(80L);

        assertEquals(InventoryAdjustmentStatus.APPROVED, result.getStatus());
        assertEquals(20L, result.getApprovedBy().getId());
        assertEquals(NOW, result.getApprovedAt());
        assertEquals(StocktakeStatus.COMPLETED, stocktake.getStatus());
        assertEquals(NOW, stocktake.getCompletedAt());
        verify(entities).flush();
        verify(inventoryOperations).applyAdjustment(row, MANAGER, NOW);
    }

    @Test
    void mismatchedProductDoesNotReleaseTheStocktakeOrWriteInventory() {
        Stocktake stocktake = stocktake(70, StocktakeStatus.PENDING_APPROVAL);
        InventoryAdjustment adjustment = adjustment(80, stocktake, InventoryAdjustmentStatus.PENDING, 10L);
        Product wrongProduct = product(3);
        var row = adjustmentItem(adjustment, wrongProduct, 2);
        when(adjustments.findByIdForUpdate(80L)).thenReturn(Optional.of(adjustment));
        when(adjustmentItems.findAllByAdjustmentIdOrderByProductId(80L)).thenReturn(List.of(row));
        when(inventories.findAllByProductIdInForUpdate(List.of(3L))).thenReturn(List.of(balance(wrongProduct, 5L)));
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(70L))
                .thenReturn(List.of(stocktakeItem(stocktake, 2, 5, 7)));

        assertEquals(ErrorCode.BUSINESS_CONFLICT,
                assertThrows(BusinessException.class, () -> service.approve(80L)).code());
        assertEquals(InventoryAdjustmentStatus.PENDING, adjustment.getStatus());
        assertEquals(StocktakeStatus.PENDING_APPROVAL, stocktake.getStatus());
        verifyNoInteractions(entities, inventoryOperations);
    }

    @Test
    void proposerCannotApproveOwnProposalAndInvalidProposalStateIsRejected() {
        InventoryAdjustment adjustment = adjustment(80, null, InventoryAdjustmentStatus.PENDING, 10L);
        when(permissions.requirePermission("ADJUSTMENT_APPROVE")).thenReturn(WAREHOUSE);
        when(adjustments.findByIdForUpdate(80L)).thenReturn(Optional.of(adjustment));
        assertEquals(ErrorCode.ACCESS_DENIED, assertThrows(BusinessException.class, () -> service.approve(80L)).code());
        verifyNoInteractions(inventories, inventoryOperations);

        adjustment.setStatus(InventoryAdjustmentStatus.APPROVED);
        when(permissions.requirePermission("ADJUSTMENT_APPROVE")).thenReturn(MANAGER);
        assertEquals(ErrorCode.BUSINESS_CONFLICT, assertThrows(BusinessException.class, () -> service.approve(80L)).code());
    }

    @Test
    void varianceOverflowIsRejectedBeforeProposalWrites() {
        Stocktake stocktake = stocktake(70, StocktakeStatus.PENDING_APPROVAL);
        StocktakeItem overflow = stocktakeItem(stocktake, 1, Long.MIN_VALUE, Long.MAX_VALUE);
        when(stocktakes.findByIdForUpdate(70L)).thenReturn(Optional.of(stocktake));
        when(stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(70L)).thenReturn(List.of(overflow));
        assertThrows(ArithmeticException.class, () -> service.proposeFromStocktake(70L,
                new AdjustmentProposalRequest("ADJ-OVERFLOW", "overflow")));
        verify(adjustments, never()).saveAndFlush(any());
    }

    private static InventoryAdjustment adjustment(long id, Stocktake stocktake, InventoryAdjustmentStatus status, long proposerId) {
        var adjustment = BeanUtils.instantiateClass(InventoryAdjustment.class);
        ReflectionTestUtils.setField(adjustment, "id", id);
        adjustment.setStocktake(stocktake);
        adjustment.setStatus(status);
        adjustment.setProposedBy(user(proposerId));
        return adjustment;
    }

    private static InventoryAdjustmentItem adjustmentItem(InventoryAdjustment adjustment, Product product, long delta) {
        var item = BeanUtils.instantiateClass(InventoryAdjustmentItem.class);
        item.setAdjustment(adjustment); item.setProduct(product); item.setQuantityDelta(delta);
        return item;
    }

    private static Stocktake stocktake(long id, StocktakeStatus status) {
        var stocktake = BeanUtils.instantiateClass(Stocktake.class);
        ReflectionTestUtils.setField(stocktake, "id", id); stocktake.setStatus(status);
        return stocktake;
    }

    private static StocktakeItem stocktakeItem(Stocktake stocktake, long productId, long system, long count) {
        var item = BeanUtils.instantiateClass(StocktakeItem.class);
        item.setStocktake(stocktake); item.setProduct(product(productId));
        item.setSystemQuantity(system); item.setCountedQuantity(count); item.setCountedAt(NOW);
        return item;
    }

    private static Product product(long id) {
        var product = BeanUtils.instantiateClass(Product.class); ReflectionTestUtils.setField(product, "id", id);
        product.setSku("P-" + id); product.setName("Product " + id); return product;
    }

    private static Inventory balance(Product product, long quantity) {
        var inventory = BeanUtils.instantiateClass(Inventory.class); inventory.setProduct(product); inventory.setQuantityOnHand(quantity); return inventory;
    }

    private static AppUser user(long id) {
        var user = BeanUtils.instantiateClass(AppUser.class); ReflectionTestUtils.setField(user, "id", id); return user;
    }
}
