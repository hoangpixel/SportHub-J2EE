# Open Play từ lịch đặt sân

Triển khai tại `D:\J2EE\SportHub-J2EE`, nhánh `feat/venue-court-schedule`.

## Luồng sử dụng

1. Chủ sân vào màn sửa sân: bật/tắt mở kèo mới, sức chứa Open Play tối đa (2–100), số phút đóng đăng ký mặc định trước giờ chơi (0–10080).
2. Người có booking CONFIRMED/PAID trong tương lai vào **Lịch đặt của tôi**, chọn **Tìm thêm người**. Booking PENDING chờ thanh toán không đủ điều kiện.
3. Form tự lấy môn, sân, ngày giờ và hạn mặc định từ booking. Nhập tên buổi, tổng số người, nhóm đã có (gồm chủ), trình độ, ghi chú, phí VND nguyên không âm. Phí Open Play thu tại sân; payOS vẫn thuộc đặt sân.
4. Sau khi đăng, trang `/open-play/:id` hiển thị link chia sẻ. Lịch đặt chuyển sang **Xem kèo**.
5. Khách xem công khai; bấm **Tham gia** chuyển đăng nhập, rồi quay về đúng kèo. Tài khoản đã tham gia có **Rời kèo** trước hạn.

## API và tương thích

- Giữ các endpoint GET/POST `/api/open-play`, GET `/api/open-play/{id}`, POST/DELETE `/api/open-play/{id}/participants`.
- POST mới nhận `bookingId`; `bookingCode` vẫn dùng được cho client cũ. Trường mới `existingGroupSize` mặc định 1, `feePerPersonVnd` mặc định 0.
- GET `/api/open-play/my-bookings` chỉ trả booking của người đăng nhập, kèm thông tin form, điều kiện và `openPlayId`.
- `participants` vẫn được trả về, nay là nhóm có sẵn + số tài khoản tham gia. Backend trả `remainingSlots`, `status`, `canJoin`, `canLeave` dùng chung cho các màn.
- Công thức: `remainingSlots = max(0, capacity - existingGroupSize - joinedAccounts)`. Chủ nằm trong nhóm có sẵn.
- Khóa booking/session trong giao dịch READ_COMMITTED trước khi đếm và thêm/xóa. Khóa chính `(booking_id,user_id)` giữ tính duy nhất; tham gia/rời lặp không chiếm/giải phóng thêm suất.
- Booking hủy giữ nguyên session và thành viên để link công khai/những người đã tham gia xem thông báo. Hết hạn/hủy chặn thao tác ở API và giao diện. Tắt Open Play của sân chỉ chặn đăng kèo mới.

## Migration

`src/main/resources/db/venue-operations/V16__open_play_booking_flow.sql` thuộc **cùng** `flyway_schema_history` với V1–V15. Không sửa migration đã áp dụng, không dùng repair hoặc lịch sử phụ.

Chế độ dev hiện có `DB_AUTO_MIGRATE_V15=true` chọn bộ Venue/Open Play đến **V16**. Hỗ trợ schema mới và nâng cấp đã xác minh từ V14/V15. Nếu cấu hình target thủ công thì dùng 16. Giữ checksum, nguồn và kiểm tra Rank/Season/Tournament/Match.

Kèo cũ được backfill nhóm 1, phí 0. Cấu hình sân mặc định bật, tối đa 100, đóng trước 0 phút để giữ hành vi cũ. Client sửa sân cũ bỏ qua các trường mới sẽ giữ cấu hình đã lưu.

Backend dev đang chạy có thể tự nạp lại và migrate khi Maven biên dịch. V16 đầu tiên đã được tự áp dụng trong phiên này; nguồn hiện tại được giữ đúng checksum đã cài `2029328511`.

## Kiểm chứng

- Test giao dịch H2: nhóm 2/tổng 4; đủ người; rời mở lại; trùng request; 2 thread tranh 1 suất; booking người khác; PENDING; hết hạn; hủy; khung giờ rời rạc/khác sân; tắt cấu hình; giới hạn/hạn mặc định; payload cũ; quyền chủ kèo.
- Test cấu hình sân: chủ khác bị từ chối, lưu cấu hình và client cũ giữ giá trị.
- Frontend: form tự điền/payload; link kèo cũ; PENDING; trạng thái chỗ/hủy/hạn; sao chép; khách đăng nhập; quay lại kèo qua đăng nhập thường và Google callback.
- Đã gọi HTTP thật với MySQL 8 trên bản sao `sporthub_dev_openplay_20261202`: đặt sân tạo PENDING bị chặn; xác nhận fixture trong schema test; mở kèo; 2→0→1 suất; hai request đồng thời trả 200/409; hết hạn; hủy vẫn xem được; quyền cấu hình sân; tắt tính năng; sức chứa và 30 phút mặc định.
- Việc đổi trạng thái booking trong kiểm thử chỉ mô phỏng xác nhận bằng fixture SQL trên bản sao. Chưa thực hiện thanh toán payOS thật hay xác thực OAuth Google ngoài môi trường test.
- Backend kiểm thử chạy cổng 8082 và được dừng sau kiểm tra; không dừng backend 8080 của người dùng.

## Demo nhanh bằng hai tài khoản

1. A thanh toán/xác nhận booking tương lai, mở kèo tổng 4, nhóm có sẵn 2: thấy **Còn 2 chỗ**. Sao chép link.
2. B mở link khi chưa đăng nhập, bấm **Tham gia**, đăng nhập B: quay về đúng kèo; tham gia thì A tải lại thấy **Còn 1 chỗ**.
3. B bấm **Rời kèo** trước hạn: A tải lại thấy **Còn 2 chỗ**. B tham gia lặp không tạo hai suất.
4. Để kiểm tra **Đã đủ** bằng đúng hai tài khoản, A tạo thêm kèo tổng 3/nhóm 2; B tham gia → **Đã đủ**, B rời → **Còn 1 chỗ**. Kịch bản tổng 4/nhóm 2 đủ người cần thêm tài khoản C; phần này đã chạy tự động và qua API thật.

## Kết quả chạy cuối

- Backend: 2231 tests, 0 failures, 0 errors, 88 skipped.
- Frontend: 725 tests passed; production build thành công.
- API MySQL: các kịch bản chỗ, quyền booking/cấu hình sân, PENDING, hết hạn, hủy đã đạt.
- Đã dừng backend kiểm thử 8082. Backend 8080 vẫn trả GET /api/open-play HTTP 200.
