# Điều chỉnh tiến độ giải

Triển khai trên bản D:, trong Quản trị → Giải đấu → Xem chi tiết → Điều chỉnh tiến độ giải.

- Gia hạn: chỉ ONGOING, không có trận IN_PROGRESS, ngày kết thúc mới sau ngày cũ và không trước hôm nay tại Việt Nam. Giữ nguyên binding Season, ngày bắt đầu, đăng ký và nhánh. Season phải ACTIVE, còn thời gian và bao phủ ngày mới; thời gian từng trận vẫn qua guard hiện hành.
- Dừng: chỉ ONGOING, không có trận IN_PROGRESS hoặc trạng thái chưa được hỗ trợ. Đổi giải sang CANCELLED. Các trận CREATED/SCHEDULED được API danh sách/chi tiết chiếu thành CANCELLED theo trạng thái giải. Không ghi đè trạng thái vật lý hoặc chuỗi receipt Match V2; không tạo tỷ số, người thắng hoặc Rank. Các trận COMPLETED vẫn giữ nguyên kết quả.
- Các khung giờ chưa đấu thuộc giải CANCELLED không tiếp tục chiếm sân trong kiểm tra lịch trận. Không thay đổi booking hoặc thanh toán.
- API GET /api/admin/tournaments/{id}/operations và POST .../operations/extend|stop. Tái sử dụng quyền ADMIN/MANAGE_TOURNAMENTS, xác minh schema và khóa Sport → Season → actor → tournament. Command UUID và revision chống lệnh lặp/xung đột. Form yêu cầu lý do và xác nhận; lỗi không rõ kết quả lưu marker, chỉ đọc lại để đối chiếu.
- V18__tournament_operations.sql thêm một bảng lịch sử bất biến (lý do, người thực hiện, thời điểm UTC, ngày cũ/mới). Dùng cùng lịch sử Flyway, không sửa V1–V17. Chế độ DB_AUTO_MIGRATE_V15 hiện nâng đích lên 19 (V18 cho điều hành giải, V19 cho khách Open Play).

## Vận hành

Khởi động lại backend bằng quy trình hiện có để áp dụng V18; không chạy SQL thủ công hoặc sửa checksum. Mã đã được build; chưa thay đổi trạng thái/ngày của giải hiện tại và không tự khởi động lại backend của người dùng.

Nếu Season của giải mẫu đã hết thời gian, gia hạn bị chặn đúng nghiệp vụ. Có thể dừng giải cũ, giữ kết quả đã ghi và dùng một giải mới trong Season hợp lệ để tiếp tục demo.

## Kiểm thử

Backend: TournamentOperationsServiceTest dùng SQL H2 thật và mock JPA, kiểm tra quyền, lý do, ngày, binding Season, quá hạn, trận đang đấu, trạng thái cuối, version, retry và bảo toàn dữ liệu. TournamentOperationsMigrationTest kiểm tra source V18, checksum và tiền nhiệm V17. Các kiểm thử lifecycle/ledger hiện có tiếp tục được chạy.
Frontend: TournamentOperationsPanel.test.jsx kiểm tra xác nhận, payload, quyền, khóa khi có trận đang đấu, 409 và unknown outcome; chạy kèm các test điều hành trận. Build Vite thành công.

Chưa xác minh thao tác đồng thời bằng nhiều kết nối MySQL hoặc kiểm tra trực quan trên trình duyệt đang chạy. Bộ TournamentDetailUX.test.jsx hiện có kỳ vọng hiển thị ID đội/cầu thủ cũ, không khớp giao diện hiển thị tên đã có trước thay đổi này.
