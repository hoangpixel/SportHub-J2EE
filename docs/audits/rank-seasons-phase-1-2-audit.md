# Rank Seasons — Phase 0, 1, 2 audit

> **Bổ sung Phase 2.5 ngày 11/11/2026:** xem [MySQL adoption & acceptance](rank-seasons-phase-2-5-mysql-acceptance.md). Backup đã restore thật vào schema cô lập được owner cho phép; hai bảng được **ADOPTED_EXISTING_SCHEMA**, không fresh migration. MySQL opt-in 2/2 PASS; backend Surefire 157 PASS/4 SKIPPED, frontend 48 PASS. Lượt mới Maven verify chuẩn bị sandbox chặn tại compiler, official DBML parser vẫn BLOCKED. Các số liệu bên dưới giữ lịch sử, không thay kết quả Phase 2.5; không kết luận Hibernate là nguồn tạo bảng khi chưa có DDL log.

**Cập nhật acceptance ngày 11/11/2026, Asia/Bangkok — trạng thái tổng PARTIAL.** Hai migration Support đã khôi phục theo lựa chọn user; backend verify toàn suite hiện **150 đạt/4 skipped**, frontend **48 đạt**. Database test hiện có **26 bảng**, không còn rỗng, nhưng hai bảng Season có sẵn thiếu marker migration và backup chưa được kiểm thử restore; migration/DML constraint tests còn **BLOCKED**. Official DBML parser chưa khả dụng. Chưa có reset/activation legacy/scheduler/Phase 3.

**Mục 1–8 lưu bằng chứng vòng foundation trước; mục 9 là kết quả acceptance hiện tại và thay thế các nhận định cũ về schema rỗng, Support error chưa xử lý và Maven workaround.** Không dùng kết quả H2, metadata read-only hoặc skipped làm bằng chứng migration MySQL thành công.

## 1. Branch, baseline và tài liệu chính

Branch **`feat/rank-seasons`**, HEAD **`a0f41e8`** (`feat: complete auth user rank match and support modules`). Local source có RankService, EloService K=32, locking/idempotency Match Result và History của các đợt trước. Không fetch/merge để suy rằng mọi thay đổi remote của Huy/Đạt đã được tích hợp.

Working tree ban đầu không sạch: 13 audit/seed/migration cũ đang bị xóa và `application.properties` đổi datasource default sang test schema. Giữ nguyên toàn bộ trạng thái đó; không phục hồi file/xóa thay đổi của user để ép test pass. Yêu cầu bảo toàn working tree trong prompt được ưu tiên hơn checklist “working tree sạch” của plan. Không commit/push/merge, không sửa `.env` hay datasource/default ddl-auto.

Đối chiếu cuối đợt còn phát hiện `RankHistorySeedMysqlTest.java` được thay đổi định dạng/comment so với snapshot; token Java sau khi bỏ comment/whitespace giống nhau (2764 token). Không có thao tác sửa file đó trong phần triển khai Season; giữ nguyên thay đổi phát sinh, không revert hoặc tính đó là tính năng Season mới.

Lúc bắt đầu chưa có file kế hoạch; sau khi user bổ sung đã đọc toàn bộ [rank-seasons-implementation-plan.md](../plans/rank-seasons-implementation-plan.md), dùng làm tài liệu chính, không sửa file này. Đã đối chiếu DBML, Entity/Repository, RankService, EloService, MatchLifecycleService, MatchHistoryService, Tournament và integration tests. Tài liệu phân công/luồng đọc từ hai DOCX trong docs. Contract/migration cũ đang bị xóa được đọc từ `git show HEAD:<path>` để tham khảo, không khôi phục vào working tree.

Baseline thực chạy trước sửa:

| Kiểm tra | Kết quả |
| --- | --- |
| Backend `mvn ... test` | **139 tổng: 135 đạt, 2 error, 2 skipped** |
| Hai error có sẵn | `SupportMigrationTest` thiếu `20261104_google_support.sql` và `20261104_google_password_nullable.sql` do trạng thái xóa ban đầu |
| Frontend `npm.cmd test -- --reporter=dot` | **48/48 đạt, 14 file** |

Không sửa SupportMigrationTest hoặc tự lấy file từ Git ghi lại chỉ để baseline xanh.

## 2. Kết nối database và trạng thái schema

Probe chỉ đọc dùng cùng quy tắc môi trường/Dotenv của application, không gọi application main/seeder và không in password/token/full JDBC query parameters. Trong process kiểm tra, **DB_URL không override** (không có giá trị từ environment hoặc Dotenv); default giải quyết tới **`jdbc:mysql://localhost:3306/sporthub_j2ee_testing`** (query parameters bị lược khỏi báo cáo). Không suy kết quả này thay cho mọi launch configuration IDE có thể khác.

Connection thật xác nhận `SELECT DATABASE()` = **`sporthub_j2ee_testing`**, port **3306**, MySQL **8.0.46**, bật connection read-only. Metadata trả **0 bảng**, năm bảng core `users`, `sports`, `matches`, `user_sport_ranks`, `match_participants` đều thiếu (SQLState 42S02 khi đếm row). Không có bảng/cột/FK/index core để migrate hoặc validate. Không kết nối database chính hay schema khác.

**Không thực thi DDL/DML MySQL.** Không tạo core schema bằng `ddl-auto=update/create`, không clone database chính, không xóa/drop/truncate gì để thử. Backup/restore chưa thực hiện vì chưa có schema nền; đây không phải xác nhận migration an toàn trên clone có dữ liệu. Kiểm tra chỉ đọc cuối đợt vẫn trả core thiếu/0 bảng. Instance MySQL hiện hữu không được khởi động/dừng bởi công việc này.

Opt-in `RankSeasonMysqlMigrationTest` đã chạy với `sporthub.season.mysql=true`, ghi **`coreInnoDBTables=0/5`** rồi **skip/BLOCKED trước DDL**. Maven BUILD SUCCESS ở lần này chỉ có nghĩa test skip đúng gate, **không có nghĩa migration/constraints MySQL pass**.

## 3. Thiết kế nền tảng đã triển khai

### rank_seasons

13 cột: `id`, `sport_id`, `season_number`, `name`, `start_at`, `end_at`, `status`, `reset_ratio`, `closed_at`, `created_at`, `updated_at`, `version`, `active_sport_id`. Physical IDs signed BIGINT; timestamps DATETIME(6); status VARCHAR(20), enum UPCOMING/ACTIVE/CLOSING/CLOSED; ratio DECIMAL(3,2) cố định 0.50.

- Unique `(sport_id,season_number)`.
- Generated `active_sport_id = CASE WHEN status IN ('ACTIVE','CLOSING') THEN sport_id ELSE NULL END`, unique key. Mỗi sport chỉ tối đa một live season, các sport độc lập.
- CHECK: số mùa dương, start<end, reset_ratio=0.50, version không âm, status hợp lệ; CLOSED cần closed_at, trạng thái khác closed_at NULL.
- Version optimistic lock; index sport/window và status/window. FK sport RESTRICT, không cascade.
- Timestamps Season mới biểu diễn UTC; đây là lựa chọn representation đề xuất để Phase 3 API normalize input, chưa chuyển timezone/dữ liệu legacy hoặc tự chốt timezone hiển thị.

**Overlap:** unique live key không ngăn mọi lịch UPCOMING/CLOSED trùng nhau. Đã chuẩn bị repository `lockSport`, `findLockedById`, `findOverlappingForUpdate` với PESSIMISTIC_WRITE/current-read và khoảng `[start,end)`. Writer Phase 3 phải lock Sport rồi đọc/validate overlap và ghi trong cùng transaction; test H2 kiểm tra hai transaction theo contract chỉ một lịch được chấp nhận. Chưa có Season writer/admin API ở Phase 0–2. Direct SQL tùy ý vẫn có thể chèn lịch UPCOMING trùng; không tuyên bố database có exclusion constraint cho mọi interval.

### user_season_rank_results

12 cột: `id`, `season_id`, `user_id`, `final_rating`, `final_tier`, `final_position`, `ranked_matches`, `wins`, `losses`, `draws`, `next_season_initial_rating`, `archived_at`.

- Unique `(season_id,user_id)`, index `(season_id,final_position,user_id)` và `(user_id,season_id)`.
- CHECK điểm/counters không âm, vị trí dương, ranked_matches=wins+losses+draws và `next_season_initial_rating = floor(final_rating*0.50)`.
- FK Season/User RESTRICT, không cascade. Immutable Hibernate, toàn bộ snapshot fields không updatable, không public setters. Repository chỉ có read queries, không mở save/delete.
- CHECK chỉ kiểm tra giá trị archive được cung cấp, **không reset Elo**. Writer tương lai phải tính tier bằng EloService.tier(); không nhân đôi logic tier trong Entity. SQL/admin có quyền trực tiếp vẫn có thể thay archive; retention/DB privileges và archive writer cần review ở Phase 3.
- Không thêm `start_rating`/`season_start_at` vì plan mới đề nghị xem xét, chưa chốt. Không áp đặt unique final_position khi quy tắc đồng điểm chưa được xác nhận.

### Match

Thêm association nullable `rank_season_id`, FK `fk_match_rank_season`, index `idx_matches_rank_season`. Không backfill và không tự bind; trận cũ giữ NULL. DTO/API hiện hữu không đổi.

Thêm safety guard trong `MatchLifecycleService.complete`: Match đã bị gắn Season thủ công bị trả conflict trước advance/rank/history vì writer Season-aware chưa có. Guard không triển khai activation/reset hoặc policy trận xuyên mùa. Match legacy NULL tiếp tục hành vi cũ, không tự đổi no-ACTIVE-season policy ở đợt này. Test guard và regression Result/Elo đạt; full cutover vẫn chưa được triển khai.

## 4. Quy tắc đã chốt và còn mở

Giữ đúng Season riêng theo sport, ratio 50%, `floor(finalRating*0.5)`, tier qua EloService, archive trước reset, counters mùa mới bắt đầu 0 khi rollover tương lai, K=32, floor 0, idempotency và user-lock ordering. Không có lệnh đổi điểm/counters hiện hữu trong migration/code mới.

Chưa chốt/không tự áp dụng: Elo đầu Season 1 tiếp nhận legacy hay Season 0, thống kê cũ, bind thời điểm START, trận qua mốc mùa/CLOSING, no-season policy, tie-break final_position, timezone input/hiển thị, Admin permission, batching/checkpoint/crash recovery và global lock order Match/Sport/Season/User/Court/Booking. Không coi generated unique hoặc version là giải pháp hoàn chỉnh cho complete-vs-close concurrency.

Kế hoạch đề xuất bind khi START và chờ match IN_PROGRESS trước close; source hiện tại chưa có Season. Phần này được giữ là proposal Phase 3, không silently gắn trận legacy hoặc reset dữ liệu. Điều kiện “hai bảng phải đã tạo và kiểm chứng MySQL” chưa đạt vì schema test rỗng; không có thay đổi nguy hiểm để giải quyết sự khác nhau đó.

## 5. Migration và recovery

[20261111_rank_seasons.sql](../database/migrations/20261111_rank_seasons.sql) mới, hướng dẫn tại [migration README](../database/migrations/20261111_rank_seasons_README.md).

Guard chỉ chấp nhận `sporthub_j2ee_testing`, MySQL 8.0.16+, FK enabled và biến xác nhận backup của người vận hành. Preflight core engine/PK/FK/Rank unique/orphan trước business DDL; existing new schema được kiểm type/nullability/precision/default, version comment, generated expression, indexes, FK/action và enforced CHECK. Tên constraint/index xung đột hoặc schema khác bị từ chối; không adopt/overwrite tùy ý. Không thêm duplicate FK khi rerun đã đủ schema v1.

CREATE hai bảng rồi một atomic ALTER Match. MySQL implicit commit, **cả file không atomic**; helper routine/table có thể còn sau lỗi. Table comment v1 cộng metadata xác định complete/partial; rerun có preflight, không sửa dữ liệu để ép qua. Không có down script DROP archive. Metadata marker không chống được admin sửa CHECK definitions thủ công; cần review SHOW CREATE khi có drift.

Trước chạy cần core schema đã review, backup có kiểm thử restore khi có dữ liệu, dừng writers và một runner; sau chạy kiểm FK/index/check, nullable Match cũ và checksum Rank/History. Lỗi preflight dừng; lỗi sau DDL phải đối soát rồi rerun/recovery theo bản backup đã được thử, không tự drop bảng hoặc restore đè dữ liệu mới. Không dùng DBML export toàn bộ để tạo/migrate production schema.

## 6. Cập nhật trực tiếp sporthub.dbml

Chỉ sửa [file gốc sporthub.dbml](../database/sporthub.dbml), không tạo DBML thay thế. Diff **67 dòng thêm, 0 dòng xóa**:

- Thêm đủ hai bảng `rank_seasons` và `user_season_rank_results`, toàn bộ cột/type/nullability/default/PK/index/unique/CHECK như mô tả trên.
- Thêm `matches.rank_season_id bigint [null]` và index `idx_matches_rank_season`.
- Thêm bốn Ref đặt tên: `rank_seasons.sport_id → sports.id`; `user_season_rank_results.season_id → rank_seasons.id`; `user_season_rank_results.user_id → users.id`; `matches.rank_season_id → rank_seasons.id`. Đều RESTRICT/RESTRICT.
- Comment/Note giải thích Season riêng theo môn, soft reset 50%, archive trước/counters sau, legacy NULL, generated live key, overlap locking và phần chưa triển khai.

Checker xác nhận **33 bảng, toàn bộ cột và 68 quan hệ cũ giữ nguyên; sau bổ sung 35 bảng/72 quan hệ**, không trùng table/column/Ref, endpoints tồn tại và delimiters cân bằng. Tên/kiểu cột mới khớp SQL; attribute/join JPA tồn tại, JPA schema validation được test trên H2.

DBML cũ đã ghi rõ logical INT, trong khi physical IDs JPA/MySQL là signed BIGINT. Giữ nguyên các cột cũ theo yêu cầu; các cột mới dùng physical BIGINT, có comment giải thích. Không tuyên bố đã chuẩn hóa toàn sơ đồ cũ thành physical DDL hoặc sửa các khác biệt cũ (ví dụ Ref self-support có sẵn). Schema physical mới chỉ tham chiếu parent BIGINT sau preflight. Nếu reviewer yêu cầu normalize cả các ID legacy trong diagram, cần phạm vi riêng để đồng bộ tất cả inbound FK, không sửa hàng loạt module nhóm ở đợt này.

**Cú pháp/render còn BLOCKED ở mức acceptance cuối:** đã kiểm cấu trúc bằng script local và đối chiếu [DBML syntax chính thức](https://dbml.dbdiagram.io/docs/), nhưng cài `@dbml/core` bị network sandbox EACCES; chưa chạy official parser hoặc mở dbdiagram.io thực tế. Không dùng structural checker để tuyên bố UI import pass. Script hỗ trợ official `dbmlv2` khi package khả dụng theo [API chính thức](https://dbml.dbdiagram.io/js-module/core/), và `--require-official` trả nonzero nếu thiếu parser. Tiêu chí mở file gốc hiển thị đầy đủ cần reviewer/môi trường có parser/browser xác nhận.

## 7. Kiểm thử thực tế sau triển khai

| Kiểm tra | Kết quả |
| --- | --- |
| Compile Java toàn bộ source | **192 source thành công** bằng JavaCompiler API, output target/test-classes |
| H2 JPA Season tests | **12/12 đạt**, gồm schema validation, unique numbering/live slot/snapshot, interval query/concurrent Sport lock, CHECK dates/ratio/closed/50%, archive immutability/FK/rollback |
| Mục tiêu Season + MatchRankIntegration + EloService | **40/40 đạt**, 0 lỗi |
| Regression backend, loại rõ SupportMigrationTest đang bị blocker có sẵn | **151 tổng: 148 đạt, 3 skipped, 0 failure/error** |
| Ba skipped ở regression | 2 test fixture MySQL cũ opt-in và 1 Season MySQL opt-in |
| Season MySQL chạy opt-in riêng | **1 skipped/BLOCKED**, core=0/5; không có migration/constraint pass |
| Frontend baseline | **48/48 đạt**; không thay frontend, không chạy lại production build |
| DBML structural/consistency checker | **PASS 35 bảng, 72 quan hệ; 33 bảng/cột và 68 quan hệ cũ giữ nguyên** |
| Official DBML parser / dbdiagram.io | **BLOCKED / chưa chạy**, không thể cài package qua mạng sandbox |
| `git diff --check` | PASS |

Maven compile sau khi có source mới bị sandbox/JAR access ở `spring-boot-starter-3.2.5.jar`. Đã dùng JavaCompiler helper local để compile tất cả main+test mới với dependency classpath hiện có, không close file manager vướng sandbox ZipFS, rồi chạy Surefire (test-classes đứng trước main). **Không tuyên bố `mvn clean verify` hoặc Maven lifecycle đầy đủ pass.** Baseline full suite có 2 Support error như mục 1; filtered regression không xóa/che giấu nguyên nhân này.

Các lệnh thực chạy từ sporthub-api:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' test
java target/seasons-phase-12/CompileSeason.java
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dtest=RankSeasonJpaTest,MatchRankIntegrationTest,EloServiceTest' surefire:test
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' surefire:test
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dtest=*,!SupportMigrationTest' surefire:test
node scripts/check-rank-seasons-dbml.cjs --baseline=HEAD
```

Bằng chứng local bị ignore: `target/seasons-phase-12/status-before.txt`, `before.json`, `database-probe.log`, `database-after.log`, `backend-baseline.log`, `frontend-baseline.log`, `compile-all.log`, `season-jpa-tests.log`, `season-mysql-test.log`, `backend-regression-excluding-blocked.log`, `dbml-check.log`, `dbml-install.log`. Không commit log HTTP/test có thể chứa session fixture. Password/credential không được ghi vào các báo cáo/probe logs.

## 8. File thêm/sửa và việc còn lại

Thêm 5 main files: `entity/RankSeason.java`, `entity/UserSeasonRankResult.java`, `enums/RankSeasonStatus.java`, `repository/RankSeasonRepository.java`, `repository/UserSeasonRankResultRepository.java` dưới sporthub-api/src/main/java/com/sporthub. Sửa `entity/Match.java`, `service/MatchLifecycleService.java` ở đó.

Thêm `sporthub-api/src/test/java/com/sporthub/service/RankSeasonJpaTest.java`, `RankSeasonMysqlMigrationTest.java`; sửa `MatchRankIntegrationTest.java`. Thêm `sporthub-api/scripts/check-rank-seasons-dbml.cjs`, SQL + README migration, audit này; cập nhật DBML gốc. File kế hoạch là user bổ sung, được giữ nguyên. Không sửa RankService/EloService/History queries, UserSportRank, Tournament/Bracket/Team/Registration/Booking, frontend, properties hoặc `.env`.

Để hoàn tất Phase 0–2 acceptance: owner chuẩn bị/đối soát core schema test, xử lý quyết định với các migration đang xóa, cung cấp backup/restore evidence khi cần; chạy migration + rerun/constraint tests trên MySQL test và clone có dữ liệu; official parse/import DBML; chạy lifecycle Maven chuẩn ngoài sandbox. Không tự làm các thao tác database khác để vượt blockers.

Trước Phase 3: chốt legacy/cross-season/no-season/tie/timezone/permission/recovery và lock order với Huy/Đạt; sau đó mới triển khai writer activation/close, EloService.tier(), counters reset, scheduler và API/UI. Không ghép tùy ý Sport→Match với Match→Sport/Court gây lock inversion. Snapshot trước reset cần transaction/batch recovery toàn sport, không chỉ unique snapshot. Contract roster/scheduling của Huy/Đạt còn là dependency, không được coi là hoàn tất bởi test H2 hoặc fixture Season.

**Kết luận: PARTIAL.** Foundation source và DBML additions đã hoàn tất; xác nhận MySQL và tiêu chí render dbdiagram.io chưa đạt, reset/activation legacy vẫn chưa triển khai đúng phạm vi yêu cầu.

## 9. Vòng acceptance — 11/11/2026

### 9.1 Working tree và 13 file bị xóa

Đã xác nhận lại branch `feat/rank-seasons`, HEAD `a0f41e8`, giữ foundation và các thay đổi có sẵn. `git diff --name-status --diff-filter=D` ban đầu xác nhận đúng 13 path dưới đây. Tất cả có blob trong HEAD, nên có thể khôi phục đúng nội dung mà không suy đoán/tạo lại SQL.

User chọn **“Chỉ khôi phục hai migration Support đang làm lỗi test”**. Đã ghi đúng bytes blob từ commit `a0f41e8` vào hai path còn thiếu, kiểm tra bytes khớp, không ghi đè file có sẵn, không stage và **không chạy SQL đó trên MySQL**. Hai test Support chạy SQL trong H2 đã đạt. 11 path còn lại giữ trạng thái xóa; không tự phục hồi seed/audit/Rank migrations.

Hai Support file có thể còn xuất hiện M trong status/stat cache của môi trường Git read-only; `git diff --numstat`/`--ignore-space-at-eol` không có content diff và `git hash-object --no-filters` khớp blob HEAD. Không sửa index/config Git để làm trạng thái trông sạch.

| Path bị xóa ban đầu | Trạng thái cuối / ảnh hưởng |
| --- | --- |
| `docs/audits/hoang-integration-contracts.md` | Vẫn D; mất contract/hướng dẫn phối hợp Huy/Đạt, không trực tiếp xóa service/runtime |
| `docs/audits/hoang-j2ee-final-audit.md` | Vẫn D; mất bằng chứng final audit |
| `docs/audits/hoang-j2ee-review-round-2.md` | Vẫn D; mất review transaction/migration/concurrency |
| `docs/audits/hoang-match-history-fk-fix.md` | Vẫn D; mất provenance/hướng dẫn FK History |
| `docs/audits/hoang-rank-ui-redesign.md` | Vẫn D; mất báo cáo UI/test, component frontend vẫn còn |
| `docs/audits/hoang-ui-and-sql-seed-audit.md` | Vẫn D; mất bằng chứng avatar/seed/test trước |
| `docs/database/dev-seeds/README.md` | Vẫn D; mất hướng dẫn seed/cleanup và guard |
| `docs/database/dev-seeds/sporthub-rank-history-seed.sql` | Vẫn D; test fixture MySQL cũ không thể đọc SQL này khi opt-in; API Rank/History không đọc nó ở runtime |
| `docs/database/dev-seeds/sporthub-rank-history-cleanup.sql` | Vẫn D; không còn script ownership cleanup fixture cũ |
| `docs/database/migrations/20261104_google_password_nullable.sql` | **RESTORED**, blob `b4bf77cfb6b6`; sửa NOT NULL legacy cho Google-only users; SupportMigrationTest đọc trực tiếp |
| `docs/database/migrations/20261104_google_support.sql` | **RESTORED**, blob `16020624e087`; Google identity/Support schema extensions; SupportMigrationTest đọc trực tiếp |
| `docs/database/migrations/20261110_hoang_match_participant_fks.sql` | Vẫn D; mất công cụ bổ sung/verify FK History; FK đã có trong DB không tự mất do file bị xóa |
| `docs/database/migrations/20261110_hoang_rank_match.sql` | Vẫn D; mất migration rename Match legacy/Rank, ảnh hưởng khả năng tái tạo schema |

Migration trong docs không được Flyway/Liquibase hay application SQL init tự chạy trong cấu hình đã đọc. Việc xóa không trực tiếp xóa bảng/đổi Auth hoặc Support đang triển khai, nhưng phá reproducibility và test dùng Files.readString. Không chạy lại Support SQL trên schema mới đã có đầy đủ các cột/bảng: nhiều ALTER của script chính không idempotent.

Phương án khôi phục an toàn nếu owner đổi ý ở vòng sau: chốt từng path/commit, kiểm tra vẫn thiếu, ghi bytes từ HEAD với chế độ không overwrite, review diff, chạy đúng test; không khôi phục hàng loạt file đang có sửa mới, không git reset/checkout toàn thư mục và không áp dụng SQL chỉ vì vừa phục hồi file.

### 9.2 Nguồn core schema và database thật hiện tại

Đã tìm SQL/schema/init files ở working tree, Git tracked files và HEAD, đọc hai fixture test, các migration nền, Docker Compose, pom và cấu hình init. **Không có full core bootstrap SQL chính thức.** `legacy-google-users.sql` chỉ là fixture Auth có dữ liệu giả; `hoang-rank-match-legacy.sql` dùng bảng tối giản, placeholder ID type và dữ liệu synthetic. Chúng không phải schema ứng dụng đầy đủ. Các incremental migrations trong HEAD cần core tables tồn tại trước, không bootstrap toàn bộ schema. Compose không mount init SQL, đồng thời trỏ `sporthub_j2ee`, nên không chạy Compose cho công việc này.

Probe read-only mới xác nhận default connection `localhost:3306/sporthub_j2ee_testing`, MySQL 8.0.46, FK checks=1, DB_URL không override trong process kiểm tra. Không mở database chính. **Trạng thái mới khác vòng foundation:** 26 base tables InnoDB; bảng core đã đủ 5/5. CREATE_TIME của các bảng mới khoảng 12:38:19–12:38:21, trước khi bộ backend test vòng này bắt đầu. Không suy rằng các bảng đã được file migration tạo chỉ từ sự tồn tại của chúng; table comment của hai bảng Season đều rỗng.

| Nhóm dữ liệu | Row count thật |
| --- | --- |
| users / sports | 4 / 6 |
| user_sport_ranks / matches / match_participants | 0 / 0 / 0 |
| rank_seasons / user_season_rank_results | 0 / 0 |

Metadata xác nhận bốn FK mới đúng endpoints, action NO ACTION/NO ACTION (được preflight chấp nhận), unique/index có sẵn, CHECK được enforced và `matches.rank_season_id BIGINT NULL`. Đây là **metadata PASS**, không thay test insert invalid/rollback/idempotency. Không có dữ liệu Elo/History legacy hiện hữu để kiểm chứng trên một clone có dữ liệu xếp hạng phong phú.

Đã export structure-only bằng SHOW CREATE read-only, theo dependency order, vào `.audit-local/rank-seasons-acceptance/current-test-structure-review.sql`. Có 26 CREATE TABLE, không INSERT/DROP/FK toggle; có cả các bảng Season đang tồn tại. Đây là artifact review của test schema, **không phải core bootstrap đã được review hoặc sơ đồ DBML thay thế**. Không import đè vào 26 bảng hiện tại.

User xác nhận database này chỉ là dữ liệu test và cho phép sử dụng. Đã tạo backup **chỉ của sporthub_j2ee_testing** bằng mysqldump, single transaction, không lấy dữ liệu database khác; path trong `.audit-local/rank-seasons-acceptance/backup-evidence.txt`. SHA-256:

```text
d0fc3c46d40040bde5ec3a2d8b370745bd340d2ace2ad6d5399a723515f63a5d
```

**restoreVerified=false**: đã có file backup/hash nhưng chưa import hoặc test restore. Không đặt backupVerified/writersStopped=true chỉ vì user cho phép dùng DB test. Backup nằm trong artifact bị Git ignore, có thể chứa thông tin/hash tài khoản test, không commit hoặc xuất nội dung vào audit. Không thực hiện DDL/DML, không xóa dữ liệu test, không start/stop instance MySQL hiện hữu.

### 9.3 Sửa đúng một lỗi preflight và kết quả MySQL

SELECT read-only xác nhận MySQL INFORMATION_SCHEMA trả generated-expression với escaped literal quotes. Normalizer v1 ban đầu bỏ charset/whitespace/parentheses nhưng giữ dấu backslash, làm biểu thức đúng vẫn khác chuỗi canonical. Đã thêm `REPLACE(generation_expression,CHAR(92),'')` trước các bước normalize. Giữ nguyên mọi CREATE/ALTER, constraint, ratio 50%, Entity/Repository/DBML và nghiệp vụ Elo/History; không nới marker guard.

Thêm test read-only `liveGeneratedExpressionPreflightAcceptsMysqlMetadataEscapingReadOnly`: lấy **chính SELECT trong file migration** thực thi trên metadata MySQL đã xác nhận target, so với CASE canonical. **PASS** sau sửa. Đây là lỗi tương thích metadata/idempotent preflight đã được sửa, không phải bằng chứng migration được áp dụng.

Opt-in MySQL mới có **2 bài: 1 PASS metadata, 1 SKIPPED/BLOCKED migration/DML**. Gate core hiện 5/5, rồi dừng ở điều kiện backup/restore + stopped writers. Bên cạnh gate đó, hai bảng Season hiện hữu thiếu marker `SportHub rank seasons phase12 v1`; guard migration sẽ từ chối tiếp nhận. Chưa chạy routine preflight/full migration, chưa chạy DML constraint fixtures, chưa verify rerun/recovery trên MySQL. Không có lệnh đổi table comment để ép pass, không DROP bảng cũ hoặc coi schema do nguồn khác tạo như fresh migration thành công.

**BLOCKER cụ thể:** thiếu nguồn core DDL được review; cần đối soát/adoption cho schema Season có sẵn, backup restore verification và môi trường writer được kiểm soát. Theo yêu cầu dừng DDL khi thiếu full core script, đã tiếp tục các bước chỉ đọc/test độc lập và cung cấp quy trình Workbench thay vì tự dựng bảng business. Quy trình export/import structure-only, kiểm tra SQL trước import và thứ tự conditional migrations tại [README cập nhật](../database/migrations/20261111_rank_seasons_README.md#workbench-exportimport-structure-only-khi-thiếu-core-ddl).

Không cần agent kết nối database nguồn chính để tiếp tục: dùng bản structure test vừa export để review trạng thái hiện tại, hoặc owner cung cấp structure-only baseline đã duyệt. Khi restore thử cần target test rỗng/instance cô lập được duyệt, không import backup đè lên 26 bảng đang dùng. Sau khi metadata/adoption được giải quyết mới chạy migration và full opt-in constraint tests.

### 9.4 DBML và official parser

File gốc vẫn **35 bảng/72 quan hệ**, 33 bảng/cột và 68 quan hệ cũ giữ nguyên; structural checker PASS, đối chiếu names/types mới với SQL và JPA không đổi sau sửa normalize. Không tạo DBML khác hoặc xóa quan hệ.

Đã thử cài official `@dbml/core` ở tooling target riêng, không thêm dependency ứng dụng. Registry request bị sandbox/network **EACCES**. `--require-official` trả **exit 2**, không coi structural PASS là official parser PASS. Chưa import/render dbdiagram.io. Nguồn dữ liệu MySQL có thêm CHECK tự sinh của Hibernate, table count 26 khác 35 bảng logical diagram; không âm thầm tạo module/bảng Huy/Đạt để làm số lượng khớp.

### 9.5 Regression đầy đủ — không loại Support

Lần Maven test đầu vòng này thực chạy **153 tổng, 2 error, 3 skipped**; hai lỗi NoSuchFile Support vẫn còn trước khi owner chọn phục hồi, không bị loại/che giấu. Sau phục hồi và sửa preflight, chạy lại toàn bộ Maven verify **không có `-Dtest` exclusion**:

| Kiểm tra cuối | PASS | SKIPPED/BLOCKED | Failure/Error |
| --- | --- | --- | --- |
| `RankSeasonJpaTest` (H2) | 12 | 0 | 0 |
| `MatchRankIntegrationTest` (H2) | 26 | 0 | 0 |
| `EloServiceTest` | 2 | 0 | 0 |
| `SupportMigrationTest` (H2) | 2 | 0 | 0 |
| `RankSeasonMysqlMigrationTest` chạy opt-in riêng | 1 read-only metadata | 1 migration/DML BLOCKED | 0 |
| Toàn backend `mvn verify` | **150** | **4** | **0** |
| Frontend regression | **48, 14 file** | 0 | 0 |

Bốn skipped trong verify là hai test MySQL fixture cũ và hai Season MySQL opt-in. Hai test fixture cũ không được bật: đang trỏ database khác tên và SQL seed/cleanup đang được user giữ trạng thái xóa. Không báo chúng là pass trên sporthub_j2ee_testing. MySQL read-only pass ở opt-in riêng không biến bài migration/DML skipped thành pass.

**Maven lifecycle lần này chạy được thực tế với `maven.compiler.fork=true`**, bao gồm test/jar/repackage; kết thúc 13:00:01. Không dùng JavaCompiler API workaround ở vòng acceptance, không gọi artifact packaging là bằng chứng test MySQL. **Chưa chạy `clean verify`**, không tuyên bố đã chạy. Lệnh thực tế từ sporthub-api:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dmaven.compiler.fork=true' verify
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dmaven.compiler.fork=true' '-Dtest=RankSeasonMysqlMigrationTest' '-Dsporthub.season.mysql=true' test
```

Ngoài sandbox, sau khi review môi trường: `mvn -B -ntp '-Dmaven.compiler.fork=true' clean verify`. MySQL opt-in chỉ bật các flags backupVerified/writersStopped và evidence path **sau khi thực sự đủ điều kiện** theo README. Frontend: `npm.cmd test -- --reporter=dot`. Không đổi frontend nên không lặp production build.

Artifact cuối được lưu ngoài Maven target để giữ bằng chứng khi target bị clean: `.audit-local/rank-seasons-acceptance/backend-verify.log`, `frontend-regression.log`, `mysql-opt-in.log`, `mysql-opt-in-result.xml`, `dbml-strict.log`, `database-review.log`, `database-review-and-backup.log`, structure SQL và backup/evidence. Thư mục local bị Git ignore, không stage/commit log hoặc dump thô.

### 9.6 Thay đổi đợt acceptance và trạng thái cuối

- Khôi phục đúng hai Support SQL từ commit theo lựa chọn user; 11 file xóa còn lại giữ nguyên.
- Migration Season: chỉ sửa normalizer escaped metadata + comment, không đổi DDL/data rules. Thêm một regression test read-only trong `RankSeasonMysqlMigrationTest.java`.
- Cập nhật audit này và README với source-core finding, schema thực tế, export/import, backup/recovery và blockers.
- Entity/Repository, Match/Rank/Elo/History behavior, DBML gốc, properties, `.env`, plan và module Huy/Đạt giữ nguyên so với đầu vòng acceptance. Không commit/push/merge, không Phase 3.

**Kết luận acceptance: PARTIAL.** Support/test regression đã xử lý và preflight metadata bug đã sửa; **migration/constraint acceptance trên MySQL và official DBML parsing/rendering còn BLOCKED**. Không đánh dấu Phase 0–2 DONE hoặc bắt đầu Phase 3 trước khi các phần đó được kiểm chứng.
