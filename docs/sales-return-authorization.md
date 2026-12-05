# Sales / Return authorization — APPROVED V1

## Quyết định 05/12/2026

TV1 và TV2 đã thống nhất policy sau theo xác nhận của chủ dự án. Thay thế các giả định D10/D12 own-only cho MANAGER, D05 actor SALE_COMPLETE và D06/D09 giữ REFUND_CREATE ở H **trong phạm vi Sales/Payment/Return/Refund dưới đây**. Các quyết định module khác và các quyền đọc khác giữ nguyên. Đây là quyết định nghiệp vụ; không phải bằng chứng grants đã được rollout trên môi trường đích.

| Permission | ADMIN | MANAGER | SALES_STAFF | WAREHOUSE_STAFF |
|---|---|---|---|---|
| SALE_COMPLETE | N | Y | Y | N |
| SALE_CANCEL | N | Y | Y | N |
| PAYMENT_READ | N | Y | Y | N |
| PAYMENT_CREATE | N | Y | Y | N |
| RETURN_CREATE | N | Y | Y | N |
| RETURN_UPDATE | N | Y | Y | N |
| RETURN_CONFIRM | N | Y | N | N |
| RETURN_CANCEL | N | Y | Y | N |
| REFUND_CREATE | N | Y | Y | N |

- SALES_STAFF chỉ xử lý đơn tự lập; Return cần sở hữu **cả order và return**. MANAGER được đọc/thu tiền/xử lý chéo chứng từ với permission tương ứng, được confirm Return do chính mình lập. Ghi actor/thời điểm trên chứng từ, refund và movement; không giả mạo creator khi Manager thao tác thay.
- Complete: CONFIRMED và bàn giao thực tế. Không bắt buộc đã thanh toán đủ; COMPLETED vẫn có thể còn công nợ.
- Return: COMPLETED, đã thanh toán đủ, trong hạn P07 hiện hành. Chỉ MANAGER confirm. Không áp dụng rule cấm tự duyệt của Adjustment sang Return.
- Refund chỉ nội bộ Cancel/Return, không có API độc lập. Refund dương: transition permission **AND** REFUND_CREATE. Refund thực sự bằng 0: vẫn transition permission + ownership + state, bỏ riêng REFUND_CREATE. Số tiền do server đọc/tính dưới transaction lock, không tin cờ `noRefund`/amount của client.
- Không thay đổi projection Payment: số chứng từ, số tiền/phương thức/trạng thái/thời điểm và tổng thu/còn phải thu. Không thêm employee, customer, secret hoặc ghi chú nhạy cảm vào response.

## Bổ sung SALE_READ — APPROVED 06/12/2026

- MANAGER được tìm kiếm, đọc danh sách và chi tiết mọi đơn bán để giám sát, xử lý ngoại lệ và tiếp quản công việc. SALES_STAFF chỉ đọc đơn mình lập. ADMIN và WAREHOUSE_STAFF không có SALE_READ.
- Các transition vẫn có permission/state/scope riêng; SALE_READ không tự cho phép sửa, complete, cancel, thanh toán hoặc refund. MANAGER cross-order transitions vẫn cần permission tương ứng.
- V18 đăng ký canonical `SALE_READ` nếu chưa có và cấp chính xác cho MANAGER + SALES_STAFF; không thay đổi V16/V17 đã phát hành/đã áp dụng. Kiểm tra version collision và history trước khi rollout.

## Migration / release

- V1–V15 không đổi. V16/V17 đã có trên main; V18 bổ sung SALE_READ sau khi duyệt 06/12. Trước rollout phải fetch và kiểm tra lại version collision.
- V16 `operations/salespolicy/v1/V16__register_sales_return_permissions.sql`: 7 mã còn thiếu; PAYMENT_READ/CREATE đã có từ V14. Metadata `name=code`, `description=NULL`. Checksum **886683154**.
- V17 `V17__grant_sales_return_permissions.sql`: final set đúng **17 cặp** (MANAGER 9, SALES_STAFF 8). Giữ cặp tương thích sẵn có và toàn bộ grants module khác. V15 đã có 3 cặp Payment; V17 thêm 14 trên baseline này. Checksum **781752451**.
- V18 `V18__grant_sales_order_read_scope.sql`: đăng ký canonical `SALE_READ` nếu thiếu, cấp MANAGER + SALES_STAFF; preflight từ chối metadata sai và mapping role ngoài hai role được duyệt.
- Conflict metadata, thiếu prerequisite hoặc mapping ngoài ma trận: fail trước INSERT, không overwrite/revoke/repair. Các INSERT không tạo duplicate và giữ IDs/timestamps tương thích. Đối chiếu history sau lỗi; không tự retry hoặc sửa history.
- Runner riêng: `com.computerstore.computer_store_backend.operations.salespolicy.v1.SalesPolicyMigrationRunner`; hai flags bắt buộc `--apply-approved-sales-policy --confirm-target=computer_store_dev`. Chỉ chấp nhận `DB_URL=jdbc:mysql://127.0.0.1:3306/computer_store_dev`, kiểm tra schema/port/MySQL 8.0 và history thực V1–V15 SUCCESS khớp checksum, V16–V18 PENDING. Không baseline giả trên DB đích.
- V16–V18 nằm ngoài `classpath:db/migration`; Flyway startup vẫn disabled. Không cần bật migration tự động. Rollout đích cần phê duyệt riêng, dừng writers và backup đã kiểm tra restore. Không chạy rollout đích trong task này.

Build/classpath cho operator sau khi được duyệt rollout (không tự thực thi khi load cấu hình):

```powershell
Set-Location C:\Code\computer-store-management\backend
.\mvnw.cmd -B package
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }
.\mvnw.cmd -B dependency:build-classpath '-Dmdep.outputFile=target/sales-policy-classpath.txt'
if ($LASTEXITCODE -ne 0) { throw 'Classpath failed' }
$salesPolicyClassPath = (Join-Path $PWD 'target/classes') + ';' + (Get-Content target/sales-policy-classpath.txt -Raw).Trim()
# DB_URL/DB_USERNAME/DB_PASSWORD qua secure local environment, không đưa secret vào CLI/file.
# Chỉ chạy dòng sau khi đủ rollout approval + backup/history/grant preflight:
# & java -cp $salesPolicyClassPath com.computerstore.computer_store_backend.operations.salespolicy.v1.SalesPolicyMigrationRunner --apply-approved-sales-policy --confirm-target=computer_store_dev
```

Giữ `csm.payment.enabled=false` và các feature gate chưa nghiệm thu ở trạng thái tắt. Capabilities chỉ phản ánh grant tổng quát, không thay scope chứng từ. UI không suy quyền bằng role/creator; lịch sử bị 403 thì không hiển thị form thu tiền. Retry key vẫn gắn với người đã ghi khoản thu, Manager không chiếm retry của Sales.

## Exact handoff cho TV2 — chưa tích hợp workflow

Trong transaction **READ_COMMITTED**, khóa `SalesOrderRepository.findByIdForUpdate(orderId)` trước khi đọc aggregate/chuyển state/khóa payment hoặc Inventory. Mọi writer dùng cùng thứ tự order → payment IDs tăng → product/balance IDs tăng.

1. Complete/Cancel: gọi `PermissionPolicy.requireSalesDocumentScope("SALE_COMPLETE" / "SALE_CANCEL", order.getCreatedBy().getId())`; scope không thay state/physical-handover validation.
2. Return create/update/cancel: permission tương ứng + `requireSalesDocumentScope(code, order.createdBy.id, return.createdBy.id)`. Khi tạo mới lấy creator từ authenticated actor; không nhận owner từ request. RETURN_READ giữ mapping đã có; Warehouse read không được mở Payment projection.
3. Return confirm: `requireSalesDocumentScope("RETURN_CONFIRM", order.createdBy.id, return.createdBy.id)`. MANAGER có grant được confirm cả phiếu mình lập và phiếu của Sales. SALES_STAFF bị deny kể cả DB nhầm grant. Kiểm tra COMPLETED, fully-paid, P07 và số lượng nguồn trước writes; ghi `confirmed_by/confirmed_at` đúng actor/time.
4. Cancel CONFIRMED: luôn gọi `RefundService.refundForCancellation(orderId, reason)` trước transition và đảo kho. Service tính số tiền còn hoàn và tự áp dụng gate dương/zero. Không đặt `requirePermission(REFUND_CREATE)` vô điều kiện ở caller/UI; không dùng client amount để bỏ gate. DRAFT cancel không có refund/movement.
5. Return confirm: gọi `refundForReturn(orderId, returnId, allocations)` khi return vẫn DRAFT; total phải khớp giá trị return lines server-side. Allocation chỉ phân bổ trên payment gốc, không quyết định total. Return zero-value dùng list rỗng; vẫn kiểm tra state, fully-paid, transition và scope. Sau đó restock và chuyển CONFIRMED trong **cùng transaction**. Không gọi helper từ endpoint refund riêng hoặc transaction mới.
6. Exception phải rollback toàn bộ refund + ledger/balance + document/audit; không catch rồi commit status. Unique nguồn refund và order lock chống ghi lặp. Không commit refund riêng rồi mới cập nhật Sales/Return.
7. `availableActions` của Sales/Return cần áp dụng quyền + scope/state server-side; bỏ filter REFUND_CREATE vô điều kiện khi refund thật bằng 0. Mapping này không tự mở SALE_CREATE/UPDATE/CONFIRM cho Manager và không đổi quyền đọc khác.

Remote Sales `657fcbe` còn own-only ở complete/cancel và chưa có Return workflow. V18 bổ sung Manager cross-order read/search; service vẫn giữ transition guard độc lập. TV2 tích hợp reader/caller/action hints theo contract. Chưa claim live Sale Complete/Return Confirm, P07 enforcement hay atomic inventory transition từ caller thật PASS chỉ từ helper tests.

## Evidence và giới hạn

`SalesPolicyIT`: SQL V16–V18 trên MySQL 8.0 disposable; exact role matrix, SALE_READ manager cross-order/Staff own-order, metadata/grant conflict, idempotency, bảo toàn rows; real authorization chain, Manager cross-order Payment/Refund, self-created Return refund actor/time, Sales cross-scope denial, positive refund thiếu grant bị deny, zero refund không cần grant, rollback. `PaymentRecordingIT` / `RefundWorkflowIT`: retry, concurrent collection/cancel/refund và transaction rollback; fixture persistence của RefundWorkflowIT không thay bằng chứng authorization thật của SalesPolicyIT.

Sales/Returns end-to-end, audit transition của TV2, physical handover/P07 và grants trên môi trường đích vẫn cần TV2 integration + controlled rollout + acceptance. P07 và quyền module khác không được thay đổi trong quyết định này.

Verification của source này: Maven package **589/589 PASS**, gồm SalesPolicyIT, PaymentRecordingIT, RefundWorkflowIT và StocktakeWorkflowIT trên DB disposable; frontend **170/170 PASS** và production build PASS. Không truy cập computer_store_dev.

Mâu thuẫn ngoài scope được ghi nhận, không thay policy: README còn mô tả Product stock detail qua gate MANAGER Reports, trong khi ReportsService.productStock đã dùng INVENTORY_READ; bảng phân công README còn ghi Payment/Stocktake thuộc TV2, trong khi release tracker đã giao PAY-001/002 và INV-003/004 cho TV1. Không dùng các mô tả cũ này để thay đổi quyền Inventory/Reports hoặc ownership trong task này.
