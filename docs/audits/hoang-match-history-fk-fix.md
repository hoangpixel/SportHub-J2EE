# Hoàng — Foreign Key của Match History

Ngày: **10/11/2026**, Asia/Bangkok. **DONE trong phạm vi migration/mapping và kiểm thử trên MySQL riêng. Database ứng dụng chính: CHƯA ÁP DỤNG / CHƯA XÁC MINH.** Không suy kết quả fixture thành bằng chứng Tournament/Bracket/Registration đã hoàn thành.

## Nguyên nhân và phạm vi thay đổi

DBML đã khai báo `match_participants.match_id > matches.id` và `match_participants.tournament_team_id > tournament_teams.id`. Entity cũ chỉ ánh xạ hai cột bằng `@Column Long`; Hibernate không có association để sinh FK. Quan hệ `user_id` có `@ManyToOne` nên có FK riêng. Native History query JOIN theo scalar ID vẫn đọc được khi dữ liệu hợp lệ, nhưng không bảo vệ khỏi orphan và không đáp ứng preflight của full fixture.

Giữ nguyên scalar `matchId`/`tournamentTeamId`, getter/setter và luồng `MatchHistoryService.recordParticipant`, Repository derived query/native query, DTO/API. Thêm association LAZY chỉ đọc (`insertable=false, updatable=false`), không cascade, với tên FK cố định cho schema mới. Scalar ID vẫn là write contract; association không phải một nguồn ghi ID khác. Regression lifecycle/Elo hiện hữu kiểm tra việc lưu history bằng setter cũ vẫn hoạt động.

Không sửa Entity Match/TournamentTeam hoặc module Team/Registration của Đạt. Không đổi Elo, unranked history, giới hạn actual players hay authorization. Đọc/đối chiếu DBML, Entity MatchParticipant/Match/TournamentTeam, MatchParticipantRepository, MatchHistoryService, MatchLifecycleService, RankService và hai script seed/cleanup hiện hữu. Không tạo seed/generator mới, không sửa hai SQL fixture đã được kiểm thử trước đó.

| File | Thay đổi đợt này |
| --- | --- |
| `sporthub-api/src/main/java/com/sporthub/entity/MatchParticipant.java` | Thêm hai association chỉ đọc và tên FK cho schema mới |
| `docs/database/migrations/20261110_hoang_match_participant_fks.sql` | Migration mới có guard/preflight/idempotency; thêm FK/index còn thiếu |
| `sporthub-api/src/test/java/com/sporthub/service/RankHistorySeedMysqlTest.java` | Thay ALTER FK thủ công bằng migration thật; kiểm tra JPA schema mới, schema cũ, dữ liệu có sẵn, lỗi preflight và REST/seed/cleanup; hai test opt-in |
| `docs/database/dev-seeds/README.md` | Thay hướng dẫn ALTER thủ công bằng migration; preflight, backup/approval, schema mới/cũ và cách kiểm thử |
| `docs/audits/hoang-match-history-fk-fix.md` | Báo cáo này |

Các thay đổi Auth/Avatar/Rank/Match/audit và file untracked từ trước được giữ lại, kể cả trạng thái xóa có sẵn `docs/auth-support-implementation.md` và hai DOCX. Không sửa `.env`, `application.properties`, application main. Không commit/push/merge.

## Migration và các điều kiện dừng

[20261110_hoang_match_participant_fks.sql](../database/migrations/20261110_hoang_match_participant_fks.sql) là migration **manual MySQL 8**, độc lập với migration rename Match/Rank cũ. Yêu cầu database được chỉ định chính xác bằng biến session, xác nhận backup của người vận hành và FK checks enabled. Biến xác nhận không tự tạo backup hoặc cấp chấp thuận triển khai. Guard chạy trước helper DDL; tất cả preflight hai quan hệ chạy trước business-table DDL.

Preflight kiểm tra:

- Ba bảng tồn tại, BASE TABLE và InnoDB; đủ bốn cột tham chiếu/được tham chiếu.
- Cột theo mapping hiện tại: **signed BIGINT NOT NULL**, không generated. Không tự ép kiểu INT/unsigned hoặc sửa nullability. DBML dùng INT khái niệm; Entity Long/schema đang kiểm thử dùng BIGINT.
- Parent `id` có unique/primary BTREE một cột đầy đủ, visible; child có index BTREE visible với cột FK đứng đầu. Unique `(match_id,user_id)` được tái sử dụng cho `match_id`; không thêm index trùng chỉ vì tên khác.
- FK hiện có theo cấu trúc một cột, đúng database/table/column; từ chối FK trỏ sai, composite hoặc trùng quan hệ. FK tương đương dưới tên khác được giữ, không thêm bản sao.
- Orphan của **cả hai** quan hệ, kể cả khi FK đã tồn tại. Có orphan thì dừng với tên cột/số row, không tự xóa/sửa.
- Tên constraint mới không trùng namespace constraint trong schema; tên index mới không trùng index khác cấu trúc trên child table. Xung đột ở quan hệ thứ hai cũng dừng trước khi sửa quan hệ thứ nhất.

Nếu thiếu child index, thêm đúng index cần thiết cùng các FK thiếu trong **một `ALTER TABLE match_participants`**. FK mới là `ON DELETE RESTRICT ON UPDATE RESTRICT`, không cascade xóa lịch sử. FK tương đương có sẵn giữ nguyên action, action thực tế được in ra để review. Không DML business, không tắt FK, không drop/truncate database, không đổi bảng/cột của module Đạt.

Có advisory lock theo database để tránh hai lần CALL migration cùng lúc. Vẫn phải chỉ có một migration runner và dừng application/DDL writers; helper DROP/CREATE nằm ngoài lock và writer ngoài script không tham gia lock này. DDL MySQL implicit commit; chỉ table ALTER là atomic InnoDB DDL, **toàn file không transactional**. Preflight lỗi có thể để lại helper procedure, business schema/data không đổi. Không `--force` hoặc tiếp tục sau lỗi.

## Schema trước/sau đã xác minh

MySQL **8.0.46**, instance mới tại `127.0.0.1:23316`, datadir:

```text
sporthub-api/target/ui-seed/fk-20261110-160657/mysql-data
```

Đây là instance tự khởi tạo chỉ cho test, không dùng `.env`/database chính. Test kiểm tra `@@datadir` đúng đường dẫn trong `target/ui-seed` và schema test chưa có bảng trước khi Hibernate tạo schema. Scratch database dùng UUID riêng `hoang_fk_test_*`, không reset database đã có. Instance được dừng sau khi kiểm tra; artifact được giữ.

| Thuộc tính | Trước migration (schema cũ được tái hiện) | Sau migration |
| --- | --- | --- |
| Ba bảng | InnoDB | Giữ nguyên InnoDB |
| `match_participants.match_id`, `tournament_team_id` | BIGINT signed NOT NULL | Không đổi |
| `matches.id`, `tournament_teams.id` | BIGINT signed NOT NULL, PRIMARY | Không đổi |
| Index child | `uk_match_participant_match_user(match_id,user_id)`, `idx_match_participant_team(tournament_team_id)` | Tái sử dụng, không thêm dư |
| FK `match_id` | Thiếu | `fk_match_participants_match` → `matches(id)`, RESTRICT/RESTRICT |
| FK `tournament_team_id` | Thiếu | `fk_match_participants_tournament_team` → `tournament_teams(id)`, RESTRICT/RESTRICT |
| Orphan trước DDL | 0 cho cả hai | 0 |

Schema tạo mới bằng JPA cũng được test xác nhận tự có hai FK. Sau đó test chủ động DROP đúng hai FK **khi bảng test rỗng** để tái hiện schema cũ, kiểm tra fallback Rank-only, rồi chạy file migration thật; không còn đoạn thêm FK thủ công trong luồng full fixture. Schema scratch có dữ liệu hợp lệ từ trước cũng migrate được, giữ nguyên row. Nếu index child chưa có, migration tạo đủ index; thử UPDATE child sang ID không tồn tại và DELETE parent đang được dùng đều bị MySQL từ chối.

Rerun migration với bảng đã có dữ liệu fixture trả `ALREADY_PRESENT_MATCH_HISTORY_FKS`, không thay row/FK/index. Trường hợp đã có một hoặc cả hai FK với tên custom được giữ nguyên, không tạo constraint trùng.

## Seed, API và cleanup thực tế

Test chạy chính các SQL hiện có, giữ `SQL_SAFE_UPDATES=1` và `FOREIGN_KEY_CHECKS=1`:

1. Schema thiếu hai FK → seed trả `APPLIED_RANK_ONLY_HISTORY_BLOCKED_OR_DISABLED`; có 4 fixture users, 5 ranks, chưa có participant. Seed lặp an toàn, cleanup thành công.
2. Chạy migration, xác minh hai FK thật bằng `information_schema`; chạy lại migration an toàn.
3. Seed full trả **`APPLIED_HISTORY_READ_FIXTURE`**: 5 fixture users/profiles/user_roles, 2 sports, 5 ranks, 4 teams, 14 tournaments/rounds/matches, 28 tournament_teams, **28 history rows**. Manifest 125 row gồm 124 business row và run marker.
4. Seed lặp trả `ALREADY_APPLIED`, matches vẫn 14. Migration lặp trên dữ liệu full cũng thành công. Không tự nhận dữ liệu không có ownership manifest.
5. Đăng nhập bằng password fixture ngẫu nhiên, gọi backend HTTP thật qua JWT (không mock Rank/History/security). Kết quả đã assert: Alice History tổng **14**, page size 10 cho **10+4**; filter Badminton WIN **6**, LOSS **6**; Tennis **2**. Leaderboard Badminton **3** rank, Tennis **2**; Alice Badminton `rankedMatches=12`; New trả 0 mà không tạo row, Zero IRON. Anonymous Rank me 401.
6. Từng participant `rating_before/after/change/tier` được so với `EloService` production; delta thực đúng và floor 0, counters/history khớp, orphan=0. Baseline fixture và expected final ratings trong README được giữ; không đổi rule tính điểm.
7. Sửa profile fixture → cleanup bị từ chối, không mất match. Khôi phục giá trị test, thêm team ngoài fixture tham chiếu Alice → cleanup tiếp tục bị từ chối, giữ row ngoài. Test chỉ gỡ đúng tham chiếu mình vừa tạo rồi chạy cleanup.
8. Cleanup trả `CLEANED_OWN_FIXTURE_ONLY`; lần hai `NOT_INSTALLED`. Kiểm tra cuối: manifest **0**, fixture users/ranks/matches **0**; `unrelatedcontrol`, sport `Unrelated control sport` và **2 shared roles** vẫn còn nguyên. Hai FK vẫn tồn tại sau cleanup.

Hai test MySQL còn kiểm tra migration bị từ chối mà business schema/data không đổi cho **13 schema lỗi**: thiếu bảng, thiếu cột, unsigned child, INT parent, MyISAM, orphan match, orphan tournament-team, parent thiếu unique index, tên child index trùng sai cấu trúc, tên constraint trùng ở bảng khác, FK trỏ sai parent, FK composite, child nullable. Thiếu biến xác nhận cũng bị guard từ chối trước helper DDL. Không tạo orphan bằng cách tắt FK.

Đây là **SQL read fixture**, không gọi MatchLifecycle complete/advance qua workflow Tournament/Registration. Test regression có sẵn vẫn kiểm tra lifecycle trong phạm vi module Hoàng; không chứng minh module Huy/Đạt end-to-end đã hoàn tất.

## Kết quả regression và bằng chứng

| Kiểm tra | Kết quả thực chạy 10/11/2026 |
| --- | --- |
| Java compile main+test | **185 source thành công**, Java 21, JavaCompiler helper local đã có |
| MySQL opt-in `RankHistorySeedMysqlTest` | **2 pass, 0 failure/error/skipped**, kết thúc 16:07:59 |
| Backend toàn suite | **139 tổng: 137 pass, 2 skipped**, 0 failure/error, kết thúc 16:10:06; hai skipped là opt-in đã chạy riêng ở trên |
| Frontend `npm.cmd test -- --reporter=dot` | **34 pass / 14 file**, 16:07 |
| `git diff --check` | Không có lỗi whitespace; Git có thể cảnh báo LF/CRLF |

Không đổi frontend ở đợt này nên không lặp production build; build đã đạt ở đợt UI/seed trước. Không tuyên bố đã chạy `mvn clean verify/package`: sandbox ở đợt trước chặn Maven compiler/JAR `toRealPath`. Lần này tái biên dịch toàn bộ source mới bằng helper JavaCompiler hiện hữu vào `target/test-classes` (đứng trước main classpath), rồi chạy Surefire; kết quả không dựa vào class cũ của MatchParticipant/test.

Các lệnh backend thực chạy từ `sporthub-api` (datadir mới được truyền đúng instance test):

```powershell
java target/ui-seed/CompileAudit.java target/ui-seed/all.args
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dtest=RankHistorySeedMysqlTest' '-Dsporthub.seed.mysql=true' '-Dsporthub.seed.test.datadir=<isolated-fk-datadir>' surefire:test
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' surefire:test
```

Artifact local dưới `sporthub-api/target/ui-seed/fk-20261110-160657/`: `compile.log`, `mysql-fk-test.log`, `mysql-fk-result.xml`, `backend-regression.log`, `frontend-regression.log`, `schema-after-cleanup.tsv`. Các file bị Git ignore; log test có thể chứa JWT/password fixture tổng hợp, không commit/chia sẻ log HTTP thô. Main/Azure/Google credentials thật không được dùng.

## Áp dụng sau backup và rủi ro còn lại

Hướng dẫn SQL/Workbench/cleanup: [dev-seeds README](../database/dev-seeds/README.md). Trình tự: backup có thể restore → đối soát bản sao và dừng writers → preflight metadata/orphan → đặt đúng database/confirm trong session → chạy toàn bộ migration với stop-on-error → xác minh FK/action/index/orphan → cleanup Rank-only cũ nếu có → seed FULL HISTORY → gọi API test → cleanup và đối chiếu dữ liệu ngoài fixture.

**Database chính chưa được xác minh an toàn, không thực thi migration ở đó trong đợt này.** Chỉ chạy sau backup/đối soát bản sao và được chủ dự án chấp thuận. Không khởi động app với `ddl-auto=update` để tự sửa schema thay migration; dùng validation sau migration được review. Không sửa `.env` thật. Nếu preflight báo orphan/type/name collision, dừng để xử lý nguyên nhân theo quyết định riêng, không sửa hash/row hoặc tắt FK để ép qua.

MySQL DDL có thể chờ metadata lock, tốn thời gian/I/O khi validate bảng lớn; cần maintenance window, một runner và schema ổn định. FK tương đương đã tồn tại có thể dùng action khác RESTRICT; migration giữ nguyên để tránh đổi behavior hiện hữu, cần review output trước triển khai. Chưa xác nhận dữ liệu thật, dung lượng/lock timing hoặc restore backup triển khai.

Các dependency Huy/Đạt trong [integration contracts](hoang-integration-contracts.md) còn nguyên: bracket topology/final/champion, scheduling policy và thứ tự lock Match/Court/Booking, approved roster/registration/snapshot và coordination. Fixture không tạo roster/booking/scheduling policy, không coi court null trong read fixture là lịch thi đấu hoàn chỉnh. Không tự triển khai hoặc thay module của hai người đó.
