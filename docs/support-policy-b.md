# Support Policy B — nghiệm thu trong phạm vi đồ án

Ngày 20/11/2026. **POLICY B: ACCEPTED FOR ACADEMIC PROJECT SCOPE**, theo quyết định trực tiếp của owner. Đây không phải production-ready hoặc quyền triển khai/bật SMTP dài hạn.

## Kết quả nghiệm thu

| Hạng mục | Kết quả được giữ nguyên |
|---|---|
| Backend offline regression | 300 PASS trong offline allowlist đã xác minh; không phải mọi test external/MySQL đều được chạy |
| Frontend offline regression | 147 PASS |
| MySQL REST / realtime E2E | PASS trong phạm vi đã thử: 198 REST assertions PASS, realtime 6/6 PASS |
| Browser Edge thật | 23 checks PASS; **PARTIAL — OWNER ACCEPTED WITH KNOWN LIMITATIONS** |
| Gmail E2E | PASS: 6 SMTP accepted; owner-reported U=2, A=2, G=2, N=0 |
| Policy B | **ACCEPTED FOR ACADEMIC PROJECT SCOPE** |

Kết quả trên được tổng hợp từ các lượt kiểm thử trước; lượt cập nhật tài liệu này không chạy lại test, server, database, seeder hoặc SMTP. Các FAIL harness đã được phân loại/sửa và giữ evidence, không bị xóa hoặc đổi nhãn thành product PASS. Nhận thư Inbox/Spam là owner kiểm tra trực tiếp; Codex chỉ xác minh resolver/SMTP receipts, không tự truy cập Gmail.

Báo cáo nghiệm thu và kế hoạch Git: [support-policy-b-final-acceptance-20261120.md](audits/support-policy-b-final-acceptance-20261120.md). Coverage gaps vẫn ở backlog; quyết định của owner chấp nhận chúng trong phạm vi học tập, không biến NOT RUN thành PASS.

## Quy tắc authorization

- GENERAL: conversation không có cả venue và tournament. STAFF ACTIVE cần VIEW_GENERAL_SUPPORT hoặc MANAGE_GENERAL_SUPPORT; không cần contact grant/assignment. MANAGE_GENERAL_SUPPORT cho phép trả lời; VIEW-only không cho phép ghi.
- SCOPED: có venue hoặc tournament. Giữ VIEW_SUPPORT/MANAGE_SUPPORT và contact grant đúng customer/venue/tournament. Quyền GENERAL không mở scoped tickets.
- OWNER cần scoped permission, grant và ownership; không tự có GENERAL. OWNER+STAFF chỉ vào GENERAL khi có quyền GENERAL tường minh. ADMIN ACTIVE global; USER chỉ đọc hội thoại của mình.
- Assignment yêu cầu cả actor và target có quyền reply đối với conversation. Giữ quy tắc quản lý/reassignment/status và nhận trách nhiệm khi reply. Tạo hội thoại operator kiểm tra quyền MANAGE theo scope cuối trước khi lưu.
- Listing dùng SupportAccessPolicy.visibleTo để lọc SQL trước count/pagination; detail/messages/events/email dùng cùng phân nhánh general/scoped. Không lọc scope sau phân trang.
- DTO có venueId/tournamentId để UI phân biệt quyền reply; backend luôn là authority và kiểm tra lại.

## Permission catalog và cohort

Permissions.ALL có VIEW_GENERAL_SUPPORT/MANAGE_GENERAL_SUPPORT. PermissionSeeder đăng ký catalog; không tự thêm GENERAL vào defaults STAFF/OWNER. Database E2E đã có catalog/cohort fixture được duyệt; điều này không xác nhận mọi database khác đã được cấu hình.

RBAC gán permission theo role, không có user-permission riêng. Cấp GENERAL trực tiếp cho STAFF ảnh hưởng mọi thành viên STAFF. Khi chỉ chọn một nhóm, dùng capability role/cohort được owner duyệt và gán cho các tài khoản cũng có STAFF. Không tự cấp quyền toàn bộ STAFF hoặc dùng seeder development trong production. Onboarding permission/catalog cho môi trường khác cần approval riêng.

Generic contact grant cũ không thay thế quyền GENERAL. Scoped grant giữ nguyên semantics. Không hồi tố ticket/grant; nghiệm thu không cấp phép thay đổi dữ liệu cũ.

## Frontend, cache và realtime

Route Support đọc /users/me thay vì chỉ tin claims/localStorage. Sidebar/top navigation dùng profile mới khi chuyển route/focus; tách loading/denied/network/empty. HTTP 403 vô hiệu hóa cache/selection/controls đã mất quyền. Auth epoch và request revision ngăn response cũ phục hồi state sau 403 hoặc route recheck mới.

Silent refresh rebuild toàn bộ loaded prefix và kiểm tra detail của selection; không suy mất quyền chỉ vì ticket vắng ở page 0. Realtime events chỉ invalidation; REST luôn authorize lại. Không có bảo đảm push thu hồi quyền tức thời: UI có thể stale giữa các recheck, API vẫn kiểm tra permission/scope hiện tại.

## Email và giới hạn workflow

- User tạo ticket nhận confirmation; user tạo/gửi tiếp phát notification cho operator đủ quyền. Staff/Admin public reply gửi về customer. Recipient được resolver đọc lại từ DB, kiểm tra ACTIVE/role/scope, không tin email client.
- AFTER_COMMIT, resolver REQUIRES_NEW, plain-text UTF-8 privacy-safe; không đính kèm subject/nội dung trao đổi, token hoặc thông tin nội bộ. Lỗi mail không rollback nghiệp vụ Support đã commit.
- Dedup process-local/bounded TTL; không durable outbox, không exactly-once hoặc retry bảo đảm.
- Gmail nghiệm thu dùng runtime allowlist U/A/G/N và cap 6 trong launcher riêng. N có trong allowlist nhưng không được resolver chọn. Candidates example.invalid bị excluded không phải bằng chứng negative authorization.
- USER tạo ticket vẫn GENERAL. Không thêm scope selection hoặc suy scope từ booking/message khi chưa có contract USER–resource được duyệt. Scoped conversation đi qua workflow operator/contact grant. Không có private/internal-note feature mới; public TEXT được customer xem.
- Nghiệm thu một campaign không bật feature flags dài hạn và không cấp phép gửi mail hàng loạt ngoài allowlist đã duyệt.

## Backlog còn mở — owner chấp nhận giới hạn, không đổi thành PASS

| ID | Hạng mục / trạng thái thực tế | Việc còn làm |
|---|---|---|
| BROWSER-01 | NOT RUN kết hợp | Revoke trên loaded prefix >50 khi ticket chuyển page 0/page 1; pagination và revoke đã thử riêng |
| BROWSER-02 | NOT RUN nhánh bổ sung | PB-04: response HTTP-error cũ đến sau một check mới allowed; đã thử old allowed 200 đến sau new forbidden profile |
| BROWSER-03 | PARTIAL coverage | Toàn bộ customer history pages; browser contexts/multi-tab cross-account đồng thời |
| RACE-01 | NOT EXHAUSTIVE | Mọi timing giữa request/revoke/logout, authorize→SMTP, thay scope và concurrent page shifts |
| UI-01 | OPEN observation | Contrast menu header desktop; accessibility đầy đủ, keyboard/focus và toàn bộ staff/mobile variants |
| MAIL-01 | NOT RUN live permutations | Gmail venue/tournament/OWNER; campaign thực đã thử chỉ GENERAL U/A/G/N |
| MAIL-02 | NOT RUN live failure/restart | Provider failure/uncertain delivery, crash/restart; dedup chỉ process-local, không tự gửi lại |
| MAIL-03 | LIMITATION | Inbox là owner-reported aggregate; chưa đối chiếu từng header Message-ID/Inbox-vs-Spam hoặc negative observation window định lượng |
| DOC-01 | OPEN, có trước Policy B | Sai lệch DBML tĩnh được ghi bên dưới; chưa sửa/official parser validation trong task này |

Các mục trên không bị đóng bởi academic acceptance. Mọi sửa source/schema/outbox hoặc kiểm thử gửi thêm cần task/approval riêng, không tự triển khai tiếp.

## DBML Synchronization

- Path: docs/database/sporthub.dbml. Policy B không đổi Entity/table/column/FK/schema; DTO scope IDs và permission catalog là logic/data.
- DBML updated: NO. Migration cần cho Policy B: NO. Không tạo/chạy migration Policy B; V1/V2/canonical không đổi.
- Đối chiếu tĩnh trước đây có đủ bốn bảng Support/scope associations và 14 FK tương ứng V1; old/new_assignee_id là scalar audit IDs, không tự thêm FK.
- Giữ backlog sai lệch có trước: Ref ID→last_message_at với toán tử ?<? không hợp lệ; logical int IDs khác physical BIGINT; status/version/default/nullability khác V1; content TEXT so với TINYTEXT; enum/bit/timestamp precision và một số tên/index FK chưa exact.
- Không tuyên bố toàn bộ DBML hợp lệ hoặc khớp physical schema. Schema E2E đã được xác minh bằng migration/Hibernate/full-definition fingerprint và metadata riêng; kết quả đó không sửa hay validate DBML. Không đổi V1/V2/database để chạy theo sai lệch DBML.

## Evidence và khả năng bàn giao

Các báo cáo local sau nằm trong .audit-local/ đã Git ignore, **không tự xuất hiện trên GitHub**:

- policy-b-full-offline-20261119-1795080773783/report.md
- policy-b-api-e2e-20261119-1795091335472/report.md
- policy-b-browser-live-20261119-1795094098246/report.md
- policy-b-gmail-final-verification-20261120-1795143790761/report.md

Tài liệu nghiệm thu được đề xuất commit chỉ chứa tổng hợp đã làm sạch. Không stage raw receipts/logs/dumps, approval mailboxes, browser profiles, credentials hoặc compiled harnesses. Muốn chia sẻ evidence cần chọn lọc và review riêng; không chạy lại campaign để tạo evidence mới. Fixtures và trạng thái test local không phải backup database trong Git.
