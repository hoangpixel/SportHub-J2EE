# Chạy SportHub J2EE trên MySQL riêng của thành viên

## Chuẩn bị một lần

- Java **21**, Maven **3.9+**, MySQL **8.0.46** (phiên bản đã kiểm chứng), Node.js phù hợp Vite8 (20.19+ hoặc22.12+).
- Dùng **local development**, profile `dev` duy nhất. Không dùng database chung/production hoặc database đang có migration dở dang.
- Trong Workbench với tài khoản quản trị của bạn, kiểm tra tên chưa tồn tại rồi tạo schema riêng. Ví dụ dưới đây dùng `my_database`; tên schema do thành viên tự chọn, không bắt buộc tiền tố.

```sql
SELECT COUNT(*) FROM information_schema.SCHEMATA
 WHERE SCHEMA_NAME='my_database';
-- Chỉ chạy tiếp khi kết quả bằng0. Không IF NOT EXISTS để tránh dùng nhầm dữ liệu cũ.
CREATE DATABASE my_database
 CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'sporthub_team_dev'@'localhost' IDENTIFIED BY RANDOM PASSWORD;
GRANT ALL PRIVILEGES ON `my\_database`.*
 TO 'sporthub_team_dev'@'localhost';
SHOW GRANTS FOR 'sporthub_team_dev'@'localhost';
```

Lưu mật khẩu được MySQL sinh **riêng tư**, không chụp/commit log chứa mật khẩu. Account chỉ có quyền schema trên, không GLOBAL, role hoặc GRANT OPTION. Có thể dùng `DB_USERNAME=root` với mật khẩu MySQL hiện có trong profile `dev`, localhost:3306 và `DB_AUTO_MIGRATE_V13=true`; không cần cờ mới. Root được dùng grants quản trị hiện có; không phải tạo account hoặc đổi grants. Ngoại lệ này không áp dụng production/remote. Non-root vẫn phải có quyền giới hạn đúng schema như ví dụ trên. Quyền ALL tại đúng schema dành cho bootstrap dev gồm CREATE/ALTER/INDEX/REFERENCES/TRIGGER/CREATE VIEW/SHOW VIEW, DML và metadata visibility; không phải cấu hình production.

Kiểm tra `SELECT @@log_bin,@@log_bin_trust_function_creators;`. Nếu binary logging bật và trust=0, non-root không thể tạo trigger của lineage này: **dừng, liên hệ quản trị**. Không tự GRANT SUPER, SET GLOBAL/SET PERSIST hoặc sửa my.ini. Cờ trust là cấu hình toàn server, cần quản trị phê duyệt riêng.

## Cấu hình và chạy

Từ `sporthub-api`, copy `.env.example` thành `.env` rồi điền đúng các biến hiện có:

```dotenv
DB_URL=jdbc:mysql://localhost:3306/my_database?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true
DB_USERNAME=sporthub_team_dev
DB_PASSWORD=<mật khẩu MySQL riêng>
DB_AUTO_MIGRATE_V11=false
DB_AUTO_MIGRATE_V13=true
LOCAL_V11_WORKFLOW_ENABLED=false
TEAM_RANK_RUNTIME_ENABLED=true
DEMO_ACCOUNTS_ENABLED=true
DEVELOPMENT_DEMO_SHARED_PASSWORD=<mật khẩu demo riêng, ít nhất 8 ký tự>
JWT_SECRET=<chuỗi ngẫu nhiên riêng ít nhất 64 ký tự>
```

`.env` đã được Git ignore. Không dùng mật khẩu ví dụ hoặc gửi JWT/password lên Git. `useSSL=false` chỉ dành cho loopback dev; mode từ chối host bên ngoài. UTC offset phải encode đúng `%2B00%3A00`; backend vẫn kiểm tra timezone thật trên migration connection.

```powershell
cd sporthub-api
mvn spring-boot:run
```

Nếu port8080 đã được dùng, chọn port riêng:
```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--server.port=8082 --server.address=127.0.0.1'
```

Cờ V13 mặc định OFF. Khi bật: schema rỗng cài đúng V1→V13 qua Flyway hiện có; schema đủ13 được verify+validate, **không gọi migrate lần nữa**. Schema1–12, lỗi checksum/failed history, object lạ hoặc drift bị từ chối; không resume/repair/clean/baseline. Không bật đồng thời auto-V11, startup-test-V12, Rank demo hoặc Workflow/Result rollout cũ. V13 dùng resource `db/rank-terminal` đúng một lần, không cần copy thêm SQL vào `db/migration`.

Seeder nền roles/permissions/sports và demo accounts chạy sau Flyway/JPA readiness. Demo chỉ thêm account thiếu, không ghi đè account/password hiện có, không reset Rank/Elo hoặc tự tạo Season/Tournament/Match/enrollment. Tài khoản: `admin01`, `owner01`, `staff01`, `user01`…`user20`; dùng mật khẩu demo bạn cấu hình. ADMIN mới được cấp permission hiện có; không tự mở quyền cho role/tài khoản cũ.

## Kiểm tra và React

Chọn **đúng schema riêng** trong Workbench:
```sql
SELECT installed_rank,version,script,checksum,success
 FROM my_database.flyway_schema_history ORDER BY installed_rank;
```
Phải có13 dòng version1–13, success=1. Chờ log ứng dụng STARTED/HTTP trước khi đăng nhập; compile PASS chưa đủ. Nếu DDL lỗi, giữ nguyên log/history, **không chạy lại bootstrap** trên schema partial và không tự xóa/sửa lịch sử.

```powershell
cd sporthub-user
npm ci
$env:VITE_API_BASE_URL='http://localhost:8080/api'
npm run dev
```
Nếu backend8082, thay URL thành `http://localhost:8082/api`; mở URL Vite thực tế. Nếu cấu hình client đang dùng tên biến khác, xem ghi chú API client bên dưới trước khi chạy.

## Sau khi cài xong

- Đặt `DEMO_ACCOUNTS_ENABLED=false` để tắt account seeder. Restart không sửa Elo/Rank hoặc tạo account trùng.
- Giữ `DB_AUTO_MIGRATE_V13=true` trên schema13: chỉ verify/validate, không DDL lặp. Nếu muốn cấm cả bootstrap schema rỗng, thêm `--sporthub.development.v13-validate-only=true` vào `spring-boot.run.arguments`.
- Tắt cờ V13 không phải cách chạy schema13 bằng các gate V7/V11 cũ; các gate đó sẽ từ chối history13. Không tắt Flyway/Hibernate validation để né lỗi.
- Production/V11/V12 giữ nguyên contract riêng; đây không phải rollout production hoặc tự bật Match/Result/Court writers.

Result/Elo/History đã có minh chứng thật trên Rank demo. Reset API/UI đã triển khai; Reset thật chưa nghiệm thu vì Season2 chưa kết thúc. Mode bootstrap không thay đổi các điều kiện nghiệp vụ đó.

## Runtime Rank trên database tự chọn

Đặt `TEAM_RANK_RUNTIME_ENABLED=true` cùng `DB_AUTO_MIGRATE_V13=true`. Cờ runtime bật composition Season, enrollment, Registration, Tournament START, Match SCHEDULE/START, fair-play, Result, History và Reset trên shared persistence unit sau full V13 verification. Không cấu hình tên database hoặc UUID của owner, không bật các cờ rank-demo cũ. Ví dụ tên database: `sporthub`, `nhom14`, `hoang_test`, `my_database`; không yêu cầu prefix.

Đăng ký account qua API/UI sẽ khởi tạo Rank cho ACTIVE Sports. Demo seeder chỉ tạo account; tài khoản demo chưa có Rank không được tự gán Rank bằng SQL. Season ACTIVE, enrollment, membership/roster proofs, persisted permissions và version vẫn bắt buộc. Court phải có đúng Sport, venue, giờ mở cửa và lịch không xung đột. Calendar local dùng Asia/Ho_Chi_Minh, thứ Hai=1 đến Chủ nhật=7; mọi booking hiện có vẫn chiếm sân. Không bypass arbitration để nhập kết quả.

Reset chỉ khi Season đã hết hạn, ở CLOSING và đủ replay evidence với quyền FINALIZE_RANK_SEASONS. Startup không tự tạo Season, Match, kết quả hoặc reset. Tắt cờ runtime thì các writer trên vẫn OFF. Schema hệ thống, tên quá64 ký tự, ký tự đường dẫn/control hoặc backtick bị từ chối; URL encode tên chứa ký tự đặc biệt. Cấp quyền đúng schema, escape underscore trong GRANT để không thành wildcard.
