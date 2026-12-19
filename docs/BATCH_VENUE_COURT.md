# Nhập / Xuất Cơ sở và Sân

Nhánh `feat/venue-court-schedule` dùng Batch chung từ `feat/spring-batch-accounts`.
Migration Batch V15 nguồn giữ nguyên. Database Venue có V15 riêng được nâng cấp
bằng V23, không thay số hoặc checksum các migration đã cài. V23 dùng cùng DDL của
Batch V15; resource provider chọn một trong hai theo lineage, không quét cả hai.

## Cách demo

1. Chạy backend bình thường: `mvn spring-boot:run` trong `sporthub-api`.
   Với cấu hình Venue hiện tại, startup chọn V23 và validate 23 migration.
2. Đăng nhập Admin hoặc Owner có quyền và hợp đồng phù hợp.
3. Mở `/admin/venues`, chọn **Nhập / Xuất**, tải file mẫu VENUE.
4. Điền ownerId đúng tài khoản Owner, tên/địa chỉ, điện thoại dạng văn bản,
   giờ `06:00` và `22:00`. Preview rồi xác nhận các dòng hợp lệ.
5. Mở chi tiết cơ sở `/admin/venues/:id`; tại danh sách sân chọn **Nhập / Xuất**.
   Tải mẫu COURT, điền mã cơ sở/môn, sức chứa và giá VND không có dấu phân cách.
6. Dùng tab Xuất để xuất toàn bộ dữ liệu được phép hoặc bộ lọc hiện tại;
   tab Lịch sử để xem kết quả, số dòng thành công/bị từ chối và báo cáo lỗi.

Header VENUE:

```csv
ownerId,name,address,ward,district,city,phone,openTime,closeTime,description
```

Header COURT:

```csv
venueId,sportId,name,courtType,capacity,pricePerHour,peakPricePerHour,peakStartTime,peakEndTime,description
```

Chỉ tạo mới, không sửa/xóa hoặc tải ảnh qua CSV. Các cột số điện thoại nên nhập
ở chế độ văn bản trong Excel để giữ số 0 đầu. Owner ID và các mã cơ sở/môn trong
CSV là tham chiếu nghiệp vụ; actor luôn lấy từ server, không lấy từ CSV.

## Quyền và nghiệp vụ

- VENUE: nhập `CREATE_VENUE`, xuất `VIEW_VENUES`.
- COURT: nhập `MANAGE_OWN_COURTS`, xuất `VIEW_COURTS`.
- Actor phải đang hoạt động; nhập chỉ cho Admin/Owner, xuất cho Admin/Owner/Staff.
- Owner chỉ nhập/xuất cơ sở mình sở hữu; Staff chỉ xuất cơ sở được phân công.
- Tất cả trang xuất áp dụng phạm vi tại truy vấn trước phân trang.
- Worker nạp lại identity, quyền và hợp đồng trên từng dòng/trang; không dựa
  vào SecurityContext của request cũ. Context tạm được khôi phục trong finally.
- Tạo sân gọi CourtService nên lịch tuần và bảng giá theo nghiệp vụ hiện tại.
- Khóa Owner khi nhập cơ sở, khóa Venue khi nhập sân; kiểm tra lại trùng tên
  trước tạo. Không ghi SQL nghiệp vụ hoặc mở transaction độc lập trong adapter.
- Trùng cơ sở: cùng chủ sở hữu, tên và địa chỉ. Trùng sân: cùng cơ sở và tên.
- Dữ liệu nghiệp vụ, lịch và giá cùng transaction chunk; nếu transaction lỗi
  thì rollback cùng nhau. Không tự retry tác vụ chưa rõ kết quả.

## Kiểm chứng

Đã kiểm thử offline quyền/identity bị đổi, Staff không nhập, phạm vi Owner/Staff,
filter allowlist, dữ liệu trùng sau preview, giá/giờ sai và gọi domain service.
Kiểm thử JPA/H2 dùng service thật xác minh rollback cơ sở/sân/lịch/giá khi giả lập
lỗi ghi báo cáo sau business write. Có hồi quy shared Batch và catalog hiện có.
Backend thực tế đã khởi động và Flyway validate đủ V23 trên database local.
HTTP đăng nhập demo kiểm thử trả 401, nên chưa xác minh import/export thật qua
phiên đăng nhập hoặc kiểm tra trực quan modal trên browser.
