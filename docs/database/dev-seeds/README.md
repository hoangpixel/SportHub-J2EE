# Rank / Match History fixtures (MySQL 8)

Đây là dữ liệu tổng hợp để kiểm tra **UI và REST đọc Rank/History**. Script không gọi `MatchLifecycleService.complete`, không chứng minh Tournament/Bracket/Registration đã tích hợp end-to-end. Không dùng các giải fixture làm giải thi đấu thật.

## Chuẩn bị database riêng

1. Dùng MySQL test riêng, backup trước khi chạy. Chỉ hai tên database được chấp nhận: `sporthub_hoang_rank_history_dev` và `sporthub_hoang_rank_only_dev`. Không đổi tên database có dữ liệu thật để vượt guard.
2. Chuẩn bị schema trong database test theo Entity hiện tại, đối chiếu [DBML](../sporthub.dbml) và [migration](../migrations/20261110_hoang_rank_match.sql). Seed không tạo business schema, không chạy migration. Không dùng `ddl-auto=create` trên database có dữ liệu cần giữ.
3. Cần role `USER` hiện hữu; History cần thêm `STAFF`. Script chỉ gán role cho tài khoản fixture, không tạo/sửa permission hay xóa role chung.
4. Cần quyền đọc `information_schema`, SELECT/INSERT/UPDATE/DELETE trên bảng fixture, CREATE TABLE và CREATE/EXECUTE/DROP PROCEDURE cho helper `sh_rh_*`. Giữ `FOREIGN_KEY_CHECKS=1`. `SQL_SAFE_UPDATES=1` được hỗ trợ.
5. Tự chọn mật khẩu chỉ dùng cho fixture và sinh BCrypt bằng `BCryptPasswordEncoder` sẵn có của backend (ví dụ Java/JShell với dependency Spring Security của dự án). Dùng hash 60 ký tự `$2a$`, `$2b$` hoặc `$2y$`, với cost phù hợp môi trường test. Không lấy password/hash từ tài khoản thật; không commit password/hash/token.

Preflight kiểm tra bảng/cột cần dùng, InnoDB, FK và unique index Rank/Match/Participant theo schema hiện tại. Không tự sửa schema hoặc dữ liệu để ép chạy. Schema khác kiểu/default/constraint vẫn có thể gây lỗi insert; khi đó DML rollback và cần đối chiếu schema thủ công.

## Chạy bằng MySQL Workbench

Mở một SQL tab mới trên **instance test**, không có transaction đang chờ. Bật dừng khi có lỗi; không dùng tùy chọn tiếp tục sau lỗi (`--force` của CLI). Chạy:

```sql
USE sporthub_hoang_rank_history_dev;
SELECT DATABASE(), @@hostname, @@port, @@foreign_key_checks;
SET @sporthub_fixture_confirm = 'SHFIXRH1_DEV_ONLY';
SET @sporthub_fixture_password_hash = '<YOUR_OWN_60_CHAR_BCRYPT_HASH>';
SET @sporthub_seed_history = 1;
```

Thay placeholder hash trước khi chạy. Tiếp đó mở [sporthub-rank-history-seed.sql](sporthub-rank-history-seed.sql), chạy toàn bộ trong **cùng connection/session** giữ các biến trên (hoặc đặt phần SET ở đầu tab chứa script). Không đưa password/token thật vào file. Có thể đặt `@sporthub_seed_history=0` để chủ động chỉ tạo Rank.

Kết quả:

| Trạng thái trả về | Ý nghĩa |
| --- | --- |
| `APPLIED_HISTORY_READ_FIXTURE` | Có đủ schema/FK/role; đã tạo Rank và History |
| `APPLIED_RANK_ONLY_HISTORY_BLOCKED_OR_DISABLED` | Rank đã tạo; History bị thiếu prerequisite hoặc bị tắt |
| `ALREADY_APPLIED` | Fixture cùng mode còn nguyên; không insert trùng |
| SQL error | Dừng; đọc lỗi preflight/ownership trước khi xử lý |

Muốn đổi mode phải cleanup fixture cũ trước. Nếu tên/prefix đã có mà không có manifest hợp lệ, seed từ chối nhận dữ liệu đó làm của mình.

## Migration FK trước khi seed History

Mapping scalar cũ của `MatchParticipant` không sinh hai FK vật lý `match_id -> matches.id` và `tournament_team_id -> tournament_teams.id`. Mapping hiện tại bổ sung association chỉ đọc, giữ nguyên scalar ID setters/Repository/API và sinh FK cho schema mới. Database đã tồn tại cần đối soát và chạy [migration FK](../migrations/20261110_hoang_match_participant_fks.sql) riêng. Không khởi động application main với `ddl-auto=update` để thay migration đã review; dùng schema validation sau migration được chấp thuận. Không sửa `.env` thật để thử.

Seed vẫn giữ preflight và fallback Rank-only nếu thiếu FK; các prerequisite khác (bảng/cột/role/index) thiếu cũng làm History bị chặn. Migration chỉ bổ sung hai quan hệ này, không chuẩn bị toàn bộ business schema.

Chỉ trên **bản sao/test đã xác minh**, kiểm tra orphan trước:

```sql
SELECT p.id FROM match_participants p LEFT JOIN matches m ON m.id=p.match_id
WHERE m.id IS NULL;
SELECT p.id FROM match_participants p LEFT JOIN tournament_teams t ON t.id=p.tournament_team_id
WHERE t.id IS NULL;
SELECT constraint_name, column_name, referenced_table_name
FROM information_schema.key_column_usage
WHERE table_schema=DATABASE() AND table_name='match_participants'
  AND referenced_table_name IS NOT NULL;
```

Backup có thể restore, dừng application/DDL writers, kiểm tra đúng instance/schema, engine, kiểu/nullability và indexes bằng các truy vấn dưới đây. Các ID hiện tại của JPA là **signed BIGINT NOT NULL**, khác INT khái niệm trong DBML; migration từ chối INT/unsigned/type drift, không tự ép kiểu hoặc sửa dữ liệu.

```sql
SELECT table_name, engine FROM information_schema.tables
WHERE table_schema=DATABASE() AND table_name IN ('match_participants','matches','tournament_teams');
SELECT table_name,column_name,column_type,is_nullable,extra FROM information_schema.columns
WHERE table_schema=DATABASE()
  AND ((table_name='match_participants' AND column_name IN ('match_id','tournament_team_id'))
    OR (table_name IN ('matches','tournament_teams') AND column_name='id'));
SHOW INDEX FROM match_participants;
SHOW INDEX FROM matches;
SHOW INDEX FROM tournament_teams;
SHOW CREATE TABLE match_participants;
```

Migration cần quyền ALTER trên child, REFERENCES/SELECT trên parent và quyền CREATE/ALTER ROUTINE, EXECUTE cho helper trong schema đã chọn. Trên database **test đã xác minh**, tab mới không có transaction chờ, chạy các SET rồi toàn bộ migration trong cùng session (dừng khi có lỗi, không `--force`):

```sql
USE sporthub_hoang_rank_history_dev;
SET @sporthub_history_fk_database = 'sporthub_hoang_rank_history_dev';
SET @sporthub_history_fk_confirm = 'MATCH_HISTORY_FK_BACKUP_VERIFIED';
```

Biến database phải bằng chính xác schema đã review; biến confirm là xác nhận của người vận hành, không tự backup hoặc cấp quyền triển khai. **Database ứng dụng chính chưa được áp dụng**: phải backup/đối soát bản sao và có chấp thuận riêng của chủ dự án trước khi chạy ở đó. Không dùng các biến này để suy ra đã có chấp thuận.

Migration kiểm tra tất cả hai quan hệ trước bất kỳ business-table DDL nào: bảng InnoDB, cột/type/nullability, parent unique index, child leading-column index, FK hiện hữu/composite/conflicting/duplicate, orphan và tên constraint/index trùng. Tái dùng index/FK hợp lệ theo cấu trúc, không theo tên; nếu thiếu child index thì thêm cùng FK trong một ALTER. FK mới dùng `ON DELETE RESTRICT ON UPDATE RESTRICT`. FK tương đương có tên/action khác được giữ nguyên, nên phải đọc action thực tế trong output. Không xóa/sửa row, đổi kiểu, đổi engine hoặc tắt FK.

Kết quả `APPLIED_MATCH_HISTORY_FKS` hoặc `ALREADY_PRESENT_MATCH_HISTORY_FKS` và metadata hai FK. Xác minh lại truy vấn FK/orphan ở trên. MySQL DDL implicit commit; business table chỉ có một atomic InnoDB ALTER, toàn file không phải transaction. Helper procedure có thể còn sau lỗi. Chỉ một người chạy migration tại một thời điểm; advisory lock không thay việc dừng writers hoặc bảo vệ khỏi DDL ngoài script. Nếu preflight lỗi, giữ nguyên dữ liệu để đối soát thủ công.

Sau migration: nếu đã có fixture Rank-only, chạy cleanup trước, đặt `@sporthub_seed_history=1`, seed lại và xác nhận **`APPLIED_HISTORY_READ_FIXTURE`**. Không coi trạng thái Rank-only là full thành công. Nếu vẫn bị chặn, xem prerequisite khác; script không triển khai module Huy/Đạt. Bằng chứng chạy migration/fixture/REST: [FK audit](../../audits/hoang-match-history-fk-fix.md).

## Tài khoản và kết quả mong đợi

Đăng nhập bằng mật khẩu fixture tương ứng với hash đã chọn. Email đều là địa chỉ tổng hợp `@example.invalid`; không gửi mail.

| Username | Mục đích |
| --- | --- |
| `shfixrh1alice` | Rank hai môn, History thắng/thua, phân trang |
| `shfixrh1bob` | Đối thủ; đối chiếu leaderboard và delta |
| `shfixrh1zero` | Rank Badminton 0/IRON; Tennis chưa có rank |
| `shfixrh1new` | Chưa có row Rank; API trả mặc định 0/IRON, không tự insert |
| `shfixrh1recorder` | STAFF ghi audit trong fixture History; chỉ tạo ở full mode |

Hai môn là `SHFIXRH1 Badminton` và `SHFIXRH1 Tennis`. Lấy ID thực sau seed, không hardcode ID trên frontend. Rank-only có Alice/Bob 200/200 ở Badminton, 400/420 ở Tennis, Zero 0; chưa có lịch sử, counters bằng 0. Đây là baseline điểm nhập của fixture, không phải điểm khởi tạo của nghiệp vụ production.

Full mode có 14 giải hai đội độc lập, mỗi giải một final hoàn tất (12 Badminton, 2 Tennis), 14 round, 28 tournament registrations, 14 match và 28 participant history. Alice/Bob mỗi người có 14 history; Badminton mỗi người 6 thắng/6 thua, Tennis 1 thắng/1 thua. Elo K=32 được tính từng trận từ baseline, chặn sàn 0 và ghi delta thực theo service hiện tại. Kết thúc: Badminton Alice 194/BRONZE, Bob 206/SILVER; Tennis Alice 400/PLATINUM, Bob 420/PLATINUM. Zero 0/IRON. Không đổi quy tắc Elo/unranked/actual players.

Đây là fixture đã nhập kết quả: không tạo roster, booking hay court occupancy; `court_id` có thể null. Trạng thái COMPLETED chỉ thuộc các row fixture có marker, không đánh dấu giải có sẵn hoàn thành.

Xác minh SQL chỉ đọc:

```sql
SELECT table_name, COUNT(*) fixture_rows FROM sh_dev_seed_rows
WHERE seed_key='SHFIXRH1' GROUP BY table_name;
SELECT s.id, s.name, u.username, r.rating_points, r.rank_tier, r.ranked_matches, r.wins, r.losses
FROM user_sport_ranks r JOIN users u ON u.id=r.user_id JOIN sports s ON s.id=r.sport_id
WHERE u.username IN ('shfixrh1alice','shfixrh1bob','shfixrh1zero') ORDER BY s.id,r.rating_points DESC;
```

Full mode manifest có **125 row**, gồm 124 business row và 1 `__run__` marker; Rank-only có **20 row**, gồm 19 business row và marker. Riêng full mode: users/profiles/user_roles mỗi bảng 5, sports 2, ranks 5, teams 4, tournaments/rounds/matches mỗi bảng 14, tournament_teams/participants mỗi bảng 28.

Để xem UI, chạy backend bằng cấu hình **test riêng** trỏ tới database này, không sửa `.env` thật; frontend trỏ tới backend đó. `/profile` RankPanel và `/ranks` phải đọc cùng sport ID. Với Alice, dùng JWT nhận từ `POST /api/auth/login` để gọi:

```text
GET /api/ranks/me?sportId=<BADMINTON_ID>
GET /api/ranks/leaderboard?sportId=<BADMINTON_ID>&page=0&size=10
GET /api/users/me/match-history?page=0&size=10
GET /api/users/me/match-history?page=1&size=10
GET /api/users/me/match-history?sportId=<BADMINTON_ID>&result=WIN
GET /api/users/me/match-history?sportId=<BADMINTON_ID>&result=LOSS
```

Trang History đầu có 10, trang hai có 4; WIN/LOSS Badminton mỗi filter có 6. Leaderboard Badminton có 3 rank, Tennis có 2; New không xuất hiện. Rank/History/leaderboard hiện yêu cầu đăng nhập theo [contract](../../audits/hoang-integration-contracts.md). Không gắn JWT vào URL/log hoặc commit session fixture.

## Cleanup và bảo vệ dữ liệu

Trong cùng database test, tab mới không có transaction chờ:

```sql
USE sporthub_hoang_rank_history_dev;
SET @sporthub_fixture_confirm = 'SHFIXRH1_DEV_ONLY';
```

Chạy toàn bộ [sporthub-rank-history-cleanup.sql](sporthub-rank-history-cleanup.sql) trong connection đó. Không cần password hash. Kết quả `CLEANED_OWN_FIXTURE_ONLY`, lần sau `NOT_INSTALLED`.

Manifest `sh_dev_seed_rows` ghi đúng primary key các row do seed tạo, kèm SHA-256 của toàn bộ cột. Seed lặp và cleanup kiểm tra số row/chữ ký, khóa row, dùng advisory lock chung và transaction DML. Cleanup kiểm tra FK và các tham chiếu History scalar từ dữ liệu ngoài fixture, rồi xóa theo khóa chính, đúng thứ tự FK. Dữ liệu thay đổi hoặc row ngoài fixture đang tham chiếu sẽ khiến cleanup rollback, kể cả trường hợp FK cascade. Không xóa bằng prefix hàng loạt, không tắt FK, không truncate/drop database; shared roles được giữ. Bảng manifest rỗng được giữ lại.

Nếu fixture đã bị sửa hoặc có tham chiếu mới, dừng để đối soát thủ công. Không sửa hash manifest, không xóa tham chiếu ngoài fixture chỉ để ép cleanup. Tránh dùng fixture làm tài khoản hoạt động lâu dài, upload avatar hoặc sửa profile trước cleanup. Giữ schema ổn định giữa seed/cleanup. Helper/manifest DDL có implicit commit và có thể còn lại sau lỗi; dữ liệu fixture DML mới là phần được rollback. Không chạy giữa transaction công việc khác.

## Generator và kiểm thử đã có

Nguồn sinh hai SQL là [generate-rank-history-fixtures.cjs](../../../sporthub-api/scripts/generate-rank-history-fixtures.cjs). Từ repo root:

```powershell
node sporthub-api/scripts/generate-rank-history-fixtures.cjs
```

Generator chỉ ghi file, không kết nối database. Sửa generator rồi sinh lại cả hai SQL, tránh tạo thêm bản seed trùng chức năng.

`RankHistorySeedMysqlTest` là integration test opt-in: MySQL riêng ở `127.0.0.1:23316`, root không password **chỉ trong instance test khởi tạo mới**, datadir bắt buộc dưới `sporthub-api/target/ui-seed/mysql-data`; không dùng instance ứng dụng. Test kiểm tra `@@datadir` và từ chối mọi schema đã có bảng trước khi Hibernate tạo schema. Phải chuẩn bị instance/database trống riêng cho mỗi lần chạy; không xóa database hiện hữu để chạy lại test.

Sau khi chuẩn bị instance test trống, từ `sporthub-api`:

```powershell
mvn -B -ntp '-Dtest=RankHistorySeedMysqlTest' '-Dsporthub.seed.mysql=true' test
```

Nếu MySQL CLI nằm ở chỗ khác, truyền `-Dsporthub.mysql.bin=<absolute-path-to-mysql.exe>`. Có thể đặt `-Dsporthub.seed.test.datadir=<fresh-datadir-under-target/ui-seed>` cho instance test mới, vẫn phải đúng port và trùng `@@datadir`. Không dùng lại schema có bảng hoặc xóa dữ liệu cũ để vượt guard.

Test hiện có hai bài opt-in: (1) xác nhận JPA tạo đủ FK, mô phỏng schema cũ, chạy migration thật rồi Rank-only/full seed, HTTP/JWT, Elo và cleanup; (2) migration với dữ liệu có sẵn và các schema lỗi/orphan/collision, kiểm tra không đổi business data/schema khi bị từ chối. Test tạo các scratch database `hoang_fk_test_*` chỉ trong instance đã kiểm tra datadir, giữ lại artifact để đối soát. Chạy suite bình thường sẽ skip cả hai bài opt-in. Không dùng kết quả fixture để khẳng định Tournament/Registration end-to-end. Xem [báo cáo UI/seed trước](../../audits/hoang-ui-and-sql-seed-audit.md) và [FK audit mới](../../audits/hoang-match-history-fk-fix.md).
