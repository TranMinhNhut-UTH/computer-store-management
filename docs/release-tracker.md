# CSM — Release Tracker

## Mốc hiện hành — V21

- V21 checksum `-1557248784`; catalog 64 codes, 61 runtime permissions, 85 grants. ADMIN 9, MANAGER 40, SALES_STAFF 20, WAREHOUSE_STAFF 16.
- Operator đã xác minh development V21 trước đây. Môi trường production vẫn cần read-back và acceptance riêng.
- [Trạng thái UAT](uat-findings.md), [checklist deploy](v1-deployment-checklist.md) và [runbook V21](uat-phase1-runbook.md).

## Lịch sử — Final Authorization V1 APPROVED 07/12/2026

[Final matrix](authorization-permission-matrix.md): 60 codes, 57 APPROVED/3 DENIED, target57 permissions/81 grants. V19 53/76 giữ nguyên; V20 adds4/5 (ADMIN Role/Permission read; Manager Customer deactivate + Refund read; Sales Refund read). Source có API/UI cho ba slices và operator sequential rollout. **Development hiện chỉ operator-verified V18/42/59, V19 pending; V20 chưa chạy**. Default gates không đổi; không đánh dấu toàn release DONE. Ownership TV1/TV2 giữ nguyên. [Runbook](final-v1-authorization-rollout.md); phần readiness/evidence cũ bên dưới là lịch sử, không phải policy mapping hiện hành.

Focused evidence Final V1: 148 backend tests + Maven package PASS; `FinalPolicyIT` PASS tr?n MySQL 8.0.46 disposable (V20 exact grants/checksum, conflict, rollback, replay, real HTTP 4 roles/IDOR, Customer row-lock/lifecycle, Payment/Refund snapshots unchanged); 58 frontend tests + build PASS; 12 seed tests PASS. Offline operation helper compile, PowerShell parse v? demo/CI final-manifest equality PASS. Ch?a ch?y full regression local; CI/target rollout/live browser acceptance c?a feature m?i c?n ri?ng.

## Foundational runtime reconciliation — 07/12/2026

Người dùng APPROVED 11 codes / 17 pairs tại [V19 policy/runbook](runtime-permission-reconciliation.md). Source V1–V18 không đổi; V19 opt-in bổ sung grants đang thiếu ở target nhưng demo/CI trước đây đã có qua reference fixture. Startup/UAT guards yêu cầu V1–V19 + full approved 53 codes / 76 pairs. Runtime development **PENDING operator rollout/read-back**, chưa thực thi trong task này. Không mở rộng quyền module khác hoặc đánh dấu toàn release DONE. Evidence V1/V12–V18 dưới đây giữ nguyên là lịch sử; demo/CI mới có thêm V19 thật, không giả V2–V11.

## Integrated acceptance — 06/12/2026

Baseline `b5322f2` (Sales/Returns đã merge). [Evidence hiện hành](integrated-release-acceptance.md): Maven package 622/622, frontend 182/182 + build; HTTP writer-only Purchase → Sales → Payment → Complete/Cancel → Return/Refund, concurrency/rollback và DEP-008 PASS trên MySQL 8.0.46 cô lập. PaymentPanel nối Sales detail, giữ server capabilities/scope/idempotency, refresh sau Complete/Cancel/Return.

PAY-001, PAY-002 và DEP-008 **DONE cho integrated isolated acceptance**, không phải target deployment. Demo V1/V12–V18/grants thực, 4 roles, HTTP/browser, start/stop/restart/persistence PASS. Browser mutations đã làm: Manager cross-order partial/full Payment, Complete còn nợ, self-created Return confirm/restock; CRUD module khác dựa vào HTTP/IT và browser read-surface evidence, không claim đã click lại toàn bộ. Ảnh mới 1440px/light và 375px/dark giữ cùng ảnh/evidence TV2. Các đoạn còn nói chưa có Sales/Returns caller ở dưới là lịch sử.

**Target release vẫn VERIFY:** cần operator approval, fresh backup/isolated restore, actual history/grants V1–V18 và acceptance đích. Không truy cập computer_store_dev hoặc chạy production runner trong task này; không sửa migration lịch sử, không bật default gates. Submission/hồ sơ và sign-off toàn release chưa DONE.

## Sales/Return policy — APPROVED 05/12/2026

[Decision và exact TV2 handoff](sales-return-authorization.md): MANAGER có 9 quyền ghi đã duyệt, scope chéo chứng từ; SALES_STAFF có 8 quyền ghi (không RETURN_CONFIRM), own-order + own-return. Ngày 06/12, MANAGER cross-order `SALE_READ` cũng được duyệt; SALES_STAFF đọc đơn mình lập. ADMIN/WAREHOUSE không có grants tập này. Manager được confirm Return tự lập và ghi audit. Complete không bắt buộc fully-paid; Return vẫn fully-paid/P07. Refund dương cần transition AND REFUND_CREATE; zero chỉ bỏ gate refund. Quyết định này supersede giả định D10/D12 và D05/D06/D09 cũ trong phạm vi trên; các đoạn lịch sử dưới đây không còn là policy hiện hành khi mâu thuẫn decision này.

TV1 đã chuẩn bị Payment/Refund, scope helper và V16/V17; các thay đổi policy đã merge từ main vào branch TV2 (`5bb1892`). Ngày 06/12 duyệt thêm MANAGER cross-order SALE_READ, rollout được chuẩn bị ở V18. RET-001 hiện có implementation và disposable-MySQL/frontend acceptance trên branch TV2; grants/controlled rollout và runtime smoke trên DB đích vẫn chưa thực hiện. Không chạy database development trong task này. Trước rollout phải fetch/kiểm tra lại migration version collision, history, grants, backup và phê duyệt đích.

## 1. Release Goal

Hoàn thành các luồng nghiệp vụ V1, chạy bản tích hợp để demo và chuẩn bị hồ sơ nộp. Giữ [implementation tracker](implementation-tracker.md) làm nguồn lịch sử và bằng chứng. P0/P1/P2 dưới đây là ưu tiên release. Mọi đề xuất thu hẹp scope V1 cần nhóm xác nhận.

TV1 phụ trách Shared Foundation được giao, Identity/Security, Staff, Catalog, Partners, Reports và tích hợp TV1. TV1 sở hữu PAY-001/002, Reports/DEP-008 và tích hợp TV1. Theo quyết định execution hiện hành của người dùng trong release rush, TV1 nhận INV-003 Stocktake, INV-004 Inventory Adjustment và thay đổi shared Inventory Foundation tối thiểu cần cho hai nghiệp vụ này. TV2 tiếp tục giữ Sales, Returns, Purchasing, các Inventory workflows còn lại và FND-008–011. Đây là phân công của người dùng, không ghi nhận TV2 đã xác nhận bàn giao. Implementation tracker giữ lịch sử phân công ban đầu.

Trạng thái: **DONE** đủ evidence nghiệm thu, **READY** có thể bắt đầu, **IN_PROGRESS** đã làm một phần, **BLOCKED** có điều kiện chặn, **VERIFY** có implementation cần xác minh, **DEFERRED** đề xuất hoãn hoặc đã được nhóm xác nhận hoãn.

## 2. Git Baseline

| Mục | Snapshot |
|---|---|
| Workspace / origin | `C:/Code/computer-store-management` / `TranMinhNhut-UTH/computer-store-management` |
| Workspace gốc | `main` tại `663a07b0ebcee3f324c4f75d4d7d0a7f6df44fe7`, upstream `origin/main`, ahead 1/behind 2. Ba thay đổi tài liệu gốc được giữ tại worktree chính. |
| Baseline tích hợp | `integration/release-rush-sync` tại worktree `C:/Code/computer-store-management-release-rush-sync`. Merge `4f08ce7` giữ hai parent `663a07b` và `890beae`. P05 ở commit riêng `aabc77f`. |
| Remote sau fetch / merge base | `890beaefe25b521194aaac16110e3dfe99ba5e40` / `dae041b26de8a9bf18aa6dc9eadb53c2865e5c54` |
| Local only | `663a07b` bổ sung test UTC TV1. |
| Uncommitted trước khảo sát | Hai file unstaged `docs/backend-conventions.md` và `docs/implementation-tracker.md` ghi nhận P05. Index trống. `docs/release-tracker.md` đã có dưới dạng untracked trước lượt cập nhật này. |
| Remote đã tích hợp | `890beae` merge `55dd991`, cùng tree. `a834637` trước đó merge `5f6570c`, cùng tree; cả hai và `4874867` đã nằm trong lịch sử chung. Không tính hai merge là hai lần thay đổi tính năng. |

Delta remote bổ sung sửa header DRAFT trên UI, lọc action hints, native row locks ở Product/Purchase/Inventory repositories, sửa fixture và thêm test, API doc và evidence Purchasing. Không có delta schema/migration. Delta remote và commit UTC local không giao nhau về đường dẫn. Commit P05 đối chiếu theo từng dòng FND-005, FND-007, DEP-003 và bổ sung mục lịch sử, giữ các trạng thái và bằng chứng Purchasing từ remote. Bản tích hợp sẵn sàng review trước khi đưa vào main.

## 3. Completed / Available Features

| Nhóm | Source và bằng chứng | Việc release còn lại |
|---|---|---|
| IAM-001–006 / Staff | API và UI login/logout, session revocation, đổi mật khẩu, tài khoản/role nhân viên. Có security/IT source và evidence smoke lịch sử theo tài liệu. Staff phụ thuộc cấu hình bật riêng; V10/V11 và V12 có rollout riêng. | VERIFY tài khoản/role, CSRF, thu hồi phiên và chức năng Staff trên bản demo. |
| CAT-001/002, PAR-001/002 | API và UI Category/Product/Supplier/Customer; Product tạo Inventory balance 0 cùng transaction (DEP-001); Supplier guard đã được Purchase gọi; Customer guard sẵn cho Sales. Có service/security tests và evidence Category/Product/Customer theo các API docs. | VERIFY CRUD, lookup và role cần demo trên bản tích hợp. Sales phải gọi Customer guard. |
| PUR-001/002, DEP-005 | Remote có API/UI Draft, sửa header/dòng, hủy DRAFT, confirm cùng transaction balance + `PURCHASE_IN`. Manager đọc, Warehouse thao tác theo contract. Remote tracker ghi DONE, 42 backend tests mục tiêu, 150 frontend tests và build PASS lịch sử. Operator báo smoke, rollback và confirm đồng thời PASS trên MariaDB 10.4.32; `PurchaseWorkflowIT` MySQL mới nhất chưa chạy theo tracker remote. Full backend lịch sử có 1 lỗi `contextLoads` do thiếu `DB_URL`. | VERIFY tích hợp sau đồng bộ và trên DB đã chọn để demo. Tái sử dụng workflow hiện có. Xem `docs/purchasing-api.md` trên remote. |
| INV-001/002 | API/UI balance và ledger đọc, capability server và permission riêng. Có `InventoryReadServiceTest`, API frontend tests và smoke lịch sử do operator xác nhận. | VERIFY balance/ledger phản ánh chứng từ sau các luồng ghi. |
| RPT-001 hiện có | Overview, tồn hiện tại/tồn thấp/hết hàng, lịch sử biến động và lookup tồn Product. Có Reports UI/API, `ReportsOverviewIT` và `InventoryMovementReportIT`. | VERIFY dữ liệu thật. Doanh thu và số bán/trả đã tích hợp vào main, mặc định tắt. |

Source các nhóm trên có ở cả hai ref, ngoại trừ delta remote và test UTC local ở mục 2. Không có test hoặc smoke mới trên snapshot kết hợp trong đợt lập kế hoạch.

## 4. Ownership Allocation và Critical Path

### Phân công release

Đã đối chiếu toàn bộ 21 remote heads, lịch sử và đường dẫn chưa vào main, các PR head, và danh sách PR mở (0). Nhánh TV2 `feature/inventory-foundation` ở `55dd991` đã nằm trong `origin/main`. `feature/tv1-inventory-history` là Reports đọc của TV1. Purchase có evidence hoàn thành. Sales, Payment/Refund, Returns và Stocktake/Adjustment có schema/entity/repository hoặc primitive kho, chưa thấy workflow riêng trên các ref công khai đã kiểm tra. Phần chưa push của TV2 không thể quan sát qua Git. Người dùng chấp nhận giả định lập kế hoạch rằng không có implementation PAY chưa push. Phân công này chưa được TV2 xác nhận.

| Candidate | Giá trị và điều kiện | Phân công release |
|---|---|---|
| PAY-001/002 | P0 trên đường tới Cancel/Return. Payment API/UI và Refund core đã vào main. Còn nối Sales/Cancel/Return và xác minh runtime. | **TV1 phụ trách cả cụm theo phân công release.** |
| SAL-001/002 | P0, provider trung tâm. SAL-001 Draft/Confirm đã nghiệm thu local; SAL-002 Complete/Cancel nối payment/refund và reversal kho trong cùng lifecycle. | TV2 giữ cụm Sales, tránh chia người sở hữu một lifecycle. |
| RET-001 | P0 nhưng cần đơn COMPLETED, đã thu đủ, P07, refund và restock. | TV2 giữ Returns. |
| INV-003/004 | TV1 nhận theo quyết định execution mới. Stocktake Start và movement dùng cùng khóa balance, kiểm tra active-stocktake guard dưới transaction rồi mới snapshot/update balance + ledger. | TV1 triển khai Stocktake/Adjustment và shared locking tối thiểu; TV2 giữ Sales/Returns/Purchasing và tích hợp caller vào shared movement contract. |

**Boundary PAY:** TV1 sở hữu service/API ghi nhận thu, projection đã thu/còn thu, UI panel thanh toán và test PAY; triển khai refund nội bộ theo payment gốc, giữ lịch sử, dùng cùng transaction do Cancel/Return của TV2 sở hữu. Void chỉ theo rule ghi nhầm chưa thu và quyền được duyệt. TV2 sở hữu order/return state, Customer guard, stock movement/reversal/restock, UI đơn/trả. Không có refund CRUD độc lập, gateway hay refactor cả package Sales. Các điểm phối hợp là route/security/capability, vị trí gắn panel vào Sales UI, order lock rồi payment locks theo thứ tự thống nhất và contract lỗi. Provider truyền ID/actor/time từ server, cùng transaction, kiểm tra khoản thu/phần refund còn lại và chống ghi lặp. Nếu phát hiện code PAY chưa xuất hiện trong khảo sát, đối chiếu trước khi ghi chồng và tích hợp phần phù hợp.

### Critical path

1. Đồng bộ source và chọn runtime demo. Xác nhận role/permission và triển khai có kiểm soát cho từng luồng; permission mới phải qua phê duyệt và read-back trước khi demo.
2. Product + Customer guard + Inventory → Sales Draft/Confirm → Stock Out. Đây là nhánh mới dài nhất. Product + Supplier guard → Purchasing → Stock In đã có, dùng để kiểm tra tích hợp và tạo tồn theo quy trình demo.
3. TV1 xây Payment và refund contract song song với TV2 hoàn thiện SAL-002 Complete/Cancel rồi Returns. Hủy CONFIRMED đã thu tiền cần đảo kho và refund nguyên tử. Return dùng đơn COMPLETED đã thanh toán đủ; chỉ restock lượng bán lại được.
4. TV1 chuẩn bị DEP-008 qua fixtures theo mục 11 song song với các writer. Dữ liệu thật từ Sales/Payment/Returns và quyết định P07 mở khóa nghiệm thu Reports.
5. Stocktake/Adjustment có thể làm song song về thiết kế và UI; phải dùng cùng khóa balance với các writer và kiểm tra tương tranh trước nghiệm thu. Smoke tổng, demo và nộp dựa trên một revision tích hợp.

## 5. P0 — Required Release Tasks

| Task/Ref | Công việc còn lại | Owner | Dependency | Status | Acceptance criteria |
|---|---|---|---|---|---|
| **Phase 1 — Baseline, synchronization, unblock** | | | | | |
| Git baseline | Đưa hai dòng lịch sử vào một bản tích hợp; giữ nội dung P05 và evidence Purchasing | TV1 + TV2 | Hai ref mục 2 và worktree P05 | READY | Cả hai lịch sử có mặt, P05 và bằng chứng remote còn đủ, ghi SHA dùng cho demo. |
| DEP-002 / Runtime demo | Xác nhận DB đích, cấu hình Staff/session và rollout quyền cần cho các ca bắt buộc | TV1 Security + TV2 xác nhận quyền module | Runbook, matrix và quyết định mục 9 | READY | Schema/permission đúng bản chạy; các role được phép thao tác đúng, vai trò khác bị từ chối; startup không tự chạy rollout có kiểm soát. |
| **Phase 2 — Core business completion** | | | | | |
| SAL-001 / DEP-006 | Draft CRUD, tra cứu, Confirm và Stock Out | TV2 | Product, Customer guard, Inventory | **DONE (local acceptance)** | MySQL 8.0.46 `SalesWorkflowIT` PASS; server price snapshot, all-lines stock check, atomic balance + ledger + status, repeat confirm/rollback/stocktake lock covered. Runtime demo grants remain release checks. |
| PAY-001 | PaymentPanel đã nối Sales detail; partial/full collection, replay và refresh transitions trên writer thật. Production default gate giữ tắt. | TV1, TV2 Sales | Policy đã duyệt; V16–V18 và acceptance môi trường đích vẫn riêng | **DONE (isolated integrated acceptance)** | `IntegratedReleaseIT`, PaymentRecordingIT, frontend 182/182 và browser Manager chéo đơn PASS. Không mở PAYMENT_VOID hoặc claim target rollout. |
| PAY-002 | RefundService đã nối Cancel/Return caller của TV2; zero/positive refund, scope và rollback tiền/kho/status. | TV1 refund, TV2 caller | Policy/P07 đã duyệt; target rollout còn VERIFY | **DONE (isolated integrated acceptance)** | HTTP writer thật, Manager self-created Return, concurrency 200/409, trigger sau refund writes và DB snapshots PASS; không có Refund API độc lập. |
| SAL-002 Complete/Cancel | Complete khi bàn giao thực tế; Cancel theo trạng thái, nối Refund và Inventory reversal | TV2 | SAL-001, PAY-002, approved role/scope policies | **DONE (local acceptance)** | MySQL 8.0 disposable HTTP acceptance PASS: Complete (READ_COMMITTED), Manager cross-order transitions and read/search, Sales cross-order denial, DRAFT/CONFIRMED cancel, zero/positive refund, reversal, rollback, repeat and concurrent cancellation. Target-DB controlled rollout/smoke remains a separate release gate. |
| RET-001 / DEP-007 | API/UI Return đã nối Sales, RefundService và InventoryOperationsService | TV2 | Sales hoàn tất, thanh toán đủ, quyền và P07 đã duyệt | **DONE (local acceptance)** | MySQL 8 disposable HTTP acceptance covers own/cross-order scope, P07 expiry, reservations/release, zero-value no-refund/no-movement, positive refund/restock rollback, duplicate/concurrent confirmation. Frontend API/UI tests and production build pass. Target-DB permissions/rollout/smoke remain separate. |
| INV-003/004 / DEP-007 | Core Stocktake và Adjustment đã có trên main. Nhánh release finalization bổ sung Reject, kiểm kê lại, Cancel và đề xuất thay thế. | TV1 (INV-003/004); TV2 giữ Sales/Returns/Purchasing và caller integration | Shared Inventory balance lock; rollout V13–V15 và nghiệm thu runtime | IN_PROGRESS | `csm.inventory-workflows.enabled=false` theo mặc định. Cần đối chiếu history, grants và chạy smoke trên môi trường đã rollout trước khi mở API/capability. |
| **Phase 3 — Cross-module integration** | | | | | |
| PUR-001/002 / DEP-005 | Smoke Purchase sau đồng bộ, gồm Product/Supplier lookup và quyền | TV2, TV1 hỗ trợ lookup/quyền | Baseline và runtime demo | VERIFY | Warehouse sửa DRAFT và confirm nhiều dòng; Manager chỉ đọc; tồn/ledger đúng một lần và kiểm tra rollback với DB đích. |
| RPT-001 / DEP-008 | Revenue/quantities đối soát từ Purchase/Sales/Payment/Return writers thật; production default gate giữ tắt. | TV1 Reports, TV2 Sales/Returns, TV1 PAY | Controlled target rollout và acceptance đích vẫn VERIFY | **DONE (isolated integrated acceptance)** | Ba ngày expected/actual 400 gross, 400 returns, 0 net, units 3/3/0; nhiều payments/return lines, cancelled orders, restock khác return, P07/UTC PASS. Demo UI/API/DB 3.000/2.000/1.000 và units 3/2/1 khớp. |
| **Phase 4 — Release verification and submission** | | | | | |
| Integration Smoke Test | Chạy checklist trên một revision và DB test/demo đã thống nhất; lưu kết quả theo ca | TV1 + TV2 theo module | Các luồng P0 và runtime demo | VERIFY | HTTP/UI, role, persistence, rollback/concurrency thiết yếu có evidence; backend target tests, frontend tests/build và khởi động từ hướng dẫn đạt. |
| Submission Package | Cập nhật hướng dẫn theo runtime thực, hoàn thiện báo cáo và minh chứng; tổng hợp Drive sau khi nhóm xác nhận yêu cầu | TV1 + TV2 theo module | Có thể dựng khung ngay; evidence cuối cần bản tích hợp | READY | Người khác chạy lại được, đủ hồ sơ yêu cầu, phân công rõ, không có secrets. |

## 6. P1 — If Time Allows

| Task/Ref | Công việc | Owner | Lý do chưa bắt buộc |
|---|---|---|---|
| CAT/PAR/IAM | Bổ sung smoke browser cho role phụ ngoài kịch bản nghiệm thu chính | TV1 | Kiểm tra role thiết yếu vẫn nằm ở P0. |
| PUR/INV | Tăng coverage lỗi UI và kiểm tra runtime DB thứ hai nếu DB đó không dùng để nghiệm thu | TV2 | Ưu tiên chạy trọn vẹn trên DB demo đã chọn. |

## 7. P2 — Deferred Technical Backlog

| Task/Ref | Nội dung hoãn | Lý do | Điều kiện cần xem xét lại |
|---|---|---|---|
| FND-004–007 / DEP-003 | Chuẩn hóa diện rộng API cũ, error catalog, P10 OSIV/package, P11 normalization/PATCH chung | Đề xuất hoãn. P05 pagination và JSON numeric đã duyệt vẫn áp dụng cho API mới/phần chưa bị ràng buộc tương thích. | Có lỗi contract cụ thể chặn core flow hoặc sau release. |
| FND-003 / DEP-004 | Audit UTC toàn hệ thống | Đề xuất hoãn audit rộng; kiểm tra timestamp và bảo toàn dữ liệu của các writer mới vẫn P0. | Có lỗi thời gian thực tế hoặc chuẩn bị nghiệm thu mở rộng. |
| Cải tiến chung | Refactor lớn, tối ưu chưa có số đo, polish UI, target coverage tổng | Đề xuất hoãn để dành thời gian cho workflow, demo và minh chứng. | Có bottleneck/lỗi cụ thể ảnh hưởng nghiệm thu hoặc sau release. |

## 8. TV1 / TV2 Execution Queue

- **TV1:** INV-003 Stocktake → INV-004 Adjustment, gồm shared locking/guard tối thiểu; tiếp tục Payment/Refund release và DEP-008.
- **TV2:** Sales Draft/Confirm và Stock Out → Complete/Cancel nối PAY → Returns nối refund/restock → Purchasing smoke/E2E. Các caller phải khóa balance, kiểm tra stocktake guard dưới cùng transaction, rồi ghi balance và movement nguyên tử. Phân công INV-003/004 cho TV1 là quyết định của người dùng, chưa phải xác nhận bàn giao từ TV2.

**TV2 progress — `feature/tv2-sales`, 2026-12-06:** SAL-001/002 local acceptance is complete as recorded above. RET-001 now implements Return DRAFT/reason/items, quantity reservation, role/scope checks, Manager-only confirmation, P07, server-calculated refund, conditional restock and atomic refund/inventory/state updates. `SalesWorkflowIT` on disposable MySQL covers scope, expiry, duplicate and concurrent confirmation, and rollback; frontend API and Sales detail tests cover CSRF, draft/item entry and Manager-only confirm affordance. Target-DB permissions, controlled rollout and runtime smoke are explicitly not part of this local acceptance.

- **DEP-007 contract:** Purchasing gọi InventoryOperationsService.applyPurchaseIn. Sales/Returns dùng applySaleOut, applySaleCancel và applyReturnIn trong transaction của caller. Khóa balance theo product ID tăng trước khi kiểm tra restriction. TV1 dùng applyAdjustment trong chính transaction approval. Variance chỉ được giải phóng khi balance, ledger và trạng thái cùng commit.

- **Bằng chứng INV-003/004 trên revision tích hợp `0181c9d`:** Maven package 592/592 PASS, gồm Purchasing 11/11 (MySQL 3/3), Stocktake/Adjustment/Inventory service 33/33 và `StocktakeWorkflowIT` 1/1 trên MySQL tách biệt. Test xác minh HTTP/CSRF, chỉ một Manager duyệt khi phê duyệt đồng thời, nhập kho cạnh tranh với approval và rollback sau lỗi movement thứ hai. `SecurityConfigTest` xác minh route và capability đóng mặc định ngay cả khi có grants. Frontend 166/166 và production build PASS. `contextLoads` là kiểm tra wiring, kiểm tra schema và transaction chạy qua MySQL IT.

**Git workflow:** triển khai từng nghiệp vụ trên feature branch từ main mới nhất đã tích hợp. Dùng `feature/tv1-payment`, `feature/tv1-refund`, `feature/tv1-revenue-reports` khi bắt đầu từng cụm. Fetch thường xuyên, commit nhỏ theo scope, test/review rồi merge sớm khi đạt acceptance. Không force push, gộp nghiệp vụ độc lập hoặc đổi quyền sở hữu phần việc của thành viên còn lại.

## 9. Blockers and Decisions Needed

| Blocker | Task bị ảnh hưởng | Người xử lý | Điều kiện unblock |
|---|---|---|---|
| Controlled permission rollout | Payment, refund, Complete/Cancel và các workflow gated | TV1 Security + TV2 | Role/scope Sales-Return đã được duyệt và V16–V18 đang chuẩn bị; còn rollout có phê duyệt trên đúng đích, đối chiếu grant/history và kiểm tra runbook. Giữ gate mặc định tắt đến acceptance. |
| Contract kỳ báo cáo | RPT-001 | TV1 + TV2 | Chốt mốc đầu/cuối kỳ, timestamp tính doanh thu/return và bộ dữ liệu đối soát theo P07/DEP-008. Return P07 đã được duyệt và áp dụng cho RET-001 local. |
| Timestamp của movement ngoài Adjustment | SAL-002, RET-001 | TV2 | `applySaleOut` đã xác minh trên MySQL; cần xác minh `createdAt=occurredAt` persistence/rollback cho `applySaleCancel` và `applyReturnIn` trên DB đích. |
| Kết quả khác nhau theo môi trường | Smoke và demo | TV1 + TV2 | Chốt MySQL/MariaDB dùng để nộp, kiểm tra startup, history/rollout, grants và lock SQL trên đúng runtime. |

### Điều kiện bật release

| Feature | Gate hiện tại | Grant cần có | Điều kiện nghiệp vụ | Xác minh còn lại |
|---|---|---|---|---|
| Payment | `csm.payment.enabled=false` | `PAYMENT_READ` cho lịch sử, `PAYMENT_CREATE` cho ghi thu | APPROVED 05/12: Sales own-order, Manager cross-order; CONFIRMED/COMPLETED còn phải thu; giữ projection. | V16–V18 controlled rollout, grant thật, CSRF/retry và Sales caller acceptance. |
| Refund | Service nội bộ; chưa có API độc lập | Transition permission; thêm `REFUND_CREATE` khi tiền dương | APPROVED 05/12: Manager cross-document; Sales own-order/own-return nhưng không confirm Return. Zero bỏ riêng refund gate; cùng transaction state/kho/refund. | V16–V18 rollout và TV2 caller/state/P07/inventory acceptance. |
| Sales Return | Backend/frontend local, permissions server-side | `RETURN_READ/CREATE/UPDATE/CANCEL` theo scope; `RETURN_CONFIRM` Manager-only; `REFUND_CREATE` chỉ khi hoàn dương | COMPLETED, fully paid, P07, lượng trả không vượt còn lại; refund/restock/status/audit atomic | Local disposable-MySQL + frontend acceptance; target-DB grants, controlled rollout và runtime smoke chưa chạy. |
| Revenue Reports | `csm.revenue-reports.enabled=false` | MANAGER với cả `REPORT_REVENUE_READ` và `REPORT_SALES_READ` | Gross từ đơn COMPLETED, trừ giá trị hàng trả CONFIRMED đúng một lần. Cash refund chỉ dùng đối soát dòng tiền. Kỳ Việt Nam theo P07 hiện là giả định. | Chốt P07, đọc lại grant thực tế và đối soát `completed_at`, `confirmed_at`, `paid_at`, `refunded_at` UTC từ writer thật. |
| Stocktake / Adjustment | `csm.inventory-workflows.enabled=false` mặc định. Chỉ test tách biệt được bật trong đợt này. | Tám mã Stocktake/Adjustment trong V14/V15. | Approval ghi trạng thái, tồn, ledger nguyên tử. Reject và Cancel không đổi tồn. | Rollout có kiểm soát rồi kiểm tra role, CSRF, luồng kiểm kê lại và writer liên quan trước khi bật runtime. |

### Chính sách V1 dùng để triển khai release rush

Đây là quyết định triển khai của TV1. TV2 và cả nhóm chưa được ghi nhận là đã xác nhận.

| Quyết định | Contract đang dùng |
|---|---|
| D10/D12 | SUPERSEDED 05/12/2026 trong Sales/Payment/Return/Refund: [policy hiện hành](sales-return-authorization.md). Manager cross-document, Sales own-order/own-return; giữ projection và các module khác. |
| P07 Reports | Lịch Asia/Ho_Chi_Minh, lưu UTC. Hai ngày chọn đều được tính bằng khoảng UTC `[start,end)`. Sale dùng `completed_at`, Return dùng `confirmed_at`, dòng tiền dùng `paid_at`/`refunded_at`. |
| P07 Return | Ngày hoàn tất theo lịch Việt Nam là ngày 1. Cutoff là 00:00 ngày thứ 8, không inclusive. TV2 áp dụng cutoff trong transaction của Return. |
| D11 Reject | Manager khác proposer được từ chối PENDING và phải ghi lý do. Với phiếu có kiểm kê, hủy phiếu cũ và tạo phiếu kiểm kê lại cho đúng các SKU còn variance. Snapshot mới và chuyển restriction nằm trong cùng transaction dưới khóa balance. Giữ audit riêng và liên kết phiếu mới, không đổi tồn hay ledger. |
| D11 Cancel | Warehouse proposer được hủy PENDING và phải ghi lý do. Phiếu kiểm kê gốc vẫn PENDING_APPROVAL. Có thể tạo proposal thay thế dưới khóa phiếu gốc sau khi proposal trước đã CANCELLED. |

V13 tạo bảng audit Reject. V14 đăng ký 12 mã và V15 cấp 15 cặp theo payload đóng băng. WAREHOUSE_STAFF có thêm `ADJUSTMENT_READ` theo §4.5 để đọc kết quả đề xuất. Không có grant ADMIN hoặc `REFUND_CREATE`. `ReleaseWorkflowMigrationRunner` chỉ chấp nhận target local chính xác, yêu cầu history V1–V12 khớp source và V13–V15 chưa áp dụng. Giữ cổng Payment, Revenue và Inventory mặc định tắt. Trước khi rollout trên môi trường đích, sao lưu và kiểm tra khôi phục, dừng writer, chạy runner có phê duyệt và đối chiếu history/grants. MySQL DDL có thể đã commit nếu một stage sau lỗi. Kiểm tra state trước khi phục hồi, không tự retry.

**TV2 integration:** Sales và Returns vẫn cần caller thật cho Payment/Refund và dữ liệu Reports. Giữ order lock và transaction do caller sở hữu. Refund chỉ cho phép khi quyền chuyển trạng thái lẫn `REFUND_CREATE` đã được duyệt cho actor tương ứng. Purchasing/Sales/Returns tiếp tục gọi shared Inventory Operations theo DEP-007.

**Evidence nhánh release finalization tại `ed09b27`:** Maven package 591/591, frontend 168/168, production build PASS. `StocktakeWorkflowIT` chạy V13–V15 bằng Flyway trên MySQL tách biệt với baseline test V12, đọc lại đủ 12 mã và đúng 15 cặp. Đã kiểm tra Cancel/reproposal, Reject/audit/kiểm kê lại, rollback khi ghi audit lỗi, Reject trùng, Approve cạnh tranh Reject và movement cạnh tranh chuyển restriction. `PurchaseWorkflowIT` 3/3, `PaymentRecordingIT`, `RefundWorkflowIT` và `RevenueReportIT` đều PASS. Chưa chạy runner trên history và dữ liệu môi trường đích, chưa smoke với writer Sales/Returns thật.

#### Nghiệm thu runtime release finalization

- Source `8d6a724` đã merge và push main. Backend package 591/591 PASS, gồm Purchasing, Stocktake, Payment, Refund, Revenue và security regression. So với 592 test của revision trước, bỏ sáu lượt tham số chỉ kiểm tra Reject/Cancel còn provisional, thêm hai test policy/service và chạy thêm ba integration class Payment/Refund/Revenue. Không có test class bị xóa hoặc disable.
- MySQL 8.0.46 riêng dùng datadir mới, named pipe và TCP tắt. Flyway V13–V15 PASS với baseline V12 dựng lại, trên cả schema không có dữ liệu nghiệp vụ và schema đã seed tài khoản/số dư. Dữ liệu seed được bảo toàn, lần chạy lại không ghi thêm, đúng 12 mã và 15 grant, không có grant mới cho ADMIN hoặc REFUND_CREATE. Kiểm tra audit từ chối lý do trống, actor không tồn tại và audit trùng đều bị DB chặn. Chuỗi clean V1–V15 chạy được V1 rồi dừng tại V2 do guard target lịch sử; chưa nghiệm thu full history ở môi trường đích.
- HTTP thật với grants do migration tạo ra: kiểm đếm khớp giải phóng SKU; approval cập nhật balance/ledger đúng một lần; Reject ghi audit và giữ khóa đến lúc phiếu kiểm kê lại hoàn tất; Cancel giữ khóa cho đến khi đề xuất thay thế được duyệt. Anonymous, CSRF thiếu, role sai, Manager tự approve/reject đều bị từ chối đúng policy.
- Chrome trên frontend build thật: Warehouse thấy chứng từ và thao tác Stocktake/Adjustment. Manager chỉ có hai grant Revenue đã dùng được bộ lọc và xem số liệu sau khi tách cổng UI Revenue khỏi Basic Reports. Frontend 169/169 và production build PASS.
- Payment đọc theo đơn tự lập, Sales Staff ghi thu, Manager chỉ đọc được xác minh bằng đơn fixture. Revenue date filter, dữ liệu trả về và role đã xác minh trên runtime cô lập. DEP-008 và Payment vẫn chờ writer/caller Sales/Returns thật. Refund giữ deny. Giữ mặc định tắt cho Inventory, Payment và Revenue đến khi rollout môi trường đích và nghiệm thu các điều kiện còn lại. INV-003/004 vẫn IN_PROGRESS.

#### Demo tái sử dụng

[Runbook demo Windows](demo-runbook.md) có startup/shutdown, cấu hình loopback, seed role và handoff TV2. Profile riêng bật Stocktake/Adjustment và Revenue sau khi Flyway xác minh V1, V12, V13–V15 và grant thực tế. V2–V11 không có trong history demo vì guard/tiền điều kiện lịch sử yêu cầu quy trình trên đích đã phê duyệt. Không giả lập V1–V15. HTTP smoke trên profile mới xác minh picker, kiểm đếm khớp, approve, reject/recount, cancel/reproposal, CSRF và Revenue permissions. Stop giải phóng hai cổng; restart giữ bốn balance, hai movement và một audit Reject. Bộ migration mục tiêu 45/45 PASS. Default triển khai giữ nguyên. Việc tiếp theo của TV1 là nghiệm thu đầy đủ history khi có đích hợp lệ, chụp bằng chứng demo và hỗ trợ đối soát DEP-008 sau khi có writer thật.

### Lịch sử đề xuất D10/D12 (đã supersede); P07 theo contract hiện hành

Các đề xuất own-only Manager và REFUND_CREATE provisional trong mục lịch sử này đã được thay bởi [decision 05/12/2026](sales-return-authorization.md); không dùng làm release gate mới. TV2 integration và nghiệm thu môi trường đích vẫn chưa hoàn tất.

Ma trận đề xuất tối thiểu dưới đây dựa trên [D10/D12 và các mục Sales/Reports](authorization-permission-matrix.md#d10--trạng-thái-chứng-từ-và-ownership), FR-PAY-01–06 và FR-RPT-01/02/05. Các ô là phạm vi đề xuất, chưa phải quyền đã phát hành. Mặc định từ chối truy cập ngoài phạm vi đã xác định.

| Role | Đọc đơn bán (`SALE_READ`) | Payment | Refund | Revenue Reports |
|---|---|---|---|---|
| ADMIN | Không đề xuất | Không đề xuất | Từ chối | Không đề xuất |
| MANAGER | Đề xuất đọc đơn mình lập | `PAYMENT_READ` trên đơn mình lập, theo guard hiện tại | Từ chối | Tổng hợp khi có cả `REPORT_REVENUE_READ` và `REPORT_SALES_READ` |
| SALES_STAFF | Đề xuất đọc đơn mình lập | `PAYMENT_READ` và `PAYMENT_CREATE` trên đơn mình lập | `REFUND_CREATE` vẫn provisional DENY. Actor và scope cần duyệt riêng cùng transition của TV2. | Không đề xuất |
| WAREHOUSE_STAFF | Không đề xuất | Không đề xuất | Từ chối | Không đề xuất |

- **D10/D12 (history, superseded):** Các câu hỏi cũ về own-only Manager và `SALE_READ` đã được thay bằng policy APPROVED 05/12 và bổ sung SALE_READ 06/12. Không dùng mục lịch sử này làm release gate mới. Projection Payment vẫn giữ nguyên và service tiếp tục enforce scope chứng từ.
- **P07 Reports:** Đề xuất xác nhận lịch `Asia/Ho_Chi_Minh` và hai ngày chọn đều được tính. Chuyển từ 00:00 ngày đầu đến 00:00 ngày sau ngày cuối thành khoảng UTC `[start,end)`. Dùng `completed_at` cho bán, `confirmed_at` cho trả và `paid_at`/`refunded_at` cho đối soát tiền. Ví dụ 00:00 ngày 10/12 tại Việt Nam là 17:00 UTC ngày 09/12. Quy tắc kỳ đã kiểm thử trên fixture và đang chờ nghiệp vụ duyệt.
- **P07 Return (superseded proposal):** Quy tắc cũ đề nghị nhóm chốt ngày hoàn tất là ngày 1 hay ngày 0. Đã được thay bằng quyết định được duyệt: ngày hoàn tất là ngày 1, chặn từ 00:00 ngày thứ 8 theo lịch `Asia/Ho_Chi_Minh`; xem [Sales/Return authorization](sales-return-authorization.md).
- **Rollout:** `PermissionCode` đã có đủ năm mã, nhưng `REFUND_CREATE` bị `PermissionPolicy` từ chối kể cả khi DB có mapping. Source migration hiện chưa đăng ký/cấp năm mã này. Sau phê duyệt, chuẩn bị manifest tối thiểu, chọn version cùng TV2, kiểm thử cô lập và đối chiếu actual grants trên đúng môi trường. Grants trong fixture chỉ dùng nghiệm thu.

## 10. Sales–Payment Integration Contract

- **PAY-001 API:** `PaymentController` dùng `GET /api/v1/sales-orders/{id}/payments?page=0&size=20` → `PaymentService.history` trả `PaymentPage` (số dư và lịch sử). `POST` cùng đường dẫn nhận `{amount, method}` và header `Idempotency-Key` dạng UUID v4 → `PaymentService.recordPayment(long, String, PaymentMethod, UUID)` trả `RecordedPayment`. Tạo mới 201, replay 200 với payment gốc và số dư hiện tại. Dùng cùng key và payload khi retry trên cùng order. Khác amount/method/actor trả 409. Hai khoản hợp lệ phải dùng hai key. Payment number dẫn xuất từ order/key, dùng unique constraint hiện có và được tra sau khi khóa order. Rollback không giữ key. Chữ ký ba tham số phục vụ core nội bộ.
- **UI và rollout:** gắn `PaymentPanel` với `orderId` dạng chuỗi và `permissions` từ server. Panel lưu UUID theo đơn trong sessionStorage của tab cho tới khi xác nhận kết quả. Sau reload kiểm tra lịch sử và nhập lại đúng số tiền/phương thức; không lưu payload hoặc credentials. **WORKING_ASSUMPTION D10/D12:** cần grant tương ứng và actor hiện tại phải là creator của order, kể cả MANAGER. Kiểm tra trước khi đọc lịch sử hoặc replay. Projection chỉ chứa số dư và thông tin giao dịch cơ bản, không có actor, customer hoặc ghi chú. Fixture dùng MANAGER: PAYMENT_READ, SALES_STAFF: PAYMENT_READ + PAYMENT_CREATE, ADMIN/WAREHOUSE_STAFF: không grant. API/capability mặc định tắt (`csm.payment.enabled=false`) tới khi chốt scope/projection, grant và xác minh Sales thực tế. PAYMENT_VOID/REFUND_CREATE chưa được cấp.

- **Input và số dư:** dùng ID `sales_order.id` (decimal string qua API), đọc `status` và `total_amount` từ order dưới khóa. Matrix G5 cho phép ghi thu ở CONFIRMED/COMPLETED, từ chối DRAFT/CANCELLED. Chỉ nhận VND nguyên đồng dương trong miền DECIMAL(19,0) và phương thức V1. Bản ghi mới là RECORDED. Paid gross = tổng RECORDED; paid net = gross trừ refund; outstanding = total_amount trừ giá trị return CONFIRMED và paid net. Dùng trạng thái UNPAID/PARTIALLY_PAID/PAID suy ra theo design; CANCELLED là NOT_APPLICABLE. Từ chối amount vượt outstanding trước khi ghi. VOIDED chỉ dành cho bản ghi nhầm khi chưa nhận tiền, theo quyền riêng.
- **Transaction và khóa — WORKING_ASSUMPTION:** PAY-001 khóa order trước khi đọc aggregate và ghi payment trong cùng transaction. Cancel/Return của TV2 sở hữu transaction; PAY-002 tham gia transaction đó. Chốt cùng thứ tự khóa order → các payment liên quan theo ID tăng, đối chiếu với thứ tự khóa kho của caller trước khi nối. Không dùng transaction riêng để refund. Xác minh aggregate dưới khóa, unique payment_no/refund_no, và guard trạng thái/chống ghi lặp của caller. Số chứng từ duy nhất không tự chống được retry tạo chứng từ mới. Correlation của retry PAY còn INTEGRATION_PENDING, không tự loại hai khoản thu hợp lệ chỉ vì cùng số tiền.
- **Complete/Cancel/Return:** Complete dựa vào bàn giao, không phụ thuộc đã thu đủ. Cancel CONFIRMED trước bàn giao hoàn toàn bộ tiền thực thu còn phải hoàn và đảo toàn bộ movement. Refund dương, liên kết payment gốc, tối đa phần gốc chưa hoàn. Refund khi cancel có return_id null; refund khi trả hàng liên kết đúng return cùng order và tổng khớp giá trị dòng trả. Kiểm tra quyền chuyển trạng thái và quyền refund trước mutation theo policy đã duyệt. Nếu có lỗi, trạng thái, tiền, balance và ledger rollback cùng nhau.
- **Thời gian và actor — INTEGRATION_PENDING:** writer ghi UTC bằng UtcTimeProvider cho paid_at/created_at/updated_at; refund ghi refunded_at/created_at; void ghi voided_at khi áp dụng. Actor lấy từ server. TV2 cung cấp completed_at/cancelled_at của order và confirmed_at của return trong cùng transaction với chuyển trạng thái. Test hợp đồng với fixtures trước và xác minh trên writer thật khi tích hợp.
- **PAY-002 core:** `RefundService.refundForCancellation(long orderId, String reason)` hoàn toàn bộ phần còn lại của từng payment RECORDED trên order CONFIRMED. `RefundService.refundForReturn(long orderId, long returnId, List<Allocation>)` nhận `Allocation(long paymentId, String amount)` cho từng payment gốc, một allocation mỗi payment. Cần order COMPLETED đã thanh toán đủ, return DRAFT cùng order, tổng allocation bằng tổng dòng trả và mỗi khoản không vượt phần còn hoàn. Hai method trả `List<RefundReceipt>`. Không có API refund độc lập.
- **TV2 caller — INTEGRATION_PENDING:** mở transaction READ_COMMITTED, gọi `SalesOrderRepository.findByIdForUpdate` trước khi đọc/chuyển trạng thái hoặc khóa dòng liên quan. Trước khi ghi trạng thái, nhập lại kho hoặc hoàn tiền, kiểm tra permission chuyển trạng thái, cửa sổ trả và lượng trả. Phiếu trả và mọi dòng nguồn phải cùng order (`sales_order_item.order_id = sales_return.order_id`); payment allocation cũng phải thuộc order đó. Từ chối toàn bộ giao dịch nếu có dòng lệch đơn. Theo policy APPROVED 05/12, Manager thao tác chéo chứng từ; Sales Staff chỉ trên order và Return do mình lập. Chỉ cần `REFUND_CREATE` khi tổng hoàn server-side dương; zero vẫn cần transition permission, scope và state validation. Với khoản dương, gọi RefundService trước khi chuyển trạng thái rồi ghi Cancel/Return và đảo kho/restock cùng transaction. Service yêu cầu transaction hiện hữu, khóa order rồi payment theo ID tăng. Unique refund number dẫn xuất từ order/return và payment; lặp một nguồn đã hoàn trả conflict, rollback cho phép thử lại. Giữ thứ tự khóa payment và kho nhất quán trên mọi caller.
- **DEP-008:** `payment` giữ amount, status RECORDED/VOIDED, paid_at và order_id. `payment_refund` giữ amount, refunded_at, payment_id và return_id tùy nguồn; mỗi dòng đã commit là sự kiện hoàn, không có enum trạng thái refund riêng. Thu gộp từ RECORDED, thu ròng trừ refund, dư phải thu dùng tiền thu ròng và giá trị return CONFIRMED. Báo cáo doanh thu vẫn trừ giá trị return đúng một lần, theo mục 11.

## 11. DEP-008 — Working Reporting Contract

| Điều khoản | Mức độ | Contract |
|---|---|---|
| Doanh thu | CONFIRMED | Gross trước hàng trả = tổng `sales_order.total_amount` của COMPLETED; DRAFT/CONFIRMED/CANCELLED bị loại. V1 không có discount. Net = gross trừ giá trị return CONFIRMED (`quantity × unit_refund_amount`); không trừ cash refund lần nữa. Hoàn tất theo bàn giao, độc lập việc đã thu đủ. |
| Thu, hoàn, còn phải thu | CONFIRMED | Thu = tổng payment RECORDED, bỏ VOIDED; hoàn = tổng `payment_refund.amount` đã ghi; thực thu ròng = thu − hoàn. Dư phải thu theo đơn đủ điều kiện = (giá trị đơn − hàng trả CONFIRMED) − thực thu ròng. CANCELLED có payment status NOT_APPLICABLE. Không thêm KPI công nợ/cash vào Reports V1 nếu scope chưa duyệt; dùng số này để đối soát. |
| Số lượng | CONFIRMED / WORKING_ASSUMPTION | Số bán lấy line của COMPLETED, số trả lấy toàn bộ quantity của return CONFIRMED, không dùng restock_quantity làm số trả. Net units = bán − trả. Đề xuất nhóm theo product_id, SKU/tên hiển thị dùng snapshot phù hợp; group theo category chưa cần cho P0 và không có snapshot category trên dòng bán. |
| Kỳ báo cáo | WORKING_ASSUMPTION | Asia/Ho_Chi_Minh, từ đầu ngày đầu kỳ đến đầu ngày sau ngày cuối kỳ, chuyển UTC, [start,end). Sale theo completed_at; return theo confirmed_at; nếu đối soát dòng tiền theo kỳ, dùng paid_at và refunded_at. Return kỳ sau làm giảm kỳ sau, cash refund kỳ khác không làm đổi doanh thu. P07 vẫn mở, kể cả mốc 7 ngày lịch của Return. Giữ date filter release sau khi chốt. |
| Schema/provider | IMPLEMENTED / INTEGRATION_PENDING | V1 có `sales_order(id,status,completed_at,total_amount)` → `sales_order_item(order_id,product_id,sku_snapshot,product_name_snapshot,quantity,unit_price,line_total)`. `sales_return(order_id,status,confirmed_at)` → `sales_return_item(return_id,sales_order_item_id,quantity,restock_quantity,unit_refund_amount)`. `payment(order_id,status,amount,paid_at)` → `payment_refund(payment_id,return_id,amount,refunded_at)`; return_id có thể null khi hủy đơn. TV2 sở hữu snapshot/trạng thái/ngày Sales/Returns; TV1 PAY sở hữu thu/hoàn. Cần xác nhận writer ghi các facts đúng lúc trong cùng transaction trước khi dùng dữ liệu thật. |
| Aggregation | WORKING_ASSUMPTION | Aggregate order, return lines, thu và hoàn riêng ở đúng grain rồi nối hoặc UNION theo kỳ/ID; không join thẳng nhiều bảng one-to-many. Tiền VND nguyên đồng, quantity nguyên đơn vị sản phẩm, ID/tiền/quantity trả chuỗi theo P05. Chỉ fixture tách biệt trong giai đoạn chuẩn bị. |

**Ca đối soát:** Đơn COMPLETED 2 × 100 → gross/net 200, bán 2. Đơn CONFIRMED hoặc CANCELLED → doanh thu và số bán 0; refund hủy chỉ xuất hiện ở đối soát tiền. Thu 80 trên đơn vừa hoàn tất trị giá 200 → thu 80, còn 120, doanh thu vẫn 200; payment VOIDED bị loại. Một return CONFIRMED 1 × 100 trên đơn đủ điều kiện → giảm 100, trả 1 dù restock 0, refund 100 không giảm thêm. Trả toàn bộ cùng kỳ → net và net units bằng 0. Bán kỳ A, xác nhận trả kỳ B, hoàn tiền kỳ C → A +200, B giảm theo giá trị trả, C chỉ đổi dòng tiền. Kỳ rỗng → tổng 0/danh sách rỗng. Nhiều payment và nhiều return lines → mỗi order, sale line, return line và refund chỉ được cộng một lần. Test biên đúng start được tính, đúng end sang kỳ kế.

**Cổng tích hợp:** xác nhận order lock và transaction owner trước nối PAY; kiểm tra rollback/cạnh tranh và ledger trên DB tách biệt; xác nhận P07 và đối soát Reports với dữ liệu writer thật; smoke role/UI trên cùng revision trước chốt gói nộp.

## 12. Release Verification Checklist

- [x] Clean frontend install với Node 24.20.0/npm 11.19.0 trong thư mục riêng sau `3091c53`. `npm ci`, 158 test và production build PASS.

Baseline nghiệm thu `be99a0f`. Nhóm 226 backend test mục tiêu có 225 PASS và một fixture Product thiếu grant. Sau khi đồng bộ fixture với `INVENTORY_READ`, 15 test Product/Payment/Reports và Maven package PASS; 2 test Payment/Refund chạy lại PASS với kiểm tra DENY dùng policy thật. Không đổi code production hoặc migration.

| Demo và trạng thái | Actor / điều kiện | Thao tác và kết quả kỳ vọng | Bằng chứng |
|---|---|---|---|
| Identity và Staff — VERIFIED cô lập | ADMIN có quyền Staff, một tài khoản nhân viên thử nghiệm | Đăng nhập, đổi mật khẩu, đăng xuất. Tạo/sửa/khóa tài khoản thử nghiệm và xác minh phiên cũ bị từ chối. | `AuthenticationHttpTest`, `AuthorizationHttpTest`, `StaffManagementIT`, `PasswordChangeIT`. Còn ảnh/video hai phiên trên bản demo. |
| Category và Product — VERIFIED cô lập | MANAGER có quyền thao tác, Category active, có `INVENTORY_READ` khi xem tồn | Tạo Category và Product, đọc số dư 0, thử mã trùng và ngừng Category đang được tham chiếu. Sửa giá bằng quyền đúng, giữ độ chính xác VND. | `CategoryProductReferenceIT`, `ProductInventoryCreationIT`, test frontend. Còn ảnh form, lỗi conflict và số dư. |
| Supplier và Customer — VERIFIED cô lập | MANAGER thao tác Supplier, SALES_STAFF có grant tạo/sửa Customer | Tạo/sửa hồ sơ thử nghiệm, kiểm tra đọc lại và quyền theo vai trò. Supplier inactive bị từ chối với tham chiếu ghi mới theo contract. | `PartnerReferenceIT`, `CustomerContactIT`, security/service tests. Còn ảnh danh sách và chi tiết theo role. |
| Inventory Reports và Movement History — VERIFIED cô lập | MANAGER có bốn quyền đọc theo Reports; fixture có tồn và movement | Lọc tồn thấp/hết hàng, đọc lịch sử theo SKU/ngày và đối chiếu số lượng. | `ReportsOverviewIT`, `InventoryMovementReportIT`, `ReportsSecurityTest`. Còn đối chiếu bản demo với writer thực tế. |
| Payment và Refund — MERGED, DISABLED/INTEGRATION_PENDING | SALES_STAFF có quyền đã xác minh, đơn mình lập, caller TV2 sẵn sàng | Ghi thu một phần, gửi lại cùng key, hoàn trong Cancel/Return và đối chiếu state, tiền và kho. | `PaymentRecordingIT`, `RefundWorkflowIT`. Còn E2E caller thật, demo UI và grant runtime. |
| Revenue Reports — MERGED, DISABLED/INTEGRATION_PENDING | MANAGER có đủ hai grant, P07 chốt, writer TV2 sẵn sàng | Chọn kỳ bán, kỳ trả và kỳ hoàn. Kỳ trả giảm doanh thu một lần, kỳ chỉ hoàn không làm giảm lần nữa. | `RevenueReportIT`, `RevenuePeriodTest`. Còn đối soát DEP-008 qua writer thật và ảnh báo cáo bản demo. |

Trạng thái VERIFIED ở bảng này chỉ áp dụng cho bằng chứng ghi ở từng dòng. [Bộ minh chứng TV1](tv1-acceptance-evidence.md) bổ sung ảnh Chrome thật cho Stocktake/Adjustment, Revenue và role bị từ chối trên demo cô lập. [Checklist migration](target-migration-checklist.md) dùng khi operator được phép rollout. Payment và Revenue đã được bật trong môi trường cô lập để kiểm thử. Runtime rollout và nghiệm thu writer thật vẫn còn chờ.

- [ ] Login/logout, CSRF, quyền và thu hồi phiên; Staff theo role.
- [ ] Category/Product và Supplier/Customer; Product mới có đúng một số dư 0.
- [ ] Purchase Draft/Confirm; Stock In đúng số, ledger đúng nguồn, rollback và chống confirm lặp.
- [ ] Sales Draft/Confirm; Stock Out đúng số và không bán vượt tồn.
- [ ] Payment/Complete/Cancel; refund và đảo kho đúng khi áp dụng.
- [ ] Returns/Refunds đúng điều kiện, lượng, giá và restock.
- [ ] Stocktake/Adjustment đúng scope và khóa SKU.
- [ ] Báo cáo tồn và doanh thu/số bán/trả khớp dữ liệu thật.
- [ ] Backend tests cần thiết PASS, frontend tests và production build PASS.
- [ ] Demo UI trên role thật của môi trường demo; không còn lỗi nghiêm trọng về bảo mật/dữ liệu.
- [ ] Revision tích hợp có trên main và có thể chạy lại từ hướng dẫn.

## 13. Submission Checklist

Danh sách dự kiến. Nhóm đối chiếu yêu cầu nộp thực tế trước khi chốt.

- [ ] Source tích hợp, README/hướng dẫn chạy và setup DB/migration theo runtime demo.
- [ ] Yêu cầu/phạm vi, kiến trúc, thiết kế DB/ERD và báo cáo đồ án.
- [ ] Ảnh/video minh chứng nghiệp vụ, test evidence và phân công/đóng góp.
- [ ] Rà soát file nộp và secrets; tổng hợp source, tài liệu và minh chứng lên Google Drive.
