# Rank Seasons — Phase 3B1 migration and acceptance

Ngày đối chiếu: 11/11/2026 (UTC+07). Phạm vi duy nhất: MySQL 8, `localhost:3306/sporthub_j2ee_testing`. Không dùng tài liệu này để migrate database chính.

## Thay đổi bổ sung

Migration: [`20261111_rank_seasons_match_integration.sql`](20261111_rank_seasons_match_integration.sql).

| Đối tượng | Thay đổi |
|---|---|
| `matches` | `start_sport_id BIGINT NULL`, `ranked_at_start BIT(1) NULL`; index `idx_matches_start_sport`; FK `fk_match_start_sport` → `sports.id` |
| `user_sport_ranks` | `rank_season_id BIGINT NULL`; index `idx_rank_current_season`; FK `fk_rank_current_season` → `rank_seasons.id` |
| `rank_season_match_results` | Receipt bất biến cho kết quả ranked thuộc Season: match, season, hai tournament team, scores, hai JSON actual-player ID lists, timestamp; 10 cột, PK identity, UNIQUE match, replay index `(season_id,id)`, hai team indexes, bốn FK và CHECK score |

Các FK mới RESTRICT/NO ACTION khi delete/update. CHECK yêu cầu hai team khác nhau, scores không âm và không hòa. JSON là danh sách actual players đã được service kiểm tra, không thay thế bảng roster; từng phần tử JSON không có FK riêng đến users.

Không thay đổi `matches.rank_season_id` đã có từ Phase 2. Các cột mới giữ NULL cho dữ liệu cũ; không có backfill, thay đổi rating, reset hoặc xóa History. Receipt mới được ghi cùng transaction Match/Rank/History; ID receipt là thứ tự replay theo sport, cho phép khoảng trống AUTO_INCREMENT sau rollback.

DBML gốc `docs/database/sporthub.dbml` đã cập nhật. Logical boolean của DBML tương ứng physical `BIT(1)` đã kiểm tra trên MySQL; không dùng DBML export để ghi đè schema.

## Preconditions và công cụ được hỗ trợ

Runner: `sporthub-api/src/test/java/com/sporthub/service/SeasonMatchMysqlSchema.java`; chạy độc lập, không khởi động ứng dụng và không chạy ddl-auto.

Trước mọi lần chạy ghi:

1. Xác minh URL **trước connection** và `SELECT DATABASE()` sau connection đều đúng testing tại localhost:3306; FK checks phải bật. Không sửa `.env` hoặc datasource để thử database khác.
2. Dừng mọi writer, app/IDE có ddl-auto và DDL helper. Kiểm tra processlist, open transactions và advisory lock; flag `writersStopped` chỉ ghi nhận xác nhận của owner, không tự dừng writers.
3. Phase 2 phải có metadata chuẩn và marker có nguồn gốc đã kiểm chứng. Cần backup trước DDL, hash và restore thật vào database cô lập đã được owner cho phép. Flag `backupVerified` hoặc table comment riêng lẻ không đủ.
4. Runner phải kiểm chứng được chuỗi evidence tại `.audit-local/rank-seasons-phase25` và `.audit-local/rank-seasons-phase3b1`. Các artifact local chứa backup nên không commit; checkout mới cần evidence hợp lệ của chính database đó, không sao chép marker hoặc giả lập JSON để vượt guard.
5. Không có partial columns, FK/index name collision, sai type/null/default, orphan hoặc schema drift. Dừng khi khác biệt; không DROP/recreate hoặc tắt FK để vượt lỗi.

Runner đối chiếu toàn bộ định nghĩa receipt, CHECK expression/enforcement, columns/defaults/nullability/JSON, indexes, FKs và digest toàn bộ schema/data. SQL có preflight riêng nhưng **không dùng chạy SQL thủ công hoặc đọc marker để thay thế full attestation của runner**.

## Lệnh ngoài sandbox

PowerShell, từ `sporthub-api`; cần JDK 21, Maven, dependencies và MySQL driver. Credentials được đọc trong process theo cấu hình hiện tại; không đưa mật khẩu vào command line hoặc output.

```powershell
mvn -B -ntp test-compile dependency:build-classpath '-Dmdep.outputFile=target/season-tools-classpath.txt'
$seasonToolCp = 'target/test-classes;target/classes;' + (Get-Content target/season-tools-classpath.txt -Raw).Trim()
java -cp $seasonToolCp com.sporthub.service.SeasonMatchMysqlSchema verify
```

`verify` chỉ đọc, dành cho schema đã migrate và đã có evidence restore 27 bảng. Nó từ chối khi evidence/hash/schema/data lệch; không tự cleanup hay repair.

Trên **schema trước 3B1 đã đủ gates**, runner áp dụng migration bằng:

```powershell
java '-Dsporthub.season.matchMigration=true' '-Dsporthub.season.writersStopped=true' -cp $seasonToolCp com.sporthub.service.SeasonMatchMysqlSchema apply
```

Đích hiện tại **đã APPLIED**. Không chạy lại để tạo mới; rerun có receipt VERIFIED và exact metadata chỉ trả `ALREADY_APPLIED_MATCH_INTEGRATION_V1`. Migration SQL SHA-256 đã chạy:

`d94659426b23982c9677812d5efb78139739fb1d185c4a867a9e6fbd96b55996`.

Sau fresh migration, phải backup mới và restore 27 bảng trước fixture. Owner đã cho phép và runner **đã thực hiện thành công** restore vào `sporthub_j2ee_restore_verify_3b1`. Target và backup này hiện tồn tại; **không chạy lại restore**. Runner từ chối overwrite cả database đích lẫn backup path. Lệnh được lưu để giải thích quy trình, chỉ dùng một lần khi đích thực sự chưa tồn tại và có chấp thuận phù hợp:

```powershell
java '-Dsporthub.season.restore3b1Approved=true' '-Dsporthub.season.writersStopped=true' -cp $seasonToolCp com.sporthub.service.SeasonMatchMysqlSchema restore
```

Restore parser chỉ nhập CREATE/INSERT đã kiểm tra và theo thứ tự FK, bỏ qua DROP/LOCK/FK-toggle boilerplate của mysqldump. Chỉ ghi `restoreVerified=true` sau khi đủ 27 bảng, full schema/FK/index/CHECK, row counts và data digests khớp, source không đổi. Đây là ngoại lệ restore đã được owner cho phép; business fixtures vẫn chỉ ghi testing.

## Integration acceptance

Sau readonly `verify` PASS và writers vẫn dừng:

```powershell
mvn -B -ntp '-Dtest=SeasonMatchIntegrationH2Test,SeasonMatchIntegrationMysqlTest,RankSeasonLifecycleMysqlTest,RankSeasonMysqlMigrationTest' '-Dsporthub.season.match.mysql=true' '-Dsporthub.season.lifecycle.mysql=true' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
mvn -B -ntp clean verify
node scripts/check-rank-seasons-dbml.cjs --require-official
```

Trong sandbox hiện tại, compile Maven bị JDK ZipFS AccessDenied; đã dùng JavaCompiler helper lọc JAR không chứa class để compile cả 216 source, rồi `surefire:test`. Đây là bằng chứng source/tests riêng, không thay thế fresh Maven lifecycle. Muốn kiểm chứng official DBML parser phải cài `@dbml/core` trong môi trường có registry access, theo đường dẫn discovery của script; structural PASS không chứng minh dbdiagram.io render.

Positive Match tests dùng **production provenance** và real persistence, nhưng roster external gateway được stub bằng fixture-owned IDs. Test riêng gọi gateway JDBC thật đã chứng minh fail-closed vì thiếu `tournament_team_members`. Không coi kết quả này là acceptance module Registration/Roster/Booking hoặc REST deployment.

## Recovery và bảo toàn dữ liệu

MySQL DDL không atomic xuyên suốt nhiều ALTER/CREATE. Runner ghi receipt `PREPARED` trước DDL, chỉ chuyển `VERIFIED` sau full metadata và bảo toàn digest. Nếu gián đoạn, giữ nguyên backup, receipt, schema và logs; chụp readonly metadata/SHOW CREATE và đối chiếu từng bước đã commit. Không xóa receipt để chạy lại, không ép comment, không tự DROP/recreate. Partial recovery cần migration tiến tới tương thích được review riêng; restore vào testing đang có dữ liệu cần chấp thuận riêng.

Fixtures ghi ownership IDs lúc tạo, cleanup đúng IDs theo thứ tự FK. Nếu cleanup/assertion lỗi, dừng, đối soát evidence và ownership trước thao tác tiếp. Không dùng prefix wildcard để xóa. AUTO_INCREMENT high-water marks có thể tăng do thử nghiệm/rollback; không reset sequence và không xem đó là dữ liệu nghiệp vụ bị mất.

Kết quả thực tế và các giới hạn: [`rank-seasons-phase-3b1-match-integration-audit.md`](../../audits/rank-seasons-phase-3b1-match-integration-audit.md).
