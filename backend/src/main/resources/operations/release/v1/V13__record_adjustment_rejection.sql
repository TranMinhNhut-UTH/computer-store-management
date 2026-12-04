CREATE TABLE inventory_adjustment_rejection (
    adjustment_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    rejected_by BIGINT UNSIGNED NOT NULL,
    rejected_at DATETIME(6) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    recount_stocktake_id BIGINT UNSIGNED NULL,
    CONSTRAINT uq_adjustment_rejection_recount UNIQUE (recount_stocktake_id),
    CONSTRAINT fk_adjustment_rejection_adjustment FOREIGN KEY (adjustment_id) REFERENCES inventory_adjustment(id) ON DELETE RESTRICT,
    CONSTRAINT fk_adjustment_rejection_actor FOREIGN KEY (rejected_by) REFERENCES app_user(id) ON DELETE RESTRICT,
    CONSTRAINT fk_adjustment_rejection_recount FOREIGN KEY (recount_stocktake_id) REFERENCES stocktake(id) ON DELETE RESTRICT,
    CONSTRAINT ck_adjustment_rejection_reason CHECK (CHAR_LENGTH(TRIM(reason)) > 0)
) ENGINE=InnoDB;
