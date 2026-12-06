# Minh chứng nghiệm thu TV1

**Cập nhật 06/12/2026:** [Integrated acceptance](integrated-release-acceptance.md) bổ sung writer HTTP Sales/Payment/Return, DEP-008 với số liệu thật, demo V1/V12–V18, browser bốn role và hai ảnh mới. Các đoạn Payment chưa có caller, REFUND_CREATE deny và Revenue kỳ rỗng dưới đây là **evidence lịch sử**, không mô tả trạng thái tích hợp mới. Giữ ảnh và commit references cũ để truy vết, không thay bằng tuyên bố đã rollout target.

Source demo tại `f486ce6`. Ảnh chụp từ Chrome trên frontend build thật, gọi backend và MySQL 8.0.46 cô lập theo [runbook Windows](demo-runbook.md). Dữ liệu minh họa được tạo qua API bằng tài khoản demo. Ảnh ghi nhận trạng thái UI sau các thao tác, còn các assertion HTTP và kiểm tra database là bằng chứng riêng.

## Phạm vi đã triển khai

| Chức năng | Bằng chứng | Giới hạn |
|---|---|---|
| Đăng nhập, phân quyền, đổi mật khẩu, thu hồi phiên và quản lý Staff | `AuthenticationHttpTest`, `AuthorizationHttpTest`, `PasswordChangeIT`, `StaffManagementIT`; [tracker §12](release-tracker.md#12-release-verification-checklist) | Profile chụp ảnh không bật Staff. |
| Category, Product, Supplier và Customer | `CategoryProductReferenceIT`, `ProductInventoryCreationIT`, `PartnerReferenceIT`, `CustomerContactIT`; [tracker §12](release-tracker.md#12-release-verification-checklist) | Profile dùng grant Product Read cho Warehouse để chọn SKU. CRUD các danh mục chưa được chụp lại trên profile này. |
| Stocktake và Adjustment | `StocktakeWorkflowIT`; `58e04b8`, `ed09b27`, `8d6a724`; ảnh 01–04, 06–07 | Đã qua HTTP cô lập các nhánh kiểm đếm khớp, Approve, Reject/recount và Cancel/reproposal. Chưa rollout hoặc nghiệm thu trên môi trường đích. |
| Báo cáo tồn và lịch sử, Revenue theo ngày Việt Nam | `ReportsOverviewIT`, `InventoryMovementReportIT`, `RevenueReportIT`, `RevenuePeriodTest`; `6942b85`, `3fc1994`; ảnh 05 | Ảnh Revenue là kỳ rỗng. Không dùng ảnh này để chứng minh số liệu bán/trả thật hoặc DEP-008. |
| Payment theo đơn tự lập, Refund nội bộ | `PaymentRecordingIT`, `RefundWorkflowIT`; `73652c5`, `f51166b`; [contract tích hợp](release-tracker.md#10-salespayment-integration-contract) | Payment được xác minh với đơn fixture. Payment gate tắt trong demo, Refund chưa có caller TV2 thật và `REFUND_CREATE` vẫn deny. |

## Ảnh demo hiện hành

| Ảnh | Vai trò và nội dung |
|---|---|
| [01 — Danh sách kiểm kê](acceptance/tv1/01-warehouse-stocktake.png) | Warehouse thấy phiếu đếm khớp `EV-EXACT` và phiếu có chênh lệch đang chờ xử lý `EV-PENDING`. |
| [02 — Đề xuất đang chờ](acceptance/tv1/02-warehouse-pending-adjustment.png) | Warehouse thấy chênh lệch và có thể hủy đề xuất của mình. |
| [03 — Đã duyệt](acceptance/tv1/03-manager-approved.png) | Manager xem đề xuất thay thế đã duyệt, liên kết phiếu kiểm kê và delta. |
| [04 — Từ chối và kiểm kê lại](acceptance/tv1/04-manager-reject-recount.png) | Manager thấy lý do từ chối và mã phiếu kiểm kê lại `EV-RECOUNT`. |
| [05 — Revenue](acceptance/tv1/05-manager-revenue.png) | Manager dùng bộ lọc ngày và xem kết quả kỳ rỗng với grant Revenue. |
| [06 — Sales bị từ chối](acceptance/tv1/06-sales-stocktake-denied.png) | Sales Staff mở URL kiểm kê trực tiếp và nhận thông báo thiếu quyền. |
| [07 — Admin bị từ chối](acceptance/tv1/07-admin-adjustments-denied.png) | ADMIN mở URL điều chỉnh trực tiếp và không có quyền nghiệp vụ kho. |

## Checklist thuyết trình

1. Khởi động demo, kiểm tra HTTP health và mặc định bốn SKU có tồn 10 trên dữ liệu mới.
2. Đăng nhập Warehouse, tạo và đếm khớp một phiếu. Cho thấy `COMPLETED` và SKU được giải phóng.
3. Đếm lệch SKU khác, chỉ ra trạng thái đang chờ xử lý. Tạo đề xuất, đổi sang Manager để duyệt. Đối chiếu tồn và ledger bằng ca HTTP/MySQL đã lưu.
4. Demo Reject có lý do và liên kết kiểm kê lại. Nêu điều kiện giữ khóa đến khi giải quyết phiếu mới. Demo Cancel rồi tạo đề xuất thay thế với Warehouse.
5. Mở Revenue bằng Manager và chọn cùng một ngày bắt đầu/kết thúc. Giải thích kỳ rỗng và ranh giới UTC theo P07.
6. Mở hai đường dẫn được bảo vệ bằng Sales và Admin. Kết thúc bằng các bước còn lại cho rollout, Sales/Returns và DEP-008.

## Test và bàn giao

- Dùng lại Maven package **591/591** tại `8d6a724`, gồm Stocktake, Purchasing, Payment, Refund, Revenue và Security. Frontend **169/169** và production build tại `89919ec`. Bộ kiểm tra migration mục tiêu **45/45** tại `f486ce6`. Lượt chụp ảnh này kiểm tra HTTP demo và Chrome, không chạy lại full regression.
- Sau fetch, remote TV2 `origin/feature/inventory-foundation` vẫn ở `55dd991` và đã có trong main. Source có Purchasing hoàn chỉnh và các primitive tồn kho, nhưng chưa thấy Sales/Returns controller hoặc caller gọi `RefundService`. `PaymentPanel` chưa được nối với Sales detail. Không có dữ liệu writer mới để đối soát DEP-008.
- [Handoff TV2](demo-runbook.md#4-handoff-tv2) ghi hợp đồng Payment/Refund, thứ tự khóa balance, cutoff Return ngày thứ 8 và các kỳ cần đối soát. [Checklist migration](target-migration-checklist.md) dùng cho môi trường đích sau khi được phép.
