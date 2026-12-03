# Phân chia giao diện Giải đấu và Điều hành trận đấu

Đã triển khai trên bản D:\J2EE\SportHub-J2EE, ngày 02/12/2026.

- Giải đấu: quản lý thông tin, duyệt đội/đội hình, cấu hình thể thức và sinh nhánh. Tab kết quả chỉ đọc kết quả/bảng điểm đã lưu, không gắn form ghi kết quả.
- Quản lý trận đấu: thẻ trận có nút Điều hành trận đấu. Dialog dùng lại TournamentResultV2Panel và TournamentMatchLifecyclePanel cho chọn cơ sở/sân/giờ, bắt đầu, chọn cầu thủ thực tế, xác nhận tinh thần thể thao và ghi tỷ số.
- Nút Điều hành trên thẻ giải, trong chi tiết và sau khi sinh nhánh dẫn tới /admin/matches?tournamentId=<id>. Bộ lọc nhận tham số và gọi API đúng giải. Mở trận truyền ID và metadata của đúng thẻ, không phụ thuộc trang đầu danh sách.
- Bỏ đường startMatch/recordMatchResult legacy khỏi trang trận đấu; chỉ dùng luồng V2 với commandId, expectedVersion và đối chiếu lệnh chưa rõ kết quả. Dấu lệnh sessionStorage giữ nguyên khóa cũ để không mất khả năng đối chiếu sau chuyển trang.
- Dialog không được đóng khi đang gửi thao tác. Danh sách được tải lại khi đóng dialog.
- Không thay backend, bảng, migration, phân quyền hay guard Rank/Season/booking/lifecycle trong đợt chuyển giao diện này.

## Kiểm tra

99 test đạt ở 8 bộ: matches.test.jsx, tournaments.test.jsx, TournamentResultV2Panel.test.jsx, TournamentMatchLifecyclePanel.test.jsx, TournamentStartPanel.test.jsx, TournamentCompetitionSummary.test.jsx, tournamentResultV2Service.test.js, tournamentMatchLifecycleService.test.js.

Build frontend thành công với outDir ../sporthub-api/target/match-operations-preview. Còn cảnh báo bundle lớn hiện có. Chưa kiểm tra lại trực quan luồng đầy đủ trên trình duyệt và chưa ghi kết quả lên dữ liệu đang dùng trong đợt này.

## Demo

1. Admin → Giải đấu → duyệt đội và sinh nhánh như hiện tại.
2. Chọn Điều hành trên thẻ giải hoặc Điều hành trận đấu trong chi tiết; trang trận đấu tự lọc đúng giải.
3. Mở Điều hành trận đấu ở thẻ trận. Trận CREATED cần xếp lịch trước; SCHEDULED có bước bắt đầu; IN_PROGRESS mới chọn cầu thủ và ghi kết quả theo guard hiện có.
4. Về Giải đấu → Kết quả & bảng điểm → Cập nhật kết quả để xem dữ liệu đã lưu.

Các hạn chế sẵn có của API, quyền và điều kiện dữ liệu tiếp tục áp dụng; việc chuyển giao diện không tự mở khóa giải hoặc ép xếp lịch.
