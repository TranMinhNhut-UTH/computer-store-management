# CSM V1 — Demo tích hợp cô lập trên Windows

Demo-ready được kiểm tra trên MySQL riêng: datadir và named pipe riêng, TCP MySQL tắt, schema `csm_demo`, BE/FE chỉ nghe loopback. Không truy cập `computer_store_dev`. Demo không thay acceptance của môi trường đích.

## 1. Build và start

Cần JDK 21, Node theo `frontend/package.json`, Python 3.12 và MySQL Server 8.0. Chạy PowerShell tại repository. Build không truy cập DB development; integration tests dùng MySQL disposable riêng.

```powershell
Push-Location backend
.\mvnw.cmd -B '-Dcsm.mysql.home=C:\Program Files\MySQL\MySQL Server 8.0' '-Dtest=*Test,*Tests,*TestCase,*IT' package
if ($LASTEXITCODE -ne 0) { throw 'Backend verification failed' }
Pop-Location
Push-Location frontend
npm ci
node --test
if ($LASTEXITCODE -ne 0) { throw 'Frontend tests failed' }
npm run build
if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed' }
Pop-Location

# Dùng state riêng, giữ nguyên các demo cũ. Cùng giá trị trong mọi terminal start/status/stop/smoke.
$env:CSM_DEMO_STATE = Join-Path $env:LOCALAPPDATA 'CSM-Demo-Integrated-V1'
$env:CSM_MYSQL_HOME = 'C:\Program Files\MySQL\MySQL Server 8.0'
python scripts/demo/demo.py start
```

Lần đầu nhập mật khẩu demo riêng 12–72 UTF-8 bytes, đầu vào ẩn. BCrypt lưu trong DB; application DB password sinh mỗi start và truyền qua môi trường child process, không ghi vào Git/CLI arguments. Giữ terminal supervisor mở. Lần sau dùng lại password tài khoản đã tạo, không seed lại users hoặc chứng từ.

Kỳ vọng `Demo running at http://127.0.0.1:15174`; backend health `http://127.0.0.1:18082/api/health`. Có thể đặt `CSM_DEMO_BACKEND_PORT`/`CSM_DEMO_FRONTEND_PORT` nếu cổng bận; script không dừng process khác. Nếu bootstrap fail: đọc `bootstrap.log`/`backend.log` trong state, giữ datadir/history; không reset hoặc chạy production runner để chữa lỗi. Khởi tạo dở phải được điều tra trước retry; có thể chọn state mới, giữ bản cũ.

## 2. Status, stop, restart và persistence

Terminal thứ hai, cùng repository và cùng `CSM_DEMO_STATE`:

```powershell
$env:CSM_DEMO_STATE = Join-Path $env:LOCALAPPDATA 'CSM-Demo-Integrated-V1'
python scripts/demo/demo.py status
python scripts/demo/demo.py stop
python scripts/demo/demo.py status
python scripts/demo/demo.py start
```

Status báo healthy; stop giải phóng cổng và giữ data; start kiểm tra actual history/checksums/grants trước bật gate. Không tạo lại documents/password. Kiểm tra cùng mã Purchase/Sale/Return/Stocktake sau restart. `cls` chỉ xóa màn hình; terminal mới cần đặt lại biến state. Supervisor chỉ dừng child của chính nó, không dừng BE/FE workspace khác.

Phiên acceptance tự động 06/12 dùng state `CSM-Demo-Integrated-20261206`, cùng URL mặc định. Đặt `CSM_DEMO_STATE` đúng tên này để status/stop/restart phiên đó. Mật khẩu demo của phiên tự động được mã hóa DPAPI trong `operator-password.dpapi` tại state, không phải secret production và không nằm trong Git. Chỉ Windows user đã tạo file giải mã được; có thể chạy HTTP smoke mà không in mật khẩu:

```powershell
$env:CSM_DEMO_STATE = Join-Path $env:LOCALAPPDATA 'CSM-Demo-Integrated-20261206'
$demoSecret = ConvertTo-SecureString ((Get-Content (Join-Path $env:CSM_DEMO_STATE 'operator-password.dpapi') -Raw).Trim())
([System.Net.NetworkCredential]::new('', $demoSecret)).Password | python scripts/demo/smoke.py
```

Để demo UI với mật khẩu do mình chọn, stop phiên hiện tại rồi dùng state mới theo mục 1; không reset dữ liệu cũ. Lệnh smoke trên có ghi thêm chứng từ demo như mục 4.

## 3. Tài khoản, dữ liệu và quyền

- `admin.demo`: Staff, ch? ??c Vai tr? & ph?n quy?n v? INVENTORY_READ; không có quyền Sales/Payment/Return nghiệp vụ.
- `manager.demo`: Catalog/Partners (g?m Customer deactivate), Reports, Payment/Refund read và Sales/Return chéo chứng từ; confirm Return kể cả tự lập; duyệt/từ chối Adjustment.
- `sales.demo`: Customer, Refund read own-order/own-return, Sales/Payment trên đơn tự lập; Return đề xuất/sửa/hủy trên đơn và phiếu tự lập, không confirm.
- `warehouse.demo`: Purchasing, Inventory/ledger, Stocktake và đề xuất/hủy Adjustment của mình. Không seed RETURN_READ cho Warehouse: source Return scope hiện chỉ nhận Manager/Sales và chưa có projection kho riêng được nghiệm thu; không mở capability chưa hoạt động.

Seed gồm Category, Supplier, Customer và bốn SKU `DEMO-1`–`DEMO-4`, opening balance 10/SKU; không seed Purchase/Sale/Payment/Return/Refund thay acceptance. Reference grants dùng mapping đã duyệt, không wildcard. Bootstrap đối chiếu **toàn bộ** grants thực với expected trước bật Payment/Staff/Revenue/Inventory workflows. Production defaults không đổi.

## 4. HTTP acceptance — có ghi dữ liệu demo

```powershell
$env:CSM_DEMO_STATE = Join-Path $env:LOCALAPPDATA 'CSM-Demo-Integrated-V1'
python scripts/demo/smoke.py
```

Nhập cùng password demo. Script xác minh datadir/named pipe/TCP-off rồi tạo Purchase/Sale/Return/Stocktake/Adjustment qua API, không fixture chứng từ SQL. Chạy lại tạo thêm chứng từ demo. Kỳ vọng bốn role identity/capabilities và các module PASS; expectedStock = actualStock. JSON không chứa cookie/CSRF/password, lưu tại state ngoài Git. Nếu fail: dừng acceptance, kiểm tra HTTP path/status, không tự retry mutation; dữ liệu đã commit trước lỗi vẫn tồn tại.

Browser: đăng nhập từng role, mở Sales detail để thấy PaymentPanel, thu từng phần rồi đủ, retry khi mất response; Manager Complete đơn Sales còn nợ rồi thu đủ và confirm Return. Kiểm tra Reports ngày Việt Nam, Warehouse Purchasing/Stocktake/Adjustment, Admin Staff và deny Sales. Kiểm tra 1440px/375px, sáng/tối. Không kết luận browser mutation PASS từ API tests.

## 5. History và môi trường đích

Demo Flyway chạy **V1, V12–V18 SQL thật và V19/V20/V21 Java migrations thật**; 11 history rows, không có V2–V11. Checksums V19 `-1747038565`, V20 `-63371400`, V21 `-1557248784`; full catalog 64 codes, 61 runtime permissions / 85 grants. V16–V18 checksums: `886683154`, `781752451`, `878907841`. Demo cũ V1/V12–V15 được upgrade bằng SQL V16–V18 rồi kiểm tra grants, không ghi history thủ công. Reference grants Catalog/Staff seed riêng; 17 foundational pairs đi qua V19, không giả V2–V11 đã chạy. Demo cũ V18 nhận V19–V21 khi resume; không dùng production runner hoặc giả history.

Không dùng production runner trên demo: V2–V11 có target/history guard riêng. Target vẫn cần [checklist V1–V18](target-migration-checklist.md), backup/restore, rollout approval và actual grants. Không sửa migration lịch sử, giả URL, baseline/repair để vượt guard. V16/V17 đã applied nhưng V18 pending cần quy trình chặng còn thiếu riêng, không chạy lại runner yêu cầu cả ba PENDING.

## 6. Handoff và giới hạn

[Contract Sales/Return](sales-return-authorization.md): order lock → payment IDs tăng → balance product IDs tăng; READ_COMMITTED; RefundService cùng transaction caller, zero bỏ riêng refund gate. Return requires fully-paid/P07 và chỉ Manager confirm. Không Refund API độc lập. [Evidence tích hợp](integrated-release-acceptance.md) tách HTTP/MySQL deterministic, browser và target runtime.

Demo chỉ dùng trên máy phát triển cá nhân, root bootstrap nội bộ named pipe; không deploy profile/accounts ra production. Target chưa có rollout/acceptance riêng thì giữ gate tương ứng tắt. Không đánh dấu toàn bộ release hoặc hồ sơ nộp DONE từ demo.

Final V1: [rollout V19→V20](final-v1-authorization-rollout.md). UAT Phase 1 V21: [runbook](uat-phase1-runbook.md).
