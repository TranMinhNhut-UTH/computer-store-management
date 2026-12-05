-- SALE_READ is shared by the Sales own-order and Manager cross-order read scopes.
SELECT CASE WHEN
    (SELECT COUNT(*) FROM app_role WHERE code IN ('MANAGER','SALES_STAFF')) = 2
    AND NOT EXISTS (
        SELECT 1 FROM permission
        WHERE code='SALE_READ'
          AND (CAST(name AS BINARY) <> CAST(code AS BINARY) OR description IS NOT NULL)
    )
    AND NOT EXISTS (
        SELECT 1 FROM role_permission rp
        JOIN permission p ON p.id=rp.permission_id
        JOIN app_role r ON r.id=rp.role_id
        WHERE p.code='SALE_READ' AND r.code NOT IN ('MANAGER','SALES_STAFF')
    )
THEN 1 ELSE (SELECT 0 UNION ALL SELECT 1) END;

INSERT INTO permission (code, name, description, created_at, updated_at)
SELECT 'SALE_READ', 'SALE_READ', NULL, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6)
WHERE NOT EXISTS (SELECT 1 FROM permission WHERE code='SALE_READ');

INSERT INTO role_permission (role_id, permission_id, created_at)
SELECT r.id, p.id, UTC_TIMESTAMP(6)
FROM app_role r
CROSS JOIN permission p
WHERE r.code IN ('MANAGER','SALES_STAFF')
  AND p.code='SALE_READ'
  AND CAST(p.name AS BINARY)=CAST(p.code AS BINARY)
  AND p.description IS NULL
  AND NOT EXISTS (
      SELECT 1 FROM role_permission rp
      WHERE rp.role_id=r.id AND rp.permission_id=p.id
  );
