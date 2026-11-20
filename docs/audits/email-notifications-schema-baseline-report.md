# Email Notifications Phase 2.5 — kiểm chứng schema nền

Ngày **16/11/2026** · Branch **`feat/email-notifications`**, HEAD **`a0f41e8`**.

**Cập nhật mới nhất — Stage A DONE:** sau approval cuối import-only, đã thực thi đúng artifact trên Email target hiện hữu lúc **20:03:49–20:03:53 UTC+07 ngày 16/11/2026**. Hậu kiểm live đạt **24 bảng / 220 cột / 47 FK / 24 PK / 16 UNIQUE / 40 nonunique indexes / 2 ENFORCED CHECK / 22 identity**; cả 24 bảng đều **0 dòng**, **2.948 đối chiếu định nghĩa không mismatch**. Xem mục 15 và [evidence JSON](evidence/email-stage-a-import-20261116.json). Các trạng thái BLOCKED/readiness ở mục 11–14 là lịch sử. Chưa chạy Stage B, Password Reset hoặc constraint-behavior DML.

**Kết quả: baseline 24 bảng phù hợp phần core JPA khi đối chiếu offline, nhưng chưa đủ cho current application trước migration Password Reset.** Thiếu đúng `users.credential_version` và hai bảng reset. Có drift so với DDL lịch sử Support/Rank cần quyết định rõ. **Không import nguyên file Workbench** vì có DROP và tắt FK/unique checks. Native MySQL/Hibernate acceptance vẫn **BLOCKED / NOT RUN** theo giới hạn lượt này; không gọi offline comparison là live `ddl-auto=validate` PASS.

## 1. File truy cập được và phạm vi thực tế

Đã đọc **toàn bộ** `C:\DB_Backups\sporthub_j2ee_structure.sql` bằng quyền read hiện có, không cần owner đính kèm hoặc copy raw dump vào Git:

| Evidence | Giá trị |
|---|---|
| Kích thước | **27.418 bytes / 640 dòng** |
| SHA-256 | `85D35BB36208F0DEE3A15AF127E61019BDBD5B9C1861618C948B303DB0FEBB87` |
| Header | mysqldump 8.0.46/Win64; localhost; database sporthub_j2ee; server 8.0.46 |
| Footer | Dump completed 2026-11-16 18:36:33 |
| Executable statement inventory | **138**: 24 CREATE TABLE, 24 DROP TABLE, 90 SET/session statements; executable version comments đã được mở để kiểm tra |
| Bảng/columns/keys | **24 / 220 cột / 24 PK / 16 UNIQUE / 40 nonunique indexes / 47 FK / 2 CHECK** |

Header xác định provenance của file, không chứng minh trạng thái live DB tại thời điểm khác. Thông tin hai DB có cùng 24 tên bảng, Dev có thêm hai reset tables và `sh_dev_seed_rows` do owner cung cấp; **không đọc database Dev và không suy diễn định nghĩa các bảng ở đó từ tên**. Dump này không có `sh_dev_seed_rows`, bảng Season hoặc bảng reset. Không thêm seed tracking table vào nghiệp vụ.

Không kết nối MySQL, tạo/import/drop/alter schema, thực thi bất kỳ SQL nào, đọc `.env`/credential, thay datasource, chạy main/seeders, gửi mail hoặc commit/push/merge. Giữ nguyên **11 tracked deletions**, gồm hai migration Rank/History; chỉ đọc chúng từ Git HEAD. Không triển khai Phase 3.

## 2. Quét tác dụng phụ của toàn bộ export

| Pattern/statement | Kết quả trong file gốc | Đánh giá |
|---|---|---|
| `DROP TABLE IF EXISTS` | **24**, một trước mỗi CREATE | Destructive nếu import nhầm schema, không dùng nguyên bản |
| `USE`, CREATE DATABASE/SCHEMA | **0 / 0** | Đích phụ thuộc selected/default schema của client |
| DEFINER, schema-qualified object statements/references | **0 / 0** | Không có reference nghiệp vụ trỏ database khác trong dump |
| FOREIGN_KEY_CHECKS | **2 statements**, dòng 14 tắt, dòng 633 restore | Đọc cả executable comments; không coi là comment vô hại |
| UNIQUE_CHECKS | **2 statements**, dòng 13 tắt, dòng 634 restore | Loại khỏi artifact đề xuất |
| Triggers / routines / events / views | **0 / 0 / 0 / 0** | Không có trong file; không khẳng định live server không có object bị bỏ khỏi export |
| INSERT/UPDATE/DELETE/REPLACE/LOAD DATA | **0** | Đúng structure-only đối với nội dung file đã đọc |
| SET GLOBAL, users/grants, OUTFILE, plugin operations | **0** | Không phát hiện thay đổi global/account/filesystem trong file |
| Session setup/restore | charset client/results/collation, `SET NAMES utf8`, UTC timezone, SQL mode `NO_AUTO_VALUE_ON_ZERO`, SQL notes | Có tác dụng khi chạy; không cần giữ wrapper này cho artifact mới |
| Table AUTO_INCREMENT snapshots | Có, ví dụ permissions=41, roles=5, users=6 | Không phải dữ liệu người dùng nhưng là trạng thái counter; bỏ giá trị snapshot trong artifact fresh schema, giữ thuộc tính identity |

Scan offline dùng inventory từng câu và parser chuyên cho cấu trúc dump cụ thể này, kèm đọc toàn văn; **không phải official MySQL parser hoặc test thực thi**. Không phát hiện statement ngoài SET/DROP TABLE/CREATE TABLE. Các câu SQL nằm trong `/*!version ... */` đều được xét. File không được chạy dù có vẻ structure-only.

## 3. Cách đối chiếu source thực tế

Biên dịch mới các file Entity/Embeddable/enums hiện hành vào thư mục ignored riêng, không dùng class Entity cũ trong target làm nguồn đối chiếu. Dùng **Hibernate ORM 6.4.4.Final** từ dependencies hiện có, explicit MySQLDialect **8.0.46** và CamelCaseToUnderscoresNamingStrategy tương ứng Spring Boot để dựng **26 table mappings**. Tắt JDBC metadata access/schema generation; ConnectionProvider riêng ném lỗi nếu có yêu cầu lấy connection. Không dựng Spring application context, không gọi Dotenv hoặc main. Metadata build/validate chỉ kiểm tra model nội bộ, không validate schema MySQL.

So sánh đủ 220 cột hiện có: tên, SQL type/length/precision/scale/temporal precision, nullable; kiểm tra defaults khai báo, identity/PK theo source, FK columns/parent/actions, unique/index column order và tên index khai báo. So sánh cả chiều FK thiếu/thừa. Inventory có schema thực tế từ dump, expected JPA và SHA-256 từng source Entity/enum để tái kiểm chứng:

- [Inventory đầy đủ theo bảng/cột/constraint và expected JPA](../database/baselines/20261116_email_core_structure.inventory.json).
- [Artifact structure-only đề xuất](../database/baselines/20261116_email_core_structure.reviewed.sql).

Quy tắc chuẩn hóa có giới hạn: INT/INTEGER là đồng nghĩa, BIT mặc định width 1 nên tương đương BIT(1), không đổi unsignedness/length/precision tùy ý. Xem [MySQL numeric types](https://dev.mysql.com/doc/refman/8.0/en/numeric-type-syntax.html). ENUM so tập literal khi đánh giá mapping EnumType.STRING, đồng thời giữ và ghi thứ tự thực tế riêng ở dưới; không gọi hai cách sắp ENUM là exact DDL match. Generated FK names khác tên migration không phải thiếu FK; đối chiếu cả endpoints/action. Không đồng nhất defaults trong Java với SQL DEFAULT.

## 4. Ma trận đủ 24 bảng

`MATCH` dưới đây là **offline core mapping match**; không phải live Hibernate/constraint PASS. UNIQUE/index counts không tính PK; FK đã kiểm tra parent/key/type/index supporting, không chỉ đếm.

| Bảng | Cột | PK | Unique | Index thường | FK | CHECK | Kết quả/core ghi chú |
|---|---:|---|---:|---:|---:|---:|---|
| court_prices | 10 | id | 0 | 2 | 2 | 1 | MATCH; price DECIMAL(12,2), day range |
| court_schedules | 8 | id | 1 | 0 | 1 | 1 | MATCH; TIME(6), court/day unique |
| courts | 11 | id | 0 | 2 | 2 | 0 | MATCH |
| match_participants | 11 | id | 1 | 2 | 3 | 0 | MATCH; match/team/user FK đầy đủ |
| matches | 22 | id | 1 | 8 | 8 | 0 | MATCH; canonical columns đủ |
| permissions | 3 | id | 1 | 0 | 0 | 0 | MATCH |
| role_permissions | 2 | permission_id, role_id | 0 | 1 | 2 | 0 | MATCH composite PK/MapsId |
| roles | 2 | id | 1 | 0 | 0 | 0 | MATCH |
| sports | 8 | id | 1 | 0 | 0 | 0 | MATCH; unique(name) tên generated vẫn hợp lệ |
| support_contact_grants | 8 | id | 1 | 4 | 5 | 0 | MATCH; operator/customer unique |
| support_conversation_events | 10 | id | 0 | 2 | 2 | 0 | MATCH; index(conversation_id,id) |
| support_conversations | 15 | id | 0 | 6 | 5 | 0 | MATCH JPA; version drift so migration lịch sử |
| support_messages | 8 | id | 0 | 3 | 2 | 0 | MATCH; content TINYTEXT đúng metadata Hibernate hiện tại |
| teams | 9 | id | 0 | 2 | 2 | 0 | MATCH |
| time_slots | 4 | id | 1 | 0 | 0 | 0 | MATCH; start/end unique |
| tournament_rounds | 9 | id | 1 | 0 | 1 | 0 | MATCH |
| tournament_teams | 6 | id | 1 | 1 | 2 | 0 | MATCH |
| tournaments | 25 | id | 0 | 4 | 3 | 0 | MATCH; entry_fee DECIMAL(12,2) |
| user_auth_providers | 5 | id | 2 | 0 | 1 | 0 | MATCH; hai provider unique đầy đủ |
| user_profiles | 9 | id | 1 | 0 | 1 | 0 | MATCH |
| user_roles | 2 | role_id, user_id | 0 | 1 | 2 | 0 | MATCH composite PK/MapsId |
| user_sport_ranks | 11 | id | 1 | 1 | 2 | 0 | MATCH JPA; historical defaults/CHECK khác |
| users | 5 | id | 2 | 0 | 0 | 0 | 5 existing columns MATCH; thiếu credential_version |
| venues | 17 | id | 0 | 1 | 1 | 0 | MATCH; latitude/longitude DECIMAL(10,7) |

Chi tiết toàn cột/nullable/default/index names/FK names có trong inventory, không chỉ các cột minh họa ở bảng này. Kết quả bổ sung:

- **24/24 InnoDB**, utf8mb4 / utf8mb4_0900_ai_ci; không column-level charset/collation override, generated columns, unsigned IDs hoặc table comments được khai báo. Database-level default charset/collation không có CREATE DATABASE để chứng minh: target phải tạo rõ theo charset/collation bảng đã review.
- **22 id signed BIGINT NOT NULL AUTO_INCREMENT PK**, đúng GenerationType.IDENTITY. Hai join tables dùng composite BIGINT PK; không thêm surrogate ID từ DBML.
- **47/47 FK** trỏ bảng/cột trong tập 24, signed BIGINT cùng kiểu, parent PK hợp lệ, có child index left prefix; không trùng tên FK trong schema. Không FK thừa/thiếu so model core. Không có ON DELETE/UPDATE explicit: hành vi InnoDB là RESTRICT/NO ACTION, xem [MySQL FK rules](https://dev.mysql.com/doc/refman/8.0/en/create-table-foreign-keys.html). Đây là phân tích DDL, chưa exercise behavior.
- Không có SQL DEFAULT non-NULL trên 220 cột core; cột nullable ghi DEFAULT NULL hoặc không khai báo tương đương implicit NULL. Java field initializers/PrePersist/CreationTimestamp cung cấp nhiều giá trị khi ORM insert, không phải DEFAULT DB; xem drift Rank/Support ở mục 6. Current `User.credential_version` có columnDefinition default 0 nhưng **cột chưa tồn tại** trong baseline.
- DATETIME(6)/TIME(6), DATE, VARCHAR lengths, TEXT/TINYTEXT, DECIMAL precision/scale đều khớp expected mapping. Không tự ALTER support_messages.content sang TEXT chỉ vì có @Lob: offline Hibernate cũng dự kiến **tinytext**. Giới hạn dung lượng TINYTEXT là vấn đề product riêng, không chứng minh tương thích qua tên @Lob chung chung.
- Hai CHECK thực tế là `court_prices_chk_1` và `court_schedules_chk_1`: `day_of_week >= 1 AND day_of_week <= 7`. Không có NOT ENFORCED; trong MySQL 8.0.46, DDL mặc định enforce, nhưng chưa đọc live ENFORCED metadata hoặc chạy invalid INSERT. Xem [MySQL CHECK rules](https://dev.mysql.com/doc/refman/8.0/en/create-table-check-constraints.html). Bean Validation, ví dụ @DecimalMin trên price, không tự chứng minh có CHECK tương ứng trong database.
- ENUM literal sets đúng: users/sports ACTIVE/INACTIVE; support_messages TEXT; support_conversations OPEN/RESOLVED/CLOSED; match_participants WIN/LOSS/DRAW. Hai ENUM cuối có thứ tự khác output dialect metadata được sắp alphabetical. JPA EnumType.STRING dùng literal nên không yêu cầu đổi thứ tự; SQL ORDER BY/enum ordinal không được coi là tương đương. Artifact giữ nguyên thứ tự nguồn.

### Match canonical và History FK

Đủ `tournament_team1_id`, `tournament_team2_id`, `result_recorded_by`, `result_recorded_at`; không có bốn legacy aliases tương ứng. Có UNIQUE `uk_matches_round_match_number(round_id,match_number)`, index `idx_matches_court_schedule(court_id,scheduled_start_at,scheduled_end_at)` và đủ 8 FK của Match.

`match_participants.match_id → matches.id` dùng `fk_match_participants_match`; `tournament_team_id → tournament_teams.id` dùng `fk_match_participants_tournament_team`; user FK cũng có. UNIQUE(match_id,user_id) hỗ trợ index left prefix match_id, nên **không cần index riêng idx_match_participant_match** để đáp ứng migration lịch sử; team index có sẵn. Không tạo trùng FK/index chỉ để tên/index count khớp một script khác.

## 5. Các thiếu hụt bắt buộc cho current Email mapping

| Đối tượng thiếu | Canonical sau Password Reset | Ảnh hưởng |
|---|---|---|
| users.credential_version | BIGINT NOT NULL DEFAULT 0; ck_users_credential_version >=0 | User/JWT version mapping cần cột này ngay cả khi reset flag=false |
| password_reset_challenges | 14 cột, BIGINT identity PK, UNIQUE(user_id), expiry index, FK users RESTRICT/RESTRICT; full state/proof/attempt/version CHECK | Entity thiếu bảng, chưa thể current-app validate |
| password_reset_rate_buckets | 6 cột, VARCHAR(64) PK, window index, nonnegative counters CHECK | Entity thiếu bảng, persisted limiter chưa dùng được |

Đối chiếu expected 20 reset columns và constraints trong inventory với [migration Password Reset](../database/migrations/20261116_password_reset.sql); không tạo delta trùng các đối tượng này. Baseline users.id/password_hash đã đáp ứng prerequisite DDL của migration theo file: signed BIGINT PK, InnoDB, nullable VARCHAR(255). Chưa biết writers/current live state/receipt, nên không đủ điều kiện apply.

**Hai target guards hiện còn sporthub_j2ee_testing**. Giữ nguyên SQL trong lượt này. Trước apply cần review patch sang exact `sporthub_j2ee_email_testing`, không thêm Rank Seasons vào allowlist; [kế hoạch trước](../plans/email-password-reset-mysql-acceptance-plan.md) có diff/gates. Chưa có migration APPLIED receipt; không suy luận receipt từ tồn tại bảng ở database Dev.

## 6. Đối chiếu lịch sử Google / Support / Rank / History

| Migration | Baseline đáp ứng | Còn khác/thiếu | Quyết định |
|---|---|---|---|
| 20261104_google_password_nullable.sql | password_hash VARCHAR(255) nullable | Không thiếu phần này | SATISFIED_BY_BASELINE, không cần ALTER lại |
| 20261104_google_support.sql | user_auth_providers đầy đủ types/unique/FK; Support added columns/FK; events/grants và indexes đúng | support_conversations.version = BIGINT NULL DEFAULT NULL, trong migration là BIGINT NOT NULL DEFAULT 0. FK generated names khác nhưng endpoints/actions tương đương | PARTIAL_HISTORICAL_MATCH; không rerun non-idempotent CREATE/ADD. Quyết định delta version riêng |
| 20261110_hoang_rank_match.sql (**deleted**, đọc HEAD) | 4 canonical columns; Match prerequisites/8 FK/unique/schedule index; ranks columns/unique/FK/leaderboard index | Fresh-CREATE defaults/CHECK khác như dưới; branch existing-table preflight không yêu cầu sửa chúng | EXISTING_SCHEMA_PREFLIGHT_COMPATIBLE_OFFLINE, không chứng minh migration đã chạy. Không restore/rerun mù |
| 20261110_hoang_match_participant_fks.sql (**deleted**, đọc HEAD) | Hai relation signed BIGINT NOT NULL, parent PK, indexes và FK có sẵn, names đúng | Orphan/data checks không kiểm chứng từ structure-only | STRUCTURAL_REQUIREMENTS_SATISFIED; không cần thêm FK. Live orphan check còn pending nếu chọn nguồn có data |

**Drift chính xác của user_sport_ranks so nhánh CREATE mới trong migration Rank:**

- `rating_points`, `ranked_matches`, `wins`, `losses`, `draws`: INT NOT NULL, **không DEFAULT**; canonical fresh SQL DEFAULT 0.
- `rank_tier`: VARCHAR(30) NOT NULL, **không DEFAULT**; canonical fresh SQL DEFAULT 'IRON'.
- `created_at`: DATETIME(6) NULL DEFAULT NULL; canonical fresh SQL NOT NULL DEFAULT CURRENT_TIMESTAMP(6).
- Thiếu CHECK `chk_rank_nonnegative (rating_points >= 0)` trong baseline. Current JPA không khai báo CHECK này; điều đó không làm schema validate trở thành constraint test.
- Hai rank FK dùng generated names `FK1aw9wr8cqdfn62c9hfa8hx7vw` và `FK7o7uguh4exws50b0g42u14lje`, khác `fk_rank_sport`/`fk_rank_user` của fresh SQL; hành vi/endpoints/index tương đương, không cần đổi tên.

Nhánh existing-table của migration lịch sử chủ ý giữ defaults/checks/data, nên các khác biệt này **không tự chứng minh migration bị lỗi hoặc chưa chạy**. Ngược lại không thể tuyên bố exact historical DDL match. Cũng không có bằng chứng xác định Hibernate hay ai đã tạo schema; chỉ thấy hình thái phù hợp current mapping phần core.

## 7. Delta đề xuất với preflight — không chạy

Không cần sửa source database `sporthub_j2ee` hoặc Dev. Đề xuất giữ artifact core sát export, tách **optional historical-contract alignment** thành patch riêng trên Email target sau backup/restore, approval và dừng writers. Không tự đổi JPA/module Support/Rank trong lượt này. Owner có thể chấp nhận existing-schema policy của Rank thay vì đồng nhất defaults; quyết định phải ghi manifest trước acceptance. Support version nullable cần ưu tiên kiểm tra khi có data: NULL version có thể không đáp ứng optimistic locking như kỳ vọng; structure-only không cho biết có NULL rows thật hay không.

SQL dưới là **proposal để review**, không phải migration đã được MySQL validate. Chỉ áp dụng trên **hai bảng target còn rỗng**; có data/partial state/different metadata thì dừng, không UPDATE/backfill hoặc ép marker. Trước khối này phải đối chiếu full 24-table manifest, exact definitions của version/rank kể trên, CHECK name collision toàn schema, backup/restore evidence và writers. Không đổi cờ FK/unique.

```sql
-- Chọn Email target qua client UI; owner xác minh localhost:3306/server UUID.
-- Hai biến sau chỉ được owner đặt khi evidence/approval đã đạt:
-- @sporthub_email_baseline_server_uuid = UUID đã review
-- @sporthub_email_delta_ack = 'BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED'
SET @email_delta_guard=IF(
  BINARY DATABASE()=BINARY 'sporthub_j2ee_email_testing'
  AND @@port=3306 AND VERSION() REGEXP '^8[.]0[.]46([.-]|$)'
  AND BINARY @@server_uuid=BINARY COALESCE(@sporthub_email_baseline_server_uuid,'')
  AND @@foreign_key_checks=1 AND @@unique_checks=1
  AND COALESCE(@sporthub_email_delta_ack,'')='BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED'
  AND (SELECT COUNT(*) FROM information_schema.tables
       WHERE table_schema=DATABASE() AND table_name IN ('support_conversations','user_sport_ranks')
         AND table_type='BASE TABLE' AND engine='InnoDB')=2
  AND EXISTS(SELECT 1 FROM information_schema.columns
       WHERE table_schema=DATABASE() AND table_name='support_conversations'
         AND column_name='version' AND column_type='bigint'
         AND is_nullable='YES' AND column_default IS NULL AND extra='')
  AND NOT EXISTS(SELECT 1 FROM information_schema.table_constraints
       WHERE constraint_schema=DATABASE() AND LOWER(constraint_name)='chk_rank_nonnegative')
  AND (SELECT COUNT(*) FROM information_schema.columns
       WHERE table_schema=DATABASE() AND table_name='user_sport_ranks'
         AND column_default IS NULL AND extra=''
         AND ((column_name IN ('rating_points','ranked_matches','wins','losses','draws')
                 AND column_type='int' AND is_nullable='NO')
           OR (column_name='rank_tier' AND column_type='varchar(30)' AND is_nullable='NO')
           OR (column_name='created_at' AND column_type='datetime(6)' AND is_nullable='YES')))=7
  AND NOT EXISTS(SELECT 1 FROM support_conversations)
  AND NOT EXISTS(SELECT 1 FROM user_sport_ranks),
  'DO 0','SELECT CAST(''STOP: unapproved/wrong/occupied/drifted target'' AS JSON)');
PREPARE email_delta_check FROM @email_delta_guard;
EXECUTE email_delta_check;
DEALLOCATE PREPARE email_delta_check;
-- Client PHẢI stop-on-error; không --force. DDL commits riêng, không rollback toàn khối.
ALTER TABLE support_conversations MODIFY COLUMN version BIGINT NOT NULL DEFAULT 0;
ALTER TABLE user_sport_ranks
  ALTER COLUMN rating_points SET DEFAULT 0,
  ALTER COLUMN ranked_matches SET DEFAULT 0,
  ALTER COLUMN wins SET DEFAULT 0,
  ALTER COLUMN losses SET DEFAULT 0,
  ALTER COLUMN draws SET DEFAULT 0,
  ALTER COLUMN rank_tier SET DEFAULT 'IRON',
  MODIFY COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  ADD CONSTRAINT chk_rank_nonnegative CHECK (rating_points >= 0) ENFORCED;
```

Rerun patch này sẽ bị guard chặn vì metadata đã khác; không quảng cáo idempotency của proposal. Sau mỗi DDL phải lưu SHOW CREATE/receipt/checksum; partial commit cần reviewed forward recovery. Nếu chỉ chọn sửa Support hoặc chỉ thêm Rank CHECK, cần tách artifact/preflight tương ứng trước khi chạy, không chọn vài dòng tùy ý. Những thay đổi này không tính lại Elo/history và không đổi K=32, nhưng tightening constraints/defaults vẫn cần owner duyệt. **Bắt buộc cho current mapping là Password Reset migration; historical alignment không được giả là prerequisite JPA bắt buộc.**

## 8. Artifact structure-only đã chuẩn bị để review

[20261116_email_core_structure.reviewed.sql](../database/baselines/20261116_email_core_structure.reviewed.sql) — **OFFLINE REVIEWED / NOT EXECUTED / NOT APPROVED FOR IMPORT**.

SHA-256: `768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C`.

- Tạo từ đúng dump có checksum mục 1: **24 CREATE TABLE**, giữ mọi column/type/nullable/default, PK/UNIQUE/index/CHECK và table charset/collation; giữ Support/Rank drift để không sửa nghiệp vụ lẫn vào bước export normalization.
- Chuyển **47 FK** ra 47 ALTER sau khi mọi parent/PK đã tồn tại; giữ tên/columns/parents/actions. Giải quyết thứ tự alphabetic của dump khi FK checks bật, kể cả Match self-reference. Không tạo thiếu FK hoặc bật cờ để vượt lỗi.
- Bỏ 24 DROP, wrapper session cũ, snapshot counter AUTO_INCREMENT=N; giữ identity AUTO_INCREMENT trên 22 id. Session charset đặt utf8mb4 thay utf8 header cũ.
- Không CREATE DATABASE, USE, DML, routine/event/trigger/DEFINER, cross-schema business references, FK/unique disabling, IF NOT EXISTS hoặc reset tables/seed tracking tables.
- Có gate trước CREATE: exact Email database, port/version/server UUID do owner review, FK/unique=1, strict SQL mode, schema trống cả table/view/routine/event/trigger, acknowledgment writers stopped. Chỉ đọc information_schema; không tạo helper procedure. Server UUID/ack là gate operator, không phải tự chứng minh approval/backup. Metadata privilege có thể không cho nhìn đủ objects; phải xác minh quyền/empty-target inventory ngoài script.
- Dynamic guard fail bằng invalid JSON; client **stop on first error là bắt buộc**. Không chạy nhiều imports đồng thời; guard kiểm tra empty tại một thời điểm, không thay lock/dừng writer. Không rerun artifact lên schema một phần; dừng đối soát, không tự DROP/recreate.

Đã kiểm tra text inventory của artifact và tính bảo toàn qua so sánh ngược từng CREATE/FK/column/index/CHECK với source. Chưa dùng MySQL parser/server để chấp nhận syntax hay behavior, chưa có restore proof. Artifact là đề xuất cụ thể để owner review, **không phải SQL đã nghiệm thu**.

Trình tự sau approval: CREATE Email schema utf8mb4/utf8mb4_0900_ai_ci (chưa chạy) → import artifact → full physical metadata compare → backup/restore rehearsal riêng → quyết định historical delta → đổi guard Password Reset rồi apply/rerun → native constraints/concurrency fixtures/cleanup → Hibernate validate toàn current mapping, Auth/Support/Rank regression. Nếu dùng data fixture trước migration để chứng minh preservation, cần approval DML/ownership riêng; không lấy dữ liệu thật hoặc `sh_dev_seed_rows` từ Dev.

## 9. Hibernate validate trước/sau migration

| Trạng thái | Đánh giá có evidence |
|---|---|
| Baseline gốc, current branch, reset flag=false | **Dự kiến FAIL** vì thiếu version + hai mapped tables; feature flag không loại entities khỏi mapping |
| Baseline chỉ đối chiếu core 24 và bỏ đúng reset/version mới | **OFFLINE COMPATIBLE** theo metadata source mới biên dịch; không phải live validate đã chạy |
| Baseline + chỉ Password Reset canonical business DDL | Không còn missing table/column đã xác định ở mapping; **dự kiến phù hợp**, nhưng MySQL JDBC metadata/validate chưa chạy. Guard cũ đang sai đích nên chưa thể apply bản hiện tại |
| Baseline + optional historical delta + Password Reset | Core definitions chặt hơn ở version/Rank như migration lịch sử; cần review quyết định và live checks riêng, chưa chạy |

Hibernate validate không chứng minh mọi DEFAULT/CHECK/FK/index/action/collation đúng. Dù sau này startup PASS vẫn phải kiểm full SHOW CREATE và behavioral tests. Không dùng main để kiểm tra chỉ đọc: seeders ghi dữ liệu; không đổi datasource hoặc dùng ddl-auto=create/update để sửa baseline.

## 10. Verification đã chạy và blocker

| Kiểm tra | Kết quả thực tế |
|---|---|
| Git/source/export read + checksum | DONE, đọc đủ file; branch đúng, 11 deletions giữ nguyên |
| Export inventory/security scan | PASS_OFFLINE: 138 statements được phân loại, không có data/cross-schema business SQL; raw dump chưa an toàn import nguyên bản |
| Fresh Entity/enums compile phục vụ metadata | PASS sau compile riêng ngoài sandbox; JDK ZipFS AccessDenied xuất hiện ở sandbox, không sửa source để né |
| Offline Hibernate model build | PASS: 26 mappings, provider từ chối JDBC, không main/DB/env |
| Core comparison | 24 bảng/220 existing columns: type/nullability/PK/unique/index/FK match sau chuẩn hóa có ghi rõ; thiếu đúng 3 đối tượng bắt buộc nêu ở mục 5 |
| Artifact text/semantic preservation checks | PASS_OFFLINE, 24 CREATE/47 FK ALTER; không execute |
| Evidence/links/whitespace | 33 Entity/enum source hashes khớp thời điểm compile; 21 relative links tồn tại; diff/new-file whitespace checks PASS; migration Password Reset checksum giữ nguyên |
| Full Maven/backend/frontend regression | **NOT RERUN** lượt này, không sửa runtime code. Không gọi compile metadata là mvn clean verify |
| MySQL syntax/metadata/constraints/orphans/concurrency | **NOT RUN / BLOCKED**: lượt này cấm kết nối/thực thi SQL |
| Backup/restore/import/migration/Hibernate JDBC validate | **NOT RUN / BLOCKED**: cần exact approvals và evidence |

Evidence ignored local: `.audit-local/email-schema-baseline/` gồm công cụ Java/Node offline, class output, dependency copies, jpa-metadata/comparison/artifact-check JSON. Bản inventory được đưa vào docs để report không phụ thuộc duy nhất vào local tools. Không lưu raw backup, `.env`, secret hay account rows trong artifacts. Compile helper lỗi ban đầu đã sửa; compile cuối ngoài sandbox exit 0 và metadata run exit 0. Không có Maven BUILD SUCCESS mới được tuyên bố.

Files thêm trong lượt: báo cáo này, reviewed SQL đề xuất và inventory JSON. Kế hoạch trước và README được cập nhật liên kết/trạng thái baseline cụ thể; không sửa migration Password Reset, Entity, config, DBML, database nguồn/đích hoặc file đang bị xóa.

**Quyết định:** chấp nhận `sporthub_j2ee_structure.sql` là **ứng viên core baseline đã kiểm tra offline**, không còn blocker thiếu file/quyền đọc hoặc chỉ biết tên bảng. Chưa chấp nhận nguyên dump để import, chưa xác nhận exact historical migration equivalence, chưa tuyên bố Phase 2.5/MySQL acceptance DONE. Các gate còn lại là owner duyệt artifact/CREATE/import và quyết định drift, backup/restore thật, đổi target guard được review, opt-in MySQL acceptance và live Hibernate validate. Database Rank Seasons tuyệt đối không thay đổi; Phase 3 chưa bắt đầu.

## 11. Stage A — core import readiness, chưa cấp phép DDL

### 11.1 Quyết định baseline và trạng thái mới

Owner đã **phê duyệt lựa chọn** `sporthub_j2ee` làm nguồn core và artifact reviewed cho `localhost:3306/sporthub_j2ee_email_testing`. Đây **chưa phải approval CREATE/import**. Những mục 1–10 là evidence lượt baseline review trước; Stage A bổ sung kiểm tra MySQL **chỉ đọc** dưới đây. Chưa chạy Password Reset, delta Support/Rank, Hibernate validate live, import hoặc CREATE.

Kiểm tra lại branch `feat/email-notifications`, status và đủ 11 deletions giữ nguyên. Reviewed artifact SHA-256 vẫn:

```text
768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C
```

Kiểm tra ngược source clauses và hash 33 Entity/enum vẫn PASS. Đã đọc lại guard/full artifact: 24 CREATE TABLE + 47 FK ALTER; không DROP/TRUNCATE, business DML, FK/unique disabling, DEFINER, routine/trigger/event, CREATE DATABASE hoặc USE. Business tables/references đều không qualified; các reference qualified duy nhất là **information_schema chỉ đọc** cho guard. Tên database nguồn trong header là provenance comment, không phải statement có thể ghi nguồn. Artifact giữ nguyên bytes/checksum; không đổi guard migration Password Reset.

### 11.2 Evidence MySQL read-only thực sự đã chạy

CLI MySQL **8.0.46** có sẵn; process không có DB access variables (chỉ kiểm tra presence, không đọc/in giá trị). mysql_config_editor trong sandbox lỗi access violation; chạy lại ngoài sandbox chỉ lọc tên login-path cho thấy **không có login-path**, exit 0, không in raw config/credential. Không lấy password từ Workbench/vault/config/temp file hoặc `.env`.

Dùng skill computer-use trên **phiên Workbench đang kết nối sẵn**, mở tab SQL riêng `SQL File 3`, chỉ chạy SELECT metadata và phép thử SELECT lỗi an toàn. Session pane xác minh **Host localhost, Port 3306, MySQL Community Server 8.0.46**; connection dùng root@localhost, không phải bằng chứng cấp quyền ghi. Không thao tác authentication dialog hoặc đổi setting security.

| Check read-only | Giá trị quan sát |
|---|---|
| Server hostname | DESKTOP-RCV23VL |
| Server UUID | **24841f12-98af-11f1-b17e-047c16aa0506** |
| MySQL / port | **8.0.46 / 3306** |
| COUNT information_schema.schemata tên Email | **0**: `sporthub_j2ee_email_testing` chưa tồn tại |
| Metadata visibility | SHOW DATABASES privilege count **1** cho current account; không dựa vào zero rows của account không thấy đủ schema |
| FK / UNIQUE checks | **1 / 1** |
| Strict mode enabled | **1** (STRICT_TRANS_TABLES hoặc STRICT_ALL_TABLES) |
| Evidence cuối | **2026-11-16 12:06:10 UTC = 19:06:10 UTC+07** |

Chưa có chứng cứ mới mọi writer đã dừng; phải xác nhận lại trước thao tác ghi. Metadata vắng schema là snapshot, không bảo đảm tên vẫn trống sau approval. Không query account rows/password hashes hoặc dữ liệu source/Rank Seasons. Không thay đổi selected schema bằng USE trong lượt read-only.

Đã chuẩn bị [preflight chỉ đọc Stage A](../database/baselines/20261116_email_core_stage_a_preflight_readonly.sql) để lặp kiểm tra trước CREATE và sau CREATE/trước import. File có thêm counts sessions/transactions/object inventory; **toàn bộ file mới này chưa chạy**, không coi các query chưa chạy là PASS. Các query SELECT tương ứng server/schema/visibility/strict-mode ở trên đã chạy qua UI.

### 11.3 Fail-closed và stop-on-error

Artifact kiểm target chính xác bằng BINARY DATABASE(), version 8.0.46, port, expected server UUID, FK/unique=1, strict mode, empty object inventory và ack. Thiếu/NULL biến UUID/ack hoặc sai target sẽ chọn câu CAST invalid JSON trước CREATE. Không có helper DDL trước guard. Dù vậy SQL error **không tự hủy những statement phía sau nếu client tiếp tục**. Vì vậy guard + client stop-on-error + không skip/chạy riêng đoạn CREATE là một cơ chế chung, không gọi riêng file SQL là sandbox không thể vượt.

Đã chạy phép thử **chỉ SELECT** trên cùng Workbench:

```sql
SELECT CAST('STAGE_A_EXPECTED_READ_ONLY_GUARD_FAILURE' AS JSON);
SELECT 'STAGE_A_SENTINEL_MUST_NOT_RUN' AS stop_on_error_sentinel;
```

Workbench dừng tại **Error 3141 (invalid JSON)**, action output chỉ có statement đầu, không chạy sentinel/không có result sentinel. Đây là **PASS_NATIVE cho cơ chế phát lỗi và stop-on-error của phiên UI hiện hành**, không phải chạy guard hoặc DDL của artifact. Một SELECT visibility ban đầu bị lỗi syntax 1064 do dấu ngoặc; đã sửa, chạy lại trả 5 evidence rows như mục 11.2. Không che lỗi ban đầu hoặc tính lỗi dự kiến là migration failure.

Client `mysql --no-defaults --help` xác nhận --execute tắt --force/history, --force cho phép tiếp tục, reconnect mặc định bật. Không tìm thấy `--abort-source-on-error` trong client 8.0.46 này; không hướng dẫn dùng cờ không có hoặc coi nested SOURCE là stop-on-error đã được chứng minh. Nếu chuyển client phải chứng minh lại bằng SELECT/sentinel trên client đó trước DDL. Xem [MySQL client options](https://dev.mysql.com/doc/refman/8.0/en/mysql-command-options.html).

**Đường thực hiện đề nghị là SQL Editor Workbench đã kiểm tra**, bật/xác minh Query → Stop Script Execution on Errors; không dùng Data Import wizard vì session mới có thể mất user variables; không dùng --force, continuation sau error hoặc auto-reconnect trong khi thực thi. Nếu mất kết nối, coi kết quả DDL chưa biết, dừng kiểm kê, không reconnect rồi chạy tiếp mù. Trước import lặp read-only error/sentinel; nó chỉ chứng minh setting tại thời điểm thử, không thay việc giám sát execution thật.

### 11.4 Lệnh CREATE và import chính xác — proposal, CHƯA CHẠY

Sau **một approval Stage A cuối cùng** và preflight lặp lại khớp server/schema vắng, checksum unchanged, writers/DDL có thể trỏ Email đã dừng, không main/seeders hoặc ddl-auto create/update:

```sql
CREATE DATABASE sporthub_j2ee_email_testing
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

Không IF NOT EXISTS. Nếu lỗi database exists: dừng và đối soát, không dùng schema xuất hiện ngoài dự kiến. CREATE chưa chạy trong lượt này.

Sau CREATE thành công, chỉ đọc metadata để xác minh schema đúng charset/collation và **0 table/view/routine/event/trigger**, không session/transaction khác có thể ghi Email; kiểm quyền metadata đầy đủ và owner xác nhận writers stopped. Không cần/không thể backup database Email chưa tồn tại. Stage A bảo toàn raw structure export/checksum + reviewed artifact/inventory và không có business data; **không ghi restoreVerified=true**. Backup/restore target core sẽ là bước riêng trước các delta/Password Reset/fixture data, không được cấp phép tạo restore schema bởi approval Stage A này.

Trong tab SQL Editor import riêng, cùng connection đã xác minh, thêm preamble dưới vào **buffer chưa lưu**, rồi toàn bộ bytes/nội dung reviewed artifact ngay sau nó. Repo artifact không sửa; preamble là các lệnh session bổ sung được trình duyệt rõ ở đây. Không dùng biến lấy tự động từ @@server_uuid để che việc đổi server; literal là evidence đã review. Không đặt ack trước khi điều kiện thật đạt.

```sql
USE sporthub_j2ee_email_testing;
SET @sporthub_email_baseline_server_uuid='24841f12-98af-11f1-b17e-047c16aa0506';
SET @sporthub_email_baseline_ack='EMPTY_EMAIL_SCHEMA_REVIEWED_WRITERS_STOPPED';
-- Tiếp ngay sau: TOÀN BỘ 20261116_email_core_structure.reviewed.sql,
-- checksum 768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C.
```

Trước execute, kiểm buffer gồm đúng preamble + nguyên artifact, không raw dump hoặc historical migration. Chạy **cả batch từ đầu**, stop-on-first-error; không chỉ chọn CREATE/FK và bỏ guard. Xác minh tab không reconnect/đổi session sau SET. File artifact thực hiện thêm SET session guard/PREPARE/EXECUTE/DEALLOCATE/SET NAMES và 71 business DDL statements; không DML/seed. Execution log không phải một transaction receipt tự động: lưu time, server UUID, artifact hash, first/last successful statements, errors và post-checks.

### 11.5 Checklist hậu import — CHƯA CHẠY

[SQL hậu import chỉ đọc](../database/baselines/20261116_email_core_stage_a_postimport_readonly.sql) đã chuẩn bị, **chưa chạy**. Chỉ gọi sau import đã được phép; thiếu schema/table phải dừng thay vì tự tạo. Mọi COUNT(*) business đều qualify đúng `sporthub_j2ee_email_testing`, không đọc source/Rank data.

- [ ] DATABASE() = sporthub_j2ee_email_testing; host/port/version/UUID khớp mục 11.2; FK=1, UNIQUE=1, strict mode còn bật.
- [ ] Database charset/collation utf8mb4/utf8mb4_0900_ai_ci; **24 BASE TABLE**, không view/routine/event/trigger, mọi table InnoDB và collation đúng.
- [ ] **220 columns**, tên/type/signedness/length/precision/nullable/default/generated/identity theo inventory, không chỉ tổng count. 22 identity columns, không giữ source counter snapshots.
- [ ] **24 PK, 16 UNIQUE, 40 nonunique indexes, 47 FK, 2 ENFORCED CHECK**. So full definitions, order/prefix/visibility, child/parent schema/type, ON DELETE/UPDATE; NO ACTION/RESTRICT là tương đương InnoDB. Không tạo thêm index nếu FK đã có supporting left prefix.
- [ ] Hai CHECK vẫn là court_prices/court_schedules day range; không giả Rank CHECK đã có. FK không tham chiếu schema khác, đủ hai FK History và 8 FK Match; canonical Match names đúng.
- [ ] Lấy **SHOW CREATE TABLE từng bảng trong đủ 24 tên** từ inventory, qualify target rõ; so nguyên definitions/CHECK expressions/engine/collation với artifact. Metadata generated FK/index representation có thể chuẩn hóa, không bỏ khác biệt constraint.
- [ ] **Exact COUNT(*) cả 24 bảng đều 0**, tổng 0; không TABLE_ROWS estimate, không fixtures/seeders/users thật. Tên table inventory exact match, không thêm sh_dev_seed_rows/reset/Season tables.
- [ ] credential_version và hai reset tables **chưa tồn tại như dự kiến Stage A**, chưa apply delta/migration hoặc chạy app. Không yêu cầu current-app Hibernate validate PASS ở giai đoạn core này.
- [ ] Lưu evidence/checksum/log, phân biệt import successful, semantic post-checks PASS và constraint behavior NOT RUN. Không tuyên bố backup/restore/MySQL OTP acceptance xong.

### 11.6 Recovery và drift

| Trạng thái lỗi | Cách xử lý được đề nghị |
|---|---|
| Sai checksum/server, thiếu ack/strict mode, preflight trước CREATE fail | Không ghi gì; sửa đầu vào/approval rồi recheck. Artifact thay bytes cần review lại, không dùng checksum cũ |
| CREATE bị permission denied và xác minh schema vẫn vắng | Có thể thử lại sau khi owner xử lý quyền, không tự GRANT; recheck approval/host và tên vắng |
| CREATE thành công, guard import fail và chứng minh 0 objects | Chỉ có database rỗng đã tạo; có thể sửa session/client prerequisite rồi rerun nguyên artifact dưới cùng approval nếu scope/evidence không đổi |
| Có từ 1 CREATE TABLE thành công trở đi, FK ALTER lỗi, timeout/mất kết nối không rõ kết quả | **PARTIAL DDL / STOP**. MySQL implicit commits, không whole-script ROLLBACK. Giữ schema và logs, inventory SHOW CREATE/counts/constraints; không chạy lại artifact vì empty guard sẽ từ chối |
| 24 tables đủ nhưng FK/index/CHECK thiếu hoặc post-check mismatch | Chưa nghiệm thu. Chuẩn bị forward recovery chỉ phần thiếu, có preflight và approval riêng; không ép marker/đánh dấu PASS |
| Cần hủy/tạo lại target hoặc restore đè | **Không thuộc approval Stage A**. Cần owner duyệt destructive recovery riêng; không DROP/recreate, không tắt FK/UNIQUE để tiếp tục |

**Drift policy Stage A:** nhập nguyên core definitions đã review, **không sửa Support version và Rank defaults/CHECK**. Các điểm này khớp current JPA (Support @Version Long nullable; Rank không khai báo database defaults/check), không phải blocker để import core trống. Historical-contract alignment là tùy chọn cần quyết định/patch riêng sau backup/restore; review NULL version behavior và Rank nonnegative protection trước ghi nghiệp vụ, không bỏ qua vì Hibernate validate có thể PASS. Thiếu credential_version/hai reset tables là **bắt buộc xử lý trước current app**, nhưng thuộc bước Password Reset sau Stage A. Không chạy non-idempotent Google/Support hoặc restore hai migration bị xóa để làm import này.

### 11.7 Readiness checklist và một approval gate

- [x] Branch/status và 11 deletions giữ nguyên; baseline selection được owner chấp thuận.
- [x] Artifact checksum nguyên vẹn; scan/no-DML/no-destructive/no-other-business-schema và source-preservation checks PASS_OFFLINE.
- [x] Live read-only Workbench: đúng localhost:3306/8.0.46/UUID; target chưa tồn tại, visibility đủ; FK/UNIQUE/strict checks đạt tại snapshot.
- [x] Native SELECT invalid-JSON test làm Workbench dừng trước sentinel; chưa chạy artifact guard/DDL.
- [x] Exact CREATE/preamble/import procedure, post-check SQL và recovery scope đã chuẩn bị.
- [x] Hai file Stage A mới qua whitelist offline: preflight 10 SELECT statements, hậu import 9 SELECT statements; exact-count query bao phủ đủ 24 table names. Semantic-preservation/source-hash checks và git/new-file whitespace checks đạt; 23 relative links trong bộ docs kiểm tra tồn tại. Không chạy toàn file SQL mới.
- [ ] Owner phê duyệt **thực thi Stage A**; xác nhận writer/DDL cho Email đã dừng ở thời điểm thực hiện.
- [ ] Rerun checksum/server/absence/visibility/error-stop checks ngay trước CREATE; verify empty schema ngay trước import.
- [ ] CREATE/import + hậu kiểm 24/220/47 và full metadata/0 rows thực sự thành công.

**Trạng thái cuối lượt Stage A readiness: READY FOR APPROVAL; DDL/IMPORT NOT RUN.** Files thay đổi: audit này và hai SQL chỉ đọc Stage A mới; artifact/inventory/source/migration/config giữ nguyên. Không rerun Maven/frontend vì không đổi runtime; không công bố MySQL import/constraint tests PASS.

**Approval duy nhất cần owner:** cho phép CREATE `sporthub_j2ee_email_testing` trên **localhost:3306**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, charset/collation nêu trên; session preamble + import đúng artifact SHA-256 **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C** gồm **24 CREATE TABLE + 47 FK ALTER**, rồi hậu kiểm chỉ đọc. Điều kiện bắt buộc: checksum/server unchanged, tên target vắng trước CREATE/đích trống trước import, writer/DDL Email dừng, stop-on-error verified, FK/UNIQUE/strict mode bật, không reconnect/chạy tiếp sau lỗi. Recovery được phép chỉ kiểm kê/giữ evidence; partial DDL phải dừng và trình forward fix, **không tự DROP/recreate/restore đè**. Approval không bao gồm delta Support/Rank, backup/restore schema khác, Password Reset, fixture DML, dữ liệu source/Rank hoặc chạy application.

## 12. Stage A — kết quả preflight sau approval có điều kiện

### 12.1 Quyết định dừng

Owner đã duyệt exact host/UUID/artifact/checksum và các thao tác Stage A, kèm điều kiện **dừng trước ghi nếu trạng thái database/writer không đúng**. Không yêu cầu phê duyệt lại phạm vi cũ; approval được ghi nhận. Tuy nhiên snapshot preflight mới khác readiness: **schema Email đã tồn tại trước khi agent chạy bất kỳ DDL nào trong lượt thực hiện**. Do đó dừng theo điều kiện đã duyệt, không diễn giải approval CREATE-if-absent thành quyền tiếp nhận schema đã xuất hiện ngoài quy trình.

**Trạng thái cuối lượt: BLOCKED / STOPPED BEFORE DDL; Stage A chưa hoàn tất.** Không phải partial import do agent; chưa có statement CREATE/ALTER/import nào của agent được gửi tới server.

### 12.2 Evidence đã kiểm tra lại

| Preflight | Kết quả thực tế |
|---|---|
| Branch | feat/email-notifications |
| Working tree | Giữ nguyên các thay đổi trước, **11 tracked deletions** còn nguyên |
| Artifact SHA-256 | **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C**, đúng approval |
| Artifact/source checks | PASS_OFFLINE: 24 CREATE/47 FK ALTER, không destructive/data SQL; source-preservation/source hash checks giữ nguyên |
| Connection | Phiên Workbench đang mở, Session pane: **localhost:3306**, MySQL 8.0.46 |
| Server UUID live | **24841f12-98af-11f1-b17e-047c16aa0506**, đúng approval |
| schema_name Email count | **1 — FAIL so với điều kiện target chưa tồn tại** |
| Charset/collation schema Email | **utf8mb4/utf8mb4_0900_ai_ci** |
| Email tables + views | **0** |
| Email routines / events / triggers | **0 / 0 / 0** |
| Other sessions chọn Email schema | **1**, chưa xác định command/identity/role của session đó |
| Other transactions gắn session chọn Email | **0** tại snapshot; không phải chứng minh mọi writer đã bị ngăn ghi |
| FK / UNIQUE checks | **1 / 1** |
| Strict mode enabled | **1** |
| Timestamp server UTC | **2026-11-16 12:33:39 UTC**, tương ứng **19:33:39 UTC+07** |

Query thực tế là **một SELECT UNION ALL trả 15 evidence rows**, chỉ đọc server variables và information_schema, không USE/SET hoặc đọc business/account rows. Mở tab query mới `SQL File 4`, không sửa hoặc chạy các tab DDL/schema editor đang có. UI cũng hiển thị schema Email trước truy vấn; kết luận dựa trên SELECT metadata, không chỉ cây schema có thể cache. Không khẳng định ai hoặc công cụ nào đã tạo schema.

Session khác có thể là idle Workbench/admin hoặc writer; **count 1 không tự chứng minh writer hoạt động**, nhưng chưa đủ điều kiện kết luận writer gate đạt. Không tự KILL session, REVOKE/GRANT, đổi global read-only hoặc dừng service để ép gate PASS. Kết quả network/process inspection local không đủ xác định writer ownership và không được dùng thay bằng chứng MySQL/operator quiescence.

Evidence tổng hợp local (ghi rõ transcribed từ result grid, không giả JDBC automated capture): `.audit-local/email-schema-baseline/stage-a-execution-preflight-20261116.json`. Tool transcript có 15-row result grid và action output SELECT thành công. Các file SQL preflight/hậu import đã chuẩn bị trước vẫn giữ nguyên; không tuyên bố đã chạy toàn bộ hai file đó chỉ vì một combined metadata SELECT đã chạy.

### 12.3 Các bước không chạy và recovery

| Bước | Trạng thái |
|---|---|
| Approval Stage A | RECEIVED_CONDITIONAL |
| Recheck checksum/server/schema | DONE; **target-state mismatch** |
| Writer/DDL exclusivity | **NOT ESTABLISHED**, một session khác chọn target |
| Fresh stop-on-error test lượt execution | NOT RERUN: dừng ngay sau preflight fail, trước mọi ghi. Kết quả SELECT 3141/sentinel ở readiness là evidence trước đó, không tính là fresh execution check |
| CREATE DATABASE | **NOT RUN** bởi agent; schema có sẵn trước lượt |
| Session preamble + reviewed artifact import | **NOT RUN** |
| 24-table/220-column/47-FK/0-row hậu kiểm | **NOT RUN / NOT APPLICABLE YET**; target đang 0 objects, không phải imported baseline PASS |
| Password Reset / Support-Rank delta / fixture / backup-restore / Gmail / feature enable | **NOT RUN**, ngoài approval |

Không có DDL agent để rollback. Giữ nguyên schema Email hiện hữu và mọi database nguồn/Rank/restore cũ; không DROP/recreate, không chỉnh charset/collation hoặc tạo tables để tiếp tục. Không mở Stage B. Maven/frontend không rerun vì lượt này chỉ kiểm tra readonly và cập nhật audit, không sửa runtime/config.

### 12.4 Điều kiện để tiếp tục trong lượt sau

Owner cần đối soát nguồn gốc và **chấp thuận sử dụng schema Email rỗng đã tồn tại** nếu đây là trạng thái mong muốn; approval ban đầu yêu cầu dừng khi state thay đổi nên agent không tự bỏ qua. Đồng thời xác định session khác bằng metadata read-only (không query text/credential), xác nhận writers/DDL có khả năng ghi Email đã dừng trong cửa sổ import. Không dùng advisory lock hoặc snapshot 0 transactions để thay đảm bảo đó.

Sau khi được chấp thuận trạng thái mới và writer gate thực sự đạt, chỉ **bỏ bước CREATE nếu schema hiện hữu được owner tiếp nhận**, lặp checksum/UUID/charset/collation/empty inventory/visibility/stop-on-error rồi mới import **nguyên artifact đã duyệt**. Không yêu cầu hoặc tự thực hiện destructive recovery. Nếu state/bytes/server tiếp tục đổi, lại dừng. Lượt này kết thúc ở báo cáo preflight, không thực hiện điều chỉnh này.

## 13. Stage A — xác minh session và đề xuất tiếp nhận schema hiện hữu

### 13.1 Phạm vi được thực hiện

Theo yêu cầu tiếp theo của owner, lượt này **chỉ read-only metadata và đối chiếu client process**; chưa được phép import hoặc DDL. Kiểm tra lại branch feat/email-notifications, đủ 11 tracked deletions; checksum reviewed artifact không đổi. Không KILL/disconnect session, dừng service/process, GRANT/REVOKE, đọc `.env`/secret, thay datasource, commit/push/merge hoặc mở Stage B.

Trong tab Workbench mới `SQL File 5`, chạy SELECT metadata server/schema rồi query đúng **bảy trường PROCESSLIST**:

```sql
SELECT ID, USER, HOST, DB, COMMAND, TIME, STATE
FROM information_schema.PROCESSLIST
WHERE DB='sporthub_j2ee_email_testing'
  AND ID<>CONNECTION_ID()
ORDER BY ID;
```

Không SELECT *, INFO/query text, performance_schema statement history, connection credential hoặc nội dung business rows. PROCESSLIST query trả **1 row**:

| ID | USER | HOST | DB | COMMAND | TIME | STATE |
|---:|---|---|---|---|---:|---|
| **8** | root | **localhost:64412** | sporthub_j2ee_email_testing | **Sleep** | **107** | trống trên result grid |

TIME là snapshot, không phải tiêu chí cho phép bỏ qua session. Theo [MySQL Thread Command Values](https://dev.mysql.com/doc/refman/8.0/en/thread-commands.html), Sleep là chờ client gửi statement mới; không chứng minh connection không thể ghi, backend pool đã tắt, hay transaction đã đóng. Không dùng STATE trống để suy ra ownership hoặc quyền DDL.

### 13.2 Đối chiếu ownership bằng socket, không dựa vào Sleep

Đã đối chiếu local TCP socket có client port **64412**, remote MySQL port **3306**, trạng thái Established, với PID/process name. Chỉ đọc network/process identity, **không đọc process command line/environment hoặc credential**. Lần trong sandbox bị PermissionDenied; lần read-only ngoài sandbox thành công:

| Local endpoint | Remote endpoint | Owning PID | Process name |
|---|---|---:|---|
| **[::1]:64412** | **[::1]:3306** | **14656** | **MySQLWorkbench** |

Client port khớp HOST của PROCESSLIST, local loopback/server port khớp connection localhost:3306. Đây là bằng chứng cho **client process của kết nối được quan sát là MySQLWorkbench**. Không khẳng định nó là SQL editor/admin/autocomplete connection cụ thể, tab nào đã tạo nó, hoặc ai đã tạo database. PID/port/ID chỉ dùng cho snapshot này, phải đối chiếu lại nếu reconnect hoặc session thay đổi.

Workbench có thể dùng nhiều kết nối cho một connection tab; SQL query tabs có thể chia sẻ connection. Vì vậy một connection Workbench phụ là khả năng phù hợp evidence, nhưng chưa xác minh vai trò nội bộ của ID 8. Xem [Workbench Manage Server Connections](https://dev.mysql.com/doc/workbench/en/wb-manage-server-connections.html). Không suy luận từ một socket Workbench rằng không còn backend/pool khác có thể kết nối lại hoặc ghi bằng schema-qualified SQL từ default DB khác.

**Ownership của client process: VERIFIED_AT_SNAPSHOT. Writer/DDL quiescence: NOT ESTABLISHED.** Session root vẫn có thể gửi statement mới; chưa có xác nhận owner về toàn bộ writers/DDL có khả năng ghi Email trong cửa sổ import. Không xác minh quyền root chi tiết hoặc thay đổi quyền để ép gate đạt.

### 13.3 Database và artifact được kiểm lại

Metadata SELECT đầu batch trả 13 rows; sau đó chạy lại riêng SELECT đó để đọc/đối chiếu result, vẫn trả 13 rows. Evidence mới nhất **2026-11-16 12:42:42 UTC = 19:42:42 UTC+07**:

| Check | Kết quả |
|---|---|
| Endpoint Session pane | localhost:3306, MySQL 8.0.46 |
| Server UUID | **24841f12-98af-11f1-b17e-047c16aa0506** |
| Email schema count | **1**, schema hiện hữu |
| Charset/collation | **utf8mb4/utf8mb4_0900_ai_ci** |
| Tables/views, routines, events, triggers | **0 / 0 / 0 / 0** |
| FK checks, UNIQUE checks, strict mode | **1 / 1 / 1** |
| Artifact SHA-256 | **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C** |

Schema rỗng là inventory objects trống, không phải đã import 24 bảng với 0 rows. Không đọc data counts ở database nguồn/Rank. Không chạy lại artifact guard, session preamble, stop-on-error probe hoặc CREATE/ALTER. Native stop-on-error evidence tại mục 11 là lịch sử, phải recheck trước import sau này.

Evidence local được tổng hợp từ result grids/Session pane và output socket mapping, ghi rõ cách thu thập: `.audit-local/email-schema-baseline/stage-a-session-verification-20261116.json`. Không lưu password/hash/query text của các session khác; không lưu raw credential config. Hash/artifact và các file SQL hậu kiểm vẫn giữ nguyên.

### 13.4 Owner đóng đúng kết nối/tiến trình do mình kiểm soát

Các bước dưới là **hướng dẫn để owner thực hiện**, agent chưa đóng gì:

1. Trong đúng cửa sổ Workbench của localhost:3306, lưu các SQL scripts chưa lưu nếu cần. Đóng **connection tab `Local instance MySQL80` ở hàng trên cùng** bằng dấu x hoặc **File → Close Connection Tab**. Không chỉ đóng `SQL File 4/5` hoặc result tab: các tab SQL có thể dùng chung connection, đóng riêng tab chưa chắc disconnect ID 8. Nếu có prompt, owner tự quyết định lưu; không chạy Apply trên schema editor.
2. Đóng/disconnect các connection Workbench khác tới Email do owner mở nếu có. Không đổi default schema/USE sang database khác để làm PROCESSLIST filter hết row rồi coi writer đã dừng; cũng không cần tắt MySQL server, ảnh hưởng các database khác.
3. Nếu owner đang chạy backend hoặc công cụ migration có thể trỏ Email, owner dừng đúng run configuration/container/service do mình quản lý và tránh auto-restart trong cửa sổ import. Không dừng Java language server hoặc service MySQL chỉ vì thấy tên process Java/mysqld. Agent không tự stop/KILL/revoke.
4. Sau khi owner hoàn tất, mở lại **chỉ phiên operator dành cho kiểm tra/import** và chạy lại metadata/session query. Nếu cần authentication, owner tự đăng nhập, không gửi password. Agent sẽ đối chiếu IDs/socket lại; xác nhận mọi session được giữ thuộc operator import và không có writer ngoài phạm vi. Workbench có thể tạo connection quản trị phụ: không tự miễn gate chỉ vì cùng process/Sleep; phải nhận diện và được owner xác nhận vai trò operator, nếu không vẫn BLOCKED.
5. Owner xác nhận writers/DDL ngoài phiên operator đã dừng và không reconnect trong cửa sổ import. Kể cả query target trả 0 session khác, đó vẫn là snapshot và không phát hiện mọi cross-schema writer; cần đảm bảo operational này trước khi đặt ack.

Không cung cấp lệnh KILL hoặc thao tác hủy service tự động. Không có yêu cầu agent thay quyền MySQL để đạt exclusivity. Nếu owner không muốn đóng connection hiện hữu, cần xác định đầy đủ vai trò/ownership các connection operator và chốt cửa sổ độc quyền; không âm thầm hạ điều kiện writer gate của approval.

### 13.5 Phương án tiếp nhận Email schema đã tồn tại — CHƯA THỰC THI

Chỉ đổi bước triển khai **CREATE-if-absent → tiếp nhận schema hiện hữu đã xác minh rỗng**. Không chạy CREATE DATABASE, DROP/recreate hoặc ALTER charset/collation. Đây là baseline core schema rỗng, **không phải adoption marker của migration Password Reset/Season**. Không đặt migration receipt hoặc table comments để giả đã apply.

Giữ **nguyên bytes/hash artifact**, toàn bộ guard (exact DATABASE/UUID/version/port/FK/UNIQUE/strict/empty/ack), preamble cùng session, stop-on-first-error, cấm reconnect/chạy tiếp và partial-DDL recovery của mục 11. Giữ toàn bộ hậu kiểm 24 tables/220 columns/47 FK/24 PK/16 UNIQUE/40 nonunique indexes/2 ENFORCED CHECK/22 identity, full definitions và 24 exact row counts đều 0. Schema phải tiếp tục có count **1**, đúng charset/collation và 0 objects **ngay trước import**; file preflight cũ có ghi expected absent trước CREATE chỉ là đường tạo mới, không dùng assertion đó cho đường tiếp nhận hiện hữu.

Không tự sửa điều kiện artifact để bỏ gate. Drift Support/Rank giữ nguyên trong artifact; không chạy delta, Password Reset, fixtures, Gmail/feature, backup/restore hoặc Stage B. Nếu schema xuất hiện objects trước import hoặc không xác minh được writers thì dừng; nếu import sau này lỗi sau một DDL thì giữ nguyên trạng thái và trình reviewed recovery, không auto rerun/DROP.

### 13.6 Trạng thái và điều kiện phê duyệt cập nhật

- [x] Đọc PROCESSLIST đúng bảy trường, không query text: ID 8/root/localhost:64412/Sleep/107/STATE trống.
- [x] Client socket ownership khớp MySQLWorkbench PID 14656 tại snapshot, không phải kết luận dựa riêng vào Sleep.
- [x] Target hiện hữu vẫn rỗng, server/charset/collation/checksum đúng.
- [x] Đề xuất bỏ riêng CREATE và giữ nguyên guard/hậu kiểm/recovery; chưa thực thi.
- [ ] Owner xác nhận và duy trì cửa sổ writers/DDL stopped; nhận diện/đóng đúng session ngoài operator. **Gate này chưa đạt.**
- [ ] Recheck live metadata/IDs/socket/visibility/empty/stop-on-error sau khi owner xử lý.
- [ ] Chỉ sau các gate trên, trình owner xác nhận **import-only vào schema hiện hữu**, không CREATE DATABASE.

**Chưa yêu cầu xác nhận import ngay trong lượt này vì writer gate chưa đạt.** Khi đạt, approval cập nhật sẽ ghi rõ duy nhất `localhost:3306/sporthub_j2ee_email_testing`, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, artifact SHA-256 **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C**, session preamble + **24 CREATE TABLE/47 FK ALTER** và hậu kiểm read-only, **bỏ CREATE DATABASE**. Điều kiện: schema hiện hữu do owner tiếp nhận, đúng charset/collation/rỗng, writer/DDL ngoài operator dừng, mọi guard và stop-on-error đạt; partial DDL dừng, không DROP/recreate/ép PASS. Không tự coi đề xuất này là approval mới.

**Kết thúc lượt: BLOCKED — writer/DDL quiescence chưa xác minh; NO DDL/IMPORT.** Chỉ cập nhật audit và local evidence; không sửa runtime, reviewed artifact, migration, datasource hoặc 11 tracked deletions. Không chạy Maven/frontend tests cho lượt read-only này.

## 14. Stage A — phiên operator mới và approval import-only cuối cùng

### 14.1 Chỉ dẫn owner mới và giới hạn

Owner đã **chấp thuận tiếp nhận sporthub_j2ee_email_testing rỗng hiện hữu, bỏ CREATE DATABASE**, xác nhận đã đóng connection tab Workbench cũ, dừng backend/migration có khả năng ghi Email do mình kiểm soát và sẽ không khởi động trong cửa sổ import. Owner yêu cầu kiểm tra lại rồi **trình approval cuối**, chưa cho phép DDL/import trong lượt này. Không coi conditional approval cũ hoặc việc gate đạt là approval import mới.

Chỉ đọc metadata/process identity, chạy SELECT probe và cập nhật audit. Không USE/SET/preamble/import, không CREATE/ALTER/DML, đóng connection/KILL/dừng service, thay quyền, đọc `.env`/secret hoặc sửa datasource. Source/Rank Seasons/restore databases không bị thay đổi. Branch vẫn feat/email-notifications; đủ **11 deletions** giữ nguyên.

### 14.2 Metadata preflight mới

Trong tab operator mới `SQL File 6`, SELECT metadata trả **17 rows**. Chạy riêng lại SELECT để đọc/đối chiếu result; snapshot **2026-11-16 12:51:48 UTC = 19:51:48 UTC+07**:

| Check | Giá trị |
|---|---|
| Endpoint | localhost:3306, MySQL 8.0.46 |
| Server UUID | **24841f12-98af-11f1-b17e-047c16aa0506** |
| Current operator CONNECTION_ID() | **16** |
| Session cũ ID 8 còn tồn tại | **0** |
| Email schema count | **1**, schema hiện hữu owner đã tiếp nhận |
| Charset/collation | **utf8mb4/utf8mb4_0900_ai_ci** |
| Tables/views, routines, events, triggers | **0 / 0 / 0 / 0** |
| Other sessions chọn Email, chưa loại operator phụ | **1**, session ID 15 được nhận diện dưới đây |
| Other transactions gắn session chọn Email | **0** |
| FK checks / UNIQUE checks / strict mode enabled | **1 / 1 / 1** |
| Reviewed artifact SHA-256 | **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C**, nguyên vẹn |

Visibility được xác minh riêng qua SELECT information_schema.user_privileges: SHOW DATABASES count **1**, PROCESS count **1** cho current operator. Không lấy auth strings, password, query text hoặc grants thay đổi.

PROCESSLIST chỉ lấy đúng bảy trường ID/USER/HOST/DB/COMMAND/TIME/STATE, lọc Email target/current operator/ID 8. Trả **2 rows** lúc 19:50:41 UTC+07:

| ID | USER | HOST | DB | COMMAND | TIME | STATE |
|---:|---|---|---|---|---:|---|
| **15** | root | **localhost:58161** | sporthub_j2ee_email_testing | Sleep | 112 | trống trên grid |
| **16** | root | **localhost:58162** | sporthub_j2ee_email_testing | Query | 0 | executing |

ID 16 đang thực thi chính SELECT PROCESSLIST kiểm tra, không phải DDL/writer ngoài operator. Không có row ID 8. Không gọi raw other-session count bằng 0 hoặc bỏ ID 15 chỉ vì Sleep.

### 14.3 Ownership và writer/DDL gate

Đối chiếu network read-only ngoài sandbox, không command line/environment/credential:

| Client socket loopback | Server endpoint | PID | Process |
|---|---|---:|---|
| [::1]:58161 | [::1]:3306 | **14656** | **MySQLWorkbench** |
| [::1]:58162 | [::1]:3306 | **14656** | **MySQLWorkbench** |

Kiểm tra bổ sung toàn bộ TCP client loopback đang kết nối remote port 3306 trả đúng **2 sockets, đều MySQLWorkbench PID 14656**. Không kết luận từ tên root/Sleep; hai socket khớp các HOST ports của PROCESSLIST và phiên Workbench operator mới đang mở. Vai trò nội bộ chính xác của connection phụ 15 (admin/autocomplete/khác) chưa được suy diễn; ownership client đã xác minh. Không có session Email chưa nhận diện trong kết quả này.

**Writer gate đạt cho cửa sổ operator với evidence kết hợp:** (a) owner xác nhận đã dừng writers/migration do mình kiểm soát và không khởi động lại; (b) session cũ đã mất; (c) cả hai connection Email hiện hữu đã được xác minh thuộc Workbench operator, ngoài primary query chỉ có connection phụ operator; (d) không transaction Email ngoài primary tại snapshot; (e) TCP loopback clients quan sát được chỉ là operator Workbench. Đây là operational quiescence + snapshot, **không phải server-enforced privilege isolation** hoặc chứng minh không thể xuất hiện writer tương lai/cross-schema/non-TCP client. Không GRANT/REVOKE, đổi global read-only hoặc silently giảm artifact guard.

Phạm vi operator được ghi minh bạch là **cả ID 15 và ID 16 tại snapshot này**, không chỉ một CONNECTION_ID(). Connection phụ cùng operator được nhận diện và trình rõ trong approval cuối; không dùng một session không rõ ownership. Không cho phép SQL ngoài phạm vi từ những tab operator khác trong cửa sổ import. Nếu session/socket/process/server đổi, có writer lạ, reconnect hoặc owner thay đổi cửa sổ quiescence, phải recheck và dừng khi không xác minh được; không dùng ID 15/16 làm allowlist vĩnh viễn.

### 14.4 Fresh stop-on-error trên chính phiên operator mới

Batch chỉ đọc gồm SELECT hai privilege flags ở trên, sau đó:

```sql
SELECT CAST('STAGE_A_NEW_OPERATOR_EXPECTED_FAILURE' AS JSON);
SELECT 'STAGE_A_NEW_OPERATOR_SENTINEL_MUST_NOT_RUN' AS sentinel;
```

Lúc **19:53:02 UTC+07**, SELECT privilege trả 2 rows, CAST lỗi **3141** và Workbench dừng; **không action/result của sentinel**. PASS_NATIVE cho fail-on-error primitive/client của phiên mới. Không chạy guard/prepared statements hoặc business DDL của reviewed artifact; đây không phải syntax/constraint/import acceptance. Không đổi client settings để che lỗi và không bật continue-on-error. Sau approval vẫn phải lặp gate ngay trước ghi, không tự reconnect rồi tiếp tục.

### 14.5 Checklist và scope approval cuối

- [x] Owner tiếp nhận schema hiện hữu và xác nhận cửa sổ writers/DDL stopped.
- [x] Branch/hash/11 deletions đúng; artifact nguyên vẹn, giữ mọi guard.
- [x] Live UUID/version/port/charset/collation/rỗng đúng; metadata visibility đạt.
- [x] Session cũ biến mất; mới IDs 15/16/socket được nhận diện thuộc operator; writer gate theo mục 14.3 đạt tại cửa sổ đã xác nhận.
- [x] Fresh stop-on-error SELECT probe đạt, không sentinel.
- [ ] **Owner approval cuối cho import-only: CHƯA NHẬN.**
- [ ] Rerun những gate trên ngay trước import sau approval; NO CREATE DATABASE.
- [ ] Thực thi import và hậu kiểm thực tế: **CHƯA CHẠY**.

**Đề nghị duy nhất chờ xác nhận:** cho phép session preamble theo mục 11.4 và import nguyên artifact đã duyệt vào **localhost:3306/sporthub_j2ee_email_testing hiện hữu**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, SHA-256 **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C**, gồm **24 CREATE TABLE + 47 FK ALTER**, rồi hậu kiểm read-only đầy đủ **24 bảng / 220 cột / 47 FK / 24 PK / 16 UNIQUE / 40 nonunique indexes / 2 ENFORCED CHECK / 22 identity**, full definitions và cả 24 exact row counts đều **0**. **Bỏ riêng CREATE DATABASE**, không ALTER database/collation, không DROP/recreate. Hai connection Workbench operator hiện được nhận diện là 15/16; giữ operator độc quyền, không chạy SQL ngoài phạm vi trên các tab khác.

Mọi guard và checksum giữ nguyên, chỉ đặt ack sau recheck thật, không --force/continue-on-error, không tự reconnect/chạy tiếp. Nếu import lỗi/partial DDL hoặc không rõ commit state: dừng, giữ nguyên schema/log/evidence và trình forward recovery; không DROP/recreate/repair để ép PASS. Approval không bao gồm Support/Rank delta, Password Reset migration, data fixtures, Gmail/feature, backup/restore rehearsal, Stage B hoặc bất kỳ thay đổi source/Rank/restore database nào.

**Trạng thái cuối: READY FOR FINAL IMPORT-ONLY APPROVAL — NO DDL/IMPORT.** Cập nhật audit và `.audit-local/email-schema-baseline/stage-a-final-readiness-20261116.json` (ghi rõ UI-transcribed metadata + network tool output). Không sửa artifact/inventory/migration/config/runtime; không rerun Maven/frontend cho lượt read-only này. Không tuyên bố Stage A completed hoặc MySQL schema/constraint acceptance PASS trước khi thực thi được phê duyệt và hậu kiểm thật.

## 15. Stage A — IMPORT ONLY đã thực thi và nghiệm thu

### 15.1 Approval, phạm vi và preflight cuối

Owner đã **phê duyệt cuối cùng** session preamble + nguyên artifact reviewed trên Email schema rỗng hiện hữu, 24 CREATE TABLE + 47 FK ALTER và hậu kiểm read-only. Bỏ CREATE DATABASE. Các thao tác Password Reset/delta/fixtures/Gmail/backup/restore/Stage B vẫn không được phép và **không chạy**.

Trước ghi đã kiểm tra branch feat/email-notifications, đủ 11 tracked deletions giữ nguyên; artifact SHA-256 đúng:

```text
768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C
```

Fresh preflight/probe lúc **20:00:15 UTC+07**: metadata/PROCESSLIST và visibility SELECT thành công, invalid-JSON CAST lỗi **3141**, Workbench dừng trước sentinel. SHOW DATABASES/PROCESS visibility đều 1. Đọc lại metadata ngay trước chuẩn bị batch lúc **2026-11-16 13:01:19 UTC = 20:01:19 UTC+07**:

- localhost:3306, MySQL **8.0.46**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**; current connection **16**, old session 8 count=0.
- Email schema count=1, utf8mb4/utf8mb4_0900_ai_ci; **tables/views/routines/events/triggers đều 0**.
- Raw other Email sessions=1 (operator phụ ID 15), other Email transactions=0; FK/UNIQUE/strict mode **1/1/1**.
- Recheck TCP ownership ngay trước execute: chỉ hai client loopback ports **58161/58162**, cùng MySQLWorkbench PID **14656**, khớp operator IDs 15/16 đã nhận diện. Owner quiescence vẫn có hiệu lực; không session không rõ ownership, không reconnect. Đây là operational gate, không claim đã thay server privileges để enforce exclusivity.

Không đọc `.env`/credential, không đổi datasource, không chạy main/seeders/ddl-auto. Không ghi source/Rank Seasons/restore databases. Không chạy file dump gốc có DROP.

### 15.2 Execution thực tế

Thực hiện trong tab riêng `SQL File 7`, cùng Workbench connection ID **16**, đúng preamble mục 11.4 rồi **nguyên bytes artifact**. Buffer thực thi được lưu riêng trong ignored evidence; approved repo artifact không đổi. Cuối buffer chỉ thêm một SELECT receipt read-only để xác nhận batch tới cuối, không thêm business DDL hoặc fixture.

| Execution evidence | Kết quả |
|---|---|
| Bắt đầu | **2026-11-16 13:03:49 UTC = 20:03:49 UTC+07**, USE target |
| Hoàn tất | **2026-11-16 13:03:53 UTC = 20:03:53 UTC+07** |
| Target | **localhost:3306/sporthub_j2ee_email_testing** hiện hữu |
| Operator connection | **16**, không reconnect |
| Action log | **80 statements** = 3 preamble + 5 artifact session/guard statements + 24 CREATE + 47 FK ALTER + 1 receipt SELECT |
| Business DDL | **24 CREATE TABLE, 47 ALTER TABLE ADD FK** |
| SQL errors trong batch import | **0**; các lỗi 3141 của probe trước đó được tách khỏi import log |
| Receipt | **STAGE_A_ARTIFACT_BATCH_REACHED_END**, cùng connection 16/UUID đúng |
| CREATE DATABASE / rerun / recovery | **Không chạy / không rerun / không cần recovery** |

**Warnings thực tế:** SET guard phát **4 warnings mã 1287**, `BINARY expr` deprecated. Đây là cú pháp của artifact đã được duyệt, MySQL 8.0.46 vẫn thực thi thành công. Giữ nguyên SQL/checksum, không tự chuyển sang CAST trong lượt này. Các warning được lưu nguyên trong execution evidence, không che thành zero warnings. Không có SQL error/partial DDL; không DROP/recreate/forward repair.

Full 80 action records (time, SQL, result, duration) được lưu trong [evidence JSON](evidence/email-stage-a-import-20261116.json), kèm metadata thật sau import. Action log xác nhận chỉ session setup/guard, DDL core đã duyệt và receipt; không có SQL mutation ngoài phạm vi.

### 15.3 Hậu kiểm live và đối chiếu đầy đủ định nghĩa

Chạy **một SELECT UNION ALL read-only**: 1 context row + 24 table-definition rows từ information_schema + 24 exact COUNT(*) rows từ **duy nhất Email target**, tổng **49 rows**. Metadata timestamp **2026-11-16 13:07:31.540585 UTC = 20:07:31.540585 UTC+07**. Export **result grid** metadata/counts thành CSV local để parse/so sánh; đây không phải schema/data dump hoặc backup/restore và không đọc account/business row values.

CSV evidence: **75.315 bytes**, SHA-256:

```text
78D9E4001603F5C9D390229020AAA622340A607C73824733BCB28B215641848A
```

| Hậu kiểm | Expected | Live | Kết quả |
|---|---:|---:|---|
| BASE TABLE | 24 | **24** | PASS |
| Columns | 220 | **220** | PASS |
| Foreign keys | 47 | **47** | PASS |
| Primary keys | 24 | **24** | PASS |
| UNIQUE keys (không tính PK) | 16 | **16** | PASS |
| Nonunique indexes | 40 | **40** | PASS |
| CHECK / ENFORCED CHECK | 2 / 2 | **2 / 2** | PASS_METADATA |
| Identity columns | 22 | **22** | PASS |
| View/routine/event/trigger | 0 | **0 mỗi loại** | PASS |
| Cross-schema FK | 0 | **0** | PASS |
| Exact COUNT(*) của 24 bảng | 0 mỗi bảng | **0 mỗi bảng**, tổng **0** | PASS |
| Reset/seed tables, users.credential_version | 0 | **0** | Expected Stage A, chưa migration |

Context hậu kiểm vẫn đúng database/UUID/port/version/connection16, utf8mb4/utf8mb4_0900_ai_ci, FK=1/UNIQUE=1/strict mode=true. Session snapshot vẫn chỉ hai operator 15/16 đã nhận diện. Không dùng TABLE_ROWS estimate; count-query bao phủ đúng toàn bộ 24 tên bảng, không thiếu/trùng hoặc thêm bảng seed.

Đã thực hiện **2.948 so sánh semantic definitions, 0 mismatch**, trực tiếp giữa metadata MySQL export và reviewed inventory:

- Tên, thứ tự đủ 220 cột; SQL types giữ signedness/length/precision/scale/datetime precision và **đúng cả thứ tự ENUM literal**; nullable/default; extra/identity; generated expression; column comment/charset/collation.
- Engine/object type/table comment/collation của đủ 24 bảng.
- Exact PK/UNIQUE/nonunique index names; columns/order, uniqueness, BTREE, visibility, prefix length, expression và direction.
- Exact 47 FK names, child/parent columns/order, parent schema phải là Email, ON DELETE/UPDATE; chỉ chuẩn hóa NO ACTION/RESTRICT tương đương InnoDB.
- Exact hai CHECK names, ENFORCED=YES và biểu thức day range; chuẩn hóa backticks/space/parentheses đối với đúng hai biểu thức AND đơn giản đã review, không bỏ predicate/giá trị.

Phương pháp thực tế là **full structured metadata comparison**, không phải chỉ tổng counts hoặc tuyên bố đã chạy SHOW CREATE 24 lần. Các thành phần định nghĩa yêu cầu đều có trong evidence `liveDefinitions`; không claim đã thu 24 SHOW CREATE raw texts. Đây là nghiệm thu import/schema metadata và exact empty counts; **chưa exercise enforcement bằng invalid INSERT/UPDATE/FK/concurrency** vì fixture DML ngoài scope Stage A. Không gọi metadata PASS là MySQL Password Reset/constraint-behavior acceptance PASS.

### 15.4 Evidence, files và các trạng thái còn lại

[email-stage-a-import-20261116.json](evidence/email-stage-a-import-20261116.json) chứa target/checksum/approval scope, preflight summary, execution timestamps và đủ 80 log records, metrics/counts từng bảng, 24 live table definitions, comparison outcome và SHA-256 của từng local artifact.

Evidence local `.audit-local/email-schema-baseline/stage-a-import/`: `approved-execution-buffer.sql`, `preflight-observed.json`, `execution-log.json`, `execution-summary.json`, `postcheck-readonly.sql`, `postcheck-evidence.csv`, `postcheck-parsed.json`, `postcheck-comparison.json` và các công cụ generate/compare. CSV chỉ metadata + counts; không secrets, password hashes, OTP/grants hoặc dữ liệu người dùng. Không tạo backup/restore schema.

Approved SQL và original inventory giữ nguyên checksum/status authoring lịch sử; header “proposed/offline” không được sửa để tránh thay artifact đã duyệt. **Receipt thực thi mới ở mục này/evidence JSON** là bằng chứng actual apply. Không sửa Password Reset migration hoặc ép marker. Support version nullable và Rank defaults/CHECK drift giữ nguyên như baseline; **không chạy delta**.

| Acceptance scope | Trạng thái cuối |
|---|---|
| Stage A import-only + metadata/empty-data hậu kiểm | **DONE / PASS thực tế** |
| SQL errors / partial import / recovery | **0 / không xảy ra / không thực hiện** |
| Whole-app Hibernate validate / startup | **NOT RUN**, còn thiếu Password Reset mapping fields/tables |
| Password Reset migration/native behavioral acceptance | **NOT RUN**, ngoài approval |
| Backup/restore rehearsal / Stage B | **NOT STARTED**, dừng theo chỉ dẫn owner |
| Maven/frontend regression lượt này | **NOT RERUN**, không sửa runtime code; không tuyên bố build/test PASS mới |
| Auth/Support/Rank runtime, .env, datasource, feature flags | Không thay đổi |
| 11 deletions, commit/push/merge | Giữ nguyên / không thực hiện |

Files docs cập nhật: audit này và evidence JSON mới; README/plan/Phase 2.5 audit thêm trạng thái Stage A thực tế để không tiếp tục nói target chưa tồn tại/chưa import. Không thay các source/migration/fixture bị xóa hoặc triển khai module mới. **Stage A hoàn tất; dừng tại đây, chưa tự chuyển Stage B.**
