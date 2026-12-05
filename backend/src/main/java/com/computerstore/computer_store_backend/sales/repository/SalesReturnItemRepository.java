package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.SalesReturnItem;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesReturnItemRepository extends JpaRepository<SalesReturnItem, Long> {
    List<SalesReturnItem> findAllBySalesReturn_IdOrderBySalesOrderItem_Product_IdAscSalesOrderItem_IdAsc(long returnId);

    Optional<SalesReturnItem> findByIdAndSalesReturn_Id(long id, long returnId);

    boolean existsBySalesReturn_IdAndSalesOrderItem_Id(long returnId, long orderItemId);

    @Query("""
            select coalesce(sum(i.quantity), 0) from SalesReturnItem i
            where i.salesOrderItem.id = :orderItemId
              and i.salesReturn.status in (
                com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus.DRAFT,
                com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus.CONFIRMED)
              and (:excludeReturnId is null or i.salesReturn.id <> :excludeReturnId)
            """)
    Long sumReservedQuantity(@Param("orderItemId") long orderItemId,
            @Param("excludeReturnId") Long excludeReturnId);

    @Query("""
            select coalesce(sum(i.quantity), 0) from SalesReturnItem i
            where i.salesOrderItem.id = :orderItemId
              and i.salesReturn.status = com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus.CONFIRMED
            """)
    Long sumConfirmedQuantity(@Param("orderItemId") long orderItemId);
}
