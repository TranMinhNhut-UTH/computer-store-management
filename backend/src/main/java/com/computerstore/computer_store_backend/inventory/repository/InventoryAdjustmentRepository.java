package com.computerstore.computer_store_backend.inventory.repository;

import com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustment;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface InventoryAdjustmentRepository extends JpaRepository<InventoryAdjustment, Long> {
    boolean existsByAdjustmentNo(String adjustmentNo);
    boolean existsByStocktake_IdAndStatusNot(Long stocktakeId,
            com.computerstore.computer_store_backend.inventory.entity.InventoryAdjustmentStatus status);

    @EntityGraph(attributePaths = {"proposedBy", "approvedBy", "stocktake"})
    Page<InventoryAdjustment> findAllByOrderByProposedAtDescIdDesc(Pageable pageable);

    @EntityGraph(attributePaths = {"proposedBy", "approvedBy", "stocktake"})
    Optional<InventoryAdjustment> findWithDetailsById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from InventoryAdjustment a where a.id = :id")
    Optional<InventoryAdjustment> findByIdForUpdate(@Param("id") Long id);
}
