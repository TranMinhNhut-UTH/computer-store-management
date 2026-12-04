package com.computerstore.computer_store_backend.inventory.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.entity.Inventory;
import com.computerstore.computer_store_backend.inventory.entity.Stocktake;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeStatus;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakeItemResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakePageResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakeResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.StocktakeSummaryResponse;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.data.domain.Pageable;

@Service
public class StocktakeService {
    private final StocktakeRepository stocktakes;
    private final StocktakeItemRepository items;
    private final InventoryRepository inventory;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final UtcTimeProvider time;

    public StocktakeService(StocktakeRepository stocktakes, StocktakeItemRepository items,
            InventoryRepository inventory, AppUserRepository users,
            PermissionPolicy permissions, UtcTimeProvider time) {
        this.stocktakes = stocktakes;
        this.items = items;
        this.inventory = inventory;
        this.users = users;
        this.permissions = permissions;
        this.time = time;
    }

    @Transactional(readOnly = true)
    public StocktakePageResponse list(int page, int size) {
        permissions.requirePermission("STOCKTAKE_READ");
        Pageable pageable = ListPagination.request(page, size, "startedAt",
                () -> invalid("Invalid stocktake pagination."));
        var result = stocktakes.findAllByOrderByStartedAtDescIdDesc(pageable);
        return new StocktakePageResponse(result.getContent().stream().map(stocktake ->
                new StocktakeSummaryResponse(stocktake.getId().toString(), stocktake.getStocktakeNo(),
                        stocktake.getStatus().name(), stocktake.getPerformedBy().getUsername(),
                        instant(stocktake.getStartedAt()), instant(stocktake.getCompletedAt()))).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public StocktakeResponse detail(long stocktakeId) {
        permissions.requirePermission("STOCKTAKE_READ");
        Stocktake stocktake = stocktakes.findWithActorById(stocktakeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Stocktake was not found."));
        List<StocktakeItemResponse> itemResponses = items.findAllByStocktake_IdOrderByProduct_Id(stocktakeId)
                .stream().map(item -> itemResponse(item, stocktake.getStatus())).toList();
        return new StocktakeResponse(stocktake.getId().toString(), stocktake.getStocktakeNo(),
                stocktake.getStatus().name(), stocktake.getPerformedBy().getUsername(),
                instant(stocktake.getStartedAt()), instant(stocktake.getCompletedAt()), stocktake.getNotes(),
                itemResponses);
    }

    @Transactional
    public Stocktake start(String documentNo, List<Long> productIds, String notes) {
        CurrentActor actor = permissions.requirePermission("STOCKTAKE_START");
        String normalizedNo = normalizeDocumentNo(documentNo);
        if (productIds == null || productIds.isEmpty() || productIds.stream().anyMatch(id -> id == null || id <= 0)
                || productIds.stream().distinct().count() != productIds.size()) {
            throw invalid("A stocktake requires distinct positive product IDs.");
        }
        if (notes != null && notes.length() > 1000) throw invalid("Notes are too long.");

        List<Long> orderedIds = productIds.stream().sorted().toList();
        List<Inventory> balances = inventory.findAllByProductIdInForUpdate(orderedIds);
        if (balances.size() != orderedIds.size()) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "An inventory balance was not found.");
        }
        if (balances.stream().anyMatch(balance -> !Boolean.TRUE.equals(balance.getProduct().getActive()))) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Inactive products cannot be counted.");
        }
        for (Long productId : orderedIds) {
            if (!items.findUnresolvedActiveStocktakeItemIdsForUpdate(productId).isEmpty()) {
                throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "A product is already in an active stocktake.");
            }
        }
        return createSnapshot(normalizedNo, balances, actor, time.now(), notes);
    }

    // Callers already hold the balance locks. Rejection validates the old restriction
    // before using this same snapshot writer to transfer it within its transaction.
    Stocktake createSnapshot(String normalizedNo, List<Inventory> balances, CurrentActor actor,
            java.time.LocalDateTime now, String notes) {
        if (stocktakes.existsByStocktakeNo(normalizedNo)) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "The stocktake number already exists.");
        }

        var stocktake = BeanUtils.instantiateClass(Stocktake.class);
        stocktake.setStocktakeNo(normalizedNo);
        stocktake.setStatus(StocktakeStatus.IN_PROGRESS);
        stocktake.setPerformedBy(users.getReferenceById(actor.userId()));
        stocktake.setStartedAt(now);
        stocktake.setCreatedAt(now);
        stocktake.setUpdatedAt(now);
        stocktake.setNotes(notes);
        stocktake = stocktakes.saveAndFlush(stocktake);

        var snapshots = new ArrayList<StocktakeItem>(balances.size());
        for (Inventory balance : balances) {
            var item = BeanUtils.instantiateClass(StocktakeItem.class);
            item.setStocktake(stocktake);
            item.setProduct(balance.getProduct());
            item.setSystemQuantity(balance.getQuantityOnHand());
            item.setSnapshotAt(now);
            item.setCreatedAt(now);
            item.setUpdatedAt(now);
            snapshots.add(item);
        }
        items.saveAllAndFlush(snapshots);
        return stocktake;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public StocktakeItem count(long stocktakeId, long productId, Long countedQuantity) {
        permissions.requirePermission("STOCKTAKE_COUNT");
        if (countedQuantity == null || countedQuantity < 0) throw invalid("Counted quantity must be non-negative.");
        // Keep the global lock order consistent with Start and inventory writers: balance first,
        // then stocktake/item rows. This avoids a balance/header lock inversion during concurrent count/movement.
        inventory.findByProductIdForUpdate(productId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Inventory balance was not found."));
        Stocktake stocktake = stocktakes.findByIdForUpdate(stocktakeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Stocktake was not found."));
        if (stocktake.getStatus() != StocktakeStatus.IN_PROGRESS) {
            throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "Only an in-progress stocktake can be counted.");
        }
        StocktakeItem item = items.findAllByStocktake_IdOrderByProduct_Id(stocktakeId).stream()
                .filter(candidate -> candidate.getProduct().getId().equals(productId)).findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Stocktake item was not found."));
        if (item.getCountedAt() != null) throw new BusinessException(ErrorCode.BUSINESS_CONFLICT, "The item has already been counted.");

        var now = time.now();
        item.setCountedQuantity(countedQuantity);
        item.setCountedAt(now);
        item.setUpdatedAt(now);
        stocktake.setUpdatedAt(now);
        items.save(item);
        List<StocktakeItem> currentItems = items.findAllByStocktake_IdOrderByProduct_Id(stocktakeId);
        if (currentItems.stream().allMatch(candidate -> candidate.getCountedAt() != null)) {
            boolean hasVariance = currentItems.stream().anyMatch(candidate -> discrepancy(candidate) != 0);
            stocktake.setStatus(hasVariance
                    ? StocktakeStatus.PENDING_APPROVAL : StocktakeStatus.COMPLETED);
            if (!hasVariance) stocktake.setCompletedAt(now);
        }
        stocktakes.save(stocktake);
        return item;
    }

    public static long discrepancy(StocktakeItem item) {
        if (item.getCountedQuantity() == null || item.getSystemQuantity() == null) {
            throw invalid("The item has not been counted.");
        }
        return Math.subtractExact(item.getCountedQuantity(), item.getSystemQuantity());
    }

    private static StocktakeItemResponse itemResponse(StocktakeItem item, StocktakeStatus status) {
        Long count = item.getCountedQuantity();
        String restriction = status == StocktakeStatus.COMPLETED || status == StocktakeStatus.CANCELLED ? "RELEASED"
                : item.getCountedAt() == null ? "WAITING_FOR_COUNT"
                : count.equals(item.getSystemQuantity()) ? "RELEASED" : "WAITING_FOR_ADJUSTMENT";
        return new StocktakeItemResponse(item.getId().toString(), item.getProduct().getId().toString(),
                item.getProduct().getSku(), item.getProduct().getName(), item.getSystemQuantity().toString(),
                count == null ? null : count.toString(), count == null ? null : Long.toString(discrepancy(item)),
                instant(item.getSnapshotAt()), instant(item.getCountedAt()), restriction);
    }

    private static java.time.Instant instant(java.time.LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    static String normalizeDocumentNo(String value) {
        if (value == null) throw invalid("Stocktake number is required.");
        String normalized = value.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 40 || !normalized.matches("[A-Z0-9._-]+")) {
            throw invalid("Stocktake number is invalid.");
        }
        return normalized;
    }

    private static BusinessException invalid(String detail) {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, detail);
    }
}
