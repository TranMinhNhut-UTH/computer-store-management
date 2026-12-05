package com.computerstore.computer_store_backend.sales.repository;

import com.computerstore.computer_store_backend.sales.entity.SalesOrder;
import com.computerstore.computer_store_backend.sales.entity.SalesOrderStatus;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {
    @Query(value = "select * from sales_order where id = :id for update", nativeQuery = true)
    Optional<SalesOrder> findByIdForUpdate(@Param("id") long id);

    @Query(value = "select o from SalesOrder o left join fetch o.customer join fetch o.createdBy "
            + "where o.createdBy.id = :actorId and (:status is null or o.status = :status) "
            + "and (:from is null or o.createdAt >= :from) and (:to is null or o.createdAt < :to)",
            countQuery = "select count(o) from SalesOrder o "
                    + "where o.createdBy.id = :actorId and (:status is null or o.status = :status) "
                    + "and (:from is null or o.createdAt >= :from) and (:to is null or o.createdAt < :to)")
    Page<SalesOrder> searchOwn(@Param("actorId") long actorId, @Param("status") SalesOrderStatus status,
            @Param("from") LocalDateTime from, @Param("to") LocalDateTime to, Pageable pageable);

    @Query(value = "select o from SalesOrder o left join fetch o.customer join fetch o.createdBy "
            + "where (:status is null or o.status = :status) "
            + "and (:from is null or o.createdAt >= :from) and (:to is null or o.createdAt < :to)",
            countQuery = "select count(o) from SalesOrder o "
                    + "where (:status is null or o.status = :status) "
                    + "and (:from is null or o.createdAt >= :from) and (:to is null or o.createdAt < :to)")
    Page<SalesOrder> searchAll(@Param("status") SalesOrderStatus status, @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to, Pageable pageable);
}
