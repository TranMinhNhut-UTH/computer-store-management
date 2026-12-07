# Final V1 authorization — controlled V19 → V20

Policy đã được chủ dự án chốt; operator execution vẫn phải explicit. **Không chạy bằng startup**, không sửa payload/checksum V1–V19 hoặc history. V19 fix dùng validateOnMigrate, giữ `inspect-v19.ps1`.

- V19: checksum **-1747038565**, 11 codes/17 pairs; full runtime **53/76**. Base history V1–V18 SUCCESS.
- V20: checksum **-63371400**, 4 codes/5 pairs; full runtime **57/81**. Base history V1–V19 SUCCESS.
- Catalog60 gồm57APPROVED/3DENIED; 3DENIED không đăng ký/grant. Exact frozen final manifest: `backend/src/main/resources/operations/finalpolicy/v1/approved-grants.tsv`.

## Operator commands — một workspace Windows

Cần Java21, MySQL8.0.46 native tools, source đã commit, DB operator có PROCESS/backup/SELECT/INSERT phù hợp. Dừng backend/demo và đóng các client Workbench/writers; giữ freeze hết cả hai stages. Từ repository root:

```powershell
# Chỉ kiểm V18, backup và restore cô lập; chưa migrate development
.\scripts\operations\rollout-final-v1.ps1 -WritesStopped
# Từ V18: backup/restore → V19 once → exact read-back → backup/restore → V20 once → exact read-back
.\scripts\operations\rollout-final-v1.ps1 -WritesStopped -Apply
# CHỈ nếu V19 đã SUCCESS và đã đối chiếu, operator chủ động chọn stage còn lại:
.\scripts\operations\rollout-final-v1.ps1 -WritesStopped -V20Only -Apply
```

Nhập MySQL username/password an toàn **một lần**, truyền process environment, không CLI secret/file. Không transcript. `-MysqlHome` đổi vị trí tools nếu cần. `-Apply` là opt-in, không tự chạy khi load setup.

Mỗi stage: xác minh exact127.0.0.1:3306/computer_store_dev, actual history/checksums, compatible metadata/grants, source revision/cleanliness, writer freeze. Tạo backup mới ngoài Git `%USERPROFILE%/CSM-Backups/computer_store_dev_pre_v{19|20}_...`, kiểm SHA/markers/nonempty; restore vào MySQL8.0.46 **mới/datadir mới/private named pipe/TCP-disabled**, đối chiếu mọi table fingerprint. Không restore đè source. Recheck source/data/schema/backup trước execution.

Stage19 chỉ chạy một lần, read-back V19 SUCCESS/53/76 và preserved rows PASS mới được sang stage20. Stage20 chỉ thêm4/5, read-back SUCCESS/57/81 và preserved account/password/roles/audit/business rows/schema SAME. Backup stage20 chứa V19 đã thành công, không thay backup stage19. Báo cáo sanitized lưu cạnh từng backup, chứa phase/version/error codes/SQLState, không raw secrets.

FAIL ở bất kỳ bước nào: dừng, stage sau không chạy; không retry/repair/baseline/reset/restore tự động. Sau lỗi history write/read-back có thể có DML commit, phải inspect actual state trước quyết định. `inspect-v19.ps1` giữ nguyên, dành cho so sánh với backup pre-V19; sau V20 các grant mới có thể khiến báo khác backup V18, không được suy là dữ liệu hỏng hoặc xóa grants.

Sau cả hai read-backs PASS, chạy backend/frontend development scripts (Flyway=false, Hibernate=validate, bốn local gates), seed tạo backup **post-V20** riêng và chỉ qua authenticated API. Không dùng state backup V18/V19 như post-V20. Live nghiệm thu các feature mới còn riêng; không tạo tài khoản hoặc seed bằng rollout.

Demo/CI chỉ dùng MySQL cô lập, history thật V1/V12–V20 (10 rows), không giả V2–V11, không gọi guarded production runners. Default production gates không đổi. Các focused tests không thay thế target rollout/live acceptance.
