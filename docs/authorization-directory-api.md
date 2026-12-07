# Role & Permission read API — Final V1

Feature gate: `csm.staff-management.enabled=true` (default false). Cookie session hợp lệ. Không endpoints chỉnh grants/CRUD role/permission.

- `GET /api/v1/roles`: ADMIN AND ROLE_READ. JSON array `[{id,code,name,permissions:[code]}]`, sort role code và permission code; ID decimal string. Permissions là actual DB grants, không suy ra từ policy.
- `GET /api/v1/permissions`: ADMIN AND PERMISSION_READ. `{items:[{code,module,policyStatus,registered,grantedRoles:[]}],uncataloguedCodes:[]}`. 60 catalog entries, policy APPROVED/DENIED; `registered` và roles là runtime thực. Mã DB ngoài catalog báo riêng để phát hiện drift, không được cấp quyền tự động.

Anonymous 401; non-Admin hoặc thiếu permission 403 dù có permission giả trên role khác. POST/PUT/DELETE đều deny. Không trả user, credentials, password hash, session_version, session/token, grant editor hoặc capability mutation. UI `/authorization`: “Vai trò & phân quyền”, responsive matrix/Vietnamese labels, actual grants và policy được tách rõ.
