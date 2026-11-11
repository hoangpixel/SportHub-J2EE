# Rank Seasons — bàn giao Roster/Scheduling cho Đạt và Huy

11/11/2026 · `feat/rank-seasons` · **DRAFT / cần hai owner xác nhận**. Tài liệu để gửi nhóm; agent chưa gửi tin nhắn/PR và chưa triển khai module thay owner. Core Season/Match của Hoàng đã có; full application end-to-end còn BLOCKED.

## Đạt — approved tournament roster

**Đã xác minh:** `TournamentTeam` có `registrationStatus`; Match START/COMPLETE yêu cầu đúng `APPROVED`, hai team cùng Tournament/sport. `JdbcTournamentRosterGateway` chỉ đọc snapshot user IDs theo `tournament_team_id`, không tự duyệt đơn và không lọc member status. Approved ở cấp team chưa chứng minh snapshot đã hoàn chỉnh/bất biến.

**Thiếu:** Entity/Repository, migration và writer approval/freeze cho `tournament_team_members`. Table có trong DBML nhưng không có trong database testing hoặc source/remote branches đã kiểm tra.

| Contract cần bàn giao | Yêu cầu tích hợp |
|---|---|
| Read interface hiện có | `TournamentRosterGateway.rosterUserIds(Long tournamentTeamId): List<Long>`; trả user IDs của snapshot đúng giải, không thay bằng current `team_members` |
| Columns gateway đọc | `tournament_team_id`, `user_id`, NOT NULL; UNIQUE cặp; index bắt đầu bằng `tournament_team_id`, index user; FK đến `tournament_teams.id`, `users.id` |
| Phần DBML đã mô tả | PK `id`, `rating_points_snapshot`, `rank_tier_snapshot`, `registered_at`; snapshot eligibility lúc đăng ký không dùng làm điểm mở mùa hoặc replay Elo |
| SQL types | Parent JPA/MySQL hiện là **signed BIGINT**, không copy logical INT từ DBML cũ để tạo FK. Owner cần migration có preflight type/engine/orphans/FK/index, data preservation và recovery |
| Approved semantics | Chốt thời điểm snapshot hoàn tất (submit/approve/registration close), atomicity với APPROVED, quy tắc duplicate/withdraw/revoke, và quyền sửa. Đề nghị freeze snapshot trước Match START; không âm thầm đổi roster của trận đã bắt đầu |
| Actual players | Request là subset snapshot của mỗi phía, unique, hai phía disjoint, đúng min/max hiện tại. Receipt ghi **người thực sự chơi**, không toàn bộ roster/substitutes; không đổi giới hạn người chơi/Elo/history unranked |

Nếu registration cần gọi `RankService.getOrCreateRank`, transaction phải READ_COMMITTED và **Sport → Season → User/Rank**, trước khi lấy lock gây đảo thứ tự trên Registration/Team/User. Không gọi Rank writer sau khi đã cầm User/Rank rồi mới xin Sport. Chốt với Huy/Hoàng thứ tự lock cho Tournament/Team/roster; writer cần phối hợp với Sport mutex hoặc freeze protocol tương đương được review. Gateway hiện đọc không khóa roster, nên chỉ thêm table không đủ chứng minh race với revoke/edit.

Owner cần bàn giao commit/ref, migration + rollback/recovery instructions, Entity/repositories/writer, approved/freeze contract và tests: pending/rejected bị chặn, outside snapshot bị chặn, live team membership thay đổi không đổi snapshot, duplicate/missing user/FKs, approval vs START/COMPLETE concurrency. Khi đã tích hợp thật mới bỏ roster test double trong acceptance flow.

## Huy — Match scheduling/occupancy

**Đã có:** `CourtScheduleService` quản lý giờ mở cửa theo ngày; không kiểm tra reservation occupancy. `MatchSchedulePolicy.validateAndLock(Match, MatchScheduleRequest)` chỉ là interface, chưa có bean. Chưa có Booking writer/overlap repository tích hợp trong các refs đã kiểm tra; tables `bookings`/`booking_details` cũng chưa có ở testing.

**Call-site hiện tại:** `MatchLifecycleService.schedule()` giữ Match WRITE trước khi gọi policy, validate range/sport, rồi mới set court/start/end/SCHEDULED. Thiếu policy thì Conflict và không đổi schedule. START không tự đặt sân hay gọi lại occupancy policy; nó tin lịch đã được xác nhận và kiểm tra cấu trúc/sport trước admission.

Owner cần bàn giao:

1. Bean policy thật, service/repository và schema Booking/occupancy tương ứng; cùng transaction, giữ khóa đến commit, rollback lỗi. Khóa **cùng Court row** với mọi Booking/match scheduler và mọi writer thay occupancy; read `exists` không khóa không đủ tránh double booking.
2. Quy tắc court/venue active, giờ mở cửa, Tournament dates, duration/break, time zone và overlap `[start,end)`/adjacent slots, trạng thái booking giữ/chặn sân, reschedule/cancel giải phóng sân. Đây là checklist contract cần chốt, không giả định đã implement từ DBML.
3. Lock protocol thống nhất trước integration. START/COMPLETE hiện: **Sport → Season → Tournament READ → Match → forward target → User/Rank**, users tăng dần. **Không thêm Sport/Season lock bên trong policy khi schedule đã giữ Match**: có thể tạo vòng START giữ Sport chờ Match / scheduler giữ Match chờ Sport. Nếu policy cần Sport/Season, Hoàng phải cùng Huy đưa lock đó lên call-site *trước Match*; không sửa độc lập một nửa protocol. Court/Booking/owner schedule updates cần review cùng thứ tự, nhiều courts/sports lấy ID tăng dần.
4. `CourtScheduleService.updateSchedules()` hiện đọc Court thông thường rồi replace hours, chưa chia sẻ Court lock occupancy. Chốt ảnh hưởng sửa giờ/sport/court sau khi có reservation với module owner, không coi giờ mở cửa service là MatchSchedulePolicy đã sẵn sàng.
5. Scheduling không bind Season. Admission chỉ tại START: ACTIVE đúng sport và còn hạn; CLOSING/CLOSED không nhận START ranked mới; COMPLETE vẫn cho trận đã bind hợp lệ trong CLOSING. Thời gian schedule/START legacy hiện không được tự chuyển timezone; chốt UTC/storage/display với nhóm trước khi nối Booking.

## Policy chưa bind — cần chủ dự án/Huy chốt

Guard hiện chặn activation/finalize khi còn **bất kỳ ranked Match unbound** của sport, kể cả CREATED/SCHEDULED/CANCELLED; không chỉ IN_PROGRESS. Không tự xóa, backfill hoặc chuyển binding.

Đề xuất để nhóm duyệt: inventory riêng legacy đã bắt đầu và trận chưa START; legacy xử lý bằng cutover riêng. Trận chưa START chỉ hủy hoặc reschedule bằng workflow của owner có audit, không backdate hoặc gán mùa. Muốn bỏ qua CANCELLED unbound hay cho trận chưa START chờ mùa sau phải sửa guard có chủ đích và test race cùng Sport lock, không chỉ đổi status/SQL. Đề xuất này **chưa được duyệt/triển khai**. Với dữ liệu mới hoàn toàn, activate Season trước khi tạo Match tránh blocker bootstrap, nhưng không giải quyết chính sách các bracket đã tồn tại.

## Acceptance chung sau bàn giao

Trên testing đã backup/restore và writer-isolation verified, dùng synthetic IDs sở hữu rõ:

1. Registration thật → approve/freeze roster thật → tạo Match qua bracket contract.
2. Schedule bằng policy thật; thử race schedule/schedule, schedule/Booking và rollback, không double booking.
3. START bind Season; thử START/CLOSING, reschedule/START và edit/revoke roster theo freeze contract.
4. COMPLETE dùng **JDBC roster thật**, production provenance và receipt; Elo K=32/History đúng; COMPLETE/FINALIZE race.
5. Snapshot trước reset `floor(rating*0.50)`, finalize retry không reset lần hai; hai sport độc lập; cleanup đúng IDs và digest nền không đổi.

Không dùng table tối giản hoặc test double để công bố luồng này DONE. H2/JDBC query contract và core integration tests hiện có chỉ là bằng chứng riêng. Regression Auth/Support/Rank/Match, fresh Maven verify và official DBML validation vẫn phải chạy; chưa mở Admin/Season API/reset production.
