# Chạy local với Flyway và seeder

1. Tạo database rỗng riêng cho J2EE (utf8mb4/utf8mb4_0900_ai_ci), cấp quyền cho account riêng. Không dùng database .NET/legacy, không import baseline thủ công.
2. Copy sporthub-api/.env.example nếu chưa có .env; điền DB_URL, DB_USERNAME, DB_PASSWORD, JWT_SECRET. PASSWORD_RESET_HMAC_SECRET và Gmail credentials chỉ cần khi test OTP/email. AZURE_STORAGE_CONNECTION_STRING để blank khi chưa dùng upload. Xem README để sinh secrets kín bằng PowerShell 5.1.

```dotenv
DB_URL=jdbc:mysql://localhost:3306/your_j2ee_database?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Ho_Chi_Minh
DB_USERNAME=<account riêng>
DB_PASSWORD=<secret riêng>
JWT_SECRET=<Base64 random key tối thiểu 32 bytes>
PASSWORD_RESET_HMAC_SECRET=<Base64 random key riêng>
AZURE_STORAGE_CONNECTION_STRING=
PASSWORD_RESET_ENABLED=false
SUPPORT_EMAIL_ENABLED=false
```

3. Trong sporthub-api:

```powershell
mvn spring-boot:run
```

`spring.profiles.default=dev` chỉ nằm trong application.properties chung. Khi chưa chọn active profile, dev được dùng mặc định. Production phải đặt rõ `SPRING_PROFILES_ACTIVE=prod` hoặc `production`; active profile thay thế default dev, không tự bật seeder. Migration production vẫn cần `PRODUCTION_MIGRATIONS_ENABLED=true` do deployment cho phép; opt-in này không bật development seeder.

Flyway tự áp dụng migrations → Hibernate validate → dữ liệu nền → backend localhost:8080. Profile local-e2e được giữ làm alias development. Không cần UUID/schema allowlist/cờ seed. Không sửa application.properties khi đổi DB_URL.

4. Trong sporthub-user: npm ci rồi npm run dev -- --port 5173 --strictPort. Frontend localhost:5173, REST localhost:8080/api; VITE_API_BASE_URL và VITE_API_URL cùng backend.

## Bảo vệ migration và production

- Database phải tồn tại trước. Flyway dùng cùng datasource JPA, chỉ catalog từ DB_URL. Guard kiểm tra JDBC URL thực tế/catalog, single-host/single-schema, FK/unique checks và strict mode. Không chấp nhận userinfo, createDatabaseIfNotExist, autoReconnect, multi-query, session init SQL hoặc kết nối Flyway riêng.
- Không baseline tự động, clean, create-schemas, schema override hoặc skip-executing-migrations. Database không rỗng nhưng thiếu history dừng để onboarding riêng. History/checksum hợp lệ thì chỉ áp dụng version mới.
- Giữ nguyên V1/V2 đã áp dụng; Entity thay đổi schema cần thêm V3/V4 được review. Flyway không tự sinh SQL từ Entity. Canonical C2 không nằm trong luồng này.
- Chỉ profile dev/local-e2e cho phép auto migrate development. Không có profile development thì migration mặc định bị chặn; production cần deployment chủ động đặt PRODUCTION_MIGRATIONS_ENABLED=true (mặc định false), cùng credential chỉ có quyền target được duyệt. Không bật dev trong production. Guard không thay thế quyền MySQL.
- Seeder tự chạy sau initialization Flyway/JPA trong development; không chạy nếu Flyway tắt. Profile prod/production, kể cả kết hợp dev, không cho seed. Không cần cờ seed bổ sung.
- Roles/permissions/sports/time slots chỉ bổ sung phần thiếu, không tạo user demo, đổi mật khẩu, ghi đè user/message/ticket hoặc gửi email. Chạy một instance development mỗi lần; concurrent seeding chưa nghiệm thu.
- DemoAccountSeeder yêu cầu opt-in riêng và private default password đủ mạnh; không có public password fallback, không sửa/nâng quyền account hiện hữu.
- Partial migration/startup lỗi: giữ database/history/log để review; không clean/drop/recreate/repair/baseline để ép PASS.

## Tài khoản demo: opt-in và private password

Seeder nền vẫn tự động trong dev với `mvn spring-boot:run`. DemoAccountSeeder chỉ chạy khi đồng thời có profile dev (không prod/production), DEMO_ACCOUNTS_ENABLED=true và DEMO_DEFAULT_PASSWORD riêng đủ mạnh. Mặc định không tạo demo, ứng dụng vẫn startup bình thường.

`DEMO_DEFAULT_PASSWORD` bắt buộc ngay cả khi đã có override password từng role. Yêu cầu: ít nhất 16 ký tự, tối đa 72 byte UTF-8, ít nhất 3 nhóm chữ hoa/chữ thường/số/ký tự khác và 8 ký tự khác nhau, không control chars. Không có password fallback công khai. Thiếu/sai secret khi opt-in làm startup fail an toàn trước khi tạo account, không log giá trị secret.

| Username | Role | Email mặc định (có thể override) |
|---|---|---|
| admin01 | ADMIN | sporthubsuporttt@gmail.com |
| owner01 | OWNER | owner@gmail.com |
| staff01 | STAFF | staff@gmail.com |
| user01 | USER | user@gmail.com |

Chỉ dùng mailbox developer kiểm soát khi test email thật. Cung cấp DEMO_DEFAULT_PASSWORD bằng secret input/environment riêng, không ghi vào command arguments, Git, transcript hoặc chat. Có thể dùng DEMO_ADMIN_EMAIL/PASSWORD, DEMO_OWNER_EMAIL/PASSWORD, DEMO_STAFF_EMAIL/PASSWORD, DEMO_USER_EMAIL/PASSWORD để override; password override cũng phải đủ mạnh.

Sau khi owner xác nhận DB_URL và tự nhập secret riêng, bật DEMO_ACCOUNTS_ENABLED=true rồi chạy cùng `mvn spring-boot:run`. Tắt hoặc bỏ opt-in sau bootstrap. Không cần sửa Java source. Không tự bật các biến này trong Docker build/production.

Demo order 4 sau dữ liệu nền/time slots. Kiểm tra cả batch trước INSERT và một transaction cho bốn account. Existing account đúng username/email/singleton role, ACTIVE/local được bỏ qua; không reset password, đổi email, profile, credential version hoặc nâng quyền. Collision/role mismatch/inactive/Google-only dừng để review. Không thêm provider LOCAL riêng, Support grants hoặc tài nguyên khác. Seeder không gửi email.

Các account đã được tạo bằng credential công khai trước đây không tự được đổi password bởi security fix; owner cần đổi qua flow tài khoản được phép trước khi đưa môi trường ra ngoài máy local. Không tự reset/update database để xử lý.

AdminSeeder E2E cũ đã xóa. E2E_ADMIN_USERNAME/EMAIL/PASSWORD và app.development-seeding.admin-enabled không còn consumer. DEMO_ACCOUNTS_ENABLED và DEMO_DEFAULT_PASSWORD là cấu hình hiện hành, không xóa chúng theo hướng dẫn audit cũ.

## Docker và production

docker-compose.yml là LOCAL DEVELOPMENT ONLY: có database/volume local và port mapping. Cả hai services chỉ hoạt động khi owner chọn `docker compose --profile dev up --build`; backend có active profile dev rõ ràng. Không dùng Compose này làm production deployment, không chạy trong task Git hiện tại.

Image chạy độc lập mặc định `SPRING_PROFILES_ACTIVE=production`. Deployment production phải giữ prod/production rõ ràng, không dùng dev hoặc truyền demo opt-in. Production migration vẫn cần PRODUCTION_MIGRATIONS_ENABLED=true theo quy trình deployment được duyệt và database account đúng phạm vi. Nếu thiếu opt-in migration, production startup bị chặn theo guard, không âm thầm chuyển dev. Không profile production nào seed dữ liệu nền/demo.
## Các biến hạ tầng cũ có thể xóa

- SUPPORT_EMAIL_UNASSIGNED_ADMIN_ID
- DB_MIGRATION_ALLOWED_SCHEMAS
- DB_EXPECTED_SERVER_UUID
- E2E_SEED_SCHEMA
- E2E_SEED_ENABLED

Các biến trên không còn được code sử dụng. Không xóa DB credentials, JWT/HMAC/Gmail secrets hay PASSWORD_RESET_ENABLED/SUPPORT_EMAIL_ENABLED đang dùng. Không sửa .env thật trong task này; owner tự xóa các key cũ nếu muốn.

## Support email fan-out

Source có USER, OWNER, STAFF, ADMIN. OWNER mặc định không có Support permission; không tự cấp quyền. STAFF cần VIEW_SUPPORT hoặc MANAGE_SUPPORT và contact/scope hợp lệ. ADMIN có quyền Support toàn cục. USER thuần không nhận fan-out; USER + ADMIN/STAFF được xét theo quyền thực tế. Custom role không được policy hiện có cho Support sẽ bị loại.

User tạo ticket/gửi tiếp → mỗi ACTIVE operator được phép xem hội thoại nhận một email riêng, không phụ thuộc assignee, không CC/BCC lộ danh sách. Customer/sender bị loại khỏi fan-out. Query chống trùng multi-role; resolver gộp mailbox trùng. User vẫn nhận receipt khi tạo ticket; staff public reply chỉ gửi User. Không có nội dung message/note/token/secrets trong email.

SUPPORT_EMAIL_ENABLED và PASSWORD_RESET_ENABLED mặc định false trong source; giá trị true trong .env owner được giữ nguyên. Không cần triage Admin ID. Status/assignment/audit reason không sinh email. Module chưa có private-message-note riêng.

Checklist test lại: tạo Admin A/B, Staff đúng scope, Staff sai scope, OWNER chưa có Support permission, User và tài khoản nhiều role; dùng mailbox owner kiểm soát. User tạo ticket/gửi tiếp: chỉ A/B/Staff hợp lệ nhận một thư cho mỗi message, User chỉ nhận receipt ban đầu. Inactive hoặc thu quyền/scope: bị loại. Staff reply: chỉ User nhận. Status/audit note: không mail. Tắt flag: message vẫn lưu, không mail. Không dùng hai lần Send (hai message ID) để kiểm tra duplicate event.

After-commit và dedupe vẫn process-local, bounded TTL; không durable exactly-once hoặc cluster-wide. Lỗi một SMTP recipient không chặn người khác, không rollback message, không auto retry uncertain delivery. Restart/TTL/multiple instances có thể mất/lặp notification. Quyền có thể thay đổi sau resolve trước send; không giữ DB lock qua SMTP.
