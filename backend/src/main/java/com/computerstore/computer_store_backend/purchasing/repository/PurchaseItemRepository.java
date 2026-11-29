package com.computerstore.computer_store_backend.purchasing.repository;

import com.computerstore.computer_store_backend.purchasing.entity.PurchaseItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface PurchaseItemRepository extends JpaRepository<PurchaseItem, Long> {
    List<PurchaseItem> findAllByPurchase_IdOrderByIdAsc(Long purchaseId);

    List<PurchaseItem> findAllByPurchase_IdOrderByProduct_IdAscIdAsc(Long purchaseId);

    Optional<PurchaseItem> findByIdAndPurchase_Id(Long id, Long purchaseId);

    boolean existsByPurchase_IdAndProduct_Id(Long purchaseId, Long productId);

    @Query("select pi.product.id from PurchaseItem pi where pi.purchase.id = :purchaseId order by pi.product.id asc")
    List<Long> findProductIdsByPurchaseId(@Param("purchaseId") long purchaseId);
}
