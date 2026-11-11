# Rank Seasons Phase 2.5 — MySQL schema adoption & acceptance

Ngày kiểm chứng: **11/11/2026, Asia/Bangkok**. Nhánh `feat/rank-seasons`, HEAD `a0f41e8`. **Trạng thái tổng: PARTIAL** — restore, schema adoption và MySQL constraint acceptance **DONE**; official DBML parser và lifecycle Maven chuẩn còn **BLOCKED** trong môi trường này. Chưa đủ để tuyên bố toàn bộ acceptance Phase 0–2 hoàn tất hoặc bắt đầu triển khai Phase 3.

Đối chiếu [kế hoạch chính](../plans/rank-seasons-implementation-plan.md), [audit trước](rank-seasons-phase-1-2-audit.md), [v1 SQL](../database/migrations/20261111_rank_seasons.sql), [README](../database/migrations/20261111_rank_seasons_README.md), DBML, Entity/Repository và tests hiện hữu. Không thay Entity/Repository, K=32, Match History, dữ liệu legacy, scheduler, activation/reset hoặc giao diện Season. Không commit/push/merge; giữ toàn bộ thay đổi trước lượt này và 11 file đang bị xóa theo quyết định user.

## 1. Metadata thực tế và exact/compatible comparison

Connection được xác nhận trước khi ghi: **localhost:3306 / sporthub_j2ee_testing**, MySQL **8.0.46**, `foreign_key_checks=1`. Có **26 BASE TABLE, đều InnoDB**, đủ 5/5 core tables. Default/table collation của Season là `utf8mb4_0900_ai_ci`; v1 không ghi charset/collation riêng, kế thừa database default.

Hai bảng Season và `matches.rank_season_id` đã tồn tại trước lượt này. Ban đầu hai table comments rỗng. Strict comparator chạy trên metadata thật: **159 đối chiếu MATCH, 0 lỗi không tương thích, 9 variance trước adoption; 7 variance sau adoption**. Đây là tương thích về định nghĩa/hành vi sau các normalization nêu rõ dưới đây, **không phải byte-for-byte identical CREATE TABLE**. Không sửa khác biệt để giả lập fresh migration.

### Columns

Các dòng dưới đều khớp SQL v1 và JPA. `—` là không có default riêng (`INFORMATION_SCHEMA.COLUMN_DEFAULT IS NULL`); nullable cột được ghi tường minh. BIGINT/INT đều signed; numeric precision/scale tương ứng 19/0 và 10/0. Varchar dùng utf8mb4/table collation; DATETIME có fractional precision 6.

| Bảng/cột | SQL type | Nullable | Default / extra |
|---|---|---|---|
| rank_seasons.id | BIGINT | NO | —; PK, AUTO_INCREMENT |
| rank_seasons.sport_id | BIGINT | NO | —; FK |
| rank_seasons.season_number | INT | NO | — |
| rank_seasons.name | VARCHAR(150) | NO | — |
| rank_seasons.start_at | DATETIME(6) | NO | — |
| rank_seasons.end_at | DATETIME(6) | NO | — |
| rank_seasons.status | VARCHAR(20) | NO | UPCOMING |
| rank_seasons.reset_ratio | DECIMAL(3,2) | NO | 0.50; precision/scale 3/2 |
| rank_seasons.closed_at | DATETIME(6) | YES | NULL |
| rank_seasons.created_at | DATETIME(6) | NO | — |
| rank_seasons.updated_at | DATETIME(6) | NO | — |
| rank_seasons.version | BIGINT | NO | 0; JPA @Version |
| rank_seasons.active_sport_id | BIGINT | YES | VIRTUAL GENERATED CASE |
| user_season_rank_results.id | BIGINT | NO | —; PK, AUTO_INCREMENT |
| user_season_rank_results.season_id | BIGINT | NO | —; FK |
| user_season_rank_results.user_id | BIGINT | NO | —; FK |
| user_season_rank_results.final_rating | INT | NO | — |
| user_season_rank_results.final_tier | VARCHAR(30) | NO | — |
| user_season_rank_results.final_position | INT | NO | — |
| user_season_rank_results.ranked_matches | INT | NO | 0 |
| user_season_rank_results.wins | INT | NO | 0 |
| user_season_rank_results.losses | INT | NO | 0 |
| user_season_rank_results.draws | INT | NO | 0 |
| user_season_rank_results.next_season_initial_rating | INT | NO | — |
| user_season_rank_results.archived_at | DATETIME(6) | NO | — |
| matches.rank_season_id | BIGINT | YES | NULL; không generated |

Generated expression tương đương chính xác `CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END`. Comparator parse AST, giữ ý nghĩa ngoặc AND/OR, chỉ normalize backticks, charset introducers/escaped quotes metadata, số và thứ tự tập IN/AND/OR. Syntax không hỗ trợ thì fail closed. Không strip mọi ngoặc rồi so chuỗi.

### PK, FK, indexes, CHECK và các variance

| Định nghĩa | Kết quả |
|---|---|
| Hai PK(id) | MATCH; full single-column unique BTREE |
| uk_season_sport_number(sport_id,season_number) | MATCH, UNIQUE |
| uk_season_live_sport(active_sport_id) | MATCH, UNIQUE |
| idx_season_sport_window(sport_id,start_at,end_at) | MATCH |
| idx_season_status_window(status,start_at,end_at) | MATCH |
| uk_season_result_user(season_id,user_id) | MATCH, UNIQUE |
| idx_season_result_position(season_id,final_position,user_id) | MATCH |
| idx_season_result_user(user_id,season_id) | MATCH |
| matches.idx_matches_rank_season(rank_season_id) | MATCH |
| fk_rank_season_sport → sports.id | MATCH target/type; action variance bên dưới |
| fk_season_result_season → rank_seasons.id | MATCH target/type; action variance bên dưới |
| fk_season_result_user → users.id | MATCH target/type; action variance bên dưới |
| fk_match_rank_season → rank_seasons.id | MATCH target/type; đúng một FK trên cột này |
| ck_rank_season_definition | MATCH toàn biểu thức; ENFORCED=YES |
| ck_season_result_values | MATCH toàn biểu thức; ENFORCED=YES |
| Full Season column/index/FK sets | MATCH; không thiếu/extra không giải thích được |

Mọi index được so cả tên, thứ tự/key part, uniqueness, BTREE, visible YES, ascending, không prefix/function. CHECK definition bao gồm season_number>0, khoảng thời gian, ratio=0.50, version>=0, tập trạng thái và closed_at; snapshot gồm nonnegative values, vị trí>0, tổng trận=wins+losses+draws, `next=floor(final*0.50)`. Chỉ đếm metadata không đủ để công nhận enforcement; DML tests ở mục 5 đã thực thi riêng.

Các khác biệt được giữ lại:

- **2 column-order variance:** thứ tự physical hai bảng khác CREATE v1. Các cột/type/default không đổi; JPA và SQL đều dùng named columns, không reorder dữ liệu.
- **4 FK-action variance:** metadata DELETE/UPDATE là NO ACTION thay RESTRICT. Với InnoDB chúng tương đương, kiểm tra ngay, không deferred; [MySQL manual](https://dev.mysql.com/doc/refman/8.0/en/create-table-foreign-keys.html) xác nhận. Không drop/recreate FK để đổi từ khóa.
- **1 extra CHECK:** `rank_seasons_chk_1`, ENFORCED=YES, đúng tập status bốn giá trị đã nằm trong `ck_rank_season_definition`; redundant, không thêm hạn chế mới. Không bỏ CHECK này.
- **2 comment mismatch trước adoption:** rỗng so với base marker. Sau quy trình có evidence mới đổi sang marker có nguồn gốc **ADOPTED_EXISTING_SCHEMA**; không tự sửa comment trước review/restore.

SHOW CREATE thật của hai bảng Season và Match sau adoption được nhúng ở phụ lục. Local evidence còn giữ `show-create-before.sql`, `metadata-before.json` và `show-create-after-adoption.sql`; trước/sau chỉ hai comments đổi, schema attestation không đổi. AUTO_INCREMENT high-water marks không phải row data, có thể tăng sau rollback fixture.

## 2. Nguồn gốc schema: fact và giả thuyết

**Đã xác minh:** bảng tồn tại trước acceptance, metadata trước adoption ghi create time hai bảng Season khoảng `2026-11-11 12:38:19`, comments rỗng, cột Match/FK/index đã có, không có bằng chứng v1 đã tạo chúng. Application config hiện hữu có `ddl-auto=update`, nhưng đợt này không khởi động application; user xác nhận đã dừng writers/ddl-auto.

**Giả thuyết:** thứ tự cột gần alphabet và enum CHECK dư thừa có thể từ ORM schema generation, script khác hoặc thao tác tay. Không có server DDL log/binlog/audit trail chứng minh người/công cụ đã tạo. Không khẳng định Hibernate đã tạo bảng, kể cả nhận định cũ trong audit trước. Marker mới ghi nhận **adoption sau xác minh**, không chứng nhận lịch sử fresh migration.

## 3. Backup/restore evidence thực tế

Owner cho phép rõ tạo và restore `sporthub_j2ee_restore_verify` tại localhost:3306; schema này được kiểm tra **chưa tồn tại** trước CREATE. Không import đè `sporthub_j2ee_testing`, không kết nối database chính, không tạo database tùy ý khác.

Backup dùng lại: `.audit-local/rank-seasons-acceptance/sporthub_j2ee_testing-1794376711309-backup.sql`.

| Evidence | Giá trị |
|---|---|
| Backup SHA-256 xác minh trước restore | `d0fc3c46d40040bde5ec3a2d8b370745bd340d2ace2ad6d5399a723515f63a5d` |
| Restore source/target | localhost:3306/sporthub_j2ee_testing → sporthub_j2ee_restore_verify |
| Base tables nguồn/đích | 26/26, exact inventory |
| Shape digest nguồn/đích, gồm comments/FK/index/CHECK | `4be3e1d01498a1b609d5f82edb129f6ec0c379a55672cfd79b8e285cf31c26af` |
| Data digest nguồn/đích | `a5b991c615a9af037bff870ea937e73efe7f76b87f362e4125476c912444cb24` |
| FK checks | 1 trong toàn bộ restore |
| Source shape/data trước/sau restore | Không đổi |
| Kết quả | **PASS, restoreVerified=true** sau khi restore + đối chiếu thật |

Nonempty tables nguồn/đích khớp: users 4, user_profiles 4, user_roles 6, sports 6, roles 4, permissions 40, role_permissions 84, time_slots 17. Các bảng còn lại trong inventory 26 bảng đều 0 row, gồm Rank/Match/History/Season/snapshot. Digest được tính riêng mỗi bảng bằng SHA-256 các row hashes đã sort, mỗi field framed bằng byte length/null marker; giữ duplicate row multiplicity, không xuất dữ liệu tài khoản. Digest aggregate so toàn bộ bảng. Đối chiếu cấu trúc gồm ordinal/type/default/generated, charset/collation, engine/row format/options, FK/actions, index và enforced CHECK. Loại tên schema tự tham chiếu và next AUTO_INCREMENT khỏi shape digest; không bỏ constraint hay cột.

Dump chứa DROP, LOCK và mysqldump session boilerplate. Restore verifier parse/whitelist **trước DDL**, chỉ thực thi CREATE TABLE + INSERT, theo FK dependency order. Các DROP/LOCK/UNLOCK/FK-disable SET không được thực thi. Executable comment khác bị từ chối. Không hề dùng `SET FOREIGN_KEY_CHECKS=0`. Đích restore hiện có 26 bảng, tool sẽ từ chối import lại; không tự clear/drop để thử lần nữa.

Evidence JSON local: `.audit-local/rank-seasons-phase25/restore-evidence.json`, `restore-metadata.json`, `restore.log`. Sidecar backup cũ chỉ được chuyển true sau PASS và trỏ tới JSON mới; `backup-check.json` ban đầu false được giữ làm lịch sử. Backup/evidence có thể chứa thông tin test, thư mục bị Git ignore, không commit dump hoặc credentials.

## 4. Adoption strategy và DDL/DML đã chạy

Thêm [20261111_rank_seasons_adopt.sql](../database/migrations/20261111_rank_seasons_adopt.sql) dưới dạng **template fail closed khi chưa render**. Chỉ `sporthub_j2ee_testing` được nhận diện; URL, SELECT DATABASE(), port và FK setting được kiểm trước ghi. Runner yêu cầu owner-confirmed stopped writers và execution opt-in. Strict semantic review + restore evidence phải PASS, source data/shape vẫn khớp backup; lần đầu chỉ nhận Season/snapshot trống và Match không có season binding.

Renderer gắn literal SHA của schema review, backup và restore evidence vào SQL local, không nhận một chuỗi schema hash tùy ý để bỏ qua review. SQL lấy advisory lock chung với v1, kiểm active connections/transactions khác, tái tính toàn bộ metadata fingerprint ngay trước COMMENT DDL. Fingerprint gồm cả Match indexes/FKs/CHECK và full Season definitions; không gồm comment để adoption không tự làm hash drift. Receipt gắn template/evidence hashes để rerun không tự attestation lại schema đã drift.

Schema fingerprint thực tế trước/sau: `c6df1a2c6822ba65713d04f6e7b790b53092d5edc1b40be0b5bdf5f66e6c46ff`. Restore evidence SHA trong receipt: `f1ea1707dae6b075fa1e4d2173f98c6ca7f626a60eb43f55c364be2b9d93f1a0`.

Thao tác thực tế:

1. **Restore DB được duyệt:** CREATE DATABASE cô lập, 26 CREATE TABLE và INSERT từ backup theo dependency; không DROP/recreate bảng hiện hữu.
2. **Nguồn test:** helper procedure DDL và đúng hai ALTER TABLE COMMENT:

   ```sql
   ALTER TABLE rank_seasons COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';
   ALTER TABLE user_season_rank_results COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';
   ```

   Đây là output của guard adoption sau review/restore, **không phải hướng dẫn chạy hai ALTER riêng lẻ**. Không thay column/default/CHECK/index/FK, không DML vào dữ liệu hiện hữu. All-table data digest trước/sau vẫn `a5b991…cb24`.
3. **Rerun thật:** `ALREADY_ADOPTED_EXISTING_SCHEMA`, không ALTER lại bảng; receipt giữ origin ADOPTED. Chạy sai fingerprint có chủ đích bị SQLSTATE **45000**, không đổi schema/data. Dọn đúng helper procedure của runner sau negative test, không đụng routine nghiệp vụ.
4. **V1 preflight/migration script chạy thật sau adoption và rerun:** trả `ALREADY_APPLIED`, origin ADOPTED. V1 không tạo hai bảng lần này. Fresh path đổi status thành `FRESHLY_APPLIED`, base marker giữ riêng; guard từ chối partial/mixed adopted origins, không hoàn tất adoption qua fresh CREATE path. **Fresh CREATE path chưa được chạy trong đợt này**.
5. **Constraint tests:** DML chỉ tạo/chỉnh fixture mới trong transaction trên nguồn testing, rollback finally. Không chạy Season lifecycle service/reset/activation. Không DML nghiệp vụ trên database khác.

Hai COMMENT DDL implicit commit riêng; script không atomic toàn bộ. [MySQL manual về implicit commit](https://dev.mysql.com/doc/refman/8.0/en/implicit-commit.html) là căn cứ recovery. PREPARED receipt và hai marker cho phép phát hiện partial adoption. Khi chỉ một comment thành công: dừng, đối chiếu lại strict definitions/evidence/digests, rồi rerun với cùng attestation nếu không drift để hoàn tất. **Chưa fault-inject partial COMMENT failure trên MySQL**; không tuyên bố recovery case đó PASS. Nếu khác định nghĩa: dừng, lập additive/corrective migration riêng được review; không ép marker, DROP/recreate hay restore đè. Advisory lock không thay việc dừng writers ngoài luồng.

## 5. MySQL integration acceptance

`RankSeasonMysqlMigrationTest`: **2 PASS, 0 FAIL/ERROR, 0 SKIPPED** ở lần chạy opt-in sau khi sửa fixture; chạy lại cùng 2 test sau khi bổ sung guard chống partial/mixed origin của v1 cũng đạt. Tách biệt hai test:

- Test metadata chạy SELECT normalization từ đúng file v1 trên MySQL thật, chỉ read-only.
- Test migration/constraint có xác minh JSON restore, strict schema và data digest, chạy SQL v1/rerun, sau đó DML enforcement thật.

Đã kiểm UNIQUE sport/season_number; ACTIVE chặn CLOSING và CLOSING chặn ACTIVE cùng sport; sport khác độc lập; nhiều UPCOMING/CLOSED cùng sport hợp lệ; UNIQUE snapshot(season,user). CHECK chặn ratio 0.25, thời gian rỗng, status ngoài tập, CLOSED thiếu closed_at, version âm, tổng trận sai và next rating sai; `351 * 0.50 → floor=175` được nhận. FK sport/season/user và **Match.rank_season_id** thực sự chặn ID không tồn tại; parent delete bị RESTRICT; Match season NULL và gán FK hợp lệ đều được thử.

Fixture prefix ngẫu nhiên SHSEASONP2_, gồm user/sports/season/snapshot và Tournament/Round/Match tối thiểu chỉ để thử FK. Không cài nghiệp vụ Bracket/Registration/Roster. Rollback finally, xác minh toàn bộ **26 table digests không đổi**. AUTO_INCREMENT có khoảng trống là tác dụng rollback bình thường; không reset counters để che giấu.

**Lỗi trung gian đã xử lý, không bỏ khỏi báo cáo:** lần opt-in đầu 1 PASS/1 ERROR vì fixture chèn `users.created_at` trong khi schema thật và User entity không có cột đó. Đã sửa INSERT chỉ dùng username/email/status, không sửa bảng. Fixture sports trước lỗi đã rollback. Log lỗi giữ `mysql-acceptance-first-failure.log`; lần chạy lại 2/2 PASS ở `mysql-acceptance.log` và XML riêng.

Opt-in thực tế dùng Surefire sau compile workaround (không thay kết quả lifecycle Maven chuẩn):

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' surefire:test
```

## 6. Regression và DBML

| Kiểm chứng thực tế | Kết quả |
|---|---|
| RankSeasonJpaTest | **12 PASS** |
| MatchRankIntegrationTest | **26 PASS** |
| EloServiceTest | **2 PASS** |
| SupportMigrationTest, không loại Support | **2 PASS** |
| SeasonSqlExpressionTest / SeasonMysqlScriptTest mới | **5 + 2 PASS**, nằm trong tổng backend |
| Backend toàn suite, Surefire cuối | **161 total = 157 PASS + 4 SKIPPED**, 0 FAIL/ERROR |
| MySQL opt-in riêng | **2 PASS**, gồm metadata và constraint DML; không cộng nhầm vào 157 |
| Frontend toàn suite | **48 PASS / 14 files** |
| Maven lifecycle chuẩn `verify` | **BLOCKED (command exit 1)** tại testCompile, AccessDenied ZipFS/JAR |
| DBML structural/baseline/JPA–SQL names & types | **PASS: 35 bảng, 72 quan hệ** |
| Official @dbml/core parser | **BLOCKED**, chưa parse; install registry request EACCES |
| Import/render dbdiagram.io | Chưa xác minh |

4 skipped bình thường là RankSeasonMysqlMigrationTest 2 (opt-in không bật trong full suite) và RankHistorySeedMysqlTest 2 (opt-in cũ không bật). Không coi chúng PASS. MySQL Season opt-in đã chạy riêng như trên; seed Rank/History cũ không bật vì migration/fixtures đang bị xóa và target cũ không thuộc đợt này.

`mvn verify` đã chạy lại thật với `-Dmaven.compiler.fork=true`, không loại test/Support. Compiler JDK 21.0.12 gặp `java.nio.file.AccessDeniedException` khi ZipFS canonicalize/close `spring-boot-starter-3.2.5.jar`; main classes tồn tại nhưng testCompile không hoàn tất. Thử in-process và Maven cache mirror trong workspace cũng không khắc phục. Không sửa POM, không đánh dấu lifecycle pass, không tuyên bố đã chạy clean verify thành công.

Để vẫn kiểm thử được source mới: helper local dùng JavaCompiler API compile **199 main+test source** với dependency classpath hiện hữu, bỏ empty starter jars khỏi compiler classpath và không close file manager vướng sandbox. Compile có `--release 21 -parameters`, Lombok processing, output target/test-classes đứng trước main; sau đó `mvn ... surefire:test` chạy **toàn suite**. Lần workaround đầu thiếu `-parameters` gây 6 ModuleHttpSecurityTest failures do mất tên tham số reflection; đã sửa cờ của helper, compile lại và rerun toàn suite đạt 157/4. Không sửa controller/security để che lỗi tooling. Log cả hai lần được giữ. Kết quả Surefire này không chứng minh packaging/lifecycle Maven chuẩn.

Lệnh phải chạy ngoài sandbox, từ sporthub-api, để đóng blocker lifecycle:

```powershell
mvn -B -ntp '-Dmaven.compiler.fork=true' clean verify
# Sau khi xác nhận writers vẫn dừng và evidence còn khớp:
mvn -B -ntp '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
```

DBML **gốc giữ nguyên byte-for-byte so với đầu lượt Phase 2.5**, không tạo sơ đồ thay thế. Checker giữ đủ baseline 33 bảng/cột/68 quan hệ, hai bảng Season + Match nullable binding đưa tổng lên 35/72; đối chiếu tên/kiểu 25 cột với SQL và JPA attributes/joins đạt. Những INT logical ID legacy và chênh số bảng physical 26/logical 35 là hiện hữu, không tự tạo module Huy/Đạt để khớp diagram. Official parser chưa thể cài do network EACCES; `--require-official` exit 2. Cần môi trường có parser chạy:

```powershell
npm.cmd install --prefix sporthub-api/target/seasons-phase-12/dbml-tools --ignore-scripts --no-audit --no-fund @dbml/core
node sporthub-api/scripts/check-rank-seasons-dbml.cjs --baseline=HEAD --require-official
```

Sau đó mở chính `docs/database/sporthub.dbml` trên dbdiagram.io và xác minh sơ đồ; không coi checker local là bằng chứng render.

## 7. File thay đổi và reproducibility

**Sửa trong lượt này:** `20261111_rank_seasons.sql` (nhận marker adopted, status/origin phân biệt fresh), README migration (restore/adoption/commands/recovery), `RankSeasonMysqlMigrationTest.java` (script reader, evidence gate, sửa fixture User, thêm DML constraint cases), audit trước (link kết quả mới).

**Thêm:** adoption SQL template; `RankSeasonSchemaAudit.java`, `RankSeasonRestoreVerifier.java`, `RankSeasonAdoptionRunner.java`, `SeasonSqlExpression.java`/`SeasonSqlExpressionTest.java`, `SeasonMysqlScript.java`/`SeasonMysqlScriptTest.java`; báo cáo này. Các helper Java nằm test source, không có application API/bean mới.

Không sửa production Java/Entity/Repository/DBML/application.properties/.env/FE trong lượt này. Hai migration Support đã restore ở lượt trước được giữ nguyên nội dung HEAD, không thực thi lên MySQL. Các artifact riêng chứa log/metadata/backup/receipts nằm `.audit-local`, ngoài target để không mất khi IDE clean; không thêm vào Git. Cache mirror `.audit-local/maven-repository` tạo để thử xử lý compiler vẫn được giữ: bộ kiểm duyệt tự động từ chối thao tác dọn cache với lý do “blocked by policy”; không thử xóa bằng cách khác.

`git ls-files --deleted` vẫn đúng **11 file**, không khôi phục thêm:

- docs/audits/hoang-integration-contracts.md
- docs/audits/hoang-j2ee-final-audit.md
- docs/audits/hoang-j2ee-review-round-2.md
- docs/audits/hoang-match-history-fk-fix.md
- docs/audits/hoang-rank-ui-redesign.md
- docs/audits/hoang-ui-and-sql-seed-audit.md
- docs/database/dev-seeds/README.md
- docs/database/dev-seeds/sporthub-rank-history-cleanup.sql
- docs/database/dev-seeds/sporthub-rank-history-seed.sql
- docs/database/migrations/20261110_hoang_match_participant_fks.sql
- docs/database/migrations/20261110_hoang_rank_match.sql

**Rủi ro:** thiếu hai migration Rank/History và ba seed files khiến fresh checkout không tái tạo/kiểm chứng đầy đủ baseline Rank/Match/History từ repository; không có core bootstrap chính thức đầy đủ. Restore acceptance lần này chứng minh **backup cụ thể đã duyệt** khôi phục được, không chứng minh repo bootstrap từ trống. RankHistorySeedMysqlTest có thể lỗi khi bật opt-in vì file thiếu/target cũ; không đổi test để che việc đó, không tự restore 11 file trái quyết định user. Audit cũ bị xóa cũng làm mất bằng chứng contract trong working tree, có thể tra HEAD theo quyết định riêng sau này.

## 8. Blocker còn lại và quyết định Phase 3

**DONE:** exact metadata inventory và semantic review; restore thật vào đích trống được phép; adoption đúng nguồn gốc; rerun và drift rejection; v1 preflight/rerun; MySQL DML constraint tests và bảo toàn data digest; regression có Support; DBML structural 35/72.

**BLOCKED:** official DBML parser/render chưa xác minh; Maven lifecycle chuẩn chưa hoàn tất trong sandbox. Cần chạy hai nhóm lệnh ngoài sandbox nêu ở mục 6 và bổ sung evidence. Fresh CREATE path và partial-adoption fault recovery chưa chạy, được ghi rõ là giới hạn kiểm chứng. Baseline/seed reproducibility vẫn cần owner quyết định riêng về các file xóa, không nằm trong quyền tự khôi phục lượt này.

**Quyết định: chưa tuyên bố đủ toàn bộ acceptance để triển khai Phase 3.** MySQL blocker cũ về restore và unversioned Season schema đã được giải quyết; tổng Phase 2.5 vẫn PARTIAL vì hai acceptance checks môi trường còn thiếu. Trước writer Phase 3 vẫn cần chốt policy legacy, timezone, tie-break, cross-season/in-progress matches và lock order với Huy/Đạt theo kế hoạch; không dùng SQL fixture hoặc schema adoption làm bằng chứng module của hai người đã hoàn thành.

## Phụ lục — SHOW CREATE TABLE thực tế sau adoption

Snapshot ngay sau adoption, trước các DML fixture rollback. Không phải script import/bootstrap; trước adoption hai comments rỗng, còn định nghĩa dưới đây không đổi. AUTO_INCREMENT high-water marks sau test có thể khác.

```sql
-- SHOW CREATE TABLE evidence; read-only, not a migration/import file.
CREATE TABLE `rank_seasons` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `active_sport_id` bigint GENERATED ALWAYS AS ((case when (`status` in (_utf8mb4'ACTIVE',_utf8mb4'CLOSING')) then `sport_id` else NULL end)) VIRTUAL,
  `closed_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `end_at` datetime(6) NOT NULL,
  `name` varchar(150) NOT NULL,
  `reset_ratio` decimal(3,2) NOT NULL DEFAULT '0.50',
  `season_number` int NOT NULL,
  `start_at` datetime(6) NOT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'UPCOMING',
  `updated_at` datetime(6) NOT NULL,
  `version` bigint NOT NULL DEFAULT '0',
  `sport_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_season_sport_number` (`sport_id`,`season_number`),
  UNIQUE KEY `uk_season_live_sport` (`active_sport_id`),
  KEY `idx_season_sport_window` (`sport_id`,`start_at`,`end_at`),
  KEY `idx_season_status_window` (`status`,`start_at`,`end_at`),
  CONSTRAINT `fk_rank_season_sport` FOREIGN KEY (`sport_id`) REFERENCES `sports` (`id`),
  CONSTRAINT `ck_rank_season_definition` CHECK (((`season_number` > 0) and (`start_at` < `end_at`) and (`reset_ratio` = 0.50) and (`version` >= 0) and (`status` in (_utf8mb4'UPCOMING',_utf8mb4'ACTIVE',_utf8mb4'CLOSING',_utf8mb4'CLOSED')) and (((`status` = _utf8mb4'CLOSED') and (`closed_at` is not null)) or ((`status` <> _utf8mb4'CLOSED') and (`closed_at` is null))))),
  CONSTRAINT `rank_seasons_chk_1` CHECK ((`status` in (_utf8mb4'UPCOMING',_utf8mb4'ACTIVE',_utf8mb4'CLOSING',_utf8mb4'CLOSED')))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';

CREATE TABLE `user_season_rank_results` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `archived_at` datetime(6) NOT NULL,
  `draws` int NOT NULL DEFAULT '0',
  `final_position` int NOT NULL,
  `final_rating` int NOT NULL,
  `final_tier` varchar(30) NOT NULL,
  `losses` int NOT NULL DEFAULT '0',
  `next_season_initial_rating` int NOT NULL,
  `ranked_matches` int NOT NULL DEFAULT '0',
  `wins` int NOT NULL DEFAULT '0',
  `season_id` bigint NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_season_result_user` (`season_id`,`user_id`),
  KEY `idx_season_result_position` (`season_id`,`final_position`,`user_id`),
  KEY `idx_season_result_user` (`user_id`,`season_id`),
  CONSTRAINT `fk_season_result_season` FOREIGN KEY (`season_id`) REFERENCES `rank_seasons` (`id`),
  CONSTRAINT `fk_season_result_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`id`),
  CONSTRAINT `ck_season_result_values` CHECK (((`final_rating` >= 0) and (`final_position` > 0) and (`ranked_matches` >= 0) and (`wins` >= 0) and (`losses` >= 0) and (`draws` >= 0) and (`ranked_matches` = ((`wins` + `losses`) + `draws`)) and (`next_season_initial_rating` = floor((`final_rating` * 0.50)))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='SportHub rank seasons phase12 v1; ADOPTED_EXISTING_SCHEMA';

CREATE TABLE `matches` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actual_end_at` datetime(6) DEFAULT NULL,
  `actual_start_at` datetime(6) DEFAULT NULL,
  `created_at` datetime(6) DEFAULT NULL,
  `match_number` int NOT NULL,
  `next_match_slot` varchar(20) DEFAULT NULL,
  `rating_processed_at` datetime(6) DEFAULT NULL,
  `result_recorded_at` datetime(6) DEFAULT NULL,
  `scheduled_end_at` datetime(6) DEFAULT NULL,
  `scheduled_start_at` datetime(6) DEFAULT NULL,
  `status` varchar(30) DEFAULT NULL,
  `team1_score` int DEFAULT NULL,
  `team2_score` int DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  `court_id` bigint DEFAULT NULL,
  `next_match_id` bigint DEFAULT NULL,
  `rank_season_id` bigint DEFAULT NULL,
  `result_recorded_by` bigint DEFAULT NULL,
  `round_id` bigint NOT NULL,
  `tournament_team1_id` bigint DEFAULT NULL,
  `tournament_team2_id` bigint DEFAULT NULL,
  `tournament_id` bigint NOT NULL,
  `winner_tournament_team_id` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_matches_round_match_number` (`round_id`,`match_number`),
  KEY `idx_matches_court_schedule` (`court_id`,`scheduled_start_at`,`scheduled_end_at`),
  KEY `idx_matches_tournament` (`tournament_id`),
  KEY `idx_matches_round` (`round_id`),
  KEY `idx_matches_next_match` (`next_match_id`),
  KEY `idx_matches_rank_season` (`rank_season_id`),
  KEY `FK2tqi9ywalspufwx643diiyw7v` (`result_recorded_by`),
  KEY `FKfw6mwemgqd1313202bwss0gwk` (`tournament_team1_id`),
  KEY `FKhnnn9ew76f4qqb8mjpjkmngfi` (`tournament_team2_id`),
  KEY `FKmmxefmy7q50kyv151r495ism3` (`winner_tournament_team_id`),
  CONSTRAINT `FK2tqi9ywalspufwx643diiyw7v` FOREIGN KEY (`result_recorded_by`) REFERENCES `users` (`id`),
  CONSTRAINT `FK7tafcn2nqamuh4kq2fbhju8yc` FOREIGN KEY (`next_match_id`) REFERENCES `matches` (`id`),
  CONSTRAINT `FK9at6y4yc6k2kbtmqxkkh9xi0u` FOREIGN KEY (`court_id`) REFERENCES `courts` (`id`),
  CONSTRAINT `fk_match_rank_season` FOREIGN KEY (`rank_season_id`) REFERENCES `rank_seasons` (`id`),
  CONSTRAINT `FKeeniokyjgo5k6rmhjujatn27i` FOREIGN KEY (`tournament_id`) REFERENCES `tournaments` (`id`),
  CONSTRAINT `FKfw6mwemgqd1313202bwss0gwk` FOREIGN KEY (`tournament_team1_id`) REFERENCES `tournament_teams` (`id`),
  CONSTRAINT `FKhnnn9ew76f4qqb8mjpjkmngfi` FOREIGN KEY (`tournament_team2_id`) REFERENCES `tournament_teams` (`id`),
  CONSTRAINT `FKmmxefmy7q50kyv151r495ism3` FOREIGN KEY (`winner_tournament_team_id`) REFERENCES `tournament_teams` (`id`),
  CONSTRAINT `FKmtvwwbik21l08hnsk1sb5l4av` FOREIGN KEY (`round_id`) REFERENCES `tournament_rounds` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;


```
