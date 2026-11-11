# Rank Seasons Phase 3A — lifecycle service audit

Ngày: **11/11/2026, Asia/Bangkok**. Nhánh `feat/rank-seasons`, HEAD `a0f41e8`. **Trạng thái tổng: PARTIAL** — lõi lifecycle/snapshot/reset được triển khai và kiểm thử transaction/concurrency bằng H2 và MySQL thật; rollover có người chơi vẫn **fail closed trong production** cho đến khi có tích hợp chứng minh Rank/Match thuộc Season ở Phase 3B. Không triển khai controller, scheduler, frontend hoặc legacy activation/backfill.

## 1. Baseline và phạm vi

Đã đọc kế hoạch Markdown, hai audit Phase 0–2/2.5, SQL v1/adoption, DBML gốc, Entity/Repository, Rank/Elo/Match Lifecycle/History và integration tests. Baseline gần nhất là 157 backend PASS/4 SKIPPED, MySQL Phase 2 riêng 2 PASS. Working tree có nhiều thay đổi chưa commit; đã lưu hashes trước lượt này ở `.audit-local/rank-seasons-phase3a/before-hashes.json` để đối soát.

Giữ nguyên **11 file đang bị xóa** theo quyết định trước: sáu audit Hoàng, ba dev-seed files và hai migration Rank/Match ngày 20261110. Hai migration Support đã restore ở lượt trước được giữ nguyên. Không sửa `.env`, `application.properties`, migration, DBML, frontend hoặc nghiệp vụ Tournament/Team/Registration/Roster/Scheduling của Huy/Đạt. Không commit/push/merge. Việc tạo Team/Tournament/Round trong tests chỉ là fixture FK, không chứng nhận module của người khác hoàn thành.

Tie-break đã được chủ dự án **chấp thuận trong lượt này cho Season mới**: rating giảm dần, bằng điểm thì user ID tăng dần; vị trí liên tiếp 1,2,3…, không đồng hạng. Không áp dụng chính sách này lên dữ liệu legacy.

## 2. Service, phương thức và file

Thêm production source:

| File | Vai trò |
|---|---|
| `service/RankSeasonService.java` | Commands `createSeason`, `activateSeason`, `beginClosingSeason`, `finalizeSeason` |
| `service/RankSeasonQueryService.java` | Read-only `activeSeason`, `currentSeason`, `seasonHistory`, `finalLeaderboard`; trả detached views |
| `service/SeasonSnapshotWriter.java` | Insert-only `append`, bắt buộc cùng transaction; không merge/upsert archive |
| `service/SeasonRankProvenance.java` | Contract xác minh participation/carry-in cho Phase 3B; **chưa có production implementation** |

Các file trên nằm dưới `sporthub-api/src/main/java/com/sporthub/`. `Finalization` trả Season view, `alreadyFinalized` và số người đã archive. Query service không trả entity mutable ra caller; final leaderboard chỉ đọc snapshot của CLOSED Season, phân trang thật, page>=0 và size 1–100. `activeSeason` chỉ ACTIVE; `currentSeason` gồm ACTIVE/CLOSING; không có thì Optional.empty. Mùa ACTIVE đã hết hạn vẫn hiện đúng state lưu trong DB, không âm thầm tự đóng.

Sửa production source trong phạm vi Hoàng:

- `RankService`: thêm khóa Sport trước User/Rank, kể cả tạo Rank đầu tiên; API đọc/tier/Elo không đổi.
- `MatchLifecycleService`: start/complete lấy Sport trước các khóa khác; từ chối ranked Match chưa có tích hợp Season khi sport đã đi vào lifecycle. Không sửa pairing/progression/scheduling/roster rules.
- `SportRepository`, `RankSeasonRepository`: khóa và lookup sport ID/current-read managed seasons.
- `UserSportRankRepository`: count và user IDs theo sport để khóa ổn định; `UserSeasonRankResultRepository`: count archive.
- `MatchRepository`: sport lookup và scalar safety counts, không tải toàn bộ Match History vào bộ nhớ.
- `UserSeasonRankResult`: thêm constructor nhận UTC archive timestamp chung; giữ constructor cũ, mappings/immutability/constraints không đổi.
- `RankSeason`: chỉ cập nhật comment mô tả lifecycle, không đổi mapping/schema.

Thêm test source: `RankSeasonLifecycleTestSupport`, `RankSeasonLifecycleContract`, `RankSeasonLifecycleH2Test`, `RankSeasonLifecycleSafetyTest`, `RankSeasonLifecycleMysqlTest`. Báo cáo này là tài liệu mới duy nhất. Không thêm migration/schema/config switch để bỏ qua guard.

## 3. State transitions và thời gian

| Thao tác | Điều kiện / kết quả |
|---|---|
| Create | Sport tồn tại; number>0, tên không rỗng <=150; Instant start<end, chưa hết hạn, precision tối đa microsecond; UPCOMING |
| Activate | UPCOMING, `start_at <= UTC now < end_at`; không có ACTIVE/CLOSING khác, không overlap, vượt legacy/provenance/Match guards |
| Begin closing | ACTIVE, UTC now>=end_at; sang CLOSING; lặp khi CLOSING trả cùng trạng thái |
| Finalize | CLOSING, đã đến end_at, không pending/unprocessed/ambiguous ranked Match; snapshot → reset → CLOSED cùng transaction |
| Retry finalize CLOSED | Trả `alreadyFinalized=true` và số archive; không reset/ghi lại snapshot, kể cả Rank đã thay đổi sau đó |

Activate khi đã ACTIVE là no-op; các transition sai khác đều ConflictException. Khoảng lịch là **[start,end)**: hai mùa tiếp giáp hợp lệ; mọi status đều tham gia kiểm tra overlap. Khóa Sport bao quanh query overlap và insert, không dùng `exists()` không khóa để chống race. Unique live-slot của MySQL vẫn bảo vệ chỉ một ACTIVE **hoặc** CLOSING mỗi sport.

Service nhận `Instant`, chuyển sang UTC LocalDateTime cho Season mới; clock injectable, fallback Clock.systemUTC. Kiểm tra thời gian tại service, không auto scheduler/auto-activate mùa tiếp theo. Không chuyển timezone timestamp Match/History legacy. Snapshot và closed_at dùng cùng một UTC instant, microsecond precision. Thời gian hết hạn không cho phép finalize sớm; Match còn dở thì giữ CLOSING để xử lý theo contract sau này.

## 4. Transaction snapshot/reset

Commands dùng Spring transaction **READ_COMMITTED**, timeout 60 giây khi service tạo transaction mới, rollbackFor Exception. Có guard từ chối tham gia outer transaction có isolation mặc định/REPEATABLE_READ: một scalar read trước khi chờ Sport trong MySQL RR có thể giữ read view cũ, dẫn đến bỏ sót Rank mới. Outer READ_COMMITTED được hỗ trợ, caller sở hữu timeout/commit và rollback của caller phải rollback toàn bộ lifecycle; không có REQUIRES_NEW âm thầm commit tách rời.

Finalize giữ Sport/Season locks, lấy tất cả user IDs của sport, khóa User theo ID tăng dần rồi Rank theo cùng thứ tự và refresh Rank/Season từ DB. Validate rating/counters không âm, tổng trận đúng và tier khớp `EloService.tier()`; dữ liệu sai bị từ chối, không tự sửa.

Sau khi sort theo tie-break đã duyệt, insert **toàn bộ** snapshot (final rating/tier/position/counters, next rating, archive timestamp) và flush constraints. Chỉ sau khi mọi insert thành công mới reset:

```text
next = finalRating / 2          # floor cho integer rating >= 0
nextTier = EloService.tier(next)
rankedMatches = wins = losses = draws = 0
```

Sau đó set CLOSED/closed_at và flush, vẫn trong cùng transaction. Không đổi K=32. Chỉ Rank của sport đang chốt bị đổi. Snapshot @Immutable, insert-only writer không nhận entity có ID, UNIQUE(season,user) giữ nguyên. CLOSING đã có snapshot từ ngoài protocol bị chặn để review, không upsert/đoán checkpoint rồi reset thêm lần nữa.

Exception sau insert một phần, sau reset flush hoặc trước commit đều rollback snapshot, Rank và state. Khi service sở hữu transaction, commit của Spring proxy hoàn tất trước khi caller nhận kết quả; nếu caller dùng outer READ_COMMITTED thì caller sở hữu commit cuối, không được phát thông báo thành công trước commit. Chưa có controller/event publisher trong phase này.

**Giới hạn:** một transaction cho toàn sport; mặc định tối đa **5.000 Rank** qua property `sporthub.season.max-atomic-players` (không sửa application.properties). Vượt cap hoặc timeout phải fail/rollback, không đánh CLOSED. Chưa batching/checkpoint/resume, chưa benchmark tải 5.000 người; cap là guard vận hành, không phải cam kết throughput. Các safety queries dùng COUNT ở DB; archive/lock mỗi người vẫn O(N) và giữ khóa đến commit. Lượng lớn cần freeze/admission policy và batching được review riêng trước khi mở rộng, không ghép batch thiếu atomicity.

## 5. Lock ordering và concurrency

Trước đây Match Result khóa Match → User/Rank. Nếu finalizer lấy Sport rồi chờ Match trong khi complete cầm Match chờ Sport sẽ tạo inversion. Phase 3A đưa Sport lên đầu start/complete, và RankService cũng lấy Sport trước khi tạo/cập nhật Rank.

Protocol hiện tại:

1. Sport mutex; transaction nhiều sport phải lấy tất cả sport IDs tăng dần **trước** User/Rank.
2. Season rows của sport. Finalizer refresh khóa sau khi đợi để thấy CLOSED của request trước.
3. Match hiện tại/forward progression target khi đi qua Match Lifecycle; finalizer chỉ dùng scalar counts, không lấy Match/Court/Booking locks.
4. Parent User theo ID tăng dần, rồi Rank của user đó. Match Result giữ thứ tự user tăng dần hiện hữu; finalizer khóa tất cả parent Users trước khi khóa các Rank. FK parent locks cho snapshot đã được bao phủ.
5. Insert snapshot, reset Rank, commit.

Sport mutex ngăn first-rank insertion lọt qua lần chốt danh sách người chơi. Khóa vật lý + state CLOSED + UNIQUE snapshot tạo idempotency, không dựa vào flag trong bộ nhớ. Đổi lại start/result cùng sport bị tuần tự hóa rộng hơn trước; chưa benchmark tác động throughput.

Scheduling hiện có nhánh Match → Court qua `MatchSchedulePolicy`; không có implementation Booking/Scheduling chung trong phạm vi này. Lifecycle không gọi nhánh đó. Huy/Đạt phải tuân thủ thứ tự mới nếu thêm Sport/Season vào scheduling hoặc registration; không gọi lifecycle/Rank writer sau khi đã lấy User/Rank/Court ngược thứ tự. Không tuyên bố deadlock-free cho các writer SQL hoặc module tương lai chưa theo protocol.

## 6. Legacy, integration guard và Match Result

**Production default không có `SeasonRankProvenance` bean.** Việc kiểm chứng reset bằng test adapter không có nghĩa production đã được phép nhận mọi Rank hiện hữu.

- First activation bị chặn nếu sport có **bất kỳ Rank row** hiện hữu, kể cả 0 điểm; không tự đưa legacy vào Season 1.
- Ranked Match có `rank_season_id=NULL` của sport chặn activation/finalize để review, không tự backfill, xóa hay bỏ qua dữ liệu cũ.
- Rank/carry-in không rỗng ở activation tiếp theo hoặc finalize phải qua provenance adapter. Có bound Match dù chưa có Rank cũng cần adapter, không tin hai timestamp processed như đủ chứng minh kết quả đã đầy đủ.
- IN_PROGRESS, CREATED, SCHEDULED, status không hợp lệ/NULL, COMPLETED chưa đủ marker xử lý, sai sport hoặc unranked bound Match đều chặn finalize. CANCELLED chỉ vượt pending guard, vẫn thuộc phạm vi chứng minh provenance nếu đã bind.
- Một sport đã có ACTIVE/CLOSING/**CLOSED** sẽ từ chối legacy ranked start/complete; không có ACTIVE sau khi đóng mùa không làm hệ thống tự quay lại ghi Elo legacy. Sport chưa từng vào Season vẫn giữ luồng Elo/History cũ; tạo UPCOMING đơn thuần chưa cutover.
- Người chưa có Rank không được tạo participant/snapshot giả. Nhiều sport chỉ reset sport được chọn. Season thực sự rỗng, không Rank và không bound Match, có thể đóng an toàn.

Adapter Phase 3B phải chứng minh nguồn gốc Rank/counters/carry-in theo mùa, đối soát participation/history và đảm bảo mọi result/enrolment writer dùng Sport mutex. Adapter chạy trong transaction hiện tại, **không được ghi dữ liệu hay lấy thêm Match/Court/Booking locks sau User/Rank locks**. Không dùng adapter như quyền backfill/activate legacy. Không có production bypass boolean/property cho provenance trong Phase 3A.

**Giới hạn race đã kiểm chứng:** Match Result legacy/unbound đua với close được tuần tự hóa tại Sport rồi fail closed, không đổi Elo/History. **Chưa có luồng thành công Season-aware start/complete**; không tuyên bố test race kết quả Match Season-aware hoàn tất/rollover đã pass. Test completed/history dùng fixture đã bind sẵn và marker synthetic, không gọi complete thành công để tạo dữ liệu mùa. Phase 3B vẫn phải bind Season một lần lúc bắt đầu, giữ bất biến binding, xử lý cross-season/in-progress và kiểm thử race hợp lệ cả hai hướng.

Đề xuất legacy: owner chốt cutover theo từng sport, backup/restore và báo cáo Elo/counters/History trước cutover; lưu archive pre-season theo thiết kế được duyệt; chốt rõ có carry Elo và reset counters hay không, xử lý NULL matches/đang chạy; sau đó mới migration riêng có đối soát. Không tự tạo Season 0 vì schema hiện tại CHECK season_number>0; không tự gán Match cũ vào Season 1 hoặc giảm 50% Elo lịch sử.

## 7. H2 tests thực tế

H2 dùng schema in-memory create-drop riêng; không phải migration thay MySQL. Bộ contract **23 PASS** và production-default safety **2 PASS** trong regression cuối. Repository/EntityManager/transaction thật, không mock repositories. Chỉ spy insert-only writer để ném lỗi **sau real persist/flush**; proof adapter chỉ chấp nhận sport fixture do test sở hữu.

Bao phủ: state machine/transition sai/idempotency; UTC boundary/microseconds; overlap/adjacent/duplicate number; create race; live slot/các sport độc lập; legacy Rank kể cả 0 điểm; 350→175, 351→175, 0→0 và tier; counters; immutable snapshot/read pagination; tie-break đã duyệt; người chưa có Rank; hai finalizers; finalizer đợi rồi thành công sau request đầu rollback; failure sau insert một phần và sau reset flush trước commit; rollback outer caller; RR outer rejected; cap/invalid counters; pending/unbound Match; first-rank insert race; fail-closed result/close race; rating before/change/after và tier trong Match History không đổi sau rollover fixture.

Hai safety tests dùng wiring **không có adapter** để xác minh production chặn nonempty rollover và chặn processed Match markers khi không có Rank. Không dùng mock repo để tuyên bố concurrency đạt.

Lỗi test trung gian được giữ trong `h2-first-failure.log`: stubbing spy qua proxy MANDATORY ngoài transaction gây IllegalTransactionState và unfinished stubbing, kéo theo hai assertion sai. Đã stub đúng underlying spy target, không bỏ transaction guard production, rồi chạy lại đạt. Có hai lỗi compile khi thêm test History (DTO dùng getter, tên biến bị trùng), đã sửa test và compile lại; không sửa DTO/History nghiệp vụ để né lỗi.

## 8. MySQL thực tế và bảo toàn dữ liệu

Đích duy nhất ghi nghiệp vụ: **localhost:3306/sporthub_j2ee_testing**, MySQL 8.0.46, 26 bảng InnoDB. Không tạo database/restore mới ở phase này; dùng evidence restore thật từ Phase 2.5. Trước fixture: SELECT DATABASE/port/FK, backup SHA, restoreVerified JSON, source shape/data digest, hai marker ADOPTED_EXISTING_SCHEMA và schema fingerprint đều được kiểm lại; active connection/open transaction khác không được phép. Dựa trên xác nhận writers đã dừng của owner và kiểm tra processlist; processlist không tự ngăn writer khác khởi động lại, nên phải giữ chúng dừng trong cả lần chạy.

MySQL tests dùng **ddl-auto=validate**, không startup main application và không dùng create/update để dựng schema. **24 lifecycle tests PASS**, gồm cùng 23 contract với H2 và thêm kiểm tra `@@transaction_isolation=READ-COMMITTED` ngay trong transaction finalize thật. **2 migration/constraint tests Phase 2 PASS** riêng trong cùng đợt opt-in. Không SKIPPED trong đợt opt-in này.

Fixture mang prefix SHSEASON3A_, user/sport mới và ID sở hữu được ghi rõ. Chỉ Rank thuộc các sport đó được reset. Transaction test commit/rollback thật qua nhiều connection; cleanup trong transaction theo **ID sở hữu chính xác**, child trước parent, không wildcard xóa dữ liệu sẵn có. Một test History tạo Team/TournamentTeam tối thiểu chỉ để đáp ứng FK; không thực thi module Registration/Bracket. AUTO_INCREMENT có khoảng trống sau fixture/rollback, không reset counters đó.

| Bằng chứng trước/sau cleanup | Kết quả |
|---|---|
| Toàn bộ 26 table row counts + per-table data digest | **MATCH** |
| Aggregate data SHA-256 | `a5b991c615a9af037bff870ea937e73efe7f76b87f362e4125476c912444cb24` |
| Shape SHA-256, gồm adopted comments/FK/index/CHECK | `fd3734254aedb222849b3a2185793a3af01e63b5ec0a2e167c382b3a8f24637c` |
| Season/Match schema fingerprint | `c6df1a2c6822ba65713d04f6e7b790b53092d5edc1b40be0b5bdf5f66e6c46ff` |
| Backup SHA-256 còn hợp lệ | `d0fc3c46d40040bde5ec3a2d8b370745bd340d2ace2ad6d5399a723515f63a5d` |
| Business schema DDL/reset dữ liệu cũ | Không thực hiện |

Baseline ngoài fixture vẫn 4 users/6 sports; Rank/Match/History/Season/snapshot gốc đều 0 row. Không khái quát đây là kiểm thử reset dữ liệu legacy có sẵn. Lifecycle class không chạy DDL; migration test Phase 2 rerun v1 có CREATE/DROP helper procedure, trả ALREADY_APPLIED/ADOPTED, không đổi business tables. Không chạy adoption lại, không sửa markers.

Evidence local bị Git ignore: `.audit-local/rank-seasons-phase3a/mysql-lifecycle.log`, `mysql-lifecycle-result.xml`, `mysql-migration-result.xml`, `mysql-data-before.json`, `mysql-data-after.json`, `mysql-preservation.json`, `metadata-mysql-before.json`. Không xuất credential hoặc dump dữ liệu tài khoản vào audit.

## 9. Backend regression và lệnh tái lập

Kết quả thực tế của full regression cuối:

| Suite/check | Kết quả |
|---|---|
| Backend toàn suite | **210 total = 182 PASS + 28 SKIPPED**, 0 FAIL/ERROR |
| RankSeasonLifecycleH2Test | **23 PASS** |
| RankSeasonLifecycleSafetyTest | **2 PASS** |
| MatchRankIntegrationTest | **26 PASS** |
| RankSeasonJpaTest | **12 PASS** |
| EloServiceTest | **2 PASS** |
| SupportMigrationTest | **2 PASS**, không loại Support |
| MySQL opt-in riêng | **24 lifecycle + 2 migration PASS** |
| Frontend | Không thay đổi/không chạy lại trong Phase 3A |

28 skipped trong full default run: 24 lifecycle MySQL opt-in + 2 Season migration MySQL opt-in + 2 RankHistorySeedMysqlTest cũ. Hai nhóm Season đã chạy riêng đạt; seed/history opt-in cũ không bật vì files cũ đang bị xóa và target cũ không thuộc đợt này. Không tính skipped là PASS và không cộng 26 MySQL riêng vào 182.

Sau compile bình thường, lệnh từ sporthub-api ngoài sandbox:

```powershell
mvn -B -ntp '-Dmaven.compiler.fork=true' clean verify
# Chỉ sau khi writers vẫn dừng, restore evidence/source digest còn khớp:
mvn -B -ntp '-Dtest=RankSeasonLifecycleMysqlTest,RankSeasonMysqlMigrationTest' '-Dsporthub.season.lifecycle.mysql=true' '-Dsporthub.season.mysql=true' '-Dsporthub.season.backupVerified=true' '-Dsporthub.season.writersStopped=true' '-Dsporthub.season.backupEvidence=../.audit-local/rank-seasons-phase25/restore-evidence.json' test
```

Evidence không còn khớp thì dừng MySQL tests, tạo/verify backup mới theo quy trình được duyệt; không chỉnh hashes/marker để ép pass. Test không tự restore đè database và không cho phép datasource khác tên database testing. Preflight restore còn khóa endpoint localhost:3306.

## 10. Maven và DBML

Maven targeted compile và lần verify đầu vẫn gặp sandbox JDK ZipFS AccessDenied khi đọc/close starter JAR. Đã dùng helper JavaCompiler API local compile toàn bộ **208 main+test source** với release 21, `-parameters`, Lombok; không close file manager vướng sandbox, output test-classes đứng trước main; sau đó Surefire chạy thật, không loại test.

Lần `mvn ... verify` incremental **BUILD SUCCESS** lúc 15:17:04, gồm 210 tests/28 skips, jar/repackage; **main/test compile đều “Nothing to compile”**. Không dùng success này để khẳng định fresh compile đã được kiểm chứng.

Đã chạy riêng **`mvn ... clean verify`**, clean đúng thư mục target trong workspace (đã kiểm tra đường dẫn/reparse point), rồi compile 174 main source bị **AccessDeniedException/ZipFS tại spring-boot-starter-3.2.5.jar**; command exit 1, **fresh Maven build BLOCKED**. Không loại Support/tests và không sửa POM. Sau clean đã compile lại cả 208 source bằng helper, khôi phục test resources từ source và chạy lại toàn Surefire. Log, XML và database evidence nằm ngoài target nên không mất. Jar incremental trước đó là build artifact đã bị clean, không bàn giao như một fresh-build artifact; cần chạy clean verify ngoài sandbox theo mục 9.

DBML gốc không đổi byte so với đầu lượt. Structural/baseline checker **PASS 35 bảng, 72 quan hệ**, bảo toàn 33 bảng/cột/68 quan hệ cũ và khớp tên/kiểu Season với JPA/SQL. **Official parser BLOCKED**: @dbml/core chưa khả dụng (lượt trước install registry bị EACCES), checker `--require-official` exit 2. Phase 3A không tự dựng diagram thay thế. Chưa render/import dbdiagram.io thực tế.

## 11. Rủi ro còn lại

- Production provenance adapter và luồng bind/start/complete Season-aware chưa được viết; các nonempty rollover bị chặn có chủ đích. Chưa chứng minh race giữa **hai thao tác thành công** Match Result Season-aware và finalize.
- Coarse Sport lock làm giảm song song cùng môn; cap/timeout chưa có load benchmark. Chưa batching/checkpoint/crash-resume ngoài atomic rollback/retry.
- Writer ngoài protocol, SQL thủ công, thay đổi tournament sport/ranked hoặc code tương lai lấy User/Match/Court trước Sport có thể phá giả định. Không tuyên bố khóa ứng dụng thay quyền kiểm soát DB/writers.
- 11 file xóa vẫn tồn tại trong working tree; thiếu migration/seed Rank/History và core bootstrap đầy đủ làm fresh-schema reproducibility còn hạn chế, không tự khôi phục trái quyết định trước.
- Official DBML parser/render chưa xác minh. Maven fresh-build status xem mục 10; không dùng packaging/surefire pass thay cho kết quả chưa chạy.

## 12. Trạng thái bàn giao

**DONE:** service/query nội bộ, state machine, overlap/sport isolation, snapshot insert-before-reset, 50%/tier/counters, tie-break được duyệt, transaction rollback/retry/idempotency, giới hạn atomic operation, lock ordering sửa ở writer Hoàng và guards fail closed; H2 và MySQL transaction/concurrency tests thật, không reset dữ liệu ngoài fixture.

**PARTIAL:** khả năng rollover dùng dữ liệu thi đấu thực tế trong production — còn phụ thuộc Phase 3B để chứng minh provenance và bind Match đúng mùa. **BLOCKED acceptance còn lại:** official DBML parser/render và fresh Maven clean verify (AccessDenied/ZipFS). Không báo toàn bộ Season system DONE; snapshot/rollback/concurrency của lõi đã được kiểm chứng, nhưng chưa có public API/scheduler/UI và không tự chạy mùa thật.

## 13. Điều kiện trước Phase 3B

1. Chốt với Huy/Đạt contract Sport-first cho mọi writer có liên quan; immutable sport/Season binding của Match, thời điểm START, cross-season/in-progress, cancellation/correction và lock order với Court/Booking.
2. Implement/review `SeasonRankProvenance` production: phân biệt legacy, participant/carry-in hợp lệ, đối soát counters/history; không coi timestamp processed hoặc fixture adapter là proof.
3. Bổ sung test MySQL race **thành công** giữa result/binding/close, first participant/new Rank và next-season activation; giữ idempotency lẫn rollback hiện tại.
4. Legacy cutover/backfill là quyết định và migration riêng sau backup/restore/đối soát; không bật chỉ vì test fixture pass. Tie-break cho Season mới đã được duyệt, còn timezone hiển thị/mapping Match legacy cần hợp đồng rõ.
5. Xác minh official DBML parser/render và fresh Maven build; review timeout/cap trên dữ liệu synthetic lớn trước khi mở API/admin/scheduler. Mọi API sau này phải có permission/security tests, không mặc nhiên xuất các service methods ra public.
