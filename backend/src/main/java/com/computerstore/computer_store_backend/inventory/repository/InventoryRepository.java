package com.computerstore.computer_store_backend.inventory.repository;

import com.computerstore.computer_store_backend.inventory.entity.Inventory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface InventoryRepository extends JpaRepository<Inventory, Long> {

    String BALANCE_FILTER = " where p.active = true"
            + " and (:pattern is null or lower(p.sku) like :pattern escape '!' or lower(p.name) like :pattern escape '!')"
            + " and (:low = false or i.quantityOnHand <= p.minStockLevel)"
            + " and (:out = false or i.quantityOnHand = 0)";

    @Query(value = "select i from Inventory i join fetch i.product p" + BALANCE_FILTER,
            countQuery = "select count(i) from Inventory i join i.product p" + BALANCE_FILTER)
    Page<Inventory> findActiveBalances(@Param("pattern") String pattern,
            @Param("low") boolean low, @Param("out") boolean out, Pageable pageable);

    /** FND-009 §3 — khóa 1 dòng inventory trước khi đọc/ghi quantity_on_hand. */
    @Query(value = "select * from inventory where product_id = :productId for update", nativeQuery = true)
    Optional<Inventory> findByProductIdForUpdate(@Param("productId") Long productId);

    /**
     * FND-009 §4 — Phương án A (PENDING, chưa chốt chính thức).
     * Khóa nhiều dòng theo product_id tăng dần trong 1 câu lệnh, dùng cho applySaleOut
     * nhiều SKU. KHÔNG dùng method này cho đến khi nhóm xác nhận chọn phương án A
     * (xem inventory-transaction-locking.md §4) thay vì phương án B (lặp tuần tự).
     */
    @Query(value = "select * from inventory where product_id in :productIds order by product_id asc for update",
            nativeQuery = true)
    List<Inventory> findAllByProductIdInForUpdate(@Param("productIds") List<Long> productIds);

    /** Hỗ trợ test DEP-001: mỗi Product phải có đúng 1 dòng Inventory. */
    boolean existsByProductId(Long productId);
}