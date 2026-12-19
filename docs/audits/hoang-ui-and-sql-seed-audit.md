# Hoàng — Avatar, Select Rank và SQL fixture

Ngày kiểm tra: **10/11/2026**, múi giờ Asia/Bangkok. Trạng thái cuối: **PARTIAL** cho việc xác nhận demo thực tế; phần code, Select, SQL fixture và các test cục bộ bên dưới đã hoàn tất. Google/Azure thật và schema/database triển khai chưa được kiểm tra. Không suy kết quả từ fixture thành bằng chứng tích hợp lifecycle của Huy/Đạt.

## Tiếp tục sau gián đoạn

Đã đọc lại prompt đính kèm về Google Avatar/Select Rank/MySQL, kiểm tra `git status --short -uall`, `git diff`, file untracked và generator hiện hữu trước khi tiếp tục. Repo đang ở `feat/auth-user-sport`, có nhiều thay đổi Auth/Rank/Match và audit từ các vòng trước. Giữ nguyên các thay đổi đó, hai DOCX untracked và trạng thái xóa có sẵn của `docs/auth-support-implementation.md`. Không reset/revert, không commit/push/merge. Không sửa `.env`, `application.properties`, application main hay database ứng dụng.

Snapshot trước đợt Avatar/Select được lưu trong `sporthub-api/target/ui-seed/before.json` và `status-before.txt` (artifact local bị Git ignore). Đối chiếu source và log đã có giúp tránh triển khai lại công việc đã hoàn thành.

| Yêu cầu | Khi tiếp tục | Sau vòng này |
| --- | --- | --- |
| Avatar Google/custom, Header/Profile, fallback, refresh | DONE ở mức automated test: code đã có, 23 test backend mục tiêu và 34 frontend đã đạt | DONE trong phạm vi code/test; chạy lại suite hiện tại thành công |
| Select RankPanel và `/ranks` dùng component có sẵn | DONE ở mức automated test | DONE; giữ API/data flow, build thành công |
| Generator + hai SQL | PARTIAL: đã tạo nhưng chưa xác nhận thực thi MySQL | DONE trên MySQL test riêng; sửa lỗi, kiểm tra Rank-only và full History |
| README sử dụng script | NOT_DONE | DONE |
| Integration test MySQL/REST fixture | NOT_DONE | DONE, opt-in để không chạy nhầm database |
| Báo cáo này | NOT_DONE | DONE |
| Cloud avatar thật, schema triển khai, lifecycle Huy/Đạt | BLOCKED/chưa có bằng chứng môi trường | Vẫn chưa xác minh; xem giới hạn bên dưới |

**Đã làm trước gián đoạn:** triển khai avatar backend/frontend, cập nhật Select và test; tạo generator/SQL bản đầu. Log mục tiêu backend ghi 23/23, frontend 34/34.

**Hoàn tất sau tiếp tục:** sửa thứ tự `DECLARE` trong cleanup procedure, escaping quote của dynamic SQL, guard database/xác nhận trước helper DDL, kiểm tra số manifest khi cleanup, đưa ngày fixture về tháng 10/2026; sinh lại hai SQL bằng generator cũ. Chỉnh fallback kế thừa đúng font-size. Thêm test MySQL với REST thật, README, báo cáo và chạy lại suite/build. Không tạo generator trùng chức năng.

## Avatar: nguyên nhân và cách sửa

Luồng cũ chỉ gán Google picture khi tạo tài khoản mới; đăng nhập lại/liên kết tài khoản chưa đồng bộ ảnh vào profile. `LoginResponse` thiếu `avatarUrl`, trong khi một số component tự đọc/cache profile riêng. Thẻ ảnh cũ thiếu fallback phù hợp, tên đầy đủ trong alt có thể hiện tràn khung tròn khi ảnh lỗi. GET profile khởi chạy trước upload cũng có thể trả về muộn và ghi đè avatar vừa cập nhật.

Hiện tại:

- `GoogleAuthService` lấy `picture` từ ID token đã qua verifier; chỉ nhận HTTPS trên Google image hosts `googleusercontent.com`/`ggpht.com`, không user-info/fragment/port tùy ý. Giữ giới hạn `avatar_url` 255 ký tự hiện tại: URL quá dài/không hợp lệ bị bỏ qua, không cắt thành URL hỏng. Không đổi schema.
- Lưu/đọc qua `UserProfile.avatarUrl`. Login mới, login tài khoản Google có sẵn và link thành công đều xử lý picture; `LoginResponse` bổ sung field và giữ constructor tương thích. Password login cũng trả avatar; `GET /api/users/me` tiếp tục dùng field hiện có.
- Custom avatar do upload Azure được giữ ưu tiên. Chỉ cập nhật profile trống hoặc URL provider đã nhận diện. Vì schema chưa có trường nguồn avatar riêng, việc nhận diện provider dựa trên host URL; không bổ sung dependency/schema chỉ cho việc này.
- Với profile đã tồn tại, khóa pessimistic và refresh entity trước quyết định thay ảnh để tránh dùng profile cũ khi upload vừa commit. Test unit mô phỏng tình huống profile cũ và test integration xác nhận persistence sau flush/clear; đây không phải stress test cloud upload đồng thời.
- `UserAvatar` dùng bộ Avatar hiện có, ảnh `alt=""`, `referrerPolicy="no-referrer"`, chỉ hiện ảnh sau load. Fallback tối đa hai chữ cái lấy từ tên, khung overflow hidden; không hiển thị tên đầy đủ làm alt trong vòng tròn.
- Header user/admin dùng hook chung, GET profile từ backend khi mount/token đổi, không dựa vào ảnh cũ trong localStorage. Event `userProfileUpdated` đồng bộ upload/link; revision guard bỏ qua GET cũ trả về sau event. Cache chỉ hỗ trợ session; backend là nguồn dữ liệu sau refresh.
- Profile dùng chung Avatar, giải phóng object URL preview; publish ngay khi upload thành công, kể cả nếu lưu các trường profile khác thất bại. Link Google tải lại profile sau thành công. Không thay authorization/re-authentication của liên kết.

Không có screenshot thực tế trong attachment được đọc ở vòng này; chưa xác minh CSP hoặc lỗi mạng trên deployment. Không sửa CSP dựa trên giả định. Các test ảnh load/error, URL và refresh đều dùng môi trường test, không gọi Google/Azure thật.

## Select Rank

RankPanel dùng `components/ui/select` hiện có (Base UI), label ID riêng, keyboard navigation, chevron, hover/focus ring, loading/disabled khi chưa tải được danh sách môn. Trigger cao 36px, toàn chiều rộng mobile và giới hạn chiều rộng desktop; popup portal có giới hạn chiều cao, xuống dòng tên dài; leaderboard có scroll ngang khi cần.

Profile và `/ranks` cùng dùng RankPanel nên dùng cùng Select. Giữ nguyên nguồn `getSports`, `getMyRank(sportId)` và `getLeaderboard(sportId,page)`, reset page khi đổi môn và bỏ qua response của effect cũ. Không hardcode điểm/rank, không thay chính sách quyền leaderboard, Elo, history unranked hoặc giới hạn actual players. Chưa kiểm tra trực quan bằng trình duyệt thật ở nhiều kích thước; accessibility/keyboard đã được kiểm tra qua component tests.

## SQL seed/cleanup và schema

Đã đối chiếu DBML, migration `20261110_hoang_rank_match.sql`, Entity/Repository Rank/Match/Participant/Tournament/Round/Team, RankService, MatchLifecycleService, MatchHistoryService và service gọi API frontend. SQL dùng cột canonical `tournament_team1_id`, `tournament_team2_id`, `result_recorded_by`, `result_recorded_at`. Không tự chạy migration lên database ứng dụng.

Hai file được sinh từ **generator duy nhất** `sporthub-api/scripts/generate-rank-history-fixtures.cjs`; generator không kết nối DB. Guard chỉ cho phép hai tên database dev cố định, yêu cầu xác nhận session `SHFIXRH1_DEV_ONLY`, giữ FK enabled. Preflight kiểm tra bảng/cột/engine/FK/unique index và role; schema không phù hợp thì abort hoặc chỉ Rank. Không tự backfill/sửa dữ liệu hay triển khai module còn thiếu.

Marker `SHFIXRH1`, test users riêng `shfixrh1*`, email tổng hợp `@example.invalid`; caller cấp BCrypt của mật khẩu test tự chọn. Không chứa credential của người dùng thật. Full mode tạo 5 users/profiles/user_roles, 2 sports, 5 ranks, 4 teams, 14 tournaments/rounds/matches, 28 tournament_teams và 28 participant history. Tổng 124 business row + 1 manifest run marker. Rank-only: 4 users/profiles/roles, 2 sports, 5 ranks = 19 business row + marker. Có 0 điểm, chưa có rank, hai môn, thắng/thua, 14 history mỗi player cho pagination/filter.

Baseline điểm là dữ liệu nhập fixture (Badminton 200/200, Tennis 400/420), không phải thay đổi initial rank production. Full mode tính Elo K=32 từng trận, floor 0, delta thực và tier/counters đồng bộ. Sau 12 trận Badminton Alice 194/BRONZE, Bob 206/SILVER; sau 2 trận Tennis 400/420 PLATINUM. Test so sánh từng participant với `EloService` production.

`sh_dev_seed_rows` lưu chính xác PK và fingerprint SHA-256 toàn bộ cột của row sở hữu. Seed lặp xác minh mode/count/hash rồi trả ALREADY_APPLIED. Cleanup khóa/kiểm tra dữ liệu, FK và logical references History, từ chối row bị sửa hoặc tham chiếu từ ngoài fixture, xóa từng PK theo thứ tự FK trong transaction. Không xóa bằng prefix hàng loạt, không tắt FK, không drop/truncate database; role chung được giữ. Có advisory lock giữa các lần chạy. Helper/manifest DDL có implicit commit; chỉ phần fixture DML là transactional, nên phải chạy trong tab không có transaction chờ. Không tuyên bố toàn file SQL atomic.

**History có thể BLOCKED trên schema hiện tại:** mapping scalar MatchParticipant không tự tạo FK `match_id -> matches.id` và `tournament_team_id -> tournament_teams.id`. Test thực tế đầu tiên xác nhận seed chuyển sang Rank-only khi thiếu chúng. Test sau thêm đúng hai FK chỉ trên bảng rỗng trong instance test riêng, rồi full History đạt. Điều này không xác nhận migration/schema ứng dụng thật đã đủ. README có orphan checks và bước chuẩn bị schema test riêng, không tự migrate app DB. Kiểu/default/constraint ngoài schema dự kiến có thể làm insert lỗi và rollback; cần đối chiếu schema trước demo.

## File thêm/sửa trong phạm vi yêu cầu này

Các file dưới đây có thay đổi của đợt Avatar/Select/Seed; một số đã có thay đổi hợp lệ trước đó và được giữ lại. Những file khác trong `git status` thuộc các vòng audit/Auth/Rank/Match trước, không được xem là sửa mới của đợt này.

| Nhóm | File |
| --- | --- |
| Backend avatar | `sporthub-api/src/main/java/com/sporthub/service/GoogleAuthService.java`, `AuthService.java`; `dto/response/LoginResponse.java`; `repository/UserProfileRepository.java` |
| Backend tests | `sporthub-api/src/test/java/com/sporthub/service/GoogleAuthServiceTest.java`, `GoogleAuthIntegrationTest.java`; **thêm** `RankHistorySeedMysqlTest.java` |
| Shared avatar | **Thêm** `sporthub-user/src/components/auth/UserAvatar.jsx`, `UserAvatar.test.jsx`, `src/hooks/use-current-user-profile.js`, `src/services/currentUserProfile.js` |
| Avatar consumers | `sporthub-user/src/user/components/user-layout.jsx`, `src/admin/components/admin-shell.jsx`, `src/user/pages/profile.jsx`, `src/components/auth/GoogleAccountLink.jsx`; **thêm** `src/user/components/current-avatar.test.jsx` |
| Select | `sporthub-user/src/user/components/rank-panel.jsx`, `rank-panel.test.jsx` |
| SQL/tools/docs | **Thêm** `sporthub-api/scripts/generate-rank-history-fixtures.cjs`; `docs/database/dev-seeds/sporthub-rank-history-seed.sql`, `sporthub-rank-history-cleanup.sql`, `README.md`; báo cáo này |

Không thêm dependency runtime, không sửa module Tournament/Bracket/Registration/Roster/Booking. `components/ui/select.jsx` có sẵn được tái sử dụng nguyên trạng.

## Kết quả kiểm thử thực tế

| Kiểm tra | Kết quả |
| --- | --- |
| Frontend `npm.cmd test -- --reporter=dot` | **34 pass / 14 file**, chạy lại sau tiếp tục, 15:45 ngày 10/11 |
| Frontend `npm.cmd run build -- --outDir ../sporthub-api/target/ui-seed/frontend-build` | **PASS**, production Vite build; cảnh báo JS chunk >500 kB (bundle khoảng 1.53 MB, gzip 434 kB) |
| Compile Java sau tiếp tục | **PASS 185 source** main+test qua JavaCompiler API với classpath dependency có sẵn, output `target/test-classes` |
| Backend suite bằng Maven Surefire sau compile trên | **138 tổng, 137 pass, 1 skipped**, 0 failure/error, kết thúc 15:45:55; skipped là MySQL opt-in |
| MySQL opt-in `RankHistorySeedMysqlTest` | **1 pass, 0 skipped/failure/error**, kết thúc 15:42:51; MySQL **8.0.46**, instance riêng port 23316 |
| `git diff --check` | PASS; chỉ có cảnh báo Git LF/CRLF, không có lỗi whitespace |

Lệnh suite backend đã thực thi từ `sporthub-api`:

```powershell
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' surefire:test
mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' '-Dtest=RankHistorySeedMysqlTest' '-Dsporthub.seed.mysql=true' surefire:test
```

Trong môi trường sandbox sau tiếp tục, Maven lifecycle `test-compile` thông thường bị `AccessDeniedException` ở thao tác JAR `Path.toRealPath`. Đã compile lại toàn bộ source thật bằng helper JavaCompiler local `target/ui-seed/CompileAudit.java` với argument file `target/ui-seed/all.args`, rồi chạy `surefire:test`; không dựa vào class cũ để tuyên bố pass. Helper/artifact chỉ ở target, không đổi pom/source production để né sandbox. **Chưa xác nhận `mvn clean verify/package` hoặc backend production JAR trong môi trường này.** Ngoài sandbox, nên chạy lại Maven lifecycle chuẩn trước phát hành.

Test MySQL kiểm tra `@@datadir` phải trùng thư mục test dưới `target/ui-seed`, từ chối schema đã có bảng trước khi Hibernate tạo schema; không dùng application main/Dotenv/credential `.env`. Google verifier/cloud storage được mock, HTTP authentication/JWT/Rank/History dùng backend thật. Đã thực hiện:

- Seed Rank-only khi thiếu hai FK, seed lặp và cleanup.
- Chuẩn bị hai FK trên bảng test rỗng; seed full, xác minh 14 matches/28 participant và 125 manifest; seed lặp không tăng row.
- Thiếu biến xác nhận bị từ chối trước helper DDL.
- Login bằng password fixture ngẫu nhiên; HTTP Rank me/leaderboard, History page 10+4, filter Badminton WIN=6/LOSS=6, Tennis=2. Rank New trả 0 mà không insert, Zero IRON; anonymous Rank me bị 401.
- Kiểm tra từng Elo delta/tier bằng service, orphan FK=0 và counters/history khớp.
- Sửa profile fixture: cleanup từ chối và giữ matches. Khôi phục đúng giá trị test, thêm team ngoài fixture tham chiếu Alice: cleanup tiếp tục từ chối, không xóa row ngoài.
- Sau khi loại đúng tham chiếu do test vừa tạo, cleanup thành công; cleanup lần hai an toàn. Control user/sport và hai role chung còn nguyên. Kiểm tra cuối manifest=0, users chỉ còn `unrelatedcontrol`.

Log local: `sporthub-api/target/ui-seed/frontend-final.log`, `frontend-build.log`, `compile-all.log`, `backend-final.log`, `mysql-seed-test.log`; XML bằng chứng riêng `mysql-seed-result.xml`. Các artifact bị Git ignore; log HTTP test có thể chứa session fixture, không chia sẻ/commit log thô. Instance MySQL test được dừng sau kiểm tra; dữ liệu artifact được giữ lại.

## Chạy SQL thử nghiệm và việc còn lại

Hướng dẫn đầy đủ, account, expected counts/API và cleanup: [dev-seeds/README.md](../database/dev-seeds/README.md). Thao tác tối thiểu: backup instance test → chuẩn bị đúng schema/role/FK → chọn một trong hai DB dev cho phép → SET biến xác nhận và BCrypt tự sinh → chạy seed cùng session Workbench → đăng nhập Alice/Bob trên backend test → kiểm tra Rank/History → chạy cleanup với biến xác nhận. Không sửa `.env` thật để thử.

Các giới hạn trước demo:

1. Chưa kiểm tra Google image/Azure upload thật, redirect/CSP của deployment, browser desktop/mobile thực tế. URL Google dài hơn cột 255 sẽ dùng fallback/ảnh đang có; cần xác nhận nhu cầu mở rộng schema riêng nếu có trường hợp này. Các tình huống logic đã có test, không tuyên bố cloud end-to-end pass.
2. History trên schema thiếu FK/table/index/role sẽ **BLOCKED** và seed chỉ Rank. Chưa đọc/chạy migration trên database ứng dụng hoặc bản sao dữ liệu triển khai; kiểm tra MySQL ở đây chỉ xác nhận schema test riêng. Không ghi đè kết luận migration của [review vòng 2](hoang-j2ee-review-round-2.md).
3. Huy còn bracket topology/final/champion status, scheduling policy và thứ tự lock Match/Court/Booking; Đạt còn registration/approved roster/snapshot rank và phối hợp khóa occupancy/roster. Chi tiết trong [integration contracts](hoang-integration-contracts.md). Fixtures đọc không thay các module này, không chứng minh winner progression/lifecycle thông qua giao diện giải thật.
4. Giữ nguyên các quyết định cần nhóm chốt: Elo floor 0, history chỉ ranked, giới hạn actual players. Không dùng seed để đổi các quy tắc đó.
5. Maven clean lifecycle/backend package còn giới hạn sandbox nêu trên; production frontend build đã đạt với cảnh báo bundle size.

**Kết luận trạng thái:** DONE cho các phần triển khai và test cục bộ đã liệt kê; **PARTIAL** cho xác nhận demo/deployment tổng thể do các giới hạn môi trường và dependency trên. Không còn phần README/generator/SQL test bị bỏ dở; không tuyên bố module Huy/Đạt hoàn thành.
