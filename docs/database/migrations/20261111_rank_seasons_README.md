# Rank Seasons Phase 0–2 — manual migration

## Phase 2.5 — acceptance cập nhật 11/11/2026

**MySQL adoption/restore/constraint tests đã thực sự chạy thành công.** Xem [audit Phase 2.5](../../audits/rank-seasons-phase-2-5-mysql-acceptance.md) để phân biệt kết quả mới với lịch sử Phase 0–2 bên dưới. Hai bảng hiện hữu đã được tiếp nhận theo đường **ADOPTED_EXISTING_SCHEMA**, không phải tạo mới bằng migration v1. Không reset Elo/activation legacy hoặc thay định nghĩa bảng để ép test.

- Owner đã cho phép tạo/restore `localhost:3306/sporthub_j2ee_restore_verify` và xác nhận toàn bộ writers/ddl-auto dừng. Chỉ schema đó được dùng restore; nguồn ghi nghiệp vụ vẫn chỉ `sporthub_j2ee_testing`.
- Backup hiện có SHA-256 `d0fc3c46d40040bde5ec3a2d8b370745bd340d2ace2ad6d5399a723515f63a5d` đã restore thật: 26 bảng, toàn bộ metadata/FK/index/CHECK, row counts và digest dữ liệu khớp nguồn. `restoreVerified=true` chỉ được ghi sau đối chiếu thành công.
- Guard adoption chỉ thay hai table comments sau strict review + attestation; không sửa cột, CHECK, FK, index hoặc business rows. V1 đã nhận diện marker adoption và trả origin riêng khi rerun. Không chạy template chưa render, không tự ALTER comment để vượt guard.
- DBML structural 35 bảng/72 quan hệ đạt; official parser và Maven lifecycle đầy đủ còn cần xác minh theo audit. Các câu “BLOCKED adoption/restoreVerified=false” ở phần lịch sử phía dưới không mô tả trạng thái sau Phase 2.5.

### Công cụ JDBC độc lập với application

Các công cụ nằm trong `src/test/java/com/sporthub/service`, không phải Spring beans, không chạy main application hay `ddl-auto`. Chạy từ `sporthub-api`. Ngoài sandbox, chuẩn bị classpath và compile bằng Maven chuẩn:

```powershell
mvn -B -ntp test-compile dependency:build-classpath '-Dmdep.outputFile=target/season-tools-classpath.txt'
if ($LASTEXITCODE -ne 0) { throw 'Compile/classpath failed; stop' }
$seasonClasspath = 'target/test-classes;target/classes;' + (Get-Content -Raw target/season-tools-classpath.txt).Trim()
@('--class-path', '"' + $seasonClasspath.Replace('\','/') + '"') | Set-Content -Encoding ASCII target/season-tools.args
java '@target/season-tools.args' com.sporthub.service.RankSeasonSchemaAudit
```

`RankSeasonSchemaAudit` kiểm toàn bộ 25 cột Season, generated expression bằng AST (giữ nguyên ý nghĩa AND/OR), PK, full index set, FK/actions, CHECK definitions + ENFORCED, default/collation/precision/version và Match binding. Không chỉ đếm constraint hoặc tin marker. Raw SQL fingerprint còn khóa cả biểu thức, ordinal và metadata Match để phát hiện drift sau review. Variance được chấp nhận tường minh: column order, NO ACTION tương đương RESTRICT trên InnoDB và đúng predicate status dư thừa; mọi extra index/FK/CHECK khác đều bị từ chối. Collation chuẩn v1 kế thừa database default.

**Restore tool là one-off cho chính backup đã duyệt của đợt này**, path + SHA cố định trong `RankSeasonRestoreVerifier`. Nó từ chối endpoint khác `localhost:3306`, từ chối đích có bảng/routine/event. Không chạy lại bây giờ vì đích đã có 26 bảng; không DROP/clear đích để retry. Nếu cần một lần restore khác, owner phải review backup/đích và cho phép riêng. Lệnh đã dùng sau khi được cho phép:

```powershell
java '-Dsporthub.season.restoreApproved=true' '@target/season-tools.args' com.sporthub.service.RankSeasonRestoreVerifier
```

Tool parse toàn bộ dump trước DDL, chỉ thực thi CREATE TABLE + INSERT của backup đúng inventory, sắp FK dependency, giữ `foreign_key_checks=1`. DROP/LOCK/UNLOCK và mysqldump SET/FK-toggle boilerplate được nhận diện nhưng **không thực thi**; executable comment khác bị từ chối. Không dùng Workbench import nguyên dump này vì dump có DROP/FK toggle. Khi lỗi, để nguyên đích/evidence, không tự ghi đè hay cleanup.

### Adoption: review → restore → render → execute → verify

1. Xác nhận trên connection `DATABASE()`, host/port/version, FK checks; dừng writers/ddl-auto và giữ chúng dừng suốt quy trình. Advisory lock chỉ phối hợp migration runners, không ngăn writer ngoài luồng.
2. Strict audit phải không có mismatch; review mọi variance với SQL v1/JPA. Thiếu CHECK, sai default/type/expression/FK/index thì dừng và thiết kế corrective migration riêng, không đánh marker.
3. Evidence JSON phải do restore thật tạo: nguồn/đích đúng, `restoreVerified=true`, backup hash không đổi, source shape và mọi table data digest còn khớp. File text bất kỳ hoặc chỉ property `backupVerified=true` không đủ.
4. `RankSeasonAdoptionRunner` render [adoption template](20261111_rank_seasons_adopt.sql) thành file **local bị Git ignore**, gắn literal schema/backup/evidence SHA-256 sau bước 2–3. SQL tự kiểm lại fingerprint ngay trước COMMENT DDL, dùng cùng advisory lock v1, từ chối active connection/transaction khác. Lần đầu chỉ chấp nhận Season/snapshot trống và Match chưa có season binding.
5. Sau DDL: so lại strict schema, hai comments, fingerprint và data digest 26 bảng. Receipt ghi riêng ADOPTED; rerun dùng receipt cũ, không tự re-attest schema drift. Template/evidence thay đổi phải được review riêng.

Lệnh adoption **chỉ khi lại đáp ứng các điều kiện trên**; không dùng khi app đã chạy lại:

```powershell
java '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.adoptionApproved=true' '@target/season-tools.args' com.sporthub.service.RankSeasonAdoptionRunner
```

Evidence local: `.audit-local/rank-seasons-phase25/restore-evidence.json`, `adoption-first-receipt.json`, `adoption-receipt.json`, `metadata-before.json`, `metadata-after-adoption.json`, `show-create-*.sql`, `adoption-rendered.sql`. Không commit dump, tài khoản hoặc credential. Receipt/rerun giữ fingerprint lần đầu; hai comments mới là `SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA`.

**Idempotency:** đã chạy thật `ADOPTED_EXISTING_SCHEMA` → `ALREADY_ADOPTED_EXISTING_SCHEMA`; v1 rerun trả `ALREADY_APPLIED` cùng `schema_origin=ADOPTED_EXISTING_SCHEMA`. Fresh path dùng `FRESHLY_APPLIED` + base marker, chưa được chạy trong đợt này. Đã thử sai fingerprint, bị SQLSTATE 45000 và không thay schema/data.

**Recovery:** hai COMMENT DDL có implicit commit riêng. Nếu chỉ một comment thành công, giữ PREPARED receipt/rendered SQL, dừng writers, đối soát strict schema/fingerprint/backup/evidence và dữ liệu; nếu mọi thứ không đổi có thể rerun để hoàn tất comment còn lại (`RECOVERED_PARTIAL_ADOPTION`). Chưa fault-inject tình huống này trên MySQL. Không sửa comment bằng tay, DROP/recreate bảng hoặc tự restore đè. Helper procedure có thể còn sau lỗi; chỉ xóa đúng helper của runner khi đã xác minh nguyên nhân, không xóa routine nghiệp vụ. Không dùng marker adoption cho bảng fresh có sẵn base marker.

### Constraint acceptance và regression

```powershell
mvn -B -ntp '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
mvn -B -ntp clean verify
```

Đợt này MySQL opt-in **2/2 PASS** bằng Surefire sau compile workaround, có DML constraint enforcement thật và rollback. Test xác minh restore evidence trước khi bật connection ghi, tạo user/sports/season/snapshot + Tournament/Round/Match tối thiểu trong **một transaction chỉ để thử FK**, không gọi writer module Huy/Đạt. Kiểm unique, cả ACTIVE và CLOSING, CHECK 0.50/date/status/version/counters/floor, bốn FK, nullable Match binding và mọi table digest sau rollback. Không đổi module Tournament/Team. AUTO_INCREMENT có thể tăng dù rollback; không đưa counter đó vào data digest. Test lần đầu lỗi fixture `users.created_at` không tồn tại, đã sửa và chạy lại thành công; audit giữ cả lỗi này.

Maven `verify` chuẩn vẫn thất bại tại compiler trong sandbox (JDK ZipFS AccessDenied); không dùng kết quả `surefire:test` thay tuyên bố lifecycle đầy đủ đạt. Xem audit để biết workaround và kết quả regression cuối.

Chỉ nền tảng schema/Entity. Không reset Elo, snapshot dữ liệu legacy, activate, bind Match, scheduler hoặc Season API. Tài liệu chính: [implementation plan](../../plans/rank-seasons-implementation-plan.md). Đọc [audit](../../audits/rank-seasons-phase-1-2-audit.md) trước khi thực thi.

## Lịch sử trước Phase 2.5 — 11/11/2026

Lần kiểm tra đầu schema rỗng; **acceptance kiểm tra lại** đã có **26 bảng InnoDB** tại `localhost:3306/sporthub_j2ee_testing`, MySQL 8.0.46. Có 4 user/6 sport, Rank/Match/History/Season/snapshot đều 0 row. Hai bảng Season đã tồn tại cùng `matches.rank_season_id`, nhưng table comment rỗng, không có marker migration v1. Không coi schema hiện hữu là bằng chứng file migration đã chạy. **BLOCKED áp dụng migration** cho đến khi đối soát/adoption và kiểm thử restore xong. Xem trạng thái test mới nhất trong audit; metadata read-only pass không thay constraint/DML tests.

Không có script bootstrap core đầy đủ trong repository; hai SQL trong `src/test/resources` là fixture tối giản, không được dùng làm schema ứng dụng. `docker-compose.yml` cũng không có init SQL và trỏ `sporthub_j2ee`, nên không chạy Compose cho đợt acceptance. Theo lựa chọn user chỉ hai migration Support đã được phục hồi từ Git; 11 file còn lại tiếp tục bị xóa. Không tự đọc/clone database chính. Schema hiện hữu cần đối soát theo quy trình bên dưới, không import đè hay xóa dữ liệu để ép test chạy.

Đã tạo structure-only export chỉ để review và backup data **của database test** trong thư mục local bị Git ignore `.audit-local/rank-seasons-acceptance/`. Backup có SHA-256 trong `backup-evidence.txt`, **restoreVerified=false**; chưa import/chưa chạy DDL. Không dùng evidence này để tự đặt `backupVerified=true`. File backup có thể chứa hash/thông tin tài khoản test, không commit/chia sẻ log hoặc dump thô.

## Workbench: export/import structure-only khi thiếu core DDL

Các tên điều khiển dưới đây theo [manual Workbench](https://dev.mysql.com/doc/workbench/en/wb-admin-export-import-management.html) và [source giao diện chính thức](https://github.com/mysql/mysql-workbench/blob/8.0/plugins/wb.admin/frontend/wb_admin_export.py). Agent không kết nối nguồn chính; nếu cần schema nguồn khác, owner tự thao tác export, chỉ cung cấp file cấu trúc.

1. Trong connection nguồn **được owner chọn để lấy schema**, mở **Server → Data Export**, chọn schema và các bảng cần thiết.
2. Chọn **Dump Structure Only**; không để **Dump Structure and Data** hoặc **Dump Data Only**. Chọn **Export to Self-Contained File** và vị trí `.sql` riêng. Bỏ **Include Create Schema**; không xuất stored routines/events cho bản core này. **Start Export**, chờ export hoàn tất.
3. Mở file SQL bằng editor để kiểm tra trước import. Bản core không được chứa INSERT/REPLACE data, CREATE DATABASE/USE trỏ nguồn, tên schema nguồn được qualify trong DDL, hoặc các câu DROP/TRUNCATE/DELETE. Dump có thể tự sinh DROP và session FK toggle dù chọn structure-only; gặp chúng thì dừng để review/sắp xếp dependency, không chạy nguyên file và không tắt FK để vượt lỗi. Giữ nguyên file gốc làm bằng chứng, chỉnh bản review riêng khi cần.
4. Cung cấp đường dẫn file để đối chiếu với Entity/schema hiện hữu. Đặc biệt ghi rõ nguồn có Season sẵn hay chưa; không tự bỏ Season/FK khỏi dump rồi coi đó là baseline đã duyệt.
5. **Chỉ với schema đích rỗng đã xác minh** hoặc instance test cô lập được duyệt dùng cùng tên: mở connection đích, chạy `USE sporthub_j2ee_testing; SELECT DATABASE(),@@hostname,@@port,@@version,@@foreign_key_checks;`. Mở **Server → Data Import**, chọn **Import from Self-Contained File**, chọn **Default Target Schema: sporthub_j2ee_testing**. Chỉ **Start Import** khi SQL đã được review, đúng dependency order và giữ FK enabled. Theo dõi Import Progress, dừng khi có lỗi.
6. Refresh schema và đối chiếu SHOW CREATE/cột/FK/index/count. Không chỉ dựa vào Default Target Schema: nếu dump có USE/schema-qualified SQL, lựa chọn đích có thể bị bỏ qua.

**Database hiện tại ở port 3306 có 26 bảng, nên không thực hiện bước 5 bằng cách import đè lên đó.** Structure hiện tại đã được agent export read-only thành `.audit-local/rank-seasons-acceptance/current-test-structure-review.sql`, không có data/DROP/FK toggle, sắp theo FK dependency; đây là bản review của schema đang có, không phải core DDL chính thức hoặc migration thay thế.

Thứ tự triển khai cần dựa vào trạng thái thực tế:

- Core schema baseline đã review (bao gồm Auth/Support/Tournament/Team cần thiết), rồi đối soát Google password nullability/Support extensions. Không chạy lại `20261104_google_support.sql` nếu các cột/bảng đã có: script ALTER này không phải bootstrap/idempotent toàn phần.
- Đối soát Match canonical column names + Rank, rồi FK MatchParticipant. Hai migration Rank/History cũ đang bị xóa nên cần quyết định riêng nếu thực sự cần chúng; không tự khôi phục/chạy.
- Khi core hợp lệ, giải quyết schema Season đã có nhưng thiếu marker: review toàn bộ metadata/CHECK và dữ liệu, backup + restore thử. Không tự đổi table comment để ép guard pass, không DROP các bảng Season đang có.
- Sau đó mới chạy preflight/migration Season, rerun và opt-in constraint tests. Với schema đã có đủ Season do ORM/source khác tạo, cần đường adoption có preflight/evidence riêng; không ghi nhận như đã chạy fresh migration.

Preflight đã được sửa riêng phần nhận diện literal escaped trong `generation_expression` của MySQL INFORMATION_SCHEMA. DDL/business constraints giữ nguyên; test read-only lấy đúng SELECT từ file migration để kiểm chứng trên metadata thực tế. Việc đó không bỏ qua marker/backup hoặc tự tiếp nhận bảng hiện hữu.

**Không khởi động application main với `ddl-auto=update` để thay migration.** Sau khi chuẩn bị schema/migration đã được review, chạy app bằng cấu hình test riêng `spring.jpa.hibernate.ddl-auto=validate` (không sửa `.env` thật). Hibernate tạo bảng không kèm version comment của migration; script sẽ từ chối nhận bảng không rõ nguồn gốc làm migration đã áp dụng.

## Preflight và backup

1. Chỉ schema **`sporthub_j2ee_testing`** được phép. Kiểm tra DB_URL/environment/launch configuration vì có thể override default; không in credential/query string chứa bí mật. Xác nhận trên chính connection: `SELECT DATABASE(),@@hostname,@@port,@@version,@@foreign_key_checks;`.
2. Cần MySQL >=8.0.16 để CHECK được enforced, bảng InnoDB, ID signed BIGINT theo JPA. DBML cũ dùng logical INT; các cột Season mới ghi kiểu physical BIGINT/DATETIME(6), không tự ép kiểu bảng cũ.
3. Nếu có dữ liệu cần giữ: backup trước, ghi mã hash và vị trí an toàn ngoài Git; test restore trong môi trường đã được owner chấp thuận, đối chiếu schema/count/checksum và ghi evidence. Một file dump tồn tại chưa chứng minh restore được. Không dump password/token vào audit/log.
4. Dừng application/DDL writers; chỉ một migration runner. Fresh session, không transaction chờ; giữ FK checks enabled, bật stop-on-error. Không dùng `--force` hoặc `FOREIGN_KEY_CHECKS=0`.
5. Review orphan, unique Rank(user,sport), FK Rank/History, core PK/engine. Migration tự preflight lại; gặp thiếu cột/FK/index/type/orphan thì dừng, không sửa data để vượt gate.
6. Ghi trước `SHOW CREATE TABLE` của core và checksum/count `user_sport_ranks`, `matches`, `match_participants`. Quyền cần: SELECT/information_schema, CREATE TABLE, ALTER matches, REFERENCES, CREATE/ALTER ROUTINE và EXECUTE trong schema test. Không thay quyền toàn server theo hướng dẫn này.

## Áp dụng khi đủ điều kiện

Trong session Workbench/CLI dành riêng cho test:

```sql
USE sporthub_j2ee_testing;
SELECT DATABASE(), @@hostname, @@port, @@version, @@foreign_key_checks;
SET @sporthub_season_migration_confirm='SEASON_SCHEMA_BACKUP_VERIFIED';
```

Sau khi backup/restore/prerequisite thật sự được kiểm tra, chạy toàn bộ [20261111_rank_seasons.sql](20261111_rank_seasons.sql) trong cùng session, dừng khi có lỗi. Biến xác nhận là trách nhiệm người vận hành, không tự tạo backup hoặc cấp chấp thuận. Script chỉ chấp nhận test schema này, không được đổi guard để chạy database chính.

Script tạo hai bảng, FK/index/CHECK và `matches.rank_season_id BIGINT NULL`. Không INSERT/UPDATE/DELETE business rows; không auto-backfill trận cũ hoặc reset rank. FK mới RESTRICT/RESTRICT. `active_sport_id` là generated virtual column với UNIQUE: chỉ một ACTIVE **hoặc** CLOSING trên mỗi sport; UPCOMING/CLOSED có NULL key.

Kết quả fresh path hiện là `FRESHLY_APPLIED`; rerun đúng schema v1 trả `ALREADY_APPLIED` kèm `schema_origin` phân biệt fresh/adopted. Table comment base `SportHub rank seasons phase12 v1` hoặc marker adoption riêng kết hợp kiểm tra column/type/nullability/default/index/FK/check giúp phát hiện phiên bản/partial migration. Bảng có sẵn khác cấu trúc/không có marker vẫn bị v1 từ chối; dùng quy trình adoption đã review phía trên. Schema đã ALTER/tamper thủ công cần strict review CHECK definitions và `SHOW CREATE TABLE`, không chỉ tin table comment.

Hai CREATE TABLE và ALTER Match là các DDL riêng, **toàn script không atomic**. MySQL có implicit commit; lỗi bước sau có thể để lại bảng/helper đã tạo. Không có down script xóa dữ liệu/archive. Advisory lock chỉ phối hợp CALL migration, không thay việc dừng DDL runner/writers bên ngoài.

Xác minh sau chạy:

```sql
SHOW CREATE TABLE rank_seasons;
SHOW CREATE TABLE user_season_rank_results;
SHOW CREATE TABLE matches;
SELECT table_name,constraint_name,column_name,referenced_table_name,referenced_column_name
FROM information_schema.key_column_usage
WHERE table_schema=DATABASE()
  AND constraint_name IN ('fk_rank_season_sport','fk_season_result_season','fk_season_result_user','fk_match_rank_season');
SELECT table_name,index_name,non_unique,seq_in_index,column_name
FROM information_schema.statistics
WHERE table_schema=DATABASE() AND table_name IN ('rank_seasons','user_season_rank_results','matches');
SELECT constraint_name,enforced FROM information_schema.table_constraints
WHERE constraint_schema=DATABASE() AND table_name IN ('rank_seasons','user_season_rank_results') AND constraint_type='CHECK';
```

Đối chiếu checksum/count legacy trước/sau. Tất cả Match cũ phải vẫn giữ `rank_season_id=NULL`; các giá trị rating/counters/history cũ không đổi. Dừng writers là điều kiện cần để đối chiếu có ý nghĩa.

## Kiểm thử có kiểm soát

H2 tests không thay MySQL migration tests. Sau khi owner chuẩn bị đúng core schema và có bằng chứng backup/restore, từ `sporthub-api`:

```powershell
mvn -B -ntp '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=<absolute-evidence-path>' test
```

Test kiểm tra URL và `SELECT DATABASE()` trước thao tác ghi, từ chối mọi database khác. Thiếu core/backup/evidence thì **skip với lý do BLOCKED**, không xem là migration pass. Test không gọi main hoặc ddl-auto, không tạo core schema. Chỉ sau gates mới chạy migration thực, rerun, kiểm FK, unique numbering/live slot/snapshot, giữ digest Rank/Match/History cũ.

Fixtures mang prefix ngẫu nhiên `SHSEASONP2_`, chỉ tạo user/sports/season/snapshot mới. Toàn bộ fixture DML trong transaction được rollback trong finally, không xóa dữ liệu ngoài fixture. Auto-increment có thể có khoảng trống sau rollback. DDL migration được giữ lại; rollback DML không rollback DDL. Không dùng test này trên dữ liệu có writer hoạt động.

## Recovery và Phase 3

Nếu preflight lỗi: business table chưa thay đổi, giữ lỗi/metadata để đối soát. Helper procedure có thể còn; chỉ rerun sau khi nguyên nhân được owner xử lý. Nếu một DDL đã thành công rồi bước sau lỗi: kiểm tra đầy đủ cấu trúc/version comment; rerun có kiểm tra trước khi tiếp tục. Không DROP bảng để tạo điều kiện retry. Nếu cần khôi phục backup, làm theo recovery plan đã thử và được chấp thuận; không tự restore đè dữ liệu phát sinh.

Chưa bật writer activation/close/reset. `UserSportRank` vẫn là dữ liệu legacy/current như trước. Snapshot chỉ đọc qua Repository, immutable trong ORM, không cascade; SQL/DB admin vẫn có thể thay dữ liệu nên retention/privileges cần chốt riêng. `final_position` được lưu, tie-break chưa chốt. UTC cho Season mới là đề xuất representation; không chuyển timezone legacy.

Lịch không trùng giữa nhiều dòng không được UNIQUE live slot giải quyết. Writer Phase 3 phải trong cùng transaction: lock Sport → locking/current-read intervals `[start,end)` → validate overlap → persist; các đường sửa lịch cũng phải dùng contract này. SQL tùy ý có thể chèn UPCOMING trùng lịch; chưa có public writer/API ở Phase 0–2. Lock order với Match/Court/Booking và policy legacy/cross-season phải được thống nhất trước tích hợp.

DBML gốc: [sporthub.dbml](../sporthub.dbml). Structural check từ repo root:

```powershell
node sporthub-api/scripts/check-rank-seasons-dbml.cjs --baseline=HEAD
```

Đã giữ nguyên 33 bảng/cột và 68 quan hệ cũ, bổ sung thành 35 bảng/72 quan hệ. Structural checker không thay official parser. Đợt này cài `@dbml/core` bị mạng sandbox chặn; chưa xác nhận dbdiagram.io UI. Khi môi trường có network/parser, có thể cài tooling vào `target/seasons-phase-12/dbml-tools` rồi chạy checker với `--require-official` (parser `dbmlv2`), sau đó mở **chính file gốc** trong dbdiagram.io. Không tạo DBML thay thế hoặc dùng export toàn DBML để migrate core: file cũ vẫn có logical INT và các khác biệt physical pre-existing.
