# Email / Forgot Password — kế hoạch MySQL acceptance cần phê duyệt

> **Cập nhật Stage C2 17/11/2026:** Stage A/B1/B2 đã DONE/PASS. C2 được phê duyệt có điều kiện nhưng **BLOCKED trước DDL tại gate client no-auto-reconnect**; preflight/source preservation/stop-on-error đã PASS, không đặt ACK hay chạy migration. Các mục bên dưới giữ lịch sử kế hoạch trước đó; **không dùng patch/ack/rerun commands ở mục 6 làm runbook hiện hành**. Canonical SQL/hash giữ nguyên, Email-only, controlled-refuse rerun/partial state. Dùng [README hiện hành](../database/migrations/20261116_password_reset_README.md), [provenance](../database/migrations/20261116_password_reset_email_provenance.json) và [audit C2 mục 10](../audits/email-notifications-stage-c-readiness-report.md). Fixture/runtime/Gmail chưa được phê duyệt.

Ngày **16/11/2026**, branch **`feat/email-notifications`**, HEAD **`a0f41e8`**. Trạng thái: **PLAN READY / MYSQL ACCEPTANCE BLOCKED**.

**Cập nhật actual Stage A:** owner đã phê duyệt import-only vào Email schema hiện hữu; đã import và hậu kiểm live thành công 24 bảng/220 cột/47 FK, 24 bảng đều 0 dòng, 2.948 definition comparisons không mismatch. Xem [audit mục 15 và evidence](../audits/email-notifications-schema-baseline-report.md). Không CREATE DATABASE, không thay artifact đã duyệt. Các trạng thái “chưa kết nối/import” bên dưới là lịch sử của bản kế hoạch ban đầu. **Chưa thực hiện Stage B/backup-restore/Password Reset migration hoặc fixture acceptance**, không được tự áp dụng các gói còn lại.

**Cập nhật Schema Baseline Verification:** đã đọc đủ export `C:\DB_Backups\sporthub_j2ee_structure.sql` và đối chiếu offline toàn bộ 24 bảng/220 cột với source mới biên dịch. Xem [báo cáo baseline cụ thể](../audits/email-notifications-schema-baseline-report.md), kèm inventory theo từng cột/constraint và artifact structure-only đề xuất. Nguồn baseline hiện đã có ứng viên được kiểm tra, không còn chỉ là nguồn chưa xác định như trạng thái ban đầu dưới đây. Core phù hợp JPA offline, thiếu version/hai reset tables; Support/Rank có historical drift. Chưa kết nối/apply MySQL, chưa duyệt import và chưa sửa target guard.

**Toàn bộ SQL, backup/export/import và lệnh kết nối dưới đây là đề xuất CHƯA CHẠY.** Owner mới chọn tên database; chưa cho phép tạo schema, DDL/DML, import, thay guard hoặc gửi email. Lượt này chỉ đọc source/Git và cập nhật tài liệu; không kết nối MySQL, đọc `.env`, sửa datasource/migration, commit/push/merge. Không tái sử dụng approval hoặc backup của Rank Seasons.

## 1. Evidence và những điều chưa biết

Owner báo qua MySQL Workbench: localhost:3306, MySQL **8.0.46**; `sporthub_j2ee_testing` tồn tại và có Rank Seasons; `sporthub_j2ee_email_testing` chưa tồn tại; trên database Rank Seasons, `users.id` BIGINT, `password_hash` VARCHAR(255) nullable, chưa có `credential_version` và hai bảng reset. Đây là **metadata do owner cung cấp**, chưa phải preflight độc lập hoặc full schema compatibility. Signedness, engine, PK/FK, full columns/defaults/index/CHECK/collation và trạng thái writer vẫn cần evidence.

Quyết định đích: **chỉ `localhost:3306/sporthub_j2ee_email_testing` cho Email acceptance**. `sporthub_j2ee_testing` không phải đích migration, fixture hay cleanup. Schema **`sporthub_j2ee_email_restore_verify`** chỉ là đề xuất để restore rehearsal, chưa có quyền tạo và chưa biết có tồn tại không.

Không tìm thấy full core bootstrap SQL trong working tree. Script dưới `src/test/resources/db` là fixture tổng hợp, có bảng rút gọn/placeholder/INSERT; không dùng để dựng ứng dụng. Không có cấu hình Flyway/Liquibase được khai báo trong POM hiện tại; không coi tên file theo ngày là bằng chứng đã apply. Cần manifest lịch sử từ maintainer và full physical metadata, không chỉ marker/table count.

## 2. Migration lịch sử đã kiểm tra

Đã đọc hai file bị xóa bằng `git show HEAD:<path>`; **không restore**. Working tree còn nguyên **11 tracked deletions**: 6 audit, 3 dev-seed files, 2 migration dưới đây. Hai migration Support đang có trong working tree được giữ nguyên.

| File | Tác dụng và prerequisite | Cách xử lý trong kế hoạch |
|---|---|---|
| `20261104_google_support.sql` (còn) | Trên core đã có users/support_conversations/venues/tournaments: nullable password, tạo user_auth_providers, thêm support fields/version/FK, tạo support_conversation_events và support_contact_grants/indexes. Không tạo core đầy đủ. Non-idempotent. | Chỉ chạy nếu toàn bộ phần mở rộng còn thiếu và core đã đạt. Nếu baseline đã có thì đối chiếu, ghi SATISFIED_BY_BASELINE, không chạy lại. Partial state cần delta SQL được review riêng. |
| `20261104_google_password_nullable.sql` (còn) | Chỉ ALTER users.password_hash VARCHAR(255) NULL. | Không thay thế Google/Support migration; bỏ qua nếu metadata đã đúng. |
| `20261110_hoang_rank_match.sql` (**deleted**, còn ở HEAD) | Kiểm tra users/sports/matches InnoDB, signed BIGINT parent IDs, 8 Match FK, UNIQUE(round_id,match_number), court scheduling index. Rename 4 cột Match legacy sang canonical và tạo/kiểm tra user_sport_ranks, unique(user,sport), FKs, leaderboard index. | Không phải core bootstrap, không tạo match_participants hay toàn bộ Tournament. Source hiện cần canonical columns và ranks; baseline phải có đủ hoặc cần owner duyệt lấy lại artifact có checksum/forward delta riêng. Không tự restore file. |
| `20261110_hoang_match_participant_fks.sql` (**deleted**, còn ở HEAD) | Cần match_participants/matches/tournament_teams InnoDB; child/parent signed BIGINT NOT NULL; parent unique, kiểm tra orphan, FK/index/name collisions; bổ sung FK match_id và tournament_team_id bằng một ALTER. Có exact-target acknowledgment, không sửa orphan. | Physical FK cần cho Match/History; scalar IDs + read-only JPA relations hiện khai báo hai FK. Cần baseline có FK hoặc artifact/delta được owner duyệt. Không dùng team_members/roster giả. |
| `20261116_password_reset.sql` (mới, chưa track) | Thêm users.credential_version + CHECK, tạo hai reset tables. Hai guard hiện **chỉ cho sporthub_j2ee_testing**. | **Không chạy bản hiện tại**. Đổi sang exact Email target theo mục 6 sau approval. |

Canonical Match columns đang dùng trong JPA: `tournament_team1_id`, `tournament_team2_id`, `result_recorded_by`, `result_recorded_at`. Rank/History scripts bị thiếu tạo rủi ro **fresh-install reproducibility**, dù Auth/OTP chỉ trực tiếp cần users: whole-app JPA validate và regression vẫn cần schema các entity khác. Các file dev-seed bị xóa không phải core bootstrap và không cần khôi phục để test OTP.

DBML hiện là logical model **35 bảng / 69 quan hệ** theo evidence parser ở Phase 2.5, không phải sơ đồ Rank Seasons 35/72. Nhiều ID/FK cũ còn mô tả `int` trong khi Java Long/migration yêu cầu signed BIGINT. Không export DBML rồi áp dụng mù, không thêm Season để khớp số bảng. Lượt này không sửa DBML hoặc chạy lại parser.

## 3. Chọn schema nền tương thích

**Ưu tiên:** maintainer cung cấp physical core DDL hoặc export **structure-only** từ schema đã xác minh phù hợp develop/Email branch, kèm source server/schema, revision, thời điểm, SHA-256 và manifest migration đã bao gồm. Không có nguồn này thì **dừng trước CREATE/IMPORT**, chưa đủ điều kiện triển khai acceptance.

Không chọn database Rank Seasons làm nguồn mặc định. Nếu owner chỉ có nguồn đó: cần phê duyệt read-only inventory/export trước, lập diff toàn schema với Entity Email và migration lịch sử. Kiểm tra cả extra NOT NULL columns không có default, triggers, generated columns, Season/provenance CHECK/FK, views/routines/events, ENUM và tên Match. Extra table không làm Hibernate validate lỗi không có nghĩa writer Email an toàn. Chưa có diff được duyệt thì không clone, không DROP Season objects, không xóa cột để ép tương thích.

Baseline khuyến nghị là **core + Auth/Support + Rank/Match/History đã đối chiếu, trước Password Reset**, không dữ liệu người dùng. Với baseline cũ hơn, thứ tự phụ thuộc là: core tables/keys → Google/Support (nullable-only nếu cần) → Rank/Match canonical/ranks → MatchParticipant FKs → Password Reset. Mỗi bước có trạng thái APPLY_REQUIRED / SATISFIED_BY_BASELINE / MISMATCH_BLOCKED; không chạy mọi file chỉ theo ngày. Với baseline đã bao gồm reset, phải chọn kế hoạch adoption/đối chiếu riêng, không giả vờ vừa migrate.

Lập manifest từ **toàn bộ `@Entity/@Table` hiện tại**, không ép số physical tables bằng DBML. Tối thiểu bao phủ users, user_profiles, roles, permissions, user_roles, role_permissions, user_auth_providers; sports/user_sport_ranks; Support; Venue/Court/pricing/schedule/time slots; Team/Tournament/rounds/teams/Match/participants. Kiểm tra types/length/precision, nullable/default/identity/generated, PK/unique/index order, FK/actions và ENFORCED CHECK/full expressions. Không triển khai thêm module của Huy/Đạt.

Trước reset migration, có thể kiểm tra core với mapping của revision baseline đã chốt, hoặc manifest loại trừ **đúng phần reset mới**. Current mapping có credential_version và reset entities nên validate đầy đủ trước migration sẽ thất bại như dự kiến. Sau migration mới validate toàn bộ current mapping, trong context Hibernate/JPA cô lập không seeders, `ddl-auto=validate`, SQL init tắt. **Không dùng `ddl-auto=create/update/create-drop` để dựng MySQL**. Main có CommandLineRunner ghi roles/demo/admin/time slots, nên không dùng main để kiểm tra chỉ đọc; AdminSeeder legacy còn tạo/log demo password, cần xử lý riêng trước triển khai thật.

## 4. Gói A — metadata/source và CREATE/IMPORT đề xuất

### A1. Owner chạy read-only, chưa cho phép ghi

Workbench connection phải xác minh UI **Standard TCP/IP localhost:3306** (không chỉ tên connection). Các query không đọc account rows:

```sql
SELECT DATABASE() AS selected_schema, @@hostname AS server_host,
       @@port AS server_port, VERSION() AS mysql_version,
       @@server_uuid AS server_uuid, @@foreign_key_checks AS fk_checks;
SELECT schema_name, default_character_set_name, default_collation_name
FROM information_schema.schemata
WHERE schema_name IN ('sporthub_j2ee_testing','sporthub_j2ee_email_testing',
                      'sporthub_j2ee_email_restore_verify');
SELECT table_schema, table_name, table_type, engine, table_collation
FROM information_schema.tables
WHERE table_schema IN ('sporthub_j2ee_email_testing','sporthub_j2ee_email_restore_verify')
ORDER BY table_schema, table_name;
```

Khi maintainer đã chọn nguồn baseline, chọn đúng nguồn qua UI rồi lấy full metadata của **mọi bảng** (preflight hiện có chỉ tập trung Auth/reset và một phần Rank, không đủ toàn schema):

```sql
SELECT * FROM information_schema.columns WHERE table_schema=DATABASE()
ORDER BY table_name, ordinal_position;
SELECT * FROM information_schema.statistics WHERE table_schema=DATABASE()
ORDER BY table_name, index_name, seq_in_index;
SELECT * FROM information_schema.key_column_usage WHERE table_schema=DATABASE()
ORDER BY table_name, constraint_name, ordinal_position;
SELECT * FROM information_schema.referential_constraints WHERE constraint_schema=DATABASE();
SELECT t.table_name,t.constraint_name,t.constraint_type,t.enforced,c.check_clause
FROM information_schema.table_constraints t
LEFT JOIN information_schema.check_constraints c
  ON c.constraint_schema=t.constraint_schema AND c.constraint_name=t.constraint_name
WHERE t.constraint_schema=DATABASE() ORDER BY t.table_name,t.constraint_name;
SELECT trigger_name,event_object_table FROM information_schema.triggers WHERE trigger_schema=DATABASE();
SELECT routine_name,routine_type FROM information_schema.routines WHERE routine_schema=DATABASE();
SELECT event_name,status FROM information_schema.events WHERE event_schema=DATABASE();
SELECT table_name FROM information_schema.views WHERE table_schema=DATABASE();
```

Đính kèm full SHOW CREATE từng bảng/object có liên quan, không chỉ tên constraint. Definition có literals/definer nhạy cảm thì chỉ lưu evidence local và gửi bản đã che; không gửi account rows/password hashes/secrets. Thiếu quyền xem metadata thì BLOCKED, không dùng kết quả rỗng làm bằng chứng không tồn tại.

### A2. Export structure-only — sau khi duyệt exact nguồn

Workbench **Server → Data Export**: chỉ chọn nguồn đã duyệt; **Dump Structure Only**, Export to Self-Contained File; không Include Create Schema, không xuất data. Inventory routines/events/triggers/views trước, chọn đúng objects được duyệt; không tự mang active events hoặc definer từ nguồn vào target. Giữ raw export local; ghi SHA-256. Không start backend, không lấy `.env` làm credential source.

Review execution artifact trước import: không DML/seed, DROP/TRUNCATE, CREATE/USE schema nguồn, qualified references trỏ nguồn/system, GLOBAL/GTID changes, executable comments gây tác dụng phụ hoặc FK checks disabled. Dump tiêu chuẩn có thể chứa DROP/FK toggles/DEFINER dù chọn structure-only; cần maintainer xuất/chuẩn bị artifact hợp lệ, không tìm-thay thế hàng loạt tên nguồn hoặc bỏ CHECK/FK để chạy được. Nếu vòng phụ thuộc cần tách CREATE tables và ADD FKs, phải review artifact hai bước, giữ FK checks bật, không tự dựng core DDL từ fixture rút gọn.

**DDL cần duyệt riêng, CHƯA CHẠY:** chọn charset/collation khớp baseline; ví dụ dưới chỉ dùng nếu baseline xác nhận `utf8mb4/utf8mb4_0900_ai_ci` (không tự chuyển collation):

```sql
CREATE DATABASE sporthub_j2ee_email_testing
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

Không dùng IF NOT EXISTS để che schema xuất hiện ngoài dự kiến. Nếu tên đã tồn tại lúc triển khai, dừng và đối soát lại; không import đè. Sau CREATE, xác minh đúng đích **0 tables/views/routines/events/triggers**, chọn Email schema qua UI và import **artifact đã duyệt checksum**, bật stop-on-error, không --force. Default Target Schema không bảo vệ nếu file có USE/schema-qualified commands; Workbench upstream cũng cảnh báo điểm này trong [source chính thức](https://github.com/mysql/mysql-workbench/blob/8.0/plugins/wb.admin/frontend/wb_admin_export.py). Sau import kiểm tra FK checks=1, metadata toàn bộ và row counts chính xác đều 0; không dùng information_schema.TABLE_ROWS (ước lượng) thay COUNT(*).

## 5. Gói B — backup/restore rehearsal trước Password Reset

Sau core/import và các historical delta được duyệt đã hoàn tất: dừng toàn bộ writers/DDL, xác minh session/transaction metadata; inventory objects; ghi full SHOW CREATE + exact COUNT(*) mọi bảng. Baseline Email mới nên rỗng. Không đưa dữ liệu thật từ Rank Seasons vào để làm backup có data. Để nghiệm thu bảo toàn dữ liệu qua migration/restore có ý nghĩa, đề xuất **approval DML riêng cho fixture tổng hợp có ownership trước backup/migration**, gồm local user và Google-only user, cùng provider/quan hệ cần thiết; backup/restore và so sánh projection fixture đó. Nếu owner chỉ duyệt schema rỗng, ghi giới hạn này và giữ data-preservation acceptance ở trạng thái chưa chứng minh, không gọi restore schema rỗng là chứng minh bảo toàn dữ liệu người dùng.

Backup chỉ từ **Email target**, không backup database chính/Rank Seasons ở lượt này. Lệnh PowerShell 5.1 sau là đề xuất, cần owner điền account đã cấp quyền qua prompt; không mật khẩu inline, không `.env`. Thư mục backup ngoài repository, owner tự chọn và bảo vệ; đường dẫn trong ví dụ là local-only, không tạo bởi agent:

```powershell
$dumpExe = 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe'
$backupDir = Read-Host 'Thu muc backup local ngoai repository da duoc duyet'
$dbOperator = Read-Host 'MySQL account duoc owner cap quyen'
$backupFile = Join-Path $backupDir ('email-pre-reset-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.sql')
if (-not (Test-Path -LiteralPath $backupDir -PathType Container)) { throw 'Backup directory missing' }
if (Test-Path -LiteralPath $backupFile) { throw 'Refuse to overwrite backup' }
& $dumpExe --no-defaults --host=localhost --port=3306 --protocol=TCP "--user=$dbOperator" --password `
  --single-transaction --quick --hex-blob --no-tablespaces --set-gtid-purged=OFF `
  --skip-add-drop-table --skip-add-locks --skip-disable-keys --routines --events --triggers `
  "--result-file=$backupFile" sporthub_j2ee_email_testing
if ($LASTEXITCODE -ne 0) { throw 'Backup failed; keep failed artifact separate, do not restore it' }
Get-FileHash -LiteralPath $backupFile -Algorithm SHA256
```

Không có `--databases`, nên mysqldump single-schema không tự sinh CREATE DATABASE/USE; vẫn review mọi embedded identifier/object SQL trước restore. `--single-transaction` không bảo vệ trước concurrent DDL; phải giữ writers/DDL dừng. `--result-file` tránh output redirection UTF-16 của Windows PowerShell; file có thể được tạo dù dump lỗi nên exit code/checksum chưa đủ. Xem [MySQL 8.0 mysqldump](https://dev.mysql.com/doc/refman/8.0/en/mysqldump.html) và [single-schema dump semantics](https://dev.mysql.com/doc/refman/8.0/en/mysqldump-sql-format.html). Không chạy khối này trong lượt kế hoạch.

**DDL rehearsal cần approval riêng, CHƯA CHẠY**, collation cũng theo baseline:

```sql
CREATE DATABASE sporthub_j2ee_email_restore_verify
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

Kiểm tra tên chưa tồn tại và trống trước restore. Workbench **Data Import/Restore → Import from Self-Contained File**, chỉ file backup có checksum đã duyệt, Default Target Schema = `sporthub_j2ee_email_restore_verify`. Raw backup phải được review như artifact import ở mục 4; nếu chứa USE/qualified source hoặc FK-disable thì **dừng**, yêu cầu restore artifact được review (lưu cả raw/restore-artifact hashes và diff). Không import vào Email đang dùng hoặc restore schemas Rank cũ. Không tự sửa dump dữ liệu bằng regex. Nếu có data, cần thiết kế thứ tự nạp + FK phù hợp; không tắt checks để bỏ qua orphan.

Evidence restore: full table/object inventory; columns/defaults/generated, PK/FK/actions/index/CHECK ENFORCED + expressions, comments/charset/collation; exact counts; với bảng có rows, đọc projection có thứ tự PK và hash SHA-256 canonical theo streaming client (null/type/byte-length rõ, không GROUP_CONCAT dễ truncate). Giữ aggregate digest local; không xuất hash từng người hoặc dump credentials vào audit. Chuẩn hóa **chỉ schema identifier nguồn/đích** khi so DDL, không bỏ constraints. Rỗng thì chứng minh counts=0 và schema match, không khẳng định đã exercise data round-trip. Chỉ sau restore thật và đối soát đạt mới ghi `restoreVerified=true`, kèm checksum/time/source/target/server/version, không dùng bằng chứng cũ của Season.

Nếu thiếu quyền routine/event/process metadata hoặc dump lỗi thì BLOCKED; không bỏ options/objects âm thầm để báo backup đầy đủ. Không DROP rehearsal sau test nếu chưa duyệt cleanup schema riêng.

## 6. Gói C — thay target guard và áp dụng Password Reset

**Chỉ đề xuất diff, chưa sửa SQL.** SHA-256 file hiện tại được đọc offline: `EBABD941A0E2F72FA0FE8B1BE14AF59CD68693929E826BCD45E402F0687D7FD5`. Trước khi sửa, xác nhận script đã từng được apply ở đâu chưa (user/agent hiện chưa có MySQL apply evidence cho Email), đối chiếu lại checksum. Nếu chưa deploy ở đâu, sửa đúng hai guard trong cùng v1, README và kiểm thử guard; nếu đã deploy, giữ artifact cũ và tạo execution variant/forward artifact được review với provenance/hash rõ, không thay lịch sử âm thầm. Cả hai trường hợp chỉ một exact allowed target, không allowlist cả Rank Seasons, không LIKE/prefix hay override tùy ý.

```diff
-SET @password_reset_guard=IF(DATABASE()='sporthub_j2ee_testing' AND @@foreign_key_checks=1
+SET @password_reset_guard=IF(BINARY DATABASE()=BINARY 'sporthub_j2ee_email_testing' AND @@foreign_key_checks=1
 ...
-  IF DATABASE() IS NULL OR DATABASE()<>'sporthub_j2ee_testing' OR @@foreign_key_checks<>1
+  IF DATABASE() IS NULL OR BINARY DATABASE()<>BINARY 'sporthub_j2ee_email_testing' OR @@foreign_key_checks<>1
```

Giữ acknowledgment, MySQL/version/FK checks, advisory lock, schema drift/partial-state checks, writer checks và tất cả business DDL/checks nguyên nghĩa. Outer guard vẫn trước helper DROP/CREATE. Xác minh helper-name collision trước chạy, một migration session riêng, không hai operator song song; advisory lock lấy trong procedure không bảo vệ helper DDL phía trước. Writer check của SQL chỉ là snapshot, không chứng minh không có writer sẽ kết nối lại hoặc mọi cross-schema writer; cần operator dừng/restrict quyền writer thật. Guard tên DB không xác minh host: phải so server UUID/connection UI và port với evidence đã duyệt.

Trước apply: rerun [read-only preflight](../database/migrations/20261116_password_reset_preflight_readonly.sql) trên **Email target**, full-core manifest PASS, backup/rehearsal PASS, writers stopped mới xác nhận lại; helper không collision, signed BIGINT PK users, InnoDB, nullable VARCHAR(255), `credential_version`/reset tables chưa có hoặc compatible reviewed recovery state. Chạy riêng negative guard cases (wrong schema/NULL/missing ack) bằng isolated evaluator/unit tests, **không execute cả migration vào Rank Seasons**. Không chứng minh fail-closed bằng cách thử DDL trên database bị cấm.

**Apply cần owner duyệt patch checksum + target + writes**, trong session fresh không pending transaction, stop-on-error được bật trước chạy; chưa cấp quyền ở lượt này:

```sql
USE sporthub_j2ee_email_testing;
SELECT DATABASE(), @@hostname, @@port, @@server_uuid, VERSION(), @@foreign_key_checks;
-- Chỉ tiếp tục sau khi operator đối chiếu evidence và mọi gate đã đạt.
SET @sporthub_password_reset_ack='TEST_BACKUP_RESTORE_VERIFIED_WRITERS_STOPPED';
-- Mở/chạy TOÀN BỘ artifact đã đổi guard và duyệt checksum, không bản v1 cũ.
```

Phạm vi writes được đề nghị: helper routine DROP/CREATE/CALL/DROP; `ALTER users ADD credential_version BIGINT NOT NULL DEFAULT 0` + CHECK >=0; CREATE `password_reset_challenges` (14 columns), `password_reset_rate_buckets` (6 columns) + canonical keys/FK/index/CHECK/comments. Không sửa password/email/provider/Elo/History, không activation/reset Season. MySQL DDL implicit commit, toàn script không atomic. Không cấp quyền bằng acknowledgment string thay approval thật.

Sau apply phải có `APPLIED_PASSWORD_RESET_V1`, full SHOW CREATE users/hai bảng + metadata constraints/actions/enforced/expressions. Rerun cùng artifact phải có `ALREADY_APPLIED_PASSWORD_RESET_V1` và preservation digests không đổi. Rerun checker hiện không chứng minh mọi CHECK expression/extra index chính xác: operator vẫn diff full definitions. Có partial/unknown/drift state thì dừng, giữ evidence; không ép comments, DROP/recreate hoặc reset credential versions. Ưu tiên feature disabled và forward fix có review; không restore đè schema đã có writes mới.

## 7. Gói D — MySQL native acceptance và regression, cần approval fixture DML

Hiện `PasswordResetMigrationTest` chạy canonical DDL trong **H2**; `PasswordResetIntegrationTest` là DataJpaTest/H2 với `create-drop` trong môi trường test. **Chưa có PasswordReset MySQL acceptance harness chuyên biệt có opt-in**. Không đổi datasource các test đó sang MySQL rồi chạy: nguy cơ auto-create/drop. Old RankHistorySeedMysqlTest có server/port/fixture riêng, không dùng cho Email acceptance.

Sau approval, bổ sung harness opt-in exact server/schema Email, driver MySQL, DDL disabled/schema validate, không main/seeders, fake MailService và không SMTP thật; độc lập với H2. Trước/sau mỗi fixture có ownership IDs/nonce, không cleanup rows ngoài ownership, không purge global rate buckets tùy ý. Account fixture có email synthetic/owner-controlled và password hash tổng hợp, không dữ liệu Rank. Vì service tự commit transaction, rollback của test không đủ cleanup; cần inventory write-set và explicit cleanup theo FK order.

| Nhóm | Evidence cần đạt trên MySQL |
|---|---|
| Constraints | UNIQUE challenge(user_id), orphan user FK bị từ chối, user DELETE/UPDATE RESTRICT, attempts ngoài 0..5/version âm/counters âm/state-proof sai bị CHECK reject; PK/nullable/default và index thật. |
| Preservation | Trước/sau migration so existing-column projection users/providers/Rank/History, CV ban đầu=0 và hai reset tables rỗng. Sau tests chỉ fixture-owned rows/version thay đổi; ngoài fixture counts/digests giữ nguyên. |
| Flow với fake mail | request/verify/reset, hết hạn, resend invalidates proof, wrong OTP commits attempts, Google-only từ chối đồng nhất, local+Google hợp lệ, email/CV change invalidates grant, reset version +1/JWT cũ bị từ chối. |
| Concurrency | request/resend race, verify/reset replay chỉ một reset thành công, change-password vs reset, persisted rate limit qua nhiều service instances, stale mail job; bounded retry/deadlock/timeouts được phân biệt với assertion fail. |
| Rerun/recovery | Rerun không đổi data/schema; partial/drift negative cases bằng isolated metadata/unit fixtures, không cố phá Email baseline rồi tự repair. |
| Regression | Fresh Maven clean verify gồm Auth/Google/Support/Rank/Match; frontend tests/build nếu chạy, ghi đúng thời điểm. Schema-only Hibernate validate riêng, không coi metadata PASS là constraint PASS. |

Lệnh regression dự kiến từ `sporthub-api` (không bật MySQL/SMTP opt-in; cần môi trường Maven được phép):

```powershell
mvn -B -ntp clean verify
```

Frontend từ `sporthub-user`: `npm test` (script đã là `vitest run`) và `npm run build` theo scripts hiện hành. Lệnh opt-in MySQL sẽ được chốt **sau khi harness được triển khai/review**, không đưa một flag chưa tồn tại để giả đã có acceptance. Gmail OTP E2E là approval riêng với mailbox owner kiểm soát, chưa thuộc permission của kế hoạch schema này.

## 8. Quyết định và các gói cần phê duyệt

1. **Chốt nguồn baseline**: exact server/schema hoặc maintainer DDL, revision/migration manifest, charset/collation; cho phép read-only inventory/structure-only export từ nguồn đó. Không mặc định nguồn Rank Seasons.
2. **Duyệt gói A ghi**: CREATE Email target + checksum artifact core/history delta/import, chỉ đích trống; quyết định cách lấy artifact của hai migration bị xóa nếu baseline chưa có. Giữ nguyên 11 deletions trừ khi owner chỉ định khác.
3. **Duyệt gói B**: backup Email và CREATE/restore rehearsal riêng; nếu muốn data round-trip, duyệt synthetic fixture DML trước backup. Không import vào database Rank hoặc restore schema cũ.
4. **Duyệt gói C** sau evidence B đạt: target-guard patch, artifact checksum, writer downtime, Password Reset DDL/rerun. Không coi việc chọn tên Email là cho phép DDL.
5. **Duyệt gói D**: bổ sung/chạy opt-in MySQL fixture constraints/concurrency + ownership cleanup. Gmail thật vẫn cần opt-in riêng.

**Lượt kế hoạch này:** source/Git review DONE; target do owner chọn DONE; baseline source/physical compatibility BLOCKED; backup/restore NOT RUN; guard patch NOT APPLIED; database CREATE/import/migration/fixtures NOT RUN; MySQL acceptance BLOCKED. Không rerun Maven/frontend/DBML trong lượt chỉ sửa docs. Evidence regression trước đó được giữ trong [audit Phase 2.5](../audits/email-notifications-phase2-5-report.md): backend 206 PASS + 3 SKIPPED, frontend Phase 2 trước đó 58 PASS/build PASS; đây không phải test mới hoặc MySQL proof.

Kiểm tra tài liệu thực tế: **17 relative links** trong README/audit/plan tồn tại; **2 PowerShell blocks** của plan parse thành công bằng PowerShell 5.1.22621.7376, không thực thi nội dung; `git diff --check` PASS (chỉ cảnh báo LF/CRLF có sẵn ở hai Support migrations, không có content diff). Giữ nguyên 11 deletions. Files thay đổi trong lượt này: plan mới, README và đoạn cập nhật audit Phase 2.5; không sửa SQL/runtime/config.
