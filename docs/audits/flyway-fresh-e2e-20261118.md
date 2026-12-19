# Flyway và fresh E2E — 18/11/2026

Trạng thái: **implementation offline DONE; MySQL/bootstrap/startup/Gmail BLOCKED (chưa thực thi)**. Branch `feat/email-notifications`. Không có kết nối MySQL, CREATE DATABASE, migration live, main/seeder runtime hoặc SMTP trong lượt này. Owner chưa có Workbench đang đăng nhập; không đọc credential từ `.env` hoặc credential store để tự vượt xác thực.

## Thay đổi

- `sporthub-api/pom.xml`: Flyway core/MySQL 9.22.3 theo BOM Spring Boot 3.2.5; không nâng thư viện khác. Surefire tắt Flyway trong JVM test để regression H2 không chạy migration MySQL.
- `src/main/resources/application.properties`: bắt buộc DB_URL, DB_USERNAME, DB_PASSWORD; Flyway bật toàn dự án, chung datasource JPA, locations/version/checksum; baseline=false, clean-disabled=true, create-schemas=false; Hibernate validate. Bỏ datasource fallback cũ; không hardcode tên database test trong Java/properties.
- `application-local-e2e.properties`: chỉ quản lý profile development/seeder, backend 8080; không datasource riêng. Hai feature flags Password Reset/Support vẫn mặc định false.
- `config/FreshE2eGuard.java`, `SafeFlywayConfiguration.java`: kiểm tra allowlist schema và expected server UUID từ environment; URL thực tế/catalog/port/server version/strict mode/FK/unique và grants trước migrate; không JDBC auto-create/reconnect/multi-query hoặc connection-init SQL. Không cho Flyway dùng datasource/schema riêng, baseline/clean hoặc bỏ chạy migration để ghi history giả.
- `DatabaseSeeder`, `TimeSlotSeeder`: profile local-e2e + explicit opt-in + target seed độc lập khớp datasource. Roles/permissions/sports chỉ bổ sung; time slots kiểm tra từng slot. Không seed users mẫu.
- `DevelopmentSeeder`: bỏ tài khoản/mật khẩu hardcode; giữ sports idempotent.
- `AdminSeeder`: opt-in bổ sung riêng, đọc username/email/password từ runtime owner cung cấp, không hardcode/log password và không sửa tài khoản đã tồn tại. Mặc định không tạo admin.
- `.env.example`: thêm mẫu biến authorization/seeder rỗng/false; không sửa `.env` thật.
- Tests: `DatabaseMigrationGuardTest` và `DevelopmentSeederIntegrationTest`.
- Hướng dẫn: `docs/local-flyway.md`; bootstrap một lần: `docs/database/bootstrap_fresh_e2e_20261118.sql` (chưa chạy).

## Migration và đối chiếu schema

- `V1__core_schema.sql`: 24 CREATE TABLE, 220 cột, 47 FK; giữ definitions của baseline đã review (SHA256 `768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C`). Bao gồm core Auth/Google/Support/courts/teams/tournaments/Rank/Match/History. Baseline inventory đã đối chiếu toàn bộ core JPA trong `email-notifications-schema-baseline-report.md`; đây là đối chiếu source, không phải live MySQL của lượt này.
- `V2__password_reset.sql`: thêm users.credential_version BIGINT NOT NULL DEFAULT 0 + CHECK; 14 cột challenges gồm email_mac/otp_mac/grant_hash, FK/UNIQUE/index/CHECK; 6 cột rate buckets + PK/index/CHECK. Không có Entity PasswordResetGrant riêng. Không lặp bảng/cột giữa V1 và V2.
- Sau V2 dự kiến: 26 bảng nghiệp vụ / 241 cột / 48 FK / 26 PK / 17 UNIQUE / 42 nonunique indexes / 5 enforced CHECK / 23 identity. Bảng flyway_schema_history là bảng thứ 27; không tính vào business inventory. Có 26 tên bảng không trùng đã kiểm tra offline.
- Không dựng thêm Rank Seasons hoặc bảng module chưa có trong branch này. Không tự sửa historical Support version nullable hoặc Rank defaults/CHECK ngoài schema nguồn vốn tương thích JPA.
- Canonical `20261116_password_reset.sql` nguyên vẹn: SHA256 `0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45`. V2 là migration fresh riêng từ business schema đã review, không thực thi canonical hoặc bỏ guard canonical.

## Kiểm thử thực tế

- Lượt đầu: 256 tests, 2 FAIL, 3 SKIPPED (251 PASS). Nguyên nhân cấu hình test mới che mail properties; đã bỏ file test config đó, chuyển tắt Flyway sang Surefire.
- Lượt 2: clean verify SUCCESS, 253 PASS / 3 SKIPPED.
- Lượt 3: 258 tests, 2 ERROR / 3 SKIPPED (253 PASS), do test H2 seeder kế thừa runtime validate nhưng chưa có schema; log giữ tại `.audit-local/flyway-fresh-20261118-implementation/verify-run-3-failed.txt`.
- Lượt cuối `mvn clean verify`: **BUILD SUCCESS, 255 PASS / 3 SKIPPED / 0 FAIL/ERROR**, kết thúc 22:49:47 UTC+07. Log: `.audit-local/flyway-fresh-20261118-implementation/verify-run-4.txt`. Test seeder dùng H2 create-drop riêng; runtime MySQL vẫn validate. Không chạy opt-in MySQL/SMTP. H2 không chứng minh migration MySQL hoặc Hibernate validate trên schema V1/V2 thực sự thành công.
- Guard tests: target không được phép/missing UUID bị chặn trước connection; URL option nguy hiểm, userinfo/multi-host bị chặn; seed profile/target mismatch; datasource Flyway riêng bị chặn.
- Seeder H2: chạy hai lần không tăng roles/permissions/links/sports/time slots, không tạo user; bổ sung slot thiếu không thay slot đã có.
- `git diff --check` phạm vi tracked files đã sửa: PASS (có cảnh báo normalization LF/CRLF của Git).
- Không đổi frontend, không chạy lại frontend tests/build không liên quan.

## Cách chạy và điều kiện còn thiếu

Database được phép bootstrap duy nhất: **localhost:3306/sporthub_j2ee_fresh_e2e_20261118**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**. Chưa biết database tồn tại hay chưa vì chưa có kết nối được xác thực. Nếu đã tồn tại: dừng, không tự tiếp nhận/reset/clean/repair. Bootstrap SQL chỉ CREATE đúng database chưa tồn tại; không tạo/grant application account.

Owner cần chuẩn bị kết nối xác thực an toàn, xác nhận quyền tài khoản và bootstrap target. Đặt các biến được ghi rõ trong `docs/local-flyway.md`; DB_MIGRATION_ALLOWED_SCHEMAS và DB_EXPECTED_SERVER_UUID là guard authorization, không phải secret. Giữ danh sách chỉ gồm target được review. Nếu bỏ trống, ứng dụng từ chối migrate. Seeder còn cần E2E_SEED_SCHEMA khớp và E2E_SEED_ENABLED=true với profile development.

Sau bootstrap, trong `sporthub-api`: `mvn spring-boot:run "-Dspring-boot.run.profiles=local-e2e"`. Trong `sporthub-user`: `npm run dev -- --port 5173 --strictPort`. Backend dự kiến localhost:8080; REST localhost:8080/api. Kiểm tra overrides frontend trước khi chạy. Có thể đặt SPRING_PROFILES_ACTIVE trong process environment rồi dùng lệnh Maven ngắn; không cần sửa application.properties khi đổi target được phép.

Chưa nghiệm thu: history V1/V2 live, MySQL constraints, Hibernate validate native, startup/restart 8080 và seed idempotency MySQL, Gmail/OTP UI. Không tuyên bố ứng dụng đã chạy. Sau khi các bước đó đạt, owner mới bật Password Reset ở runtime và cung cấp Gmail/HMAC/JWT secrets riêng. Support Email giữ false nếu không test.

Flyway tự áp dụng migration version mới; không tự tạo migration từ Entity. Thay schema về sau cần thêm V3/V4 được review, không sửa migration đã áp dụng. Database cũ có bảng nhưng chưa có history bị native Flyway từ chối với baseline-on-migrate=false, cần onboarding riêng.

## Bảo toàn

Không thay đổi database .NET `sporthub_rs_e2e_phase143b`, database J2EE cũ hoặc sandbox 3307; không gửi Gmail, Git stage/commit/push/reset/restore/clean. Giữ 11 tracked deletions. Giữ các path cũ, chỉ thêm/sửa file phạm vi Flyway/seeder/docs/tests. Không dùng test results để tuyên bố database live PASS.
