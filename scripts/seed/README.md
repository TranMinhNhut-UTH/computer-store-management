# Dữ liệu mẫu CSM development/UAT

Chỉ dùng cho database local **127.0.0.1:3306/computer_store_dev** đã rollout V1–V20. Không dùng production hoặc persistent demo. Không chạy migrations, grants, reset, DELETE/TRUNCATE hay restore. Dataset dùng tên tiếng Việt, giá VND minh họa (không phải báo giá), contacts giả lập `000…` / `@csm-uat.invalid`.

## Chạy từ repository root — Windows

Cần Python 3.10+, JDK 21, backend JAR/dependencies đã build và MySQL 8.0 `mysqldump.exe`. Khởi động backend bằng `scripts/dev/start-backend.ps1` và frontend bằng `scripts/dev/start-frontend.ps1`; xem [local guide](../../docs/local-development-guide.md). Launcher tự tìm repo, kiểm target/history/schema; seed chỉ nhận backend launcher này tại 8080, không nhận process demo/port khác.

```powershell
# Offline: xác minh dataset, in expected counts; không truy cập DB/API
.\scripts\seed\seed-uat.ps1
# Dừng các phiên/người dùng khác đang ghi dữ liệu, giữ quiescent đến khi hoàn tất
.\scripts\seed\seed-uat.ps1 -Apply
# Nếu MySQL nằm ở vị trí khác (thư mục chứa bin/mysqldump.exe):
# .\scripts\seed\seed-uat.ps1 -Apply -MysqlHome 'D:\Tools\mysql-8.0'
# Chỉ tiếp tục lần bị gián đoạn, không tạo dataset mới:
.\scripts\seed\seed-uat.ps1 -Apply -Resume
```

Prefix mặc định `UATV1`, có thể đổi bằng `-Prefix` (2–10 ký tự A–Z/0–9, bắt đầu bằng chữ). Giữ nguyên prefix khi resume. Không đổi prefix chỉ để vượt lỗi. Tạm ngừng ghi lên dữ liệu mẫu sau khi seed nếu còn cần chạy lại verification/resume.

Nhập MySQL username/password một lần trong lượt seed (chỉ phục vụ kiểm tra read-only và backup). Sau đó nhập employee username/password của ADMIN và MANAGER hiện có; default usernames `admin.csm`, `manager.csm`. Bốn password account mới nhập riêng qua hidden prompts; khi resume nhập lại đúng password của các account đã tạo. Script không biết/không thay đổi password account cũ. Dùng terminal tương tác, không transcript/debug HTTP hoặc raw logs. Không truyền secrets qua arguments, file hay Git.

## Safety và resume

1. Kiểm tra launcher/PID/port/JAR/target, exact history V1–V20/checksums/schema và toàn bộ approved grants. Thiếu permission thì **BLOCK**, không tự cấp quyền; V19 (`-1747038565`) và V20 (`-63371400`) phải SUCCESS; full matrix cần 57 canonical codes / 81 exact pairs. V18 chưa cấp foundational grants đầy đủ. Danh sách yêu cầu trong `required-grants.tsv` chỉ kiểm tra, không phải migration/grant approval.
2. Trước mutation đầu tiên, chụp fingerprint tất cả rows cũ và tạo **backup mới post-V20** trong `%USERPROFILE%\CSM-Backups`. Kiểm tra nonempty, exact database marker, completion marker, SHA-256; recheck dữ liệu cũ không đổi khi backup. Không in hash password. Backup chứa dữ liệu nhạy cảm: bảo vệ ACL, không chia sẻ/đưa lên Git. Đây là **structural/SHA verification, chưa chứng minh restore được**; không tự restore.
3. Tạo mọi entity/chứng từ/movement/payment/refund bằng authenticated API, session riêng từng actor, CSRF mới cho mutations. Không INSERT trực tiếp. Prefix collision không có manifest bị chặn, không nhận nhầm dữ liệu cũ.
4. Manifest/private state nằm tại `%LOCALAPPDATA%\CSM-UAT\<Prefix>`; không có password/cookie/CSRF, nhưng vẫn là dữ liệu vận hành riêng. Intent ghi trước request, ID/status ghi sau success. Không xóa/sửa manifest hoặc `backup.in-progress` để vượt guard.
5. Resume giữ nguyên backup ban đầu, xác minh SHA/dataset/original rows; bỏ qua operations đã thành công. Pending transition/unique code được đọc lại; tạo chứng từ có outcome không rõ sẽ **BLOCK** để operator đối chiếu read-only. Không retry mù. Chỉ payment retry dùng đúng actor, payload và Idempotency-Key đã lưu. Đổi password/payload/dataset không phải recovery.
6. API/report verification + SQL read-only recheck chứng minh original rows/passwords/roles/audit vẫn SAME. Nếu thay đổi hoặc thiếu grants thì dừng và báo, không repair/restore tự động. Chỉ `report.json` API_PASS **và** `sql-verification.json` countsMatchExpected=true/protectedOriginalRows=SAME là hoàn tất. Login sessions có thể được tạo; không reset session_version/password cũ.

## Dataset expected (phạm vi mẫu, không phải tổng DB)

| Dữ liệu | Số lượng / trạng thái |
| --- | --- |
| Employee actors | 6 = ADMIN + MANAGER cũ và **4 mới** (`uatv1.sales01/02`, `uatv1.warehouse01/02`); đủ 4 roles |
| Categories / products | 8 / 40; SKU `UATV1-P001`…`P040` |
| Suppliers / customers | 6 / 20 |
| Purchases | 8: 6 confirmed, 1 draft, 1 cancelled |
| Sales | 20: 10 completed, 4 confirmed, 3 cancelled, 3 draft; full/partial/unpaid |
| Returns | 3: 2 confirmed (restock 1 và 0), 1 draft |
| Stocktakes | 3: 2 completed, 1 pending approval |
| Adjustments | 2: 1 approved, 1 pending; đề xuất không đổi kho |
| Payment / refund / ledger | 14 / 3 / 80; retry cùng key không tạo thêm payment |

Stocktake pending có variance giữ restriction SKU của nó có chủ đích. `P039` còn 2 (LOW), `P040` bằng 0 (OUT); không giả stock hoặc timestamps. Sample accounts/chứng từ có chủ đích phục vụ UAT, không phải dữ liệu rác cần tự xóa.

Do giữ dữ liệu cũ, tổng DB có thể lớn hơn các số trên. Không tạo mới ADMIN/MANAGER nếu account hiện tại không có; đó là blocker provisioning riêng.

## Đối soát và focused verification

Runner kiểm balance từng SKU, signed ledger/provenance, trạng thái chứng từ, paid/refund/outstanding, ALL/LOW/OUT và revenue delta từ baseline trước seed (cùng kỳ Việt Nam). Cần không có writer khác trong kỳ khi đối soát. Không backdate; resume quá cửa sổ 7 ngày sẽ BLOCK do P07/report semantics.

```powershell
$env:PYTHONDONTWRITEBYTECODE='1'
python -m unittest discover -s scripts/seed -p 'test_*.py' -v
# Tùy chọn: API E2E thật trên MySQL 8.0.46 mới, named pipe riêng/TCP tắt;
# cần backend JAR + frontend dist đã build, không truy cập development:
python scripts/seed/verify_isolated.py
```

Evidence local: toàn bộ dataset + resume đã chạy API/MySQL cô lập; 80 ledger, 14 payments, 3 refunds, original fixture accounts/hash SAME. Revenue expected/actual: gross 164.380.000, return 11.680.000, net 152.700.000 VND; sold/returned/net quantity 54/2/52. Môi trường fixture có 4 accounts gốc và 4 account mới, tổng 8; sample actors vẫn 6. Không suy ra development đã seed từ kết quả cô lập. Native SQL backup wrapper được kiểm compile/offline guards; cần credentials operator để chạy trên development.

Không commit báo cáo runtime, dumps, fingerprints hoặc account credentials. Sau UAT không tự xóa dataset; mọi cleanup cần phạm vi riêng được phê duyệt.

Final V1: [rollout V19→V20](../../docs/final-v1-authorization-rollout.md).
