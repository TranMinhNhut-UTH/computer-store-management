# Computer Store Management (CSM) V1

[![CSM CI](https://github.com/TranMinhNhut-UTH/computer-store-management/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/TranMinhNhut-UTH/computer-store-management/actions/workflows/ci.yml)

CSM là ứng dụng web nội bộ dành cho cửa hàng linh kiện và phụ kiện máy tính. V1 hướng đến mô hình một cửa hàng, một kho, với danh mục, đối tác, tài khoản nhân viên và báo cáo hỗ trợ các luồng nhập hàng, tồn kho và bán hàng.

## Công nghệ và kiến trúc

- **Backend:** Java 21, Spring Boot 4.1.1, Spring MVC, Spring Security và Maven Wrapper. REST API trả JSON, sử dụng DTO và kiểm tra quyền trên server.
- **Frontend:** React 19, Vite 8 và JavaScript/JSX. Giao diện dùng chung các thành phần form, bảng, phân trang và hỗ trợ giao diện sáng/tối.
- **Dữ liệu:** MySQL 8.0, Spring Data JPA/Hibernate cho persistence, JDBC cho truy vấn báo cáo và Flyway cho migration có kiểm soát.

Backend là một ứng dụng triển khai chung, chia module theo nghiệp vụ. Controller nhận yêu cầu HTTP, service xử lý quyền và quy tắc nghiệp vụ, repository truy cập dữ liệu. Frontend giao tiếp qua `/api`. Trong môi trường phát triển, Vite chuyển tiếp các yêu cầu này đến backend để giữ luồng cookie phiên và CSRF cùng origin.

## Chức năng V1

| Đã triển khai trong mã nguồn | Phạm vi |
| --- | --- |
| Xác thực nhân viên | Đăng nhập, đăng xuất, đổi mật khẩu, BCrypt, phiên HTTP và CSRF. Phiên hết hạn sau 30 phút không hoạt động hoặc 8 giờ từ lúc đăng nhập. Khóa tài khoản, thay đổi vai trò hoặc đổi mật khẩu thu hồi các phiên cũ sau khi giao dịch commit. |
| Danh mục và sản phẩm | Tra cứu, tạo, chỉnh sửa và ngừng sử dụng. Giá có quyền riêng; Product và balance 0 tạo atomic. Stock panel dùng `INVENTORY_READ`, độc lập gate báo cáo MANAGER. |
| Nhà cung cấp và khách hàng | Tra cứu, tạo và chỉnh sửa hồ sơ. Nhà cung cấp có thao tác ngừng sử dụng; Manager có CUSTOMER_DEACTIVATE riêng cho khách hàng, giữ lịch sử và chặn chọn inactive cho giao dịch mới. Chi tiết khách hàng hỗ trợ điện thoại, email, địa chỉ và ghi chú tùy chọn theo quyền. |
| Quản lý tài khoản nhân viên | Danh sách, tạo và sửa tài khoản, gán vai trò, khóa và mở khóa. Cần cấu hình bật riêng và các quyền ADMIN đã được áp dụng. |
| Vai trò & phân quyền | ADMIN xem catalog 60 codes, policy Final V1 và actual grants; không chỉnh role/grants hoặc xem secrets. |
| Đọc hoàn tiền | Manager cross-order; Sales own-order/own-return, projection số tiền/chứng từ trong Sales/Return detail; không có refund mutation độc lập. |
| Báo cáo | Tổng hợp danh mục, sản phẩm và đối tác, tồn hiện tại, tồn thấp, hết hàng và lịch sử biến động đã ghi nhận. Báo cáo chỉ đọc và yêu cầu vai trò MANAGER cùng các quyền đọc cần thiết. |
| Purchasing và Inventory | Purchase Draft/Confirm, nhập kho, balance và ledger có truy nguồn; khóa và rollback transaction. |
| Sales, Payment và Returns | Draft/Confirm/Complete/Cancel, thu từng phần/đủ và retry, Return do Sales lập và Manager xác nhận; refund và kho atomic. PaymentPanel nằm trong Sales detail, không có API Refund độc lập. |
| Stocktake và Adjustment | Snapshot/đếm, đề xuất, duyệt, từ chối/kiểm kê lại và hủy theo scope; restriction SKU và movement trong transaction. |
| Revenue Reports | Gross/return/net revenue và sold/returned/net quantity từ writer Sales/Return thật, kỳ Việt Nam và UTC. Cash refund không trừ doanh thu lần thứ hai. |

Các luồng tích hợp trên có kiểm chứng HTTP/MySQL cô lập; xem [evidence tích hợp](docs/integrated-release-acceptance.md). Môi trường đích cần history/grants đúng V1–V21, backup/restore và acceptance riêng. Xem [checklist deploy V1](docs/v1-deployment-checklist.md) và [trạng thái UAT](docs/uat-findings.md).

## Vai trò và quyền

| Vai trò | Phạm vi tiêu biểu theo quyền đã cấp |
| --- | --- |
| `ADMIN` | Quản lý tài khoản nhân viên khi tính năng được bật và có các quyền `EMPLOYEE_*`. |
| `MANAGER` | Quản lý danh mục, sản phẩm và nhà cung cấp, đọc hồ sơ khách hàng, xem báo cáo với đủ quyền đọc. |
| `SALES_STAFF` | Đọc danh mục và sản phẩm, tạo và sửa hồ sơ khách hàng. |
| `WAREHOUSE_STAFF` | Đọc danh mục, sản phẩm và nhà cung cấp. Các quyền của luồng kho phụ thuộc rollout tương ứng. |

Backend kiểm tra quyền cụ thể cho từng thao tác. Giao diện chỉ hiển thị các thao tác phù hợp với quyền do server cung cấp. Vai trò ADMIN không mặc nhiên có quyền nghiệp vụ. Xem [ma trận quyền](docs/authorization-permission-matrix.md).

Policy Sales/Return đã duyệt 05/12/2026: Manager xử lý chéo chứng từ, thu tiền và xác nhận Return (kể cả phiếu tự lập); Sales chỉ thao tác đơn/phiếu mình lập, không xác nhận Return. [Grants V16–V18 và tích hợp TV2](docs/sales-return-authorization.md) đã kiểm chứng cô lập, vẫn cần rollout/acceptance trên môi trường đích.

## Chạy trên máy phát triển

Chuẩn bị JDK 21, Node.js `^22.22.2 || ^24.15.0 || >=26.0.0`, npm, Python 3.10+ và MySQL 8.0 tại `127.0.0.1:3306`. Dùng Maven Wrapper có sẵn. Database `computer_store_dev` phải có **V1–V21 SUCCESS đúng checksum** và tài khoản CSM hiện có; startup không tự tạo schema, account hoặc grants.

Mở hai PowerShell terminal tại thư mục clone của repository:

```powershell
# Terminal 1: lần đầu hoặc sau khi cập nhật backend; nhập MySQL credentials ẩn
.\scripts\dev\start-backend.ps1 -Build
```

```powershell
# Terminal 2: lần đầu hoặc khi package-lock thay đổi
.\scripts\dev\start-frontend.ps1 -Install
```

Khởi động lại bằng các lệnh trên **bỏ `-Build` / `-Install`** khi artifact/dependencies vẫn phù hợp source. Backend kiểm tra read-only target/history, giữ Hibernate `validate`, Flyway tắt và bật bốn gates Staff/Payment/Revenue/Inventory workflows chỉ trong process local. Production defaults không đổi.

Mở <http://localhost:5173>, đăng nhập bằng employee account hiện có. Backend health: <http://127.0.0.1:8080/api/health>. `Ctrl+C` dừng từng terminal; không xóa dữ liệu.

Dữ liệu mẫu UAT được tạo bằng API và có backup bắt buộc, không reset dữ liệu cũ:

```powershell
# Terminal 3: dry-run offline, không credentials/DB/HTTP
.\scripts\seed\seed-uat.ps1
# Sau khi đọc hướng dẫn và dừng các thao tác ghi khác:
.\scripts\seed\seed-uat.ps1 -Apply
# Chỉ khi cần tiếp tục lần đã gián đoạn, giữ nguyên prefix/manifest:
.\scripts\seed\seed-uat.ps1 -Apply -Resume
```

Xem [local development](docs/local-development-guide.md) và [dataset/seed safety](scripts/seed/README.md). Dataset gồm 6 employee actors (2 account cũ + 4 mới), 8 categories, 40 products, 6 suppliers, 20 customers và chứng từ thật từ workflow API. Password nhập tại terminal, không có password mặc định trong Git.

### Lưu ý cơ sở dữ liệu

[V19 runtime reconciliation và lệnh rollout](docs/runtime-permission-reconciliation.md): bổ sung 11 codes / 17 foundational pairs; không tự migrate bằng startup/seed.

- Khi chạy ứng dụng, giữ Flyway ở trạng thái tắt và Hibernate ở `ddl-auto=validate`. V21 hiện hành có checksum `-1557248784`, catalog 64 codes, 61 runtime permissions và 85 grants (ADMIN 9, MANAGER 40, SALES_STAFF 20, WAREHOUSE_STAFF 16). Operator đã xác minh development ở V21 trước đây. Rollout production còn cần xác minh riêng.
- Nếu schema thiếu migration hoặc lịch sử không khớp, dừng khởi động và đối chiếu runbook. Việc áp dụng migration là bước riêng, cần xác minh đích, lịch sử, backup và các điều kiện của runbook trước khi thực thi.
- Giữ thông tin kết nối trong môi trường tiến trình. Dùng CLI riêng khi cần cấp tài khoản phát triển. Xem [runbook V12](docs/session-revocation-rollout.md), [rollout phân quyền](docs/authorization-runtime-permission-rollout.md) và [hướng dẫn cấp ADMIN đầu tiên](docs/local-admin-bootstrap.md).

## Cấu trúc repository

| Đường dẫn | Nội dung |
| --- | --- |
| [`backend/`](backend/) | Spring Boot, cấu hình, mã nguồn theo module và kiểm thử backend. |
| [`frontend/`](frontend/) | React/Vite, với màn hình trong `src/features/`, API client trong `src/api/` và thành phần dùng chung trong `src/components/`. |
| [`docs/`](docs/) | Yêu cầu, thiết kế, hợp đồng API, runbook và tracker. |

Tài liệu chính gồm [phạm vi V1](docs/project-scope.md), [yêu cầu](docs/requirements.md), [thiết kế dữ liệu](docs/database-design.md), [quy ước backend](docs/backend-conventions.md) và [design system frontend](docs/frontend-design-system.md).

## CI, API acceptance và artifacts

- [Postman/Newman](postman/README.md): import collection/environment không chứa secrets; chỉ chạy mutation suite trên demo/test đã xác minh cô lập. Runner tạo CLI/JSON/JUnit reports đã loại password/cookies/CSRF. Không dùng raw Newman JSON làm artifact.
- Push `main`, PR vào `main` hoặc `workflow_dispatch` chạy [CSM CI](.github/workflows/ci.yml). Backend Windows/JDK 21 chạy toàn bộ unit + native disposable MySQL IT, không bỏ IT vì launcher named pipe. Frontend Linux/Node 24.20.0 dùng Vitest điều phối **toàn bộ suite node:test hiện có**, xuất cả JUnit Vitest và JUnit từng test, rồi build production.
- API job Linux dùng MySQL 8.0.46 service riêng và bootstrap có target guard/actual grants, chạy Newman với tài khoản/password ngẫu nhiên. History thực tế V1/V12–V21; V2–V11 không có trong history của fixture CI.
- Trong trang Actions → run → Artifacts: `backend-test-reports`, `frontend-test-reports`, `newman-reports`. Chỉ khi backend/frontend/API đều PASS mới có `csm-release-candidate` gồm backend JAR và frontend dist. `*-build-input` là artifact trung gian cho CI, không phải bản phát hành đã nghiệm thu.
- CI kiểm thử và đóng gói; **chưa có CD/deploy tự động**, chưa tạo GitHub Release theo tag. Rollout môi trường thật vẫn cần approval, backup/restore và acceptance riêng. Workflow dùng `contents: read`; không có quyền ghi/deploy hoặc production secrets.
- Chạy frontend CI local: `cd frontend`, `npm ci`, `npm test`, `npm run build`. Lệnh `npm run test:node` vẫn chạy trực tiếp suite hiện có. Xem giới hạn dependency upstream của Newman trong README Postman; không tuyên bố không còn advisory.

## Nhóm phát triển

Hai sinh viên phát triển dự án.

| Thành viên | Phụ trách |
| --- | --- |
| **TV1 — Trần Minh Nhựt** | Shared Foundation được giao, Security/Staff, Catalog/Partners, Payment/Refund, Reports, Stocktake/Adjustment và tích hợp TV1; INV-003/004 theo phân công release rush của chủ dự án. |
| **TV2 — Nguyễn Phạm Gia Huy** | Inventory Foundation/các movement workflows còn lại, Purchasing, Sales và Returns. |

Final V1: [matrix](docs/authorization-permission-matrix.md) và [rollout V19→V20](docs/final-v1-authorization-rollout.md).
