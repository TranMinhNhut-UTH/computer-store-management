package com.computerstore.computer_store_backend.purchasing.service;

import com.computerstore.computer_store_backend.catalog.entity.Product;
import com.computerstore.computer_store_backend.catalog.repository.ProductRepository;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActor;
import com.computerstore.computer_store_backend.identity.authorization.CurrentActorService;
import com.computerstore.computer_store_backend.identity.authorization.PermissionCode;
import com.computerstore.computer_store_backend.identity.authorization.PermissionPolicy;
import com.computerstore.computer_store_backend.identity.repository.AppUserRepository;
import com.computerstore.computer_store_backend.inventory.repository.InventoryRepository;
import com.computerstore.computer_store_backend.inventory.service.InventoryOperationsService;
import com.computerstore.computer_store_backend.partners.entity.Supplier;
import com.computerstore.computer_store_backend.partners.repository.SupplierRepository;
import com.computerstore.computer_store_backend.partners.service.SupplierService;
import com.computerstore.computer_store_backend.purchasing.dto.PurchaseRequests;
import com.computerstore.computer_store_backend.purchasing.dto.PurchaseResponses;
import com.computerstore.computer_store_backend.purchasing.entity.Purchase;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseItem;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseStatus;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseItemRepository;
import com.computerstore.computer_store_backend.purchasing.repository.PurchaseRepository;
import com.computerstore.computer_store_backend.shared.error.BusinessException;
import com.computerstore.computer_store_backend.shared.error.ErrorCode;
import com.computerstore.computer_store_backend.shared.pagination.ListPagination;
import com.computerstore.computer_store_backend.shared.time.UtcTimeProvider;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.computerstore.computer_store_backend.identity.authorization.PermissionCode.*;
import static com.computerstore.computer_store_backend.purchasing.entity.PurchaseStatus.*;

@Service
@Transactional(readOnly = true)
public class PurchaseService {
    private static final String UNSIGNED_DECIMAL = "0|[1-9][0-9]{0,18}";
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("9999999999999999999");
    private static final List<PermissionCode> ACTIONS = List.of(
            PURCHASE_CREATE, PURCHASE_UPDATE, PURCHASE_CONFIRM, PURCHASE_CANCEL);

    private final PurchaseRepository purchases;
    private final PurchaseItemRepository items;
    private final SupplierRepository suppliers;
    private final SupplierService supplierGuard;
    private final ProductRepository products;
    private final InventoryRepository inventories;
    private final InventoryOperationsService inventoryOperations;
    private final AppUserRepository users;
    private final PermissionPolicy permissions;
    private final CurrentActorService actors;
    private final UtcTimeProvider time;
    private final EntityManager entities;

    public PurchaseService(PurchaseRepository purchases, PurchaseItemRepository items, SupplierRepository suppliers,
            SupplierService supplierGuard, ProductRepository products, InventoryRepository inventories,
            InventoryOperationsService inventoryOperations, AppUserRepository users, PermissionPolicy permissions,
            CurrentActorService actors, UtcTimeProvider time, EntityManager entities) {
        this.purchases = purchases;
        this.items = items;
        this.suppliers = suppliers;
        this.supplierGuard = supplierGuard;
        this.products = products;
        this.inventories = inventories;
        this.inventoryOperations = inventoryOperations;
        this.users = users;
        this.permissions = permissions;
        this.actors = actors;
        this.time = time;
        this.entities = entities;
    }

    public PurchaseResponses.Page list(String status, LocalDateTime from, LocalDateTime to, int page, int size) {
        List<String> actions = permissions.availableActions(PURCHASE_READ, ACTIONS.toArray(PermissionCode[]::new));
        PurchaseStatus parsed = status(status);
        if (from != null && to != null && !from.isBefore(to)) throw invalid();
        var pagination = ListPagination.request(page, size, "createdAt", PurchaseService::invalid);
        var result = purchases.search(parsed, from, to, pagination);
        return new PurchaseResponses.Page(result.getContent().stream().map(PurchaseService::summary).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages(), actions);
    }

    public PurchaseResponses.Detail detail(String id) {
        permissions.requirePermission(PURCHASE_READ.code());
        long purchaseId = id(id);
        var purchase = purchases.findById(purchaseId).orElseThrow(PurchaseService::notFound);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail create(PurchaseRequests.Create input) {
        permissions.requirePermission(PURCHASE_CREATE.code());
        if (input == null) throw invalid();
        long supplierId = id(input.supplierId());
        String notes = text(input.notes(), 1000);
        supplierGuard.requireActiveForPurchase(supplierId, null);
        Supplier supplier = suppliers.findById(supplierId).orElseThrow(PurchaseService::notFound);
        CurrentActor actor = actors.requireActor();
        var now = time.now();
        Purchase purchase = BeanUtils.instantiateClass(Purchase.class);
        purchase.setDocumentNo("PUR-" + UUID.randomUUID().toString().replace("-", "").toUpperCase(java.util.Locale.ROOT));
        purchase.setSupplier(supplier);
        purchase.setStatus(DRAFT);
        purchase.setCreatedBy(users.getReferenceById(actor.userId()));
        purchase.setNotes(notes);
        purchase.setTotalAmount(BigDecimal.ZERO);
        purchase.setCreatedAt(now);
        purchase.setUpdatedAt(now);
        Purchase saved = purchases.saveAndFlush(purchase);
        return detail(saved, List.of());
    }

    @Transactional
    public PurchaseResponses.Detail update(String id, PurchaseRequests.Update input) {
        permissions.requirePermission(PURCHASE_UPDATE.code());
        if (input == null) throw invalid();
        long purchaseId = id(id);
        long newSupplierId = id(input.supplierId());
        String notes = text(input.notes(), 1000);

        Purchase observed = purchases.findById(purchaseId).orElseThrow(PurchaseService::notFound);
        long previousSupplierId = observed.getSupplier().getId();
        supplierGuard.requireActiveForPurchase(newSupplierId, previousSupplierId);

        Purchase purchase = locked(purchaseId);
        if (purchase.getSupplier().getId() != previousSupplierId) {
            throw conflict("The purchase supplier changed concurrently. Reload and retry.");
        }
        requireDraft(purchase);
        Supplier supplier = suppliers.findById(newSupplierId).orElseThrow(PurchaseService::notFound);
        purchase.setSupplier(supplier);
        purchase.setNotes(notes);
        purchase.setUpdatedAt(time.now());
        purchases.saveAndFlush(purchase);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail addItem(String id, PurchaseRequests.Item input) {
        permissions.requirePermission(PURCHASE_UPDATE.code());
        long purchaseId = id(id);
        var values = itemValues(input);
        Purchase purchase = locked(purchaseId);
        requireDraft(purchase);
        Product product = activeProduct(values.productId());
        if (items.existsByPurchase_IdAndProduct_Id(purchaseId, product.getId())) {
            throw conflict("A product can appear only once on a purchase.");
        }
        PurchaseItem item = newItem(purchase, product, values);
        items.saveAndFlush(item);
        refreshTotal(purchase);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail updateItem(String id, String itemId, PurchaseRequests.Item input) {
        permissions.requirePermission(PURCHASE_UPDATE.code());
        long purchaseId = id(id);
        long lineId = id(itemId);
        var values = itemValues(input);
        Purchase purchase = locked(purchaseId);
        requireDraft(purchase);
        PurchaseItem item = items.findByIdAndPurchase_Id(lineId, purchaseId).orElseThrow(PurchaseService::notFound);
        Product product = activeProduct(values.productId());
        if (!product.getId().equals(item.getProduct().getId())
                && items.existsByPurchase_IdAndProduct_Id(purchaseId, product.getId())) {
            throw conflict("A product can appear only once on a purchase.");
        }
        applyItem(item, product, values);
        items.saveAndFlush(item);
        refreshTotal(purchase);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail deleteItem(String id, String itemId) {
        permissions.requirePermission(PURCHASE_UPDATE.code());
        long purchaseId = id(id);
        long lineId = id(itemId);
        Purchase purchase = locked(purchaseId);
        requireDraft(purchase);
        PurchaseItem item = items.findByIdAndPurchase_Id(lineId, purchaseId).orElseThrow(PurchaseService::notFound);
        items.delete(item);
        items.flush();
        refreshTotal(purchase);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail cancel(String id, PurchaseRequests.Cancel input) {
        permissions.requirePermission(PURCHASE_CANCEL.code());
        if (input == null) throw invalid();
        String reason = text(input.reason(), 500);
        if (reason == null || reason.isBlank()) throw invalid();
        long purchaseId = id(id);
        Purchase purchase = locked(purchaseId);
        requireDraft(purchase);
        CurrentActor actor = actors.requireActor();
        LocalDateTime now = time.now();
        purchase.setStatus(CANCELLED);
        purchase.setCancelledAt(now);
        purchase.setCancelledBy(users.getReferenceById(actor.userId()));
        purchase.setCancelReason(reason);
        purchase.setUpdatedAt(now);
        purchases.saveAndFlush(purchase);
        return detail(purchase, items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId));
    }

    @Transactional
    public PurchaseResponses.Detail confirm(String id) {
        permissions.requirePermission(PURCHASE_CONFIRM.code());
        long purchaseId = id(id);

        Purchase observed = purchases.findById(purchaseId).orElseThrow(PurchaseService::notFound);
        long supplierId = observed.getSupplier().getId();
        supplierGuard.requireActiveForPurchase(supplierId, null);

        Purchase purchase = locked(purchaseId);
        if (purchase.getSupplier().getId() != supplierId) {
            throw conflict("The purchase supplier changed concurrently. Reload and retry.");
        }
        requireDraft(purchase);
        List<Long> productIds = items.findProductIdsByPurchaseId(purchaseId).stream().distinct().sorted().toList();
        if (productIds.isEmpty()) throw conflict("A purchase needs at least one item before confirmation.");
        for (Long productId : productIds) {
            Product product = lockedProduct(productId);
            if (!Boolean.TRUE.equals(product.getActive())) throw conflict("An inactive product cannot be received.");
            if (!inventories.existsByProductId(productId)) {
                throw conflict("The inventory row is missing for a purchase product.");
            }
        }
        List<PurchaseItem> sourceItems = items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchaseId);
        CurrentActor actor = actors.requireActor();
        LocalDateTime now = time.now();
        for (PurchaseItem item : sourceItems) inventoryOperations.applyPurchaseIn(item, actor, now);
        purchase.setStatus(CONFIRMED);
        purchase.setConfirmedBy(users.getReferenceById(actor.userId()));
        purchase.setConfirmedAt(now);
        purchase.setUpdatedAt(now);
        purchases.saveAndFlush(purchase);
        return detail(purchase, sourceItems);
    }

    private Purchase locked(long id) {
        entities.detach(entities.getReference(Purchase.class, id));
        return purchases.findByIdForUpdate(id).orElseThrow(PurchaseService::notFound);
    }

    private Product lockedProduct(long id) {
        entities.detach(entities.getReference(Product.class, id));
        return products.findForUpdate(id).orElseThrow(PurchaseService::notFound);
    }

    private Product activeProduct(long id) {
        Product product = lockedProduct(id);
        if (!Boolean.TRUE.equals(product.getActive())) throw conflict("An inactive product cannot be selected.");
        if (!inventories.existsByProductId(id)) throw conflict("The inventory row is missing for this product.");
        return product;
    }

    private void refreshTotal(Purchase purchase) {
        BigDecimal total = items.findAllByPurchase_IdOrderByProduct_IdAscIdAsc(purchase.getId()).stream()
                .map(PurchaseItem::getLineTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        amount(total.toPlainString());
        purchase.setTotalAmount(total);
        purchase.setUpdatedAt(time.now());
        purchases.saveAndFlush(purchase);
    }

    private PurchaseItem newItem(Purchase purchase, Product product, ItemValues values) {
        PurchaseItem item = BeanUtils.instantiateClass(PurchaseItem.class);
        item.setPurchase(purchase);
        applyItem(item, product, values);
        return item;
    }

    private void applyItem(PurchaseItem item, Product product, ItemValues values) {
        LocalDateTime now = time.now();
        BigDecimal lineTotal = BigDecimal.valueOf(values.quantity()).multiply(values.unitCost());
        amount(lineTotal.toPlainString());
        item.setProduct(product);
        item.setProductNameSnapshot(product.getName());
        item.setSkuSnapshot(product.getSku());
        item.setQuantity(values.quantity());
        item.setUnitCost(values.unitCost());
        item.setLineTotal(lineTotal);
        if (item.getCreatedAt() == null) item.setCreatedAt(now);
        item.setUpdatedAt(now);
    }

    private PurchaseResponses.Detail detail(Purchase purchase, List<PurchaseItem> purchaseItems) {
        List<String> available = permissions.availableActions(PURCHASE_READ, ACTIONS.toArray(PermissionCode[]::new));
        List<String> actions = purchase.getStatus() == DRAFT ? available : List.of();
        return new PurchaseResponses.Detail(purchase.getId().toString(), purchase.getDocumentNo(),
                purchase.getStatus().name(), purchase.getSupplier().getId().toString(), purchase.getSupplier().getName(),
                purchase.getNotes(), purchaseItems.stream().map(PurchaseService::itemResponse).toList(),
                purchase.getTotalAmount().toPlainString(), purchase.getCreatedBy().getUsername(),
                purchase.getConfirmedBy() == null ? null : purchase.getConfirmedBy().getUsername(),
                purchase.getCancelledBy() == null ? null : purchase.getCancelledBy().getUsername(),
                instant(purchase.getConfirmedAt()), instant(purchase.getCancelledAt()),
                instant(purchase.getCreatedAt()), instant(purchase.getUpdatedAt()), actions);
    }

    private static PurchaseResponses.Summary summary(Purchase purchase) {
        return new PurchaseResponses.Summary(purchase.getId().toString(), purchase.getDocumentNo(),
                purchase.getStatus().name(), purchase.getSupplier().getId().toString(), purchase.getSupplier().getName(),
                purchase.getTotalAmount().toPlainString(), purchase.getCreatedBy().getUsername(),
                instant(purchase.getCreatedAt()), instant(purchase.getUpdatedAt()));
    }

    private static PurchaseResponses.Item itemResponse(PurchaseItem item) {
        return new PurchaseResponses.Item(item.getId().toString(), item.getProduct().getId().toString(),
                item.getSkuSnapshot(), item.getProductNameSnapshot(), item.getQuantity().toString(),
                item.getUnitCost().toPlainString(), item.getLineTotal().toPlainString());
    }

    private static ItemValues itemValues(PurchaseRequests.Item input) {
        if (input == null) throw invalid();
        long productId = id(input.productId());
        long quantity = positiveLong(input.quantity());
        BigDecimal unitCost = amount(input.unitCost());
        return new ItemValues(productId, quantity, unitCost);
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

    private static String text(String value, int limit) {
        if (value == null) return null;
        String trimmed = value.strip();
        if (!StandardCharsets.UTF_8.newEncoder().canEncode(trimmed)
                || trimmed.codePointCount(0, trimmed.length()) > limit) throw invalid();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static PurchaseStatus status(String value) {
        if (value == null || value.isBlank()) return null;
        try { return PurchaseStatus.valueOf(value); }
        catch (IllegalArgumentException ignored) { throw invalid(); }
    }

    private static void requireDraft(Purchase purchase) {
        if (purchase.getStatus() != DRAFT) throw conflict("Only a DRAFT purchase can be changed or confirmed.");
    }

    private static java.time.Instant instant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static BusinessException invalid() {
        return new BusinessException(ErrorCode.VALIDATION_ERROR, "Invalid purchase request.");
    }

    private static BusinessException notFound() {
        return new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "The purchase resource was not found.");
    }

    private static BusinessException conflict(String detail) {
        return new BusinessException(ErrorCode.BUSINESS_CONFLICT, detail);
    }

    private record ItemValues(long productId, long quantity, BigDecimal unitCost) { }
}
