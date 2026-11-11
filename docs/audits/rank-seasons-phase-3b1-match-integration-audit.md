# Rank Seasons Phase 3B1 — Match integration & provenance audit

Ngày: **11/11/2026, UTC+07**. Nhánh xác minh: **`feat/rank-seasons`**, HEAD `a0f41e8`. Trạng thái tổng: **PARTIAL**. Core Season-aware Match/provenance đã được kiểm chứng bằng production services trên H2/MySQL; chưa đủ điều kiện mở Admin/reset production hoặc tuyên bố hoàn tất luồng Tournament/Registration/Booking.

## 1. Tiếp tục từ workspace, không triển khai lại

Đã đọc prompt Phase 3B1, prompt resume, kế hoạch Markdown, audit Phase 2.5/3A, migration, Entity/Repository/Service và tests. Kế hoạch là tài liệu định hướng; các nhãn PLANNING/checkbox cũ không thay thế evidence của những phase đã triển khai.

Đã chạy `git branch --show-current`, `git status --short`, `git diff --stat`, `git diff --check`, `git ls-files --deleted`; kiểm tra cả untracked. Snapshot và SHA-256 trước Phase 3B1 nằm tại `.audit-local/rank-seasons-phase3b1/before-hashes.json`, `git-status-before.txt`. Không reset, revert, stage, commit, push hoặc merge.

### Phân loại khi resume

| Hạng mục | Khi bị gián đoạn | Sau tiếp tục |
|---|---|---|
| START/COMPLETE Season-aware | DONE: source và tests đã có | DONE: đối chiếu lại, integration chạy lại |
| Production provenance, carry-in và receipt | DONE: production implementation, không dùng bypass 3A trong tests mới | DONE trong phạm vi dữ liệu Season mới và guards mô tả dưới đây |
| Additive migration 3B1, backup/restore 27 bảng | DONE: thực sự chạy, có receipt/evidence | DONE: chỉ đọc xác minh lại, không apply/restore lại |
| Concurrency | PARTIAL: có result/finalize races, START chờ khóa mới thử deadline | DONE: tăng test để closer thật commit CLOSING trước START đang chờ; H2/MySQL đạt |
| Backend regression | Có kết quả trước ngắt | DONE: compile 216 source và chạy lại full Surefire, không loại Support |
| README mới và audit 3B1 | NOT STARTED | DONE: hai tài liệu được tạo trong lượt resume |
| Official DBML parser/render | BLOCKED bởi registry EACCES | BLOCKED; structural checker chạy lại đạt |
| Fresh Maven lifecycle | BLOCKED bởi JDK ZipFS AccessDenied | BLOCKED; không dùng Surefire success để gọi fresh build thành công |
| Roster/Scheduling thật | BLOCKED dependency thành viên khác | BLOCKED; không tự tạo schema/module thay Đạt/Huy |

Trong lượt resume chỉ sửa test `startWaitingForSportSeesCommittedClosingAndCannotBind`, thêm README và audit này, lưu evidence local. Giữ nguyên implementation/migration đã hoàn tất. Không sửa `.env`. Hash `application.properties`, `EloService`, foundation SQL và `RankHistorySeedMysqlTest` so với baseline 3B1 không đổi. `application.properties` và một số file khác đã có diff với HEAD từ các lượt trước, không phải thay đổi mới của lượt này.

### 11 file xóa được giữ nguyên

```text
docs/audits/hoang-integration-contracts.md
docs/audits/hoang-j2ee-final-audit.md
docs/audits/hoang-j2ee-review-round-2.md
docs/audits/hoang-match-history-fk-fix.md
docs/audits/hoang-rank-ui-redesign.md
docs/audits/hoang-ui-and-sql-seed-audit.md
docs/database/dev-seeds/README.md
docs/database/dev-seeds/sporthub-rank-history-cleanup.sql
docs/database/dev-seeds/sporthub-rank-history-seed.sql
docs/database/migrations/20261110_hoang_match_participant_fks.sql
docs/database/migrations/20261110_hoang_rank_match.sql
```

Hai migration Support `20261104_google_password_nullable.sql`, `20261104_google_support.sql` đã được khôi phục theo chấp thuận trước; không có content diff với HEAD dù Git có thể báo trạng thái/line-ending. `SupportMigrationTest` thực sự chạy đạt. Các file Rank/History bị xóa vẫn gây rủi ro tái tạo core schema/seed ở checkout mới; migration 3B1 không thay thế chúng và không bootstrap schema nền.

## 2. START và COMPLETE

### START

- Sport đã vào hệ thống Seasons: ranked START chỉ nhận đúng một Season ACTIVE cùng sport, `start_at <= UTC now < end_at`. Chỉ có UPCOMING chưa được coi là sport đã vận hành Season; ACTIVE/CLOSING/CLOSED làm sport được quản lý vĩnh viễn trong flow này.
- Gán `matches.rank_season_id` một lần tại START; lưu `start_sport_id` và `ranked_at_start`. Từ chối admission đã tồn tại, binding trái sport, thời hạn hết, CLOSING/CLOSED hoặc metadata Tournament/Court/Team không khớp.
- Dùng **một instant UTC độ chính xác microsecond** cho cả kiểm tra cửa sổ lẫn `actual_start_at`; không kiểm tra trước deadline rồi lấy timestamp mới sau deadline. Chỉ đọc thời gian admission sau khi có khóa.
- Sport chưa từng vận hành Season giữ legacy flow. Match cũ có admission/binding NULL giữ nguyên, không backfill. Mọi START mới có frozen sport/ranked; unranked không được gán Season.

### COMPLETE

- Match bound hợp lệ được COMPLETE khi Season ACTIVE hoặc CLOSING, kể cả sau `end_at`; nguồn chứng minh là START admission trong cửa sổ, không lấy Season đang ACTIVE tại thời điểm trả History.
- CLOSED không cho thêm result/Elo. Ranked unbound thuộc sport đã quản lý bị từ chối, không rơi về legacy. Tournament đổi sport/ranked sau START bị phát hiện; metadata parent được đọc lại dưới khóa trước khi xử lý.
- Giữ validation actual players/approved roster, giới hạn số người, non-draw scores, bracket winner progression, K=32, floor rating 0, History rating-before/change/after/tier hiện có. Không sửa chính sách người chơi hoặc ghi History unranked.
- Cùng một transaction ghi progression, Match COMPLETED, Rank/counters, participant History, processed timestamps và receipt; bất kỳ lỗi nào rollback tất cả. Duplicate COMPLETE bị từ chối, không tạo effects lần hai.
- Native History query dùng frozen START sport và receipt scores/team IDs cho match mới; legacy NULL fallback dữ liệu cũ. Không thay đổi DTO/API hoặc quyền Rank. Tên Tournament/team vẫn là tên hiện tại, không có snapshot tên. Finalize vẫn từ chối metadata/result drift thay vì âm thầm chấp nhận sửa lịch sử.

## 3. Production provenance

`ProductionSeasonRankProvenance` là `@Service`, transaction MANDATORY, được cài trong application component scan. `SeasonMatchIntegration` gọi proof trước result; lifecycle gọi proof trước activation/finalize, kể cả danh sách Rank rỗng khi có production adapter. Adapter thiếu vẫn fail-closed cho dữ liệu không chứng minh được.

Mô hình trước 3B1 chỉ có processed flags, History và live Rank. Nó không giữ đầy đủ actual-player membership độc lập, thứ tự result commit, hoặc ownership của Rank sau carry/reset. Bổ sung tối thiểu:

1. `user_sport_ranks.rank_season_id`: live ownership; giữ tag mùa CLOSED sau reset đến khi activation mùa kế tiếp đã kiểm chứng carry-in.
2. Match START sport/ranked: phát hiện reclassification, không suy luận từ Tournament mutable.
3. `rank_season_match_results`: receipt chỉ insert, Entity `@Immutable`, read-only repository không có save/delete. Lưu actual players đã xác minh, teams, scores, timestamp và Season/Match identity. Receipt ID theo thứ tự serialized result của sport; Match ID và timestamp có thể ngược/trùng nên không dùng để replay.

Proof thực hiện:

- ACTIVATE: lấy snapshot của mùa CLOSED liền trước theo thời gian; yêu cầu rating bằng `next_season_initial_rating`, tier đúng, counters bằng 0, ownership đúng mùa cũ. Mọi archived user phải còn Rank. New user chưa có archive được nhận với untagged zero Rank; không coi missing archived Rank là người chơi mới. Activation Season đầu với Rank legacy có sẵn vẫn bị chặn.
- Trước result/FINALIZE: replay toàn bộ receipts theo ID từ carry-in đã archive hoặc 0. Đối soát **tất cả** actual players với History, không chỉ những Rank đang còn tồn tại; kiểm tra receipt/History completeness, duplicate, side/WIN/LOSS, scores/winner, timestamps, frozen admission, sport/Season/team ownership.
- Replay team-average Elo bằng `EloService` hiện hành, floor 0; so từng rating before/change/after/tier, sau đó so live rating và counters riêng mùa. Draw counters phải khớp dữ liệu non-draw hiện hành.
- Missing receipt không được thay bằng COMPLETED/processed flag. Missing History, Rank, carry-in hoặc counters sai đều từ chối, không repair.
- Rank birth không tự tái tạo archived user, user có History hoặc user còn footprint trong receipt actual-player lists, kể cả khi cả Rank và History của người thua đã bị xóa.
- Cho phép IN_PROGRESS chưa có bất kỳ result data khi proof chạy trước COMPLETE; FINALIZE phải chờ giải quyết. Bound CANCELLED không có result data có thể được đối soát, nhưng không lách guard unbound ở mục 9.

Không dùng `FixtureProvenance` của Phase 3A để cho test 3B1 vượt guard. Các tests mới import production services và khẳng định adapter fixture cũ không có. Clock cố định và roster test double chỉ cung cấp thời gian/roster synthetic, không trả kết quả provenance giả.

Giới hạn trust: receipt/archive bất biến ở application/ORM và transaction protocol, không phải bằng chứng chống DBA sửa SQL đồng bộ hoặc xóa toàn bộ evidence. Snapshot mùa CLOSED là trust anchor đã ghi nguyên tử; không replay lại mọi mùa CLOSED cho từng request. Không tuyên bố chống mọi hình thức database tampering.

## 4. Transaction và concurrency

START/COMPLETE, managed Rank writes và lifecycle dùng **READ_COMMITTED**. Managed commands từ chối join outer transaction isolation khác; không tin annotation sẽ tự đổi isolation của transaction đã tồn tại. Các entity có thể stale trong outer context được refresh trước quyết định/replay.

Thứ tự cho START/COMPLETE: **Sport WRITE → managed Season WRITE → Tournament READ → Match WRITE → forward bracket target khi cần → User/Rank theo user ID tăng dần**. Tournament READ là khóa parent bổ sung trước Match để giữ sport/ranked ổn định trong transaction. Finalize: Sport → Season → Users tăng dần → Ranks, rồi snapshots/reset/CLOSED. Không lấy Sport lần đầu sau Match. Provenance không mở thêm vòng khóa ghi.

Sport mutex tuần tự hóa kết quả cùng sport và chống finalize chen giữa Rank/History/receipt. Hai sport có Season/reset độc lập; shared-user locking vẫn cần user ID order. Caller thao tác nhiều sports phải lấy tất cả Sport locks theo ID tăng trước user locks. Future Tournament/Team/Roster/Booking writers cần thống nhất thứ tự tương thích; chưa chứng minh mọi writer ngoài phạm vi đều tuân thủ. Không khẳng định hệ thống không thể deadlock với SQL/module tùy ý.

Evidence H2 và MySQL gồm transaction thực/threads/latches, không chỉ mock tuần tự:

| Scenario | Assertion |
|---|---|
| START chờ closer | Closer giữ Sport, START thực sự chờ; closer chuyển/commit CLOSING; START đọc trạng thái mới, không bind và giữ SCHEDULED |
| Sát deadline | Microsecond cuối được START; bằng end_at bị từ chối; một instant admission dù clock đổi giữa các lần đọc |
| Hai COMPLETE cùng Match | Chỉ một request thành công; một receipt, Elo/counters không nhân đôi |
| Hai COMPLETE khác Match cùng sport | Serialized first-Rank creation, hai receipts, rating 31 sau hai thắng theo Elo thật |
| COMPLETE vs FINALIZE | Finalizer hoặc từ chối khi chưa complete, hoặc chốt sau commit; không mất result |
| Finalizer chờ receipt chưa commit | Giữ transaction sau receipt flush, finalizer bị block; thả commit rồi snapshot đúng 16, reset 8 |
| Rollback sau receipt insert | Inject lỗi sau insert thật; Match/Rank/History/receipt cùng rollback; retry thành công |
| Match ID/timestamp không thể làm thứ tự | Complete trận ID lớn trước, timestamp trùng; replay theo receipt ID vẫn đúng |

Đây là bounded integration evidence, không phải stress test dài hạn hoặc kiểm chứng mọi interleaving/server crash. Rollback được inject trong transaction, không mô phỏng tắt MySQL giữa DDL commits.

## 5. Schema, migration và DBML

Migration **thực sự đã chạy**: `docs/database/migrations/20261111_rank_seasons_match_integration.sql`.

- Fresh additive execution trả `APPLIED_MATCH_INTEGRATION_V1`; full metadata/data attestation PASS. Migration receipt state VERIFIED lúc `2026-11-11T09:03:58Z` (16:03:58 UTC+07).
- Rerun thực tế trước ngắt trả `ALREADY_APPLIED_MATCH_INTEGRATION_V1`, full metadata attestation PASS. Trong lượt resume không áp dụng lại DDL nghiệp vụ 3B1, adoption, restore hoặc cleanup thủ công. `RankSeasonMysqlMigrationTest` vẫn thực thi preflight/rerun v1 với temporary migration helper theo contract cũ; không ALTER lại schema nghiệp vụ. MySQL fixtures có DML được tạo/rollback/cleanup theo ownership như mục 6.
- 26 → **27 InnoDB tables**: thêm receipt 10 columns, PK/UNIQUE, ba secondary indexes, bốn FKs, ENFORCED score CHECK; thêm ba nullable columns, hai indexes/hai FKs cho Match/current Rank. Existing `matches.rank_season_id` và foundation constraints được bảo toàn.
- Không backfill, sửa/reset live Elo hoặc History; so sánh old-column projected digests và toàn bộ định nghĩa cũ sau khi bỏ riêng các additions đều khớp.
- Hai Season tables giữ marker nguồn gốc `ADOPTED_EXISTING_SCHEMA` của Phase 2.5; receipt mới có marker `SportHub season match receipts v1`. Không sửa marker bảng cũ để giả fresh migration.
- Strict runner kiểm tra type/null/default/extra, JSON, full index/FK inventory và CHECK expression/enforcement. Không gọi chỉ đọc comment là constraint acceptance.

MySQL DDL có implicit commits, không atomic cho toàn script. PREPARED receipt chặn tự động rerun khi DDL dở; cần readonly đối soát và migration recovery được review, không xóa receipt/ép marker/DROP để thử lại. Fresh path/rerun đã chạy; chưa inject crash vào từng DDL step. Hướng dẫn và lệnh: [migration README](../database/migrations/20261111_rank_seasons_match_integration_README.md).

DBML **chỉnh trực tiếp file gốc** `docs/database/sporthub.dbml`:

- Giữ các bảng/cột/refs cũ; checker đối chiếu HEAD xác nhận giữ 33 bảng/68 refs gốc.
- Foundation trước 3B1 là 35 bảng/72 refs. Hiện **36 bảng/78 refs**: receipt table + bốn refs; Match START sport ref + current Rank Season ref. Existing Match→Season ref không bị tạo trùng.
- Có types, PK/FK, indexes/UNIQUE/CHECK, nullability, defaults và notes Season riêng sport/reset 50%; checker đối chiếu tên/type SQL và JPA joins/attributes.
- Structural checker PASS, không có duplicate table/ref bị phát hiện. **Official `@dbml/core` parser BLOCKED**: npm registry FetchError EACCES; `--require-official` exit 2. Không tuyên bố official syntax hoặc dbdiagram.io render đã PASS; chưa kiểm chứng bằng trình duyệt.

## 6. Database/backup/restore evidence

Chỉ business database **`localhost:3306/sporthub_j2ee_testing`**, MySQL **8.0.46**. Owner cho phép tạo/restore riêng **`sporthub_j2ee_restore_verify_3b1`** và xác nhận writers/ddl-auto đã dừng. Restore 27 bảng đã hoàn thành thực sự, `restoreVerified=true` lúc `2026-11-11T09:09:10Z` (16:09:10 UTC+07), không overwrite restore schema cũ.

Resume preflight chỉ đọc xác nhận:

```text
SELECT DATABASE(): sporthub_j2ee_testing
27 base tables, 27 InnoDB; foreign_key_checks=1
other active sessions=0; other open transactions=0
schema advisory-lock owner=NULL; leftover migration routine=0
rank_seasons/matches/match_participants/user_sport_ranks/receipts/snapshots: all 0 rows
```

Full metadata attestation và backup/source schema/data hashes vẫn khớp; không có fixture nghiệp vụ tồn dư để cleanup. Không truy cập database chính. Không restart app hoặc ddl-auto. Không DROP/TRUNCATE business tables, tắt FK checks hoặc reset sequences.

| Evidence | SHA-256 |
|---|---|
| Migration SQL đã chạy | `d94659426b23982c9677812d5efb78139739fb1d185c4a867a9e6fbd96b55996` |
| Backup mới 27 bảng | `9065ca3aca0d5340ba509793249f36a6b3d1bc0819b2483bf986d2f77b9f1551` |
| Schema trước DDL (26 bảng) | `fd3734254aedb222849b3a2185793a3af01e63b5ec0a2e167c382b3a8f24637c` |
| Schema sau DDL và sau fixtures | `9a6a310c73c6db0771748dcca40a85b5fa3d2fecde2c34ff0440251e94546bdf` |
| Old-column data projection, 26 bảng | `a5b991c615a9af037bff870ea937e73efe7f76b87f362e4125476c912444cb24` |
| Full data 27 bảng trước/sau tests | `2d233f974fd6da8a6cb1fa6c7a883341f9d013386c57e7125cc124d7eda234a6` |

Backup/restore so sánh full schema, FK, indexes, enforced CHECK, row counts và sorted row-byte digests; source không đổi. Dữ liệu nền còn nguyên: users 4, sports 6, roles 4, permissions 40, role_permissions 84, time_slots 17, user_profiles 4, user_roles 6; các bảng khác rỗng. Digest không gồm AUTO_INCREMENT high-water mark; gaps sau rollback là bình thường, không tự reset.

Fixtures tạo sport/user/tournament/team/match riêng, lưu ownership IDs và cleanup theo chính xác IDs/FK order. Không xóa theo wildcard hoặc reset Rank nền. Trước và sau cả đợt MySQL có full 27-table preservation assertion; nếu thất bại thì dừng, không chạy cleanup thủ công thiếu ownership.

Evidence local không commit: `.audit-local/rank-seasons-phase3b1/` gồm migration receipt, schema-before/after, `show-create-after.sql`, backup, restore-evidence, restored-schema, mysql-preservation/data-after, resume-readonly, logs và saved XML. Đây là evidence của máy này, không phải prerequisite có sẵn trên checkout mới.

## 7. Kết quả kiểm thử thực tế

Sau tăng concurrency test, compile JavaCompiler helper thành công **216 main/test source** (`resume-compiler.log`). Fresh source output sau clean trước đó đã được dựng lại; helper loại classless starter JAR khỏi compiler classpath và không đóng ZipFS file manager trong sandbox. Không chỉnh POM hoặc bỏ source/test để đạt.

Lượt integration resume kết thúc **18:31:18 UTC+07**, Surefire **81 PASS, 0 FAIL, 0 ERROR, 0 SKIPPED**:

| Class | PASS | SKIPPED | Ý nghĩa |
|---|---:|---:|---|
| `SeasonMatchIntegrationH2Test` | 26 | 0 | Production provenance + real H2 persistence, shared Match contract |
| `SeasonMatchIntegrationMysqlTest` | 29 | 0 | 26 shared cases + real isolation + constraints + real JDBC roster fail-closed |
| `RankSeasonLifecycleMysqlTest` | 24 | 0 | Giữ regression 3A; vẫn có fixture provenance riêng, không lấy nhóm này thay proof production 3B1 |
| `RankSeasonMysqlMigrationTest` | 2 | 0 | Metadata normalization, v1 rerun và DML constraint enforcement |

MySQL riêng là **55 PASS**. Constraints có INSERT/UPDATE thật và assert đúng mã lỗi MySQL: UNIQUE 1062, CHECK 3819, FK 1452 cho cả sáu FK mới. Phase 2 constraints (unique sport/season, một ACTIVE/CLOSING, snapshots, ratio 0.50 và FKs) vẫn được chạy. SQL error log của negative tests là expected assertions, không bị tính thành test PASS chỉ vì bắt mọi RuntimeException.

Scenarios A–D đều chạy bằng production Match/Rank/History/lifecycle/provenance services:

- A: activate → START → COMPLETE → History → close → snapshot 16 → reset 8 → finalize lại không reset thêm.
- B: hai sport độc lập, close A giữ nguyên B.
- C: CLOSING chặn START mới, chờ IN_PROGRESS, COMPLETE hợp lệ rồi finalize.
- D: thiếu/sai History, receipt, actual-player Rank, ownership, counters hoặc carry-in đều fail-closed; không tự sửa/xóa.

Hai mùa thật trong fixture cho carry-in 8 → rating 24 → reset 12, counters mùa mới chỉ 1 trận; mùa trước vẫn lưu snapshot 16. Không gọi đây là chứng minh Roster/Bracket/Booking module hoàn chỉnh: positive fixtures stub roster và tạo SCHEDULED trực tiếp.

Full backend default regression sau đó kết thúc **18:33:08 UTC+07**: **265 tests, 208 PASS, 57 SKIPPED, 0 FAIL/ERROR**. Bao gồm Auth/Support, Rank/Elo, Match/History, Phase 2/3A và H2 3B1; không có test exclusion. Các nhóm đáng chú ý: `MatchRankIntegrationTest` 26, `EloServiceTest` 2, `RankSeasonJpaTest` 12, `RankSeasonLifecycleH2Test` 23, `RankSeasonLifecycleSafetyTest` 2, `SupportMigrationTest` 2 đều PASS.

57 SKIPPED = 29 MySQL 3B1 + 24 lifecycle MySQL + 2 Season migration MySQL + 2 RankHistorySeedMysqlTest cũ. 55 Season MySQL đã chạy PASS riêng ở trên; **2 RankHistorySeedMysqlTest cũ chưa chạy**, còn dependency vào files seed bị xóa. Không tính skipped thành pass, không cộng số lượt chạy lặp thành số test duy nhất. Không chạy Frontend vì không thay frontend và ngoài phạm vi 3B1.

Trong quá trình phát triển trước resume có một lỗi fixture 3A tạo History trước Rank bị missing-provenance guard mới từ chối. Đã sửa thứ tự setup fixture, không nới guard; lần sau 65/65 và full regression đạt. Giữ log lỗi ban đầu, không giấu bằng test exclusion.

### Fresh Maven lifecycle

Đã thực sự chạy `mvn -B -ntp -o -Dmaven.repo.local=C:/Users/mhoang/.m2/repository -Dmaven.compiler.fork=true clean verify`; clean đúng target workspace, compile 178 main source bị **JDK 21.0.12 AccessDeniedException tại ZipFS canonicalization/close của spring-boot-starter-3.2.5.jar**, exit 1 trước tests/package. **Fresh Maven build BLOCKED**. `BUILD SUCCESS` của `surefire:test` chỉ mô tả goal tests sau compile helper, không chứng minh lifecycle verify/jar thành công.

Chạy ngoài sandbox, từ `sporthub-api`, giữ writers dừng cho nhóm MySQL:

```powershell
mvn -B -ntp '-Dmaven.compiler.fork=true' clean verify
mvn -B -ntp '-Dtest=SeasonMatchIntegrationH2Test,SeasonMatchIntegrationMysqlTest,RankSeasonLifecycleMysqlTest,RankSeasonMysqlMigrationTest' '-Dsporthub.season.match.mysql=true' '-Dsporthub.season.lifecycle.mysql=true' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
```

Saved XML tách nhóm opt-in và full default để không nhầm MySQL PASS trước đó với skipped trong default run. Kiểm chứng end-to-end ở đây là service/persistence; không khởi động REST server, không gọi HTTP/JWT acceptance trong đợt 3B1. Chi tiết lệnh tooling/verify và recovery ở migration README.

## 8. Files Phase 3B1

Trước gián đoạn đã thêm:

- `docs/database/migrations/20261111_rank_seasons_match_integration.sql`.
- `sporthub-api/src/main/java/com/sporthub/entity/RankSeasonMatchResult.java`.
- `sporthub-api/src/main/java/com/sporthub/repository/RankSeasonMatchResultRepository.java`.
- `sporthub-api/src/main/java/com/sporthub/service/ProductionSeasonRankProvenance.java`, `SeasonMatchIntegration.java`.
- `sporthub-api/src/test/java/com/sporthub/service/SeasonMatchIntegrationContract.java`, `SeasonMatchIntegrationH2Test.java`, `SeasonMatchIntegrationMysqlTest.java`, `SeasonMatchMysqlSchema.java`.

Trước gián đoạn đã sửa so với baseline 3B1:

- `docs/database/sporthub.dbml`; `sporthub-api/scripts/check-rank-seasons-dbml.cjs`.
- Entity `Match`, `UserSportRank`.
- Repository `MatchRepository`, `MatchParticipantRepository`, `UserSeasonRankResultRepository`.
- Service `MatchLifecycleService`, `RankService`, `RankSeasonService`, interface `SeasonRankProvenance`.
- Test/tool `RankSeasonSchemaAudit`, `RankSeasonRestoreVerifier`, `RankSeasonLifecycleTestSupport`, `RankSeasonLifecycleSafetyTest`, `RankSeasonLifecycleMysqlTest`, `RankSeasonLifecycleContract`.

Sau resume: tăng test START/CLOSING trong `SeasonMatchIntegrationContract`; thêm `20261111_rank_seasons_match_integration_README.md` và audit này. Artifact `.audit-local` chứa readonly helper/checks/logs/evidence, được ignore và không đưa backup vào Git. Các migration/entity/repository foundation khác giữ nguyên. Không có thay đổi Team/Registration/Bracket/Scheduling/Booking implementation.

## 9. Blocker và quyết định readiness

1. **Roster thật BLOCKED:** `JdbcTournamentRosterGateway` đọc `tournament_team_members(tournament_team_id,user_id)` nhưng bảng này không có trong 27 bảng testing. Test riêng gọi gateway thật: COMPLETE ném Conflict, Match vẫn IN_PROGRESS, không Rank/receipt. Cần Đạt cung cấp schema/contract approved roster; không tự suy ra `team_members` hoặc tạo dữ liệu Roster giả cho application.
2. **Scheduling/Booking dependency:** chưa có implementation `MatchSchedulePolicy`; luồng schedule vẫn fail-closed. Tests positive seed SCHEDULED fixture, không chạy toàn bộ Booking của Huy hoặc tạo bracket bằng module chưa có.
3. **CREATED/SCHEDULED unbound policy chưa chốt:** guard 3A hiện chặn activation/finalize khi sport còn bất kỳ unbound ranked Match, kể cả CANCELLED unbound. Không tự đổi binding, xóa, backdate, hủy/chuyển lịch. Đề xuất nhóm phân biệt legacy đã bắt đầu với chưa bắt đầu; xử lý các trận chưa START bằng workflow hủy/chuyển lịch có audit, sau đó guard tương thích được duyệt riêng. Chưa áp dụng đề xuất để nới an toàn.
4. **Fresh Maven verify và official DBML parser/render BLOCKED** như evidence trên. Cần môi trường ngoài sandbox/CI hoàn tất hai checks; không có fresh jar được chứng nhận ở lượt này.
5. **Giới hạn vận hành:** tối đa 5.000 live ranks, 10.000 receipts/bound games và 100.000 History rows cho replay; fail-closed khi vượt. Lifecycle transaction timeout 60 giây khi sở hữu transaction. Mỗi result replay toàn mùa nên tổng công việc có thể O(M²); birth scan kiểm tra receipt footprint ở các mùa managed. Chưa benchmark tải/các giới hạn trên, chưa batching/checkpoint. Không nâng cap hoặc mở scheduler tự động.
6. **Tương thích writers/rules:** Huy/Đạt cần contract khóa Sport-first và metadata/roster immutability sau START; direct SQL không được bảo vệ bằng application mutex. Replay dùng Elo K=32/tier hiện tại; thay quy tắc tương lai cần versioning/policy riêng. Không backfill hoặc activation/reset legacy trong đợt này.
7. **Reproducibility:** 11 deletions theo chủ ý vẫn còn; fresh core bootstrap và old SQL fixture chưa tái lập từ working tree. Không dùng schema đã tồn tại để khẳng định checkout trống chạy được.

**Quyết định:** core mục tiêu Match thật qua START/COMPLETE, Elo/History, snapshot/reset đã được chứng minh với production provenance và real persistence, không dựa fixture-only provenance bypass. Tổng acceptance vẫn **PARTIAL**, chưa cho phép mở Admin/Season write API hoặc production reset. Chỉ tiếp tục Phase 3B2/4 sau khi owner xử lý dependency/policy và các checks môi trường; lượt này không triển khai API, scheduler hoặc UI Season.
