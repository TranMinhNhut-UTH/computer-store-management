package com.computerstore.computer_store_backend.inventory.service;

import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.EmployeeRole;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentProposalRequest;
import com.computerstore.computer_store_backend.inventory.dto.request.AdjustmentRejectionRequest;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentItemResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentPageResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentResponse;
import com.computerstore.computer_store_backend.inventory.dto.response.AdjustmentSummaryResponse;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustment;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentItem;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentStatus;
import com.computerstore.computer_store_backend.inventory.entity.Stocktake;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import com.computerstore.computer_store_backend.inventory.entity.StocktakeStatus;
import com.computerstore.computer_store_backend.inventory.repository.InventoryAdjustmentItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.AdjustmentRejectionRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryAdjustmentRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeItemRepository;
import com.computerstore.computer_store_backend.inventory.repository.StocktakeRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

@Service
public class InventoryAdjustmentService {
    private final InventoryAdjustmentRepository adjustments;
    private final InventoryAdjustmentItemRepository adjustmentItems;
    private final StocktakeRepository stocktakes;
    private final StocktakeItemRepository stocktakeItems;
    private final InventoryRepository inventories;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final UtcTimeProvider time;
    private final InventoryOperationsService inventoryOperations;
    private final EntityManager entities;
    private final StocktakeService stocktakeService;
    private final AdjustmentRejectionRepository rejections;

    public InventoryAdjustmentService(InventoryAdjustmentRepository adjustments,
            InventoryAdjustmentItemRepository adjustmentItems, StocktakeRepository stocktakes,
            StocktakeItemRepository stocktakeItems, InventoryRepository inventories,
            AppUserRepository users, PermissionPolicy permissions, UtcTimeProvider time,
            InventoryOperationsService inventoryOperations, EntityManager entities,
            StocktakeService stocktakeService, AdjustmentRejectionRepository rejections) {
        this.adjustments = adjustments;
        this.adjustmentItems = adjustmentItems;
        this.stocktakes = stocktakes;
        this.stocktakeItems = stocktakeItems;
        this.inventories = inventories;
        this.users = users;
        this.permissions = permissions;
        this.time = time;
        this.inventoryOperations = inventoryOperations;
        this.entities = entities;
        this.stocktakeService = stocktakeService;
        this.rejections = rejections;
    }

    @Transactional(readOnly = true)
    public AdjustmentPageResponse list(int page, int size) {
        permissions.requirePermission("ADJUSTMENT_READ");
        Pageable pageable = ListPagination.request(page, size, "proposedAt", InventoryAdjustmentService::invalid);
        var result = adjustments.findAllByOrderByProposedAtDescIdDesc(pageable);
        return new AdjustmentPageResponse(result.getContent().stream().map(InventoryAdjustmentService::summary).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public AdjustmentResponse detail(long id) {
        permissions.requirePermission("ADJUSTMENT_READ");
        InventoryAdjustment adjustment = adjustments.findWithDetailsById(id)
                .orElseThrow(() -> notFound("Adjustment was not found."));
        var rejection = adjustment.getStatus() == InventoryAdjustmentStatus.REJECTED
                ? rejections.find(id).orElse(null) : null;
        return response(adjustment, adjustmentItems.findAllByAdjustmentIdOrderByProductId(id), rejection);
    }

    /** Creates the single proposal for all counted variances in a pending stocktake. */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryAdjustment proposeFromStocktake(long stocktakeId, AdjustmentProposalRequest request) {
        CurrentActor actor = permissions.requirePermission("ADJUSTMENT_PROPOSE");
        if (request == null || request.reason() == null) throw invalid();
        String number = normalizeNumber(request.adjustmentNo());
        String reason = request.reason().trim();
        if (reason.isEmpty() || reason.length() > 500) throw invalid();

        Stocktake stocktake = stocktakes.findByIdForUpdate(stocktakeId)
                .orElseThrow(() -> notFound("Stocktake was not found."));
        if (stocktake.getStatus() != StocktakeStatus.PENDING_APPROVAL) {
            throw conflict("Only a stocktake with completed counts and variance can be adjusted.");
        }
        List<StocktakeItem> sourceItems = stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(stocktakeId);
        List<StocktakeItem> variances = sourceItems.stream()
                .filter(item -> item.getCountedAt() != null && StocktakeService.discrepancy(item) != 0).toList();
        if (variances.isEmpty() || sourceItems.stream().anyMatch(item -> item.getCountedAt() == null)) {
            throw conflict("The stocktake has no complete, unresolved variance.");
        }
        if (adjustments.existsByStocktake_IdAndStatusNot(stocktakeId, InventoryAdjustmentStatus.CANCELLED)) {
            throw conflict("A proposal already exists for this stocktake.");
        }
        if (adjustments.existsByAdjustmentNo(number)) throw conflict("The adjustment number already exists.");

        var now = time.now();
        InventoryAdjustment adjustment = BeanUtils.instantiateClass(InventoryAdjustment.class);
        adjustment.setAdjustmentNo(number);
        adjustment.setReason(reason);
        adjustment.setStatus(InventoryAdjustmentStatus.PENDING);
        adjustment.setProposedBy(users.getReferenceById(actor.userId()));
        adjustment.setProposedAt(now);
        adjustment.setCreatedAt(now);
        adjustment.setUpdatedAt(now);
        adjustment.setStocktake(stocktake);
        adjustment = adjustments.saveAndFlush(adjustment);

        InventoryAdjustment savedAdjustment = adjustment;
        var rows = variances.stream().map(item -> {
            InventoryAdjustmentItem row = BeanUtils.instantiateClass(InventoryAdjustmentItem.class);
            row.setAdjustment(savedAdjustment);
            row.setProduct(item.getProduct());
            row.setQuantityDelta(StocktakeService.discrepancy(item));
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            return row;
        }).toList();
        adjustmentItems.saveAllAndFlush(rows);
        return adjustment;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryAdjustment approve(long adjustmentId) {
        CurrentActor actor = permissions.requirePermission("ADJUSTMENT_APPROVE");
        InventoryAdjustment adjustment = adjustments.findByIdForUpdate(adjustmentId)
                .orElseThrow(() -> notFound("Adjustment was not found."));
        if (adjustment.getStatus() != InventoryAdjustmentStatus.PENDING) {
            throw conflict("Only a pending adjustment can be approved.");
        }
        if (adjustment.getProposedBy().getId().equals(actor.userId())) {
            throw denied("The proposer cannot approve their own adjustment.");
        }
        List<InventoryAdjustmentItem> rows = adjustmentItems.findAllByAdjustmentIdOrderByProductId(adjustmentId);
        if (rows.isEmpty()) throw conflict("The adjustment has no items.");
        List<Long> productIds = rows.stream().map(row -> row.getProduct().getId()).distinct().sorted().toList();
        if (productIds.size() != rows.size() || rows.stream().anyMatch(row -> row.getQuantityDelta() == 0)) {
            throw conflict("The adjustment contains duplicate products or a zero variance.");
        }
        var balances = inventories.findAllByProductIdInForUpdate(productIds);
        if (balances.size() != productIds.size()) throw notFound("An inventory balance was not found.");
        Map<Long, Long> quantityByProduct = balances.stream().collect(Collectors.toMap(
                balance -> balance.getProduct().getId(), balance -> balance.getQuantityOnHand()));

        Stocktake stocktake = null;
        Map<Long, StocktakeItem> sourceByProduct = Map.of();
        if (adjustment.getStocktake() != null) {
            stocktake = stocktakes.findByIdForUpdate(adjustment.getStocktake().getId())
                    .orElseThrow(() -> notFound("Linked stocktake was not found."));
            if (stocktake.getStatus() != StocktakeStatus.PENDING_APPROVAL) {
                throw conflict("The linked stocktake is no longer pending approval.");
            }
            sourceByProduct = stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(stocktake.getId()).stream()
                    .collect(Collectors.toMap(item -> item.getProduct().getId(), item -> item));
            if (sourceByProduct.values().stream().anyMatch(item -> item.getCountedAt() == null)
                    || sourceByProduct.values().stream().filter(item -> StocktakeService.discrepancy(item) != 0).count()
                        != rows.size()) {
                throw conflict("The adjustment must cover all unresolved stocktake variances.");
            }
            for (InventoryAdjustmentItem row : rows) {
                StocktakeItem source = sourceByProduct.get(row.getProduct().getId());
                if (source == null || source.getCountedAt() == null
                        || StocktakeService.discrepancy(source) != row.getQuantityDelta()
                        || quantityByProduct.get(row.getProduct().getId()).longValue()
                            != source.getSystemQuantity().longValue()) {
                    throw conflict("The adjustment no longer matches its stocktake snapshot.");
                }
            }
        }

        var now = time.now();
        adjustment.setStatus(InventoryAdjustmentStatus.APPROVED);
        adjustment.setApprovedBy(users.getReferenceById(actor.userId()));
        adjustment.setApprovedAt(now);
        adjustment.setUpdatedAt(now);
        if (stocktake != null) {
            stocktake.setStatus(StocktakeStatus.COMPLETED);
            stocktake.setCompletedAt(now);
            stocktake.setUpdatedAt(now);
            stocktakes.save(stocktake);
        }
        adjustments.save(adjustment);
        // The locks remain held; flushing state inside this transaction lets the shared guard
        // distinguish this validated approval from an unrelated pending adjustment.
        entities.flush();
        for (InventoryAdjustmentItem row : rows) {
            inventoryOperations.applyAdjustment(row, actor, now);
        }
        return adjustment;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryAdjustment reject(long adjustmentId, AdjustmentRejectionRequest request) {
        var actor = permissions.requirePermissionForRole(PermissionCode.ADJUSTMENT_REJECT, EmployeeRole.MANAGER);
        if (request == null) throw invalid();
        String reason = decisionReason(request.reason());
        var adjustment = lockPending(adjustmentId);
        if (adjustment.getProposedBy().getId().equals(actor.userId())) {
            throw denied("The proposer cannot reject their own adjustment.");
        }

        var now = time.now();
        Stocktake recount = null;
        if (adjustment.getStocktake() != null) {
            String recountNo = StocktakeService.normalizeDocumentNo(request.recountStocktakeNo());
            var rows = adjustmentItems.findAllByAdjustmentIdOrderByProductId(adjustmentId);
            var ids = rows.stream().map(row -> row.getProduct().getId()).distinct().sorted().toList();
            if (ids.isEmpty() || ids.size() != rows.size()) throw conflict("Invalid adjustment items.");
            var balances = inventories.findAllByProductIdInForUpdate(ids);
            if (balances.size() != ids.size()) throw notFound("An inventory balance was not found.");
            long originalId = adjustment.getStocktake().getId();
            var original = stocktakes.findByIdForUpdate(originalId)
                    .orElseThrow(() -> notFound("Linked stocktake was not found."));
            if (original.getStatus() != StocktakeStatus.PENDING_APPROVAL) {
                throw conflict("The linked stocktake is no longer pending approval.");
            }
            var source = stocktakeItems.findAllByStocktake_IdOrderByProduct_Id(originalId);
            if (source.stream().anyMatch(item -> item.getCountedAt() == null)) {
                throw conflict("The linked stocktake has incomplete counts.");
            }
            var varianceIds = source.stream().filter(item -> StocktakeService.discrepancy(item) != 0)
                    .map(item -> item.getProduct().getId()).sorted().toList();
            if (!ids.equals(varianceIds)) throw conflict("The proposal does not cover the unresolved stocktake items.");

            // Preserve both document histories while the shared balance locks prevent movements.
            recount = stocktakeService.createSnapshot(recountNo, balances, actor, now, null);
            original.setStatus(StocktakeStatus.CANCELLED);
            original.setCancelledBy(users.getReferenceById(actor.userId()));
            original.setCancelledAt(now);
            original.setCancelReason(reason);
            original.setUpdatedAt(now);
        } else if (request.recountStocktakeNo() != null) {
            throw invalid();
        }
        adjustment.setStatus(InventoryAdjustmentStatus.REJECTED);
        adjustment.setUpdatedAt(now);
        rejections.insert(adjustmentId, actor.userId(), now, reason, recount == null ? null : recount.getId());
        return adjustment;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public InventoryAdjustment cancel(long adjustmentId, String suppliedReason) {
        var actor = permissions.requirePermissionForRole(PermissionCode.ADJUSTMENT_CANCEL, EmployeeRole.WAREHOUSE_STAFF);
        String reason = decisionReason(suppliedReason);
        var adjustment = lockPending(adjustmentId);
        if (!adjustment.getProposedBy().getId().equals(actor.userId())) {
            throw denied("Only the proposer can cancel this adjustment.");
        }
        var now = time.now();
        adjustment.setStatus(InventoryAdjustmentStatus.CANCELLED);
        adjustment.setCancelledBy(users.getReferenceById(actor.userId()));
        adjustment.setCancelledAt(now);
        adjustment.setCancelReason(reason);
        adjustment.setUpdatedAt(now);
        return adjustment;
    }

    private InventoryAdjustment lockPending(long id) {
        var adjustment = adjustments.findByIdForUpdate(id).orElseThrow(() -> notFound("Adjustment was not found."));
        if (adjustment.getStatus() != InventoryAdjustmentStatus.PENDING) {
            throw conflict("Only a pending adjustment can be processed.");
        }
        return adjustment;
    }

    private static String decisionReason(String reason) {
        if (reason == null || reason.isBlank() || reason.length() > 500) throw invalid();
        return reason.strip();
    }

    private static AdjustmentSummaryResponse summary(InventoryAdjustment value) {
        return new AdjustmentSummaryResponse(value.getId().toString(), value.getAdjustmentNo(),
                value.getStatus().name(), value.getReason(), value.getProposedBy().getUsername(),
                value.getProposedAt().toInstant(ZoneOffset.UTC),
                value.getStocktake() == null ? null : value.getStocktake().getId().toString());
    }

    private static AdjustmentResponse response(InventoryAdjustment value, List<InventoryAdjustmentItem> rows,
            AdjustmentRejectionRepository.Rejection rejection) {
        return new AdjustmentResponse(value.getId().toString(), value.getAdjustmentNo(), value.getStatus().name(),
                value.getReason(), value.getProposedBy().getId().toString(), value.getProposedBy().getUsername(),
                value.getApprovedBy() == null ? null : value.getApprovedBy().getUsername(),
                value.getProposedAt().toInstant(ZoneOffset.UTC),
                value.getApprovedAt() == null ? null : value.getApprovedAt().toInstant(ZoneOffset.UTC),
                value.getStocktake() == null ? null : value.getStocktake().getId().toString(),
                value.getStocktake() == null ? null : value.getStocktake().getStocktakeNo(),
                rows.stream().map(row -> new AdjustmentItemResponse(row.getId().toString(),
                        row.getProduct().getId().toString(), row.getProduct().getSku(),
                        row.getProduct().getName(), row.getQuantityDelta().toString())).toList(),
                rejection == null ? null : rejection.actor(),
                rejection == null ? null : rejection.at().toInstant(ZoneOffset.UTC),
                rejection == null ? null : rejection.reason(),
                rejection == null ? null : rejection.recountId(),
                rejection == null ? null : rejection.recountNo(), value.getCancelReason());
    }

    private static BusinessException invalid() { return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid adjustment request."); }
    private static BusinessException notFound(String detail) { return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, detail); }
    private static BusinessException conflict(String detail) { return new BusinessException(ErrorCode.BUSINESS_CONFLICT, detail); }
    private static BusinessException denied(String detail) { return new BusinessException(ErrorCode.ACCESS_DENIED, detail); }

    private static String normalizeNumber(String value) {
        if (value == null) throw invalid();
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (normalized.isEmpty() || normalized.length() > 40 || !normalized.matches("[A-Z0-9._-]+")) throw invalid();
        return normalized;
    }
}
