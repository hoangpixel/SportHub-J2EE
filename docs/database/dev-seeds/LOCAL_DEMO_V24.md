# Dữ liệu demo SportHub V24

Chạy từ thư mục gốc của repo sau khi backend đã hoàn tất Flyway V24 và tạo các tài khoản demo. Dùng MySQL 8, Python 3 và MySQL CLI. Script đọc `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` từ `sporthub-api/.env` và kiểm tra database local có tên `sporthub_dev_*`.

```powershell
python scripts/seed_local_demo.py --dry-run
python scripts/seed_local_demo.py
python scripts/seed_local_demo_workflows.py --confirm-local-demo
python scripts/seed_local_demo_workflows.py --confirm-local-demo --playoffs-only
```

Bước SQL thêm rank theo môn cho các tài khoản hoạt động, danh mục sân, một cơ sở đặt sân mô phỏng, đội, dữ liệu booking/Open Play, giao dịch tiền mặt mẫu, voucher, đánh giá, hỗ trợ và hợp đồng. Rank khởi tạo chia đều các bậc và giữ lại điểm, số trận và kết quả đã phát sinh. Dry run rollback dữ liệu nhưng MySQL có thể bỏ qua một số ID tự tăng.

Bước API dùng các tài khoản mẫu và `DEVELOPMENT_DEMO_SHARED_PASSWORD` trong file `.env` riêng. Backend cần chạy ở `localhost:8080`, trỏ vào cùng schema đã nạp, với workflow Season/Registration V2 và Spring Batch đang hoạt động. Bước này tạo mùa, kích hoạt mùa bóng đá, mời và xác nhận cầu thủ, đăng ký đội, khởi động giải, lên lịch, nhập kết quả mô phỏng và chạy hai tác vụ Batch. Mỗi lệnh dùng ID cố định để thử lại với cùng dữ liệu. Hãy chạy lần đầu trong ngày nạp SQL vì giải mới có cửa sổ đăng ký dựa trên ngày đó. Ảnh minh họa giải dùng tài nguyên có sẵn của frontend dev tại cổng 5173.

`--playoffs-only` là kịch bản bổ sung cho vòng bảng và vòng loại trực tiếp. Khi backend trả `RESULT_V2_FAILED_RECONCILE_ORIGINAL_COMMAND`, script đối chiếu trạng thái và mã lệnh đã ghi. Kịch bản có thể dừng giữa vòng bảng nếu backend tiếp tục báo lỗi hoặc chưa xác nhận được kết quả.

## Danh mục sân bóng TP.HCM

[Tệp TSV](hcm-football-osm.tsv) ghi nhận 587 đối tượng sân bóng đá trong ranh giới hành chính TP.HCM của [OSM relation 1973756](https://www.openstreetmap.org/relation/1973756), sử dụng [bản trích xuất Việt Nam của Geofabrik](https://download.geofabrik.de/asia/vietnam.html) có timestamp `2026-12-01T20:58:13Z`. Dữ liệu bản đồ © OpenStreetMap contributors, theo [ODbL](https://www.openstreetmap.org/copyright). Mã OSM của từng điểm được giữ trong TSV và trong mô tả cơ sở.

Danh mục phản ánh phạm vi dữ liệu công khai được gắn nhãn, gồm các sân trong cùng khuôn viên, sân chưa có tên trên bản đồ và hai sân ở Côn Đảo. Một số sân dùng tên của sân vận động bao quanh sân thi đấu. [Gò Đậu trên OSM](https://www.openstreetmap.org/way/613774292), [Gia Định trên OSM](https://www.openstreetmap.org/way/1214273262), [sân 30 tháng 4 trên OSM](https://www.openstreetmap.org/way/751056602).

Các địa điểm có thể xem trong danh mục **Cơ sở**, tìm theo tên hay địa chỉ khi để bộ lọc **Môn thể thao** ở tất cả. Giá, giờ phục vụ và khả năng cho thuê của các cơ sở OSM chưa được xác minh. Các điểm OSM có sân ở trạng thái `INACTIVE`; bộ lọc môn và danh sách sân có thể đặt của ứng dụng dùng các sân `AVAILABLE`. Các phường/xã lấy theo ranh giới OSM cập nhật, còn bộ chọn quận/huyện trên giao diện dùng danh mục địa chỉ cũ.

Để trích xuất lại từ PBF, cài `osmium` và `shapely`, rồi chạy:

```powershell
python scripts/export-hcm-football-catalog.py path/to/vietnam-latest.osm.pbf docs/database/dev-seeds/hcm-football-osm.tsv
```

## Kiểm tra và sao lưu

Mở **BXH**, **Giải đấu**, **Cơ sở** và **Open Play** để kiểm tra các nhóm dữ liệu. Có thể xem trận đã hoàn tất bằng lịch sử thi đấu của các cầu thủ trong giải demo. Trên máy đã thực hiện lần nạp ngày 03/12/2026, bản sao lưu trước khi ghi nằm tại `.audit-local/sporthub-dev-v24-before-demo-20261203.sql`. Bản dump có dữ liệu local và được lưu ngoài Git.

Các bảng thử thách và giới hạn OTP, sự kiện webhook PayOS, tài khoản nhận tiền, cùng các bảng tổng kết và hủy mùa cần dữ liệu từ luồng tương ứng. Seed V24 để trống các bảng này.
