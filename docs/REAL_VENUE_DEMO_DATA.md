# Bộ cơ sở thật cho dữ liệu demo

Đã áp dụng ngày 02/12/2026 vào schema local `sporthub_dev_minhhuy_integrated` của bản D:\J2EE\SportHub-J2EE.

Chỉ thay `name`, `address`, `ward`, `district`, `city`, `latitude`, `longitude` của 4 dòng venues. Giữ nguyên ID, chủ sở hữu, sân, lịch, giá, booking, hợp đồng, ảnh và Open Play. Đây là dữ liệu demo dựa trên địa điểm có thật; tài khoản, ảnh cũ, số lượng sân, môn, lịch, giá và booking trong ứng dụng không đại diện cho dịch vụ thực tế của các đơn vị này.

| ID | Cơ sở | Địa chỉ theo danh mục quận/phường cũ của ứng dụng | Vĩ độ | Kinh độ |
|---|---|---|---|---|
| 1 | Sân vận động Gia Định | 2A Phan Chu Trinh, Phường 12, Quận Bình Thạnh, Thành phố Hồ Chí Minh | 10.81453 | 106.70237 |
| 3 | Sân vận động Thống Nhất | 138 Đào Duy Từ, Phường 6, Quận 10, Thành phố Hồ Chí Minh | 10.76070 | 106.66328 |
| 4 | Câu lạc bộ TDTT Rạch Miễu | 1 Hoa Phượng, Phường 2, Quận Phú Nhuận, Thành phố Hồ Chí Minh | 10.79592 | 106.68769 |
| 5 | Nhà thi đấu Phú Thọ | 1 Lữ Gia, Phường 15, Quận 11, Thành phố Hồ Chí Minh | 10.76898 | 106.65775 |

Tọa độ là ghim đại diện khuôn viên/tòa nhà từ OpenStreetMap qua Mapcarta, không phải tọa độ cổng vào đã đo thực địa. Không dùng vị trí cũ của dữ liệu giả. Không nhầm Nhà thi đấu Phú Thọ số 1 Lữ Gia với Nhà tập luyện TDTT Phú Thọ số 219 Lý Thường Kiệt.

Ứng dụng hiện chọn địa chỉ theo cấu trúc thành phố → quận/huyện → phường/xã, nên bộ dữ liệu giữ nhất quán danh mục cũ cho bộ lọc và trình sửa cơ sở. Tên phường hiện hành tương ứng: Gia Định — Bình Thạnh; Thống Nhất — Diên Hồng; Rạch Miễu — Cầu Kiệu; Phú Thọ — Phú Thọ. Chuyển toàn bộ danh mục sang địa giới mới là việc riêng; không ghép phường mới với quận cũ trong bản ghi.

## Nguồn đối chiếu

- Gia Định: [đơn vị vận hành](https://vanhoathethaobinhthanh.vn/tin-tuc/san-van-dong-gia-dinh-quan-binh-thanh-181.html), [ghim OSM way 1214273262](https://mapcarta.com/W1214273262).
- Thống Nhất: [địa chỉ trong quy hoạch của thành phố](https://www.congbao.hochiminhcity.gov.vn/tin-tuc-tong-hop/uy-ban-nhan-dan-thanh-pho-ho-chi-minh-ban-hanh-quyet-%C4%91inh-so-3529-q%C4%91-ubnd-ve-duyet-%C4%91o-an-quy-hoach-chi-tiet-%C4%91o-thi-rut-gon-quy-hoach-tong-mat-bang-ty-le-1-500-san-van-%C4%91ong-thong-nhat-tai-%C4%91ia-%C4%91iem-so-138-%C4%91ao-duy-tu-phuong-6-quan-10), [ghim OSM way 665450065](https://mapcarta.com/W665450065).
- Rạch Miễu: [đơn vị vận hành](https://thethaophunhuan.com.vn/gioi-thieu-clb-rach-mieu/), [ghim OSM way 57889609](https://mapcarta.com/W57889609).
- Phú Thọ: [đơn vị thể thao](https://thethaophutho.vn/), [địa chỉ hiện hành](https://cityguide.vn/en/ho-chi-minh/places/nha-thi-dau-phu-tho), [ghim OSM way 231882251](https://mapcarta.com/W231882251).

## Sao lưu và khôi phục

Bản sao lưu đầy đủ nằm ngoài Git tại `.audit-local/real-venue-demo-data-20261202/snapshot/`, gồm:

- `schema-before.sql`: mysqldump trước khi sửa; chứa dữ liệu local, không đưa lên Git.
- `before.json`, `after.json`, `mapping.json`: đối chiếu metadata trước/sau.
- `rollback.sql`: chỉ phục hồi 7 trường metadata của 4 cơ sở, giữ nguyên dữ liệu phát sinh khác.
- `other-tables-before.tsv`, `other-tables-after.tsv`: checksum của 78 bảng ngoài venues, giống nhau hoàn toàn tại thời điểm kiểm tra.

Nếu cần hoàn tác địa điểm, chạy `rollback.sql` trên đúng schema dev. Không nhập lại toàn bộ `schema-before.sql` khi đã có dữ liệu phát sinh mới.

SQL tham khảo đã áp dụng: `docs/database/real-venue-demo-locations.sql`. Script kiểm tra tên cơ sở cũ và rollback giao dịch nếu không khớp; không chạy lại trên bộ dữ liệu đã cập nhật. Không đưa dữ liệu demo này vào Flyway cho mọi môi trường.

## Kết quả kiểm tra thực chạy

- GET `/api/venues?size=100`: HTTP 200, 4 cơ sở với địa chỉ và tọa độ đúng theo bảng trên.
- GET `/api/open-play?size=100`: HTTP 200, 3 kèo đang hiển thị nhận tên/địa chỉ/tọa độ mới từ venue liên kết.
- Checksum 78 bảng còn lại không đổi; bảng venues không có trigger cập nhật bảng khác.
- Không thay code nên không chạy lại build. Chưa kiểm tra trực quan bản đồ và tuyến đường trong trình duyệt; chưa xác minh thực địa cổng vào.
- API geocoding hiện trả HTTP 503; cập nhật này dùng tọa độ công khai đã đối chiếu, không xác nhận đã sửa dịch vụ geocoding.
