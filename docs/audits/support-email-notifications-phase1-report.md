# Support Email Notifications — Phase 1, 18/11/2026

**DONE trong phạm vi implementation và kiểm thử offline.** Fresh Maven `clean verify`: **248 total = 245 PASS + 3 SKIPPED, 0 FAIL/ERROR**, gồm **29 test mới** cho Support email. **Chưa có MySQL/Gmail/runtime E2E và chưa bật gửi email Support thật.** Stage C2 Password Reset tiếp tục **BLOCKED/tạm hoãn**.

## 1. Audit luồng Support thực tế

Đã đọc SupportController/StaffSupportController, SupportService, SupportAccessPolicy; Conversation/Message/ConversationEvent/ContactGrant và repositories; DTOs, SecurityConfig; event/realtime publisher, MailService/SMTP/executor hiện có và Support tests.

- `POST /api/support/conversations` gọi `SupportService.createConversation`: lấy customer theo authenticated username, yêu cầu ACTIVE, lưu conversation + audit CREATED + initial TEXT message trong **cùng transaction**. `saveAndFlush` chưa phải commit. Chỉ thành công khi transaction ngoài cùng commit.
- `POST /api/staff/support/conversations` gọi `createStaffConversation`: requireContact, MANAGE_SUPPORT, ACTIVE customer có USER role; đây là **operator chủ động liên hệ**, khác customer gửi yêu cầu. Phase 1 **không phát receipt/reply email cho initial staff outreach**; không tự mở rộng semantics này.
- Cả `POST /api/support/conversations/{conversationId}/messages` và `POST /api/staff/support/conversations/{conversationId}/messages` dùng `sendMessage`. Actor lấy từ authentication, DTO chỉ có content. Service kiểm tra view/scope, không cho CLOSED; operator trả lời phải là ACTIVE ADMIN/OWNER/STAFF có MANAGE_SUPPORT, quyền xem/phạm vi hợp lệ. Reply có thể tự nhận/chuyển trách nhiệm, lưu message và assignment/audit nguyên tử. Customer follow-up có thể reopen RESOLVED.
- Model hiện chỉ có `SupportMessageType.TEXT`, không có visibility/internal-note message endpoint. TEXT không bị xóa là message công khai trong hội thoại. **Không giả định đã có internal-note feature**. Note về trạng thái/phân công nằm trong `SupportConversationEvent`, không phải public reply.
- `SupportChangedEvent` đang được publish rộng cho realtime invalidation và nhiều recipient username; không đủ phân loại receipt/reply, nên không dùng làm nguồn email. `SupportMessageCreatedEvent` tồn tại nhưng không có producer đang dùng, chứa response DTO/content; không tái sử dụng nó cho email.
- SecurityConfig yêu cầu authenticated cho Support; quyền chi tiết nằm trong service/policy. Không đổi endpoints, permissions, API response hoặc chức năng realtime.

## 2. Notification contract

Event nội bộ mới **`SupportEmailNotificationEvent(kind, conversationId, messageId)`**, chỉ ID/enum, không email/subject/content/name/token/entity. Không có endpoint publish/send-email tùy ý.

| Kind | Producer chính xác | Điều kiện kiểm tra lại trước dispatch |
|---|---|---|
| `REQUEST_RECEIVED` | Customer-origin create, sau khi initial message và audit đã lưu/flush, vẫn trong business transaction | Message đầu tiên của conversation, sender và initiatedBy đều là customer; message TEXT/not-deleted; customer ACTIVE và còn quyền xem |
| `PUBLIC_REPLY_RECEIVED` | `sendMessage` đã qua policy, sender khác customer | Message TEXT/not-deleted, thuộc đúng conversation, không phải initial message; sender hiện còn ACTIVE/operator + MANAGE_SUPPORT + quyền xem/scope; customer ACTIVE/còn quyền xem |

Recipient **duy nhất là customerUser.email hiện được đọc từ database**, không lấy từ client/event/realtime recipients. Kiểm tra địa chỉ single ASCII mailbox, không display name/group/list/control/header injection; transport MailService tiếp tục validation riêng. Không gửi cho operator/admin list. Không tự coi email ownership đã được xác minh: User hiện không có email-verification state; đây là rủi ro activation cần review riêng.

Initial staff outreach, customer follow-up, assignment/reassignment, OPEN/RESOLVED/CLOSED/reopen, contact grant/revoke, internal audit notes, `SupportChangedEvent`/`SupportMessageCreatedEvent`, unknown/mismatched/deleted source đều không phát email theo contract này. Nếu sau này thêm internal-note/visibility khác, phải review contract trước khi phát cùng email event; không suy mọi message mới là public reply.

Không yêu cầu sender vẫn là current assignee tại dispatch: hai reply hợp lệ đồng thời có thể đã chuyển trách nhiệm lần nữa. **Quyền/scope/status hiện tại vẫn được recheck**; thu hồi trước bước resolve sẽ suppress mail dù message đã commit. Đây là lựa chọn bảo thủ cho notification, không sửa kết quả nghiệp vụ Support.

## 3. Kiến trúc, transaction và privacy

```text
Support transaction: conversation/message/audit + publish ID-only intent
    ├─ rollback → không queue/mail
    └─ commit → @TransactionalEventListener(AFTER_COMMIT, fallbackExecution=false)
                 → flag check → process-local claim → bounded executor
                 → resolver REQUIRES_NEW/readOnly → transaction kết thúc
                 → MailService.sendText → mark suppression finished
```

Listener không fallback nếu event được publish ngoài transaction. Resolver là bean riêng được proxy transaction, tránh dùng persistence context đã commit còn bound vào callback. Chỉ trả detached scalar Delivery; `toString` redacted. Worker không giữ transaction/lock trong lúc SMTP I/O. Tests assert mail được gọi ngoài DB transaction và không có task/mail trước commit.

Tái sử dụng **MailService/SmtpMailService** sẵn có, UTF-8 text và SMTP sanitization. Hai template subject/body cố định chỉ thêm mã conversation dạng số và hướng dẫn đăng nhập mục Hỗ trợ. Không nhúng subject/message/reply/audit note, tên operator/customer, token, mật khẩu, email trong body hoặc URL do client cung cấp. Không thêm HTML/attachment/template tùy ý.

Dùng cùng cơ chế `ThreadPoolTaskExecutor` như OTP, nhưng **pool riêng** `supportEmailExecutor`: core 1, max 2, queue 100, không CallerRuns/retry, không chờ tasks khi shutdown. Không dùng chung queue OTP để Support flood không chiếm capacity reset password.

Lỗi executor submission/DB resolver/SMTP kiểu RuntimeException được xử lý trong notification layer, **không ném ngược làm thay đổi kết quả Support đã commit**. Chỉ log warning cố định, không original exception/cause, address/body/ID/provider text. Queue/SMTP uncertainty không được diễn giải thành rollback của transaction Support.

Flag mới **`notifications.support-email.enabled=${SUPPORT_EMAIL_ENABLED:false}`**; `.env.example` có `SUPPORT_EMAIL_ENABLED=false`. Default constructor binding cũng false. Flag false dừng trước dedupe/executor/DB/mail; chỉ H2 test context có override true với mock MailService. Không đọc/sửa `.env` thật hoặc xác nhận effective flag từ secret file.

## 4. Chống trùng và giới hạn delivery

`SupportEmailDeduplicator` dùng synchronized atomic claim, key đầy đủ **kind + conversationId + messageId**:

- Tối đa **10.000 entries/process**; queue/in-flight entry không bị TTL eviction.
- Sau finish (gửi thành công, skip không hợp lệ, lỗi resolver/SMTP hoặc queue rejection), giữ tombstone **24 giờ từ finish**.
- Duplicate trong lúc queue/in-flight hoặc tombstone còn được giữ không tạo thêm task/send attempt. Các reply message khác nhau vẫn có key khác nhau và được gửi riêng.
- Cache đầy và chưa có entry hết hạn: **fail closed/drop intent mới**, không evict entry còn bảo vệ. Claim không thành công không tạo tombstone; event được publish lại sau khi có capacity có thể được xét lại.
- Không auto retry sau SMTP error/timeout: server SMTP có thể đã nhận thư dù client thấy lỗi; giữ tombstone để hạn chế gửi lặp. Không hứa inbox delivery.

Mức bảo đảm là **hạn chế một attempt cho key đã claim trong retained window của một process**, không phải exactly-once, durable delivery hay cluster-wide idempotency. Sau 24h entry hoàn tất có thể được claim lại khi event được publish lại; process restart làm mất toàn bộ cache/queue. Nhiều instance có cache riêng có thể gửi trùng. Task bị hủy/crash trước send có thể mất email; crash sau SMTP acceptance có thể mất dấu và replay có thể trùng. Không outbox/notification table/receipt/schema migration trong Phase 1.

Quyền, email và trạng thái được kiểm tra tại bước resolve; có race giữa lúc transaction đọc kết thúc và SMTP gửi nếu dữ liệu/quyền tiếp tục đổi. Không giữ DB lock qua network để giả atomicity DB+SMTP. Template không đính kèm nội dung giúp giới hạn disclosure, không thay thế policy recipient/verification.

## 5. File thêm/sửa

| File | Vai trò |
|---|---|
| `sporthub-api/src/main/java/com/sporthub/event/SupportEmailNotificationEvent.java` — mới | Intent ID-only, hai kind, kiểm tra IDs |
| `sporthub-api/src/main/java/com/sporthub/service/SupportService.java` | Publish đúng hai điểm đã qua validation/policy, không đổi transaction/API |
| `sporthub-api/src/main/java/com/sporthub/repository/SupportMessageRepository.java` | Scalar query min(message.id) xác định initial message; không schema change |
| `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailRecipientResolver.java` — mới | Recheck persisted source/recipient/authorization trong read-only transaction mới |
| `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailTemplate.java` — mới | Hai template text cố định |
| `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailDeduplicator.java` — mới | Bounded/TTL claim và tombstone |
| `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailNotificationListener.java` — mới | After-commit, flag, enqueue/dispatch, failure isolation |
| `sporthub-api/src/main/java/com/sporthub/config/SupportEmailConfig.java` — mới | Pool riêng + dedupe dùng Clock provider/system UTC |
| `sporthub-api/src/main/resources/application.properties` | Chỉ append Support flag, giữ nguyên datasource/Password Reset settings có trước |
| `sporthub-api/.env.example` | Placeholder flag false, không credential thật |
| `sporthub-api/src/test/java/com/sporthub/service/SupportEmailIntegrationTest.java` — mới | 23 H2/mock cases, real services/policy/event/transaction boundaries |
| `sporthub-api/src/test/java/com/sporthub/service/SupportEmailSafetyTest.java` — mới | 6 mock/clock/concurrency/retention/default-off safety cases |
| Báo cáo này | Contract, test evidence và deployment limits |

Không sửa MailService/SMTP transport, controller/security, entities, DBML, canonical Password Reset migration, frontend hoặc module Huy/Đạt. Giữ nguyên các thay đổi hợp lệ chưa commit có trước.

## 6. Test đã chạy thực tế

Fresh `clean verify` **ngoài sandbox** với dependency cache local/offline, không compile workaround hoặc Surefire-only. Hoàn tất **18/11/2026 13:53:47 UTC+07**, elapsed **01:08**, exit **0**, có jar + Boot repackage. Không loại Support/Auth/Rank/Match.

| Nhóm | Kết quả |
|---|---:|
| SupportEmailIntegrationTest — mới | **23 PASS** |
| SupportEmailSafetyTest — mới | **6 PASS** |
| SupportServiceIntegrationTest / SupportRealtimePublisherTest / SupportMigrationTest | **19 / 1 / 2 PASS** |
| PasswordResetIntegrationTest / PasswordResetHttpTest / PasswordResetDisabledTest / PasswordResetMigrationTest | **30 / 6 / 1 / 2 PASS** |
| SmtpMailServiceTest / MailConfigurationTest | **35 / 2 PASS**, mock sender, không SMTP |
| MatchRankIntegrationTest / EloServiceTest | **25 / 2 PASS** |
| Toàn bộ backend | **248 total: 245 PASS, 3 SKIPPED, 0 FAIL/ERROR** |
| Frontend tests/build/browser | **Không chạy lại lượt này**: không đổi frontend. 66 PASS/build và 32 mock-browser checks của lượt trước là historical evidence |
| Real MySQL/Gmail/Support inbox E2E | **NOT RUN**, không có quyền hoặc tuyên bố đã đạt |

3 skipped vẫn là **1 SmtpMailSmokeTest + 2 RankHistorySeedMysqlTest** với opt-in false. Không tính skipped là pass. H2 tests dùng `AutoConfigureTestDatabase.Replace.ANY` và assert database product H2, synthetic users/roles/messages, controlled queue, Clock fixture và mock MailService. Không khởi động application runtime hoặc seeders; test Dotenv bootstrap hiện có chỉ dùng mock/SpringApplication giả như các lượt trước, không load `.env` thật.

Coverage mới:

- Receipt đúng sau commit, không queue trước commit; public reply gửi cho persisted customer và template không chứa nội dung riêng.
- Rollback create/reply đã publish intent vẫn không gửi mail, rows rollback; regression assignment/rollback hiện có cũng PASS.
- SMTP failure và queue rejection không đổi business result đã commit, không retry/không log sensitive provider exception.
- Duplicate/lặp về sau và **16 concurrent committed publications** reserve đúng một queued dispatch; các reply khác message ID gửi riêng.
- Recipient sai/multiple/display-name/header-injection, inactive customer, current account email thay đổi trước dispatch, unknown/mismatched/deleted message.
- Thiếu scope/permission trước reply; quyền hoặc grant bị thu hồi sau commit; scope recheck không dựa vào current assignee.
- Customer follow-up, audit/status/reopen/assignment, broad realtime/unused message DTO event, proactive staff create và forged kind/source không gửi.
- Publish ngoài transaction bị bỏ qua; flag false không chạm dependencies.
- Concurrent atomic claim, capacity, không expire in-flight, retention boundary và restart limitation bằng controlled clock.

Lượt compile đầu **BUILD FAILURE trước tests** do import wildcard làm tên `Role` bị ambiguous giữa entity và Spring annotation. Đã sửa sang explicit imports rồi chạy lại **clean verify đầy đủ**; không giấu lỗi hay loại test. Log cũ vẫn giữ. Existing H2 negative/concurrency tests có thể log constraint rejection chủ đích; kết quả JUnit failures/errors cuối là 0, không diễn giải mọi dòng ERROR Hibernate thành MySQL failure hoặc bỏ qua test failure.

Evidence local: `.audit-local/support-email-phase1-20261118/backend-clean-verify.log` (compile fail), `backend-clean-verify-retry.log` (fresh final pass), Surefire XML trong `sporthub-api/target/surefire-reports/`.

Lệnh tái lập trong `sporthub-api`:

```powershell
mvn.cmd -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' '-Dsporthub.mail.smoke=false' '-Dsporthub.seed.mysql=false' clean verify
```

## 7. Phase 2 và điều kiện trước khi bật Gmail

1. Chốt product contract cho staff-proactive conversations, delivery preferences/opt-out, verified recipient ownership và abuse/rate limits. Dedupe theo event không ngăn spam bằng nhiều conversation mới. Không giả định registration email đã verified.
2. Nếu cần durable/retry/multi-instance: thiết kế outbox + unique event key + worker leases + retry/backoff/dead-letter và retention trong migration review riêng. Trước đó không tuyên bố exactly-once; kể cả outbox cũng cần xử lý SMTP acceptance uncertainty.
3. Bổ sung aggregate metrics cho queued/sent/skipped/failure/capacity và runbook, không email/content/token trong labels/log. Định cỡ queue/cache/TTL, xử lý restart/shutdown và manual recovery có ownership evidence.
4. Chốt policy re-authorization khi user/scope đổi giữa commit và send; review race/PII. Nội dung thực tế tiếp tục xem trong portal sau login, không đính kèm internal note/message vào email.
5. Khi owner sẵn sàng mới thực hiện deployment/schema/runtime và SMTP smoke/E2E riêng trên môi trường/recipient được duyệt. App hiện có các mapping Password Reset chờ C2; không dùng flag Support để bỏ Hibernate/schema guards hoặc mở lại C2 ngầm. C2 không phải prerequisite để phát triển/test offline Phase 1.

**Default vẫn tắt**: `SUPPORT_EMAIL_ENABLED=false` và `PASSWORD_RESET_ENABLED=false` trong sample/source fallback. Chưa xác minh/gửi Gmail thật, chưa có MySQL acceptance cho notification/runtime. Canonical Password Reset SHA-256 giữ nguyên **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Giữ nguyên **11 tracked deletions**, manual rehearsal/3141/evidence cũ, datasource/secrets; không MySQL DDL/DML/CALL/ACK, commit/push/merge. **Dừng sau Phase 1 offline; không tự bật feature hoặc triển khai outbox/Phase 2.**
