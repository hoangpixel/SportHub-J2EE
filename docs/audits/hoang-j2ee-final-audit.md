# Audit các module của Hoàng trong SportHub J2EE

Ngày thực hiện: **10/11/2026**, múi giờ Asia/Bangkok. Branch: `feat/auth-user-sport`.

## 1. Executive Summary

**Kết luận: PARTIAL – NEEDS_FOLLOW_UP.** Đã triển khai Rank, Start/Result, winner progression, transaction chống xử lý lặp, giao diện gọi API thật và sửa các lỗi tích hợp của module cũ. Chưa thể xác nhận toàn luồng Tournament trên hệ thống thật vì scheduling, roster, Bracket và môi trường MySQL/dịch vụ ngoài còn thiếu điều kiện xác minh.

Ma trận dưới đây gồm **28 hạng mục: 20 DONE, 3 PARTIAL, 0 NOT_DONE, 5 BLOCKED**. DONE nghĩa là có kiểm thử cục bộ phù hợp; không đồng nghĩa đã xác minh trên production. Các điều kiện ngoài phạm vi kiểm thử được tách thành PARTIAL/BLOCKED.

- Backend cuối: **120 test pass, 0 failure, 0 error, 0 skipped**, 19 suite.
- Frontend cuối: **26 test pass, 0 fail**, 11 file; production build thành công.
- Đã biên dịch toàn bộ **184 Java source** bằng JavaCompiler API của JDK 21 để khắc phục lỗi sandbox; Maven Surefire và đóng gói Spring Boot JAR thành công. Lệnh Maven lifecycle chuẩn vẫn bị lỗi môi trường, mô tả tại mục 6.
- Không chạy ứng dụng với database cấu hình thật, không chạy migration lên database thật, không sửa `.env`, không commit/push/merge.
- Không triển khai lại Tournament/Bracket/Court của Huy hoặc Team/Registration/Booking của Đạt. Thay đổi dùng chung giới hạn ở contract, đọc roster, Match mapping và navigation cần cho các module của Hoàng.

Nguồn đã đọc đầy đủ, gồm paragraph và table trong DOCX: `docs/phân công lại J2EE.docx`, `docs/luồng hoạt  động.docx` (tên thực tế có **hai dấu cách** giữa “hoạt” và “động”). Trích xuất OOXML bằng .NET ZipFile/XML vì máy không có `python`. Ownership theo tài liệu phân công mới; nghiệp vụ theo tài liệu luồng; DBML theo `docs/database/sporthub.dbml`.

## 2. Task Audit Matrix

Tiền tố bằng chứng: **B** = `sporthub-api/src/main/java/com/sporthub/`; **BT** = `sporthub-api/src/test/java/com/sporthub/`; **F** = `sporthub-user/src/`. Tên test ở cùng dòng là kiểm thử đã chạy; các giới hạn tích hợp được nêu riêng.

| ID / nhóm / yêu cầu | Trước | Thay đổi / kết quả | Sau | Bằng chứng source và test |
| --- | --- | --- | --- | --- |
| A01 Auth: register/login/hash | PARTIAL | Giữ register/hash; hỗ trợ login email như giao diện đang quảng bá; sai mật khẩu bị từ chối | DONE | B `service/AuthService.java`; BT `service/AuthServiceTest.java`, `GoogleAuthIntegrationTest.localLoginAcceptsEmailAndRejectsWrongPassword` |
| A02 Google login và linking | PARTIAL | Nối GoogleSignIn vào Login/Register thay nút giả; thêm `/account-links`; lưu phiên và điều hướng | PARTIAL | B `service/GoogleAuthService.java`, `security/GoogleTokenVerifier.java`; BT `GoogleAuthServiceTest`, `GoogleAuthIntegrationTest`, `GoogleTokenVerifierTest`; F `ModernAuthSlider.test.jsx`. Chưa OAuth thật/client ID trên trình duyệt |
| A03 JWT, role/permission, 401/403 | PARTIAL | JWT của user đã xóa trả 401; query sai trả 400; API result bảo vệ cả controller và service | DONE | B `security/JwtAuthenticationFilter.java`, `config/SecurityConfig.java`, `controller/StaffMatchController.java`; BT `security/ModuleHttpSecurityTest` (8 test), `MatchRankIntegrationTest.permissionsProtectServiceEvenWithoutController` |
| A04 Logout/session hiện có | PARTIAL | Giữ logout xóa phiên local; sửa claim userId/sub và chặn token lỗi/hết hạn ở route | DONE | F `services/authService.js`, `authz.js`, `components/auth/ProtectedRoute.jsx`, `AccessRoute.jsx`; `authService.test.js`, `authz.test.js`. JWT vẫn stateless đến expiration, không thêm blacklist |
| A05 Đổi/đặt mật khẩu | PARTIAL | Sửa 6 test frontend lỗi: tải hasPassword, ẩn old password khi chưa có, khóa form khi tải lỗi, refresh sau conflict; thống nhất min 8 | DONE | F `user/pages/change-password.jsx`, `services/userService.js`, `change-password.test.jsx` (6 test); BT `UserServiceTest`, `UserPasswordConcurrencyTest`, `GoogleAuthIntegrationTest` |
| A06 Profile/avatar | PARTIAL | Giữ profile/avatar; thêm RankPanel và link trang liên kết | PARTIAL | B `service/UserService.java`; BT `UserServiceTest` (14), `AzureBlobStorageServiceTest` (5); F `profile.test.jsx`. Storage được mock, chưa upload Azure thật |
| A07 Admin User Management | PARTIAL | Đồng bộ collection UserRole khi tạo user; cập nhật role theo chênh lệch, khóa user, giữ khóa ghép không đổi | DONE | B `service/UserService.java`; BT `MatchRankIntegrationTest.adminLifecycleReturnsFreshRolesAndPersistsChanges`, `UserServiceTest`, `ModuleHttpSecurityTest` |
| A08 User search/filter/sort/page | PARTIAL | Thêm status/role, whitelist sort, tie-break id, giới hạn page size; nối bộ lọc UI | DONE | B `controller/AdminUserController.java`, `service/UserService.java`; F `admin/pages/users.jsx`; BT `adminSearchFiltersStatusRoleSortAndPagination`, `adminUserSearchFiltersArePassedThrough` |
| A09 Quản lý Role/Permission | PARTIAL | Giữ ADMIN bất biến; validate trước sửa; cập nhật chênh lệch tránh xóa/chèn lại cùng PK | DONE | B `service/AccessControlService.java`, `controller/AdminAccessController.java`; BT `AccessControlServiceTest` (2), `replacingPermissionsPreservesExistingCompositeKeys`, `ModuleHttpSecurityTest` |
| A10 History đúng current user, score, rating | PARTIAL | Nối Match Result → MatchHistoryService; sửa native query theo DBML; xác minh score theo góc nhìn từng đội | DONE | B `service/MatchHistoryService.java`, `repository/MatchParticipantRepository.java`; BT `rankedCompletionIsAtomicAndHistoryIsPrivateFilteredAndPaginated`, `historyAlwaysUsesAuthenticatedUsername` |
| A11 History pagination/filter | PARTIAL | Thêm sportId/result tùy chọn, count tương ứng, thứ tự ổn định created_at/id; UI lọc thắng/thua | DONE | B `controller/UserController.java`, native query; F `match-history.jsx`, `matchHistoryService.js`; BT test history ở A10 và `invalidFilterOrMissingSportHas400` |
| A12 Support conversation/message lifecycle | PARTIAL | Giữ backend hiện có; thay mock chat trong UserLayout bằng SupportWidget thật | DONE | B `service/SupportService.java`; BT `SupportServiceIntegrationTest` (19); F `user-layout.test.jsx`, `support-widget.test.jsx`, `admin/pages/messages.test.jsx` |
| A13 Support authorization, sender, audit bền vững | PARTIAL | Giữ access policy, sender thật và event persist; widget thật đã được nối từ layout | DONE | B `service/SupportAccessPolicy.java`, `entity/SupportMessage.java`, `SupportConversationEvent.java`; BT `customersAndStaffCannotReadOutsideScope`, `adminAndScopedStaffCreateAndUseRealSender`, `messageSaveFailureRollsBackConversationAndAudit`, `revokedScopeRemovesReadSearchAndSendAccess` |
| A14 WebSocket/STOMP realtime | PARTIAL | Giữ publish sau commit và subscription riêng user; UI dùng supportSocket hiện có | PARTIAL | B `event/SupportRealtimePublisher.java`, `security/WebSocketAuthInterceptor.java`; BT `SupportRealtimePublisherTest` (1), `WebSocketAuthInterceptorTest` (3). Chưa kiểm tra hai browser qua broker thật |
| R01 Rank riêng theo sport/DTO/registration contract | NOT_DONE | Entity/repository/service/RankSummaryDto; chưa có rank trả 0/IRON; getOrCreate có khóa user | DONE | B `entity/UserSportRank.java`, `service/RankService.java`, `dto/response/RankSummaryDto.java`; BT `leaderboardIsScopedStableAndBounded`, các test Match/Rank |
| R02 Elo/tier/wins/losses/current rating | NOT_DONE | K=32, trung bình actual players, delta thực sau chặn sàn, rankedMatches và wins/losses | DONE | B `service/EloService.java`, `MatchLifecycleService.complete`; BT `EloServiceTest` (2: công thức và mọi ngưỡng tier), `rankedCompletionIsAtomicAndHistoryIsPrivateFilteredAndPaginated`, `floorUsesActualDeltaAndDoesNotCreateNegativeRating` |
| R03 Leaderboard pagination/sort | NOT_DONE | Page theo sport, rating giảm dần/userId tăng dần, size 1..100 | DONE | B `controller/RankController.java`, `repository/UserSportRankRepository.java`; BT `leaderboardIsScopedStableAndBounded`; F `rank-panel.test.jsx` |
| M01 Staff Start Match | NOT_DONE | Chỉ SCHEDULED, đủ court/lịch và hai team APPROVED cùng giải; ghi actual_start_at | DONE | B `MatchLifecycleService.start`; BT `invalidScoresAndUnstartedResultAreRejected`, test ranked completion; F `matches.test.jsx` |
| M02 Score/winner/COMPLETED/audit/permission | NOT_DONE | Điểm do staff xác nhận; không âm/không hòa, winner từ server, actor/time; không có auto-score timer | DONE | B `MatchLifecycleService.complete`, `MatchResultRequest.java`, `StaffMatchController.java`; BT `ModuleHttpSecurityTest`, `invalidScoresAndUnstartedResultAreRejected`; F `matches.test.jsx` |
| M03 Winner progression | NOT_DONE | Khóa/refresh target, kiểm tra cùng giải/round tiến tới/slot trống; không ghi đè | DONE | B `MatchLifecycleService.advance/validateNext`; BT `occupiedBracketSlotRejectsWholeResult`, `twoFeedersAdvanceIntoDifferentSlotsWithoutLostUpdates`, test ranked completion. Dữ liệu bracket trong test là fixture, không phải BracketService thật |
| M04 Transaction/idempotency/concurrency | NOT_DONE | Khóa source Match và users theo ID tăng; marker và history unique; rollback cả progression/rank/history | DONE | BT `parallelConfirmationProcessesOnce`, `lateFailureRollsBackWinnerProgressionAndAllRatings`, `unrankedTournamentAdvancesWithoutRankOrHistory`, `twoFeedersAdvanceIntoDifferentSlotsWithoutLostUpdates` |
| M05 Roster thực từ module Đạt | BLOCKED | Có read-only gateway JDBC; validate actual players, chặn ngoài roster/trùng; thiếu table/data thì 409 | BLOCKED | B `TournamentRosterGateway.java`, `JdbcTournamentRosterGateway.java`; BT `JdbcTournamentRosterGatewayTest` (2), `outsidersAndDuplicatePlayersAreRejected`. Chưa có Entity/service registration/roster của Đạt trong repo |
| I01 MatchCreation contract cho Huy | NOT_DONE | Service tạo record Match từ round/team có sẵn; CREATED; không sinh round/seed; validate next relation | DONE | B `MatchCreationRequest.java`, `MatchLifecycleService.create`; BT `creationAndMissingSchedulingDependencyPreserveMatch`; contract bàn giao kèm báo cáo |
| I02 MatchSchedule/Booking occupancy | BLOCKED | Có service contract + MatchSchedulePolicy; thiếu implementation thì fail closed, không đổi lịch | BLOCKED | B `MatchScheduleRequest.java`, `MatchSchedulePolicy.java`, `MatchLifecycleService.schedule`; BT `creationAndMissingSchedulingDependencyPreserveMatch`. Huy/Đạt cần cùng court lock và overlap query |
| F01 Frontend thuộc Hoàng gọi API thật | NOT_DONE | RankPanel/Profile, `/ranks`, `/admin/matches`, actual player selection, result refresh, SupportWidget/Google thật | DONE | F `rankService.js`, `matchService.js`, `rank-panel.jsx`, `admin/pages/matches.jsx`, `App.jsx`, `ModernAuthSlider.jsx`; Vitest cuối 26 pass, Vite build pass. HTTP được mock trong component test |
| F02 Rank/Result/History/Bracket toàn UI | BLOCKED | Match list refresh sau confirm; Rank/History đọc API khi vào trang; phát event để Huy tích hợp | BLOCKED | F `admin/pages/matches.jsx`; Huy `admin/components/tournaments/bracket.jsx`, `admin/pages/tournament-detail.jsx` vẫn import mock-data; chưa có tournament/bracket API thật |
| D01 Migration trên MySQL hiện hữu | BLOCKED | Có SQL đổi tên cột bảo toàn dữ liệu và tạo ranks; dừng nếu hai bộ cột cùng tồn tại | BLOCKED | `docs/database/migrations/20261110_hoang_rank_match.sql`; mapping/query xác minh bằng H2, chưa chạy SQL MySQL vì chưa có MySQL test/CLI/container |
| E01 Full Tournament → History end-to-end | BLOCKED | Đã kiểm thử đoạn Start → Result → Advance → Rank → History bằng DB H2/fixture | BLOCKED | `MatchRankIntegrationTest` (15 test); thiếu Tournament/Bracket/Registration/Scheduling/Booking thực; không tuyên bố tích hợp đầu-cuối thành công |

## 3. Source Code Changes

Danh sách đầy đủ từng file ở mục 9; các nhóm thay đổi và mục đích:

- Rank: thêm `UserSportRank`, `UserSportRankRepository`, `RankService`, `EloService`, `RankSummaryDto`, `RankController`. Bổ sung `UserRepository.findLockedById` để khóa cả trường hợp rank row chưa tồn tại.
- Match: thêm `MatchRepository`, `MatchLifecycleService`, `StaffMatchController`; các DTO creation/schedule/result/response; đọc roster qua gateway; scheduling qua interface. Không thêm API tự set rank, không có timer chấm điểm.
- Entity `Match` và `MatchParticipantRepository`: thống nhất tên cột với DBML. Giữ Java property/route hiện có. Các field audit mới của DTO dùng tên Java `resultEnteredBy/At`, mapping sang `result_recorded_by/at`.
- Auth/User/Access: login email; JWT user bị xóa xử lý như chưa xác thực; lỗi tham số trả 400; user filter/sort/page; đồng bộ UserRole trả về; cập nhật role/permission theo chênh lệch để giữ PK hiện hữu.
- History: bộ lọc tùy chọn và query count tương ứng; giữ overload service cũ cho caller nội bộ.
- Frontend: thêm RankPanel, trang Rank, điều hành Match, liên kết Google; nối widget hỗ trợ và GoogleSignIn có sẵn vào flow; sửa form password; bổ sung bộ lọc user/history và kiểm tra session trong route.
- Test: thêm 5 Java suite (HTTP security, AccessControl, Elo, JDBC roster, Match/Rank), bổ sung email login vào GoogleAuthIntegrationTest; thêm 6 file Vitest (authService, authz, ModernAuthSlider, layout, RankPanel, matches).

Ảnh hưởng Huy/Đạt: thêm contract để gọi thay vì ghi Match repository trực tiếp. Không sửa Entity/Service/Controller quản lý Tournament, Round, Team, Registration, Court hoặc Booking. `App.jsx`, layout và admin-shell là thành phần dùng chung chỉ thêm route/menu và nối Support thuộc Hoàng. Toàn bộ **14 SportServiceTest** cũ vẫn pass; repo chưa có test đủ cho Booking/Tournament, nên không khẳng định không regression toàn bộ các module chưa triển khai.

## 4. Database Changes

1. Thêm entity/bảng `user_sport_ranks`: unique `(user_id,sport_id)`, FK users/sports; rating/tier, counters, timestamps, leaderboard index. JPA dùng `Long`/signed BIGINT giống schema Hibernate hiện có; DBML mô tả ID bằng int, cần đối chiếu kiểu thực trước áp dụng SQL.
2. Giữ bảng `matches`, dùng cột chuẩn DBML: `tournament_team1_id`, `tournament_team2_id`, `result_recorded_by`, `result_recorded_at`. Code cũ dùng `team1_tournament_team_id`, `team2_tournament_team_id`, `result_entered_by`, `result_entered_at`; migration đổi tên để giữ dữ liệu, không thêm cột song song rỗng.
3. `match_participants` giữ schema/unique cũ, thêm luồng ghi từ complete. Không tạo bảng rank_history riêng.
4. Không thay schema roster của Đạt. Gateway chỉ SELECT `tournament_team_members`.

**Không migration nào được thực thi trên database thật trong phiên này.** SQL là script thủ công MySQL 8, có DDL implicit commit; cần backup và dừng writers. Nếu cả cột legacy và canonical tồn tại, script dừng, yêu cầu đối soát dữ liệu. Nếu ranks đã tồn tại, `CREATE IF NOT EXISTS` không sửa thiếu index/constraint: kiểm tra `SHOW CREATE TABLE` trước. Không dùng `ddl-auto=update` để đổi tên vì có thể bỏ dữ liệu ở cột cũ.

## 5. API & Frontend Integration

Hợp đồng đầy đủ: [hoang-integration-contracts.md](hoang-integration-contracts.md).

API thêm: `GET /api/ranks/me`, `GET /api/ranks/leaderboard`, `GET /api/staff/matches`, `GET /api/staff/matches/roster/{tournamentTeamId}`, `PUT /api/staff/matches/{id}/start`, `PUT /api/staff/matches/{id}/result`.

API mở rộng tương thích: `GET /api/users/me/match-history` thêm `sportId,result`; `GET /api/admin/users` thêm `status,role,sortBy,direction`. Không thay route/response cũ. Create/schedule là Java service contract cho Huy, không mở endpoint bỏ qua Bracket/occupancy validation.

Frontend thật: Auth/Login/Register/Profile/Password/AdminUser/Permissions/History/Support; thêm `/ranks`, `/admin/matches`, `/account-links`. Trang staff tải roster, chọn actual players, nhập score thủ công, khóa submit khi đang lưu và hiển thị lỗi server. Leaderboard đổi sport/phân trang bằng API; backend quyết định điểm/tier/winner.

Mock còn lại ngoài phạm vi: Tournament/Bracket (`admin/pages/tournaments.jsx`, `tournament-detail.jsx`, `admin/components/tournaments/bracket.jsx`); Team (`admin/pages/teams.jsx`, `user/pages/my-teams.jsx`); Booking/Payment/Voucher/Review/Dashboard và một số Venue/OpenPlay/Schedule vẫn import `services/mock-data.js` hoặc dữ liệu demo. Không đổi các flow đó sang API giả. Support mock trong `UserLayout` và nút Google giả đã được thay bằng component API có sẵn.

Staff cần được Admin cấp **MANAGE_MATCHES** trước demo; default seeder hiện chỉ cấp VIEW_MATCHES cho STAFF. Giữ nguyên rule cấp quyền hiện có, không tự nâng quyền toàn bộ staff. Bracket của Huy cần tải Match DTO thật hoặc xử lý `match-result-updated` thay vì đọc mock.

## 6. Testing Results

### Các lệnh và kết quả thực tế

| Bước | Lệnh / cách chạy | Kết quả |
| --- | --- | --- |
| Baseline Maven mặc định | `mvn -B -ntp test` | Không chạy được: local repo mặc định C:\.m2 không ghi được |
| Baseline backend với cache có sẵn | `mvn -B -ntp -o '-Dmaven.repo.local=C:\Users\mhoang\.m2\repository' test` | 90 test pass; không coi là clean build vì Maven dùng class đã có |
| Baseline frontend | `npm.cmd test -- --reporter=dot` | 15 test: 9 pass, 6 fail, tất cả fail thuộc change-password |
| Maven compile/test sau sửa | Với cache người dùng, cache sao chép vào target, forked javac và bản source trong temp | Lỗi sandbox Windows `AccessDeniedException` ở `Path.toRealPath`, cả path class directory lẫn jar; không gọi là Maven verify pass |
| Biên dịch toàn bộ source cuối | `java target/AuditCompile.java target/audit-all.args` | `COMPILED_ALL_SOURCES=true sourceCount=184`, exit 0; 165 main + 19 test sources, JDK 21, Lombok và test dependencies đúng classpath Maven |
| Backend cuối | `mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' surefire:test` | **120 pass**, failures/errors/skipped = 0; **19 suite**, BUILD SUCCESS |
| Đóng gói backend cuối | `mvn -B -ntp -o '-Dmaven.repo.local=target/audit-m2' jar:jar spring-boot:repackage` | BUILD SUCCESS, JAR trong target; không khởi chạy JAR với DB thật |
| Frontend cuối | `npm.cmd test -- --reporter=dot` | **26 pass**, 11 file, exit 0 |
| Production frontend cuối | `npm.cmd run build -- --outDir build-audit` | exit 0, 2937 modules; cảnh báo chunk JS lớn, không có lỗi build |
| Diff | `git diff --check` | exit 0; chỉ cảnh báo LF/CRLF từ Git khi đọc một số file |

Workaround Java dùng `JavaCompiler.getTask` với StandardJavaFileManager do caller quản lý, biên dịch toàn bộ main/test cùng lúc, không đóng ZipFS trước khi process thoát để tránh lỗi sandbox. Không bỏ kiểm tra compilation diagnostic, không sửa test để bỏ qua lỗi nghiệp vụ. Main class đã biên dịch được sao chép sang `target/classes` trước đóng gói. Helper/argfile nằm trong target và chỉ phục vụ phiên audit; không sửa POM vì lỗi này thuộc môi trường. Trên máy ngoài sandbox cần chạy lại **`mvn clean verify`** theo lifecycle chuẩn.

Một vòng test mới phát hiện fixture role name dài quá varchar(30), đã sửa fixture; test quản trị tiếp theo phát hiện lỗi dùng hai instance cùng UserRole ID khi tạo user, đã sửa lấy managed instance từ repository. Kết quả cuối ở trên thay thế các lần thất bại trung gian, không giấu chúng.

### Bằng chứng lưu tại máy

- `sporthub-api/target/audit-javac.log`: biên dịch cuối.
- `sporthub-api/target/audit-tests.log` và `target/surefire-reports/TEST-*.xml`: kết quả cuối 120 test.
- `sporthub-api/target/audit-package.log`: package/repackage cuối.
- `sporthub-api/target/audit-frontend-tests.log`, `audit-frontend-build.log`: Vitest/build cuối.
- `sporthub-api/target/frontend-build-audit/`: output Vite cuối, đã chuyển khỏi thư mục source; `sporthub-user/dist` được trả về nội dung trước lần build.

DB tests dùng H2 và dữ liệu fixture riêng; Google verifier/Azure storage được mock ở nơi cần. Không dùng DB production, không gửi token thật. Chưa có MySQL test/container/CLI; chưa chạy migration MySQL, browser OAuth, upload Azure, STOMP hai browser hoặc E2E Tournament thật. Component tests dùng HTTP mocks và không thay thế các bước đó.

## 7. Remaining Issues & Risks

1. **Scheduling/booking occupancy:** Huy cần implementation MatchSchedulePolicy kiểm tra court active/hours, sport, tournament window, duration/break và overlap booking/match; Đạt và Huy phải cùng khóa court khi ghi. Hiện service trả 409 khi thiếu policy, không lưu lịch chưa kiểm tra.
2. **Roster/registration:** Đạt cần bảng snapshot và dữ liệu APPROVED đóng băng. Adapter đọc thật sẵn sàng, nhưng test kết quả dùng mocked gateway vì registration chưa có. Thiếu bảng trả 409 và rollback; không lấy current team_members thay thế.
3. **Bracket/Tournament:** Huy cần nối create contract vào generate bracket và làm UI đọc Match DTO. BracketService phải bảo đảm một feeder/slot và cấu trúc đầy đủ; final winner lấy từ Match cuối. Không tự đổi tournament status/champion record trong module Huy.
4. **Migration:** phải chạy trên MySQL clone có dữ liệu legacy để kiểm tra rename/FK/index và dữ liệu giữ nguyên. Chưa xác minh MySQL deadlock behavior; các test concurrency hiện dùng H2.
5. **Các điểm nghiệp vụ cần nhóm xác nhận:** chặn rating sàn 0 là quyết định triển khai dựa trên tier bắt đầu 0/IRON; tài liệu chưa nói trực tiếp điểm âm. History ghi delta thực sau sàn. Theo mục 5.1 bước 6 của tài liệu, tournament unranked không tạo match_participants và không đổi rank; vẫn score/audit/advance. Nếu muốn history cả unranked phải thống nhất lại rule.
6. **Actual players vs roster:** chỉ có min/max players/team trong schema; hiện validate danh sách thi đấu trong khoảng đó. Nếu min/max dùng riêng cho roster có dự bị, cần thống nhất field/rule số người trên sân. Không tính điểm cho người dự bị không được chọn.
7. **Dịch vụ ngoài và realtime:** cần client ID/origin Google đúng, test linking bằng tài khoản thử, test Azure và hai phiên chat thật. Không sửa `.env` thật trong phiên này.
8. **Xác minh môi trường:** chạy clean Maven verify ngoài sandbox. Frontend bundle khoảng 1.53 MB minified (434 KB gzip) có warning; tối ưu chia chunk là việc tiếp theo, không phải lỗi ngăn build.

Không có kết quả kiểm thử thất bại còn bị bỏ qua ở bộ test cuối. Những giới hạn kể trên là lý do giữ kết luận PARTIAL, không tuyên bố READY_FOR_REVIEW hay hoàn tất toàn hệ thống.

## 8. Final Handover Checklist

- [x] DONE — Auth/User/Permission/Password, backend authorization và lỗi HTTP.
- [x] DONE — Match History current user, score/rating và pagination/filter.
- [x] DONE — Support lifecycle/access/sender/audit, nối layout sang API.
- [ ] PARTIAL — Google/Azure và Support STOMP cần test dịch vụ/browser thật.
- [x] DONE — Rank theo sport, Elo/tier, counters, leaderboard và DTO/service.
- [x] DONE — Start/Result/audit, advance, rollback, chống lặp và concurrent confirm bằng kiểm thử cục bộ.
- [x] DONE — RankCard/Leaderboard/StaffMatchControl gọi service API thật, production build và component tests.
- [x] DONE — Bàn giao contract creation/schedule/roster và lý do fail closed.
- [ ] BLOCKED — Huy hoàn tất scheduling policy và tích hợp Bracket thật.
- [ ] BLOCKED — Đạt cung cấp registration/roster snapshot và shared booking occupancy lock.
- [ ] BLOCKED — MySQL clone migration test, sau đó full Tournament → History end-to-end.
- [ ] Trước demo — Admin cấp MANAGE_MATCHES cho staff phụ trách; chuẩn bị giải và đội APPROVED qua module thật; xác nhận rule sàn rating, unranked history và actual-player limits.
- [ ] Trước demo — Chạy `mvn clean verify` ngoài sandbox và các smoke test Google/Azure/STOMP, không dùng dữ liệu production để thử ghi/xóa.

## 9. Git Status & Changed Files

Branch lúc bắt đầu và cuối: `feat/auth-user-sport`. Không tạo commit, không stage, không push/merge. Các thay đổi có trước được giữ nguyên:

```text
 D docs/auth-support-implementation.md
?? docs/luồng hoạt  động.docx
?? docs/phân công lại J2EE.docx
```

Không khôi phục tệp Markdown mà người dùng đã xóa; hai DOCX chỉ được đọc. Các output build/log nằm trong target, không đưa vào source diff. Do `.git` chỉ đọc, thao tác restore qua Git không tạo được index.lock; các tệp dist do lần build tạo ra đã được phục hồi từ blob HEAD bằng thao tác ghi working tree, không thay index và không đụng thay đổi có trước.

Danh sách source/test/tài liệu do phiên này thêm hoặc sửa được chụp dưới đây. `M` = sửa tracked file, `??` = thêm chưa stage.

<!-- CHANGED_FILES -->

```text
 M sporthub-api/src/main/java/com/sporthub/controller/AdminUserController.java
 M sporthub-api/src/main/java/com/sporthub/controller/UserController.java
 M sporthub-api/src/main/java/com/sporthub/entity/Match.java
 M sporthub-api/src/main/java/com/sporthub/exception/GlobalExceptionHandler.java
 M sporthub-api/src/main/java/com/sporthub/repository/MatchParticipantRepository.java
 M sporthub-api/src/main/java/com/sporthub/repository/UserRepository.java
 M sporthub-api/src/main/java/com/sporthub/security/JwtAuthenticationFilter.java
 M sporthub-api/src/main/java/com/sporthub/service/AccessControlService.java
 M sporthub-api/src/main/java/com/sporthub/service/AuthService.java
 M sporthub-api/src/main/java/com/sporthub/service/MatchHistoryService.java
 M sporthub-api/src/main/java/com/sporthub/service/UserService.java
 M sporthub-api/src/test/java/com/sporthub/service/GoogleAuthIntegrationTest.java
 M sporthub-user/src/App.jsx
 M sporthub-user/src/admin/components/admin-shell.jsx
 M sporthub-user/src/admin/pages/users.jsx
 M sporthub-user/src/components/auth/AccessRoute.jsx
 M sporthub-user/src/components/auth/ProtectedRoute.jsx
 M sporthub-user/src/services/adminUserService.js
 M sporthub-user/src/services/authz.js
 M sporthub-user/src/services/loginSession.js
 M sporthub-user/src/services/matchHistoryService.js
 M sporthub-user/src/services/userService.js
 M sporthub-user/src/user/components/ModernAuthSlider.jsx
 M sporthub-user/src/user/components/user-layout.jsx
 M sporthub-user/src/user/pages/change-password.jsx
 M sporthub-user/src/user/pages/match-history.jsx
 M sporthub-user/src/user/pages/profile.jsx
?? docs/audits/hoang-integration-contracts.md
?? docs/audits/hoang-j2ee-final-audit.md
?? docs/database/migrations/20261110_hoang_rank_match.sql
?? sporthub-api/src/main/java/com/sporthub/controller/RankController.java
?? sporthub-api/src/main/java/com/sporthub/controller/StaffMatchController.java
?? sporthub-api/src/main/java/com/sporthub/dto/request/MatchCreationRequest.java
?? sporthub-api/src/main/java/com/sporthub/dto/request/MatchResultRequest.java
?? sporthub-api/src/main/java/com/sporthub/dto/request/MatchScheduleRequest.java
?? sporthub-api/src/main/java/com/sporthub/dto/response/MatchDto.java
?? sporthub-api/src/main/java/com/sporthub/dto/response/RankSummaryDto.java
?? sporthub-api/src/main/java/com/sporthub/entity/UserSportRank.java
?? sporthub-api/src/main/java/com/sporthub/repository/MatchRepository.java
?? sporthub-api/src/main/java/com/sporthub/repository/UserSportRankRepository.java
?? sporthub-api/src/main/java/com/sporthub/service/EloService.java
?? sporthub-api/src/main/java/com/sporthub/service/JdbcTournamentRosterGateway.java
?? sporthub-api/src/main/java/com/sporthub/service/MatchLifecycleService.java
?? sporthub-api/src/main/java/com/sporthub/service/MatchSchedulePolicy.java
?? sporthub-api/src/main/java/com/sporthub/service/RankService.java
?? sporthub-api/src/main/java/com/sporthub/service/TournamentRosterGateway.java
?? sporthub-api/src/test/java/com/sporthub/security/ModuleHttpSecurityTest.java
?? sporthub-api/src/test/java/com/sporthub/service/AccessControlServiceTest.java
?? sporthub-api/src/test/java/com/sporthub/service/EloServiceTest.java
?? sporthub-api/src/test/java/com/sporthub/service/JdbcTournamentRosterGatewayTest.java
?? sporthub-api/src/test/java/com/sporthub/service/MatchRankIntegrationTest.java
?? sporthub-user/src/admin/pages/matches.jsx
?? sporthub-user/src/admin/pages/matches.test.jsx
?? sporthub-user/src/services/authService.test.js
?? sporthub-user/src/services/authz.test.js
?? sporthub-user/src/services/matchService.js
?? sporthub-user/src/services/rankService.js
?? sporthub-user/src/user/components/ModernAuthSlider.test.jsx
?? sporthub-user/src/user/components/rank-panel.jsx
?? sporthub-user/src/user/components/rank-panel.test.jsx
?? sporthub-user/src/user/components/user-layout.test.jsx
?? sporthub-user/src/user/pages/account-links.jsx
?? sporthub-user/src/user/pages/ranks.jsx
```
