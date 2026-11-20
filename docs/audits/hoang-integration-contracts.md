# Hợp đồng tích hợp Rank và Match

Ngày 10/11/2026. Ownership theo `docs/phân công lại J2EE.docx`; nghiệp vụ theo `docs/luồng hoạt  động.docx`.

Bổ sung vòng review 2: [hoang-j2ee-review-round-2.md](hoang-j2ee-review-round-2.md). Các quy tắc Elo, history unranked và giới hạn actual players giữ nguyên.

## Rank cho Huy và Đạt

`RankService.getRank(userId, sportId)` trả `RankSummaryDto`, không ghi khi chưa có rank (0/IRON).
`getOrCreateRank(userId, sportId)` tạo row để Đạt snapshot khi đăng ký, trong transaction của caller. Với nhiều user, gọi theo userId tăng dần để tránh deadlock. Không dùng snapshot đăng ký để tính Elo.
Không có API ghi điểm thủ công. Leaderboard chỉ chứa rank đã tồn tại, sắp rating giảm dần, userId tăng dần để xử lý đồng điểm; page 0-based, size tối đa 100.

Leaderboard hiện **yêu cầu đăng nhập**, không yêu cầu role Staff hoặc permission quản trị. Hai DOCX gốc không quy định Guest được xem leaderboard; từ “công khai” trong tài liệu luồng nói về Open Play. Giữ nguyên chính sách API và `/ranks`, không suy diễn thành quyền Guest. `/api/ranks/me` và History luôn lấy principal, không nhận userId để chọn người khác.

`lockOrCreate` dùng locking read trên rank và refresh entity sau khi khóa parent user; không dùng consistent read cũ để tính Elo dưới MySQL REPEATABLE READ. Các writer phải qua contract này, khóa user ID tăng dần và tham gia transaction ghi của caller. Entity rank trả từ `lockOrCreate` là chi tiết nội bộ của luồng result, không phải quyền sửa điểm thủ công. Registration cần validate user active/sport/eligibility và ghi snapshot trong cùng transaction; DTO rank không thay thế các kiểm tra đó.

## Tạo trận cho Huy

`MatchLifecycleService.create(MatchCreationRequest)` yêu cầu `MANAGE_TOURNAMENTS`. Request: tournamentId, roundId, matchNumber dương, team1TournamentTeamId/team2TournamentTeamId nullable, nextMatchId/nextMatchSlot nullable đồng thời. Team phải APPROVED và thuộc giải. Service không sinh round, chọn seed hay ghép cặp.

Huy tạo vòng/trận cuối trước, rồi các trận vòng trước trỏ tới nextMatch đã có. Relation phải sang roundNumber lớn hơn trong cùng tournament. Slot là TEAM1 hoặc TEAM2. Trận mới CREATED. Gọi toàn bộ kế hoạch bracket trong một transaction ngoài để rollback nếu có lỗi; unique(round_id,match_number) chặn sinh trùng. Huy còn phải bảo đảm mỗi target slot chỉ có một feeder và bracket đầy đủ; result từ chối slot đã có đội.

`MatchDto` bổ sung hai field đọc `matchNumber` và `courtId` (nullable khi chưa xếp sân); giữ các field trước đó. Huy dùng `(roundId,matchNumber)` để đặt trận vào bracket, không suy vị trí từ match ID. Không xem mọi trận có nextMatch=null là một bracket hợp lệ: Huy phải bảo đảm topology/final đúng trước khi cho thi đấu và đóng băng bracket/config sport/ranked khi đã bắt đầu. Kết quả final là winner của Match cuối; việc đổi Tournament status/champion thuộc module Huy, chưa có callback triển khai.

## Xếp lịch cho Huy và Đạt

`schedule(matchId, MatchScheduleRequest(courtId,startAt,endAt))` yêu cầu `MANAGE_TOURNAMENTS`. Chỉ CREATED/SCHEDULED; court phải cùng sport. **Hiện BLOCKED:** chưa có bean `MatchSchedulePolicy` của module scheduling.

Huy triển khai `MatchSchedulePolicy.validateAndLock(match, schedule)` trong transaction caller. Policy phải tính/kiểm tra duration từ round → tournament → sport, court active, tournament dates, court opening schedule, break, overlap booking còn hiệu lực và match khác. Đạt và Huy phải cùng khóa row court trước khi kiểm tra và ghi occupancy, dùng `newStart < existingEnd AND newEnd > existingStart`. Policy giữ lock đến commit; có thể throw conflict. Không chỉ trả boolean sau một transaction độc lập. Service từ chối 409 nếu thiếu policy, không bỏ qua kiểm tra.

**Dependency bổ sung còn BLOCKED:** lifecycle hiện khóa source Match trước khi gọi policy. Huy/Đạt/Hoàng phải chốt một thứ tự khóa chung cho Match/Court/Booking trước khi nối policy; không ghép tùy ý writer Match→Court với writer Court→Match. Dưới REPEATABLE READ, khóa court rồi SELECT occupancy bằng snapshot cũ vẫn có thể đọc thiếu dữ liệu; cần current read và thứ tự khóa tương thích. Deadlock/timeout phải rollback toàn transaction, trả 409 và retry từ đầu nếu caller chọn retry. Không retry riêng bước cộng rank hoặc ghi history.

Chưa có service đọc occupancy theo `courtId,startAt,endAt,excludedMatchId` dành cho Booking. Contract dự kiến trả toàn bộ khoảng bận gồm `matchId,courtId,scheduledStartAt,scheduledEndAt,status`, không phân trang; trạng thái nào giữ sân do Huy/Đạt chốt. `list(tournamentId,page,size)` phục vụ hiển thị, **không đủ để kiểm tra conflict** vì chỉ một page có thể bỏ sót trận. Không cho Huy/Đạt ghi trực tiếp MatchRepository; query occupancy cần được phối hợp với owner Match và kiểm thử cùng booking writer.

## Roster cho Đạt

`TournamentRosterGateway.rosterUserIds(tournamentTeamId)` là read-only. Adapter JDBC đọc bảng `tournament_team_members` theo DBML; không tạo/sửa Entity, đăng ký, Team hay roster của Đạt. Bảng chưa có/không đọc được → 409, rollback kết quả. Không fallback về team_members. Đạt cần cung cấp bảng và dữ liệu roster snapshot đã APPROVED/đóng băng. Có thể thay adapter bằng bean gateway của module Đạt (loại adapter mặc định khỏi scan nếu làm vậy).

Request nhập kết quả bắt buộc hai danh sách actual player IDs; không mặc định lấy toàn roster. Chặn trùng trong đội, trùng giữa đội, ngoài roster và số người ngoài min/max của giải. Min/max hiện là giới hạn duy nhất có trong Tournament; cần thống nhất field riêng nếu số người trên sân khác roster đăng ký có dự bị.

## REST và frontend

| API | Quyền | Hợp đồng |
| --- | --- | --- |
| GET /api/ranks/me?sportId= | Đăng nhập | Rank của principal |
| GET /api/ranks/leaderboard?sportId=&page=&size= | Đăng nhập | Page RankSummaryDto |
| GET /api/staff/matches?tournamentId=&page=&size= | VIEW_MATCHES hoặc MANAGE_MATCHES | Page MatchDto, tournamentId tùy chọn |
| GET /api/staff/matches/roster/{tournamentTeamId} | MANAGE_MATCHES | Danh sách user ID roster |
| PUT /api/staff/matches/{id}/start | MANAGE_MATCHES | SCHEDULED + đủ lịch/court + hai team APPROVED → IN_PROGRESS |
| PUT /api/staff/matches/{id}/result | MANAGE_MATCHES | team1Score, team2Score, team1PlayerIds, team2PlayerIds → COMPLETED |
| GET /api/users/me/match-history | Đăng nhập | page,size; thêm sportId,result tùy chọn |
| GET /api/admin/users | VIEW_USERS | keyword,page,size; thêm status,role,sortBy,direction tùy chọn |

401: chưa xác thực/token lỗi; 403: thiếu permission; 400: request sai; 404: không tồn tại; 409: state/duplicate/dependency/concurrency. API cũ giữ route và field trả về. Sort user chỉ id/username/email/status; direction asc/desc.

Frontend `/admin/matches` gọi API thật, chọn actual players rõ ràng, không chạy timer chấm điểm. `/profile` có RankPanel, `/ranks` có leaderboard; `/match-history` có lọc kết quả. Khi confirm thành công, UI tải lại Match list và phát `match-result-updated`; Rank/History tải lại khi vào trang. Huy cần subscribe event/tải API thật trong Bracket của mình: trang Bracket hiện vẫn mock, chưa thể kết luận đồng bộ toàn luồng.

## Transaction và quyết định nghiệp vụ

Complete khóa source Match, kiểm tra state, score không âm/không hòa, roster, khóa và refresh target Match theo hướng round tăng. Sau đó khóa users theo ID tăng dần, lấy current rank, Elo K=32 theo trung bình đội, lưu rank + history + audit + marker trong cùng transaction. Lỗi bất kỳ rollback tất cả. Lặp hoặc concurrent confirm chỉ một lần thành công.

Không gọi complete sau khi đã khóa user/rank/court trong một transaction bên ngoài theo thứ tự ngược. `MatchHistoryService.recordParticipant` là helper nội bộ, phải tham gia transaction complete; module khác không tự ghi history hay rating. Username người ghi kết quả phải lấy từ principal của request như StaffMatchController đang làm, không lấy từ body. Những phép đọc dùng cho DTO/eligibility không tự khóa thay cho writer. Roster APPROVED không được thay đổi trong lúc result đang xử lý; nếu mở lại roster cần workflow/locking do Đạt phối hợp.

Điểm được chặn sàn 0 để phù hợp tier bắt đầu 0/IRON và ngưỡng rank tối thiểu trong tài liệu; history ghi delta thực sau chặn sàn (không giả -16 khi 0→0). Tài liệu chưa nêu trực tiếp chính sách số âm: nhóm cần xác nhận quyết định này trước demo.

Theo mục 5.1 bước 6 của tài liệu luồng: tournament không ranked vẫn ghi score/winner/audit và advance, **không tạo match_participants/không đổi rank**. Đây là giới hạn hiển thị history đã chọn theo tài liệu nghiệp vụ; nếu nhóm muốn history cả unranked, cần thống nhất thay đổi contract trước.

## Schema trước khi triển khai

Entity Match và native History query dùng cột DBML `tournament_team1_id`, `tournament_team2_id`, `result_recorded_by`, `result_recorded_at`; Java properties/MatchDto vẫn `team1TournamentTeamId`/`resultEnteredBy`.
Migration `docs/database/migrations/20261110_hoang_rank_match.sql` đổi tên cột legacy bảo toàn dữ liệu và thêm bảng ranks nếu chưa có. Vòng 2 đã thử trên MySQL 8.0.46 riêng với fixture và schema sinh từ Entity hiện tại; chưa chạy trên bản sao dữ liệu triển khai thật. Script preflight tất cả cặp cột, engine/ID/FK/index và bảng rank hiện hữu trước table DDL, rename bằng một ALTER InnoDB và tạo rank bằng ENGINE=InnoDB rõ ràng. Không sửa/xóa dữ liệu trùng để ép migration thành công. Không dựa vào `ddl-auto=update` để đổi tên: nó có thể thêm cột rỗng rồi bỏ dữ liệu cột cũ. Backup, dừng writers, chạy trên bản sao, xác minh FK/index/data, rồi mới bật app. Nếu cả hai bộ cột tồn tại, script dừng để đối soát thay vì tự gộp dữ liệu. Toàn script vẫn không transactional; lỗi DDL/runtime có thể cần kiểm tra và chạy lại. Nullability/default/check của rank cũ được giữ nguyên khi schema phù hợp mapping; không tự backfill lịch sử hay ép constraint mới lên dữ liệu cũ.
