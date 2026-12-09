# Thiết lập SportHub J2EE V30 trên Windows

Quy trình cho bộ nộp đồ án sử dụng schema MySQL mới, import SportHub_J2EE_Submission.sql rồi chạy validate-only. Chuẩn bị file SQL đi kèm bộ nộp và mở hai cửa sổ PowerShell riêng.

## 1. Chuẩn bị

- **JDK 21**. Biến `JAVA_HOME` trỏ đến thư mục JDK 21.
- **MySQL Server 8.0.46** chạy ở cổng `3306`. Dùng MySQL Workbench hoặc chương trình `mysql.exe` đi kèm MySQL.
- **Node.js 24** và npm. Bản demo đã được kiểm tra với Node.js `24.20.0`.
- **Git** và trình duyệt. Backend dùng Maven Wrapper trong repo. Lần đầu cần Internet để tải Maven và các gói Java/JavaScript.

```powershell
java -version
node --version
npm --version
git --version
```

## 2. Lấy source tương ứng với bộ SQL

```powershell
git clone --branch feat/cloud-v28-refund-integration https://github.com/hoangpixel/SportHub-J2EE.git
cd SportHub-J2EE
git rev-parse HEAD
```

Dùng nhánh tích hợp V30 hoặc checkout SHA đi kèm bộ nộp nếu cần tái lập phiên bản cụ thể. Đối chiếu lịch sử Flyway và checksum sau import với source đang chạy.

## 3. Kiểm tra và import SQL

Trong PowerShell, kiểm tra file cạnh tài liệu này trên Desktop.

```powershell
$sql = Join-Path ([Environment]::GetFolderPath('DesktopDirectory')) 'SportHub_J2EE_Submission.sql'
Get-Item -LiteralPath $sql | Select-Object Name, Length
Get-FileHash -Algorithm SHA256 -LiteralPath $sql
```

- Dung lượng đối chiếu là **879.265 byte**.
- SHA-256 phải là `7991584E02FCF3D3BC74748F749566022F56B60872BEC70B331991CBEDA77301`.

Mở Workbench hoặc đăng nhập MySQL bằng `mysql -h 127.0.0.1 -P 3306 -u root -p`. Dùng một schema mới, trống dành riêng cho demo.

```sql
CREATE DATABASE sporthub_dev_submission
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

**Workbench.** Vào **Server → Data Import**, chọn **Import from Self-Contained File**, chọn file SQL và chọn `sporthub_dev_submission` ở **Default Target Schema**. Bấm **Start Import** và kiểm tra log hoàn tất.

**CLI.** Trong phiên `mysql>` đang đăng nhập, chọn schema rồi chạy lệnh `SOURCE`. Thay đường dẫn bằng vị trí thật của file. Dùng dấu `/` để ghi đường dẫn Windows trong lệnh `SOURCE`.

```sql
USE sporthub_dev_submission;
SELECT DATABASE();
SOURCE C:/duong-dan-den-Desktop/SportHub_J2EE_Submission.sql
```

File nộp dùng schema đã chọn trong phiên import. Luôn đối chiếu `SELECT DATABASE()` trước khi chạy. Nếu import dừng giữa chừng, tạo **một schema trống khác** để thử lại và cập nhật `DB_URL` cho khớp.

### DEFINER và quyền MySQL

Dump dùng `DEFINER=CURRENT_USER`. Khi DBA import nguyên file, MySQL gắn trigger và view với tài khoản import. Kiểm tra sau import bằng các câu sau.

```sql
SELECT CURRENT_USER(), DATABASE(), VERSION();
SELECT DEFINER, COUNT(*) AS triggers
FROM information_schema.TRIGGERS
WHERE TRIGGER_SCHEMA = DATABASE()
GROUP BY DEFINER;

SELECT TABLE_NAME, DEFINER, SECURITY_TYPE
FROM information_schema.VIEWS
WHERE TABLE_SCHEMA = DATABASE();
```

- **Demo nhanh trên máy riêng:** dùng tài khoản `root@localhost` hiện có để import nguyên file và dùng cùng tài khoản đó cho backend local cổng 3306. Source V30 có nhánh kiểm tra dành cho tài khoản này. Điền mật khẩu MySQL do người cài đặt quản lý.
- **Tài khoản giới hạn schema:** cách đã kiểm tra chạy ứng dụng là để DBA tạo một tài khoản local có quyền trong đúng schema demo, thay `DEFINER=CURRENT_USER` trong **bản sao** file bằng định danh tài khoản đó, rồi import bản sao bằng DBA. Đặt `DB_USERNAME` và `DB_PASSWORD` thành tài khoản giới hạn. Startup guard kiểm tra definer của trigger và view, cùng quyền trên schema đích.

Ví dụ DBA tạo tài khoản local cho phương án thứ hai. Tự đặt một mật khẩu MySQL mới trước khi chạy câu lệnh. Dấu `\_` trong phạm vi `GRANT` làm MySQL hiểu dấu gạch dưới là ký tự thật.

```sql
CREATE USER 'sporthub_demo'@'localhost' IDENTIFIED BY '<MAT_KHAU_MYSQL_MOI>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, REFERENCES, INDEX, ALTER,
      CREATE VIEW, SHOW VIEW, ALTER ROUTINE, EVENT, TRIGGER
ON `sporthub\_dev\_submission`.* TO 'sporthub_demo'@'localhost';
```

Trong **bản sao** để import, chuỗi thay thế là `` DEFINER=`sporthub_demo`@`localhost` ``. Sau khi sửa, checksum của bản sao sẽ khác file nộp. Dùng checksum ở trên để đối chiếu **file nộp gốc**. Nếu MySQL bật binary log và tài khoản giới hạn gặp lỗi 1419 khi tạo trigger, import bằng DBA với definer đã chọn. Giữ nguyên cấu hình binary log.

Tài khoản giới hạn schema chỉ cần quyền đã nêu trên schema demo. Giữ tài khoản DBA riêng cho việc import và xử lý DDL.

### Xác nhận V30 sau khi import

```sql
SELECT COUNT(*) AS migrations,
       SUM(success = 1) AS succeeded,
       MAX(installed_rank) AS last_rank
FROM flyway_schema_history;

SELECT version, script, checksum, success
FROM flyway_schema_history
WHERE version = '30';

SELECT COUNT(*) AS matches,
       SUM(status = 'COMPLETED') AS completed
FROM matches
WHERE tournament_id = 7;
```

Kết quả mong đợi là **30 / 30 / 30**, migration `V30__support_conversation_visibility.sql` có checksum `-1558927450` và thành công. Giải #7 có **16 / 16** trận hoàn thành. Bản restore đã được kiểm tra 104 bảng, 115 trigger, 1 view, 222 khóa ngoại và 0 bản ghi mồ côi.

## 4. Cấu hình và chạy backend (Windows)

Từ thư mục repo, vào `sporthub-api`. Tạo file tên **`.env`** trong thư mục này. Nếu đã có file `.env` từ một cấu hình khác, sao lưu riêng trước khi thay. Đổi ba giá trị `DB_USERNAME`, `DB_PASSWORD` và `JWT_SECRET`. Chỉ đổi tên schema trong `DB_URL` nếu bước import dùng tên khác.

**Tạo JWT_SECRET riêng.** Chạy trong PowerShell và chép kết quả vào `.env`. Đây là khóa ký token của máy demo, giữ riêng và tạo lại nếu máy dùng bản demo khác.

```powershell
$bytes = New-Object byte[] 48
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
[Convert]::ToBase64String($bytes)
```

**Mẫu `sporthub-api/.env`** đã được đối chiếu với bộ nạp dotenv ở SHA trên.

```dotenv
DB_URL=jdbc:mysql://127.0.0.1:3306/sporthub_dev_submission?connectionTimeZone=%2B00%3A00&forceConnectionTimeZoneToSession=true&useSSL=false&allowPublicKeyRetrieval=true
DB_USERNAME=<TAI_KHOAN_MYSQL_DA_CHON>
DB_PASSWORD=<MAT_KHAU_MYSQL_CUA_BAN>
JWT_SECRET=<KHOA_BASE64_VUA_TAO>
JWT_EXPIRATION=86400000
FRONTEND_ORIGIN=http://localhost:5173

DB_AUTO_MIGRATE_V11=false
DB_AUTO_MIGRATE_V13=false
DB_AUTO_MIGRATE_V15=true
TEAM_RANK_RUNTIME_ENABLED=true
DEMO_ACCOUNTS_ENABLED=false

PAYOS_ENABLED=false
SUPPORT_EMAIL_ENABLED=false
PASSWORD_RESET_ENABLED=false
AZURE_STORAGE_CONNECTION_STRING=
GOOGLE_CLIENT_ID=
MAPBOX_ACCESS_TOKEN=
MAIL_USERNAME=
MAIL_APP_PASSWORD=
```

**Chạy backend.** Từ thư mục gốc của repo, chạy hai lệnh dưới đây để vào `sporthub-api`. Toàn bộ phần sau `-Dspring-boot.run.arguments=` là một đối số PowerShell.

```powershell
cd sporthub-api
.\mvnw.cmd spring-boot:run '-Dspring-boot.run.arguments=--spring.profiles.active=dev --server.address=127.0.0.1 --server.port=8080 --sporthub.development.v13-validate-only=true --sporthub.batch.enabled=true --sporthub.seed.enabled=false --sporthub.payment.mock-enabled=false --sporthub.contracts.scheduler.enabled=false --sporthub.rank-seasons.scheduler.enabled=false'
```

`DB_AUTO_MIGRATE_V15=true` chọn nhánh schema tích hợp. Bật Batch và team-rank như trên để ứng dụng dùng dữ liệu V30 đã nhập. Cờ `validate-only` yêu cầu schema đã đủ migration. `sporthub.seed.enabled=false` tắt seeder khi khởi động, còn `DEMO_ACCOUNTS_ENABLED=false` giữ nguyên các tài khoản đã nhập. Giữ các cờ Spring dài trong lệnh chạy vì bộ nạp `.env` chỉ nhận danh sách biến đã được source cho phép.

Backend sẵn sàng khi log có `Successfully validated 30 migrations`, `Initialized JPA EntityManagerFactory` và `Started SporthubApiApplication`. Có thể mở `http://localhost:8080/api/venues` để kiểm tra API đọc dữ liệu.

**Thanh toán và email.** Bản nộp giữ các giao dịch, hoàn tiền và chứng từ giả lập đã có. PayOS, email hỗ trợ, đặt lại mật khẩu qua email và tạo thanh toán mới được tắt trong cấu hình trên. Bật `sporthub.payment.mock-enabled=true` trên schema dev V30 này làm startup guard từ chối. Mock tích hợp có điều kiện riêng cho H2 hoặc schema MySQL test được cho phép. Khi demo, dùng các giao dịch mẫu đã nhập.

## 5. Cấu hình và chạy frontend (Windows)

Mở PowerShell mới tại thư mục repo. Tạo `sporthub-user/.env.local`, điền hai biến sau.

```dotenv
VITE_API_BASE_URL=http://localhost:8080/api
VITE_API_URL=http://localhost:8080/api
```

```powershell
cd sporthub-user
npm ci
npm run dev -- --host localhost --port 5173 --strictPort
```

Mở [SportHub](http://localhost:5173). Dùng đúng `http://localhost:5173` để khớp CORS. Nếu đổi cổng, cập nhật `FRONTEND_ORIGIN` và hai URL API nếu cổng backend cũng đổi, rồi khởi động lại tiến trình tương ứng.

## 6. Dịch vụ ngoài

**Bản đồ và dịch vụ ngoài.** Bản nộp có tọa độ của các cơ sở demo. Tìm kiếm bằng tên và kiểm tra tọa độ vẫn dùng dữ liệu trong MySQL. Bản đồ nền cần Internet và một Mapbox token của người cài đặt, đặt qua `VITE_MAPBOX_ACCESS_TOKEN`; geocoding trên backend dùng `MAPBOX_ACCESS_TOKEN`. Có thể để trống cả hai khi xem danh sách và chi tiết sân. Google Sign-In, upload ảnh qua Azure và dịch vụ email cần cấu hình riêng nếu muốn bật. File SQL không phụ thuộc ảnh trên đường dẫn tuyệt đối của máy đã xuất.

## 7. Lỗi thường gặp

| Triệu chứng | Cách kiểm tra |
|---|---|
| `java` sai phiên bản, Wrapper chạy nhầm Java | Kiểm tra `java -version` và `JAVA_HOME`. Mở PowerShell mới sau khi đổi biến môi trường. |
| `No database selected` hoặc `Table already exists` | Chọn schema mới, trống. Kiểm tra `SELECT DATABASE()` trước khi import. |
| `Access denied`, lỗi tạo trigger hoặc lỗi một tài khoản definer không tồn tại | Kiểm tra MySQL đang chạy, URL trỏ đúng schema mới, tài khoản import và `DEFINER` của 115 trigger/1 view. Với schema-scoped account, import bằng DBA từ bản sao đã gắn đúng definer. |
| `COMPLETE_INSTALLED_HISTORY_REQUIRED`, Flyway checksum mismatch hoặc lỗi Hibernate validate | Kiểm tra URL trỏ đúng schema, SHA source đã checkout, checksum của gói nộp và đủ 30 migration. Import lại vào schema mới nếu file lỗi hoặc nhập dở. Giữ validate-only và Hibernate validate trong lúc xử lý. |
| `Auto V11 requires a dedicated sandbox and explicit UTC JDBC session` | Kiểm tra V11/V13 đều `false`, V15 `true`, profile `dev` và đủ tham số timezone trong JDBC URL. |
| `Mock payments require isolated H2...` | Giữ payment mock `false` cho cấu hình này. Xem các giao dịch demo đã có ở Admin. |
| API không kết nối hoặc CORS | Backend phải lên cổng `8080` trước. Kiểm tra origin `http://localhost:5173`, hai biến `VITE_API_...` và cổng thực tế. |
| Đăng nhập lỗi sau khi đổi `JWT_SECRET` hoặc dùng lại trình duyệt cũ | Đăng xuất hoặc xóa dữ liệu local của site rồi đăng nhập lại bằng một trong 23 tài khoản demo. |

## Tài liệu tham khảo cho môi trường khác

Các runbook dưới đây dành cho phát triển và triển khai. Bản SQL nộp đồ án V30 dùng quy trình import rồi validate ở trên.

- [Flyway và seeder trên môi trường phát triển](local-flyway.md) cho các luồng bootstrap và nâng cấp cũ.
- [Batch và các lineage V14/V15/V23](BATCH_INTEGRATION_GUIDE.md) để phân biệt schema standalone và schema tích hợp.
- [Runbook triển khai](DEPLOYMENT.md) cho hạ tầng server và các bước nâng cấp có kiểm soát.
