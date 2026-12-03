# Chạy SportHub J2EE trên MySQL riêng của thành viên

## Backend tích hợp Venue và Court với Flyway V15

Bản tích hợp dùng một lịch sử `flyway_schema_history`, gồm V1–V14 của nhánh feat/net và V15 bổ sung schema cho các chức năng Venue, hợp đồng và các projection tương thích. Chọn schema dev riêng có tên `sporthub_dev_<tên>` trong `.env` để chạy bản này.

```dotenv
DB_URL=jdbc:mysql://localhost:3306/sporthub_dev_member?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true
DB_AUTO_MIGRATE_V11=false
DB_AUTO_MIGRATE_V13=false
DB_AUTO_MIGRATE_V15=true
TEAM_RANK_RUNTIME_ENABLED=true
```

V15 hỗ trợ schema rỗng, schema hoàn tất V14 với checksum hợp lệ, hoặc schema đã hoàn tất V15. Schema V6 cần một schema dev mới để kiểm thử bản tích hợp. Dữ liệu ở schema cũ vẫn được giữ. Các kiểm tra schema và guard Season, Rank, Tournament, Match vẫn áp dụng khi bật runtime.

Nếu bật `DEMO_ACCOUNTS_ENABLED=true`, điền `DEVELOPMENT_DEMO_SHARED_PASSWORD` bằng mật khẩu demo riêng đạt policy. Sau đó chạy `mvn spring-boot:run` trong `sporthub-api`. Biến `DEMO_DEFAULT_PASSWORD` thuộc cấu hình demo cũ.

Phần V13/V14 bên dưới mô tả chế độ tương thích của nhánh feat/net. Với bản tích hợp, dùng bộ cờ V15 ở trên.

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

Cờ V13 mặc định OFF, tên cờ được giữ để tương thích nhưng hiện chọn V1→V14. Khi bật: schema rỗng cài V1→V14 qua Flyway; schema đủ13 được verify đầy đủ rồi nâng đúng một V14; đủ14 chỉ verify+validate, không migrate lại. Schema1–12, lỗi checksum/failed history, object lạ hoặc drift bị từ chối; không resume/repair/clean/baseline. Không bật đồng thời auto-V11, startup-test-V12, Rank demo hoặc Workflow/Result rollout cũ. V13 dùng `db/rank-terminal`, V14 dùng `db/season-time`, mỗi version đúng một lần và không tự được scan trong các mode cũ.

Seeder nền roles/permissions/sports và demo accounts chạy sau Flyway/JPA readiness. Demo chỉ thêm account thiếu, không ghi đè account/password hiện có và không reset Rank/Elo hoặc tự tạo Season/Tournament/Match. Khi bật team runtime V14, seeder bổ sung Rank còn thiếu cho `user01`…`user20` và `owner01` trên mọi Sport ACTIVE: Elo0/IRON và counters0. Nếu có Season ACTIVE đúng khoảng thời gian/proof, initializer hiện có tạo NEW_RANK enrollment; không giả baseline mùa cũ. `admin01`/`staff01` là persona quản trị, không tự được tạo Rank. Dùng mật khẩu demo bạn cấu hình. ADMIN mới được cấp permission hiện có; không tự mở quyền cho role/tài khoản cũ.

## Kiểm tra và React

Chọn **đúng schema riêng** trong Workbench:
```sql
SELECT installed_rank,version,script,checksum,success
 FROM my_database.flyway_schema_history ORDER BY installed_rank;
```
Phải có14 dòng version1–14, success=1. Chờ log ứng dụng STARTED/HTTP trước khi đăng nhập; compile PASS chưa đủ. Nếu DDL lỗi, giữ nguyên log/history, **không chạy lại bootstrap** trên schema partial và không tự xóa/sửa lịch sử.

```powershell
cd sporthub-user
npm ci
$env:VITE_API_BASE_URL='http://localhost:8080/api'
npm run dev
```
Nếu backend8082, thay URL thành `http://localhost:8082/api`; mở URL Vite thực tế. Nếu cấu hình client đang dùng tên biến khác, xem ghi chú API client bên dưới trước khi chạy.

## Sau khi cài xong

- Đặt `DEMO_ACCOUNTS_ENABLED=false` để tắt account seeder. Restart không sửa Elo/Rank hoặc tạo account trùng.
- Giữ `DB_AUTO_MIGRATE_V13=true` trên schema14: chỉ verify/validate. Schema13 sẽ được nâng V14: cần duyệt đích và backup trước lần chạy đầu bằng source mới. `--sporthub.development.v13-validate-only=true` cấm cả bootstrap rỗng và nâng V13→V14.
- Tắt cờ V13 không phải cách chạy schema14 bằng các gate V7/V11 cũ; các gate đó sẽ từ chối history14. Không tắt Flyway/Hibernate validation để né lỗi.
- Production/V11/V12 giữ nguyên contract riêng; đây không phải rollout production hoặc tự bật Match/Result/Court writers.

Result/Elo/History đã có minh chứng thật trên Rank demo. Reset API/UI đã triển khai; Reset thật chưa nghiệm thu vì Season2 chưa kết thúc. Mode bootstrap không thay đổi các điều kiện nghiệp vụ đó.

## Runtime Rank trên database tự chọn

Đặt `TEAM_RANK_RUNTIME_ENABLED=true` cùng `DB_AUTO_MIGRATE_V13=true`. Cờ runtime bật composition Season, enrollment, Registration, Tournament START, Match SCHEDULE/START, fair-play, Result, History và Reset trên shared persistence unit sau full V14 verification. Không cấu hình tên database hoặc UUID của owner, không bật các cờ rank-demo cũ. Ví dụ tên database: `sporthub`, `nhom14`, `hoang_test`, `my_database`; không yêu cầu prefix.

Đăng ký account và Google lần đầu dùng chung Rank initializer với demo seeder: bổ sung Rank còn thiếu cho Sport ACTIVE khi lifecycle cho phép, giữ nguyên Elo/tier/thống kê/password/profile/role cũ. Sport có mùa hết hạn, chưa bắt đầu, CLOSING hoặc chỉ có lịch sử CLOSED/VOIDED sẽ được trì hoãn cả Rank lẫn enrollment, không làm đăng ký thất bại và không thay inventory đối soát mùa. Không coi lịch sử bị chặn là “không có Season”. Checksum/proof hỏng, lỗi database hoặc integrity vẫn làm rollback; không được bỏ enrollment để ép PASS. Sau khi mùa tiếp theo được Activate hợp lệ, người dùng vào `/ranks` → **Bổ sung Rank còn thiếu** để khởi tạo bù, idempotent qua POST `/api/auth/rank-initialization` của chính tài khoản. Không tự khởi tạo lại Rank trong Google login tài khoản cũ, không biến GET thành writer. Rank mới trong ACTIVE được ghi NEW_RANK đúng proof; activation chỉ capture những Rank đã có lúc Activate. Season ACTIVE, enrollment, membership/roster proofs, persisted permissions và version vẫn bắt buộc cho thi đấu RANKED. Court phải có đúng Sport, venue, giờ mở cửa và lịch không xung đột. Calendar local dùng Asia/Ho_Chi_Minh, thứ Hai=1 đến Chủ nhật=7; mọi booking hiện có vẫn chiếm sân. Không bypass arbitration để nhập kết quả.

Reset chỉ khi Season đã hết hạn, ở CLOSING và đủ replay evidence với quyền FINALIZE_RANK_SEASONS. Startup không tự tạo Season, Match, kết quả hoặc reset. Tắt cờ runtime thì các writer trên vẫn OFF. Schema hệ thống, tên quá64 ký tự, ký tự đường dẫn/control hoặc backtick bị từ chối; URL encode tên chứa ký tự đặc biệt. Cấp quyền đúng schema, escape underscore trong GRANT để không thành wildcard.

## V14: Season và demo trong cùng ngày

Không có cờ mới. **Chưa chạy source mới trên database hiện có trước khi owner duyệt database đích và backup/restore đã xác minh.** Account nâng cấp phải là definer migrator gốc; nếu root/runtime khác definer, guard dừng trước DDL, không tự đổi definer.

Ngày Tournament là ngày UTC có giao với `[Season.startAt, Season.endAt)`. Form Season nhập giờ Việt Nam (UTC+7), gửi UTC: ví dụ 19:00–23:00 cùng ngày là 12:00–16:00Z. EndAt đúng 00:00Z không bao gồm ngày mới. Đặt thời gian đủ cho đăng ký, duyệt và tất cả trận theo thời lượng môn/sân.

Sau khi verify V14: tạo Season Pickleball mới → activate vào giờ thực hợp lệ → Rank/enrollment → Tournament RANKED trong ngày → đăng ký/duyệt roster/đóng đăng ký → START giải → SCHEDULE/START Match qua workflow sân thật → attestation/kết quả trước endAt → hoàn tất Tournament. Lịch phải nằm chính xác trong khoảng Season, giờ sân và không xung đột. RESULT mới ngoài Season bị từ chối; retry đã commit vẫn xác thực receipt gốc và không settlement lại.

Chờ đồng hồ thật đến endAt rồi Close → Terminal Preview → Finalize/Reset, với đủ kết quả, quyền FINALIZE_RANK_SEASONS, snapshots/audit và không còn Tournament cần Season. Không backdate, sửa đồng hồ hoặc Season2. V14 không tự tạo Season hay reset. Lỗi DDL/partial: dừng, giữ evidence; không repair/clean/retry.

## Spring Batch on the Venue branch

The original `db/batch/V15__shared_spring_batch.sql` remains unchanged.
Standalone Batch uses V1–V14 plus Batch V15. Existing Venue databases use Venue
V15 through Tournament Images V22, followed by the additive V23 Batch migration.
V23 contains byte-identical Batch DDL. The two V15 files are never selected together.
A verified V22 database advances by one migration; complete V23 only validates.
Do not renumber installed migrations or repair migration history.
Normal dev startup with DB_AUTO_MIGRATE_V15=true and TEAM_RANK_RUNTIME_ENABLED=true
enables shared Batch and targets V23. Explicit sporthub.batch.enabled=false retains V22.
All checksum, scope, metadata and trigger checks remain active.
See [Batch integration guide](BATCH_INTEGRATION_GUIDE.md).
