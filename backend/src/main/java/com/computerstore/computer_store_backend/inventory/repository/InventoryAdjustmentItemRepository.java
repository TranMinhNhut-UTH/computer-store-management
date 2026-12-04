package com.computerstore.computer_store_backend.inventory.repository;

import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentItem;
import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentStatus;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryAdjustmentItemRepository extends JpaRepository<InventoryAdjustmentItem, Long> {

    boolean existsByProductIdAndAdjustment_Status(Long productId, InventoryAdjustmentStatus status);

    @Query("select i from InventoryAdjustmentItem i join fetch i.product p join fetch p.category " +
            "where i.adjustment.id = :adjustmentId order by i.product.id")
    List<InventoryAdjustmentItem> findAllByAdjustmentIdOrderByProductId(@Param("adjustmentId") Long adjustmentId);
}
