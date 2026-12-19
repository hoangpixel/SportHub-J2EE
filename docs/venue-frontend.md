# Tích hợp trang quản lý cơ sở

Trang `/admin/venues` và `/admin/venues/:id` dùng `axiosClient` chung để gọi backend tại `http://localhost:8080/api`. Chạy frontend tại `http://localhost:5173` để khớp cấu hình CORS hiện có. Token đăng nhập được gửi tự động qua header Authorization.

Backend dùng `dotenv-java` 3.0.0 và nạp `.env` trước khi khởi động Spring, đồng bộ với `origin/feat/auth-user-sport`. Chạy `mvn spring-boot:run` trong thư mục `sporthub-api` để đọc `sporthub-api/.env`; khi chạy từ IDE, đặt working directory vào thư mục này. Biến môi trường hoặc Java system property đã có không bị `.env` ghi đè. File thiếu hoặc dòng sai định dạng được bỏ qua; các cấu hình bắt buộc vẫn cần có giá trị hợp lệ. Không commit `.env` hoặc sao chép mật khẩu/database riêng từ nhánh khác.

## Giao diện Venue / Court / Schedule

Khung thiết lập nhanh bảng giá được bố trí theo ca trong ngày, có chọn độ dài ô, giá thường, giá cao điểm, ngày áp dụng và nút “Áp dụng bảng giá”. Ngay bên dưới có giờ bắt đầu/kết thúc cao điểm. Hai trường `peakStartTime`/`peakEndTime` lưu trong `courts.peak_start_time`/`courts.peak_end_time` khi tạo/sửa sân hoặc áp dụng bảng giá thành công; tạo mới mặc định 17:00–21:00, bản ghi cũ chưa có giờ dùng mặc định ở FE. Giờ bắt đầu phải trước giờ kết thúc, chưa hỗ trợ cao điểm qua đêm.

Bảng danh sách sân hiển thị giá cơ bản/giờ, cao điểm/giờ và khoảng giờ cao điểm; tab bảng giá vẫn hiển thị giá thấp/cao theo khung thực tế. Lịch sân dùng màu xanh cho ô có lịch/giá, dấu cộng cho ô chưa có; màu cam theo cấu hình giờ cao điểm từng sân, tiêu đề cam nếu có ít nhất một sân cao điểm. Đây không phải trạng thái Booking hay tỷ lệ lấp sân. Đổi giờ cao điểm của sân không tự sửa các bảng giá đã lưu của nhóm ngày khác.

Hộp thoại lịch tải giờ cơ sở và giữ nguyên lịch sân đã lưu; ngày chưa có lịch lấy giờ mặc định từ cơ sở. Trước khi lưu, FE kiểm tra giờ và hiển thị giới hạn cơ sở. Sinh giá bị chặn nếu lịch chưa lưu, không có ngày hoạt động phù hợp hoặc thời lượng không đủ; lỗi nghiệp vụ lịch/giá dùng tiếng Việt.

Form sinh giá tự lấy `pricePerHour` và `peakPricePerHour`, quy đổi thành giá toàn khung theo `giá/giờ × thời lượng/60` (làm tròn 2 chữ số thập phân). Thời lượng ban đầu theo môn, mặc định 60 phút nếu môn chưa cấu hình. Đổi thời lượng tự quy đổi lại khi chưa sửa giá tay; nút “Lấy lại giá từ sân” khôi phục giá gợi ý. API sinh giá vẫn nhận giá toàn khung, không đổi cơ chế J2EE hay tự thay thế giá trước khi xác nhận.

Với database cũ còn cột `court_schedules.available NOT NULL`, entity vẫn ghi cột này và đồng bộ theo `is_active` khi thêm/sửa lịch để tránh lỗi thiếu giá trị mặc định. Dữ liệu cũ có `is_active = NULL` được đọc theo `available`; không xóa cột hoặc dữ liệu cũ. API vẫn sử dụng trường `isActive`.

Form tạo/sửa sân có hai trường bắt buộc `pricePerHour` (Giá giờ thường) và `peakPricePerHour` (Giá giờ cao điểm), đơn vị VNĐ/giờ, cho phép 0 và tối đa 10 chữ số nguyên, 2 chữ số thập phân. API tạo/sửa lưu vào `courts.price_per_hour` và `courts.peak_price_per_hour`, API chi tiết/danh sách quản trị trả lại để điền form sửa. Hibernate `ddl-auto=update` bổ sung cột giá cao điểm khi khởi động BE; sân cũ chưa có giá cao điểm sẽ để trống ô này và cần nhập khi lưu sửa. Hai mức giá lưu theo sân, không tự tạo hoặc thay thế bảng giá theo khung giờ trong `court_prices`.

- Các route `/admin/venues`, `/admin/venues/:id` và `/admin/schedule` dùng giao diện quản trị xanh lá, sidebar 240px, thẻ ảnh cơ sở và hộp thoại bo góc theo bản .NET. CSS được giới hạn trong module, không thay đổi các trang quản trị khác.
- Chi tiết cơ sở có ảnh lớn, thông tin liên hệ, tab danh sách sân và bảng giá. Nút lịch trên từng sân mở hộp thoại cấu hình lịch tuần, sinh giá và sửa bảng giá; đóng hộp thoại sẽ tải lại dữ liệu.
- Trang lịch chọn cơ sở và ngày, có nút ngày trước/sau, hôm nay, hiện tại và mức rộng cột 80/100/130. Bảng cuộn ngang hiển thị lịch cơ sở và giá, không phải trạng thái đặt sân; giá hiển thị là giá của toàn bộ khung giờ trong tooltip. Quản lý khung giờ dùng chung nằm trong hộp thoại riêng.
- Giá thấp nhất/cao nhất lấy từ bảng giá có hiệu lực; không giả định đó là giá thường/cao điểm. Không tạo số liệu đánh giá, tiện ích hoặc lượt đặt sân giả khi API chưa cung cấp.
- Form hỗ trợ URL ảnh hoặc tải ảnh và cắt ảnh; nội dung cuộn riêng, nút lưu giữ ở cuối hộp thoại. Chủ sở hữu chỉ đọc theo tài khoản hiện tại; thay đổi trạng thái dùng điều khiển riêng ở trang chi tiết, không bổ sung trường ngoài hợp đồng API vào payload tạo/sửa.
- Trên mobile, thẻ cơ sở xếp một cột, biểu mẫu giới hạn theo màn hình và bảng sân/lịch cuộn trong vùng riêng.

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
- Đổi trạng thái cơ sở bằng `PUT /api/owner/venues/{id}/status` với `{status: "ACTIVE" | "INACTIVE"}`, yêu cầu `UPDATE_OWN_VENUE` và đúng chủ sở hữu. Chuyển chủ sở hữu không thuộc phạm vi này.
- Trang chi tiết quản trị đọc sân thật và hỗ trợ thêm/sửa/xóa sân. Lịch và giá được cấu hình tại `/admin/schedule`. Các tab tiện ích/đánh giá chưa có API không được ghép dữ liệu mẫu theo ID.

## Venue Court Schedule đối chiếu bản NET

Đối chiếu các controller Venues, Courts, TimeSlots và dịch vụ CourtPricing của `D:\NET\SportHub`. Giữ REST API, DTO, phân trang Spring Data JPA và quyền sở hữu của dự án J2EE; không sao chép database hoặc cấu hình môi trường từ bản NET.

- `/venues`: hai chế độ cơ sở và sân; dữ liệu thật, tìm tên/địa chỉ, lọc tỉnh/huyện/xã và môn thể thao, phân trang. Chế độ sân thêm loại sân, sức chứa tối thiểu, ngày/giờ, khoảng giá và sắp xếp giá. Không hiển thị rating hoặc giá giả.
- `/venues/:id`: thông tin cơ sở và danh sách sân thật, có phân trang và liên kết xem lịch/giá.
- `/court-booking/:courtId`: đọc Court, Venue và giá theo ngày từ API; không tự chọn sân mẫu khi ID không tồn tại.
- `/admin/schedule`: chọn sân thuộc tài khoản có `MANAGE_OWN_COURTS`; cấu hình lịch tuần, thêm/xóa các dòng giá và ngày hiệu lực. Người chỉ có quyền xem đọc lịch cơ sở nhưng không có form ghi dữ liệu. Danh sách sân có phân trang.
- Ngày trong J2EE luôn là `1 = Thứ hai` đến `7 = Chủ nhật`. Không dùng `0 = Chủ nhật` như một số DTO của bản NET.
- Lưu lịch và lưu giá là hai thao tác riêng, mỗi thao tác thay thế toàn bộ danh sách tương ứng trong transaction. Checkbox lịch mặc định tắt cho ngày chưa cấu hình. Không tự kích hoạt lịch hoặc sinh giá giả.
- Backend chặn ngày tuần trùng, giờ đảo ngược, giờ sân vượt giờ cơ sở, giá âm, khoảng hiệu lực đảo ngược, khung giờ ngừng hoạt động và các giá cùng thứ/khung giờ có ngày hiệu lực chồng lấn. Các khoảng ngày bao gồm cả hai đầu mút; giá chung và giá riêng theo thứ được phép cùng tồn tại.
- Chỉ chủ sở hữu có quyền mới ghi được cấu hình; không mở rộng quyền Admin sang cơ sở người khác. Xóa sân xóa lịch/giá của sân trong cùng transaction; nếu còn FK nghiệp vụ như trận đấu thì trả conflict và rollback, không cascade xóa trận đấu.
- Form sân gửi ảnh bằng `imageUrl`, giữ ảnh cũ khi không chọn ảnh mới. Azure Storage vẫn phải được cấu hình như trước.

### Hợp đồng lịch và giá

| API | Payload hoặc query |
| --- | --- |
| `GET /api/venues` | `keyword`, `city`, `district`, `ward`, `sportId`, `status`, `page`, `size`, `sortBy`, `direction` |
| `GET /api/courts/{id}/schedule` | Danh sách lịch tuần |
| `GET /api/courts/{id}/prices` | Danh sách giá và ngày hiệu lực |
| `GET /api/time-slots` | Khung giờ ACTIVE, sắp xếp theo giờ bắt đầu |
| `GET /api/courts/{id}/availability?date=2026-11-16` | Ngày ISO, tự suy ra thứ; tham số `dayOfWeek` cũ vẫn được hỗ trợ |
| `PUT /api/owner/courts/{id}/schedule` | Mảng `{dayOfWeek, openTime, closeTime, isActive}` |
| `PUT /api/owner/courts/{id}/prices` | Mảng `{timeSlotId, dayOfWeek, price, effectiveFrom, effectiveTo}`; thứ/ngày hiệu lực có thể null |

Query `date` lọc giá ACTIVE theo ngày hiệu lực, ưu tiên giá riêng theo thứ rồi `effectiveFrom` mới hơn và ID lớn hơn. Court không AVAILABLE hoặc Venue không ACTIVE trả danh sách rỗng. Khung giờ không có giá hợp lệ trả `price: null`, `available: false`. Query chỉ có `dayOfWeek` là bản xem lịch tuần tương thích cũ, không có ngày cụ thể để lọc khoảng hiệu lực. Phân trang catalog giới hạn `size` từ 1 đến 100, `page >= 0`, trường sort có danh sách cho phép; dữ liệu sai trả HTTP 400.

### Ranh giới tích hợp

`availability` hiện là **lịch và giá cơ sở**, chưa phải xác nhận slot trống sau Booking/Match. Dự án chưa có Booking entity/service để ghép occupancy đầy đủ. Giao diện ghi rõ giới hạn này, không hiển thị booking giả, không tạo booking hay dẫn sang thanh toán mẫu. Không thay đổi module Match/Payment của thành viên khác.

Không chuyển staff assignment, court operations/reservations, Booking/Payment, Match/Tournament hoặc khóa giao dịch chung với các module đó. Đổi trạng thái không kiểm tra booking/trận đấu tương lai. Không có thay đổi schema database trong đợt này.

### Trạng thái, tìm sân và quản lý khung giờ

- `PUT /api/owner/courts/{id}/status`: `{status: "AVAILABLE" | "MAINTENANCE" | "INACTIVE"}`, cần `MANAGE_OWN_COURTS` và đúng chủ sở hữu. Giao diện quản trị cơ sở/chi tiết có điều khiển trạng thái cơ sở và sân.
- `GET /api/courts/catalog`: `keyword`, `venueId`, `sportId`, `city`, `district`, `ward`, `courtType`, `minCapacity`, `date`, `startTime`, `endTime`, `minPrice`, `maxPrice`, `page`, `size`, `sortBy`, `direction`. Hai giờ phải đi cùng nhau và có ngày. Chỉ trả sân AVAILABLE thuộc cơ sở ACTIVE; lọc/sắp xếp giá trong database trước phân trang.
- Giá tối thiểu là giá một khung giờ hợp lệ, không phải giá mỗi giờ. Không truyền ngày thì dùng ngày hiện tại tại Việt Nam. Ưu tiên giá riêng theo thứ trước khi lọc khoảng giá; không lấy giá chung rẻ hơn để bỏ qua giá riêng. Khi lọc ngày/giờ/giá phải có khung giờ được định giá trong lịch hoạt động và giờ cơ sở. Đây vẫn không phải kiểm tra occupancy.
- `/api/owner/time-slots` và `/api/admin/time-slots`: GET danh sách, POST tạo, PUT `/{id}` sửa `{startTime, endTime, status}`, DELETE `/{id}` ngừng hoạt động (không xóa vật lý). Cần role OWNER hoặc ADMIN cùng quyền `MANAGE_OWN_COURTS`. Danh mục này dùng chung toàn hệ thống, không riêng từng cơ sở; giao diện có cảnh báo phạm vi.
- Khung giờ đang được bảng giá tham chiếu không được đổi giờ/trạng thái hoặc ngừng hoạt động. Giờ bắt đầu/kết thúc không trùng bản ghi khác, kể cả bản ghi INACTIVE. POST `/generate-standards` thêm các lưới 30/60/90 phút từ 06:00 đến 23:00; gọi lại không tạo trùng và không tự kích hoạt bản ghi INACTIVE.
- `POST /api/owner/courts/{id}/auto-generate-prices`: `{durationMinutes, basePrice, peakPrice, peakStartTime, peakEndTime, dayOfWeek, effectiveFrom, effectiveTo}`. Cần quyền quản lý sân và đúng chủ sở hữu. Thời lượng mặc định theo môn (hoặc 60 phút), giờ cao điểm mặc định 17:00–21:00. Giá cao điểm căn cứ giờ bắt đầu slot; giá cao điểm có thể bằng 0 hoặc bỏ trống để dùng giá thường.
- Phải lưu lịch tuần hoạt động trước khi sinh giá. Hệ thống dùng giờ lịch nằm trong giờ cơ sở; ngày null dùng hợp các lưới ngày hoạt động. Sinh giá chỉ thay thế nhóm thứ được chọn (null là giá chung), giữ nguyên nhóm thứ khác; khoảng ngày hiệu lực áp dụng cho giá mới. Có xác nhận thay thế và cảnh báo thay đổi chưa lưu. Khóa court trong transaction khi lưu lịch, lưu giá hoặc sinh giá; dùng lại slot có sẵn và báo lỗi nếu slot đó INACTIVE.

### Kiểm tra luồng mới

1. Đăng nhập Owner có `MANAGE_OWN_COURTS`; tạo Venue và Court, kiểm tra ảnh sân lưu qua `imageUrl`.
2. Vào `/admin/schedule`, chọn sân, bật ngày hoạt động, nhập giờ nằm trong giờ cơ sở rồi lưu lịch tuần.
3. Thêm giá mọi ngày và giá riêng Thứ hai, chọn khoảng hiệu lực rồi lưu bảng giá. Chọn ngày Thứ hai nằm trong/ngoài khoảng để kiểm tra mức giá ưu tiên.
4. Thử hai dòng giá cùng khung giờ/thứ có ngày hiệu lực chồng lấn; API phải từ chối và dữ liệu cũ không bị xóa.
5. Mở `/venues`, lọc địa điểm/môn, mở cơ sở và sân mới tạo; kiểm tra dữ liệu thật, loading, lỗi, danh sách rỗng và hiển thị trên mobile.
6. Dùng Owner khác gọi PUT lịch/giá; phải nhận 403. Với Court MAINTENANCE hoặc Venue INACTIVE, lịch cơ sở không có slot.
7. Chạy `mvn -o -f sporthub-api/pom.xml test`; frontend dùng `npm run build` trong `sporthub-user`. Các unit test không thay thế kiểm tra tích hợp với MySQL hoặc kiểm tra trình duyệt.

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
