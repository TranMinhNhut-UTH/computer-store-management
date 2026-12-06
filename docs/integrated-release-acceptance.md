# Integrated release acceptance — 06/12/2026

Baseline TV1 `981958d`, TV2 Sales/Returns merge `b5322f2`; UI/writer acceptance commit `d544e3f`. Evidence bên dưới thuộc feature `tv1-final-integration`, trên MySQL 8.0.46 disposable hoặc demo named pipe/TCP-off `csm_demo`; **không** truy cập `computer_store_dev`. Giữ evidence/ảnh TV2 tại `docs/acceptance/tv2` và evidence TV1 lịch sử.

## 1. Writer HTTP và DEP-008

`IntegratedReleaseIT` chỉ seed users/roles/permissions/master references và balance 0. Purchase Draft/items/Confirm tạo opening stock qua API; toàn bộ Sale/Payment/Complete/Cancel/Return cũng qua API thật. Không INSERT Sales/Return/Payment chứng từ để thay workflow. V1 và V12–V18 chạy SQL thực, không giả V2–V11 trong history.

Snapshot đối soát trước ca P07 bổ sung, expected = actual ở mọi ô:

| Kỳ Việt Nam | Gross | Return value | Net | Sold / Returned / Net units | Collected / Refunded cash |
|---|---:|---:|---:|---|---|
| 01/12 | 400 | 0 | 400 | 3 / 0 / 3 | 100 / 0 |
| 02/12 | 0 | 300 | -300 | 0 / 2 / -2 | 400 / 400 |
| 03/12 | 0 | 100 | -100 | 0 / 1 / -1 | 0 / 100 |
| Cả kỳ | 400 | 400 | 0 | 3 / 3 / 0 | 500 / 500 |

- Order chính: 2 × 100 + 1 × 200 = 400. Thu 100, Manager Complete chéo đơn khi còn nợ 300, sau đó thu 150 + 150. Retry cùng key/payload không tạo thêm payment; khác payload 409.
- Return ngày 02/12 có hai dòng, hoàn 300 qua ba allocations; quantity trả 2 nhưng chỉ restock 1. Manager confirm từ Sales proposal; hai request cạnh tranh trả đúng 200/409, chỉ một movement/restock. Ngày 03/12 Manager tạo và confirm phiếu mình lập, hoàn 100, không restock. Refund không trừ revenue thêm lần nữa.
- Cancel một đơn chưa thu và một đơn đã thu 50 + 50: đảo kho, hoàn 100; CANCELLED không tính gross hoặc sold units. Số thu/refund 500 khác gross 400 có chủ đích, được so DB độc lập.
- Trigger chỉ SIGNAL khi refund rows **đã tồn tại trong transaction** và writer chuẩn bị RETURN_IN. API 500; snapshot Return, balance và ledger không đổi; refund count trở lại 0. Bỏ trigger, caller thật confirm thành công.
- Sau reconcile: tồn 48 và 50, API inventory ALL trả 98; SQL độc lập kiểm tra gross/order, return lines, cash, restock. Không double-count do nhiều payments/return lines.
- Clock fixture riêng trong test, không đổi production time: `16:59:59Z`/`17:00:00Z` qua nửa đêm Việt Nam; persisted completed_at UTC khớp. Ca P07 bổ sung: ngày 7 `23:59:59` tạo/thêm dòng được phép; đúng ngày 8 `00:00` confirm 409 và giữ DRAFT. Sessions mới sau clock jump, không bypass timeout.

`SalesWorkflowIT`, `PaymentRecordingIT`, `RefundWorkflowIT`, `RevenueReportIT` giữ evidence thêm cho concurrent cancellation/collection, payment replay, missing grants/CSRF, restock rollback và report snapshot. Các fixture-persistence tests không được gọi là writer-only E2E; writer-only evidence là `IntegratedReleaseIT`.

## 2. Demo/API/browser

`scripts/demo/smoke.py` đã chạy thật trên demo mới: bốn roles login/capabilities PASS, Admin Staff/deny Sales, Manager Catalog/Partners/Reports, Warehouse Purchasing + Stocktake/Adjustment/ledger PASS.

Demo transaction run đầu: Purchase +2; Sale 2 × 1.000, thu 500 + 1.500, Complete khi còn nợ; Sales đề xuất Return 1, restock 0, Manager confirm → gross 2.000 / return 1.000 / net 1.000, sold 2 / returned 1 / net 1. Balance trước/sau Purchasing + Sale = 10; Adjustment +1 → expected/actual 11.

Browser thật (không mock API): Manager thu 250 trên đơn Sales khác tổng 1.000, Complete còn nợ 750, thu tiếp 750; tạo và confirm Return tự lập restock 1; PaymentPanel refresh về thu ròng 0/còn thu 0. Read-back API xác minh confirmedBy = createdBy = manager.demo. Sau hai demo đơn: **UI/API gross 3.000, return 2.000, net 1.000; sold 3, returned 2, net 1**, khớp DB tổng payment 3.000/refund 2.000, balance SKU1 = 11, tổng kho 41.

- Manager navigation: Category/Product/Supplier/Customer, Purchasing, Inventory, Stocktake/Adjustment, Reports, Account Security render đúng heading, không alert lỗi.
- Sales thấy đơn/Return của mình, không có nút Confirm Return. Admin thấy Staff/actions, không có Sales link và truy cập Sales trực tiếp báo thiếu quyền. Warehouse thấy Purchase Confirmed, Stocktake Completed, Adjustment Approved và balance 11; không có Sales link.
- [Reports desktop 1440px/light](acceptance/tv1/integrated-revenue.png), [Sales 375px/dark](acceptance/tv1/integrated-sales-mobile.png): ảnh Chrome thật, không có dữ liệu bí mật. Mobile giữ cuộn ngang bảng; không overflow body. Screenshot/normal click ban đầu timeout do browser tooling; đã dùng native form/DOM handlers và Playwright capture bounded để hoàn tất, không thay auth hoặc mock API.
- Browser round này không thực hiện lại mọi CRUD Staff/Catalog/Purchasing/Stocktake. Browser kiểm tra surfaces/role và Payment/Return mutation; HTTP/MySQL IT và smoke script chứng minh các writes tương ứng. Không đánh đồng hai loại evidence.
- Stop giải phóng BE/FE/MySQL; restart giữ nguyên 8 history rows/checksums, 2 Sale/2 Return, balances, 5 ledger rows, 4 payments/4 refunds và 4 users. Không reseed chứng từ. Health PASS sau restart; sessions cũ phải đăng nhập lại theo cấu hình hiện tại.

## 3. Commands và kết quả

```powershell
# backend/
.\mvnw.cmd -B -o '-Dcsm.mysql.home=C:\Program Files\MySQL\MySQL Server 8.0' '-Dtest=*Test,*Tests,*TestCase,*IT' package
# frontend/
node --test
npm run build
# repository/
python -m py_compile scripts/demo/demo.py scripts/demo/smoke.py
git diff --check
```

Maven **622/622 PASS**, không skip/disable tests, gồm toàn bộ 18 integration classes MySQL. Sau bổ sung assertion cash/filter/rollback, `IntegratedReleaseIT` chạy lại PASS; frontend **182/182 PASS** và production build PASS, SalesPage focused 6/6 PASS sau assertion refresh Return. Demo Java bootstrap đã compile/chạy init và resume thật.

## 4. Release gates còn lại

**DONE cho integrated isolated acceptance:** PAY-001 panel/capability/scope/retry; PAY-002 caller/refund atomicity; DEP-008 writer-based reconciliation; demo start/stop/restart. **Chưa target-release-ready:** chưa có phê duyệt/backup/restore/history V1–V18/grants/acceptance của môi trường đích. Không bỏ production default gates hoặc dùng demo để vượt historical guards. Xem [migration checklist](target-migration-checklist.md).

Mọi thay đổi business policy ngoài Sales/Return đã duyệt vẫn ngoài scope. Không thêm migration, không sửa V1–V18; không thay thuật toán TV2 để làm tests pass. Hồ sơ nộp, backup target và sign-off môi trường đích vẫn cần chủ dự án xác nhận.

Gap ngoài chín quyền đã duyệt: Warehouse RETURN_READ vẫn là mapping đề xuất trong matrix; `SalesReturnService.requireScope` hiện dùng helper chỉ nhận Manager/Sales và DTO có thông tin tiền, chưa có Warehouse projection được nghiệm thu. Demo không seed/advertise quyền đọc này cho Warehouse, giữ deny; không thay matrix, policy hoặc source TV2 để tự mở scope đọc mới. Demo cuối có 76 grants được bootstrap đối chiếu chính xác; mapping thử nghiệm Warehouse RETURN_READ trong demo tự tạo đã được loại bỏ riêng, không đổi migration/history hoặc dữ liệu chứng từ.
