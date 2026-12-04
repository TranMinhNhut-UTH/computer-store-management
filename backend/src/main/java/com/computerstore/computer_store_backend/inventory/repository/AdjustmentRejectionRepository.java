package com.computerstore.computer_store_backend.inventory.repository;

import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AdjustmentRejectionRepository {
    private final JdbcTemplate db;

    public AdjustmentRejectionRepository(JdbcTemplate db) {
        this.db = db;
    }

    public void insert(long adjustmentId, long actorId, LocalDateTime when, String reason, Long recountId) {
        db.update("""
                INSERT INTO inventory_adjustment_rejection
                  (adjustment_id, rejected_by, rejected_at, reason, recount_stocktake_id)
                VALUES (?, ?, ?, ?, ?)
                """, adjustmentId, actorId, when, reason, recountId);
    }

    public Optional<Rejection> find(long adjustmentId) {
        return db.query("""
                SELECT a.username, r.rejected_at, r.reason, s.id AS recount_id, s.stocktake_no
                FROM inventory_adjustment_rejection r
                JOIN app_user a ON a.id = r.rejected_by
                LEFT JOIN stocktake s ON s.id = r.recount_stocktake_id
                WHERE r.adjustment_id = ?
                """, (row, index) -> new Rejection(row.getString("username"),
                        row.getObject("rejected_at", LocalDateTime.class), row.getString("reason"),
                        row.getString("recount_id"), row.getString("stocktake_no")), adjustmentId)
                .stream().findFirst();
    }

    public record Rejection(String actor, LocalDateTime at, String reason, String recountId, String recountNo) {}
}
