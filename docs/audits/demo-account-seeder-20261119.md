# Demo account seeder — 19/11/2026

**Security fix hiện hành:** demo mặc định OFF, chỉ dev + DEMO_ACCOUNTS_ENABLED=true + DEMO_DEFAULT_PASSWORD riêng đủ mạnh (>=16 ký tự, <=72 byte, >=3 nhóm ký tự và >=8 ký tự khác nhau). Không còn public password fallback. Existing accounts không bị reset/đổi email/role. Compose local cần --profile dev; image độc lập mặc định production và migration production vẫn opt-in. README/local-flyway là hướng dẫn hiện hành; các mục tiếp theo giữ lịch sử các phương án cũ, không phải hướng dẫn bật demo hiện tại.

**Cập nhật theo yêu cầu mới nhất:** bỏ opt-in, DemoAccountSeeder tự chạy trong dev. Mặc định admin01 dùng sporthubsuporttt@gmail.com; owner01/staff01/user01 dùng owner@gmail.com/staff@gmail.com/user@gmail.com; password development mặc định chung [public fallback đã loại bỏ], được PasswordEncoder hash. DEMO_* email/password vẫn là optional overrides; bỏ DEMO_ACCOUNTS_ENABLED khỏi runtime config. Production/mixed profiles vẫn không tạo demo; account hiện hữu không bị đổi email/password/role. README và local-flyway.md đã cập nhật. Fresh clean verify kết thúc 10:37:24 UTC+07: **286 PASS, 3 SKIPPED, 0 FAIL/ERROR**, log `.audit-local/demo-auto-20261119-run1.txt`. Không chạy seeder/MySQL/Gmail thật, không sửa .env/migrations. Phần bên dưới ghi lại phiên bản opt-in trước thay đổi này, chỉ giữ để truy vết lịch sử.

**DONE offline.** Maven clean verify: **286 PASS, 3 SKIPPED, 0 FAIL/ERROR**, BUILD SUCCESS lúc 10:28:25 UTC+07. Chưa chạy seeder trên database thật; không đọc/sửa `.env` hoặc gửi Gmail.

## Đối chiếu và thiết kế

- Đã đọc toàn bộ sáu seeder cũ, AuthService.register, User/UserProfile/UserRole/UserAuthProvider và references/tests/config/docs.
- Git HEAD cũ có user01/owner01/admin01; owner/admin trước đây có thêm role USER. `git log --all -S staff01` trong lịch sử hai seeder không tìm thấy staff01. Không đọc/khôi phục mật khẩu hoặc password hash cũ. Tạo staff01 theo yêu cầu mới.
- LOCAL theo implementation đăng ký hiện có là user có password_hash, ACTIVE, role mapping; không tự tạo provider LOCAL riêng (user_auth_providers hiện dùng GOOGLE). Account mới có UserProfile liên kết, credential_version mặc định 0; không tạo tài nguyên, grants, đội/fixture hoặc email.
- DemoAccountSeeder order 4, sau DatabaseSeeder order 1 và TimeSlotSeeder order 3; không sửa thứ tự/code seeder nền. Chỉ profile dev, loại prod/production kể cả mixed profiles, explicit DEMO_ACCOUNTS_ENABLED mặc định false.
- Map role duy nhất: admin01→ADMIN, owner01→OWNER, staff01→STAFF, user01→USER. Không thêm USER ngầm hoặc cấp Support permission cho OWNER. Không đổi SupportAccessPolicy/fan-out.
- Email/password lấy từ environment, bốn email unique và hợp lệ (giới hạn 100 theo User.email); bốn password khác nhau, tối thiểu 12 ký tự/tối đa 72 byte, không control chars. Ownership email do developer chịu trách nhiệm; không có email-verification logic mới. PasswordEncoder hiện có hash password; không log credentials.
- Preflight toàn bộ bốn specs, roles và collision trước bất kỳ user INSERT. Batch nằm trong một transaction. Existing account phải đúng username/email, ACTIVE, có local password và đúng singleton role kỳ vọng; không so/reset password theo environment, không đổi credential_version/profile/role/email. Extra role hoặc tài khoản Google-only/inactive đều dừng để review. Thiếu credentials—even nếu account đã tồn tại—vẫn fail an toàn khi opt-in đang bật.

## File thay đổi

- Thêm `sporthub-api/src/main/java/com/sporthub/seeder/DemoAccountSeeder.java`.
- Xóa `sporthub-api/src/main/java/com/sporthub/seeder/AdminSeeder.java` theo yêu cầu.
- `sporthub-api/src/main/resources/application.properties`: chỉ thêm app.demo-accounts.enabled từ DEMO_ACCOUNTS_ENABLED default false; giữ default dev/Flyway/validate và hai email flags.
- `sporthub-api/.env.example`: bỏ references credential E2E admin cũ; chỉ ghi flag demo false và tên tám biến, không password/email demo thực.
- `sporthub-api/src/test/java/com/sporthub/service/RankHistorySeedMysqlTest.java`: mock DemoAccountSeeder thay AdminSeeder; native test tiếp tục opt-in/skipped.
- Thêm `sporthub-api/src/test/java/com/sporthub/service/DemoAccountSeederTest.java` (11 H2 tests) và `sporthub-api/src/test/java/com/sporthub/config/DemoAccountProfileTest.java` (3 tests).
- `README.md`, `docs/local-flyway.md`: cách seed một lần, credentials/private input, conflict và tắt cờ.
- Báo cáo này. Historical audit/plan còn nhắc AdminSeeder được giữ để truy vết, không là active configuration/consumer; source/tests không còn reference lớp đã xóa.

## Kiểm thử và bảo toàn

Lượt 1: 288 total, 10 ERROR do H2 context tự chạy demo runner trước khi test nạp credentials synthetic; không có account production được tạo. Đã sửa fixture: test dữ liệu gọi seeder trong transaction H2 của test; test bean/profile riêng xác minh opt-in và production suppression. Log lỗi giữ tại `.audit-local/demo-account-20261119-run1.txt`.

Lượt 2: `mvn clean verify` toàn bộ backend: **289 total = 286 PASS + 3 SKIPPED**, 0 FAIL/ERROR; log `.audit-local/demo-account-20261119-run2.txt`. Test mới bao phủ fresh four LOCAL accounts, password hash, rerun, existing user changes, missing/blank/short/long/control passwords, duplicate password/email, invalid mailbox, username/email collision, role mismatch, Google-only/inactive account, flag-off, dev opt-in và production/mixed/local-e2e exclusion. Regression base seeder/time slots/Auth/OTP/Support tiếp tục PASS. Không chạy frontend hoặc Gmail E2E mới.

V1/V2/canonical SHA-256 đã đối chiếu giữ nguyên. Không chạm database sporthub_j2ee_fresh_e2e_20261118, .NET, legacy hoặc sandbox 3307. `git diff --check` scoped PASS. 11 tracked deletions cũ giữ nguyên, cộng AdminSeeder deletion được duyệt = 12; không stage/commit/push/reset/restore/clean Git. Không nâng dependencies.

## Owner tự seed khi sẵn sàng

1. Xác nhận DB_URL trong local environment trỏ đúng database J2EE development được phép; không gửi URL có credential vào chat.
2. Cung cấp DEMO_ADMIN_EMAIL/DEMO_ADMIN_PASSWORD, DEMO_OWNER_EMAIL/DEMO_OWNER_PASSWORD, DEMO_STAFF_EMAIL/DEMO_STAFF_PASSWORD, DEMO_USER_EMAIL/DEMO_USER_PASSWORD riêng. Không đặt password trong arguments/log; không dùng password công khai/chung. Địa chỉ do owner kiểm soát nếu test Gmail.
3. Đặt DEMO_ACCOUNTS_ENABLED=true và chạy `mvn spring-boot:run` (default dev). Chỉ chạy một instance development. Đây là hướng dẫn owner-assisted, chưa tự chạy trong lượt này.
4. Kiểm tra bốn account đúng role bằng UI; thử đăng nhập bằng credentials owner đã cung cấp. Nếu collision/status/role mismatch: dừng, không xóa/reset hoặc dùng seeder để nâng quyền user đã đăng ký.
5. Dừng backend, bỏ/đặt DEMO_ACCOUNTS_ENABLED=false, bỏ tám biến credential demo khi không cần; chạy lại cùng lệnh bình thường. Không thay password/role account đã tồn tại. Có thể xóa E2E_ADMIN_USERNAME/E2E_ADMIN_EMAIL/E2E_ADMIN_PASSWORD và runtime argument app.development-seeding.admin-enabled cũ vì đã bỏ consumer.
