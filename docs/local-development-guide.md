# Chạy CSM development/UAT trên Windows

Các lệnh chạy tại thư mục clone repository, không phụ thuộc đường dẫn máy cá nhân. Đây là development `computer_store_dev`, khác persistent demo trong [demo-runbook](demo-runbook.md).

## Điều kiện

- Windows PowerShell 5.1+ hoặc PowerShell 7, JDK 21 (`java -version`, `javac -version`). Maven Wrapper trong `backend`; lần đầu cần Internet tải dependencies.
- Node.js `^22.22.2 || ^24.15.0 || >=26.0.0`, npm (`node -v`, `npm.cmd -v`).
- Python 3.10+ (`python --version`) cho seed; không cần pip packages.
- MySQL 8.0 trên **127.0.0.1:3306/computer_store_dev**; V1–V20 SUCCESS đúng checksum. Có `app_user.session_version` và bảng `inventory_adjustment_rejection`. Rollout là thao tác riêng, không phải startup.
- MySQL credentials và employee credentials CSM là hai loại khác nhau. Admin/Manager hiện có được giữ nguyên; không có password mặc định trong scripts.

## Backend — terminal 1

```powershell
.\scripts\dev\start-backend.ps1 -Build
```

`-Build` chạy Maven package **có tests**, sau đó dùng JAR vừa build. Nếu test cần native MySQL, cấu hình tools theo CI/test conventions. Rebuild sau thay đổi source/pull. Với JAR hiện tại đã build:

```powershell
.\scripts\dev\start-backend.ps1
```

Nhập MySQL username và password qua secure prompt. Script cố định `DB_URL=jdbc:mysql://127.0.0.1:3306/computer_store_dev`, cấp `DB_USERNAME`/`DB_PASSWORD` qua environment trong process, khôi phục environment khi thoát. Không dùng password trong CLI/files/logs. Không chạy với PowerShell transcript hoặc chia sẻ raw terminal logs.

Script kiểm tra target/history/schema read-only trước startup, bind loopback 8080, Flyway **false**, Hibernate **validate**. Bốn cấu hình local: `csm.staff-management.enabled`, `csm.payment.enabled`, `csm.revenue-reports.enabled`, `csm.inventory-workflows.enabled` đều `true`. Production defaults và grants không đổi. Không load cấu hình Staff/demo cũ: gates truyền rõ vào process hiện tại.

## Frontend — terminal 2

```powershell
.\scripts\dev\start-frontend.ps1 -Install
```

`-Install` chạy `npm ci`. Restart khi lockfile không đổi:

```powershell
.\scripts\dev\start-frontend.ps1
```

Mở <http://localhost:5173>, đăng nhập account CSM hiện có. ADMIN quản lý Staff, không phải wildcard nghiệp vụ. MANAGER có scope theo grants server.

## Kiểm tra, dừng, restart

```powershell
Invoke-RestMethod 'http://127.0.0.1:8080/api/health'
Invoke-RestMethod 'http://localhost:5173/api/health'
```

Cả hai trả `Computer Store API is running`. Kiểm tra đăng nhập/navigation theo role. `Ctrl+C` tại từng terminal để dừng process của script; chạy lại lệnh và nhập credentials để restart. Không đóng MySQL service hoặc kill tất cả Java processes.

## Dữ liệu mẫu

Đọc [seed README](../scripts/seed/README.md), giữ backend/frontend chạy. Đóng các cửa sổ/người dùng đang ghi dữ liệu; giữ quiescent đến khi seed/đối soát xong. Terminal 3:

```powershell
.\scripts\seed\seed-uat.ps1
.\scripts\seed\seed-uat.ps1 -Apply
```

Lệnh đầu kiểm tra dataset offline. Lệnh sau kiểm tra backend đúng launcher/target, V1–V20 và grants, tạo backup post-V20 ngoài Git, rồi tạo dữ liệu qua API. Nhập DB password một lần trong lượt seed; employee passwords nhập riêng ở hidden prompt. MySQL credentials không truyền sang Python/API runner. Không reset account hay tự cấp quyền.

## Lỗi thường gặp

| Hiện tượng | Cách xử lý |
| --- | --- |
| Java release/classpath sai | Dùng JDK 21; kiểm tra `backend\mvnw.cmd -v`; chạy lại `-Build`. |
| Port 8080/5173 đã dùng | `Get-NetTCPConnection -State Listen -LocalPort 8080,5173`; dừng đúng process từ terminal sở hữu. |
| DB access/target/history/schema FAIL | Dừng. Kiểm tra service/credentials và rollout evidence; không đổi URL hoặc bật Flyway để vượt guard. |
| UI/API 403 hoặc seed thiếu grants | Đối chiếu role/permission thiếu với policy/rollout. Không thêm ADMIN wildcard hoặc sửa grants bằng seed. |
| Launcher attestation mismatch | Dừng backend cũ, rebuild nếu source đổi, chạy script mới; không sửa attestation thủ công. |
| Seed gián đoạn | Giữ backup/manifest; đọc trạng thái rồi dùng `-Apply -Resume`. Outcome tạo chứng từ không rõ sẽ BLOCK, cần đối chiếu read-only. |

## Startup khác provisioning/migrations

Startup không chạy seed, provisioning hoặc migration. Seed chỉ tạo account mẫu mới qua Staff API với ADMIN có quyền. Bootstrap account đầu tiên là CLI riêng. Không chạy lại controlled V2–V20 hoặc giả history. Mismatch cần rollout riêng với target guard, backup/restore và approval phù hợp. Không dùng script local như cấu hình production.

V19 rollout là thao tác riêng, không chạy bằng startup/seed: xem [runtime reconciliation](runtime-permission-reconciliation.md).

Final V1: [rollout V19→V20](final-v1-authorization-rollout.md).
