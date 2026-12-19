# Bản đồ Mapbox

J2EE sử dụng Mapbox GL JS, style `mapbox/streets-v12` và Mapbox Geocoding v6 như dự án .NET.

- Bản đồ trang chủ, danh sách cơ sở và dashboard: tìm cơ sở, gom cụm ghim, phóng to cụm, mở thông tin cơ sở và xem toàn cảnh.
- Form cơ sở: bấm bản đồ hoặc kéo ghim để chọn vị trí; tìm vị trí theo địa chỉ qua API Spring Boot.
- API tìm địa chỉ giới hạn Việt Nam (`country=vn`), ngôn ngữ tiếng Việt (`language=vi`).
- Dữ liệu J2EE vẫn dùng `status=ACTIVE`; quyền truy cập dữ liệu Owner/Staff giữ theo các API hiện hành.
- Tọa độ lưu theo `latitude`/`longitude`; chỉ chuyển sang thứ tự `[longitude, latitude]` khi gọi Mapbox.

## Cấu hình local

Trong `sporthub-user/.env.local` đặt `VITE_MAPBOX_ACCESS_TOKEN` bằng public token Mapbox (`pk.*`).

Trong `sporthub-api/.env` đặt `MAPBOX_ACCESS_TOKEN` bằng token dùng cho Geocoding. Endpoint mặc định là `https://api.mapbox.com`, có thể cấu hình qua `VENUE_GEOCODING_BASE_URL`.

Khởi động lại frontend và backend sau khi đổi cấu hình. Không đặt secret token (`sk.*`) vào biến frontend; không commit token vào source. Các file `.env.example` chỉ chứa tên biến.

Thiếu token hoặc Mapbox không phản hồi sẽ thông báo lỗi, giữ nguyên tọa độ đã lưu và cho phép tiếp tục xem danh sách cơ sở.
