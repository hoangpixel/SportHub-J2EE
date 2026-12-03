# Triển khai SportHub J2EE với baseline V24

Quy trình này dành cho lần triển khai đầu tiên trên EC2. Hoàn thành diễn tập import và khởi động trên một Compose project cô lập trước khi mở ingress. Kiểm tra bản backup, bản quyền tài nguyên và hạn mức của tài khoản cloud trước khi triển khai.

## 1. Chuẩn bị EC2

- Dùng Ubuntu 24.04 LTS amd64 tại Sydney (`ap-southeast-2`), cấu hình dự kiến c7i-flex.large, 2 vCPU, RAM 4 GiB, EBS gp3 20 GiB. Giới hạn SSH theo IP quản trị hoặc dùng SSM. Chỉ mở 80/443 ra ngoài sau khi smoke test.
- Cài Docker Engine và Compose plugin từ 2.30 theo hướng dẫn Ubuntu, cùng Nginx, TLS client và Node.js 22 để chuẩn bị bản import. Kiểm tra dung lượng cho hai bản backup, image và volume. [Docker Engine trên Ubuntu](https://docs.docker.com/engine/install/ubuntu/)
- Checkout commit triển khai đã review. Tạo thư mục riêng ngoài repo, ví dụ `$HOME/.config/sporthub` với quyền `0700`. Giữ backup, file ENV, khóa và log quản trị trong thư mục này. Hạn chế quyền truy cập Docker trên máy.

## 2. Khởi tạo MySQL

Từ repo root, chuẩn bị file `deploy.compose.env` trong thư mục riêng. Dùng đường dẫn tuyệt đối. Tạo file mật khẩu MySQL root riêng, quyền `0600`, và điền các biến Compose sau.

```dotenv
SPORTHUB_RUNTIME_ENV_FILE=/absolute/private/runtime.env
SPORTHUB_MYSQL_ROOT_PASSWORD_FILE=/absolute/private/mysql-root-password
SPORTHUB_BACKEND_PORT=8080
```

Tạo sẵn `runtime.env` từ `deploy/runtime.env.example` để Compose đọc cấu hình. Khởi động riêng MySQL.

```bash
PRIVATE="$HOME/.config/sporthub"
dc() { docker compose --env-file "$PRIVATE/deploy.compose.env" -f sporthub-api/compose.production.yaml -p sporthub-prod "$@"; }
dc up -d mysql
dc ps
```

Volume `mysql_data` lưu trữ MySQL 8.0.46. `lower_case_table_names=1` cần được thiết lập từ lúc volume được khởi tạo để khớp baseline Windows. MySQL dùng utf8mb4, collation utf8mb4_0900_ai_ci và múi giờ +00:00. Port 3306 chỉ có trên mạng riêng của Compose. [MySQL lower_case_table_names](https://dev.mysql.com/doc/refman/8.0/en/server-system-variables.html#sysvar_lower_case_table_names)

## 3. Provision và import V24

Dùng phiên MySQL quản trị tương tác trong container qua `dc exec mysql mysql -uroot -p`. Kiểm tra phiên bản, UUID, cổng, `@@lower_case_table_names` và collation. Xác minh schema đích chưa tồn tại hoặc hoàn toàn rỗng, gồm bảng, view, trigger, routine và event. Kiểm tra các tài khoản trong ví dụ chưa tồn tại. Nếu đã có dữ liệu hoặc provisioning dở dang, dừng. Giữ nguyên volume để điều tra.

Ví dụ cho schema `sporthub_production`. Nhập mật khẩu ngẫu nhiên riêng qua kênh quản trị bảo mật. Khi thay tên schema, cập nhật đồng bộ mọi chỗ, bao gồm escape dấu gạch dưới trong GRANT cấp schema.

```sql
CREATE DATABASE sporthub_production CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER 'sporthub_definer'@'localhost' IDENTIFIED BY RANDOM PASSWORD ACCOUNT LOCK;
CREATE USER 'sporthub_app'@'%' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, UPDATE, TRIGGER ON `sporthub\_production`.* TO 'sporthub_definer'@'localhost';
```

Lưu riêng mật khẩu runtime vào `runtime.env`. Tài khoản definer dành cho trigger, view và hàm metadata, đã khóa đăng nhập. Tài khoản import là phiên DBA nội bộ. Tài khoản ứng dụng là non-root, có quyền SELECT và SHOW VIEW đúng schema, DML cấp bảng nghiệp vụ và chỉ đọc Flyway history. Đường xác minh cần quyền đọc metadata `SHOW_ROUTINE` ở cấp server để đối chiếu body của hàm do definer sở hữu. Dùng MySQL instance riêng cho ứng dụng vì quyền này cho phép đọc định nghĩa routine ở những schema khác trên cùng server. Runtime không có EXECUTE trực tiếp, TRIGGER hoặc quyền DDL. Quyền `TRIGGER` và quyền cần cho body được cấp cho definer. [MySQL CREATE TRIGGER](https://dev.mysql.com/doc/refman/8.0/en/create-trigger.html) · [MySQL routine privileges](https://dev.mysql.com/doc/refman/8.0/en/stored-routines-privileges.html)

Chuẩn bị bản sao riêng từ backup nguồn đã duyệt. Script kiểm tra SHA256, giữ history/data, đổi 116 definer sang tài khoản đã provision, thêm một view và một hàm chỉ đọc giới hạn metadata trigger đúng schema. Xác minh cả hai định nghĩa khi khởi động. Giữ file gốc nguyên vẹn.

```bash
umask 077
node deploy/prepare-v24-import.mjs "$PRIVATE/sporthub_v24_baseline.sql" "$PRIVATE/v24-import.sql" sporthub_production
sha256sum "$PRIVATE/sporthub_v24_baseline.sql" "$PRIVATE/v24-import.sql"
```

Import một lần, cùng project và đích đã xác minh. Script dưới dùng secret gắn trong container, giữ nguyên SQL comments cho verifier và dừng ở lỗi SQL đầu tiên. Dùng tùy chọn `-T` để MySQL đọc từ file cục bộ.

```bash
mysql_import() {
  dc exec -T mysql sh -ec 'MYSQL_PWD="$(cat /run/secrets/mysql-root-password)" exec mysql --protocol=socket -uroot --database=sporthub_production --binary-mode --comments'
}
mysql_import < "$PRIVATE/v24-import.sql" &&
  mysql_import < "$PRIVATE/v24-import.sql.grants.sql"
```

Đối chiếu 24 dòng Flyway thành công với checksum V1–V24, 99 bảng, 115 trigger, hai view và một hàm chỉ đọc metadata. Kiểm tra definer, foreign keys, grants và 11 bảng Batch do V23 tạo trong lineage tích hợp. Nếu gặp lỗi, lưu evidence trong thư mục riêng và dừng tại bước lỗi. DBA cần đánh giá trước khi thử lại với volume mới.

## 4. Bảo mật tài khoản và cấu hình Backend

Baseline chứa 23 tài khoản demo. Trước khi bật backend ra Internet, khóa cả 23 tài khoản trên bản import, thu hồi thông tin xác thực cũ bằng `credential_version`, và chuẩn bị một tài khoản admin thực với email quản trị và mật khẩu riêng. Runtime sẽ từ chối startup nếu còn tài khoản demo ACTIVE. Giữ nguyên lịch sử và các tham chiếu nghiệp vụ. Rà soát dữ liệu mẫu công khai và quyền admin/owner/staff trước khi mở ingress.

- Nếu chưa có admin thực, trong phiên DB quản trị riêng và trước khi có traffic, có thể chuyển một dòng admin demo thành admin thực: giữ role ADMIN hiện có, đổi **cả username và email** sang danh tính riêng, thay Bcrypt hash qua công cụ quản trị mật khẩu đáng tin cậy, tăng credential version và xác nhận trạng thái ACTIVE. Kiểm tra các liên kết đăng nhập ngoài và thông tin profile của dòng được chọn trước khi đổi. Vô hiệu hóa toàn bộ tài khoản demo còn lại.
- Dùng giao dịch và kiểm tra số dòng, role và danh sách demo ACTIVE bằng truy vấn đếm. Chỉ đưa giá trị mật khẩu qua kênh riêng. Bảo toàn một bản backup private sau khi bảo mật tài khoản. Không công khai bản dump hoặc grants chứa dữ liệu nội bộ.

Hoàn thiện `runtime.env` theo [mẫu production](../deploy/runtime.env.example). Bắt buộc điền DB_URL, DB_USERNAME, DB_PASSWORD, SPORTHUB_RUNTIME_SCHEMA, SPORTHUB_RUNTIME_PRINCIPAL, SPORTHUB_RUNTIME_DEFINER, SPORTHUB_RUNTIME_SERVER_UUID, SPORTHUB_RUNTIME_MYSQL_VERSION, JWT_SECRET và FRONTEND_ORIGIN. Compose đọc file theo định dạng raw để giữ nguyên ký tự đặc biệt trong secret. Điền giá trị sau dấu bằng và tránh bọc trong dấu nháy. Giá trị UUID lấy từ đúng instance đã provision. FRONTEND_ORIGIN là origin HTTPS chính xác, không có đường dẫn hay dấu slash cuối. DB_URL dùng service `mysql`, cổng 3306, schema chính xác và bốn tùy chọn JDBC có trong mẫu. TLS DB được tắt cho kết nối bên trong mạng riêng của Compose này.

Production chỉ dùng profile `runtime`. Flyway dùng đúng 24 source đã pin và chỉ gọi `validate()`. Hibernate giữ `ddl-auto=validate`. Schema verifier yêu cầu history đúng và metadata khớp. Các capability Team, Rank, Season, Tournament và Batch được nối vào readiness đã xác thực. Flyway migrate, SQL init, seeder, metadata Batch init và hai scheduler tự động bị tắt. File `.env` backend local và `.env.local` frontend local dùng riêng cho môi trường phát triển.

## 5. Khởi động Backend

```bash
dc up -d --build backend
dc ps
curl --fail --silent --show-error http://127.0.0.1:8080/api/sports -o /dev/null
```

Compose giới hạn mỗi service ở 1,5 GiB RAM và 1,25 CPU trên máy 2 vCPU. JVM heap tối đa 768 MiB. Backend chạy UID 10001 với filesystem chỉ đọc ngoài `/tmp`, port publish chỉ bind loopback. Logs xoay vòng 3 file mỗi service, 10 MiB/file. Theo dõi RAM, EBS, connection pool và thời gian chạy Batch trong diễn tập. [Compose service configuration](https://docs.docker.com/reference/compose-file/services/)

## 6. Nginx và HTTPS

Trỏ DNS API về EC2. Cấp chứng chỉ TLS bằng quy trình ACME phù hợp trước khi bật site HTTPS. Dùng [mẫu Nginx](../deploy/nginx/sporthub-api.conf.example), thay hostname và đường dẫn chứng chỉ, chạy `nginx -t` rồi reload. Nếu phải dùng HTTP challenge, cấu hình route challenge trước khi bật redirect. REST đi qua `/api/`, WebSocket qua `/ws-support` với upgrade headers. Kiểm tra CORS cho origin Vercel chính thức và xác nhận origin khác bị từ chối, kể cả đối với WebSocket.

## 7. Frontend Vercel và dịch vụ ngoài

Chọn Root Directory `sporthub-user`, Node.js 22, install `npm ci`, build `npm run build` và output `dist`. Vercel giữ SPA rewrite cho deep links. Điền cả `VITE_API_URL` và `VITE_API_BASE_URL` với `https://<api-domain>/api`. URL WebSocket phải suy ra `wss://<api-domain>/ws-support`. Build lại sau khi đổi VITE variables. Giữ production origin cố định. [Vercel package managers](https://vercel.com/docs/package-managers)

| Tích hợp | Cấu hình và kiểm tra trước khi bật |
| --- | --- |
| Google Login | Cùng client ID cho `GOOGLE_CLIENT_ID` và `VITE_GOOGLE_CLIENT_ID`. Thêm origin HTTPS Vercel chính xác vào Authorized JavaScript origins. |
| Gmail OTP và hỗ trợ | `MAIL_USERNAME`, `MAIL_APP_PASSWORD`, `PASSWORD_RESET_HMAC_SECRET` riêng. Gmail SMTP cổng 587 với STARTTLS. Bật `PASSWORD_RESET_ENABLED` hoặc `SUPPORT_EMAIL_ENABLED` sau khi xác nhận kết nối và địa chỉ gửi. |
| Azure | `AZURE_STORAGE_CONNECTION_STRING`, `AZURE_STORAGE_CONTAINER`. Provision container trước. Kiểm tra quyền upload/read và chính sách URL của blob trong môi trường thử riêng. Startup runtime bỏ thao tác tạo container. |
| Mapbox | `MAPBOX_ACCESS_TOKEN`, `VITE_MAPBOX_ACCESS_TOKEN`. Dùng token frontend có giới hạn origin. |
| payOS | `PAYOS_CLIENT_ID`, `PAYOS_API_KEY`, `PAYOS_CHECKSUM_KEY`, `PAYOS_RETURN_URL` và `PAYOS_CANCEL_URL` là URL HTTPS frontend `/my-bookings`. Đăng ký webhook `https://<api-domain>/api/payments/payos/webhook`. Xác minh chữ ký và redirect trong chế độ thử trước khi bật `PAYOS_ENABLED`. |
| Rank Season Scheduler | Xác minh múi giờ, lịch kết thúc Season và hành vi job trên dữ liệu thử trước khi bật `sporthub.rank-seasons.scheduler.enabled=true`. |
| Staff Contract Scheduler | Xác minh lịch hợp đồng, dữ liệu hóa đơn và xử lý job lặp trước khi bật `sporthub.contracts.scheduler.enabled=true`. |

Trong rehearsal, để các khóa nhà cung cấp trống và giữ các flag gửi thư/thanh toán tắt. Các biến VITE công khai trong bundle. Giữ mọi secret trong backend hoặc kho bí mật.

## 8. Smoke test và rollback

1. Dùng project riêng `sporthub-v24-deploy-test`, tên schema/volume riêng và port loopback chưa dùng, ví dụ 18080. Kiểm tra đủ 24 migrations, bảng, view, triggers và grants sau import.
2. Chạy backend với runtime principal. Kiểm tra startup, Hibernate, HTTP, CORS và WebSocket. Xác nhận các capability Authentication, Team, Rank/Season, Tournament, Venue/Court/Staff, Open Play, Booking/Payment/Voucher/Review và Batch ACCOUNT/SPORT. Xác minh phân quyền bằng tài khoản test và giữ các tích hợp có side effect tắt.
3. So sánh checksum/history, số dòng demo và metadata trước/sau startup và một lần restart. Trong bản rehearsal riêng, kiểm tra history thiếu/sai làm startup từ chối. Kiểm tra deep link Vercel sau khi build.
4. Nếu deployment lỗi, chặn traffic và giữ log. Với schema V24 nguyên vẹn, quay về image backend và bản frontend đã xác minh. Nếu cần rollback DB, khôi phục backup đã diễn tập sang volume riêng rồi kiểm tra trước khi đổi kết nối. Giữ volume gốc và history để điều tra.
