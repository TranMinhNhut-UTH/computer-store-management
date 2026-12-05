package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.SalesReturn;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesReturnRepository extends JpaRepository<SalesReturn, Long> {
    @Query(value = "select * from sales_return where id = :id for update", nativeQuery = true)
    Optional<SalesReturn> findByIdForUpdate(@Param("id") long id);

    List<SalesReturn> findAllByOrder_IdOrderByCreatedAtDescIdDesc(long orderId);

    List<SalesReturn> findAllByOrder_IdAndStatusOrderById(long orderId,
            com.computerstore.computer_store_backend.sales.entity.SalesReturnStatus status);
}
