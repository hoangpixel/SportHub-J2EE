# Support Email hai chiều — 18/11/2026

**DONE offline: 63 tests PASS, 0 FAIL/ERROR/SKIPPED. Chưa nghiệm thu MySQL/Gmail/UI thật.** Giữ nguyên Flyway/seeder đã triển khai; không bootstrap, chạy migration, main hay SMTP. Không cần V3 vì không đổi schema.

## Contract đã bổ sung

Module hiện là Support Conversation, không phải chat riêng. Phase 1 đã có xác nhận tạo yêu cầu gửi User (`REQUEST_RECEIVED`) và thông báo public reply gửi User (`PUBLIC_REPLY_RECEIVED`). Xác nhận tạo yêu cầu không thay thế thông báo cho người xử lý.

Thêm `CUSTOMER_MESSAGE_RECEIVED` cho initial customer message và mọi customer follow-up, kể cả customer tiếp tục hội thoại sau staff outreach. ID-only event được publish trong transaction đã lưu message; listener cũ chỉ xử lý AFTER_COMMIT. Rollback không enqueue/mail. Giữ SMTP ngoài transaction và không làm mất message khi mail lỗi.

Recipient policy, kiểm tra lại tại dispatch:

1. Hội thoại có assignee: chỉ gửi assignee hiện tại, ACTIVE, operator, MANAGE_SUPPORT, được xem/scope hợp lệ và email single mailbox hợp lệ. Không gửi customer/sender cho chiều này. Reassignment trước dispatch dùng assignee mới. Assignee mất quyền/inactive/email sai thì skip, không tự chuyển sang admin khác.
2. Chưa có assignee (đặc biệt ticket mới): chỉ gửi **Admin được owner cấu hình rõ bằng `SUPPORT_EMAIL_UNASSIGNED_ADMIN_ID`**, recheck ACTIVE/admin/view/permission/email. Không duyệt danh sách toàn bộ staff/admin, không tự chọn người có ID nhỏ nhất và không thay assignment. Giá trị mặc định `0` = chưa cấu hình, skip an toàn. Muốn nhận mail ticket mới bắt buộc cấu hình ID Admin tiếp nhận trước khi bật thật.
3. User vẫn nhận một email receipt khi tạo ticket; Staff/Admin có một notification riêng. Hai loại event khác nhau có chủ đích, không phải gửi lặp cùng recipient. Staff public reply tiếp tục chỉ gửi User.

Các thao tác assignment/status/reopen/contact-grant/audit reason không phát email. Model chỉ có public TEXT; chưa có endpoint/visibility cho internal-message notes. Không xây thêm module này. Audit/status notes hiện có không được gửi qua email; future private-note feature phải giữ producer tách khỏi public message event. Initial proactive staff outreach tiếp tục không tự phát receipt/reply email theo contract Phase 1.

Template UTF-8 cố định chỉ có mã hội thoại và hướng dẫn đăng nhập. Không subject/content/name của người dùng, internal note, email account, password, OTP, JWT hoặc secret trong body/log.

## File sửa

- `sporthub-api/src/main/java/com/sporthub/event/SupportEmailNotificationEvent.java`: thêm kind chiều customer → operator.
- `sporthub-api/src/main/java/com/sporthub/service/SupportService.java`: publish kind mới sau save initial/follow-up; không thay permission/assignment/status/API.
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailRecipientResolver.java`: recipient assignee/explicit triage admin và recheck authorization.
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailTemplate.java`: template customer-message notification.
- `sporthub-api/src/main/resources/application.properties`, `sporthub-api/.env.example`: thêm triage ID default 0, giữ SUPPORT_EMAIL_ENABLED default false. Không sửa `.env` thật.
- `sporthub-api/src/test/java/com/sporthub/service/SupportEmailIntegrationTest.java`: cập nhật contract receipt/follow-up và thêm 12 test.
- `sporthub-api/src/test/java/com/sporthub/service/SupportEmailSafetyTest.java`: flag-off kiểm tra tất cả event kinds.

Listener, executor, deduplicator và MailService hiện có được tái sử dụng, không viết lại. Dedup key vẫn kind/conversation/message, process-local, bounded TTL; hạn chế duplicate/concurrent replay cho retained key, không exactly-once/durable. Restart/multiple instance/queue full/SMTP lỗi có thể mất hoặc lặp notification; không auto retry delivery không chắc chắn. Có race authorization thay đổi sau resolve và trước SMTP; không giữ DB lock trong network I/O.

## Test thực tế

Lệnh trong `sporthub-api`:

```powershell
mvn test "-Dtest=SupportEmailIntegrationTest,SupportEmailSafetyTest,SupportServiceIntegrationTest,SupportRealtimePublisherTest,SupportMigrationTest"
```

Chạy bằng owner Maven cache: `-Dmaven.repo.local=C:\Users\mhoang\.m2\repository`. H2 + mock MailService, không mở MySQL/Gmail.

| Nhóm | PASS |
|---|---:|
| SupportEmailIntegrationTest | 35 |
| SupportEmailSafetyTest | 6 |
| SupportServiceIntegrationTest | 19 |
| SupportRealtimePublisherTest | 1 |
| SupportMigrationTest | 2 |
| Tổng | **63** |

Nghiệm thu offline: initial receipt + đúng triage admin, không broadcast; follow-up lặp nhiều message; current assignee/reassignment; revoked scope/permission; invalid/inactive recipient; customer rollback; SMTP failure giữ message; concurrent replay; public reply; event sai/deleted; internal audit/status không mail; flag off; plaintext template/privacy; dedupe cache/restart limits.

Run 1: 62 PASS, 1 ERROR vì test reassignment thiếu reason theo policy thực tế. Chỉ sửa test fixture thêm reason, không nới service policy. Evidence giữ nguyên `.audit-local/support-email-two-way-20261118-run1.txt`.

Run 2: **63 PASS**, Maven BUILD SUCCESS lúc **22:58:27 UTC+07**, log `.audit-local/support-email-two-way-20261118-run2.txt`. `git diff --check` scoped PASS (cảnh báo LF/CRLF normalization). Không chạy lại full backend/frontend build vì phạm vi này chỉ thay Support notification; không nhận kết quả focused là production/full regression acceptance.

## Checklist owner test UI/Gmail thật (CHƯA CHẠY)

1. Chỉ chạy sau khi target J2EE riêng đã được xác nhận, Flyway/Hibernate startup đạt. Không dùng database .NET/legacy/3307. Dùng Gmail owner kiểm soát cho hai tài khoản khác nhau: User + Admin (hoặc Staff được Admin cấp contact/scope và assignment).
2. Cấu hình SMTP riêng theo hướng dẫn mail hiện có; không đưa App Password vào Git/chat/log. Đặt `SUPPORT_EMAIL_UNASSIGNED_ADMIN_ID` đúng ID Admin tiếp nhận và chỉ bật `SUPPORT_EMAIL_ENABLED=true` trong runtime test được duyệt. Không cần bật Password Reset để test Support.
3. User tạo yêu cầu: message lưu/UI thấy conversation; User nhận receipt, đúng Admin tiếp nhận nhận notification; admin khác không nhận.
4. Admin nhận xử lý/trả lời công khai: User nhận notification. User tiếp tục nhắn hai lần: đúng assignee nhận hai notification tương ứng hai message, không gửi cả staff list. Có thể dùng hai browser profiles để tránh nhầm phiên.
5. Chuyển giao hợp lệ có reason rồi User gửi tiếp: người mới nhận. Thu quyền/scope hoặc vô hiệu hóa assignee: không gửi sang người khác. Với Staff, phải có grant/scope và MANAGE_SUPPORT theo policy sẵn có.
6. Status/assignment/audit reason không sinh email. Không dùng ô public message làm internal note: hệ thống chưa có private-message-note UI/API riêng.
7. Kiểm tra email chỉ có mã hội thoại/hướng dẫn, không có nội dung trao đổi/note/token. Email link không tự đăng nhập.
8. Khi tắt flag: message vẫn lưu/UI/realtime hoạt động, không gửi email. Sau test giữ flag tắt nếu chưa có quyết định activation.

Chưa chứng minh inbox delivery/spam/delay/SMTP provider failures thật, MySQL transaction behavior hoặc thao tác UI/browser thật trong lượt này. Không dùng hai lần nhấn Send (hai message ID) để kiểm tra dedup event: đó là hai message hợp lệ và có thể tạo hai email.

Giữ 11 tracked deletions, không stage/commit/push/reset/restore/clean. Canonical Password Reset hash nguyên vẹn; V1/V2 và code Flyway/seeder không thay đổi trong task này.
