package com.computerstore.computer_store_backend.inventory.repository;

import com.computerstore.computer_store_backend.inventory.entity.StocktakeItem;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StocktakeItemRepository extends JpaRepository<StocktakeItem, Long> {
    @Query(value = """
            select item.id from stocktake_item item
            join stocktake document on document.id = item.stocktake_id
            where item.product_id = :productId
              and document.status = 'IN_PROGRESS'
              and (item.counted_at is null or item.counted_quantity <> item.system_quantity)
            for update
            """, nativeQuery = true)
    List<Long> findUnresolvedActiveStocktakeItemIdsForUpdate(@Param("productId") Long productId);
    List<StocktakeItem> findAllByStocktake_IdOrderByProduct_Id(Long stocktakeId);
    boolean existsByStocktake_IdAndProduct_Id(Long stocktakeId, Long productId);
}
