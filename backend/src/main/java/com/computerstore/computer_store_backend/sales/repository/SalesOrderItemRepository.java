package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.SalesOrderItem;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SalesOrderItemRepository extends JpaRepository<SalesOrderItem, Long> {
    boolean existsByOrder_IdAndProduct_Id(long orderId, long productId);
    Optional<SalesOrderItem> findByIdAndOrder_Id(long id, long orderId);
    List<SalesOrderItem> findAllByOrder_IdOrderByProduct_IdAscIdAsc(long orderId);
}
