# Tích hợp trang quản lý cơ sở

Trang `/admin/venues` và `/admin/venues/:id` dùng `axiosClient` chung để gọi backend tại `http://localhost:8080/api`. Chạy frontend tại `http://localhost:5173` để khớp cấu hình CORS hiện có. Token đăng nhập được gửi tự động qua header Authorization.

## API sử dụng

| Chức năng | API |
| --- | --- |
| Danh sách, tìm tên/địa chỉ, lọc trạng thái, phân trang | `GET /api/venues` |
| Chi tiết cơ sở | `GET /api/venues/{id}` |
| Danh sách sân của cơ sở, phân trang | `GET /api/courts?venueId={id}` |
| Tạo cơ sở | `POST /api/owner/venues` |
| Sửa cơ sở | `PUT /api/owner/venues/{id}` |
| Xóa cơ sở | `DELETE /api/owner/venues/{id}`, thành công trả `204` |
| Tải ảnh cơ sở | `POST /api/owner/venues/images`, multipart với trường `file` |

Danh sách đọc `content`, `totalElements`, `totalPages` từ response phân trang. Trạng thái lọc gửi dạng `ACTIVE`, `INACTIVE`, `PENDING`. Form gửi đúng các trường VenueRequest như `city`, `imageUrl`, `phone`, `openTime`, `closeTime`; không gửi `ownerId` hay `status`.

## Quyền và phạm vi

Form chọn tỉnh/thành, quận/huyện và phường/xã từ Provinces Open API v1, giữ cấu trúc địa chỉ ba cấp đang dùng trong dự án. Số nhà/tên đường vẫn nhập tay. Đổi tỉnh hoặc huyện sẽ xóa lựa chọn cấp dưới. Form gửi tên địa phương vào `city`, `district`, `ward`, không gửi mã địa phương. Dữ liệu đã lưu vẫn được giữ khi mở sửa; nếu không còn khớp danh mục thì được hiển thị với nhãn “đã lưu”. Lỗi API có nút tải lại, không dùng danh mục giả dự phòng trong form Venue.

- Tạo yêu cầu quyền `CREATE_VENUE`; backend tự lấy chủ sở hữu từ tài khoản đăng nhập.
- Sửa yêu cầu `UPDATE_OWN_VENUE` và cơ sở thuộc tài khoản đó. Backend vẫn kiểm tra quyền; ẩn nút trên giao diện không thay thế kiểm tra backend.
- Không tự cấp thêm quyền Admin hoặc cho phép sửa cơ sở của người khác.
- Xóa yêu cầu `DELETE_OWN_VENUE` và cơ sở thuộc tài khoản đó. Có hộp xác nhận ở danh sách/chi tiết. Backend chặn xóa nếu còn sân hoặc giải đấu, không cascade xóa dữ liệu liên quan. Ảnh Azure không bị xóa theo.
- Khởi động lại backend để seed quyền mới, rồi đăng nhập lại để cập nhật JWT. Admin được seed toàn bộ quyền. Với role Owner đã có cấu hình quyền, Admin cần cấp thêm `DELETE_OWN_VENUE` trong trang phân quyền; seeder không ghi đè cấu hình role hiện có.
- Chuyển chủ sở hữu và sửa trạng thái chưa có API trong module này.
- Trang chi tiết đọc sân thật; thêm/sửa sân, lịch và giá sân chưa được tích hợp trong thay đổi này. Các tab tiện ích/đánh giá hiển thị thông báo chưa có dữ liệu API, không ghép dữ liệu mẫu theo ID.

## Kiểm tra thủ công

Form không hiển thị kinh độ/vĩ độ; khi sửa vẫn giữ tọa độ cũ trong payload để tránh mất dữ liệu. Ảnh chọn từ máy có xem trước, hỗ trợ JPG/PNG/WEBP tối đa 5 MB. Backend dùng AzureBlobStorageService hiện có, yêu cầu Azure Storage được cấu hình hợp lệ. Chỉ upload khi bấm lưu; nếu upload thất bại thì không gửi lệnh lưu cơ sở. Khi không chọn ảnh mới, ảnh cũ được giữ nguyên. Endpoint upload không sửa cơ sở; quyền sở hữu vẫn được kiểm tra khi gọi PUT cơ sở. Ảnh đã upload nhưng không lưu được cơ sở có thể chưa được tham chiếu trong database.

1. Khởi động backend với cấu hình môi trường hợp lệ, rồi chạy frontend và đăng nhập tài khoản có quyền truy cập trang quản lý cơ sở.
2. Mở `/admin/venues`; kiểm tra trạng thái tải, danh sách rỗng, tìm kiếm, lọc trạng thái và phân trang khi đủ dữ liệu.
3. Với tài khoản có `CREATE_VENUE`, tạo cơ sở với tên và địa chỉ hợp lệ. Kiểm tra POST thành công, đóng form và danh sách tải lại; nếu đang có bộ lọc không khớp cơ sở mới, xóa bộ lọc để tìm cơ sở đó.
4. Mở chi tiết, tải lại trang để xác nhận dữ liệu được lưu ở backend.
5. Với chủ sở hữu có `UPDATE_OWN_VENUE`, sửa địa chỉ, giờ hoạt động hoặc mô tả; tải lại trang để kiểm tra dữ liệu đã lưu.
6. Kiểm tra giờ mở không trước giờ đóng bị chặn, lỗi backend giữ form mở và không báo thành công. Khi đang lưu, không gửi được yêu cầu trùng bằng nút lưu.
7. Với tài khoản không sở hữu cơ sở, kiểm tra không có nút sửa. Kiểm tra tài khoản không có quyền tạo không có nút thêm.
8. Mở một ID không tồn tại và ngắt backend để kiểm tra thông báo lỗi/nút thử lại; danh sách sân có xử lý lỗi riêng.

Kiểm tra bản dựng bằng `npm run build` trong thư mục `sporthub-user`. Kiểm tra bản dựng không thay thế kiểm thử thêm/sửa với MySQL và tài khoản thật.
