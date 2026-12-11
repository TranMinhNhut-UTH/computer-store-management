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

Các kiểm tra giao dịch để nghiệm thu trên môi trường đích: Purchase hủy nháp giữ nguyên tồn; Adjustment hủy đúng owner; SKU đang kiểm kê chặn movement bị cấm và tiếp tục được dùng sau khi hết restriction. `PurchaseWorkflowIT` và `StocktakeWorkflowIT` là bằng chứng automation lịch sử. Dashboard `open-stocktakes` yêu cầu `STOCKTAKE_READ`; `my-adjustments` yêu cầu `ADJUSTMENT_READ` và lọc theo actor. Kiểm tra lại với hai tài khoản Warehouse riêng khi có fixture hợp lệ.
