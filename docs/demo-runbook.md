# CSM V1 — Demo cô lập trên Windows

Demo dùng MySQL riêng trên Windows, với datadir và named pipe riêng, TCP MySQL tắt. Backend và frontend chỉ nghe trên loopback. Dùng trên máy phát triển cá nhân.

## 1. Chuẩn bị và chạy

Cần JDK 21, Node.js theo `frontend/package.json`, Python 3.12 và MySQL Server 8.0 cài sẵn trên máy. Dùng Maven wrapper để build. Chạy từ thư mục gốc của repository.

```powershell
Push-Location backend
.\mvnw.cmd package
if ($LASTEXITCODE -ne 0) { throw 'Backend build failed' }
Pop-Location

Push-Location frontend
npm ci
if ($LASTEXITCODE -ne 0) { throw 'Frontend install failed' }
npm run build
if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed' }
Pop-Location

python scripts/demo/demo.py start
```

Lần đầu, nhập một mật khẩu riêng cho bốn tài khoản demo. Đầu vào bị ẩn và DB chỉ lưu BCrypt. JDBC password của tài khoản ứng dụng được sinh lại mỗi lần start và truyền riêng cho tiến trình backend. Không lưu secret vào repository hay dòng lệnh.

Giữ terminal start mở. Khi thấy `Demo running`, truy cập **http://127.0.0.1:15174**. Health backend là **http://127.0.0.1:18082/api/health**. Nếu cổng hoặc đường dẫn cài đặt khác:

```powershell
$env:CSM_MYSQL_HOME = 'C:\Program Files\MySQL\MySQL Server 8.0'
$env:CSM_DEMO_BACKEND_PORT = '18082'
$env:CSM_DEMO_FRONTEND_PORT = '15174'
python scripts/demo/demo.py start
```

Từ terminal khác, tại thư mục gốc:

```powershell
python scripts/demo/demo.py status
python scripts/demo/demo.py stop
python scripts/demo/demo.py status
```

Stop xác nhận supervisor đã dừng và giữ nguyên dữ liệu. Start lần sau dùng lại tài khoản và chứng từ đã ghi. Logs và datadir nằm trong `%LOCALAPPDATA%\CSM-Demo-V1`. Nếu thấy `Previous initialization was incomplete`, giữ nguyên thư mục đó để kiểm tra `mysql-initialize.log` hoặc `bootstrap.log`. Khi cần demo mới, dừng supervisor và đổi tên thư mục demo cũ để giữ bản lưu, sau đó start lại.

## 2. Dữ liệu và quyền

- `warehouse.demo`: chọn SKU, tạo phiếu, nhập số đếm, tạo/hủy đề xuất của mình.
- `manager.demo`: đọc, duyệt hoặc từ chối đề xuất của người khác, xem Revenue và lọc kỳ.
- `sales.demo` và `admin.demo`: dùng để kiểm tra từ chối truy cập kho. Admin không có wildcard.

Seed có bốn sản phẩm `DEMO-1` đến `DEMO-4`, mỗi SKU có tồn ban đầu 10. Demo chỉ bật Stocktake/Adjustment và Revenue sau khi kiểm tra đúng grant đã ghi. Payment tắt; Revenue có thể trả kỳ rỗng khi chưa có writer Sales/Returns. Thử kiểm kê khớp, duyệt số đếm lệch, Reject rồi đếm lại, và Cancel rồi tạo đề xuất thay thế.

## 3. Phạm vi migration

Demo chạy **V1, V12, V13–V15** bằng Flyway trên `csm_demo`. History lưu đúng năm version đã chạy. V13–V15 dùng payload release thật; grant `WAREHOUSE_STAFF:PRODUCT_READ` duy nhất được seed riêng cho picker theo mapping V5. Schema demo không đại diện cho toàn bộ history V1–V15.

V2–V5 xác minh JDBC URL, schema và thứ tự history của rollout chính thức. V6–V11 tiếp tục xác minh history và checksum trước mỗi stage. Quy trình chính thức là V1, từng runner/phase V2–V11, runner V12 rồi runner V13–V15 trên đúng đích đã được operator phê duyệt. Các guard này ngăn kiểm chứng toàn chuỗi dưới giới hạn không truy cập `computer_store_dev`. Giữ nguyên migration lịch sử, không thay URL giả hoặc ghi history thủ công. [Tài liệu rollout quyền](authorization-runtime-permission-rollout.md).

## 4. Handoff TV2

- **Payment/Refund:** Payment chỉ trên đơn tự lập. Sales detail gắn PaymentPanel với ID dạng chuỗi và capabilities thật. Giữ retry key theo đơn. Cancel/Return khóa order trước, xác minh actor và scope, rồi gọi `refundForCancellation` hoặc `refundForReturn` trong transaction của caller. `REFUND_CREATE` còn deny, và Refund không có API độc lập.
- **Inventory:** Dùng `applyPurchaseIn`, `applySaleOut`, `applySaleCancel`, `applyReturnIn` trong transaction của chứng từ. Khóa balance theo product ID tăng, kiểm tra restriction sau khóa, ghi balance và ledger cùng transaction. Không gọi Return movement khi restock bằng 0.
- **P07 Return:** Lịch Việt Nam, ngày hoàn tất là ngày 1, cutoff 00:00 ngày thứ 8 và không bao gồm thời điểm cutoff. Chuyển mốc sang UTC để so sánh trong transaction.
- **DEP-008:** Ghi `completed_at` và `confirmed_at` UTC từ writer thật. Đối soát kỳ bán, kỳ trả và kỳ hoàn riêng. Hàng trả giảm doanh thu đúng một lần, cash refund chỉ đổi số liệu dòng tiền.
