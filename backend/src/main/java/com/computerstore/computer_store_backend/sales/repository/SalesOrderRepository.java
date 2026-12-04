package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {
    @Query(value = "select * from sales_order where id = :id for update", nativeQuery = true)
    Optional<SalesOrder> findByIdForUpdate(@Param("id") long id);
}
