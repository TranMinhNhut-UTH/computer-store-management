# V19 — Final runtime permission reconciliation

> V19 stage reference được giữ để truy vết. **Final V1 hiện hành cần V20 (57/81)** trước startup/UAT; dùng [matrix Final V1](authorization-permission-matrix.md) và [sequential rollout](final-v1-authorization-rollout.md). Không dùng hướng dẫn startup sau V19 bên dưới để bỏ qua V20.

APPROVED bởi người dùng 07/12/2026; policy mapping, không phải bằng chứng deployment. Source V1–V18 giữ nguyên. Không đổi PermissionCode, PermissionPolicy, controllers, API contract hay business scope; codes này đã ELIGIBLE và endpoints đã enforce permission. Không sửa workflow TV2.

| Permission | ADMIN | MANAGER | SALES_STAFF | WAREHOUSE_STAFF |
| --- | --- | --- | --- | --- |
| INVENTORY_READ | Y | Y | Y | Y |
| INVENTORY_LEDGER_READ | N | Y | N | Y |
| PURCHASE_READ | N | Y | N | Y |
| PURCHASE_CREATE / UPDATE / CONFIRM / CANCEL | N | N | N | Y |
| SALE_CREATE / UPDATE / CONFIRM | N | N | Y | N |
| RETURN_READ | N | Y | Y | N |

**11 codes / 17 pairs**, metadata `name=code`, `description=NULL`. Checksum V19 **-1747038565**. Frozen payload: `operations/runtime/v1/V19__reconcile_foundational_permissions.java`; runtime manifest `backend/src/main/resources/operations/runtime/v1/approved-grants.tsv`.

## Kết quả đối chiếu source

- V1 seed 4 roles; V2–V11 cấp Catalog/Partners/Staff; V12 schema session; V13–V15 Adjustment/Stocktake/Payment/Revenue; V16–V18 Sales/Return write policy và SALE_READ. Không migration nào trong V1–V18 đăng ký/cấp 17 foundational pairs trên.
- Seed cũ yêu cầu 15/17. Hai cặp ngoài seed subset: ADMIN và SALES_STAFF INVENTORY_READ. Chúng cũng thuộc approval, không phải ADMIN wildcard.
- Full policy từ grants lịch sử đã duyệt + V19: **53 canonical permission rows / 76 exact role-permission pairs**. `required-grants.tsv` giờ kiểm toàn bộ 76, bao gồm Employee update/lock/unlock, Category/Product/Supplier mutations, Customer update, Return cancel, Adjustment reject/cancel và Manager Payment; không chỉ đủ cho happy-path seed.
- Demo/CI trước đây cấp 17 cặp bằng reference fixtures; nay chạy V19 thật. Reference chỉ còn Catalog/Staff đã duyệt; không giả V2–V11 history. Demo/CI history thật V1/V12–V19 (9 rows), khác development V1–V19 (19 rows).
- Reports aggregate vẫn MANAGER + 4 Catalog/Partner read grants; revenue cần hai revenue/sales report grants. Product stock lookup và UI dùng INVENTORY_READ; ledger dùng INVENTORY_LEDGER_READ. Không cấp thêm REPORT_INVENTORY_READ/REPORT_LOW_STOCK_READ chỉ vì có trong catalog: API hiện tại không dùng hai code này. Năm PROVISIONAL_DENY codes tiếp tục không grant.
- UiCapabilities lọc actual grants và gates; Sales own-order, Manager cross-order, Return confirm Manager-only giữ nguyên. Warehouse RETURN_READ deny.

Chưa đọc development trong task này. Con số thiếu 15 do operator báo; 17 là manifest mục tiêu, không phải tuyên bố đã truy vấn live DB. Nếu target có grant/code ngoài manifest hoặc thiếu grant lịch sử khác, runner **dừng**, không tự xóa/cấp ngoài policy.

## Rollout Windows — một workspace, credentials nhập một lần

Yêu cầu JDK 21, Maven Wrapper, MySQL **8.0.46 native tools** (để restore rehearsal), source đã commit. Stop backend/demo và đóng các kết nối Workbench/client tới development. Giữ writers dừng trong toàn bộ lệnh. Không chạy seed song song.

Chạy tại repository root:

```powershell
# Read-only source DB + fresh backup + restore vào MySQL mới TCP-disabled; CHƯA migrate source
.\scripts\operations\rollout-v19.ps1 -WritesStopped
# Rollout rõ ràng: preflight/backup/restore, sau đó đúng MỘT lần V19
.\scripts\operations\rollout-v19.ps1 -WritesStopped -Apply
```

Có thể chạy trực tiếp lệnh `-Apply` sau khi stop writers; nó luôn làm đầy đủ preflight và backup/restore trước. Nếu cần đổi tools, thêm `-MysqlHome 'D:\Tools\mysql-8.0.46'`. Không có approval prompt lần hai; `-Apply` là explicit opt-in của operator. MySQL operator cần quyền đọc/backup/DML và global `PROCESS` để xác minh writers khác (không tự cấp quyền). Nhập MySQL username + secure password; không ghi password ra file/arguments. Không bật transcript.

Script build runner với focused unit test, không chạy full suite. Kiểm source revision/tracked cleanliness, exact URL `jdbc:mysql://127.0.0.1:3306/computer_store_dev`, actual schema/port/MySQL, đúng **V1–V18 SUCCESS/checksums và V19 chưa applied**, canonical metadata/approved prior grants, không có DB client khác/enabled event. Missing/conflicting state dừng trước migration.

Tạo backup mới `computer_store_dev_pre_v19_<timestamp_uuid>` trong `%USERPROFILE%\CSM-Backups`; kiểm target/USE/completion markers, nonempty và SHA-256. Tái sử dụng fingerprint/hash helpers của development seed và native restore verifier từ preflight V13–V18: khôi phục dump vào **datadir mới/named pipe mới, TCP tắt**, xác minh MySQL 8.0.46 và toàn bộ table fingerprints/history/accounts. Không restore lên source. Dừng riêng process restore sở hữu; giữ private backup/evidence ngoài Git.

Trước migrate, xác minh source Git + live rows/schema vẫn không đổi và SHA backup khớp. Runner Java chỉ nhận:

```text
--apply-approved-runtime-permissions --confirm-target=computer_store_dev
```

V19 chỉ DML trong caller/Flyway transaction. Khóa rows theo ID; kiểm role/metadata/mapping xung đột trước ghi; compatible rows giữ ID/audit; chỉ insert phần còn thiếu. Partial registration/grants rollback khi lỗi; lặp payload trong transaction không tạo trùng, Flyway lần hai no-op. **Operator runner vẫn từ chối DB đã V19**, không tự retry.

Read-back bắt buộc: history19 SUCCESS/checksum -1747038565; đúng 11 codes/17 targeted pairs và full53/76; toàn bộ rows cũ/password hashes/user roles/audit/schema SAME, business tables không đổi. Báo cáo sanitized `rollout-result.txt` cạnh backup, không in password/hash/row values. FAIL ở bất kỳ bước nào: dừng, giữ writers tắt, xem actual history/schema/grants; không retry/repair/baseline/restore tự động. Nếu DML commit nhưng ghi history/read-back lỗi, cần xử lý có phê duyệt riêng.

## Sau khi rollout PASS

```powershell
.\scripts\dev\start-backend.ps1 -Build
.\scripts\dev\start-frontend.ps1 -Install
# Terminal khác, chỉ khi muốn tạo dataset:
.\scripts\seed\seed-uat.ps1 -Apply
```

Startup vẫn Flyway=false/Hibernate=validate, 4 local gates chỉ trong process. Seed tạo backup **post-V19** riêng trước mutations; state backup V18 không tự được coi là post-V19. Giữ manifest cũ nếu có, dừng đối chiếu thay vì xóa để seed lại. Tài khoản/password cũ không thay đổi bởi rollout.

## Focused evidence 07/12/2026

84 backend cases (70 PermissionPolicy, 3 PurchaseSecurity, 6 ReportsSecurity, 3 V19 runner/manifest, 1 real-MySQL V19/role integration, 1 native isolated restore) PASS qua các lệnh targeted. Restore fixture ban đầu thiếu UTC session cho TIMESTAMP history; đã dùng cùng UTC convention và chạy lại PASS, không giảm assertions. 12 seed/offline tests PASS; PowerShell parse, operation/demo/CI compile, checksum/76-grant consistency và diff check PASS. Không chạy full regression/frontend suite vì frontend/business workflow không đổi.

Default target JAR đang bị process hiện hữu giữ: không dừng process đó; Maven package đã PASS bằng temporary POM/output riêng, có tests và Spring Boot repackage. Demo/CI bootstrap compile với artifact mới PASS. Không chạy lại toàn bộ seed acceptance chỉ để đổi history: reuse API dataset evidence trước đó, còn V19 migration/security/restore có kiểm chứng mới. CI thực tế chưa được theo dõi; không claim PASS trước run.

Không kết nối server development trong task. Restore IT dùng schema cùng tên `computer_store_dev` **chỉ trên MySQL named-pipe/datadir mới, TCP-disabled**; đó không phải server development 127.0.0.1:3306.
