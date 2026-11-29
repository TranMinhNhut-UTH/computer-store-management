package com.computerstore.computer_store_backend.purchasing.repository;

import com.computerstore.computer_store_backend.purchasing.entity.Purchase;
import com.computerstore.computer_store_backend.purchasing.entity.PurchaseStatus;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;

public interface PurchaseRepository extends JpaRepository<Purchase, Long> {
    Optional<Purchase> findByDocumentNo(String documentNo);
    List<Purchase> findAllByStatusOrderByCreatedAtDesc(PurchaseStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Purchase p where p.id = :id")
    Optional<Purchase> findByIdForUpdate(@Param("id") long id);

    @EntityGraph(attributePaths = {"supplier", "createdBy"})
    @Query(value = """
            select p from Purchase p
            where (:status is null or p.status = :status)
              and (:from is null or p.createdAt >= :from)
              and (:to is null or p.createdAt < :to)
            """,
            countQuery = """
            select count(p) from Purchase p
            where (:status is null or p.status = :status)
              and (:from is null or p.createdAt >= :from)
              and (:to is null or p.createdAt < :to)
            """)
    Page<Purchase> search(@Param("status") PurchaseStatus status, @Param("from") LocalDateTime from,
            @Param("to") LocalDateTime to, Pageable pageable);
}
