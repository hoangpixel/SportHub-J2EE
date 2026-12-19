# Khách tham gia trực tiếp Open Play — 03/12/2026

## Demo

1. Đăng nhập Admin, Owner hoặc Staff có VIEW_VENUES; vào Quản trị → Open Play → Chi tiết một kèo còn nhận người.
2. Trong Khách trực tiếp, chọn Thêm khách trực tiếp; điền họ tên, số điện thoại Việt Nam, ghi chú nếu cần.
3. Xác nhận khách chưa nằm trong nhóm có sẵn rồi thêm. Khách chiếm đúng một suất; tên, số liên hệ và người thêm chỉ có trong màn quản lý.
4. Dùng tài khoản web khác tham gia suất còn lại; kèo đủ người thì cả hai luồng đều bị chặn thêm.
5. Trước hạn, gỡ khách bằng lý do. Một suất được giải phóng; lịch sử tên, điện thoại, người thêm/gỡ và thời điểm được giữ nguyên.

## Nghiệp vụ

Số chỗ còn = capacity − existingGroupSize − joinedAccounts − directGuests (chỉ khách chưa gỡ). Chủ kèo nằm trong existingGroupSize. Không tạo tài khoản giả và không tăng nhóm có sẵn khi thêm khách. API công khai chỉ bổ sung directGuests là số lượng; không xuất tên/điện thoại khách.

Admin quản lý mọi kèo. Owner chỉ cơ sở thuộc sở hữu, có kiểm tra điều kiện vận hành hợp đồng. Staff dùng ContractScope.staffVenues, chỉ được thêm/gỡ tại cơ sở còn được phân công và có VIEW_VENUES; vẫn không được đóng kèo. Service kiểm tra tài khoản ACTIVE, phạm vi trước và sau khi chờ khóa.

Thêm/gỡ dùng cùng khóa session + booking với online join/leave/close. Thêm chặn FULL, hết hạn, kết thúc, đóng, booking chờ thanh toán/hủy/hết hiệu lực. Gỡ theo hạn/rule rời kèo hiện có; không sửa booking, phí, thanh toán hoặc Rank. Số điện thoại chuẩn hóa +84 thành 0 và chống trùng trong một kèo đang tham gia. Khách đã gỡ có thể đăng ký lại bằng bản ghi mới, lịch sử cũ còn nguyên.

Command UUID chống thêm lại do gửi lặp; command cùng UUID nhưng khác payload bị từ chối. Gỡ lại giữ audit lần đầu. Frontend lưu marker khi kết quả chưa rõ và chỉ GET đối chiếu, không tự gửi lại POST.

## API quản trị

- GET /api/operations/open-play/{id}/guests: khách đang tham gia và lịch sử đã gỡ, có liên hệ/audit trong phạm vi quản lý.
- POST /api/operations/open-play/{id}/guests: commandId, name, phone, notes.
- POST /api/operations/open-play/{id}/guests/{guestId}/remove: reason bắt buộc.
- Detail thêm canManageGuests. Session thêm directGuests; các trường cũ giữ nguyên ý nghĩa, participants/remainingSlots/status tính chung cả khách.

## File chính

- OpenPlayService.java: công thức số suất và trạng thái dùng chung.
- OpenPlayManagementService.java, OpenPlayManagementController.java: quyền, khóa, validation, thêm/gỡ, lịch sử khách.
- V19__open_play_direct_guests.sql: bảng mới, UUID unique, unique active phone theo kèo, FK và CHECK audit gỡ. Migration chung Flyway, giữ nguyên V1–V18.
- OpenPlayDirectGuestsMigration.java, DevelopmentV13Bootstrap.java, VenueMigration.java, TournamentUnrankedSchemaVerifier.java, TournamentOperationsMigration.java: chọn nguồn và kiểm tra chính xác lịch sử/schema V19, vẫn kiểm tra bảng/trigger cũ.
- OpenPlayDirectGuests.jsx, open-play.jsx, open-play-admin.css, open-play-management.js: form, liên hệ, lịch sử, API và trạng thái xử lý.

## Kiểm tra thực chạy

- 73 test backend qua: tích hợp H2 với transaction thật, online tranh suất cuối với khách trực tiếp, tính suất, gỡ và retry, duplicate phone, quyền Owner/Staff/User, mất phân công, booking/trạng thái, riêng tư và guard migration. H2 chỉ điều chỉnh cú pháp STORED của generated column, dùng DDL V19 thật.
- 23 test frontend qua: form/xác nhận, chống gửi lặp, gỡ có lý do/lịch sử, unknown outcome và hồi quy trang quản trị/công khai.
- Build Vite thành công; còn cảnh báo kích thước bundle hiện có.
- MySQL hiện tại đã có V19 success; chạy lại toàn bộ bộ kiểm tra schema chỉ đọc thành công, không sửa checksum.
- HTTP trên backend đang chạy: list/detail/guests quản trị 200, canManageGuests=true; guests ẩn danh 401; trang công khai 200 với directGuests và không có phone.
- Không thêm khách demo vào dữ liệu vận hành để thử. Chưa kiểm tra trực quan trình duyệt hoặc tranh suất bằng nhiều kết nối MySQL; kiểm tra đồng thời được thực hiện trên H2.
