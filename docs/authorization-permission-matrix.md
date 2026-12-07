# Permission Matrix Final V1

**APPROVED — chủ dự án chốt toàn bộ mapping V1 ngày 07/12/2026.** Đây là policy hiện hành; thay mọi đề xuất cũ mâu thuẫn trong phạm vi phân quyền V1. [Snapshot lịch sử](history/authorization-permission-matrix-pre-final-v1.md) chỉ phục vụ truy vết, không có hiệu lực cấp quyền.

- Catalog **60 codes**: **57 APPROVED**, **3 DENIED**. Runtime đích sau V20: **57 permission rows / 81 role-permission pairs**.
- Giữ nguyên toàn bộ V19 **53 codes / 76 pairs**; V20 chỉ thêm ADMIN ROLE_READ/PERMISSION_READ, MANAGER CUSTOMER_DEACTIVATE/REFUND_READ và SALES_STAFF REFUND_READ. V19 checksum **-1747038565**; V20 **-63371400**. Không sửa payload/checksum V1–V19.
- **Runtime status:** operator đã xác nhận development V1–V18 SUCCESS, 42 permissions/59 grants, V19 pending, dữ liệu khớp backup. V19/V20 **chưa được triển khai trong task này**. Source/demo/CI readiness không được ghi thành live PASS. Các row dưới là mapping được duyệt, không phải kết quả query live.
- `APPROVED` trong ô role = mapping được duyệt; `DENIED` = không cấp qua role đó. Code DENIED không được kích hoạt kể cả DB bị gán nhầm. Không wildcard ADMIN, không role inheritance. Multi-role dùng union grants thật nhưng không vượt ownership, state, actor separation hoặc field restrictions.
- Feature gates Staff/Payment/Revenue/Inventory workflows vẫn default-disabled; capabilities phản ánh gate + actual grants. Không có editor cấp quyền, public registration, hard delete hay refund mutation độc lập.

## Ma trận đầy đủ: 60 codes × 4 roles

| Code | Chức năng | Policy | ADMIN | MANAGER | SALES_STAFF | WAREHOUSE_STAFF |
| --- | --- | --- | --- | --- | --- | --- |
| EMPLOYEE_READ | Xem nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| EMPLOYEE_CREATE | Tạo nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| EMPLOYEE_UPDATE | Sửa nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| EMPLOYEE_LOCK | Khóa nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| EMPLOYEE_UNLOCK | Mở khóa nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| EMPLOYEE_ROLE_ASSIGN | Gán vai trò nhân viên | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| ROLE_READ | Xem vai trò | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| PERMISSION_READ | Xem phân quyền | APPROVED | APPROVED | DENIED | DENIED | DENIED |
| CATEGORY_READ | Xem danh mục | APPROVED | DENIED | APPROVED | APPROVED | APPROVED |
| CATEGORY_CREATE | Tạo danh mục | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| CATEGORY_UPDATE | Sửa danh mục | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| CATEGORY_DEACTIVATE | Ngừng sử dụng danh mục | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| PRODUCT_READ | Xem sản phẩm | APPROVED | DENIED | APPROVED | APPROVED | APPROVED |
| PRODUCT_CREATE | Tạo sản phẩm | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| PRODUCT_UPDATE | Sửa sản phẩm | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| PRODUCT_PRICE_UPDATE | Đổi giá sản phẩm | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| PRODUCT_DEACTIVATE | Ngừng sử dụng sản phẩm | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| SUPPLIER_READ | Xem nhà cung cấp | APPROVED | DENIED | APPROVED | DENIED | APPROVED |
| SUPPLIER_CREATE | Tạo nhà cung cấp | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| SUPPLIER_UPDATE | Sửa nhà cung cấp | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| SUPPLIER_DEACTIVATE | Ngừng sử dụng nhà cung cấp | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| CUSTOMER_READ | Xem khách hàng | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| CUSTOMER_CREATE | Tạo khách hàng | APPROVED | DENIED | DENIED | APPROVED | DENIED |
| CUSTOMER_UPDATE | Sửa khách hàng | APPROVED | DENIED | DENIED | APPROVED | DENIED |
| CUSTOMER_DEACTIVATE | Ngừng sử dụng khách hàng | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| PURCHASE_READ | Xem phiếu nhập | APPROVED | DENIED | APPROVED | DENIED | APPROVED |
| PURCHASE_CREATE | Tạo phiếu nhập | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| PURCHASE_UPDATE | Sửa phiếu nhập | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| PURCHASE_CONFIRM | Xác nhận phiếu nhập | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| PURCHASE_CANCEL | Hủy phiếu nhập | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| INVENTORY_READ | Xem tồn kho | APPROVED | APPROVED | APPROVED | APPROVED | APPROVED |
| INVENTORY_LEDGER_READ | Xem lịch sử kho | APPROVED | DENIED | APPROVED | DENIED | APPROVED |
| STOCKTAKE_READ | Xem kiểm kê | APPROVED | DENIED | APPROVED | DENIED | APPROVED |
| STOCKTAKE_START | Bắt đầu kiểm kê | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| STOCKTAKE_COUNT | Nhập số đếm kiểm kê | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| ADJUSTMENT_READ | Xem điều chỉnh kho | APPROVED | DENIED | APPROVED | DENIED | APPROVED |
| ADJUSTMENT_PROPOSE | Đề xuất điều chỉnh kho | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| ADJUSTMENT_APPROVE | Duyệt điều chỉnh kho | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| ADJUSTMENT_REJECT | Từ chối điều chỉnh kho | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| ADJUSTMENT_CANCEL | Hủy điều chỉnh kho | APPROVED | DENIED | DENIED | DENIED | APPROVED |
| SALE_READ | Xem đơn bán | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| SALE_CREATE | Tạo đơn bán | APPROVED | DENIED | DENIED | APPROVED | DENIED |
| SALE_UPDATE | Sửa đơn bán | APPROVED | DENIED | DENIED | APPROVED | DENIED |
| SALE_CONFIRM | Xác nhận đơn bán | APPROVED | DENIED | DENIED | APPROVED | DENIED |
| SALE_COMPLETE | Hoàn tất đơn bán | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| SALE_CANCEL | Hủy đơn bán | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| PAYMENT_READ | Xem thanh toán | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| PAYMENT_CREATE | Tạo thanh toán | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| PAYMENT_VOID | Vô hiệu hóa thanh toán | DENIED | DENIED | DENIED | DENIED | DENIED |
| RETURN_READ | Xem trả hàng | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| RETURN_CREATE | Tạo trả hàng | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| RETURN_UPDATE | Sửa trả hàng | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| RETURN_CONFIRM | Xác nhận trả hàng | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| RETURN_CANCEL | Hủy trả hàng | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| REFUND_READ | Xem hoàn tiền | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| REFUND_CREATE | Tạo hoàn tiền | APPROVED | DENIED | APPROVED | APPROVED | DENIED |
| REPORT_REVENUE_READ | Xem báo cáo doanh thu | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| REPORT_SALES_READ | Xem báo cáo bán hàng | APPROVED | DENIED | APPROVED | DENIED | DENIED |
| REPORT_INVENTORY_READ | Xem báo cáo tồn kho (không cấp riêng) | DENIED | DENIED | DENIED | DENIED | DENIED |
| REPORT_LOW_STOCK_READ | Xem báo cáo tồn thấp (không cấp riêng) | DENIED | DENIED | DENIED | DENIED | DENIED |

## D01–D13 — quyết định Final V1

| Decision | Quyết định và giới hạn đã chốt |
| --- | --- |
| D01 — Quản lý nhân viên | ADMIN AND EMPLOYEE permission tương ứng; Manager không quản lý Staff. Session/account phải hợp lệ. |
| D02 — Giá sản phẩm | Chỉ MANAGER PRODUCT_PRICE_UPDATE; Create có giá cần CREATE AND PRICE_UPDATE. Info update không sửa giá; Sales dùng snapshot giá server. |
| D03 — Nhập hàng | Warehouse tạo/sửa/hủy DRAFT và confirm/stock-in; Manager chỉ PURCHASE_READ. Không thêm bước Manager duyệt nhập. |
| D04 — Điều chỉnh kho | Warehouse đề xuất, Manager duyệt/từ chối; Warehouse hủy trong scope hiện hành. Cấm tự duyệt adjustment dù có nhiều role. Snapshot/guard/movement/approval cùng transaction, không set balance trực tiếp. |
| D05 — Hoàn tất/hủy Sales | Manager cross-order; Sales own-order. Complete cần CONFIRMED và bàn giao thực tế, không bắt buộc paid đủ. Cancel theo state, không hủy COMPLETED; refund/đảo kho atomic. |
| D06 — Payment/Refund | Manager đọc/thu tiền/hoàn tiền chéo đơn; Sales own-order và own-return. Refund phát sinh nội bộ Cancel/Return; có tiền cần transition AND REFUND_CREATE; zero không cần REFUND_CREATE nhưng vẫn check transition/scope. PAYMENT_VOID DENIED; không API refund mutation độc lập. |
| D07 — Reports | Aggregate/Inventory Reports giữ MANAGER + 4 Catalog/Partner read grants; Revenue thêm REPORT_REVENUE_READ AND REPORT_SALES_READ. Stock detail dùng INVENTORY_READ, ledger dùng INVENTORY_LEDGER_READ. Không cấp riêng REPORT_INVENTORY_READ/REPORT_LOW_STOCK_READ. |
| D08 — ADMIN | Chỉ các quyền Staff, đọc Role/Permission và INVENTORY_READ được liệt kê; không wildcard/quyền kinh doanh ngầm. |
| D09 — Authorization | Authentication/session validity trước permission; server chọn code, không nhận role/actor giả từ client. Role AND permission ở use case quản trị/Manager-only; frontend không phải authority. Anonymous 401, thiếu quyền/scope 403, state conflict 409; CSRF giữ nguyên. |
| D10 — Document scope/state | Sales chỉ đơn mình lập; Return của Sales cần sở hữu cả order và return. Manager cross-document và được confirm Return tự lập, audit đầy đủ. Return cần COMPLETED, paid đủ và P07 hiện hành (cutoff completed-date +7 ngày lúc 00:00 Việt Nam). Không sửa state transitions/locking hiện có. |
| D11 — Chức năng giới hạn | ADMIN Role/Permission chỉ đọc, không CRUD/grant editor. Manager deactivate Customer giữ lịch sử, không reactivate/hard delete. Stocktake/Adjustment reject/cancel theo implementation đã duyệt, không mở operation mới ngoài contract. |
| D12 — Projection | Customer contact detail giữ CUSTOMER_READ; list không phát tán contact. Refund read chỉ mã/số tiền/phương thức/thời điểm/chứng từ, không actor/account/secret/reason. Role/Permission chỉ role/catalog/actual grants, không users/hash/session. Scope/field khác chưa định nghĩa dùng least privilege: bỏ khỏi projection hoặc deny; không tạo thêm mapping mở. |
| D13 — Nhiều ADMIN | Tạo/gán ADMIN qua Staff API có quyền; serialize bằng ADMIN anchor, giữ ít nhất một ADMIN active. Cấm self-lock/self-remove ADMIN; session revocation sau lock/role/password change và timeout hiện hành không đổi. |

## Source và rollout

`PermissionCode`, `PermissionPolicy`, service guards và SecurityConfig thực thi policy. API mới: [Role/Permission read](authorization-directory-api.md), [Customer lifecycle](customer-management-api.md), [Refund read](refund-read-api.md). Read grants không cho phép mutation hoặc xem toàn bộ entity.

Source manifests frozen tại `operations/runtime/v1` (V19) và `operations/finalpolicy/v1` (V20). Startup/UAT kiểm exact final 57/81, không tự cấp thiếu hoặc xóa thừa. Demo/CI chạy V1/V12–V20 thật (10 history rows), không giả V2–V11. Target development dùng history đầy đủ V1–V20. Xem [rollout Final V1](final-v1-authorization-rollout.md).

Ownership giữ nguyên release tracker TV1/TV2; permission là policy chung của một ứng dụng, không chia authorization theo thành viên. Không có mapping chưa chốt trong V1; scope chưa nằm trong DTO/use case được deny theo D12.
