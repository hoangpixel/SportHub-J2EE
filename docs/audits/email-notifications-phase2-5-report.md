# Email notifications Phase 2.5 — MySQL readiness và README nhóm

**Cập nhật Stage C2 17/11/2026:** đã nhận approval có điều kiện và xác nhận owner dừng writers. Fresh preflight/final snapshot trên Email khớp Stage A, 3.677 comparisons mỗi lần, 0 mismatch, 24 bảng đều rỗng; native stop-on-error probe PASS, một lỗi cố ý 3141 và sentinel không chạy. **Migration BLOCKED BEFORE DDL** vì chưa chứng minh auto-reconnect-disabled trong Workbench 8.0.47. Không đặt ACK, CREATE helper, ALTER/CREATE reset tables hay CALL. Artifact/hash giữ nguyên; không có partial schema. Xem [audit C2 mục 10](email-notifications-stage-c-readiness-report.md) và [evidence mới](evidence/email-stage-c2-preflight-blocked-20261117.json). Giữ nguyên 11 deletions/backup/evidence cũ; chưa runtime/fixture/Gmail/Phase 3.

**Hiện trạng Stage C1 17/11/2026:** đã chuẩn bị migration canonical Email-only, provenance/checksum, preflight live SELECT-only full definitions khớp Stage A và kế hoạch C2. Chưa chạy Password Reset DDL/DML/runtime. Xem [audit/gate Stage C](email-notifications-stage-c-readiness-report.md). Những đoạn nói guard cũ bên dưới là lịch sử trước C1. Tổng Phase 2.5 vẫn PARTIAL.

Ngày **16/11/2026** · Branch **`feat/email-notifications`** · Trạng thái tổng **PARTIAL**. README/setup verification hoàn tất; **MySQL acceptance BLOCKED / chờ metadata và approval**, Gmail OTP end-to-end chưa chạy. Chưa đủ điều kiện tuyên bố deployment ready hoặc mở Phase 3.

**Cập nhật actual Stage A:** core import-only vào `localhost:3306/sporthub_j2ee_email_testing` hiện hữu đã được owner phê duyệt cuối và thực thi **20:03:49–20:03:53 UTC+07 ngày 16/11/2026**. Hậu kiểm đạt 24 bảng/220 cột/47 FK và toàn bộ PK/UNIQUE/index/CHECK/identity yêu cầu; 24 bảng đều 0 dòng, 2.948 definition comparisons không mismatch. Xem [audit mục 15/evidence](email-notifications-schema-baseline-report.md). **Stage A DONE; tổng Phase 2.5 vẫn PARTIAL**: chưa Stage B/backup-restore, Password Reset migration/native behavioral tests hoặc Gmail OTP E2E. Các mục “chưa import/kết nối” phía dưới giữ lịch sử lượt docs ban đầu; không phải trạng thái core schema mới nhất. Không có kết quả Maven/frontend mới trong lượt import này.

**Cập nhật Stage B readiness:** [báo cáo riêng](email-notifications-stage-b-readiness-report.md) ghi snapshot source lúc **20:24:29.413024 UTC+07**, toàn bộ 24 definitions và counts khớp Stage A, proposed restore schema chưa tồn tại. Chỉ SELECT/read-only evidence và chuẩn bị templates; SQL backup/hash/full backup review/CREATE/restore **chưa thực hiện**, restoreVerified=false. Không mở Stage C. Không dùng readiness hoặc schema-only rehearsal tương lai để tuyên bố bảo toàn dữ liệu người dùng/Password Reset behavior.

**Cập nhật nghiệm thu B2 ngày 17/11/2026:** **Stage B2 DONE/PASS, restoreVerified=true**; xem [báo cáo Stage B mục 11](email-notifications-stage-b-readiness-report.md) và [evidence resume](evidence/email-stage-b2-resume-acceptance-20261117.json). Native log chứng minh CREATE database restore lúc 11:32:37 và một lần full artifact 11:36:32–11:36:39 UTC+07, đủ 24 CREATE + 47 FK ALTER, 0 restore errors/warnings. Lượt resume không chạy lại DDL/DML, chỉ đọc evidence và một SELECT live lúc **15:59:50.566330 UTC+07**: 24 full definitions/24 exact zero counts của mỗi schema, mọi constraint và FK parent khớp; 10.901 comparisons, 0 mismatch, nguồn Email không đổi. Bốn lỗi probe cố ý được tách riêng trong audit. Các đoạn readiness phía trên giữ lịch sử trước B2; tổng Phase 2.5 vẫn **PARTIAL** do Password Reset migration/MySQL behavioral tests/Gmail OTP E2E chưa chạy. Migration hiện vẫn guard `sporthub_j2ee_testing`; cần review/approval riêng cho target Email ở giai đoạn sau, không tự bắt đầu Stage C. Giữ nguyên 11 deletions và mọi evidence cũ.

## Cập nhật kế hoạch sau khi owner cung cấp metadata Workbench

Owner báo localhost:3306/MySQL 8.0.46, database Rank Seasons tồn tại; users.id BIGINT, password_hash VARCHAR(255) nullable, chưa có credential_version/hai reset tables. Owner đã chọn **sporthub_j2ee_email_testing**, xác nhận đích này chưa tồn tại và yêu cầu lượt này chỉ chuẩn bị kế hoạch, **không cho phép database writes/kết nối hoặc đọc `.env`**. Đây là metadata do owner cung cấp, không phải full physical-schema/constraint acceptance do agent thực hiện.

Đã tạo [kế hoạch MySQL acceptance cần phê duyệt](../plans/email-password-reset-mysql-acceptance-plan.md): phân tích hai migration Rank/History bị xóa qua Git HEAD (không restore); phân biệt baseline core và upgrade scripts; Workbench structure-only review; các gói CREATE/import, backup/restore, target-guard patch và fixture acceptance. Migration hiện vẫn khóa sporthub_j2ee_testing, **chưa sửa hoặc chạy**. Exact nguồn baseline và restore schema còn chờ phê duyệt; không mặc định clone Rank Seasons. Giữ nguyên 11 deletions và source/DBML/migration/.env/datasource.

Chỉ cập nhật plan/README/đoạn audit này. Không rerun Maven/frontend/parser trong lượt planning; kết quả mục 8 bên dưới là evidence của lượt Phase 2.5 trước. Không kết nối MySQL, tạo/import schema, chạy DDL/DML, backup/restore hay gửi email. Các mục cũ dưới đây giữ lại để phản ánh trạng thái và kiểm thử tại thời điểm ban đầu; quyết định target mới được ghi ở cập nhật này.

## 1. Phạm vi và chỉ dẫn được giữ

Đã đọc prompt Phase 2.5, audit Phase 1/2, migration SQL/README Password Reset, User/challenge/rate entities, JwtService, HMAC/mail config, application properties/Dotenv bootstrap, seeders, frontend env usage và package manifests/lockfiles.

Kiểm tra branch/status/untracked/diff; giữ toàn bộ work Phase 1/2 và **11 deletions lịch sử**. Không sửa production Java/JS, datasource/properties, DBML, crypto, migration v1 cũ hoặc các module Rank Seasons/Tournament/Booking/Scheduling. Không đọc/in/sao chép/sửa `.env` thật, không yêu cầu password/secret, không commit/push/merge.

Người dùng đã làm rõ trong lượt này: MySQL thường ở localhost:3306; `sporthub_j2ee_testing` từng dùng Rank Seasons, **chưa cấp quyền migrate/thay đổi database**. Hoàn tất docs/offline trước, cung cấp SQL metadata cho người dùng chạy Workbench; chờ kết quả và exact target mới tiếp tục acceptance. Agent tuân thủ: **không kết nối MySQL**, không thực hiện DDL/DML, tạo/drop schema, backup/restore/clone hoặc gửi email thật.

## 2. Datasource và MySQL preflight

| Điều đã kiểm tra | Kết quả/evidence |
|---|---|
| Source datasource | `${DB_URL:...sporthub_hoang_rank_history_dev...}`; đây là fallback source, không chứng minh runtime đang dùng DB này |
| Process environment | Không có DB_URL/SPRING_DATASOURCE_URL/DB credentials trong process kiểm tra; chỉ kiểm tra boolean presence, không lấy/in giá trị |
| `.env` runtime | **Không đọc**; do đó không biết effective datasource, credential hoặc HMAC value/flag từ file |
| Current server/schema metadata | **NOT RUN**, người dùng sẽ chạy Workbench |
| Migration prerequisite types/engine/FK/index/CHECK hiện tại | **BLOCKED**, chưa có live metadata; không dùng snapshot Rank Seasons cũ thay evidence |
| MySQL apply/rerun/constraint/concurrency | **NOT RUN / BLOCKED**, không gọi metadata/H2 PASS là MySQL PASS |
| Writer/transaction state hiện tại | **UNKNOWN**, chưa query DB; không tái dùng xác nhận writers đã dừng ở những ngày/lượt trước |

Không tự đổi DB_URL sang schema testing hoặc chạy application để dò datasource. `main()` có seeders ghi roles/permissions/demo/admin/time slots; không phải công cụ kiểm tra read-only. Runtime schema phải khớp cả branch, không chỉ hai tables reset. Extra Season tables có thể không làm Hibernate validate fail, nhưng không chứng minh develop-derived Rank/Match writer an toàn trên Season-managed data.

### SQL để người dùng tự chạy

File mới: [20261116_password_reset_preflight_readonly.sql](../database/migrations/20261116_password_reset_preflight_readonly.sql).

Chọn connection/schema được owner cho phép bằng Workbench UI. Chạy S1 trước; nếu server/schema không đúng hoặc DATABASE() NULL thì dừng. File chỉ có SELECT/WITH đọc metadata, không USE/SET, DDL/DML, CALL procedure hoặc rows tài khoản:

- S1: DATABASE/host/port/MySQL version/FK setting.
- S2–S3: tables/engine/comments và columns/default/nullability/generation của User/Auth/reset/Season-related tables.
- S4: expected User/reset column metadata; MATCH chỉ là column metadata. `UserStatus` được đánh dấu review string/native-enum theo Hibernate dialect thay vì giả định luôn VARCHAR.
- S5–S7: indexes, FK/actions, full CHECK expressions và ENFORCED.
- S8–S9: counts active sessions/open transactions, helper presence và lock owner; không in SQL text của session khác hoặc login username.
- SHOW CREATE commands ở cuối được comment để user chỉ chạy khi inventory đã xác nhận tables tồn tại. Nếu thiếu quyền metadata, báo check bị denied, không bypass hoặc yêu cầu password.

Người dùng gửi lại các result sets đã che host/schema identifiers khi cần, không gửi `.env`, account rows, password hashes, OTP/grants hoặc secret. Script được kiểm tra **offline statement whitelist**, chưa chạy trên MySQL và chưa chứng minh kết quả metadata.

## 3. Đề xuất target và approval gate tiếp theo

Đề xuất **`localhost:3306/sporthub_j2ee_email_testing`** riêng cho Email/Password Reset; agent chưa tạo hoặc xác minh sự tồn tại của nó. **Không khẳng định schema này hiện có hay trống** vì không kết nối DB. Baseline ưu tiên physical core schema đã được maintainer review cho develop/email branch, structure-only, không dữ liệu người dùng/Rank Seasons.

Nếu sau review cần rehearsal restore, có thể đề xuất thêm schema cô lập **`sporthub_j2ee_email_restore_verify`**, nhưng đây cũng chỉ là tên đề xuất, cần approval riêng và xác minh đích trống. Không import đè schema đang có, không tự copy dữ liệu thật. Nguồn baseline chính xác chưa được chọn, nên chưa có lệnh clone/apply nào được coi là đã phê duyệt.

**Blocker cụ thể:** migration v1 `20261116_password_reset.sql` hiện chỉ chấp nhận `sporthub_j2ee_testing`. Không sửa lịch sử hoặc mở guard để chạy vào tên đề xuất trong lượt docs này. Sau khi owner cung cấp metadata và chốt exact target, cần review target-guard/migration plan tương thích, xác định script đã từng apply hay chưa, rồi mới xin phép thao tác ghi cụ thể. Không chạy script hiện tại vào DB Rank Seasons chỉ vì nó cho phép tên đó.

Trước mọi bước ghi tương lai phải trình owner: exact source/target và schema baseline; DDL/DML/clone/restore dự kiến; ảnh hưởng users/version/reset tables; writer downtime; backup checksum + restore rehearsal + baseline data preservation; cleanup theo fixture IDs; migration order/recovery. Chỉ khi được cho phép mới thực hiện. Không có approval mặc định từ việc đọc README.

## 4. Migration và compatibility offline

Migration v1 và DBML giữ nguyên so với đầu lượt. Entity/JPA và SQL offline:

- User PK Long/signed BIGINT; `credential_version BIGINT NOT NULL DEFAULT 0`, CHECK >=0; nullable password hash cho Google-only.
- PasswordResetChallenge **14 columns**, UNIQUE(user_id), index expiry, FK users RESTRICT/RESTRICT, state/attempts/hash presence CHECK.
- Rate bucket **6 columns**, HMAC key PK, window index, nonnegative counters.
- Multiple DDL không atomic; guard names/types/partial state và manual full SHOW CREATE/CHECK review trong runbook. Actual MySQL validation, canonical native-enum/timestamp mapping, idempotent rerun và recovery đều chưa được xác nhận.

DBML là logical schema, giữ các phần cũ chưa rewrite thành physical export. Official parser chạy lại **PASS: 35 tables / 69 refs**, baseline tables/refs được bảo toàn. Cú pháp PASS không phải live MySQL schema equivalence hoặc dbdiagram browser rendering acceptance.

Core bootstrap đầy đủ hiện chưa được xác minh trong working tree, còn các migration Rank/History cũ bị xóa có chủ ý. README không hướng dẫn regenerate từ JPA hoặc giả định fresh clone tạo DB được ngay; yêu cầu maintainer cung cấp baseline phù hợp branch và xác định lịch sử Auth/Support trước Password Reset.

## 5. Backup/restore và dữ liệu

**NOT RUN.** Không tạo backup mới, đọc/import dump dữ liệu, verify restore, tạo clone hoặc sửa testing hiện hữu. Evidence backup/restore các phase Rank Seasons không tự áp dụng cho branch/schema hiện hành. Không ghi `restoreVerified=true` hoặc migration status APPLIED/ALREADY_APPLIED khi chưa thực thi thật.

Nguồn/target chưa duyệt và không có metadata là blocker đủ để dừng database writes. Chờ owner xác minh backup, counts/digests theo existing-column projection và rehearsal trên clone được duyệt trước acceptance có DML. Không DROP/TRUNCATE/reset credential versions để làm test xanh.

## 6. HMAC/JWT và cấu hình readiness

Người dùng cho biết đã thêm `PASSWORD_RESET_HMAC_SECRET` vào `.env`; **chưa kiểm chứng độc lập** Base64/decoded length/entropy/feature flag vì không đọc file. Process environment không có hai reset variables không đồng nghĩa `.env` thiếu chúng. Không suy đoán READY từ lời báo “đã thêm biến”.

Source contracts được xác minh:

- JWT: Base64 decode, `Keys.hmacShaKeyFor`, tối thiểu 32 bytes; signing key đơn, chưa multi-key rotation. Credential version còn được check ở authenticated requests/Socket guard như Phase 2.
- HMAC: Base64 >=32 bytes, feature enabled mới usable; key riêng cho OTP/destination/rate keys. Code kiểm tra length, **không chứng minh entropy hoặc tự bác mọi weak key**.
- README yêu cầu hai lần CSPRNG generation độc lập, không reuse JWT/Gmail. Cảnh báo rõ Fill không có ở một số PowerShell 5.1/.NET Framework, byte array toàn zero và base64 toàn A không an toàn.
- Input kín để kiểm tra decode length/nonzero, không đọc file/echo key; check hình thức không thay nguồn CSPRNG. JWT rotation vô hiệu key cũ; HMAC rotation làm proofs/rate namespace thay đổi, không tự xoay trong setup.

Các bước runtime readiness còn lại: owner tự kiểm tra key/flag; schema MySQL validate/constraints/concurrency; Mail/OTP gửi/nhận thật bằng opt-in riêng. Agent không sinh key production, không ghi giá trị thật vào example/report hoặc gửi mail.

## 7. README và examples đã cập nhật

Trước lượt này không có root/backend/frontend README phù hợp; thêm **[README.md](../../README.md)** ở root, không tạo ba hướng dẫn setup trùng nhau. Giữ các audit/runbook cũ và link tới nguồn chính.

README bằng tiếng Việt bao phủ B1–B12: requirements/version commands; thư mục/working directory/Dotenv; biến REQUIRED/OPTIONAL/FEATURE-SPECIFIC; JWT/HMAC PowerShell 5.1; checker input kín; Gmail App Password/Spam; fresh install vs upgrade/migration gates; backend/Swagger; frontend npm/lockfiles/URLs; Forgot Password manual test; troubleshooting và onboarding checklist.

Examples thay đổi:

- `sporthub-api/.env.example`: DB_URL placeholder cho schema được review, giữ DB username/JWT expiration/container defaults; Azure blank để tắt feature khi không dùng thay vì placeholder nonblank gây startup lỗi; Google public ID ở backend đúng key; HMAC placeholder + enabled=false; bỏ dòng VITE public-ID dư ở backend và hướng dẫn dùng frontend file. Không sửa `.env` thật.
- `sporthub-user/.env.example`: thêm VITE_API_BASE_URL cho Axios, giữ VITE_API_URL cho supportSocket và VITE_GOOGLE_CLIENT_ID public. Hai API URL phải đồng bộ; không có frontend secret.
- SQL preflight chỉ đọc mới nêu ở mục 2.
- Audit này.

Không chỉnh Java/JS runtime, migration lịch sử, DBML, POM/package.json/lockfiles hoặc các business modules để phù hợp tài liệu. Các diffs từ Phase 1/2 vẫn giữ nguyên, không báo chúng là thay đổi mới của Phase 2.5.

## 8. Verification thực tế

| Kiểm tra | Kết quả |
|---|---|
| PowerShell 5.1 | **PASS**, host 5.1.22621.7376; 9 blocks parse thành công |
| JWT/HMAC generation snippets | **PASS**, 2 lần sinh fixture riêng, mỗi kết quả decode 32 bytes; output key capture/discard, không log/persist |
| Decoded-key checker | **PASS**, 4 fixtures: random hợp lệ, invalid Base64, key ngắn và all-zero; input mock SecureString, không `.env` |
| Azure optional startup semantics | **PASS** trên isolated context tổng hợp: explicit blank không tạo Azure client; unresolved/nonblank placeholder làm context fail. Không main/DB/SMTP hoặc Azure network |
| README relative links/anchors + source/config/scripts | **PASS** theo local verification |
| Preflight SQL offline | **PASS** statement whitelist SELECT/WITH; **không phải SQL execution/acceptance** |
| Official DBML parser | **PASS**, 35 tables/69 refs, không thay DBML lượt này |
| Maven fresh clean verify | **BUILD SUCCESS: 209 total = 206 PASS + 3 SKIPPED**, 0 FAIL/ERROR |
| Frontend tests/build lượt này | **NOT RERUN**, không thay frontend runtime code. Phase 2 trước đó: 58 PASS/build PASS, được ghi là historical evidence |
| MySQL/Gmail OTP E2E | **NOT RUN / BLOCKED** theo chỉ dẫn hiện tại |

Maven chạy ngoài sandbox theo cơ chế xét duyệt để tránh ZipFS đã biết, từ `sporthub-api`, không bật MySQL/SMTP opt-in:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' clean verify
```

Không loại Auth/Google/Support/Rank/Match tests. 3 skips là SmtpMailSmokeTest và 2 old RankHistorySeedMysqlTest; không tính skips là PASS. H2 tests/DDL fixtures là in-memory, không ghi MySQL. Có jar/repackage thật, không lấy Surefire workaround thay fresh build.

PowerShell policy máy này không cho chạy file `.ps1` trực tiếp; đã kiểm chứng bằng **inline script blocks giống cách copy/paste README**, không đổi ExecutionPolicy. Chỉ thực thi snippets sinh/check key với fixture tổng hợp; không chạy các khối Copy .env/start server/npm ci hoặc SQL. Hai keys fixture sinh riêng không được lưu/in vào artifact.

Azure check là context chỉ import Azure config/service với blank hoặc placeholder tổng hợp; không xem đó là application startup/live storage acceptance. Source main cần DB và seeders, nên không gọi main trong kiểm chứng docs.

Evidence local `.audit-local/email-phase2-5/`: status/hashes, PowerShell verification JSON, offline links/SQL/config summary, Azure context log, DBML result, Maven log/XML. Không có `.env`, live credential hoặc dump dữ liệu.

## 9. Blockers và bước tiếp theo

1. Owner chạy metadata SQL trên source được phép, gửi kết quả đã che thông tin nhạy cảm. Chưa có effective datasource/current schema evidence.
2. Chốt `sporthub_j2ee_email_testing` hoặc target khác cùng baseline phù hợp branch; không dùng database Rank Seasons để thử mù. Review hardcoded migration target trước bất kỳ apply nào.
3. Owner duyệt exact create/import/clone/restore/migration/DML plan; backup + rehearsal/preservation + writer gates. Chưa được phép bước nào trong lượt này.
4. Thực hiện MySQL native validation/constraints/rerun/concurrency fixtures và JWT/Google-only preservation, phân biệt metadata vs behavioral proof.
5. Owner tự xác minh HMAC/enable flag; chạy Gmail OTP E2E với mailbox kiểm soát và opt-in riêng, không đăng OTP/token/key vào chat.
6. Seeders legacy chưa production-hardened; không chạy main trên database thật/shared để kiểm tra. HTTPS, proxy/IP policy, queue durability và rate retention còn là các rủi ro triển khai đã nêu ở Phase 2.

**Kết luận:** phần README/onboarding và offline verification hoàn tất. MySQL migration/backup/restore/native acceptance/Gmail OTP E2E chưa hoàn tất; tổng Phase 2.5 **PARTIAL**, chưa deployment ready, chưa triển khai Phase 3 Support Email Notification.
