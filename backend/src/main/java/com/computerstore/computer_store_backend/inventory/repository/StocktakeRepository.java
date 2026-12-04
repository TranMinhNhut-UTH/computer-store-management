package com.computerstore.computer_store_backend.inventory.repository;

import com.computerstore.computer_store_backend.inventory.entity.Stocktake;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface StocktakeRepository extends JpaRepository<Stocktake, Long> {
    boolean existsByStocktakeNo(String stocktakeNo);

    @EntityGraph(attributePaths = "performedBy")
    Page<Stocktake> findAllByOrderByStartedAtDescIdDesc(Pageable pageable);

    @EntityGraph(attributePaths = "performedBy")
    Optional<Stocktake> findWithActorById(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Stocktake s where s.id = :id")
    Optional<Stocktake> findByIdForUpdate(@Param("id") Long id);
}
