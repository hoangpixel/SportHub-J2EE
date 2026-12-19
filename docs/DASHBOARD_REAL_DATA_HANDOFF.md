# Tổng quan dùng dữ liệu hệ thống — 03/12/2026

Trang /admin được thay dữ liệu mẫu bằng GET /api/operations/dashboard?range=7d|30d|quarter. Không thêm migration, không thay dữ liệu vận hành.

## Nguồn và cách tính

- Cơ sở/sân: bảng venues, courts, đúng phạm vi toàn hệ thống / owner_id / ContractScope.staffVenues.
- Lượt đặt hôm nay và trong kỳ: COUNT DISTINCT booking ID theo ngày booking_details, không đếm mỗi slot là một lượt. Lịch hôm nay gộp booking/sân/ngày, tối đa 30 dòng; chỉ nối các khung giờ liền nhau.
- Giá trị đã xác nhận: tổng unit_price * total_amount / subtotal của từng chi tiết thuộc phạm vi/ngày được chọn, chỉ booking CONFIRMED/PAID/COMPLETED. Không nhân booking total theo số slot; booking hủy/chờ thanh toán không cộng tiền. Đây là giá trị đặt sân sau giảm giá, chưa phải doanh thu đối soát hoặc tiền thực thu. Giá trị trung bình chia cho số booking đã xác nhận trong phạm vi/ngày.
- Biểu đồ theo ngày có các ngày không phát sinh trả 0. Thống kê môn/cơ sở lấy cùng phạm vi và khoảng ngày. Một booking nhiều môn/cơ sở có thể được tính một lần tại từng nhóm; tổng booking toàn kỳ vẫn DISTINCT.
- Giải đang/sắp diễn ra, đội APPROVED và trận IN_PROGRESS/SCHEDULED/CREATED lấy từ bảng thật, giữ ưu tiên trạng thái; không tạo tỷ số tạm, đội giả hoặc bảng xếp hạng giả.
- Hội thoại dùng API /staff/support/conversations, do SupportService giới hạn phạm vi sẵn có. Không giả số tin chưa đọc. Bản đồ dùng VenueDashboardMap và API cơ sở được quản lý hiện có.

## Quyền

Controller chỉ ADMIN/OWNER/STAFF. Service đọc lại tài khoản ACTIVE, role và permission trong DB. Owner/Staff cần quyền dashboard hoặc VIEW_VENUES. Chi tiết và số liệu booking cần VIEW_OWNER_BOOKINGS hoặc MANAGE_BOOKINGS, giải cần MANAGE_TOURNAMENTS, trận cần MANAGE_MATCHES; ADMIN được xem tất cả. Phần không được xem trả null/empty với cờ quyền false; giao diện hiện lý do thay vì số liệu giả.

## Kiểm tra

- OperationsDashboardServiceTest: SQL H2 thật, phân quyền và phạm vi, booking nhiều slot/cơ sở, giảm giá, không tính tiền canceled/pending, khoảng ngày, không gộp qua giờ trống.
- OperationsDashboardAuthorizationTest: method security chặn USER trước khi gọi service; các operator còn qua kiểm tra quyền DB trong service.
- dashboard.test.jsx: dữ liệu API, không fallback giả, khoảng thống kê, route booking/giải/trận, hộp thư thật, thiếu quyền, lỗi tải và dữ liệu trống.
- HTTP thật trên localhost:8080: admin01, owner01, staff01 trả 200 đúng phạm vi; user01 trả 403; ẩn danh 401. 7d/30d/quarter đều 200.
- Tại lúc kiểm tra 03/12/2026, Admin thấy 4 cơ sở, 22 sân, 4 booking hôm nay; kỳ 7 ngày có 5 booking và 360.000đ giá trị đã xác nhận. Các số thay đổi theo dữ liệu thực.
- Build frontend thành công; còn cảnh báo bundle lớn của dự án.
- Kiểm tra trình duyệt riêng bị chuyển về đăng nhập; chưa nghiệm thu trực quan desktop/mobile trong phiên đăng nhập của người dùng. Không tự khởi động/dừng backend của người dùng.

## File chính

OperationsDashboardService.java, OperationsDashboardController.java, dashboardService.js, admin/pages/dashboard.jsx và dashboard.css, dashboard/analytics-view.jsx, dashboard/revenue-chart.jsx.

## Hiệu chỉnh theo yêu cầu giữ nguyên giao diện

Khôi phục markup/class của bố cục Tổng quan ban đầu: league-hero, hero-match-grid, workspace-tabs, games-panel, standings-panel, gallery-strip, mini-stats. Analytics giữ các Card và dạng biểu đồ ComposedChart/PieChart/BarChart ban đầu, nhận dữ liệu thật từ API. Không dùng dashboard.css/rd-* của phương án thiết kế mới. Chỉ đổi nhãn khi cần phản ánh đúng số liệu (giá trị đặt sân, số khung giờ), không tự tạo tỷ lệ tăng trưởng/công suất hoặc tỷ số khi chưa có dữ liệu.
