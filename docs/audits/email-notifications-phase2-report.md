# Email notifications — Phase 2: Forgot Password bằng Gmail OTP

Ngày **16/11/2026**, nhánh **`feat/email-notifications`**. **PARTIAL ở mức deployment acceptance**: backend/frontend và automated tests hoàn tất; MySQL migration/live constraint tests, cấu hình secret mới và flow OTP nhận email thật **chưa xác minh**. Không mở Phase 3.

## 1. Baseline và bảo toàn

Đã đọc prompt Phase 2, AuthController/AuthService, User/repository, SecurityConfig, JwtService/filter, GoogleAuthService, UserService/change-password, exception handling, MailService/SMTP Phase 1, ModernAuthSlider/authService/login-session helpers, tests, migration conventions và DBML.

Giữ thay đổi Phase 1 và **11 deletions cũ** đúng trạng thái đầu lượt; không restore lịch sử audit/seed/migration bị xóa. Không đọc/sửa/sao chép `.env`, không lấy password thật từ file để tự kết nối DB/SMTP. Không sửa Rank/Elo/Rank Seasons, Booking, Scheduling, Tournament hoặc triển khai Support Email Notification. Không commit/push/merge.

Người dùng cung cấp kết quả Gmail smoke Phase 1 đã nhận thư vào Spam; đây là **evidence do người dùng báo**, không phải lần chạy lại của agent. Lượt Phase 2 không gửi email thật.

## 2. OTP, challenge và reset authorization

Luồng: request email → challenge/OTP → verify → grant → reset → đăng nhập lại. Challenge được lưu riêng, một row hiện hành/user, không tạo JWT đăng nhập từ OTP/grant.

- OTP gồm 6 chữ số, `SecureRandom.nextInt(1_000_000)`, zero-padded; TTL **300 giây từ phát hành**.
- Không lưu plaintext OTP. `otp_mac = HMAC-SHA256(secret, domain + user ID + nonce + OTP)`; nonce UUID mới mỗi lần phát hành. Secret **riêng**, Base64 ít nhất 32 random bytes, nằm ngoài DB; SHA-256 của mã 6 số đơn thuần không đủ bảo vệ offline nên không dùng cách đó.
- Public challenge ID là nonce ngẫu nhiên. Response request luôn có cùng cấu trúc/message/TTL và UUID, kể cả unknown/Google-only/disabled/rate-denied; UUID không chứng minh account tồn tại hay có thư được gửi.
- Verify cần email + challenge ID + OTP, đúng latest challenge ở trạng thái SENT, chưa hết hạn, đúng destination HMAC và credential version. Tối đa **5 lần sai/challenge**; lần thứ 5 chuyển REVOKED. Counter sai được **commit trước khi trả lỗi**, không rollback mất attempts.
- Khi phát hành challenge mới, proof cũ bị thay thế: verify request dùng challenge ID cũ bị từ chối kể cả trường hợp CSPRNG vô tình sinh lại cùng sáu chữ số. Không dựa vào xác suất mã khác nhau để chứng minh replay protection.
- Khi verify đúng, xóa OTP MAC, state VERIFIED, tạo reset grant **32 random bytes / 43 ký tự Base64URL**. Chỉ lưu SHA-256 của grant; entropy 256 bit bảo vệ offline guessing. TTL grant **300 giây từ verify**, một lần.
- Reset kiểm tra email/destination/version/grant/state/expiry, password confirmation, ít nhất 8 ký tự và tối đa 72 UTF-8 bytes theo BCrypt hiện tại; không chấp nhận mật khẩu giống hiện tại. Encode bằng PasswordEncoder hiện có. Trong một transaction: đổi hash, tăng credential version, state CONSUMED và xóa hash grant/OTP. Không tự đăng nhập/cấp JWT.
- HMAC destination ngăn sử dụng challenge/grant sau khi admin đổi email. Google-only (`password_hash=NULL`) **không đủ điều kiện**, không âm thầm tạo local password; dùng Google Login hoặc luồng đã xác thực hiện có để thiết lập local password. Account đã liên kết Google và có local password vẫn có thể reset local password, không unlink provider.

State machine: **PENDING → SENT → VERIFIED → CONSUMED**, hoặc REVOKED do lỗi/hết attempts/queue refusal. Expiry được kiểm tra trong transaction sau khi lấy khóa; PENDING không thể verify. Hash comparisons dùng `MessageDigest.isEqual`. Không có log OTP/grant/password trong code mới; DTO nhạy cảm không có toString chứa fields, Grant toString redacted, SMTP exception vẫn được sanitize bởi Phase 1.

## 3. Rate limits và concurrency

Rate buckets được lưu DB, HMAC key với domain tách riêng email/IP/account; không lưu raw email/IP trong bucket. Email strip/lowercase để lookup; account bucket ngăn một user vượt giới hạn qua biến thể lookup/collation. Fixed window **1 giờ**:

| Operation | Email | Account | IP |
|---|---:|---:|---:|
| Request OTP | 3/giờ + cooldown 60 giây | 3/giờ + cooldown 60 giây | 10/giờ |
| Verify OTP | 15/giờ, thêm tối đa 5 sai/challenge | Giới hạn challenge phát hành/attempts ở trên | 50/giờ |
| Reset grant | 10/giờ | Grant/version/consume một lần | 30/giờ |

Request bị throttle vẫn trả generic 202, không xác nhận gửi thư; verify/reset throttle trả 429 chung. Cooldown tính từ phát hành dù SMTP thất bại, không cho mail failure biến thành bypass quota. Không hoàn toàn constant-time: còn lookup/lock latency; async SMTP loại bỏ chênh lệch chờ gửi thư, không tuyên bố chống mọi timing analysis.

IP lấy từ **`HttpServletRequest.getRemoteAddr()`**, không đọc X-Forwarded-For. `server.forward-headers-strategy=NONE`. Nếu chạy sau proxy/NAT, các user có thể chung IP bucket; cần trusted-proxy/edge-rate-limit policy được review trước deploy, không tự bật tin forwarded headers từ client.

Thứ tự lock: email/IP buckets theo key tăng dần → User WRITE → account bucket khi request → challenge dưới parent User lock. Không có đường OTP giữ challenge rồi xin User. Unique bucket đầu tiên có thể đua insert: rollback toàn transaction rồi retry current-read, tối đa 3 lần; không tiếp tục trong transaction đã lỗi. Database failure được đổi thành lỗi 503 cố định.

Service dùng transaction READ_COMMITTED, timeout 10 giây, REQUIRES_NEW qua TransactionTemplate để commit issuance/counters trước dispatch và commit attempts trước API fault. Đây là transaction boundary riêng của workflow, không phải API dùng để gộp vào một outer business transaction rồi rollback chung.

Password change hiện có cũng tăng version và refresh User dưới WRITE lock trước kiểm tra mật khẩu; không tin entity đã load trước khi chờ lock. `User @DynamicUpdate` ngăn một stale profile/admin update ghi lại password/version cũ khi nó chỉ thay metadata. Đã có tests real transactions cho hai verification, double reset, request cooldown, reset vs change-password và stale context/writer.

## 4. SMTP và transaction boundary

Issuance commit PENDING trước khi đưa task vào executor riêng **2 workers, queue capacity 100**. Request HTTP không chờ SMTP. Worker kiểm tra latest nonce/state/email/version/expiry bằng transaction ngắn, **thả khóa/commit trước `MailService.sendText`**, rồi transaction khác đánh SENT hoặc REVOKED có điều kiện trên nonce hiện hành.

Nội dung text tiếng Việt: tên SportHub, mã, thời hạn 5 phút kể từ request, cảnh báo không chia sẻ, chỉ mã mới nhất hiệu lực và bỏ qua khi không yêu cầu. Không gửi password mới, cho caller đổi sender/subject/body hoặc gửi tùy ý tới email ngoài account đủ điều kiện. Sender/SMTP tiếp tục dùng MailService Phase 1.

SMTP failure hoặc queue refusal không làm lộ eligibility ra request response; challenge tương ứng bị revoke khi cập nhật DB thành công. Không auto retry. Nếu server có thể đã nhận thư rồi timeout, mã đó vẫn bị revoke; user cần resend sau cooldown. Task cũ/expired bị bỏ trước send khi worker nhận ra không còn current. Nếu một thư cũ đã đang gửi đồng thời resend, thư vẫn có thể đến trễ nhưng nonce/state cũ không dùng lại được.

Queue chỉ nằm trong memory, không durable outbox. Restart/crash sau issuance hoặc sau send nhưng trước final state update có thể để PENDING không verify được; expiry/resend phục hồi fail-closed. Không giữ database lock chờ mạng để giả tạo atomicity SMTP+DB. Nếu DB hỏng sau send, không bảo đảm final state được ghi; không coi SMTP success là toàn workflow success.

## 5. API và frontend

Chỉ permitAll ba **POST exact paths**, không mở `/api/auth/**`; register/login/Google/security endpoints khác giữ contract.

| Endpoint | Request | Response |
|---|---|---|
| `/api/auth/password-reset/request` | `{email}` | 202 generic `{message, expiresInSeconds:300, resendAfterSeconds:60, challengeId}` |
| `/api/auth/password-reset/verify` | `{email, challengeId, otp}` | 200 `{resetToken, expiresInSeconds:300}` hoặc 400/429 chung |
| `/api/auth/password-reset/reset` | `{email, resetToken, newPassword, confirmPassword}` | 200 thông báo đăng nhập lại, không accessToken |

Input DTO Jakarta Validation: email max 100, UUID challenge ID, OTP đúng 6 ASCII digits, grant Base64URL 43 ký tự, password bounds. Cache-Control no-store cho success và workflow faults. Missing/disabled HMAC feature trả 503 chung trước DB/send. Không có endpoint test-email/open relay. Error body không echo OTP/token/password hoặc SMTP details.

`ForgotPassword.jsx` thay toast trong ModernAuthSlider bằng UI responsive theo màu/border/font hiện có: email → OTP + expiry/countdown/resend → password/confirmation + grant expiry → success/back Login. Có labels, focus states, aria-busy, status/alert, disabled loading, chặn double submit, bỏ late responses sau unmount. Countdown là UX; backend là authority.

OTP/grant/challenge ID chỉ ở component/request memory; không ghi localStorage/sessionStorage hoặc URL. Clear sensitive state khi đổi bước/restart/unmount/success. authService chỉ xóa login session local sau reset thành công; không tự tạo session. Google SignIn UI không thay đổi khi trở lại Login. Thông báo request/static Google-only guidance dùng chung, không tiết lộ email nào thuộc provider nào. UI nhắc kiểm tra Spam theo evidence Phase 1 của người dùng.

Đã bỏ hai `console.error(error)` có sẵn trong Login/Register vì Axios error có thể chứa password trong request config. Không đổi login/register behavior hoặc Google UI; thêm regression test với lỗi có credential giả để kiểm tra không log raw error.

## 6. JWT revocation thực tế

`users.credential_version` mặc định 0; JWT mới chứa `cv`. `CustomUserDetailsService` đọc current version từ DB, `JwtService.isTokenValid` so username, user ID, enabled, expiry và version. HTTP JwtAuthenticationFilter đã gọi validator này cho từng authenticated request; không chỉ thêm claim mà bỏ check.

- Reset/change-password commit tăng version nguyên tử; JWT phát hành trước đó bị từ chối trong lần authenticated request kế tiếp. JWT legacy thiếu cv tương đương 0, chỉ valid nếu current version vẫn 0.
- Local login và Google login đều phát hành qua cùng JwtService/CustomUserDetails, nên JWT Google-issued session cũ cũng chịu version check. Không hỏng provider identity hoặc tự đặt local password cho Google-only.
- Socket CONNECT dùng cùng validator; SUBSCRIBE so lại current identity/version. Outbound guard lưu ID/username/version theo session và đọc lại DB cho private MESSAGE, drop khi user bị xóa/disable/version đổi; disconnect event xóa session mapping. Vì vậy session đã subscribe trước reset cũng không tiếp tục nhận frame mới sau lần check phát hiện version khác. Không log token/cause của CONNECT fault.
- Không chủ động đóng TCP socket, hủy HTTP request hay frame đã vượt check trước commit. Revocation có hiệu lực tại lần kiểm tra kế tiếp, không phải rollback mọi request/frame đang in-flight. Broker wiring đã thêm outbound interceptor; test kiểm tra guard bằng frames/session thật của Spring Messaging, **chưa chạy broker/browser network acceptance**.

Mọi credential writer tương lai/direct SQL phải tăng version cùng transaction; không tự hạ version khi rollback deployment vì có thể hồi sinh JWT cũ. ID check chặn token/session cũ nếu một username bị xóa rồi tạo lại với user ID khác.

## 7. Database, migration và DBML

Thêm `docs/database/migrations/20261116_password_reset.sql` và [README triển khai/recovery](../database/migrations/20261116_password_reset_README.md).

- Thêm `users.credential_version BIGINT NOT NULL DEFAULT 0`, enforced CHECK >=0; không đổi password/provider/status dữ liệu cũ.
- `password_reset_challenges`: **14 columns**, PK identity, UNIQUE(user_id), expiry index, FK users.id RESTRICT/RESTRICT, CHECK attempts/state/hash presence. Cần signed BIGINT users PK và nullable VARCHAR(255) password_hash, InnoDB.
- `password_reset_rate_buckets`: **6 columns**, HMAC key PK, window index và CHECK nonnegative counters.
- Preflight guard trước helper DDL, target testing, MySQL 8.0.16+/enforced CHECK support, FK checks bật, writer/process/transaction check, advisory lock, types/null/default/key/name/partial-state checks. No FK-disable, conversion, backfill, DROP business tables hoặc password reset trong migration.
- Fresh status APPLIED_PASSWORD_RESET_V1; rerun expected ALREADY_APPLIED_PASSWORD_RESET_V1. **Hai statuses này là thiết kế, chưa thực sự chạy MySQL.** Metadata rerun kiểm tra required definitions/enforcement; README yêu cầu operator đối chiếu full SHOW CREATE/CHECK expressions, không giả marker/names là semantic proof.
- Multiple DDLs không atomic. Partial state dừng review; không cung cấp down script DROP/DELETE mù. Forward recovery ưu tiên, không hạ credential version hoặc restore đè user data phát sinh. README có quy trình backup/restore evidence, preflight, preservation và recovery.

`application.properties` chuyển **`ddl-auto=validate`**. Đây là thay đổi triển khai có chủ đích để Hibernate không tự tạo schema mới; application cần migration ngay cả khi reset feature chưa enabled. Không thay datasource URL/username/password. Không khởi động main application để thử migration trên default datasource chưa được xác minh.

DBML **chỉnh file gốc**: thêm users credential version/CHECK, căn users PK về BIGINT tương ứng JPA/migration prerequisite, thêm hai tables và một FK có actions. Official `@dbml/core` parser **PASS**, **33→35 tables, 68→69 refs**; giữ toàn bộ tables/refs cũ. Các logical type khác của sơ đồ cũ không được rewrite toàn bộ; không export toàn DBML để migrate schema nền. Chưa render trong dbdiagram.io browser.

### MySQL status: BLOCKED / NOT RUN

Chưa kết nối/chụp schema hiện tại hoặc chạy DDL/DML MySQL trong lượt này; không giả định metadata/testing/backup từ branch/ngày trước còn đúng. Không lấy credential từ `.env` để tự mở connection. Chưa có connection/evidence hiện hành được cung cấp độc lập để thực hiện preflight an toàn; README là bước operator cần làm.

Không có actual MySQL constraint, migration rerun/recovery hoặc concurrency PASS. Test DDL bằng H2 được tách riêng ở mục 8, không gọi đó là MySQL acceptance. Chỉ chạy sau khi owner xác minh `sporthub_j2ee_testing`, backup+restore thật, writers dừng và types/FKs đúng; không chạy production/default database hoặc chỉnh guard cho dễ pass.

## 8. Kiểm thử thực tế

**Fresh Maven clean verify ngoài sandbox PASS**, compile từ source, full tests, jar và Boot repackage; không loại Auth/Google/Support hoặc dùng workaround compile thay lifecycle.

| Nhóm | Kết quả |
|---|---|
| PasswordResetIntegrationTest | **24 PASS**: real H2/repos/transactions, fake mail/controlled clock/executor |
| PasswordResetHttpTest | **4 PASS**: exact anonymous routes, DTO/errors/no-store, XFF ignored, real JWT checked by HTTP filter |
| PasswordResetMigrationTest | **1 PASS**: canonical DDL trên H2, preservation/default, UNIQUE/FK/CHECK rejection |
| WebSocketAuthInterceptorTest | **4 PASS**: regression + outgoing private frame bị drop sau version change |
| Backend full suite | **209 total = 206 PASS + 3 SKIPPED**, 0 FAIL/ERROR |
| Frontend | **58/58 PASS**, 15 test files |
| Frontend production build | **PASS**, có warning bundle lớn >500kB, không phải build failure |
| Official DBML parser/baseline table-ref preservation | **PASS**, 35/69 |
| MySQL migration/constraint/concurrency | **BLOCKED / chưa chạy** |
| Real SMTP/OTP/inbox/browser end-to-end | **NOT RUN**, không có opt-in gửi thật lượt này |

3 skipped gồm Phase 1 SmtpMailSmokeTest và 2 RankHistorySeedMysqlTest cũ; không tính skipped là pass. H2 test create-drop/in-memory riêng không đụng MySQL. H2 DDL test dùng CREATE/CHECK từ SQL canonical, tách ALTER clauses cho H2; không kiểm chứng MySQL stored procedure/preflight bằng H2.

Coverage gồm valid/missing/Google-only/inactive email, correct/wrong/expired/used OTP, wrong attempts commit và revoke lần 5, cooldown/hourly email-account-IP caps, reset rate limit, resend old challenge/grant, expired/invalid/cross-account grant, password/UTF-8 byte bound, SMTP failure/queue full/queued stale mail, first-request/verify/reset races, change-password vs reset, stale caller/profile overwrite, old password login bị từ chối/new password login thành công, real JWT filter revocation, Socket frame revocation, no local token persistence, frontend loading/error/expired/success/back/Google regression.

Các lỗi trung gian đã sửa, giữ logs: fixture enum dùng DISABLED thay INACTIVE; mock STOMP accessor chưa leaveMutable; test countdown chuyển fake timers sau khi timer thật đã tạo. Không nới security guard/bỏ test để xanh. Expected unique-bucket collision trong concurrent-first-request là transaction rollback/retry đã được assert, không phải failure bị giấu.

Lệnh thực tế từ API:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' clean verify
```

Maven ngoài sandbox được xét duyệt để tránh lỗi ZipFS từ các lượt trước; không có auto-review rejection. Có thể chạy `mvn clean verify` trên máy owner với local Maven repo bình thường. Frontend từ `sporthub-user`: `npm test`, `npm run build`. Build output cuối được lưu chính xác tại `.audit-local/email-phase2/frontend-build.zip`; baseline tracked dist vốn sạch đầu lượt được trả về nguyên trạng, không ghi đè công việc có sẵn hoặc đưa generated assets vào diff source.

Evidence local: `.audit-local/email-phase2/` có baseline status/hashes, targeted/final Maven logs và saved XML, frontend logs/build output, DBML parser JSON. Không chứa bản sao `.env` hoặc secret thật. SMTP Phase 1 service không đổi và regression redaction tests vẫn chạy.

## 9. Test thủ công sau khi các gates sẵn sàng

Chỉ operator thực hiện và chỉ dùng mailbox/account test do mình kiểm soát; các bước dưới **có thể gửi OTP thật** sau khi enabled. Agent chưa thực hiện.

1. Theo migration README: xác minh connection testing hiện tại, dừng writers, backup/restore evidence thật, review/rồi apply migration testing, SHOW CREATE/constraint checks và data preservation. Không dùng `ddl-auto=update`.
2. Owner tự tạo secret CSPRNG >=32 bytes/Base64 và lưu `PASSWORD_RESET_HMAC_SECRET` trong secret manager/file local ignored; không paste vào chat/Git/log. Giữ MAIL config Phase 1; đặt `PASSWORD_RESET_ENABLED=true` **sau schema/key ready**. Không dùng JWT secret/Gmail password làm HMAC key. Agent không sửa `.env`.
3. Chọn runtime datasource đúng testing đã migrate bằng cấu hình owner quản lý. Đừng khởi động app vào default database chưa kiểm chứng. Chạy backend từ `sporthub-api` để Dotenv tìm file local; khởi động frontend theo cách local hiện có. Production cần HTTPS và trusted-proxy policy riêng.
4. Tạo/chọn local-password fixture account/mailbox owner. Tại Login → Forgot Your Password? → nhập email → gửi mã. Response request không xác nhận tồn tại; kiểm tra Inbox/Spam. Không chia sẻ mã hoặc chụp/log nội dung thư có mã.
5. Nhập đúng 6 số; UI giữ challenge ID trong memory. Verify → nhập password/confirmation mới → reset thành công → quay lại Login. Xác minh password cũ sai, password mới đúng; không có JWT tự cấp trước login.
6. Giữ một JWT fixture trước reset trong công cụ test riêng, không paste/log token. Sau reset dùng nó gọi protected API phải 401; đăng nhập mới rồi dùng JWT mới được chấp nhận. Socket subscription fixture phải không nhận private MESSAGE sau guard thấy version mới; reconnect bằng session mới.
7. Thử sai OTP 5 lần, expired 5 phút, verify lại, reset grant replay, resend sau 60 giây, verify với challenge ID cũ, pending/missing/Google-only account và rate caps. Generic responses không chứa account/provider status. Không spam gửi mail thật để test concurrency/rate nếu không cần; automated tests đã dùng fake mail.
8. Cleanup chỉ fixture IDs có ownership evidence, theo FK order và data digest; không xóa/reset users/challenges/buckets tùy ý hoặc mất counters active. Live SQL acceptance cần report evidence riêng trước gọi deployment DONE.

Không thêm smoke OTP tự gửi để tránh mặc định tạo request gửi thật; Phase 1 smoke riêng vẫn opt-in. Cấu hình feature/operator flow ở trên là opt-in rõ ràng cho test thủ công.

## 10. Files Phase 2 và readiness

**Thêm:** entity PasswordResetChallenge/PasswordResetRateBucket; PasswordResetChallengeRepository; PasswordResetConfig; PasswordResetService/Crypto/Fault; PasswordResetController; PasswordResetIntegrationTest/MigrationTest/HttpTest; ForgotPassword.jsx và tests; migration SQL/README; audit này.

**Sửa:** User (version + DynamicUpdate), UserService (version/refresh), CustomUserDetails/Service, JwtService, SecurityConfig, WebSocketAuthInterceptor/Config và tests liên quan; application.properties, `.env.example`, DBML; authService frontend và tests, ModernAuthSlider và tests. AuthService/AuthController/GoogleAuthService/password encoder, MailService/SMTP Phase 1, JWT signing secret, datasource và nghiệp vụ ngoài Auth không đổi.

**DONE:** code/backend/frontend/tests, request generic, OTP/grant protection, DB-backed throttling và transaction design, actual HTTP JWT revocation, socket guard, migration/DBML artifacts, fresh Maven + frontend tests/build + official parser.

**BLOCKED deployment acceptance:** migration/MySQL metadata/constraints/rerun/concurrency chưa chạy; owner phải cấu hình secret/enable feature; OTP gửi/nhận thật và broker/browser acceptance chưa kiểm chứng. Không báo toàn feature production-ready chỉ vì H2/mock xanh.

Rủi ro/giới hạn: queue không durable; SMTP gửi không chắc chắn; rate bucket rows chưa tự purge/retention; distributed MySQL behavior chưa test thật; proxy/NAT có thể dùng chung quota; cần edge abuse controls/HTTPS trước production; outbound Socket revalidation thêm DB lookup mỗi private frame. Không hủy tác vụ đã vượt authorization check trước reset commit. Direct SQL/credential writers ngoài protocol có thể phá version invariant; không hạ version khi rollback. Secret rotation đổi rate namespace và làm current destination/OTP proofs mất hiệu lực, cần plan riêng.

**Chưa đủ deployment acceptance để mở Phase 3; dừng sau Phase 2 và chờ xác nhận của chủ dự án.**
