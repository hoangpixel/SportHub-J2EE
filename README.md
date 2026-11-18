# SportHub-J2EE — hướng dẫn chạy dự án cho nhóm

> Checkpoint 18/11/2026: Support Email Phase 1 đã DONE offline (backend 245 PASS/3 skipped); Forgot Password frontend 66 PASS, browser mock QA 32 PASS. Xem [Support report](docs/audits/support-email-notifications-phase1-report.md) và [browser QA](docs/audits/email-password-reset-browser-qa-20261118.md). Các mục tiến độ cũ bên dưới được giữ theo lịch sử. Stage C2 vẫn BLOCKED/tạm hoãn; giữ cả PASSWORD_RESET_ENABLED và SUPPORT_EMAIL_ENABLED=false. Không khởi động backend/seeders để thử schema. Local evidence, backup/schema snapshots và C2 controller experiment không nằm trong checkpoint source; thiếu các link evidence local không có nghĩa đã nghiệm thu MySQL/Gmail.

Backend Java 21 / Spring Boot 3.2.5, MySQL và frontend React/Vite. Hướng dẫn dành cho Windows PowerShell 5.1 + VS Code, nhánh `feat/email-notifications`.

**Trước khi chạy:** database và `.env` của mỗi máy phải được chủ máy xác minh. Hiện Forgot Password đã có code/tests, nhưng MySQL acceptance và Gmail OTP end-to-end chưa hoàn tất. Không trỏ nhánh Email vào database Rank Seasons rồi mặc định chúng tương thích. Không khởi động backend để “thử schema”: startup seeders có thể ghi dữ liệu.

## 1. Chuẩn bị môi trường

| Công cụ | Yêu cầu theo repository |
|---|---|
| JDK | **21**, theo `sporthub-api/pom.xml`; VS Code Java runtime và Maven phải cùng dùng JDK phù hợp |
| Maven | Cài Maven và thêm `bin` vào PATH; dùng `mvn` trong các lệnh bên dưới |
| Node.js/npm | `sporthub-user/package.json` **chưa khai báo engines hoặc pin phiên bản Node**. Chọn Node/npm tương thích dependencies trong `package-lock.json`, không coi phiên bản của máy một thành viên là yêu cầu dự án |
| MySQL Server | 8.x; migration Password Reset yêu cầu **8.0.16+ có CHECK được enforce**, đồng thời phải đạt preflight types/schema |
| MySQL Workbench | Tùy chọn, tiện kiểm tra metadata và chạy migration đã duyệt |
| IDE | VS Code với Java Extension Pack hoặc IDE tương đương |
| Git | Để clone và xem branch/diff |
| Gmail | Chỉ cần App Password khi được phép gửi thử SMTP/OTP thật |

Mở PowerShell và kiểm tra:

```powershell
java -version
mvn -version
node --version
npm --version
git --version
$PSVersionTable.PSVersion
```

`mvn -version` phải báo Java 21; cài JDK chưa đủ nếu PATH/JAVA_HOME của Maven vẫn trỏ bản khác. Nếu npm báo `EBADENGINE`, xem `engines` của dependency đã resolve/lockfile và chọn runtime phù hợp. Không sửa package versions/lockfiles chỉ để ép máy cũ chạy.

## 2. Clone và cấu trúc thư mục

```powershell
git clone https://github.com/hoangpixel/SportHub-J2EE.git
cd SportHub-J2EE
git status --short
git branch --show-current
```

Chọn branch được nhóm giao. Không checkout/reset khi còn thay đổi chưa lưu; liên hệ người phụ trách nếu branch feature chưa có trên remote.

```text
SportHub-J2EE/
├── sporthub-api/                 # Backend, pom.xml, .env backend
├── sporthub-user/                # Frontend, package.json, .env frontend
└── docs/
    ├── database/
    │   ├── sporthub.dbml         # Sơ đồ logical, không phải core bootstrap SQL
    │   └── migrations/           # SQL và README preflight/recovery theo module
    └── audits/                  # Evidence và trạng thái đã/chưa kiểm chứng
```

Mỗi khối lệnh dưới ghi rõ thư mục. Có thể mở **hai terminal** trong VS Code: một ở `sporthub-api`, một ở `sporthub-user`. `SporthubApiApplication.main()` gọi dotenv-java trước Spring; nó tìm `.env` theo **working directory**, không mặc nhiên theo vị trí pom.xml. Chạy `mvn -f sporthub-api/pom.xml ...` từ root không bảo đảm runtime đọc đúng `.env` backend.

## 3. Backend `.env`

Từ root repository:

```powershell
cd sporthub-api
if (Test-Path -LiteralPath .env) {
    Write-Output 'Đã có .env: giữ nguyên, tự kiểm tra trong editor; không ghi đè.'
} else {
    Copy-Item -LiteralPath .env.example -Destination .env
}
```

Điền bằng editor local. Không chạy `Get-Content .env`, không chụp màn hình/paste secrets vào chat, không dùng `git add -f` cho `.env`. Các giá trị mẫu trong `.env.example` không phải credential chạy được.

| Biến | Mức cần thiết | Ý nghĩa/hành vi thật |
|---|---|---|
| `DB_URL` | REQUIRED cho setup đã review | JDBC URL của schema được owner duyệt. Source có fallback local `sporthub_hoang_rank_history_dev`, **không có nghĩa đó là database testing an toàn hoặc runtime hiện tại** |
| `DB_USERNAME` | REQUIRED cho DB connection | Tài khoản MySQL có quyền phù hợp; source default `root`, nhóm có thể dùng user development riêng |
| `DB_PASSWORD` | REQUIRED để resolve cấu hình | Không có default trong properties; điền theo tài khoản DB đã được cấp, không chia sẻ password |
| `JWT_SECRET` | REQUIRED cho Auth | Base64 key ngẫu nhiên, decode tối thiểu 32 bytes; xem mục 4 |
| `JWT_EXPIRATION` | OPTIONAL | Mặc định `86400000` **milliseconds**, tương đương 24 giờ |
| `AZURE_STORAGE_CONNECTION_STRING` | FEATURE-SPECIFIC, **khai báo key rõ ràng, có thể blank** | Blank tắt Azure client bean; nonblank phải là connection string hợp lệ. Properties tham chiếu biến không có default; upload ảnh không hoạt động khi blank. Không để placeholder nonblank khiến builder lỗi |
| `AZURE_STORAGE_CONTAINER` | OPTIONAL | Mặc định `sporthub-images` |
| `GOOGLE_CLIENT_ID` | FEATURE-SPECIFIC | Web client ID cho backend Google verification; blank thì không sử dụng Google Login, local login vẫn riêng |
| `MAIL_USERNAME` | FEATURE-SPECIFIC | Account gửi SMTP; là From của thư, không nhận From từ người dùng |
| `MAIL_APP_PASSWORD` | FEATURE-SPECIFIC | Google App Password của account gửi; để trống không ngăn Mail bean startup, nhưng gửi thư sẽ fail configuration |
| `PASSWORD_RESET_HMAC_SECRET` | FEATURE-SPECIFIC | Secret riêng Base64 >=32 random bytes cho OTP/destination/rate keys |
| `PASSWORD_RESET_ENABLED` | FEATURE FLAG | Giữ **false** cho tới schema, key, SMTP và quyền thử nghiệm đã sẵn sàng; mặc định false. Disabled/missing key làm Forgot Password trả 503 chung |

Các biến Spring ở trên khớp [application.properties](sporthub-api/src/main/resources/application.properties). Dotenv không ghi đè key đã có trong JVM System properties hoặc process environment. Khi đổi `.env`, phải restart process; cấu hình từ IDE/environment có thể vẫn ưu tiên hơn file.

Không đặt Gmail App Password, JWT/HMAC secret hoặc DB password vào biến frontend `VITE_*`: các biến đó có thể được đóng gói vào JavaScript công khai.

## 4. Tạo `JWT_SECRET` bằng PowerShell 5.1

[JwtService](sporthub-api/src/main/java/com/sporthub/security/JwtService.java) dùng `Decoders.BASE64.decode()` rồi `Keys.hmacShaKeyFor()`: cần Base64 của key HMAC **ít nhất 256 bit / 32 bytes**. Không đổi implementation JWT để phù hợp một chuỗi mẫu.

Chỉ chạy khối dưới trong terminal cá nhân, không có transcript/ghi hình/log CI. Kết quả là **secret mới của bạn**, không gửi lại cho nhóm/agent. Nếu có lỗi ở bất kỳ dòng nào, dừng; không tiếp tục dùng byte array chưa được RNG điền.

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $rng.GetBytes($bytes)
    $jwtSecret = [Convert]::ToBase64String($bytes)
    Write-Output $jwtSecret
} finally {
    $rng.Dispose()
    [Array]::Clear($bytes, 0, $bytes.Length)
}
```

Tự sao chép vào `.env`, thay placeholder:

```dotenv
JWT_SECRET=your_generated_base64_jwt_secret
```

JWT secret dùng ký/xác thực JWT, không dùng chung với HMAC reset hoặc Gmail password. Không dùng chuỗi ví dụ, chuỗi lặp toàn chữ A hoặc key cố định chia sẻ trên Git. Các instance của cùng hệ thống phải dùng key theo chính sách chung. Hiện không có multi-key rotation: thay JWT secret sẽ làm JWT ký bằng key cũ không còn xác thực.

## 5. Tạo `PASSWORD_RESET_HMAC_SECRET`

Chạy **một lần sinh mới độc lập**, không sao chép kết quả JWT:

```powershell
$bytes = New-Object byte[] 32
$rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $rng.GetBytes($bytes)
    $hmacSecret = [Convert]::ToBase64String($bytes)
    Write-Output $hmacSecret
} finally {
    $rng.Dispose()
    [Array]::Clear($bytes, 0, $bytes.Length)
}
```

Tự điền vào `.env` local; chưa bật feature chỉ vì vừa tạo key:

```dotenv
PASSWORD_RESET_HMAC_SECRET=your_generated_base64_hmac_secret
PASSWORD_RESET_ENABLED=false
```

Đây là key server bảo vệ OTP bằng HMAC, **không phải OTP sáu số gửi qua mail**. Source [PasswordResetCrypto](sporthub-api/src/main/java/com/sporthub/service/password/PasswordResetCrypto.java) yêu cầu Base64 decode >=32 bytes. Phải sinh bằng CSPRNG, không tái dùng JWT secret/Gmail App Password. Không tự xoay key: OTP/destination binding của grant đang có có thể mất hiệu lực và namespace rate-limit thay đổi; các backend instance phải đồng bộ theo kế hoạch triển khai.

**Lỗi PowerShell 5.1 từng gặp:** `[RandomNumberGenerator]::Fill()` không có trên một số runtime .NET Framework. Dùng `Create().GetBytes()` như trên, theo [API Microsoft](https://learn.microsoft.com/en-us/dotnet/api/system.security.cryptography.randomnumbergenerator.create?view=netframework-4.8.1). Nếu Fill lỗi nhưng vẫn Base64 byte array toàn zero, có thể nhận **`AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=` — KHÔNG AN TOÀN, TUYỆT ĐỐI KHÔNG DÙNG**. Chuỗi này chỉ minh họa lỗi, không phải key để sao chép. Decoded length đúng chưa chứng minh entropy tốt; code hiện kiểm tra length, không chứng minh key được sinh an toàn.

### Kiểm tra Base64/decoded length mà không in lại key

Khối sau yêu cầu nhập kín key do chính bạn quản lý; **không đọc `.env`**. Dùng cho cả JWT/HMAC. Không gửi key cho agent để kiểm tra.

```powershell
$keyInput = Read-Host 'Dán key Base64 cần kiểm tra (input bị ẩn)' -AsSecureString
$keyPointer = [IntPtr]::Zero
$decoded = $null
try {
    $keyPointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($keyInput)
    $decoded = [Convert]::FromBase64String(
        [Runtime.InteropServices.Marshal]::PtrToStringBSTR($keyPointer))
    if ($decoded.Length -lt 32) { throw 'Key decode ngắn hơn 32 bytes.' }
    if (@($decoded | Where-Object { $_ -ne 0 }).Count -eq 0) {
        throw 'Key toàn zero: không được sử dụng.'
    }
    Write-Output ('Đạt kiểm tra hình thức: {0} bytes, không toàn zero. Vẫn phải dùng key do CSPRNG sinh.' -f $decoded.Length)
} catch {
    Write-Output 'Key không đạt kiểm tra. Không sử dụng; tự sinh key mới an toàn.'
} finally {
    if ($keyPointer -ne [IntPtr]::Zero) {
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($keyPointer)
    }
    if ($null -ne $decoded) { [Array]::Clear($decoded, 0, $decoded.Length) }
    $keyInput.Dispose()
}
```

Sau khi lưu key an toàn, đóng terminal cá nhân để không giữ các biến sinh key lâu hơn cần thiết. Không dùng terminal output làm audit artifact.

## 6. Gmail SMTP cho người được phép gửi thử

1. Đăng nhập Gmail dùng gửi thư, bật xác minh 2 bước.
2. Mở mục App Passwords, tạo password nếu account đủ điều kiện. Một số account tổ chức/chế độ bảo mật không có tùy chọn này; xem [Google hướng dẫn](https://support.google.com/accounts/answer/185833?hl=vi).
3. Sao chép App Password 16 ký tự, bỏ khoảng cách chia nhóm hiển thị; lưu local:

```dotenv
MAIL_USERNAME=your_sporthub_email@gmail.com
MAIL_APP_PASSWORD=your_16_character_app_password
```

App Password khác mật khẩu đăng nhập Gmail; không chia sẻ qua chat nhóm. Source dùng `smtp.gmail.com:587`, authentication + STARTTLS **required**, UTF-8, timeout 5 giây, debug tắt. Không bật SMTP debug với account thật.

Mail có thể vào Spam; server chấp nhận thư không bảo đảm Inbox delivery. [Smoke test Phase 1](docs/audits/email-notifications-phase1-report.md#6-smoke-test-gmail-thủ-công--chỉ-khi-owner-chủ-động-opt-in) chỉ chạy khi owner chủ động opt-in và kiểm soát địa chỉ nhận. Default tests không gửi mail thật; không bật smoke flags trong CI.

## 7. Database: cài mới và nâng cấp khác nhau

### Tình trạng và lựa chọn test schema

Owner đã chọn **`sporthub_j2ee_email_testing`** riêng cho Email/Password Reset để tránh ghi vào database `sporthub_j2ee_testing` đã dùng Rank Seasons. **Stage A đã import core vào schema Email hiện hữu trên localhost:3306/MySQL 8.0.46 sau approval cuối**: 24 bảng/220 cột/47 FK, cả 24 bảng có 0 dòng; không CREATE DATABASE. Xem [audit/evidence Stage A](docs/audits/email-notifications-schema-baseline-report.md) và [kế hoạch các bước tiếp theo cần duyệt](docs/plans/email-password-reset-mysql-acceptance-plan.md). **Chưa chạy Password Reset migration; Stage B1/B2 đã nghiệm thu, xem trạng thái dưới**, không tự đổi DB_URL.

[Stage B](docs/audits/email-notifications-stage-b-readiness-report.md) đã DONE/PASS: backup schema-only và restore vào schema cô lập đã kiểm chứng, restoreVerified=true chỉ cho 24 bảng core rỗng. Không suy ra dữ liệu người dùng hoặc Password Reset hoạt động từ kết quả này.

Migration [20261116_password_reset.sql](docs/database/migrations/20261116_password_reset.sql) đã được chuẩn bị lại ở **Stage C1**, chỉ nhận exact Email target, UUID và baseline rỗng; không có target Rank Seasons trong guard. Chỉ có một artifact canonical, kèm diff/provenance. **C2 đã được phê duyệt có điều kiện nhưng đang BLOCKED trước DDL:** preflight và stop-on-error PASS, chưa chứng minh auto-reconnect-disabled ở client. [Báo cáo C2 mục 10](docs/audits/email-notifications-stage-c-readiness-report.md) ghi evidence và gate client còn thiếu. Chưa đặt ACK/chạy migration; không tự sửa artifact hoặc repair/rerun để vượt gate.

Core baseline đã được đối chiếu offline và **nghiệm thu import live Stage A** với 2.948 semantic definition checks không mismatch. Vẫn thiếu credential_version và hai bảng reset cho current mapping; Support/Rank historical drift được giữ nguyên. **Chưa chạy whole-app Hibernate validate hoặc Password Reset MySQL acceptance**; không chạy lại artifact lên schema đã có object. DBML là logical ERD, không thay physical schema evidence. Các migration Rank/History cũ vẫn bị xóa có chủ ý; đừng tự khôi phục hoặc bỏ qua lỗi để boot. Không copy dữ liệu người dùng thật/Rank Seasons để tạo demo.

### Quy trình cài mới

1. Cùng maintainer chọn exact server/schema riêng được duyệt và baseline core phù hợp branch. Việc tạo database/clone/import cần approval riêng, không phải bước mặc định được cấp quyền bởi README.
2. Owner có thể export **Dump Structure Only** trong Workbench từ nguồn đã được phép. Review file trước import: tên schema/USE, DROP, constraints/types và không có INSERT/data. Không import nhầm default target; không coi export DBML là baseline đã kiểm chứng.
3. Chỉ import vào target trống đã duyệt, không ghi đè schema/data đang có. Đối chiếu Entity physical schema và lịch sử migration, rồi đi qua quy trình nâng cấp bên dưới. Nếu không có baseline, dừng và báo maintainer thay vì `ddl-auto=create/update`.

### Quy trình nâng cấp schema hiện hữu

1. Trong Workbench chọn schema bằng UI và chạy [preflight chỉ đọc](docs/database/migrations/20261116_password_reset_preflight_readonly.sql). Kiểm tra `DATABASE()`, server/port, version, engine, core tables, column types, PK/FK/index/CHECK, active sessions/transactions. Không post password hashes/data rows hoặc secrets.
2. Xác minh core + Auth/Support schema trước Password Reset. [20261104_google_support.sql](docs/database/migrations/20261104_google_support.sql) là script **một lần**, cần users/support/venues/tournaments core và bổ sung user_auth_providers/support fields/tables; không chạy lại mù nếu đã có. [20261104_google_password_nullable.sql](docs/database/migrations/20261104_google_password_nullable.sql) chỉ sửa nullability của password_hash khi cần. Dừng nếu metadata khác, không chỉnh migration lịch sử để ép pass.
3. Password Reset cần users PK signed BIGINT, password_hash VARCHAR(255) nullable, core schema tương thích toàn bộ Entity. Đọc [runbook Password Reset](docs/database/migrations/20261116_password_reset_README.md), xác minh target guard trước khi lập kế hoạch apply.
4. **Trước DDL/DML:** owner duyệt exact source/target/tác động, dừng writers/ddl-auto; backup + checksum + restore rehearsal trên clone được duyệt; ghi baseline counts/digests an toàn. Không dùng acknowledgment string thay bằng chứng restore thật. Không tạo clone/restore/migrate khi chưa được phép.
5. Sau migration đã được phê duyệt: đối chiếu SHOW CREATE/full CHECK expressions/ENFORCED, UNIQUE/FK/index/default/nullability, users/password/provider preservation; kiểm tra controlled refusal khi rerun; native fixture constraints/concurrency cần approval DML/runtime riêng với ownership rõ ràng.
6. Khởi tạo **Hibernate-only validate** đã kiểm soát, không gọi main/seeders để giả kiểm tra read-only. Main chỉ khởi động sau các gates vì seeders có thể ghi. Metadata match không thay thế constraint DML/concurrency tests. MySQL acceptance hiện vẫn pending.

`spring.jpa.hibernate.ddl-auto=validate` phát hiện thiếu/sai schema thay vì tự ALTER. Nó không tạo các tables reset ngay cả khi feature false; schema phải đầy đủ trước startup. Không đổi thành update/create để che mismatch. Không chạy SQL DROP/TRUNCATE/reset dữ liệu như một bước setup. Recovery/partial DDL và việc không hạ credential version được mô tả trong runbook.

## 8. Chạy backend

Chỉ thực hiện startup sau khi schema và connection đã duyệt. **Startup có seeders** cho roles/permissions/demo/admin/time slots; không khởi động trên production/shared Rank Seasons để dò schema. Seeders legacy có account demo/credential mặc định và log, chỉ phù hợp môi trường development được kiểm soát; chưa harden deployment production trong lượt docs này.

Terminal ở `SportHub-J2EE/sporthub-api`:

```powershell
mvn -B -ntp clean verify
mvn spring-boot:run
```

Nếu cần về đúng thư mục từ root: `cd sporthub-api`. Trong VS Code Run/Debug, chọn `SporthubApiApplication` và đặt working directory đúng thư mục API. Đừng vừa chạy Maven server vừa chạy IDE server trùng port.

Backend mặc định port **8080**, Swagger tại `http://localhost:8080/swagger-ui/index.html` và OpenAPI tại `http://localhost:8080/v3/api-docs`. Đây là URL theo cấu hình mặc định, không phải evidence server đang chạy trên máy bạn. `mvn clean verify` dùng H2/mock theo suite hiện có, SMTP smoke/MySQL tests opt-in không bật mặc định; tests không tự dùng main để load real `.env`.

Nếu sandbox/IDE lỗi JDK ZipFS AccessDenied, ghi log đã che thông tin và chạy lại Maven trên terminal máy owner với JDK 21, không bỏ tests. Nếu Maven tìm local repo sai, kiểm tra Maven user settings/JAVA_HOME, không hardcode thư mục của một thành viên vào project.

## 9. Chạy frontend

Terminal mới từ root `SportHub-J2EE`:

```powershell
cd sporthub-user
if (-not (Test-Path -LiteralPath .env)) {
    Copy-Item -LiteralPath .env.example -Destination .env
}
npm ci
npm run dev
```

Có **package-lock.json** và cả pnpm-lock.yaml; hướng dẫn này chọn npm với package-lock, không trộn package managers hoặc tự sửa cả hai lockfiles. `npm ci` dùng dependency lock đã có; nếu lock không khớp package.json, báo maintainer, không âm thầm bỏ lockfile. `npm install` chỉ khi nhóm chủ động cập nhật dependencies/lockfile.

Frontend thường ở `http://localhost:5173` (xem URL Vite in ra; port có thể đổi nếu đang bận). Backend CORS hiện cho `http://localhost:5173`; cần cấu hình có chủ đích nếu đổi origin.

| Biến frontend | Source dùng |
|---|---|
| `VITE_API_BASE_URL` | Axios REST base URL, mặc định `http://localhost:8080/api` |
| `VITE_API_URL` | supportSocket hiện dùng riêng, mặc định cùng URL API; cấu hình giống REST khi đổi backend host |
| `VITE_GOOGLE_CLIENT_ID` | Public Google Web client ID; dùng đúng cùng OAuth client được backend chấp nhận |

Giữ cả hai URL đồng bộ cho tới khi nhóm chủ động hợp nhất config. VITE_GOOGLE_CLIENT_ID là public client ID, **không phải client secret**. Không đặt bất kỳ DB/JWT/HMAC/Gmail secret vào frontend. Đổi `.env` frontend cần restart Vite/rebuild.

Kiểm tra từ `sporthub-user`:

```powershell
npm test
npm run build
```

## 10. Kiểm thử Forgot Password có chủ đích

Chỉ thử thật khi **MySQL acceptance đã đạt**, schema/key/SMTP sẵn sàng và owner bật `PASSWORD_RESET_ENABLED=true`. Các thao tác request có thể gửi thư thật; dùng mailbox do bạn kiểm soát và được phép gửi tới, không dùng user thật để thử hàng loạt.

1. Tạo local-password account test với email do bạn kiểm soát; giữ một JWT test cũ trong công cụ riêng nếu cần kiểm revocation, không paste/log token.
2. Vào Login → **Forgot Your Password?** → nhập email đã đăng ký.
3. Request trả generic, không xác nhận account tồn tại hay email đã gửi. Kiểm tra Inbox/Spam.
4. Nhập OTP sáu số trong **5 phút**; sai tối đa 5 lần/challenge, resend tối thiểu **60 giây**. Chỉ challenge/mã mới nhất có hiệu lực. Có quota account/email/IP; request throttled vẫn có generic response.
5. Verify xong đặt password mới và confirmation; grant chỉ tồn tại 5 phút, dùng một lần. Không có JWT đăng nhập tự cấp.
6. Quay lại Login: password mới phải dùng được, password cũ phải bị từ chối.
7. JWT trước reset gọi protected API phải bị 401 sau lần kiểm tra credential version mới; login mới lấy JWT mới. Request/frame đã vượt check trước commit không bị “thu hồi ngược”.

Google-only (`password_hash=NULL`) không dùng để test reset local password; tiếp tục Google Login. Không post OTP/reset grant/password/JWT hoặc screenshot có secrets lên GitHub/chat. Không bật SMTP smoke/OTP sending trong default CI. Xem [audit Phase 2](docs/audits/email-notifications-phase2-report.md) để biết giới hạn queue, proxy/rate limits, token revocation và live acceptance chưa chạy.

## 11. Troubleshooting

| Hiện tượng | Kiểm tra/xử lý an toàn |
|---|---|
| Không đọc được `.env` | Xem working directory của process/IDE, file là `.env` chứ không `.env.txt`, restart; kiểm tra key tồn tại bằng editor local, không in file |
| Thiếu biến môi trường/placeholder | Đối chiếu bảng mục 3; biến required phải được khai báo, Azure không dùng đặt blank; kiểm tra override của IDE/process |
| JWT Base64 sai/key ngắn | Sinh lại bằng Create/GetBytes; decoded length >=32 và không toàn zero; không gửi key cho người khác |
| HMAC chưa cấu hình/sai format | Tự kiểm tra bằng input kín ở mục 5; không dùng placeholder/zero bytes, không tái dùng JWT key |
| `PASSWORD_RESET_ENABLED=false` | Forgot Password trả 503 là dự kiến; chỉ bật sau migration/key/SMTP/approval |
| Hibernate validate thiếu table/column | Dừng startup, lấy metadata, review core/migration order; không đổi thành update/create để chữa lỗi |
| MySQL access denied/connection refused | Owner kiểm tra service/host/port/user quyền và schema; không gửi password hoặc mở production connection để thử |
| Gmail AUTHENTICATION | Kiểm tra App Password, account, 2-step/eligibility; đừng dùng mật khẩu Gmail thường hoặc raw SMTP transcript |
| SMTP CONNECTION/timeout | Kiểm tra network/firewall/STARTTLS/port 587; kiểm tra inbox trước retry vì gửi có thể không chắc chắn |
| Mail vào Spam | Kiểm tra Spam và sender; SMTP accepted không bảo đảm Inbox. Không tăng resend để “thử cho tới khi vào Inbox” |
| OTP hết hạn | Yêu cầu mã mới sau cooldown; mã cũ/challenge cũ không dùng lại được |
| Sai OTP quá 5 lần | Challenge bị revoke; không sửa attempts bằng SQL để test tiếp |
| Resend chưa đủ 60 giây/quota giờ | Chờ backend window; countdown frontend không thay giới hạn server |
| JWT cũ 401 sau reset | Hành vi đúng của credential version; đăng nhập lại, không hạ version để token cũ sống lại |
| Azure upload chưa dùng được | Blank config chỉ cho phép bỏ qua Azure khi startup; muốn upload phải cấu hình storage đúng |
| Google Login chưa hoạt động | Kiểm tra hai public client IDs, authorized origins và provider setup; không dùng HMAC/Gmail secret ở VITE_* |

Ví dụ lỗi an toàn để gửi nhóm: `Hibernate validation: missing column users.credential_version` hoặc `Outbound email failed: AUTHENTICATION`. Che host/schema/email khi cần; không gửi toàn bộ `.env`, Authorization header, OTP body, password, provider exception hoặc connection string chứa credential.

## 12. Checklist onboarding

- [ ] Clone đúng repo, chọn branch được giao, giữ worktree cá nhân.
- [ ] Java 21/Maven/Node/npm/Git được nhận diện; kiểm tra runtime dependencies.
- [ ] Copy backend `.env.example` nếu chưa có; không overwrite `.env` cũ.
- [ ] Tự sinh JWT_SECRET và HMAC_SECRET độc lập bằng PowerShell 5.1, kiểm tra hình thức kín.
- [ ] Owner chốt DB target/baseline, backup/restore/preflight và migration order; chưa có approval thì dừng thao tác DB.
- [ ] Apply migrations đã duyệt, đối soát constraints/data và Hibernate validate; không dùng update/create làm bootstrap.
- [ ] Nếu được phép gửi thử, cấu hình Gmail App Password; giữ reset flag false cho tới gates đạt.
- [ ] Cấu hình public frontend variables, npm ci, kiểm tra CORS/URL.
- [ ] Chạy backend/frontend từ đúng thư mục, hiểu startup seeders có ghi dữ liệu.
- [ ] Maven clean verify, frontend tests/build; phân biệt PASS/SKIPPED/BLOCKED.
- [ ] Test Auth/Google Login và Forgot Password trên account/mailbox test phù hợp, không chia sẻ secrets.

Trạng thái MySQL/deployment mới nhất: [audit Phase 2.5](docs/audits/email-notifications-phase2-5-report.md). **Chưa bắt đầu Phase 3 Support Email Notification.**
