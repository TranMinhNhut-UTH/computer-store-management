# UAT V1

Baseline `bbfc017` (PR #30), kèm đợt hoàn thiện nghiệp vụ. VERIFIED là có test tự động phù hợp, không đồng nghĩa nghiệm thu manual. Các case còn cần thao tác trên môi trường đích được đánh dấu riêng.

Manual UAT trước cập nhật TV2 (operator báo): Admin nghiệp vụ chính PASS; Manager nghiệp vụ chính PASS, đổi giá chưa xác minh; Sales luồng chính PASS, còn re-test; Warehouse 35/35 PASS; Security 34/34 PASS qua UI; UI/UX chưa nghiệm thu. Chưa chạy lại bộ manual sau cập nhật TV2.

| Case | Kịch bản | Trạng thái và bằng chứng |
|---|---|---|
| UAT-001 | Toast thành công tự biến mất khoảng 4 giây, có thể đóng; lỗi validation | NEED MANUAL VERIFICATION — kiểm tra thời gian và nút đóng trên các form. |
| UAT-002 | Dashboard có dữ liệu theo vai trò | IMPLEMENTED — dashboard theo capability; `UatPhase1IT` có kiểm tra route Warehouse/Admin; cần smoke đủ bốn role. |
| UAT-003 | Email/phone bắt buộc khi tạo, giữ contact khi sửa, tương thích legacy | VERIFIED — Staff DTO/service và `StaffPage.test.js` có trường hợp legacy và giữ contact; chưa smoke live. |
| UAT-004 | Xác nhận và hiện/ẩn mật khẩu | PARTIAL — Staff có xác nhận và hiện/ẩn; Account Security chưa có nút hiện/ẩn. |
| UAT-005 | Mỗi nhân viên đúng một role | IMPLEMENTED — Staff DTO, service và form kiểm tra một role. |
| UAT-006 | Bảo vệ self-lock và Admin hoạt động cuối | IMPLEMENTED — StaffService kiểm tra actor và đếm Admin dưới khóa; xem `StaffManagementIT`. |
| UAT-007 | Tên nhân viên giả lập thực tế trong seed | NEED MANUAL VERIFICATION — đối chiếu dataset hiển thị khi chạy UAT. |
| UAT-008 | Ngừng danh mục khi hết sản phẩm active | IMPLEMENTED — CategoryService và `CategoryProductReferenceIT`. |
| UAT-009 | Tìm kiếm khi chọn danh mục | VERIFIED — `ProductPage.test.js` kiểm tra tìm kiếm/phân trang và phục hồi lỗi. |
| UAT-010 | Sửa thông tin và Đổi giá riêng | VERIFIED — `ProductPage.test.js` kiểm tra command riêng và giá chính xác. |
| UAT-011 | Manager kích hoạt lại Category/Product/Supplier/Customer theo quyền riêng | IMPLEMENTED — V21 và `UatPhase1IT`; Product yêu cầu Category active; cần smoke target. |
| UAT-012 | Định dạng VND | IMPLEMENTED — shared formatter và các màn hình nghiệp vụ; còn review trực quan. |
| UAT-013 | Mã chứng từ dài và bố cục bảng | NEED MANUAL VERIFICATION — kiểm tra mã dài tại desktop/mobile. |
| UAT-014 | Chi tiết giao dịch dùng workspace rộng | IMPLEMENTED — Sales workspace; kiểm tra bố cục Purchasing/Sales/Returns trên màn hình hẹp. |
| UAT-015 | Người lập và Manager lọc theo người lập | IMPLEMENTED — Sales order projection và repository filter; xem `UatPhase1IT`. |
| UAT-016 | Return inbox cho Manager và mở đúng đơn gốc | IMPLEMENTED — Sales UI và scoped list; cần live smoke đi từ inbox tới đơn. |
| UAT-017 | Tạo đơn nhiều dòng, retry lỗi một phần không tạo trùng | VERIFIED — test UI giả lập dòng hai thất bại, giữ ID và bỏ qua dòng đã lưu khi retry. Còn cần xác minh trên target và thử mất phản hồi khi tạo draft. |
| UAT-018 | Nút thao tác nghiệp vụ dễ tiếp cận | NEED MANUAL VERIFICATION — kiểm tra desktop/mobile. |
| UAT-019 | Hướng dẫn trình tự xử lý đơn | IMPLEMENTED — Sales workspace hiển thị tiến trình. |
| UAT-020 | Hiện giá và tồn khi chọn sản phẩm bán | IMPLEMENTED — Sales product picker và balance projection; cần smoke với thiếu quyền và thiếu dữ liệu. |
| UAT-021 | Lọc ngày giờ Việt Nam, đổi UTC | IMPLEMENTED — filter Sales và test UAT hiện có; ô giờ Inventory vẫn theo UTC theo API hiện hành. |
| UAT-022 | Tìm kiếm đơn và khách hàng | IMPLEMENTED — Sales truy vấn theo mã đơn/tên khách, picker khách hàng tìm kiếm. |
| UAT-023 | Dấu sao đỏ cho trường bắt buộc | OPEN — chưa có quy ước hiển thị nhất quán. |
| UAT-024 | Icon hiện/ẩn trong password input | PARTIAL — còn thiếu ở Account Security; cần chuẩn hóa form. |
| UAT-025 | Dropdown chọn một role | OPEN — hiện dùng radio và ràng buộc một role. |
| UAT-026 | Cân đối form/modal/layout | NEED MANUAL VERIFICATION — desktop/mobile và hai theme. |
| UAT-027 | Thông báo lỗi theo nguyên nhân | PARTIAL — Staff phân biệt trùng username/email; còn thông báo chung ở một số xung đột chứng từ/kho. |
| UAT-028 | Validation phone nhất quán | VERIFIED — bắt buộc khi tạo, tối đa 30 ký tự, giữ contact hiện có khi sửa; không có quy định phone chỉ tại Việt Nam. |
| UAT-029 | Nút Đổi giá của Manager | NEED MANUAL VERIFICATION — V5, security route, list `allowedActions` và test Product UI khớp; kiểm tra Manager target và khả năng nhìn thấy nút. |
| UAT-030 | Nhãn Kích hoạt lại | OPEN — cần rà các nhãn Sử dụng lại. |
| UAT-031 | Thiết kế lại Dashboard | PARTIAL — dashboard mới đã merge; nghiệm thu đủ role và viewport còn mở. |
| UAT-032 | Bỏ mô tả kỹ thuật thừa | OPEN — rà nội dung UI. |
| UAT-033 | Tìm kiếm sản phẩm khi nhập hàng | OPEN — picker Purchasing còn là select thường. |
| UAT-034 | Việt hóa thuật ngữ nghiệp vụ | PARTIAL — còn nhãn tiếng Anh trong dashboard và Inventory. |
| UAT-035 | Lọc biến động theo SKU/tên | OPEN — hiện lọc bằng Product ID. |
| UAT-036 | Sort biến động hai chiều, mặc định mới nhất | VERIFIED — test Pageable theo `occurredAt, id` hai chiều và test UI đổi chiều/reset trang; cần smoke MySQL dữ liệu nhiều trang. |
| UAT-037 | Login về Dashboard, refresh giữ route | VERIFIED — PR #30 và regression AppLayout, gồm đổi tài khoản, login lỗi và đổi mật khẩu. |

## Cập nhật giao diện V1

| Case | Trạng thái và bằng chứng bổ sung |
|---|---|
| UAT-001 | VERIFIED — test toast tự đóng sau 4 giây và có thể đóng thủ công. |
| UAT-004, 024 | IMPLEMENTED — nút hiện/ẩn mật khẩu có nhãn hỗ trợ bàn phím trong Login, Staff và Account Security. |
| UAT-021 | VERIFIED — test Inventory/Purchase xác nhận giờ nhập theo Việt Nam được gửi dưới dạng UTC. |
| UAT-023 | PARTIAL — biểu mẫu dùng chung và các trường bắt buộc chính có dấu sao. Cần rà lại toàn bộ trường khi UAT cuối. |
| UAT-025 | VERIFIED — Staff dùng danh sách chọn một vai trò; test bảo vệ vai trò Admin của chính mình. |
| UAT-026 | NEED MANUAL VERIFICATION — đã làm gọn shell, form, bảng và mở rộng chi tiết phiếu nhập. Cần kiểm tra chứng từ dài và bảng nhiều dòng trên môi trường nghiệm thu. |
| UAT-027 | PARTIAL — giữ lỗi Staff theo trường và lỗi nghiệp vụ hiển thị tại form. Một số lỗi xung đột kho/chứng từ vẫn dùng thông báo chung. |
| UAT-029 | NEED MANUAL VERIFICATION — nút Đổi giá nổi bật hơn khi API cho phép. Cần xác nhận lại với Manager thật. |
| UAT-030 | VERIFIED — nhãn Kích hoạt lại và xác nhận riêng, test tiếp tục kiểm tra capability trước khi hiển thị. |
| UAT-031 | IMPLEMENTED — bố cục cho bốn vai trò, tổng số nhân viên và phân bố vai trò, biểu đồ đơn theo trạng thái từ dữ liệu Manager được phép đọc. |
| UAT-032, 034 | PARTIAL — đã Việt hóa dashboard, kiểm kê, điều chỉnh, biến động và trang quyền. Cần rà ngôn ngữ trên dữ liệu/chứng từ thực tế. |
| UAT-033 | VERIFIED — test UI chọn sản phẩm trong phiếu nhập qua bộ chọn phân trang, không phụ thuộc lượt tải 100 sản phẩm đầu. |
| UAT-035 | VERIFIED — test picker tìm theo SKU/tên, có thể chọn hồ sơ inactive và gửi `productId`; tài khoản thiếu quyền đọc sản phẩm vẫn lọc được bằng ID. |
| UAT-036, 037 | VERIFIED — giữ thứ tự mặc định mới nhất, thao tác đảo chiều, login về Dashboard và refresh giữ route. |

**Bằng chứng kiểm thử giao diện:** 208 frontend tests và production build PASS. Chrome chạy 17 kiểm tra với API giả lập ở 1366×768, 1920×1080 và 375×800, gồm login/Dashboard đủ bốn vai trò, Staff tạo/sửa và chọn vai trò, Product Đổi giá, Sales/Purchase mở form và chi tiết, Account Security, Reports, Stocktake, Adjustment và lịch sử kho. Không có lỗi JavaScript phát sinh trong lượt cuối. Ảnh lưu local tại `frontend/reports/csm-ui-*.png`. Kết quả này chưa phải nghiệm thu runtime với dữ liệu và phân quyền thật trên môi trường đích.

## Tinh chỉnh nghiệm thu cuối

| Case | Trạng thái và bằng chứng |
|---|---|
| UAT-038 | VERIFIED — Chrome kiểm tra công tắc bằng phím Space, giữ theme qua reload và đồng nhất giữa Login và shell. |
| UAT-039 | IMPLEMENTED — giữ nguyên cách viết của dữ liệu trong dòng bảng, uppercase giới hạn ở tiêu đề bảng. |
| UAT-040 | IMPLEMENTED — phân bố vai trò trên Dashboard hiển thị tên tiếng Việt từ mã role chuẩn. |
| UAT-041 | VERIFIED — shortcut Admin/Sales ghi Xem tồn kho, tab Biến động ẩn khi thiếu quyền; đã kiểm tra bằng Chrome với capability giả lập. |
| UAT-042 | IMPLEMENTED — KPI dùng chiều cao theo nội dung. |
| UAT-043 | IMPLEMENTED — màu theo trạng thái, giữ nhãn và số đếm. |
| UAT-044 | IMPLEMENTED — biểu đồ ghi toàn thời gian; doanh thu hôm nay dùng ngày Việt Nam; còn phải thu là số dư hiện tại. |
| UAT-045 | IMPLEMENTED — nút X giữ nhãn hỗ trợ Đóng hộp thoại và hành vi đóng cũ. |
| UAT-046 | VERIFIED — giữ formatter VND dùng BigInt, test Payment và Sales kiểm tra giá trị chính xác. |
| UAT-047 | IMPLEMENTED — thống nhất chiều cao tối thiểu của control trên toolbar. |
| UAT-048 | IMPLEMENTED — tăng màu xanh có dấu +, giảm màu đỏ giữ dấu -, số 0 không thêm dấu. |
| UAT-049 | IMPLEMENTED — lịch sử kho ưu tiên mã chứng từ nguồn; khi thiếu trường bổ sung, ghi rõ tham chiếu dòng hoặc biến động. |
| UAT-050 | VERIFIED — test FE kiểm tra debounce, reset trang và response đến trễ. MySQL cô lập kiểm chứng lọc/pagination dưới cả bốn vai trò; Chrome kiểm tra Admin/Sales với API giả lập. Chưa chạy trên target development. |
| UAT-051 | VERIFIED — Chrome desktop/mobile với fixture kiểm tra stepper, thông tin theo lưới, bảng dòng hàng và action bar Sales detail. |
| UAT-052 | VERIFIED — regression hai SKU, tổng tiền chính xác và retry tạo đúng một draft. Operator xác nhận manual trên backend thật: tạo đơn nhiều SKU thành công, tổng 9.170.000 VND. |
| UAT-053 | VERIFIED — Auth HTTP và frontend kiểm tra họ tên từ tài khoản đã xác thực, đổi tài khoản vẫn về Dashboard và không giữ tên cũ. Chrome kiểm tra tên dài trên mobile với API giả lập. |
| UAT-054 | VERIFIED — Chrome kiểm tra ba ô tổng hợp, bảng và điền số còn phải thu; test Payment kiểm tra giữ phạm vi quyền và key retry. Không ghi khoản thu trong browser smoke. |
| UAT-055 | VERIFIED AUTOMATED / MANUAL PASS (operator 11/12/2026) — lý do và nhiều dòng trả trong cùng form; hiển thị đã mua/đã trả/còn được trả, số trả/nhập kho và tổng hoàn dự kiến. Giữ ID khi lưu dở; đọc lại draft trước retry để bỏ qua dòng đã commit, kể cả mất phản hồi sau add-item. Kết quả create không xác định chặn gửi lại, có tải lại danh sách để đối chiếu. Không tự xác nhận. |
| UAT-056 | VERIFIED AUTOMATED / MANUAL PASS (operator 11/12/2026) — danh sách dạng bảng, mã/trạng thái/giá trị hoàn/người lập và nút Chi tiết. |
| UAT-057 | VERIFIED AUTOMATED / MANUAL PASS (operator 11/12/2026) — chi tiết có summary grid và bảng dòng hàng, formatVnd, dấu bắt buộc cùng dòng, SuccessNotice dùng chung. |
| UAT-058 | VERIFIED AUTOMATED / MANUAL PASS (operator 11/12/2026) — vùng xác nhận nổi bật, chỉ hiện khi có RETURN_CONFIRM và document allowedActions; regression Sales không được xác nhận, Manager xác nhận và refresh payment summary. Không thay đổi RBAC/backend. |
| UAT-059 | VERIFIED AUTOMATED / MANUAL PASS (operator 11/12/2026) — bốn tab Tổng quan/Tồn kho/Biến động kho/Doanh thu theo quyền hiện có. Mặc định hôm nay theo Asia/Ho_Chi_Minh; preset 7 ngày gồm hôm nay, tháng này, tùy chỉnh; sáu KPI, số âm, bảng sản phẩm và biểu đồ số bán/trả của trang hiện tại (có ghi rõ phạm vi). Giữ API inclusive dates và công thức doanh thu. |

### Bằng chứng hoàn thiện Return/Reports ngày 11/12/2026

- Khôi phục working tree trên `feature/v1-ui-ux-finalization`, HEAD `be4ab4f`; giữ nguyên UAT-038–054. Hoàn thiện bảng danh sách Return còn sót, tiếp tục draft sau khi quay về danh sách, chặn tạo lại khi create không xác định và tách hẳn các panel Reports khỏi Tổng quan. CSS doanh thu nằm trong `reports.css` đã tracked, không phụ thuộc file mới bị ignore bởi pattern `reports/`.
- Focused regression: `node --test src/features/sales/SalesPage.test.js src/features/reports/RevenueReportPanel.test.js src/app/AppLayout.test.js` đạt 44/44; sau bổ sung case mất phản hồi add-item đã commit và chỉnh tỷ lệ biểu đồ, chạy lại hai class Sales/Revenue đạt 12/12. Tổng evidence hiện hành: AppLayout 33, Sales 9, Revenue 3 = 45 tests khác nhau PASS. Có coverage hai SKU, partial failure, giữ draft qua Quay lại, reconcile dòng đã commit, create chưa xác định, restock vượt số trả, Manager confirm, document-scope deny, empty/error, số tiền lớn, net âm, preset vượt năm và ngày Việt Nam. Không chạy full regression.
- Frontend `npm run build` PASS; `git diff --check` PASS. Không sửa API/backend/migration/RBAC trong đợt UAT-055–059 này; các thay đổi backend của UAT trước được giữ nguyên.
- Chrome thực chạy bằng Playwright local độc lập (connector extension không kết nối được): 1440×1000 và 375×812, cả light/dark; tạo Return hai SKU, xem detail/list, nút Manager confirm, bốn tab và sáu KPI doanh thu, preset 7 ngày. Kiểm tra ảnh thực tế và không có tràn ngang toàn trang; bảng trên mobile cuộn ngang trong vùng riêng. Không có pageerror. API hoàn toàn giả lập, không ghi development DB. 16 ảnh tại `frontend/reports/csm-return-report-*.png`, kết quả `frontend/reports/uat-final-browser.json`; đây là evidence local bị ignore, không đưa vào commit. Script kiểm tra local cũng nằm trong thư mục reports bị ignore.
- Manual evidence **do operator xác nhận** ngày 11/12/2026: Admin tạo tài khoản/validation; Manager danh mục/đối tác/đổi giá; Warehouse nhập hàng/biến động; Sales nhiều SKU tổng 9.170.000 VND, xuất kho/thu từng phần/bàn giao; trả 1 P019, nhập lại 1 đều PASS. Báo cáo ngày đó: gross 9.170.000, return 3.090.000, net 6.080.000 VND; sold 3, returned 1, net 2. Đây là evidence nghiệp vụ trước giao diện Return/Reports mới, không phải manual acceptance UAT-055–059.
- Còn cần operator nghiệm thu hai giao diện mới với backend thật. Khi mất phản hồi create, phải đối chiếu danh sách trước khi tạo phiếu khác; sau reload/đổi trang cũng phải đối chiếu vì tiến độ form chỉ giữ trong phiên component. Không có API idempotent-create mới. Không xác nhận manual PASS cho các bản sửa mới.

UAT-023 và UAT-032/034 vẫn PARTIAL. Đã bổ sung dấu bắt buộc tại một số trường kiểm kê, trả hàng và thu tiền, đồng thời chỉnh thêm thuật ngữ kho và vai trò. Cần kiểm lại các form ít dùng và thông báo nghiệp vụ bằng dữ liệu thực. Ảnh browser lượt này lưu tại `frontend/reports/csm-final-*.png`; số liệu trong ảnh là fixture.

Các kiểm tra giao dịch để nghiệm thu trên môi trường đích: Purchase hủy nháp giữ nguyên tồn; Adjustment hủy đúng owner; SKU đang kiểm kê chặn movement bị cấm và tiếp tục được dùng sau khi hết restriction. `PurchaseWorkflowIT` và `StocktakeWorkflowIT` là bằng chứng automation lịch sử. Dashboard `open-stocktakes` yêu cầu `STOCKTAKE_READ`; `my-adjustments` yêu cầu `ADJUSTMENT_READ` và lọc theo actor. Kiểm tra lại với hai tài khoản Warehouse riêng khi có fixture hợp lệ.


## Hai chỉnh sửa UI cuối — UAT-060/061

Operator xác nhận ngày 11/12/2026: UAT-055–058 manual PASS; tạo phiếu trả nhiều sản phẩm, lưu nháp và hủy thành công, không phát sinh hoàn tiền/biến động kho. Lịch sử hoàn tiền thực tế 3.090.000 VND. UAT-059 light/dark đạt yêu cầu; gross/return/net 9.170.000/3.090.000/6.080.000 VND, sold/returned/net 3/1/2. Xác nhận này thay thế trạng thái chờ manual của checkpoint Return/Reports trước; vẫn giữ hạn chế phục hồi form sau reload đã ghi ở trên.

| Case | Trạng thái và bằng chứng |
|---|---|
| UAT-060 | VERIFIED AUTOMATED / PENDING MANUAL — chú thích nhỏ cạnh label ở toàn bộ date/datetime-local inputs, luôn hiện khi có giá trị: “định dạng theo trình duyệt; có thể chọn bằng lịch”. Không suy ra thứ tự native từ JS locale, không hardcode mm/dd/yyyy. Giữ nguyên native picker, timezone và range contract. TextInput tự áp dụng cho cả hai loại; nhãn native riêng tại Sales/Purchasing/Inventory/Revenue dùng chung DateFormatHint. |
| UAT-061 | VERIFIED AUTOMATED / PENDING MANUAL — vùng Inbox nổi bật đầu Sales, icon/chevron/hover/focus/expanded; bảng DocumentCode, người lập, ngày tạo, StatusBadge và nút Mở đơn. DRAFT mặc định, bốn bộ lọc, phân trang server/reset trang, loading/error/empty. Badge dùng totalElements DRAFT chính xác, không dùng số dòng trang. Bộ lọc khác đọc thêm trang DRAFT size=1, không tải toàn bộ và không polling. Mở đúng orderId/returnId, tự mở chi tiết và scroll; không tự xác nhận. Confirm/cancel kích hoạt refresh Inbox và tổng chờ. Giữ gate RETURN_READ + RETURN_CONFIRM. |

Focused tests đã chạy: ReturnInbox.test.js 4/4, SalesPage.test.js 11/11, RevenueReportPanel.test.js 3/3, InventoryPage.test.js 10/10, PurchasePage.test.js 4/4 — tổng 32 tests khác nhau PASS (tái sử dụng kết quả không bị thay đổi). Bao gồm nhãn ngày có giá trị, totals khác số dòng, tất cả bộ lọc, server pagination, đúng đơn/phiếu, không mutation khi mở, confirm/cancel refresh, deny khi thiếu một trong hai quyền, empty/error/retry. Frontend production build PASS; git diff --check PASS.

Chrome local/Playwright với API giả lập: 1440×1000 và 375×812, light/dark, mở/thu Inbox, Tất cả với ba badge trạng thái, count DRAFT chính xác, mở đúng chi tiết phiếu và nút xác nhận. Đã xem ảnh thực tế, sửa cột mã đơn bị bó hẹp trên mobile; bảng cuộn ngang nội bộ, không tràn ngang toàn trang, không pageerror. Evidence local: frontend/reports/csm-inbox-*.png (8 ảnh), uat-inbox-browser.json. Không truy cập/ghi development DB. UAT-060/061 mới vẫn chờ operator manual acceptance.

Giới hạn API hiện hành: Inbox không trả totalRefundAmount, do đó không bịa giá trị hoàn trên bảng; xem giá trị thật trong chi tiết đã tải từ endpoint hiện có. Số chờ chỉ tải khi người dùng mở Inbox hoặc sau transition; khi chưa tải không hiện số giả. Không có Notification, API mới, background polling, backend, migration hoặc policy changes trong gói này.


## UAT-062 — Kiểm kê và điều chỉnh (11/12/2026)

Operator xác nhận **manual UAT-060/061: 6/6 PASS**, đồng thời ghi nhận nghiệm thu Warehouse ngày 11/12/2026. Xác nhận này không phải nghiệm thu các thay đổi UAT-062 bên dưới.

| Case | Thay đổi thực tế / trạng thái |
|---|---|
| UAT-062 | IMPLEMENTED / NOT TESTED — dùng chung mapping màu badge (hoàn tất/duyệt xanh lá, chờ vàng, đang kiểm kê xanh dương, hủy/từ chối đỏ), tách trạng thái khỏi tiêu đề, summary grid, action bar, dấu bắt buộc cạnh label; bỏ dấu sao cột chỉ đọc. DELTA đổi thành Số lượng điều chỉnh; số dương/âm có dấu và màu, zero trung lập. Làm nổi bật lý do từ chối, lý do hủy và mã kiểm kê lại. |
| UAT-062 — chọn sản phẩm | IMPLEMENTED / NOT TESTED — dùng balances API hiện có: lấy đủ các trang sản phẩm active có balance, loại SKU còn restriction qua stocktake detail; tìm SKU/tên trên toàn bộ tập đã tải, phân trang hiển thị 20, checkbox giữ lựa chọn qua tìm/trang. Hiện tồn hiện tại, danh sách đã chọn và bỏ chọn; vùng cuộn giới hạn chiều cao, cảnh báo khóa SKU. Không thay đổi snapshot/locking phía server. |
| UAT-062 — đề xuất | IMPLEMENTED / NOT TESTED — lấy đủ trang stocktakes/adjustments, loại mọi đề xuất chưa CANCELLED theo guard hiện tại; chỉ chọn stocktake PENDING_APPROVAL đã đếm đủ và có variance. Hiện tổng đủ điều kiện sau khi tải hoàn tất, empty/error/loading; preview các dòng chênh lệch chỉ đọc gồm tồn ban đầu, số đếm, delta. Backend vẫn kiểm tra dưới khóa lúc lưu; 409 tải lại danh sách. Warehouse vẫn hủy đề xuất PENDING của mình theo permission/ownership cũ. |

Mã phiếu vẫn nhập thủ công theo API hiện hành, có placeholder KK-20261211-001 / DC-20261211-001 / mã kiểm kê lại. Không đổi backend để tự sinh; giữ nguyên kiểm tra trùng và mã lịch sử. UI eligibility là dữ liệu tại lần tải, không phải snapshot transaction: server vẫn là authority khi có thay đổi đồng thời. Do API chưa có query eligibility chuyên biệt, bộ chọn đọc các trang metadata/balances và detail cần thiết trước khi tìm/lọc; có thể chậm với dữ liệu lớn. Không thêm endpoint, polling, notification hoặc grant.

Theo yêu cầu operator: **không chạy tests, build hay browser verification UAT-062**; dồn kiểm chứng vào full regression cuối. Không ghi PASS UAT-062. Giữ nguyên các giới hạn phục hồi draft, browser fixture và scope kiểm thử trước đây. Không sửa migration, state machine, policy tài chính, inventory writer hoặc development DB.
