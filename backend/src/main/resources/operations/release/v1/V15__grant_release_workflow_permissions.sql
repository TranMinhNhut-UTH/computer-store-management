-- Frozen TV1 V1 grants. Scalar lookups enforce required roles and canonical metadata.
INSERT INTO role_permission (role_id, permission_id, created_at) VALUES
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'PAYMENT_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'REPORT_REVENUE_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'REPORT_SALES_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'STOCKTAKE_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_APPROVE' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'MANAGER'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_REJECT' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'SALES_STAFF'), (SELECT id FROM permission WHERE code = 'PAYMENT_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'SALES_STAFF'), (SELECT id FROM permission WHERE code = 'PAYMENT_CREATE' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'STOCKTAKE_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'STOCKTAKE_START' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'STOCKTAKE_COUNT' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_READ' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_PROPOSE' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6)),
    ((SELECT id FROM app_role WHERE code = 'WAREHOUSE_STAFF'), (SELECT id FROM permission WHERE code = 'ADJUSTMENT_CANCEL' AND CAST(name AS BINARY) = CAST(code AS BINARY) AND description IS NULL), UTC_TIMESTAMP(6));
