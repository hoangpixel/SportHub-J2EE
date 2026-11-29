# Email / Password Reset — offline hardening, 18/11/2026

**DONE trong phạm vi source, H2/mock và frontend tests/build. Deployment acceptance vẫn PARTIAL; Stage C2 MySQL execution tiếp tục BLOCKED và được owner tạm hoãn.** Nhánh `feat/email-notifications`. Không cần hoàn thiện live adapter để thực hiện phần phát triển này.

## 1. Audit trước khi sửa

Đã đọc frontend ForgotPassword, ModernAuthSlider, authService, axios interceptor, tests và cấu hình test/build; backend controller/DTO, reset service/crypto/config, challenge/rate entities/repository, MailService/SMTP, JWT/filter/user details, change-password, Google provider mapping/service, exception handlers và tests liên quan.

| Phần có sẵn | Đánh giá và quyết định |
|---|---|
| Email → OTP → verify → grant → mật khẩu mới → thành công | Đã nối đủ ba POST API; không viết lại flow hoặc thêm endpoint |
| SMTP text/UTF-8, sender cấu hình, validate input, sanitize lỗi | Có implementation/unit tests; giữ nguyên transport/interface |
| OTP HMAC + nonce, 300s expiry, tối đa 5 lần sai; grant hash/300s/một lần | Có service và H2 transaction tests; giữ nguyên thuật toán/quy tắc |
| Resend/cooldown/hourly/IP/account limits; rollback/concurrency | Đã có server enforcement/test; không đổi quota hoặc lock order |
| JWT credential version, reset/change-password invalidation | Đã có; bổ sung chứng minh tài khoản Google đã liên kết local, không sửa JWT nghiệp vụ |
| Google-only | Có guard không tạo local password; thêm test với provider row thực trong H2 |
| Frontend lỗi/loading/validation | Có phần lớn; phát hiện submit lặp trong cùng render turn, mất cooldown khi quay lại email, lỗi mạng bị báo như proof hết hạn, thiếu focus chuyển bước và giữ secret sau expiry |
| Lỗi HTTP DTO/JSON | Global handler chưa gắn no-store cho lỗi trước service; sửa scoped handler của Password Reset |
| Support Email Notification/OTP Gmail E2E | Không coi là đã triển khai/kiểm chứng trong lượt này; không mở rộng sang module Support notification mới |

Không thêm HTML mail, endpoint test-email, public mail relay, outbox/scheduler hay migration để giải quyết các thiếu sót UI.

## 2. File và thay đổi thực tế

| File | Thay đổi trong lượt này |
|---|---|
| `sporthub-user/src/components/auth/ForgotPassword.jsx` | Ref chặn submit đồng thời trước render; cooldown giữ khi quay lại email; thông báo mạng riêng không echo provider body; kiểm tra expiry tại thời điểm submit; validation mật khẩu trắng; xóa OTP/grant/password/confirmation khi hết hạn; focus input/alert/success; hiển thị địa chỉ do chính user nhập để kiểm tra đích |
| `sporthub-user/src/components/auth/ForgotPassword.test.jsx` | 7 → **14 tests**; clock Date/interval kiểm soát, không chờ thật 1,1s để test expiry; thêm resend mới, cooldown, race submit, network retry, 429, stale timer tick, focus và whitespace |
| `sporthub-user/src/services/authService.test.js` | Thêm failure test chứng minh reset thất bại giữ session; production authService không đổi, chỉ xóa local login sau reset thành công như trước |
| `sporthub-api/src/main/java/com/sporthub/controller/PasswordResetController.java` | Handler cục bộ cho DTO validation/malformed JSON: generic 400, Cache-Control no-store, không echo submitted input |
| `sporthub-api/src/test/java/com/sporthub/security/PasswordResetHttpTest.java` | 4 → **6 tests**, thêm malformed JSON/password validation/no-store và 503 an toàn; giữ test exact public routes/XFF/JWT filter |
| `sporthub-api/src/test/java/com/sporthub/service/PasswordResetIntegrationTest.java` | 24 → **30 tests**, thêm Google+local/provider preservation/JWT revocation, Google-only không có local password, disable sau verify, biên 1 microsecond trước expiry, same-password grant retry, stale nonce không đốt attempt của challenge mới; cleanup provider fixture theo đúng user ID trong H2 |
| `sporthub-api/src/test/java/com/sporthub/service/PasswordResetDisabledTest.java` — mới | Unit test cả ba operation với flag false: 503 trước mọi DB/mail/executor/password-encoder access |
| Báo cáo này | Kết quả hiện tại và giới hạn acceptance |

Mail transport, reset business service/crypto/quota, JPA mappings, database/migration/DBML, datasource và default feature flag không đổi trong lượt này. Không thay module Huy/Đạt.

## 3. Hành vi sau sửa

- Request vẫn generic, không xác nhận email có account/được gửi thư; unknown, inactive, Google-only và throttle giữ cùng contract. UI không render raw response/error body. Lỗi mạng nói kiểm tra kết nối, không khẳng định OTP sai hoặc tài khoản tồn tại.
- Gửi/verify/reset có loading và chỉ một submit đang chạy. Cooldown 60s còn được giữ khi quay về form email; đây là guard UX trong component, server vẫn là nơi enforce quota. Refresh/unmount không biến local cooldown thành cơ chế bảo mật.
- Resend xóa OTP cũ và dùng challenge ID mới; OTP/grant/password chỉ nằm trong memory, không local/session storage. Timer dùng deadline; submit kiểm tra Date.now để không gửi proof đã hết hạn trong khoảng giữa hai ticks.
- Mật khẩu không khớp, quá ngắn/trắng hoặc vượt 72 UTF-8 bytes được báo tại UI; backend giữ validation/BCrypt limit. Hết hạn xóa các proof/password đang giữ, cho yêu cầu lại mã. Focus chuyển tới input mới, thông báo lỗi hoặc heading thành công; labels/status/alert/aria-busy được giữ.
- Reset thất bại do mạng vẫn giữ input/proof để thử lại khi còn hạn. Nếu server đã consume grant nhưng response bị mất, lần thử tiếp có thể bị từ chối; không tự nhận thành công, user cần login bằng mật khẩu mới hoặc yêu cầu mã mới. Không hứa retry reset là idempotent.
- Reset thành công không tự login/cấp JWT. Credential version tăng một lần và grant consumed như trước. Old JWT không hợp lệ khi HTTP/filter hoặc private WebSocket check lấy version mới. Google+local giữ provider link; Google-only vẫn không được dùng reset để tạo mật khẩu local.

## 4. Kiểm thử đã chạy thực tế

Log trong `.audit-local/email-offline-hardening-20261118/`; Surefire XML ở `sporthub-api/target/surefire-reports/`. Không chứa bản sao `.env`; inputs SMTP/JWT/HMAC của tests là fixture synthetic. H2 slice dùng embedded database/transactions, fake clock và mock MailService; không application main/seeders hay MySQL thật.

| Lệnh/nhóm | Kết quả cuối |
|---|---|
| Fresh Maven **clean verify** ngoài sandbox, offline cache | **BUILD SUCCESS**, compile/test/package/Boot repackage, exit 0; hoàn tất 18/11/2026 10:08:29 UTC+07 |
| Backend toàn bộ | **219 total = 216 PASS + 3 SKIPPED**, **0 FAIL / 0 ERROR** |
| PasswordResetIntegrationTest | **30 PASS**, H2/service/repository/transactions, clock kiểm soát, mock mail |
| PasswordResetHttpTest | **6 PASS**, MockMvc/filter/JWT, không network server |
| PasswordResetDisabledTest | **1 PASS**, pure mock, fail trước DB/mail |
| PasswordResetMigrationTest hiện có | **2 PASS**: static guards và DDL được trích/chuyển cho H2; **không chạy canonical MySQL procedure/guard/ACK** |
| MailConfigurationTest / SmtpMailServiceTest | **2 + 35 PASS**, không SMTP connection |
| Google integration/service/schema tests | **8 + 10 + 3 + 1 PASS**, H2/mock |
| WebSocketAuthInterceptorTest / SupportMigrationTest | **4 + 2 PASS**, giữ regression, không loại Support |
| Frontend targeted ForgotPassword | **14 PASS** |
| Frontend toàn bộ | **66/66 PASS**, **15 files**, exit 0 |
| Frontend production build | **PASS**, 2.942 modules; warning chunk >500 kB còn tồn tại, không phải build failure |
| MySQL migration/native constraints/runtime và Gmail/OTP inbox E2E | **NOT RUN / chưa kiểm chứng**, không suy từ offline PASS |
| Browser thật/mobile/screen-reader QA | **NOT RUN**; focus/DOM/state được test trong jsdom, responsive styles chưa nghiệm thu bằng browser |

Ba skipped là **1 SmtpMailSmokeTest + 2 RankHistorySeedMysqlTest** do không opt-in. Không tính skipped thành pass. Test MailDotenvBootstrapTest hiện có mock cả Dotenv và SpringApplication: có kiểm tra hàm bootstrap bằng fake, không load `.env` thật hay khởi động ứng dụng/seeders. Production flag không được bật: chỉ H2 test context có synthetic `security.password-reset.enabled=true` để exercise service; unit disabled test kiểm tra false.

Các lần chạy chưa đạt được giữ trong log, không giấu bằng kết quả cuối:

1. Lệnh frontend đầu chọn sai thư mục log nên **test chưa chạy**; sửa đường dẫn, không tính exit PowerShell đó là PASS.
2. Targeted frontend với fake toàn bộ timers có **13 timeout / 14 tests**, lỗi test harness. Đổi chỉ fake Date/setInterval/clearInterval để user-event/RTL dùng async queue bình thường; sau sửa targeted **14 PASS**, full **66 PASS**.
3. Maven lần đầu dừng trước compile vì local repository `C:\.m2\repository` không truy cập được. Retry với user cache trong sandbox gặp **AccessDenied/ZipFS** lúc compiler đọc JAR; chưa phải fresh build pass.
4. Đã được tool approval chạy **ngoài sandbox**, cùng source và cache có sẵn, không compile workaround/Surefire-only. Fresh clean verify cuối thành công như bảng trên. Không có auto-review rejection.

## 5. Lệnh tái lập offline

Trong `sporthub-api` (không application startup, opt-in thật bị tắt):

```powershell
mvn.cmd -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' '-Dsporthub.mail.smoke=false' '-Dsporthub.seed.mysql=false' clean verify
```

Trong `sporthub-user`, đã dùng Vite/Vitest programmatic API với **envDir:false** để không load `.env`, không đổi file config:

```powershell
@'
import { startVitest } from 'vitest/node';
const context=await startVitest('test', [], {run:true,envDir:false});
if(!context) process.exitCode=1;
await context?.close();
'@ | node --input-type=module
```

```powershell
@'
import { build } from 'vite';
await build({envDir:false,build:{outDir:'../.audit-local/email-offline-hardening-20261118/dist',emptyOutDir:false}});
'@ | node --input-type=module
```

Build được xuất vào ignored audit directory, không ghi đè dist/work đang có. Đây là build không nạp local env, không xác nhận deployment configuration/runtime API connectivity.

## 6. Acceptance và việc còn lại

**Offline development DONE:** API/UI flow, UX fixes và regression đã nêu có kết quả kiểm thử thật. **Deployment PARTIAL / C2 BLOCKED:** không thay trạng thái hoặc bỏ migration guards để unblock phần phát triển.

Trước tích hợp thật, cần owner quyết định thời điểm tiếp tục C2 với nguyên gate/backup/writer/transport/approval; sau migration mới có native MySQL constraints/concurrency và runtime schema validation trong harness không seeders. Sau đó mới review/approve feature activation và Gmail OTP E2E riêng. Không buộc hoàn thiện live adapter trong nhiệm vụ này, không mở lại manual rehearsal/3141 đã PASS.

Vẫn còn giới hạn có sẵn: mail queue nằm trong memory, không durable outbox; SMTP acceptance không chứng minh inbox delivery, có thể vào Spam; request generic không hoàn toàn constant-time; quota IP sau proxy/NAT cần policy deployment phù hợp; browser accessibility/mobile QA và bundle splitting chưa nghiệm thu ở đây. Support Email Notification/HTML/template/outbox không được triển khai mới chỉ để mở rộng scope.

Mặc định source vẫn `security.password-reset.enabled=${PASSWORD_RESET_ENABLED:false}`. Không đọc `.env` để đoán effective flag/secrets; không thay datasource. Canonical SQL SHA-256 giữ nguyên **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Giữ nguyên **11 tracked deletions**, mọi evidence/rehearsal cũ và thay đổi hợp lệ có trước; không commit/push/merge. Dừng ở kết quả phát triển offline này, chưa chuyển Stage D/Phase 3 hoặc C2 execution.

## Cập nhật browser QA sau hardening

Lượt tiếp theo ngày 18/11/2026 đã dùng Edge headless thật với API mock: **32 browser checks PASS**, sửa focus sau resend và contrast alert; frontend vẫn **66 PASS** và build PASS. Xem [báo cáo browser QA](email-password-reset-browser-qa-20261118.md) để biết screenshot, kết quả trước/sau và giới hạn. Mục Browser QA NOT RUN ở bảng trên là trạng thái tại thời điểm hardening trước lượt này; không nâng kết quả mock thành MySQL/Gmail E2E. Stage C2 vẫn BLOCKED.
