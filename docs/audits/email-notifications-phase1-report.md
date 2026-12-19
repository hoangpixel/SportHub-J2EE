# Email notifications — Phase 1: Gmail SMTP infrastructure

Ngày: **16/11/2026** · Branch xác minh: **`feat/email-notifications`**.

**Trạng thái: DONE trong phạm vi hạ tầng và kiểm thử tự động Phase 1.** Gửi email thật **NOT RUN**, chưa xác minh credential/Gmail account hoặc inbox delivery. Không triển khai Forgot Password OTP, Support Email Notification, Frontend hoặc endpoint gửi thư. Dừng ở Phase 1, chờ chủ dự án xác nhận Phase 2.

## 1. Baseline và files

Đã kiểm tra branch/status/diff/untracked, POM, SMTP properties, application bootstrap Dotenv, service/exception/test conventions. Trước lượt này user đã thêm `spring-boot-starter-mail` và cấu hình Gmail; giữ các thay đổi đó, không thêm dependency trùng. Boot **3.2.5**, Java **21**, Mail starter dùng version do Boot quản lý; fresh Maven compile/test/package xác nhận dependency được resolve.

Không mở, đọc, sao chép hoặc in nội dung `sporthub-api/.env`; không kiểm chứng mật khẩu thật bằng so sánh giá trị. File này được Git ignore. Không sửa Auth/JWT/Google Login, database/datasource/JPA, chạy MySQL/migration, khôi phục 11 file xóa cũ, commit/push/merge. Regression H2 dùng database in-memory riêng theo tests có sẵn; không khởi động application `main()` thật.

| File thêm/sửa | Mục đích |
|---|---|
| `sporthub-api/src/main/java/com/sporthub/service/mail/MailService.java` | Interface nội bộ dùng chung |
| `.../service/mail/SmtpMailService.java` | JavaMailSender transport, MIME text, validation và phân loại lỗi |
| `.../service/mail/MailDeliveryException.java` | Failure enum/thông báo cố định, loại bỏ sensitive cause |
| `sporthub-api/src/test/java/com/sporthub/service/mail/SmtpMailServiceTest.java` | 35 unit cases, mock sender, log/error redaction assertions |
| `.../service/mail/MailConfigurationTest.java` | 2 tests Boot Mail wiring/config bằng dữ liệu tổng hợp |
| `sporthub-api/src/test/java/com/sporthub/MailDotenvBootstrapTest.java` | 2 tests bootstrap/precedence và parser với fixture riêng |
| `.../service/mail/SmtpMailSmokeTest.java` | Test gửi một email thật, mặc định bị tắt |
| `sporthub-api/src/main/resources/application.properties` | Credentials có empty default, debug tắt, startup test-connection tắt; giữ Gmail/STARTTLS/timeouts |
| `sporthub-api/.env.example` | Hai biến mẫu MAIL, không có tài khoản/App Password thật |
| `sporthub-api/pom.xml` | Giữ Mail starter user đã thêm; chỉ làm sạch whitespace dư |
| Báo cáo này | Evidence, thiết kế và hướng dẫn vận hành |

Evidence local bị ignore: `.audit-local/email-phase1/`, gồm baseline hashes/status, Maven logs, summaries và saved XML. Không lưu bản sao `.env` hoặc credentials thật vào evidence.

## 2. Thiết kế MailService

API duy nhất: `void sendText(String recipient, String subject, String body)`. Caller tương lai chịu trách nhiệm authorization, template, điều phối transaction/retry và business flow. Không cho caller truyền sender/CC/BCC/SMTP configuration. Không có `/test-email`, controller gửi mail hoặc open relay.

`SmtpMailService` là Spring service nhận `JavaMailSender` và Boot `MailProperties`. Sender lấy **đúng username đã cấu hình**, không hardcode account hoặc nhận From từ request. Dùng `MimeMessageHelper`, UTF-8, `text/plain`, một recipient. MIME composition cho phép bổ sung HTML/template API sau mà không đổi transport; Phase 1 chưa render/gửi HTML, attachment hay template OTP.

Validation trước gọi transport:

- Recipient: một mailbox ASCII hợp lệ, tối đa 254 ký tự; Jakarta `InternetAddress` strict/validate; không list/group/display name/CRLF/control characters. Đây là syntax validation, không chứng minh mailbox tồn tại hoặc thuộc người gửi yêu cầu.
- Subject: nonblank, tối đa 200 ký tự, không control characters/header injection.
- Body: nonblank, tối đa 100.000 ký tự; giữ whitespace/nội dung text, cho newline/tab, chặn control characters khác.
- Config: host, username mailbox, password phải có; không unresolved placeholder; port hợp lệ, protocol SMTP, authentication và STARTTLS enable/required phải bật, mail debug không được bật.

Input sai → `IllegalArgumentException` với thông báo cố định không echo input. Config thiếu/unsafe → `MailDeliveryException(CONFIGURATION)` trước tạo/gửi message. Empty credentials không ngăn Mail auto-configuration startup với host đã cấu hình; send mới fail-closed. Không bỏ qua TLS hoặc gửi anonymous khi thiếu config.

## 3. SMTP errors và bảo mật

`MailDeliveryException.Failure`:

| Failure | Nhận diện |
|---|---|
| CONFIGURATION | Config local thiếu/sai hoặc TLS/auth/debug không an toàn |
| AUTHENTICATION | Spring MailAuthenticationException / Jakarta AuthenticationFailedException, kể cả nested/failed-message map |
| CONNECTION | IOException transport trong exception cause hoặc MessagingException next-exception chain, khi không có auth failure được nhận diện |
| DELIVERY | Các lỗi compose/send còn lại hoặc server rejection không đủ typed evidence |

Duyệt bounded exception graph, không phân loại bằng cách parse server response chứa dữ liệu nhạy cảm. Không thể phân biệt chính xác mọi trường hợp từ SMTP reply; lỗi không rõ giữ DELIVERY. Các lỗi IO/network/TLS có thể cần operator đối chiếu cấu hình ngoài ứng dụng.

Exception trả caller chỉ có enum/message cố định; **không giữ original cause, suppressed exceptions, failed-message map hoặc Mail message**. Service không log provider exception, địa chỉ, subject/body hay config. Tests kiểm tra cả stack trace và captured stdout/stderr không chứa sentinel credential/provider response/body/subject giả. Không sử dụng `exception.getMessage()` của provider để trả API hoặc log.

`mail.debug=false`, `spring.mail.test-connection=false`; startup không authenticate SMTP. Gmail host `smtp.gmail.com`, port 587, STARTTLS required, timeout connect/read/write đều 5 giây. Không log session protocol hoặc bật SMTP debug khi thử tài khoản thật.

Không tự retry: lỗi timeout/gửi thư có thể xảy ra sau khi SMTP server đã nhận thư. Success chỉ là transport chấp nhận, không bảo đảm inbox; delivery receipts, bounce tracking, async/outbox/rate limiting và retry idempotency chưa triển khai, thuộc thiết kế business phase sau.

## 4. Dotenv local và tests

Application hiện gọi Dotenv trước `SpringApplication.run`, `ignoreIfMalformed/ignoreIfMissing`, rồi copy entry vào System properties **chỉ khi chưa có System property và environment variable tương ứng**. Không sửa bootstrap này trong lượt Phase 1.

- Chạy local từ **`sporthub-api`** để Dotenv tìm file tại working directory. IDE Run Configuration đặt working directory là thư mục API. Từ repository root, dùng subshell `cd sporthub-api` trước chạy Maven; chỉ thêm `-f sporthub-api/pom.xml` từ root không bảo đảm Dotenv tìm được file ở API khi runtime.
- Có thể cấp MAIL qua environment/secret manager hoặc JVM properties ngoài file; không đặt App Password vào command line vì process/history có thể lộ. Giữ ưu tiên cấu hình hiện có.
- Unit tests không chạy application main, không tự load real `.env`. Boot configuration tests dùng synthetic MAIL values và chỉ import Mail auto-configuration, không JPA/Azure/JWT/application services.
- Bootstrap test mock Dotenv và SpringApplication để xác minh thứ tự load và System property override, không mở `.env` thật/khởi động DB. Parser test đọc `mail-test.vars` tổng hợp trong temp directory, xác minh directory lookup và missing-file handling. Không dùng credential local làm fixture.
- Default full suite không gửi SMTP: unit sender mock, config context không connect, smoke class có opt-in condition. Smoke bị SKIPPED trước khi chạy code Dotenv.

## 5. Kết quả kiểm thử thực tế

Fresh **Maven `clean verify` ngoài sandbox: BUILD SUCCESS**, compile main/test từ đầu, full suite + jar + Boot repackage. Không dùng Surefire sau workaround thay fresh lifecycle.

| Nhóm | PASS | SKIPPED | Ghi chú |
|---|---:|---:|---|
| `SmtpMailServiceTest` | 35 | 0 | UTF-8/from/to/text; input; thiếu config; auth/connect/send; exception/log redaction; không retry |
| `MailConfigurationTest` | 2 | 0 | Gmail 587/STARTTLS/timeout, placeholders, missing credentials |
| `MailDotenvBootstrapTest` | 2 | 0 | Bootstrap mock + synthetic directory parser |
| `SmtpMailSmokeTest` | 0 | 1 | **Không gửi email thật** |
| Toàn bộ backend | **176** | **3** | **179 total, 0 FAIL/ERROR**; gồm Auth/Support/Rank/Match regression |

Hai skips còn lại là `RankHistorySeedMysqlTest` opt-in cũ; không bật database tests hoặc khôi phục seed cũ. Không tính skipped là pass. Branch này có baseline tests khác branch Rank Seasons; không dùng số test của audit các phase trước cho email branch.

Trong sandbox, lần Maven mặc định lỗi local repository `C:\.m2\repository`; với local-repo path rõ ràng thì gặp JDK ZipFS AccessDenied. Đã chạy lại ngoài sandbox qua cơ chế xét duyệt cho phép, resolve từ repository local và fresh clean verify thành công. Không sửa POM để bỏ tests/compile checks và không bỏ Support. Lần cuối bao gồm assertions log redaction.

Lệnh đã chạy từ API, smoke mặc định tắt:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' clean verify
```

Trên máy local thông thường dùng `mvn -B -ntp clean verify`; không cần đường dẫn user-specific nếu Maven local repo bình thường.

Kiểm tra disclosure: `.env` ignored/không tracked; Git diff và files mới không chứa account/App Password thật do agent đọc/copy; assignments MAIL ở example chỉ có placeholder. Code không thêm log credentials và tests assert sanitized failure output. Quét build logs không thấy sentinel credential/provider/body/subject giả bị lộ. Không tuyên bố đã so sánh logs với secret thật vì `.env` không được đọc. Không có public mail endpoint và real `.env` không được đóng gói trong jar.

## 6. Smoke test Gmail thủ công — chỉ khi owner chủ động opt-in

**Chưa thực hiện trong lượt này.** Lệnh dưới đây thật sự gửi một thư; chỉ chạy khi chủ dự án cho phép và người chạy kiểm soát mailbox nhận. Không dùng email người khác để thử.

1. Trên máy chủ dự án, đảm bảo MAIL_USERNAME là Gmail/account SMTP phù hợp và MAIL_APP_PASSWORD là Google App Password hợp lệ trong cấu hình local. Agent không kiểm tra giá trị. Không paste password vào chat, Git, screenshot, log hoặc command line. Giữ file local ignored; không dùng mật khẩu đăng nhập thông thường thay App Password.
2. Mở terminal tại `sporthub-api`. Không cần chạy backend/MySQL. Chạy riêng smoke class, không thêm full application bootstrap:

```powershell
$smtpSmokeRecipient = Read-Host 'Địa chỉ email thử nghiệm do bạn kiểm soát'
mvn -B -ntp '-Dtest=SmtpMailSmokeTest' '-Dsporthub.mail.smoke=true' "-Dsporthub.mail.smoke.to=$smtpSmokeRecipient" '-Dsporthub.mail.smoke.recipientControlled=true' test
```

`sporthub.mail.smoke=true` bật gửi thật; recipient bắt buộc và flag `recipientControlled=true` là xác nhận chủ động của người chạy, không phải proof ownership tự động. Không chạy các flag này trong CI/default tests. Không truyền username/password qua `-D` trong lệnh smoke.

3. Test chỉ load Mail properties/Dotenv sau opt-in, khởi tạo Mail-only context và gọi `sendText` đúng **một lần** với subject/body cố định, không nội dung tài khoản/OTP. Nó không gọi application main, database, migration hoặc endpoint.
4. Nếu PASS, kiểm tra inbox/spam thủ công, From đúng account và text UTF-8. Lưu evidence đã che địa chỉ/thông tin nhạy cảm nếu cần, không lưu password hoặc raw SMTP transcript. SMTP acceptance chưa chứng minh inbox delivery nếu chưa thấy thư.
5. Khi lỗi, chỉ ghi failure enum. CONFIGURATION: kiểm tra biến/working directory/TLS; AUTHENTICATION: operator kiểm tra account/App Password/policy; CONNECTION: kiểm tra network/firewall/TLS; DELIVERY: kiểm tra recipient/service limits qua thông tin an toàn. Không bật debug hay đưa raw provider exceptions vào log. Với timeout, kiểm tra inbox trước khi chủ động chạy lại để tránh thư trùng.

## 7. Giới hạn và bàn giao

- Real SMTP/auth/deliverability chưa kiểm chứng do chưa được phép gửi. Tình trạng local account/App Password không được suy đoán từ unit/build PASS.
- Chưa HTML/template, OTP, token/reset-password flow, notification business rules, async/outbox hoặc admin mail API.
- Dotenv phụ thuộc working directory và chỉ chạy trong main; tests/embedded context không mặc nhiên có local `.env`. Đây là hành vi hiện tại đã ghi rõ, không tự thay loading của Auth/JWT.
- Giữ nguyên 11 deletions cũ; không giải quyết reproducibility seed/migration của modules khác trong Phase 1 email.

Phase 1 hạ tầng hoàn tất; **dừng tại đây, chờ chủ dự án xác nhận trước Phase 2**. Smoke thật là bước opt-in vận hành riêng, chưa được thực thi bởi agent.
