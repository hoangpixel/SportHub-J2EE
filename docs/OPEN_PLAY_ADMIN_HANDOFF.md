# Quản lý Open Play — bàn giao 02/12/2026

## Cách mở và demo

1. Trong `sporthub-api`, khởi động lại backend theo cách dev hiện dùng. Chế độ `DB_AUTO_MIGRATE_V15=true` hiện tại chọn lịch sử Flyway chung đến **V19** và nâng cấp từ V18 (hoặc tiền nhiệm đã được xác minh) sau khi xác minh các migration cũ. Không đổi checksum các migration đã áp dụng hoặc sửa lịch sử thủ công. Nếu lệnh chạy của bạn có `--spring.flyway.target=16`, bỏ tham số đó hoặc đổi thành 19.
2. Chạy frontend như hiện tại, đăng nhập Admin hoặc Owner rồi mở `/admin/open-play`, hoặc chọn **Open Play** trong sidebar. Staff cũng mở được trang, xem và thêm/gỡ khách trực tiếp trong phạm vi phân công/hợp đồng hiện có; không được đóng kèo.
3. Lọc theo sân, môn, ngày chơi, trạng thái hoặc tên kèo/chủ kèo; mở **Chi tiết** để xem buổi chơi, nhóm có sẵn, người tham gia qua SportHub, phí và booking liên quan.
4. Nhập lý do, đánh dấu xác nhận rồi đóng một kèo demo. Người tham gia vẫn thấy thông tin và lý do đóng ở link công khai. Không tự hủy booking hoặc thực hiện hoàn tiền.
5. **Cơ sở & Sân → cơ sở → Sửa sân → Open Play · Tìm thêm người**: bật/tắt kèo mới, giới hạn 2–100 người và hạn mặc định trước giờ chơi. Giữ backend kiểm tra quyền, sức chứa, booking sở hữu/hiệu lực và lịch liên tục hiện có.

Cập nhật 03/12/2026: chi tiết triển khai khách trực tiếp, API liên hệ, quyền nhân viên và kết quả kiểm tra trong `OPEN_PLAY_DIRECT_GUESTS_HANDOFF.md`.

## File chính

- `sporthub-api/src/main/java/com/sporthub/service/OpenPlayManagementService.java`: phạm vi quyền, lọc/phân trang SQL, chi tiết, thành viên, đóng kèo có khóa và audit.
- `sporthub-api/src/main/java/com/sporthub/controller/OpenPlayManagementController.java`: API quản trị, kiểm tra vai trò + quyền VIEW_VENUES; mã booking chỉ xuất hiện trong DTO quản trị.
- `sporthub-api/src/main/java/com/sporthub/service/OpenPlayService.java`: logic trạng thái SQL dùng chung cho API công khai và quản trị, giữ trạng thái CLOSED cũ cho client khi hết hạn và bổ sung effectiveStatus để phân biệt.
- `sporthub-api/src/main/resources/db/venue-operations/V17__open_play_management.sql`: closed_at/by/reason, FK người thực hiện, CHECK audit đồng bộ và index. Không xóa/sửa dữ liệu cũ.
- `sporthub-api/src/main/java/com/sporthub/config/OpenPlayManagementMigration.java`, `DevelopmentV13Bootstrap.java`, `VenueMigration.java`: đăng ký và xác minh V17 trong cùng lịch sử Flyway, giữ kiểm tra Rank/Season/Tournament hiện có.
- `sporthub-user/src/admin/pages/open-play.jsx`, `open-play-admin.css`: trang theo AdminShell, PageHeader, StatusBadge, Button, Input, Dialog và VenuePagination hiện có; bảng cuộn ngang, form đóng cuộn bên trong.
- `sporthub-user/src/services/open-play-management.js`, `App.jsx`, `admin/components/admin-shell.jsx`: kết nối API, route, sidebar.
- `sporthub-user/src/admin/components/court-editor.jsx`: gom cấu hình Open Play đang có thành nhóm riêng.
- `sporthub-user/src/user/components/open-play-card.jsx`, `services/open-play.js`: hiển thị audit đóng và chặn thao tác theo trạng thái backend.
- `OwnerContractController.java`, `admin/pages/bookings.jsx`: link booking có venueId/bookingId lọc đúng lượt đặt theo cùng phạm vi quyền hiện có.

## API

Tất cả `/api/operations/open-play/**` yêu cầu tài khoản ACTIVE, vai trò ADMIN/OWNER/STAFF và VIEW_VENUES. Service tải vai trò từ DB; không tin venueId/courtId do client gửi để quyết định phạm vi.

- GET `/api/operations/open-play?courtId=&sportId=&day=YYYY-MM-DD&status=&keyword=&page=0&size=12`: Spring Page, server count/filter/pagination; size 1–100.
- GET `/api/operations/open-play/courts`: sân trong phạm vi để tạo bộ lọc, gồm sportId/sport.
- GET `/api/operations/open-play/{id}`: `{session, canClose, canManageGuests}`.
- GET `/api/operations/open-play/{id}/participants`: userId/name/joinedAt, không xuất email/điện thoại.
- POST `/api/operations/open-play/{id}/close` body `{reason}`: Admin/Owner; Owner kiểm tra điều kiện vận hành hợp đồng như nghiệp vụ quản lý sân hiện có. Lý do bắt buộc, tối đa 500 ký tự.

Admin xem mọi kèo; Owner chỉ cơ sở có owner_id là mình; Staff dùng ContractScope.staffVenues (phân công đang hoạt động, hợp đồng nhân viên/chủ sân còn hiệu lực). Ngoài phạm vi trả 404 để không tiết lộ dữ liệu. Staff bị cấm đóng ở cả controller và service.

Trạng thái hiệu lực: OPEN (đang nhận), FULL (đủ), EXPIRED (hết hạn), ENDED (kết thúc), CLOSED (đóng quản trị), CANCELLED/UNAVAILABLE (booking hủy/hết hiệu lực). Đóng quản trị được ưu tiên và giữ audit đầu tiên khi gửi lại. Cùng khóa session/booking với tham gia; người tham gia đã được nhận trước khi đóng vẫn giữ nguyên. Nhóm có sẵn mặc định 1, số chỗ còn dùng chung capacity − existingGroupSize − joinedAccounts − directGuests.

## Kiểm tra thực chạy

- Backend: **54 test đạt**: OpenPlayServiceIntegrationTest (17), OpenPlayManagementIntegrationTest (22, gồm các test kế thừa), CourtOpenPlaySettingsTest (3), DevelopmentV13BootstrapTest (10), OpenPlayManagementAuthorizationTest (2). H2 thực thi V16/V17; kiểm tra hai người tranh suất cuối, đóng/tham gia đồng thời, duplicate, quyền từng endpoint, audit, phân trang/lọc, dữ liệu cũ và public JSON không lộ mã booking.
- Frontend: **26 test đạt**: trang quản trị, luồng Open Play, AdminShell, liên kết bản đồ. Kiểm tra reason+confirmation, gửi lặp, staff chỉ đọc, bộ lọc/phân trang/xóa lọc, lỗi và rỗng.
- `npm run build -- --outDir ../sporthub-api/target/open-play-admin-preview`: thành công; còn cảnh báo bundle lớn hiện có.
- Sao chép schema dev hiện tại sang `sporthub_dev_op_admin_check_20261202` và khởi động backend cổng 8087: nâng cấp/lịch sử chung V17, Hibernate validate và API chạy được. Không áp dụng SQL V17 thủ công vào schema đang dùng.
- HTTP thực: Admin thấy 4 kèo, page size 2; Owner01 thấy 4 và đóng kèo của mình HTTP200; Owner02 thấy 0, chi tiết/thành viên/đóng kèo khác sân HTTP404; Staff01 thấy 3, chi tiết ngoài phân công HTTP404, đóng HTTP403. Lý do trống HTTP400; đóng lại HTTP200 giữ lý do/người/thời điểm ban đầu; tham gia kèo đã đóng HTTP409.
- Đóng trên UI thử: booking liên quan vẫn CONFIRMED, tổng 240.000đ, một tài khoản tham gia vẫn được giữ. Chỉ schema sao chép chịu thao tác thử.
- Trình duyệt: đã mở danh sách, chi tiết, đóng thử và form cấu hình sân; kiểm tra desktop 1280px và mobile 390px. Dialog mobile rộng 351px trong vùng nội dung 375px, không tràn ngang; bảng có vùng cuộn riêng. Chỉnh lại padding icon tìm kiếm sau quan sát.
- Chưa chạy lại toàn bộ test suite của dự án; chưa nghiệm thu UI đăng nhập Owner/Staff riêng (quyền đã kiểm tra qua HTTP và test). Chưa xác minh hoàn tiền với payOS ngoài đời; đóng kèo không gọi luồng thanh toán.

## Dữ liệu và môi trường thử

Sao lưu schema gốc trước thử nằm tại `.audit-local/open-play-admin-20261202/source-before-v17.sql` (ngoài Git; chứa dữ liệu local). Kết quả HTTP tại `http-results.json` cùng thư mục. Schema sao chép có mật khẩu QA và kèo đóng thử, không dùng làm dữ liệu vận hành. Không đổi mật khẩu tài khoản trên schema gốc. Các tiến trình frontend/backend thử được dừng sau nghiệm thu. Backend/frontend vốn có của người dùng không bị chủ động dừng.
