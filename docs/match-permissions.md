# Quyền quản lý trận đấu và giải đấu

| Quyền | Chức năng |
| --- | --- |
| VIEW_MATCHES | Xem danh sách, lọc, ngày giờ, cặp đấu, tỉ số đã lưu; không mở form điều hành. |
| MANAGE_MATCHES | Xem đội hình, bắt đầu trận, xác nhận tinh thần thể thao và ghi kết quả. Bao gồm truy cập danh sách trận. |
| VIEW_TOURNAMENTS | Xem danh sách và chi tiết giải đấu. |
| MANAGE_TOURNAMENTS | Tạo/sửa/hủy giải, cập nhật ảnh, duyệt đội và sinh nhánh; cần thêm quyền điều hành trận để sử dụng đầy đủ trang trận đấu. |

Xếp sân dùng MANAGE_TOURNAMENTS theo guard hiện có. Ghi kết quả vẫn kiểm tra các quyền đã lưu, mùa, Rank, đội hình và vòng đời hiện có; giao diện không thay thế xác thực của backend.

Admin xem toàn bộ trận. Owner chỉ xem/điều hành trận gắn với cơ sở thuộc quyền quản lý. Staff chỉ thấy trận tại cơ sở được phân công hợp lệ theo cơ chế hợp đồng hiện có. Sân đã xếp quyết định phạm vi; trận chưa xếp sân dùng cơ sở tổ chức giải. Danh sách giải dùng trong bộ lọc được giới hạn theo cùng phạm vi trước khi phân trang. API đội hình và V2 kiểm tra lại phạm vi; xếp sân còn kiểm tra sân đích.

Cấp/thu hồi quyền tại **Quản trị → Phân quyền** theo vai trò. Sau thay đổi quyền, tài khoản cần đăng nhập lại nếu phiên hiện tại chưa cập nhật claims. Thay đổi này không tự cấp thêm quyền cho vai trò/tài khoản nào.
