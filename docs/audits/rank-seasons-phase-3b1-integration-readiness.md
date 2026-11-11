# Rank Seasons Phase 3B1.5 — Integration readiness & backend hardening

Ngày xác minh **11/11/2026 (UTC+07)**, nhánh **`feat/rank-seasons`**, HEAD **`a0f41e8c5b18947f983e78fced49108fb0fc4eb0`**. Kết luận **PARTIAL**: core Season/Match/provenance vẫn đạt; approved Roster và Scheduling/Booking thật còn **BLOCKED**, chưa đủ acceptance để mở Phase 3B2 Admin/Season API.

## 1. Phạm vi và bảo toàn workspace

Đã đối chiếu audit [3B1](rank-seasons-phase-3b1-match-integration-audit.md), [3A](rank-seasons-phase-3a-lifecycle-audit.md), [kế hoạch](../plans/rank-seasons-implementation-plan.md), migrations foundation/adoption/Match integration và README tương ứng, cùng source Tournament/Roster/Court schedule/Match/Rank/Season.

Chạy Git status, branch, refs, show/tree/grep/diff và diff check; kiểm tra cả untracked. Hash baseline đầu lượt lưu tại `.audit-local/rank-seasons-phase3b15/before-hashes.json`. Giữ nguyên các thay đổi đã có và **11 file bị xóa theo chủ ý** liệt kê trong audit 3B1. Hai migration Support không có content diff với HEAD và Support tests không bị loại.

Không thay đổi production Java, Entity, Repository, SQL, DBML, `.env`, application datasource/config, Elo K=32, actual-player limits hoặc unranked History. Không tạo bảng Roster/Booking hay policy giả. Không khôi phục/xóa thêm file nghiệp vụ, chuyển branch, stage, commit, push hoặc merge. Không triển khai Frontend/Admin API/Scheduler và không chạy activation/reset legacy.

## 2. Kiểm tra remote thực tế

Dùng GitHub connector **GET chỉ đọc** cho [branches](https://github.com/hoangpixel/SportHub-J2EE/branches) và PR collection; không cần fetch ghi `.git` vì SHA remote hiện tại đã có trong object store local. Các lệnh `git ls-tree`, `git grep`, `git diff` sau đó đối chiếu đúng SHA remote đã xác minh, không chỉ dựa refs cached chưa kiểm tra.

| Branch remote đã thấy | SHA |
|---|---|
| `develop` | `a0f41e8c5b18947f983e78fced49108fb0fc4eb0` |
| `feat/auth-user-sport` | `a0f41e8c5b18947f983e78fced49108fb0fc4eb0` |
| `feat/rank-seasons` | `a0f41e8c5b18947f983e78fced49108fb0fc4eb0` |
| `feat/venue-court-schedule` | `62fa48206108b8675de64eb2f969abf2ab4c1f33` |
| `main` | `0c1565b09e9a36a0b043703e697e0f4e9e072759` |

PR search tất cả trạng thái trả hai PR cũ #1/#2, đều đã merge, không có PR Roster/Match Scheduling được tìm thấy. Kiểm tra ba cây source khác SHA ở trên: không tìm thấy Entity/writer/migration `TournamentTeamMember`/Registration hoặc implementation `MatchSchedulePolicy`. Branch venue/court có CRUD giờ mở cửa sân, không có Match scheduler/Booking occupancy. Không xác định tác giả/owner từ tên branch; trách nhiệm Huy/Đạt lấy theo phân công người dùng.

Kết luận giới hạn trong repository/branches/PR hiện được truy cập; không chứng minh thành viên chưa có code local, fork hoặc branch chưa push. Evidence response và source search lưu `remote-0.json`, `remote-1.json`, `remote-source-search.txt` trong thư mục local audit.

## 3. Dependency Roster — Đạt

### Đã có và đã chứng minh

- `Tournament`, `TournamentTeam`, `Team` và `TournamentRosterGateway`/`JdbcTournamentRosterGateway` có source. `TournamentTeam.registrationStatus` mặc định PENDING; Match START/COMPLETE kiểm tra đúng APPROVED, cùng Tournament/sport.
- Gateway JDBC đọc `user_id` từ `tournament_team_members` theo `tournament_team_id`, sắp user ID. Không đọc current `team_members`, không có fallback. Khi DataAccessException, gateway ném Conflict; COMPLETE rollback/fail-closed.
- Test MySQL gọi **gateway JDBC thật** khi thiếu table: Match còn IN_PROGRESS, không Rank/receipt; không biến lỗi dependency thành successful result.
- Test `JdbcTournamentRosterGatewayTest` trên H2 đọc table tối giản tự tạo trong test để kiểm tra query contract và missing-table behavior. Đây là test adapter/query, **không phải** acceptance Entity/migration/approval module của Đạt.

### Schema dự kiến và khoảng trống

DBML gốc đã mô tả `tournament_team_members`: PK id, `tournament_team_id`, `user_id`, rating/tier snapshots, registered_at; UNIQUE(tournament_team_id,user_id), index user và hai refs đến TournamentTeam/User. Không có Entity/Repository/migration/writer approval/freeze tương ứng trong workspace và remote đã kiểm tra. Không tự tạo schema từ mô tả này.

MySQL testing xác nhận table **không tồn tại**. Parent `tournament_teams.id`, `users.id`, `teams.id`, `sports.id` đều **signed BIGINT**. DBML cũ dùng logical INT ở các bảng liên quan; Đạt cần migration đối chiếu physical types, engine, orphans, indexes/FKs và nullable/default thực tế thay vì export DBML vào database. `tournament_teams.registration_status` hiện VARCHAR(30) nullable, nên không giả định database tự bảo đảm APPROVED.

Approved roster hiện chỉ được suy ra ở cấp team bằng validation Match; gateway standalone không JOIN/filter approval và không chứng minh snapshot đã hoàn tất/frozen. Chưa có contract về thời điểm freeze, thay thế thành viên, withdraw/revoke và race với START/COMPLETE. Chỉ thêm table sẽ chưa hoàn tất integration.

Actual-player request phải là subset của **snapshot đúng giải**, không toàn bộ team hiện tại; unique và disjoint hai phía, giới hạn như hiện tại. Receipt/provenance ghi actual participants và replay Elo riêng mùa; registration rating snapshot không phải điểm đầu Season hoặc nguồn thay cho receipt/History. Nếu approval lấy Rank qua `getOrCreateRank`, caller phải READ_COMMITTED và lấy Sport/Season trước User/Rank; không gọi Rank writer sau khi khóa các parent ngược thứ tự.

**Đạt cần bàn giao:** commit/ref có Entity/Repository/writer, migration có preflight/recovery và dữ liệu snapshot thật; quy tắc atomic APPROVED + snapshot, freeze/revoke, eligibility và locks; tests với users/FKs thật và concurrency. Xem [contract bàn giao](../contracts/rank-seasons-roster-scheduling-handoff.md).

## 4. Dependency Match Scheduling — Huy, phối hợp owner Booking

`MatchSchedulePolicy` chỉ có interface `validateAndLock(Match,MatchScheduleRequest)`; không có implementation/bean trong source đã kiểm tra. `CourtScheduleService` quản lý day-of-week/open/close/isActive, không query overlap Booking/Match, không khóa Court để serialize occupancy. `CourtScheduleRepository` chỉ đọc/replace giờ mở cửa. Chưa có Booking Entity/service/repository được tích hợp; MySQL thiếu cả `bookings` và `booking_details`.

`MatchLifecycleService.schedule()` hiện:

1. Khóa/refresh Match WRITE; chỉ CREATED/SCHEDULED được schedule/reschedule.
2. Validate range; lấy policy. Thiếu policy → Conflict trước thay đổi lịch.
3. Kiểm tra Court/sport, gọi policy trong cùng transaction.
4. Chỉ sau policy thành công mới set court/start/end/status SCHEDULED.

Không có occupancy validation thật để tuyên bố schedule thành công end-to-end. START kiểm tra cấu trúc lịch/court/team/sport và Season admission, không thay thế policy đặt sân. Positive 3B1 fixtures tạo SCHEDULED trực tiếp nên không chứng minh bước scheduling.

### Lock integration cần giải quyết trước khi thêm bean

START/COMPLETE giữ **Sport → Season → Tournament READ → Match → forward target → Users/Ranks**. Schedule hiện giữ Match trước khi gọi policy. Nếu implementation policy tự xin Sport/Season, có thể tạo inversion: START giữ Sport chờ Match, schedule giữ Match chờ Sport. Đây là **rủi ro khi ghép module chưa có**, không phải khẳng định đã tái hiện deadlock trong policy hiện hữu.

Huy/Hoàng phải thống nhất call-site và policy cùng lúc: nếu cần Sport/Season, lấy trước Match; không chỉ thêm khóa trong policy. Court lock phải cùng Court row/protocol với mọi Booking writer và rescheduler để tránh check-then-insert race. `CourtScheduleService.updateSchedules` hiện không chia sẻ lock này; cần owner review thay đổi hours/court/sport sau booking. Không tự sửa các service đó trong lượt này.

Comment interface nhắc Booking writer của Đạt; phân công chính user đặt Scheduling cho Huy. Nhóm cần xác nhận owner Booking và cùng chốt court occupancy, states, duration/break, timezone, cancellation và order nhiều courts/sports. Contract liệt kê các kiểm tra phải bàn giao, không mặc nhiên coi mọi rule đã được code.

**Huy cần bàn giao:** implementation policy, source/schema occupancy đã tích hợp với Booking thật, locked overlap queries và concurrency tests, điều kiện SCHEDULED/reschedule/cancel. Sau đó mới thêm acceptance flow schedule → START → COMPLETE với **Roster thật**. Hiện flow này **BLOCKED**, không viết fake implementation.

## 5. Review lại invariants Phase 3B1

Không đổi logic đã kiểm chứng; chạy lại cùng contract trên H2/MySQL bằng production provenance:

| Invariant | Evidence/kết luận |
|---|---|
| START đúng ACTIVE sport/window | ACTIVE và UTC start<=now<end; capture một instant microsecond; CLOSING/expired/rebind sai bị chặn |
| COMPLETE khi CLOSING | Trận đã START/bind hợp lệ hoàn tất; finalize chờ IN_PROGRESS và chỉ chốt sau result commit |
| CLOSED không đổi Elo | Duplicate/late result bị từ chối; snapshot/reset giữ nguyên |
| Replay/carry-in | Receipt actual IDs + History + Elo/counters/ownership; missing/tampered evidence fail-closed; mùa sau nhận archive carry-in đúng |
| Snapshot trước reset 50% | Production chain 16→snapshot16→live8; hai mùa tiếp theo 24→12; 3A regression kiểm tra 350/351→175 |
| Idempotency và rollback | Double COMPLETE, double finalize, lỗi sau persist/flush rollback toàn transaction và retry đúng |
| Race/lock | START vs CLOSING, result/finalize, hai results cùng sport, first-rank creation; threads/latches và DB transactions thật |
| Multi-sport | Finalize A không đổi rating/counters B |

Rank writers/lifecycle dùng READ_COMMITTED và Sport mutex; managed commands từ chối outer isolation không tương thích. Provenance không thêm lock/write sau User/Rank. Transaction nhiều sports cần Sport ID tăng dần trước Users. Không khái quát bounded tests thành universal deadlock freedom với writer SQL/module chưa tích hợp.

### CREATED/SCHEDULED chưa bind

`countUnboundRankedForSport` không lọc status: bất kỳ ranked Match NULL Season đều chặn activation/finalize, gồm CREATED, SCHEDULED và CANCELLED. Giữ fail-closed vì policy chưa duyệt; không đổi query, tự xóa/hủy/backfill hoặc chuyển mùa.

Đề xuất cụ thể để owner/Huy duyệt: inventory tách legacy đã bắt đầu với trận chưa START; xử lý legacy bằng cutover riêng; trận chưa START đi qua workflow cancel/reschedule có audit, giữ binding NULL cho tới START mùa ACTIVE. Muốn bỏ qua CANCELLED hoặc trì hoãn CREATED/SCHEDULED đến mùa sau cần policy/guard được review và race tests dưới Sport lock. Đổi status sang CANCELLED **chưa đủ** vượt guard hiện tại. Với sport mới hoàn toàn có thể activate trước khi tạo bracket/match, nhưng không giả định đó giải quyết dữ liệu đã có.

## 6. Thay đổi của lượt Phase 3B1.5

Chỉ sửa test shared contract `sporthub-api/src/test/java/com/sporthub/service/SeasonMatchIntegrationContract.java`:

- `missingSchedulingPolicyCannotRescheduleManagedMatchOrBindSeason`: gọi schedule thật với quyền MANAGE_TOURNAMENTS khi không có policy; phải Conflict, giữ court/time/status/binding và Season ACTIVE, không receipt/snapshot.
- `unresolvedUnboundMatchStatesBlockFinalizeWithoutAutomaticRepair`: thử CREATED/SCHEDULED/CANCELLED unbound; finalize thật phải từ chối, giữ nguyên Match/time/NULL binding/CLOSING, không Rank/receipt/snapshot.

Hai test chạy trên cả H2 và MySQL, real services/persistence; không thêm stub Scheduling hoặc table Roster. Test setup roster của positive core suite vẫn dùng double như trước, được phân biệt ở mục 8.

Thêm hai tài liệu: audit này và `docs/contracts/rank-seasons-roster-scheduling-handoff.md`. Contract là draft để chủ dự án gửi Huy/Đạt, chưa có xác nhận của hai owner; agent không gửi tin nhắn hoặc thay đổi remote. Evidence/helper readonly nằm dưới `.audit-local/rank-seasons-phase3b15`, không chứa credentials trong output và không commit backup.

## 7. Database safety, migration và bảo toàn

Trước DML đã chạy readonly strict `SeasonMatchMysqlSchema verify` và kiểm tra thực tế:

```text
target=localhost:3306/sporthub_j2ee_testing; MySQL 8.0.46
27 base tables = 27 InnoDB; FK checks=1
Roster/team_members/bookings/booking_details: không tồn tại
other active sessions=0; other open transactions=0
migration advisory lock owner=NULL; leftover 3B1 helper=0
matches/history/seasons/current ranks/receipts/snapshots: 0 rows
```

Chuỗi backup SHA/actual restore evidence + migration receipt VERIFIED + exact metadata/shape/data khớp trước fixture; giữ xác nhận owner trước đó về writers/ddl-auto đã dừng, kiểm lại processlist trong preflight. Không tự dừng/start app hoặc giả định processlist ngăn writer mới; writers phải giữ dừng trong cả lượt.

Migration 3B1 **đã áp dụng từ lượt trước, không chạy lại trong lượt này**. Không adoption, restore, business DDL hoặc sửa markers. `RankSeasonMysqlMigrationTest` chạy v1 preflight/rerun helper CREATE/DROP procedure theo contract, không ALTER business schema; đây là DDL helper thực tế, không che như toàn bộ test chỉ đọc.

Business DML chỉ synthetic fixtures trên testing, có owned IDs, rollback/cleanup đúng FK order. Lifecycle reset chỉ tác động Rank thuộc fixture mới; không reset legacy hoặc dữ liệu ngoài fixture. Không DROP/TRUNCATE business tables hoặc tắt FK checks. Auto-increment gaps được giữ nguyên, không reset sequence.

| Evidence bảo toàn | SHA-256 |
|---|---|
| SQL 3B1 không đổi | `d94659426b23982c9677812d5efb78139739fb1d185c4a867a9e6fbd96b55996` |
| Backup 27 bảng không đổi | `9065ca3aca0d5340ba509793249f36a6b3d1bc0819b2483bf986d2f77b9f1551` |
| Full schema trước/sau fixtures | `9a6a310c73c6db0771748dcca40a85b5fa3d2fecde2c34ff0440251e94546bdf` |
| Full data 27 bảng trước/sau cleanup | `2d233f974fd6da8a6cb1fa6c7a883341f9d013386c57e7125cc124d7eda234a6` |

Không kết nối database chính hoặc ghi database restore. Source shape + digest vẫn bằng evidence restore đã xác minh từ 3B1, không dùng evidence cũ khi database drift. Preflight lỗi phải dừng, không chỉnh hash/comment cho pass. Logs trước/sau và preservation assertions có trong integration XML; evidence JSON preservation do helper hiện có ghi ở thư mục 3B1 được copy sang thư mục 3B1.5.

## 8. Kiểm thử thực tế

Compile helper: **216 source files PASS**, `--release 21`, Lombok, không bỏ source; log `compiler.log`. Đây là workaround JavaCompiler cho sandbox, không phải fresh Maven lifecycle.

Lượt targeted H2/MySQL kết thúc **19:03:15 UTC+07**, **85 PASS, 0 FAIL/ERROR/SKIPPED**:

| Suite | PASS | Wiring/giới hạn |
|---|---:|---|
| `SeasonMatchIntegrationH2Test` | 28 | Production provenance/Match/lifecycle, H2 thật; roster double, SCHEDULED fixture |
| `SeasonMatchIntegrationMysqlTest` | 31 | 28 shared + real RC isolation + UNIQUE/CHECK/6 FK enforcement + real JDBC missing-roster negative test |
| `RankSeasonLifecycleMysqlTest` | 24 | Regression 3A, fixture provenance riêng; không thay bằng chứng production 3B1 |
| `RankSeasonMysqlMigrationTest` | 2 | Metadata và actual DML constraints, v1 rerun |

MySQL riêng **57 PASS**, không skipped. Expected negative SQL constraint errors được assert đúng mã 1062/3819/1452, không coi bắt exception bất kỳ là constraint pass. Digest 27 bảng không đổi sau fixture cleanup.

Full backend default regression kết thúc **19:04:57 UTC+07**: **269 total = 210 PASS + 59 SKIPPED**, 0 FAIL/ERROR. Auth/Support/Rank/Match đều được chạy, không loại test. Các nhóm: MatchRankIntegrationTest 26, EloServiceTest 2, RankSeasonJpaTest 12, RankSeasonLifecycleH2Test 23, RankSeasonLifecycleSafetyTest 2, SupportMigrationTest 2, JdbcTournamentRosterGatewayTest 2, SeasonMatchIntegrationH2Test 28 PASS.

59 skipped = 31 MySQL 3B1 + 24 MySQL 3A + 2 Season MySQL migration + 2 RankHistorySeedMysqlTest cũ. 57 Season MySQL có kết quả riêng ở trên; **2 old seed tests chưa chạy**, do các file seed cũ bị xóa theo quyết định đã giữ nguyên. Không đếm skipped là pass hoặc cộng lượt lặp thành test duy nhất. Không chạy Frontend vì không đổi và ngoài phạm vi.

**Chưa có successful integrated acceptance 1→7 trên ứng dụng thật.** Approved Registration writer và Scheduling policy chưa tồn tại, nên không thể chứng minh các bước 1–2. Các bước 3–6 đã chứng minh với production core services + real persistence nhưng roster test double/SCHEDULED fixture. Negative JDBC thật chứng minh dependency thất bại an toàn; nó không thay thế positive approved-roster integration. Không khởi động REST server hoặc gọi HTTP/JWT end-to-end trong lượt này.

## 9. Maven và DBML

Đã thực sự thử lại fresh Maven:

```powershell
# Từ repository root; offline dùng dependencies local sẵn có:
mvn -B -ntp -o '-Dmaven.repo.local=C:/Users/mhoang/.m2/repository' '-Dmaven.compiler.fork=true' -f sporthub-api/pom.xml clean verify
```

Target absolute đã kiểm tra đúng workspace và không phải reparse point trước clean. Command **exit 1** ở compile 178 main sources: JDK **21.0.12 AccessDeniedException/ZipFS WindowsPath.toRealPath/close** tại `spring-boot-starter-3.2.5.jar`, chưa tới tests/package. Không có quyền chạy ngoài sandbox trong phiên này, không yêu cầu/bỏ sandbox hoặc sửa POM. Fresh verify **BLOCKED**, không tuyên bố jar/BUILD SUCCESS từ Surefire như fresh build.

Sau clean, khôi phục build resources từ source vào target, compile cả 216 source bằng helper lọc classless starter JAR, rồi chạy Surefire thật. Saved XML/logs nằm ngoài target, tách targeted opt-in với default full regression.

DBML **không thay đổi byte** trong lượt này. Checker với `--baseline=HEAD --require-official` xác nhận giữ 33 bảng/cột/68 refs gốc; hiện **36 logical tables/78 relationships**, SQL/JPA consistency structural PASS. Không ép logical count bằng 27 physical tables.

Đã thử cài official `@dbml/core` vào target tools với local cache, không retries vô hạn: npm exit 1, **FetchError EACCES tại registry.npmjs.org**. Checker exit **2: OFFICIAL PARSER BLOCKED**, chưa official syntax/render hoặc dbdiagram.io browser acceptance. Không dùng structural PASS thay official parser.

Lệnh tái lập ngoài sandbox từ `sporthub-api`:

```powershell
mvn -B -ntp '-Dmaven.compiler.fork=true' clean verify
# Chỉ sau readonly verify PASS và writers vẫn dừng:
mvn -B -ntp '-Dtest=SeasonMatchIntegrationH2Test,SeasonMatchIntegrationMysqlTest,RankSeasonLifecycleMysqlTest,RankSeasonMysqlMigrationTest' '-Dsporthub.season.match.mysql=true' '-Dsporthub.season.lifecycle.mysql=true' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
npm install --prefix target/seasons-phase-12/dbml-tools --no-audit --no-fund @dbml/core
node scripts/check-rank-seasons-dbml.cjs --baseline=HEAD --require-official
```

Strict readonly verify/tool classpath instructions: [migration README](../database/migrations/20261111_rank_seasons_match_integration_README.md). Nếu source/backup/evidence drift, dừng MySQL tests; không áp dụng lại 3B1 hoặc sửa hashes.

## 10. Readiness matrix và bước mở Phase 3B2

| Hạng mục | Trạng thái | Owner / điều kiện tiếp theo |
|---|---|---|
| Season-aware START/COMPLETE, provenance, snapshot/reset/idempotency | **DONE** trong core test scope | Hoàng; production services được kiểm chứng, giới hạn positive integration nêu ở mục 8 |
| Test fail-closed thiếu Scheduling/unbound states | **DONE** | Hoàng; hai shared tests chạy thật H2/MySQL |
| Approved Tournament Roster thật | **BLOCKED** | Đạt: migration/Entity/writer + approval/freeze/locks, ref đã tích hợp |
| Match Scheduling/Booking occupancy thật | **BLOCKED** | Huy + owner Booking: bean/schema/locking/overlap + tests; review call-site Match-first |
| Quy tắc CREATED/SCHEDULED/CANCELLED unbound | **PARTIAL** | Owner/Huy/Hoàng: guard an toàn có sẵn, policy workflow chưa duyệt |
| Full real-module acceptance 1–7 | **BLOCKED** | Tích hợp hai dependency, thêm suite không roster/policy double và không seed SCHEDULED thay schedule |
| Fresh Maven lifecycle | **BLOCKED** | Chạy ngoài sandbox/CI, giữ full Auth/Support regression |
| Official DBML parser/render | **BLOCKED** | Registry access + parser, mở chính DBML gốc kiểm chứng |
| Admin/Season API, scheduler, Frontend | **NOT STARTED** trong phạm vi lượt này | Không triển khai; chỉ mở phase sau khi các điều kiện được xử lý |

Trình tự tích hợp: owner bàn giao commit/schema/contract → review physical metadata và locks, chốt policy unbound → tích hợp có chủ đích theo quyết định chủ dự án (lượt này không merge) → backup/restore test schema mới trước DDL, đối soát preservation → acceptance Registration thật → Schedule thật → START → COMPLETE → CLOSING → snapshot/reset/retry → regression và fresh build/parser → review readiness Phase 3B2. Schema dependency mới sẽ làm fingerprint cũ drift: phải tạo/verify evidence mới theo quyền được cấp, không cập nhật JSON cũ để ép test.

Rủi ro còn lại: 11 deletions làm fresh-schema/old-seed reproducibility chưa đủ; Sport serialization và whole-season replay mỗi result có chi phí O(M²) tổng, giới hạn 5.000 ranks/10.000 receipts-bound games/100.000 History chưa benchmark; writer ngoài protocol/DBA coherent edits không được application receipt chống giả mạo tuyệt đối; race roster revoke/court edits chưa kiểm chứng khi module thật chưa có. Không nâng cap, tự nới guard hoặc mở reset production dựa trên xanh core tests.

**Kết luận: Phase 3B1.5 review/test hardening và tài liệu bàn giao đã hoàn tất; integration acceptance tổng vẫn PARTIAL, Phase 3B2 chưa được mở trong lượt này.**
