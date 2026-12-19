# Triển khai SportHub J2EE V27

Database mới bắt đầu từ baseline V24 đã duyệt rồi nâng lên V27. Database cloud đang ở V24 bắt đầu tại mục [Nâng từ V24 lên V27](#4-nâng-từ-v24-lên-v27), dùng dữ liệu hiện hữu. Hoàn thành diễn tập trên Compose project cô lập trước khi mở ingress. Nhánh tích hợp hiện chỉ phục vụ review, deployment cloud sẽ thực hiện sau nghiệm thu phần cập nhật tiếp theo.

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

## 4. Nâng từ V24 lên V27

Các lệnh trong phần này dùng image và runner V27. Với image ứng viên refund, dùng quy trình QA ở cuối phần này.

1. Xác minh đúng Compose project, MySQL UUID, schema và 24 migration thành công. Với cloud đang phục vụ dữ liệu, xác minh V24 bằng image V24 đã nghiệm thu, sau đó chặn ingress và dừng backend cùng các worker ghi dữ liệu. Giữ image V24 và frontend hiện tại để rollback. Với lần cài mới, hoàn tất bước import và dùng V24 đã nghiệm thu để kiểm tra lineage.
2. Dùng DBA tạo backup private của **schema hiện hữu** gồm dữ liệu, Flyway history, triggers, views và hàm metadata. Ví dụ chạy MySQL client trong container MySQL với kết nối socket:

```bash
umask 077
dc exec -T mysql sh -ec 'MYSQL_PWD="$(cat /run/secrets/mysql-root-password)" exec mysqldump --protocol=socket -uroot --single-transaction --no-tablespaces --routines --triggers --events --set-gtid-purged=OFF --hex-blob sporthub_production' > "$PRIVATE/pre-v27.sql"
sha256sum "$PRIVATE/pre-v27.sql"
```

Kiểm tra mã thoát, lưu hash và diễn tập restore trong volume riêng trước khi nâng production. Dùng MySQL client với --comments để giữ nguyên phần thân trigger. Khi restore bản sao có metadata bridge, tạo definer đúng trước rồi cấp EXECUTE riêng cho hàm sporthub_runtime_trigger_rows sau khi tạo hàm và trước khi khôi phục view phụ thuộc. Giữ nguyên backup gốc khi chuẩn bị stream restore. Giữ các tài khoản và grants dùng khi restore, gồm definer và app principal. Schema có tên khác phải được đổi đồng bộ trong lệnh và grants bên dưới.

3. Provision account tạm `sporthub_migrator@%` trên mạng Compose riêng. Cấp mật khẩu mới qua kênh private. Cấp CREATE và REFERENCES chỉ trong schema đích, vì V26/V27 tham chiếu bảng booking_groups vừa được tạo. Cấp ALTER/INDEX riêng trên các bảng V26 sửa và quyền cập nhật Flyway history riêng cho migrator. App principal tiếp tục dùng quyền runtime hiện tại.

```sql
GRANT CREATE, REFERENCES ON `sporthub\_production`.* TO 'sporthub_migrator'@'%';
GRANT SELECT, INSERT, ALTER, INDEX, REFERENCES ON sporthub_production.courts TO 'sporthub_migrator'@'%';
GRANT SELECT, INSERT, ALTER, INDEX, REFERENCES ON sporthub_production.bookings TO 'sporthub_migrator'@'%';
GRANT SELECT, INSERT, ALTER, INDEX, REFERENCES ON sporthub_production.payments TO 'sporthub_migrator'@'%';
GRANT SELECT, INSERT, UPDATE ON sporthub_production.flyway_schema_history TO 'sporthub_migrator'@'%';
```

4. Build image mới theo commit đã duyệt. Nạp mật khẩu migrator vào `SPORTHUB_UPGRADE_PASSWORD` qua kênh riêng và truyền tên biến, schema cùng UUID đã xác minh vào runner. Runner kiểm tra chính xác checksum, baseline, bảng/cột và chuỗi pending. Dùng V24_TO_V27 cho V24 nguyên vẹn hoặc V25_TO_V27 cho V25 nguyên vẹn. Sau khi chạy V24_TO_V27 thành công, không chạy thêm V25_TO_V27. Nó chạy Flyway chính thức với cùng bộ source đã pin mà runtime dùng.

```bash
dc build backend
dc run --rm --no-deps -e SPORTHUB_UPGRADE_PASSWORD --entrypoint java backend \
  -Dloader.main=com.sporthub.config.CloudSchemaUpgrade -cp /app/app.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher V24_TO_V27 sporthub_production "$MYSQL_UUID"
unset SPORTHUB_UPGRADE_PASSWORD
```

Chỉ tiếp tục khi exit code bằng 0 và log có `CLOUD_V27_UPGRADE_PASS`. Nếu DDL đã thực hiện một phần, giữ log/volume, dừng và kiểm tra history. Khi cần rollback DB, restore backup V24 sang volume riêng, xác minh rồi mới đổi image và kết nối. Không chạy lại tự động hoặc sửa Flyway history.

5. DBA cấp DML mới cho app, xác nhận account migrator chỉ dùng cho đợt nâng cấp rồi thu hồi. SELECT đã có qua grant cấp schema. Attendance và hai bảng recurring chỉ có quyền INSERT/UPDATE ngoài SELECT hiện hữu. Giữ DML đã cấp cho bookings và payments.

```sql
GRANT INSERT, UPDATE ON sporthub_production.booking_attendance TO 'sporthub_app'@'%';
GRANT INSERT, UPDATE ON sporthub_production.booking_groups TO 'sporthub_app'@'%';
GRANT INSERT, UPDATE ON sporthub_production.recurring_booking_requests TO 'sporthub_app'@'%';
DROP USER 'sporthub_migrator'@'%';
```

6. Khởi động image V27 bằng profile `runtime`. Kiểm tra đủ 27 dòng Flyway, 102 bảng, 115 trigger, 2 view và bridge metadata hiện hữu. Kiểm tra booking và attendance theo role trước khi deploy bundle Vercel. Khi rollback từ V27 về image V24, cần khôi phục database V24 tương ứng vì image V24 từ chối history V27.

### Quyền nghiệp vụ và dữ liệu mẫu

- `PermissionSeeder` thêm `MODERATE_REVIEWS`, `MANAGE_TOURNAMENTS`, `DELETE_TOURNAMENTS` và `MANAGE_MATCHES` vào mặc định cho role OWNER **mới tạo**, không gán lại cho OWNER đã tồn tại. Production không chạy seeder. Dùng quản trị quyền theo phạm vi đã duyệt. Rà soát riêng edit, cancel, operations và Match xuyên venue trước khi cấp các quyền quản lý giải cho OWNER dùng chung trên cloud.
- `docs/database/dev-seeds/sporthub-local-demo.sql` và hai script `seed_local_demo*.py` chỉ dành cho local. Chúng tạo dữ liệu nghiệp vụ mô phỏng, dựa vào tài khoản demo, localhost và mốc thời gian thử. File sân bóng OSM là dữ liệu tham khảo có ghi nguồn ODbL, có thể đưa vào danh mục bằng luồng import riêng sau khi duyệt quyền sử dụng, chất lượng, chủ địa điểm và trạng thái đặt sân. Hình logo mẫu có thể dùng làm asset giao diện sau khi rà soát, độc lập với dữ liệu nghiệp vụ. Baseline cloud dùng dữ liệu V24 hiện hữu và Flyway V25–V27. Dump demo V25 thiếu trigger chỉ phục vụ phân tích offline. Dữ liệu giao dịch, tài khoản nhận tiền, credential và hash mật khẩu không được nhập lên cloud. Khi cần thêm dữ liệu mẫu, chỉ chọn danh mục đã làm sạch, tra khóa nghiệp vụ ở đích và ghi qua API với ID được cấp ở đích. Giữ nguyên liên kết và người dùng hiện hữu.

### Diễn tập refund từ V27 trên QA riêng

Dùng project Compose và volume QA cô lập với bản sao V27 đã làm sạch thông tin khách hàng. Xác minh đúng UUID, schema, 27 dòng history và snapshot đã có trước khi nâng. Các lệnh dưới dùng schema ví dụ `sporthub_qa_refund`, biến `QA_MYSQL_UUID` lấy từ MySQL QA và image ứng viên đã build.

1. DBA cấp quyền tạm cho migrator trên QA. Từ V27, V28 chỉ tạo bảng mới và FK đến bảng hiện hữu.

```sql
GRANT CREATE, REFERENCES ON `sporthub\_qa\_refund`.* TO 'sporthub_migrator'@'%';
GRANT SELECT, INSERT, UPDATE ON sporthub_qa_refund.flyway_schema_history TO 'sporthub_migrator'@'%';
```

```bash
dc run --rm --no-deps -e SPORTHUB_UPGRADE_PASSWORD --entrypoint java backend \
  -Dloader.main=com.sporthub.config.CloudSchemaUpgrade -cp /app/app.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher V27_TO_V28 sporthub_qa_refund "$QA_MYSQL_UUID"
```

2. Sau khi thấy `CLOUD_V28_UPGRADE_PASS`, DBA cấp quyền ALTER trên đúng bảng refund. Giữ quyền CREATE/REFERENCES giới hạn schema QA và quyền history tạm thời. Với một schema đã ở đúng V28, bắt đầu từ bước này.

```sql
GRANT SELECT, INSERT, ALTER ON sporthub_qa_refund.booking_refund_requests TO 'sporthub_migrator'@'%';
```

```bash
dc run --rm --no-deps -e SPORTHUB_UPGRADE_PASSWORD --entrypoint java backend \
  -Dloader.main=com.sporthub.config.CloudSchemaUpgrade -cp /app/app.jar \
  org.springframework.boot.loader.launch.PropertiesLauncher V28_TO_V29 sporthub_qa_refund "$QA_MYSQL_UUID"
unset SPORTHUB_UPGRADE_PASSWORD
```

3. Sau khi thấy `CLOUD_V29_UPGRADE_PASS`, xác minh 29 migration thành công, 103 bảng, trigger/view và dữ liệu cũ. DBA cấp riêng INSERT/UPDATE trên bảng refund cho app. SELECT đến từ quyền đọc schema hiện hữu. Thu hồi quyền tạm của migrator. Runtime V29 từ chối quyền DELETE trên bảng refund và kiểm tra quyền INSERT/UPDATE khi khởi động.

```sql
GRANT INSERT, UPDATE ON sporthub_qa_refund.booking_refund_requests TO 'sporthub_app'@'%';
```

4. Khởi động `runtime` trên QA với provider giả lập. Đối chiếu tab **Khoản cần đối soát** với payment có tiền đến muộn, chuyển dư hoặc `refund_requested_amount > refunded_amount` mà chưa có refund request. So sánh receipt, lý do đối soát và sao kê mẫu trước khi quyết định cách ghi nhận từng khoản. Chưa backfill các dòng lịch sử. Diễn tập việc mất kết nối lúc lưu chứng từ, rồi xác nhận lại bằng cùng mã giao dịch ngân hàng.

Các refund request chưa hoàn tất được tạo dưới V28 thiếu dấu vết bắt đầu chuyển khoản. V29 hiển thị các yêu cầu này ở trạng thái chờ đối soát, giữ nguyên dòng dữ liệu cũ và chỉ cho xác nhận khi có chứng từ giao dịch thực tế. Trường hợp xác minh chưa có chuyển khoản cần phương án xử lý được duyệt trước khi tiếp tục.

### Nâng cấp V29 lên V30

Sao lưu schema V29 và xác minh backup. Dùng cùng lệnh nâng cấp có kiểm tra schema và UUID ở trên với đối số `V29_TO_V30`. Migrator cần quyền `CREATE, REFERENCES` giới hạn ở schema đích và các quyền hiện có để xác minh schema và ghi `flyway_schema_history`. V30 chỉ tạo bảng `support_conversation_visibility`. Flyway phải báo 30 migration thành công trước khi khởi động runtime V30.

App dùng quyền đọc schema hiện có và cần thêm quyền `INSERT, UPDATE` trên bảng mới. Ví dụ cho schema QA cloud đã chọn ở trên:

```sql
GRANT INSERT, UPDATE ON sporthub_qa_refund.support_conversation_visibility TO 'sporthub_app'@'%';
```

Runtime từ chối quyền `DELETE` trên bảng này.

Khi rollback về V27, dùng image V27 cùng bản sao schema V27 đã xác minh. Sau lỗi DDL, giữ nguyên volume QA và lịch sử Flyway để điều tra.

## 5. Bảo mật tài khoản và cấu hình Backend

Baseline chứa 23 tài khoản demo. Trước khi bật backend ra Internet, khóa cả 23 tài khoản trên bản import, thu hồi thông tin xác thực cũ bằng `credential_version`, và chuẩn bị một tài khoản admin thực với email quản trị và mật khẩu riêng. Runtime sẽ từ chối startup nếu còn tài khoản demo ACTIVE. Giữ nguyên lịch sử và các tham chiếu nghiệp vụ. Rà soát dữ liệu mẫu công khai và quyền admin/owner/staff trước khi mở ingress.

- Nếu chưa có admin thực, trong phiên DB quản trị riêng và trước khi có traffic, có thể chuyển một dòng admin demo thành admin thực: giữ role ADMIN hiện có, đổi **cả username và email** sang danh tính riêng, thay Bcrypt hash qua công cụ quản trị mật khẩu đáng tin cậy, tăng credential version và xác nhận trạng thái ACTIVE. Kiểm tra các liên kết đăng nhập ngoài và thông tin profile của dòng được chọn trước khi đổi. Vô hiệu hóa toàn bộ tài khoản demo còn lại.
- Dùng giao dịch và kiểm tra số dòng, role và danh sách demo ACTIVE bằng truy vấn đếm. Chỉ đưa giá trị mật khẩu qua kênh riêng. Bảo toàn một bản backup private sau khi bảo mật tài khoản. Không công khai bản dump hoặc grants chứa dữ liệu nội bộ.

Hoàn thiện `runtime.env` theo [mẫu production](../deploy/runtime.env.example). Bắt buộc điền DB_URL, DB_USERNAME, DB_PASSWORD, SPORTHUB_RUNTIME_SCHEMA, SPORTHUB_RUNTIME_PRINCIPAL, SPORTHUB_RUNTIME_DEFINER, SPORTHUB_RUNTIME_SERVER_UUID, SPORTHUB_RUNTIME_MYSQL_VERSION, JWT_SECRET và FRONTEND_ORIGIN. Compose đọc file theo định dạng raw để giữ nguyên ký tự đặc biệt trong secret. Điền giá trị sau dấu bằng và tránh bọc trong dấu nháy. Giá trị UUID lấy từ đúng instance đã provision. FRONTEND_ORIGIN là origin HTTPS chính xác, không có đường dẫn hay dấu slash cuối. DB_URL dùng service `mysql`, cổng 3306, schema chính xác và bốn tùy chọn JDBC có trong mẫu. TLS DB được tắt cho kết nối bên trong mạng riêng của Compose này.

Production chỉ dùng profile `runtime`. Image ứng viên refund yêu cầu 29 source đã pin và chỉ gọi Flyway `validate()` khi startup. Hibernate giữ `ddl-auto=validate`; schema verifier kiểm tra đầy đủ bảng refund và quyền ghi giới hạn trên bảng. Flyway migrate, SQL init, seeder, metadata Batch init và các scheduler hợp đồng, Rank Season bị tắt. File `.env` backend local và `.env.local` frontend local dùng riêng cho phát triển.

## 6. Khởi động Backend

```bash
dc up -d --build backend
dc ps
curl --fail --silent --show-error http://127.0.0.1:8080/api/sports -o /dev/null
```

Compose giới hạn mỗi service ở 1,5 GiB RAM và 1,25 CPU trên máy 2 vCPU. JVM heap tối đa 768 MiB. Backend chạy UID 10001 với filesystem chỉ đọc ngoài `/tmp`, port publish chỉ bind loopback. Logs xoay vòng 3 file mỗi service, 10 MiB/file. Theo dõi RAM, EBS, connection pool và thời gian chạy Batch trong diễn tập. [Compose service configuration](https://docs.docker.com/reference/compose-file/services/)

## 7. Nginx và HTTPS

Trỏ DNS API về EC2. Cấp chứng chỉ TLS bằng quy trình ACME phù hợp trước khi bật site HTTPS. Dùng [mẫu Nginx](../deploy/nginx/sporthub-api.conf.example), thay hostname và đường dẫn chứng chỉ, chạy `nginx -t` rồi reload. Nếu phải dùng HTTP challenge, cấu hình route challenge trước khi bật redirect. REST đi qua `/api/`, WebSocket qua `/ws-support` với upgrade headers. Kiểm tra CORS cho origin Vercel chính thức và xác nhận origin khác bị từ chối, kể cả đối với WebSocket.

## 8. Frontend Vercel và dịch vụ ngoài

Khi cập nhật V27, giữ webhook payOS hiện tại tại `https://sporthub-api.duckdns.org/api/payments/payos/webhook`
và return/cancel tại `https://sporthub-demo-kappa.vercel.app/my-bookings`. Các biến PAYOS hiện có tiếp tục dùng cho cả payment lẻ và payment theo group.
Trong rehearsal đặt `PAYOS_ENABLED=false`; các ca có provider dùng stub riêng. Worker đối soát chỉ được bật khi PAYOS_ENABLED=true,
chạy theo interval cấu hình, tối đa 5 intent mỗi lượt và dừng lượt khi provider lỗi. Worker hết hạn recurring xử lý theo dữ liệu local
và vẫn chạy khi đã tắt payOS. Kiểm tra dữ liệu pending và các lịch giữ chỗ trước khi khởi động runtime mới.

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

## 9. Smoke test và rollback

1. Dùng project, schema, volume riêng và cổng loopback chưa dùng. Kiểm tra đủ 24 migrations sau import baseline, rồi 27 migrations, bảng, view, triggers và grants sau nâng.
2. Chạy backend với runtime principal. Kiểm tra startup, Hibernate, HTTP, CORS và WebSocket. Xác nhận các capability Authentication, Team, Rank/Season, Tournament, Venue/Court/Staff, Open Play, Booking/Payment/Voucher/Review và Batch ACCOUNT/SPORT. Xác minh phân quyền bằng tài khoản test và giữ các tích hợp có side effect tắt.
3. So sánh checksum/history, số dòng demo và metadata trước/sau startup và một lần restart. Trong bản rehearsal riêng, kiểm tra history thiếu/sai làm startup từ chối. Kiểm tra deep link Vercel sau khi build.
4. Nếu deployment lỗi, chặn traffic và giữ log. Quay về image backend và bản frontend tương thích schema đã xác minh. Nếu cần rollback DB, khôi phục backup đã diễn tập sang volume riêng rồi kiểm tra trước khi đổi kết nối. Giữ volume gốc và history để điều tra.
