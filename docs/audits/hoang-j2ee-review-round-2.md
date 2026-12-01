# Review bổ sung module Hoàng vòng 2

Ngày: **10/11/2026**, Asia/Bangkok. Branch: `feat/auth-user-sport`.

## 1. Kết quả

**PARTIAL – NEEDS_FOLLOW_UP** cho tích hợp toàn hệ thống. Vòng này chỉ rà soát quyền leaderboard, transaction/concurrency, migration và contract; không triển khai lại các module đã hoàn thành.

Đã tái hiện và sửa lỗi đọc rank cũ, gia cố migration bằng preflight và ALTER nguyên khối, bổ sung hai field đọc cần thiết cho Match DTO. Giữ leaderboard cần đăng nhập vì không có yêu cầu Guest trong tài liệu gốc. **Không đổi công thức/K/tier/sàn Elo, history unranked hoặc giới hạn actual players.** Không sửa module thuộc Huy/Đạt.

Kết quả cuối:

| Phạm vi | Kết quả thực tế |
| --- | --- |
| Toàn bộ backend / H2 | **132 pass**, 0 failure/error/skipped, 19 suite |
| Match/Rank trên MySQL 8.0.46, REPEATABLE READ | **25 pass**, 0 failure/error/skipped |
| Kiểm tra migration trên MySQL riêng | **9 pass**, 0 fail |
| Frontend Vitest | **28 pass**, 12 file |
| Vite production build | Thành công; còn cảnh báo chunk lớn |
| Java compilation và Spring Boot JAR | 184 source biên dịch thành công bằng JavaCompiler API; JAR đóng gói thành công |

25 test MySQL là cùng suite Match/Rank chạy lại trên backend DB khác, **không cộng thành số test duy nhất** với 132 test H2. 9 kiểm tra migration là kiểm tra qua MySQL CLI, không phải JUnit.

Đã chạy migration thật **trên fixture và schema sinh từ Entity trong instance thử nghiệm riêng**. Chưa chạy trên bản sao dữ liệu triển khai hiện hữu; bước đó vẫn BLOCKED. Báo cáo vòng 1 giữ nguyên để bảo toàn lịch sử; các kết quả và khả năng MySQL trong báo cáo này cập nhật trạng thái vòng 2.

## 2. Phát hiện và xử lý

### R2-01 — HIGH — Rank có thể dùng entity/snapshot cũ dù đã khóa user — FIXED

`RankService.lockOrCreate` trước đây khóa parent user rồi dùng query rank thông thường. Có hai khoảng trống:

1. Rank đã được load trong persistence context của transaction ngoài: query có thể trả lại cùng entity cũ sau khi transaction khác đã commit.
2. MySQL REPEATABLE READ: transaction đã có snapshot trước khi chờ user lock; SELECT rank thông thường có thể không thấy lần cập nhật hoặc row mới đã commit sau snapshot. Có nguy cơ ghi đè rating/counter hoặc thử chèn trùng rank.

Đã thêm `UserSportRankRepository.findLockedByUserAndSport` với `PESSIMISTIC_WRITE`; refresh rank bằng cùng lock trước khi tính điểm. Giữ khóa parent user để bảo vệ trường hợp chưa có row và giữ thứ tự userId tăng dần.

Bằng chứng tái hiện trước sửa: `rankLockRefreshesAnEntityReadBeforeAnotherTransactionCommitted` thất bại **expected 225, actual 200**. Test này và toàn bộ suite sau sửa đều pass trên H2 và MySQL.

File: `sporthub-api/src/main/java/com/sporthub/service/RankService.java`, `repository/UserSportRankRepository.java`; test trong `sporthub-api/src/test/java/com/sporthub/service/MatchRankIntegrationTest.java`.

### R2-02 — HIGH — Migration có thể rename dở trước khi phát hiện xung đột — FIXED

Bản trước gọi bốn ALTER riêng. Nếu cặp thứ tư có cả tên legacy và canonical, ba cặp đầu đã đổi tên trước khi script báo lỗi. MySQL DDL implicit commit nên không thể coi cả script là transaction rollback.

Đã thêm preflight **tất cả** cặp cột trước table DDL; mỗi cặp phải tồn tại đúng một tên. Tất cả rename cần thiết được ghép vào **một ALTER TABLE InnoDB**, hỗ trợ schema legacy, canonical hoặc pha trộn các cặp đã đổi tên. Trường hợp xung đột được kiểm tra bằng so sánh dữ liệu và SHOW CREATE TABLE trước/sau, không còn rename dở.

### R2-03 — HIGH — Bảng rank hiện hữu có thể thiếu ràng buộc hoặc engine giao dịch — FIXED / có điều kiện triển khai

`CREATE TABLE IF NOT EXISTS` không xác minh bảng đã có. Bản trước có thể báo thành công khi ranks thiếu unique/FK/index; hoặc rename Match xong mới phát hiện parent ID không tương thích. Bảng rank mới cũng từng phụ thuộc default engine của session.

Migration hiện kiểm tra trước:

- users/sports/matches dùng InnoDB; ID parent users/sports là signed BIGINT primary key.
- Các FK của Match và unique `(round_id,match_number)`, index lịch court tồn tại; không tự bỏ/tạo lại FK hay index đang có.
- Nếu ranks đã có: engine, các cột/kiểu/nullability cần thiết theo mapping, generated primary key, unique user/sport, FK users/sports và index leaderboard phải phù hợp.
- Bảng rank mới chỉ định `ENGINE=InnoDB`, kể cả khi default session là MyISAM.

Không xóa rank trùng, không sửa dữ liệu để ép migration pass. Timestamp nullable/default/check của bảng rank cũ được giữ nguyên khi phù hợp mapping hiện tại; không tự backfill ngày lịch sử. Schema INT, unsigned hoặc thiếu constraint cần đối soát riêng và bị từ chối trước rename.

**Giới hạn còn lại:** atomic ALTER không làm cả script atomic. Lỗi runtime/DDL vẫn có thể để lại ALTER đã hoàn tất trước khi CREATE ranks thành công. Cần backup, dừng writers, chạy không có `--force`, kiểm tra schema và chạy lại sau sửa lỗi. Chưa có dữ liệu clone của môi trường triển khai để xác nhận tương thích với mọi biến thể thực tế.

File R2-02/R2-03: `docs/database/migrations/20261110_hoang_rank_match.sql`; kiểm thử tại `sporthub-api/scripts/test-hoang-migration.cjs` và `src/test/resources/db/hoang-rank-match-legacy.sql`.

### R2-04 — MEDIUM — Match DTO thiếu thông tin để tích hợp Bracket/Scheduling — FIXED

`MatchDto` có roundId và thời gian nhưng thiếu vị trí trong round và court đã được gán. Đã bổ sung **`matchNumber`** và **`courtId`** (nullable khi chưa xếp sân), giữ toàn bộ field/route hiện có. Service chỉ ánh xạ dữ liệu; không sinh bracket hay chọn sân thay Huy.

Test xác minh Match mới có matchNumber đúng/courtId null và Match đã xếp lịch trả courtId đúng khi Start. Đây là bổ sung response; chưa có consumer Huy/Đạt thực để xác minh tích hợp ngoài repository.

File: `dto/response/MatchDto.java`, `service/MatchLifecycleService.java`; test `creationAndMissingSchedulingDependencyPreserveMatch`, `rankedCompletionIsAtomicAndHistoryIsPrivateFilteredAndPaginated`.

### R2-05 — Quyền Guest leaderboard — GIỮ CONTRACT HIỆN CÓ, ĐÃ THÊM TEST

Đã đối chiếu paragraph/table của `docs/phân công lại J2EE.docx` và `docs/luồng hoạt  động.docx` với hai báo cáo audit/contract:

- Tài liệu phân công mục 2.2 nêu API rank cá nhân, leaderboard, pagination/sort; không nêu Guest hoặc public leaderboard.
- Tài liệu luồng mục 1 nêu User xem rank/history; từ “công khai” trong nội dung được đối chiếu nói về Open Play, không phải quyền bảng xếp hạng.
- Contract đang quy định `GET /api/ranks/leaderboard` cần đăng nhập.

Vì vậy **không mở quyền Guest chỉ từ giả định**. Giữ SecurityConfig và `/ranks` qua ProtectedRoute. Guest nhận **401** ở API và chuyển sang login ở frontend; USER đã đăng nhập xem được leaderboard, không cần quyền Staff. Rank cá nhân vẫn lấy username của principal dù client gửi userId khác.

Bằng chứng: `ModuleHttpSecurityTest.anonymousHas401ForPrivateEndpoints`, `ordinaryUserCanReadLeaderboardWithoutStaffPermission`, `personalRankIgnoresCallerSuppliedUserId`; frontend `sporthub-user/src/user/pages/ranks-route.test.jsx` kiểm tra **route App thật** cho Guest và USER.

Nếu nhóm xác nhận public leaderboard sau này, cần đổi đồng thời security, route và tách phần gọi `/ranks/me` của RankPanel cho Guest; hiện RankPanel gọi me cùng leaderboard. Vòng này không thay chính sách chưa được quy định.

## 3. Các trường hợp biên được bổ sung

Ngoài test có sẵn về duplicate confirm, rollback và hai feeder khác slot, đã bổ sung:

| Trường hợp | Bằng chứng test / kỳ vọng |
| --- | --- |
| Entity rank đã đọc trước transaction khác commit | `rankLockRefreshesAnEntityReadBeforeAnotherTransactionCommitted`: đọc lại rating/counter mới sau lock |
| Rank được tạo sau một SELECT không thấy row | `rankCreatedAfterAnEarlierEmptySnapshotIsFoundByLockingRead`: current read tìm được row, không insert trùng; đặc biệt quan trọng với MySQL RR |
| Hai lần tạo rank đầu tiên đồng thời | `concurrentFirstRankCreationUsesOneRow`: một row user/sport |
| Hai Match không dùng chung target nhưng dùng chung players | `separateFinalMatchesWithSharedPlayersUseLatestRatingAndHistory`: 200→225→248 và history liên tục, counters không mất; tránh việc target lock vô tình che lỗi rank |
| Hai feeder tranh cùng slot | `twoFeedersRacingForOneSlotCannotCommitTwoResults`: chỉ một commit; transaction còn lại không có audit/marker/rating/history mới |
| Final không có nextMatch | `finalResultWithoutNextMatchIsRecordedOnce`: lưu winner/marker một lần |
| Target đã IN_PROGRESS/COMPLETED/CANCELLED, slot sai hoặc self-loop | `invalidBracketOrStartedTargetCannotPartiallyCompleteResult`: từ chối, source còn IN_PROGRESS, không ghi history |
| Marker tồn tại nhưng status vẫn IN_PROGRESS | `processingMarkersBlockResultsEvenWithInProgressStatus`: từ chối cả rating marker và audit marker |
| Một player xuất hiện hai đội; actual player count ngoài min/max | `crossTeamPlayerAndUnchangedActualPlayerLimitsAreEnforced`: từ chối, không đổi giới hạn nghiệp vụ |
| Rollback khi đã có rank trước trận | Mở rộng `lateFailureRollsBackWinnerProgressionAndAllRatings`: giữ 200/420, counters và target slot, marker null sau lỗi history |
| Xác minh DB thật được dùng | `configuredDatabaseAndIsolationAreActuallyUsed`: assert product H2 hoặc MySQL theo tham số, MySQL isolation=4/REPEATABLE_READ |

Các test mô phỏng lỗi dữ liệu bracket không thay thế việc Huy kiểm tra topology trước Generate/Start. Mốc history/rating unranked vẫn được kiểm chứng bằng `unrankedTournamentAdvancesWithoutRankOrHistory`; `EloServiceTest` và test floor giữ nguyên quy tắc trước vòng review.

## 4. Migration MySQL: môi trường và 9 kiểm tra

Máy hiện có MySQL Server/CLI **8.0.46**, khác với điều kiện ghi trong vòng 1. Đã khởi tạo instance mới tại `sporthub-api/target/round2/mysql-data`, bind `127.0.0.1:23316`, không đọc defaults/application `.env`, không kết nối DB ứng dụng thật. Test script kiểm tra **@@datadir đúng thư mục thử nghiệm trước mọi thao tác ghi**. Instance đã được shutdown sau kiểm thử; fixture còn trong target.

Trước sửa: 7 kiểm tra đầu cho kết quả **3 pass / 4 fail**. Sau sửa và bổ sung coverage: **9 pass / 0 fail**:

1. Legacy data giữ nguyên toàn bộ giá trị Match; SHOW CREATE TABLE chỉ thay tên cột tương ứng, giữ FK/index; FK rank và unique thực sự từ chối dữ liệu sai.
2. Rerun trên canonical schema giữ dữ liệu rank, counters và Match.
3. Schema pha trộn cặp tên legacy/canonical đổi tên đúng, không mất dữ liệu.
4. Xung đột ở cặp cột thứ tư bị chặn trước bất kỳ rename nào.
5. Parent ID INT bị chặn trước rename.
6. Bảng rank thiếu unique/FK và chứa duplicate bị chặn; không xóa duplicate.
7. Bảng rank thiếu leaderboard index bị chặn, không rename Match.
8. Default engine MyISAM vẫn tạo ranks InnoDB.
9. Import schema sinh từ **các Entity hiện tại** bằng Hibernate lên MySQL: migration được chấp nhận, SHOW CREATE TABLE của Match/ranks không đổi.

Fixture legacy chứa score, winner, next relation, actor, thời gian audit và marker có microsecond; so sánh SELECT toàn row trước/sau. Schema sinh từ Entity được xuất vào `target/round2/hibernate-schema.sql`; test thứ 9 chỉ chạy khi file đó có. Không coi fixture/schema trống sinh từ Entity là bản sao dữ liệu triển khai.

**BLOCKED còn lại:** migration trên bản sao database triển khai hiện hữu, bao gồm dữ liệu tùy biến, FK/index thiếu, orphan/duplicate thật, quyền DDL và quy trình backup/restore. Script không sửa schema team/registration của Đạt hoặc tournament của Huy để vượt qua preflight.

## 5. Contract và dependency chưa hoàn tất

Đã cập nhật [hoang-integration-contracts.md](hoang-integration-contracts.md); các dependency được làm rõ:

| Owner / dependency | Trạng thái và điều kiện cần |
| --- | --- |
| Huy — Bracket/topology | BLOCKED tích hợp thật: tạo round/final trước rồi gọi creation contract, một feeder mỗi slot, đúng round/matchNumber; đóng băng topology/sport/ranked khi thi đấu. Tournament completion/champion callback chưa có; Match final winner không tự cập nhật module Tournament |
| Huy/Đạt/Hoàng — Lock order occupancy | BLOCKED: schedule hiện khóa Match trước policy; không được tùy ý nối với writer Court→Match. Phải chốt thứ tự lock/current-read chung; RR snapshot đọc cũ sau court lock vẫn có thể bỏ sót occupancy |
| Huy/Đạt/Hoàng — Query occupancy | BLOCKED: chưa có service theo court/time/excludedMatchId trả toàn bộ khoảng bận. `list(page,size)` dành cho UI không được dùng để kết luận hết conflict; page đầu có thể bỏ sót Match |
| Huy — Scheduling policy | BLOCKED: duration/break, giờ sân, court active/sport, dates, booking/match overlap; policy chưa có thì service tiếp tục 409/fail closed |
| Đạt — Registration/roster | BLOCKED: snapshot đúng sport, user active/eligibility, APPROVED và không đổi trong result; không thay roster snapshot bằng current team_members. Gateway hiện chỉ đọc bảng, không triển khai registration |
| Huy/Đạt — Rank snapshot | Có service; caller phải dùng transaction ghi, userId tăng dần, không sửa rank entity thủ công. Snapshot đăng ký không phải input Elo |
| Hoàng / caller result | History helper chỉ tham gia transaction complete, không ghi riêng từ module khác; recorder lấy principal; retry toàn transaction khi 409, không retry riêng phần cộng rank |
| Bracket/Rank/History frontend | Match có DTO bổ sung; Bracket của Huy vẫn mock. Event `match-result-updated` chỉ là hook, chưa chứng minh đồng bộ frontend toàn luồng |

`MatchParticipant.matchId/tournamentTeamId` hiện được map scalar; Hibernate không tự sinh FK cho hai field này. Luồng complete kiểm tra match/team và unique history, nhưng không coi đó là bằng chứng mọi dữ liệu có sẵn đều không orphan. Cần đối soát schema/data thật trước khi bổ sung FK ở một migration riêng; vòng này không tự áp constraint lên dữ liệu chưa kiểm tra.

## 6. Test/build đã chạy và bằng chứng

Các lệnh backend dưới đây chạy trong `sporthub-api`; frontend chạy trong `sporthub-user`.

```powershell
# Lệnh lifecycle chuẩn đã thử lại: vẫn lỗi compiler sandbox Path.toRealPath.
mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' test

# Biên dịch đầy đủ source bằng workaround JDK 21 đã có ở vòng 1.
java target/AuditCompile.java target/audit-all.args

# Bộ đầy đủ H2, sau khi biên dịch thành công.
mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' surefire:test

# Bộ Match/Rank chạy trên MySQL riêng; không dùng URL/database cấu hình thật.
mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' `
  '-Dtest=MatchRankIntegrationTest' '-Daudit.expectedDatabase=MySQL' `
  '-Dspring.test.database.replace=NONE' `
  '-Dspring.datasource.url=jdbc:mysql://127.0.0.1:23316/hoang_round2_jpa' `
  '-Dspring.datasource.username=root' '-Dspring.datasource.password=' `
  '-Dspring.datasource.driver-class-name=com.mysql.cj.jdbc.Driver' `
  '-Dspring.datasource.hikari.transaction-isolation=TRANSACTION_REPEATABLE_READ' surefire:test

# Chỉ chạy được khi đã khởi tạo/bật instance thử nghiệm có @@datadir đúng guard.
node scripts/test-hoang-migration.cjs

mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' jar:jar spring-boot:repackage

# Frontend
npm.cmd test -- --reporter=dot
npm.cmd run build -- --outDir ../sporthub-api/target/round2/frontend-build
```

Không tuyên bố `mvn clean verify` pass: compiler lifecycle vẫn ném AccessDeniedException khi chuẩn hóa đường dẫn jar trong sandbox Windows. Workaround biên dịch toàn bộ **165 main + 19 test source**, giữ compilation diagnostics; 4 main class thay đổi được cập nhật vào target/classes trước đóng gói. Maven Surefire chạy class mới; không dùng thành công của class cũ để thay kiểm chứng source.

Log cuối dưới `sporthub-api/target/round2/`:

- `javac-final.log`: COMPILED_ALL_SOURCES=true, sourceCount=184.
- `backend-full.log` và `../surefire-reports/TEST-*.xml`: 132 test, 19 suite, không lỗi/skip. Có `AUDIT_DATABASE=H2 ISOLATION=2`.
- `mysql-jpa-final.log`, `mysql-match-rank.xml`: 25 test, không lỗi/skip; có **AUDIT_DATABASE=MySQL ISOLATION=4**, xác nhận không bị tự thay bằng H2.
- `migration-final.log`, `mysql-migration-results.json`: 9 pass; `mysql-migration-before-fix.json`, `migration-before-fix.log` lưu 4 lỗi ban đầu.
- `rank-stale-before-fix.log`: lỗi 225/200 trước sửa.
- `frontend-tests.log`: 28 pass/12 file; `frontend-build.log`: build thành công, cảnh báo chunk >500 kB.
- `backend-package.log`: Spring Boot JAR BUILD SUCCESS.
- `maven-lifecycle.log`: lỗi compiler chuẩn còn tồn tại. Cần chạy lại `mvn clean verify` ngoài sandbox.

Không có test cuối thất bại bị bỏ qua. Một lần gọi đầu MySQL chưa chạy test vì Windows mvn.cmd tách URL chứa `&`; lệnh cuối dùng URL đơn giản và có assert product/isolation như trên. Các warning drop FK trên bảng chưa tồn tại xuất hiện lúc Hibernate create-drop tạo schema thử nghiệm mới; không được dùng warning đó làm bằng chứng migration dữ liệu thật đã thành công.

## 7. File thay đổi riêng vòng 2 và bảo toàn source

Trước sửa đã chụp status và nội dung các file thay đổi vào `target/round2/status-before.txt`, `before.json` để phân biệt công việc vòng này. Tám file có sẵn được sửa bổ sung:

| File | Mục đích |
| --- | --- |
| `sporthub-api/src/main/java/com/sporthub/repository/UserSportRankRepository.java` | Locking read rank |
| `sporthub-api/src/main/java/com/sporthub/service/RankService.java` | Refresh rank mới nhất sau lock |
| `sporthub-api/src/main/java/com/sporthub/dto/response/MatchDto.java` | Thêm matchNumber/courtId |
| `sporthub-api/src/main/java/com/sporthub/service/MatchLifecycleService.java` | Ánh xạ hai field DTO; không sửa players/Elo/state rules |
| `sporthub-api/src/test/java/com/sporthub/service/MatchRankIntegrationTest.java` | Boundary/concurrency/MySQL verification và rollback coverage |
| `sporthub-api/src/test/java/com/sporthub/security/ModuleHttpSecurityTest.java` | Guest/USER leaderboard và private rank principal |
| `docs/database/migrations/20261110_hoang_rank_match.sql` | Preflight, atomic rename, engine và constraint validation |
| `docs/audits/hoang-integration-contracts.md` | Làm rõ policy, DTO và dependency/locking còn thiếu |

Bốn file thêm mới:

- `sporthub-api/scripts/test-hoang-migration.cjs`
- `sporthub-api/src/test/resources/db/hoang-rank-match-legacy.sql`
- `sporthub-user/src/user/pages/ranks-route.test.jsx`
- `docs/audits/hoang-j2ee-review-round-2.md`

`SecurityConfig`, route `/ranks`, source EloService/MatchHistoryService và các thay đổi có trước khác giữ nguyên nội dung. Tệp `docs/auth-support-implementation.md` đã bị xóa từ trước vẫn giữ trạng thái đó; hai DOCX chưa theo dõi không bị sửa. Không sửa `.env`, không thay dist đã theo dõi, không stage/commit/push/merge. `git diff --check` cuối không có lỗi whitespace.

## 8. Bàn giao

Các lỗi rank/migration đã tái hiện có bản sửa và kiểm thử. Quyền leaderboard đã đối chiếu và khóa bằng test, chưa mở Guest do thiếu yêu cầu gốc. Tiếp theo cần nhóm chốt thứ tự khóa occupancy và read contract, nối policy/roster/Bracket thật, kiểm tra migration trên clone và chạy clean verify ngoài sandbox. Giữ kết luận **PARTIAL – NEEDS_FOLLOW_UP** cho tích hợp toàn luồng.
