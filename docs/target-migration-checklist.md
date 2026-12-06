# Checklist migration trên môi trường đích CSM

Đây là checklist bàn giao cho operator, chưa phải phê duyệt chạy migration. Demo `csm_demo` chạy V1, V12–V18 và reference grants riêng, có history trung thực tám version. Không dùng demo làm bằng chứng đủ chuỗi V1–V18 trên môi trường đích. Không sửa migration lịch sử hoặc giả history V2–V11.

## Trước thay đổi

- [ ] Ghi revision ứng dụng/artifact, operator, cửa sổ bảo trì, phiên bản MySQL và tên đích đã được phê duyệt. Đối chiếu host, port, URL và schema với đúng target guard của runner. Dừng nếu không khớp.
- [ ] Dừng backend, scheduler và các writer. Ghi lại trạng thái cổng tính năng. Giữ Flyway startup tắt.
- [ ] Dùng thông tin xác thực qua cơ chế bảo mật sẵn có. Chạy preflight chỉ đọc, kiểm tra schema và history. Ghi version, loại, checksum, success và thứ tự cài; không chép credential hoặc dữ liệu người dùng vào checklist.
- [ ] Tạo backup mới ngoài repository trong lúc dừng writer. Kiểm tra marker, kích thước và SHA-256. Khôi phục thử trên MySQL khác đã xác minh cô lập. So lại history và số dòng đại diện trước khi tiếp tục.

## Thực thi và kiểm tra ngay sau mỗi chặng

So history thực tế với artifact và xác định đúng version tiếp theo. Mỗi runner chỉ chạy cho phase chưa có, sau khi đạt preconditions trong hướng dẫn tương ứng. Các version đã áp dụng chỉ cần kiểm tra checksum và dữ liệu.

| Chặng | Điều kiện và kiểm tra |
|---|---|
| V1 | Chỉ khởi tạo schema rỗng được phê duyệt. Kiểm tra V1 thành công, bảng và bốn role nền. |
| V2–V5 | Dùng Category rồi Product runner theo đúng A/B. Xác minh từng history row và mapping trước khi chuyển phase. [Authorization rollout](authorization-runtime-permission-rollout.md). |
| V6–V11 | Lần lượt Supplier, Customer, Staff. Dùng đúng stage, kiểm tra history từ chặng trước, bảo toàn V1–V5 và thỏa precondition của V11. [Supplier](supplier-runtime-activation.md), [Customer](customer-runtime-activation.md), [Staff](staff-runtime-activation.md). |
| V12 | Dùng Session Version runner sau khi V1–V11 khớp và column chưa tồn tại. Kiểm tra checksum, `session_version BIGINT NOT NULL DEFAULT 0` và giá trị ban đầu của user cũ. [V12 rollout](session-revocation-rollout.md). |
| V13–V15 | `ReleaseWorkflowMigrationRunner` yêu cầu V1–V12 đúng checksum và V13–V15 chưa áp dụng. Kiểm tra chưa có bảng audit và các code rollout. Sau khi chạy, xác minh history cả ba version, khóa ngoại/audit, 12 mã và 15 mapping theo payload V14/V15, không có grant thêm cho ADMIN hay `REFUND_CREATE`. |
| V16–V18 | `SalesPolicyMigrationRunner` bản hiện tại yêu cầu V1–V15 SUCCESS/checksum khớp, V16–V18 PENDING; hai flags `--apply-approved-sales-policy --confirm-target=computer_store_dev`, URL local đúng guard. V16 checksum `886683154`, V17 `781752451`, V18 `878907841`. Kiểm tra 7 mã đăng ký mới, đúng 17 cặp policy chín mã (Manager 9/Sales 8), SALE_READ thêm Manager/Sales, không ADMIN/Warehouse trong tập này. SALE_CREATE/UPDATE/CONFIRM và RETURN_READ giữ mapping đã duyệt, không tự suy từ V16–V18. |

Nếu V16/V17 đã được áp dụng nhưng V18 chưa có, runner hiện tại không đáp ứng prerequisite PENDING cả ba. **Dừng để chuẩn bị chặng còn thiếu có kiểm soát**, không repair/baseline hoặc chạy lại history. Kiểm tra version collision trên remote trước rollout. Task nghiệm thu tích hợp không thực thi runner trên development DB.

- [ ] Nếu runner lỗi hoặc history không khớp, giữ writer dừng. Kiểm tra actual schema/history trước mọi quyết định tiếp theo. DDL MySQL có thể đã commit. Không tự retry, sửa file lịch sử, baseline, repair, sửa history hay restore đè. Báo operator để quyết định recovery riêng.
- [ ] Khi read-back đạt, start backend với Flyway tắt và Hibernate validate. Kiểm tra health, anonymous 401, role/CSRF, các invariant không đổi của schema và dữ liệu. Bật từng tính năng sau khi đạt acceptance của môi trường đích.
- [ ] Lưu bằng chứng gồm revision, history/checksum, backup hash, restore result, quyền theo role, smoke status, blocker và người xác nhận. Báo rõ trường hợp dùng fixture và trường hợp writer thực tế.
