# Hoàn thiện fan-out và setup nhóm — 19/11/2026

**Code/offline PASS.** Owner báo đã nghiệm thu MySQL/Gmail OTP và Support hai chiều ở phiên bản trước; fan-out/guard đơn giản hóa trong lượt này chưa chạy lại Gmail/MySQL thật. Không kết nối database, chạy main, migrate hoặc gửi email trong task. Không đọc/sửa `.env` thật, không thay đổi hai feature flags local.

## Hành vi

- User tạo yêu cầu hoặc gửi tiếp: candidate là ACTIVE có ít nhất một role khác USER, query EXISTS không nhân bản multi-role. Resolver dùng SupportAccessPolicy hiện có để lọc operator/quyền xem/contact/scope, loại sender/customer và địa chỉ không hợp lệ, gộp mailbox trùng. Gửi từng email riêng, không CC/BCC lộ danh sách. Lỗi SMTP một recipient không chặn những người khác. Staff public reply → User giữ nguyên; receipt tạo ticket → User giữ nguyên.
- Source có USER/OWNER/STAFF/ADMIN. OWNER mặc định không có Support permission; STAFF cần VIEW_SUPPORT hoặc MANAGE_SUPPORT và scope/contact hợp lệ; ADMIN có quyền toàn cục. Không tự cấp quyền. Role custom ngoài policy hiện có không được tự mở rộng; không kiểm kê role từ database live trong lượt này.
- Giữ ID-only events, AFTER_COMMIT, flag-off, templates không nội dung message/note/token, rollback không gửi, SMTP không rollback message. Chống trùng vẫn bounded/TTL process-local, không durable/cluster-wide/exactly-once. Snapshot authorization có race giữa resolve/send. Không thay đổi schema, không cần V3.
- Flyway: không UUID/allowlist hardcode, target duy nhất từ DB_URL và actual connection catalog phải khớp; datasource JPA chung. Vẫn chặn JDBC auto-create/reconnect/multi-query, session-init SQL, baseline/clean/schema override/separate Flyway connection. Database không rỗng thiếu history do native Flyway từ chối. Database phải được tạo trước.
- Profile dev/local-e2e cho auto migration và tự seed dữ liệu nền; seeder không cần flag/schema riêng và phải có Flyway enabled. Non-development migration mặc định dừng trước connection, production cần deployment opt-in PRODUCTION_MIGRATIONS_ENABLED=true và credential giới hạn đúng target. Seeder luôn bị chặn ngoài development, cả mixed dev+prod. Admin vẫn opt-in riêng, không password mặc định. Không có suy luận target từ UUID hoặc database maintainer.

## File sửa/thêm trong task

- `README.md`, `docs/local-flyway.md`, báo cáo này.
- `sporthub-api/.env.example`.
- `sporthub-api/src/main/resources/application.properties`.
- `sporthub-api/src/main/resources/application-local-e2e.properties`.
- `sporthub-api/src/main/resources/application-dev.properties` (mới).
- `sporthub-api/src/main/java/com/sporthub/config/FreshE2eGuard.java` (refactor guard chung; giữ tên class để tương thích references).
- `sporthub-api/src/main/java/com/sporthub/seeder/DatabaseSeeder.java`.
- `sporthub-api/src/main/java/com/sporthub/seeder/TimeSlotSeeder.java`.
- `sporthub-api/src/main/java/com/sporthub/seeder/AdminSeeder.java`.
- `sporthub-api/src/main/java/com/sporthub/repository/UserRepository.java`.
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailRecipientResolver.java`.
- `sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailNotificationListener.java`.
- `sporthub-api/src/test/java/com/sporthub/config/DatabaseMigrationGuardTest.java`.
- `sporthub-api/src/test/java/com/sporthub/config/FlywayOnboardingTest.java` (mới).
- `sporthub-api/src/test/java/com/sporthub/service/DevelopmentSeederIntegrationTest.java`.
- `sporthub-api/src/test/java/com/sporthub/service/SupportEmailIntegrationTest.java`.

## Biến có thể xóa và chạy local

Xóa được đúng năm key không còn được runtime sử dụng: SUPPORT_EMAIL_UNASSIGNED_ADMIN_ID, DB_MIGRATION_ALLOWED_SCHEMAS, DB_EXPECTED_SERVER_UUID, E2E_SEED_SCHEMA, E2E_SEED_ENABLED. Historical audit có thể vẫn nhắc các key cũ; đó không phải cấu hình đang chạy. Không xóa DB_USERNAME/DB_PASSWORD, JWT/HMAC/Gmail secrets hay PASSWORD_RESET_ENABLED/SUPPORT_EMAIL_ENABLED. PRODUCTION_MIGRATIONS_ENABLED là optional deployment opt-in mới, mặc định false; local dev không cần khai báo.

Nhóm tạo database rỗng J2EE riêng, copy `.env.example`, điền DB_URL/DB_USERNAME/DB_PASSWORD/JWT_SECRET; Azure connection blank nếu không dùng. HMAC và Gmail riêng khi bật OTP/email. Trong `sporthub-api`: `mvn spring-boot:run "-Dspring-boot.run.profiles=dev"`. Không thay `.env` của owner. Native source defaults cho hai email flags giữ false.

## Test và bảo toàn

- Lượt focused đầu: 72 PASS / 1 FAIL; assertion dedupe cũ đếm một email tổng cộng thay vì receipt + admin fan-out. Sửa assertion cho contract mới. Evidence giữ `.audit-local/team-fanout-20261119-run1.txt`.
- Fresh `mvn clean verify`: **269 PASS / 3 SKIPPED / 0 FAIL/ERROR**, BUILD SUCCESS lúc **09:40:19 UTC+07 ngày 19/11/2026**. Log `.audit-local/team-fanout-20261119-run2.txt`. Maven dùng owner local cache; không bật MySQL/SMTP opt-in tests.
- Kiểm thử fan-out đa admin/scoped staff, nhiều role, USER/OWNER không đủ quyền, VIEW-only hợp lệ, revoke/inactive/email sai, failure isolation, duplicate/concurrent event, rollback/privacy/internal audit, flag-off/public reply; guard không UUID, production opt-in, catalog mismatch và URL độc hại; native Flyway H2 legacy preservation/fresh/version rerun; H2 seeder nhiều lần và bổ sung slot thiếu không tạo user/duplicate.
- H2 lifecycle dùng migration synthetic, không thay thế acceptance MySQL V1/V2 thực tế. Không chạy frontend/browser/Gmail E2E mới vì không đổi frontend và không được phép gửi Gmail tự động.
- `git diff --check` scoped PASS, chỉ có cảnh báo normalization LF/CRLF.
- V1 SHA256 giữ `8d1809fa051278f968226e124c6412ac0f1bf04c0158c386124d72ce57fb7c1d`; V2 giữ `3d5201c4fb6da1d1dd566d8b0c41ff821eb3a39f2693a4aab3259c46d9a3c950`; canonical giữ `0761b60fb988daf3e8caf53b2d947b3c96a3dd75759f13489ef3bb647fa00b45`.
- Giữ 11 tracked deletions, không stage/commit/push/reset/restore/clean. Không thay đổi database đang nghiệm thu, .NET, legacy hoặc sandbox 3307.

## Checklist test lại fan-out bằng Gmail owner kiểm soát

1. Chạy profile dev với target Flyway hợp lệ, giữ SMTP secrets và SUPPORT_EMAIL_ENABLED=true local nếu owner đã bật. Không cần Admin ID.
2. Chuẩn bị Admin A/B, Staff đúng scope, Staff sai scope, OWNER không có Support permission, User và một operator nhiều role.
3. User tạo ticket: User nhận receipt; A/B và Staff đúng scope nhận đúng một notification mỗi người. Staff sai scope, OWNER không đủ quyền và USER khác không nhận.
4. User gửi tiếp: cùng tập recipient hợp lệ nhận theo từng message, không phụ thuộc assignee; multi-role không nhận trùng.
5. Staff public reply: chỉ User nhận. Thu scope/quyền hoặc inactive trước message tiếp theo: recipient đó bị loại, người hợp lệ khác vẫn nhận.
6. Status/assignment/audit reason không email; thư không chứa nội dung trao đổi, note, password, OTP hay JWT. Không dùng public message làm private note.
7. Tắt flag khi muốn dừng gửi thật; message/UI vẫn hoạt động. Kết quả Gmail fan-out mới phải do owner xác nhận, không suy ra từ tests mock.
