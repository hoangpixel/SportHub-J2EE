# SportHub J2EE

SportHub kết nối người chơi với các cơ sở thể thao và hỗ trợ vận hành từ đặt sân đến tổ chức giải đấu. Nhánh tích hợp hiện tại sử dụng schema Flyway V30. Bộ dữ liệu nộp đồ án hỗ trợ chạy và trình diễn trên máy local.

| Nhóm người dùng | Phạm vi chính |
|---|---|
| **User** | Tìm cơ sở và sân, đặt sân, thanh toán, tham gia Open Play, quản lý đội và đăng ký giải. |
| **Admin** | Quản trị người dùng, cơ sở, giải đấu, mùa xếp hạng, giao dịch, hoàn tiền và hỗ trợ khách hàng. |
| **Owner** | Quản lý cơ sở, lịch sân, hợp đồng và nhân viên của mình. |
| **Staff** | Vận hành sân, booking, trận đấu và hỗ trợ khách hàng theo cơ sở được phân công và quyền được cấp. |

## Chức năng

| Nhóm | Chức năng đã triển khai |
|---|---|
| Tài khoản | Đăng ký, đăng nhập bằng tài khoản hoặc Google khi đã cấu hình, xác thực JWT và phân quyền User, Admin, Owner, Staff. |
| Cơ sở và đặt sân | Tìm cơ sở theo tên hoặc bản đồ, xem chi tiết sân, quản lý lịch sân, đặt sân và đánh giá. |
| Giao dịch | Áp dụng voucher, thanh toán qua PayOS, xem lịch sử thanh toán, hủy đặt sân và xử lý hoàn tiền thủ công có đối soát. |
| Cộng đồng và thi đấu | Tạo hoặc tham gia Open Play để tìm người chơi, quản lý đội và đội hình, đăng ký giải, xem vòng bảng, nhánh đấu và kết quả, quản lý lịch và điều hành trận đấu. |
| Xếp hạng | Quản lý mùa, xem bảng xếp hạng và Elo hiện tại, xem biến động Elo trong lịch sử trận cá nhân khi có dữ liệu. |
| Vận hành | Quản lý hợp đồng cơ sở và hợp đồng nhân viên, phân công người vận hành. |
| Hỗ trợ | Nhắn tin realtime, quản lý hội thoại hỗ trợ và xóa hội thoại theo từng tài khoản. SMTP phục vụ thông báo hỗ trợ và OTP đặt lại mật khẩu khi dịch vụ tương ứng được bật. |

## Kiến trúc và công nghệ

Frontend **React 19** gọi REST API qua Axios và nhận cập nhật hỗ trợ qua STOMP. Backend **Java 21 / Spring Boot 3.2.5** kiểm tra quyền bằng Spring Security và JWT (JJWT 0.12.5). Controller nhận request và trả DTO, service xử lý nghiệp vụ, repository dùng Spring Data JPA và Hibernate 6.4.4.Final để lưu các entity vào MySQL. Flyway 9.22.3 quản lý schema, Spring Batch chạy các job có chủ đích.

| Thành phần | Công nghệ |
|---|---|
| Frontend | Vite 8.3.5, React 19.3.0, Tailwind CSS 4.3.3, Base UI 1.8.0, các component theo shadcn/ui, Lucide và Recharts. |
| Dữ liệu | MySQL 8.0.46 dùng để kiểm chứng bộ demo V30. |
| Tích hợp | PayOS, Mapbox GL JS 3, Google Sign-In, Gmail SMTP qua Spring Mail và Azure Blob Storage cho tải ảnh. |
| Build và hạ tầng | Maven Wrapper, Docker, GitHub Actions. Repository có cấu hình triển khai backend trên AWS EC2 qua Nginx và frontend trên Vercel. V30 hiện được xác minh trên local/QA, chưa deploy production. |

```text
SportHub-J2EE/
├── sporthub-api/           # REST API, bảo mật, nghiệp vụ và Spring Batch
│   └── src/main/resources/  # Cấu hình ứng dụng và các thư mục migration Flyway
├── sporthub-user/          # React cho User và trang quản trị
│   └── src/                # Admin, User, component dùng chung và client API
├── docs/                  # Thiết lập, schema và hướng dẫn triển khai
├── deploy/                # Mẫu cấu hình runtime và Nginx
└── .github/workflows/      # CI kiểm thử và đóng gói backend
```

## Database demo V30

Bản restore đã xác minh **30/30 migration thành công, 104 bảng, 115 trigger, 1 view và 222 khóa ngoại**. File `SportHub_J2EE_Submission.sql` được cung cấp riêng trong bộ nộp đồ án. Git chứa migration và source ứng dụng.

## Chạy trên Windows

1. Cài **Git, JDK 21, MySQL 8.0.46** và **Node.js 22.12+ trong dòng 22 hoặc Node.js 24** kèm npm. Dùng MySQL Workbench hoặc CLI để import. Backend dùng Maven Wrapper có sẵn.
2. Clone repository và chọn nhánh tích hợp V30.

   ```powershell
   git clone --branch feat/cloud-v28-refund-integration https://github.com/hoangpixel/SportHub-J2EE.git
   cd SportHub-J2EE
   git rev-parse HEAD
   ```

   Khi bộ nộp đi kèm một SHA cụ thể, checkout SHA đó để tái lập đúng bản demo. Đối chiếu bản source với hướng dẫn đi kèm file SQL và checksum migration.
3. Tạo schema MySQL mới, import `SportHub_J2EE_Submission.sql`, rồi kiểm tra `flyway_schema_history`.
4. Tạo `sporthub-api/.env` theo mẫu, sinh JWT secret riêng và chạy Maven Wrapper ở chế độ validate-only với Batch và team-rank. Cấu hình demo tắt seeder, PayOS, email thật và reset mật khẩu qua email.
5. Cấu hình URL API trong `sporthub-user/.env.local`. Từ `sporthub-user` chạy `npm ci` rồi `npm run dev -- --host localhost --port 5173 --strictPort`.
6. Mở [SportHub local](http://localhost:5173). Kiểm tra log backend có `Successfully validated 30 migrations` và ứng dụng đã khởi động ở cổng 8080.

Xem [hướng dẫn thiết lập V30](docs/TEAM_SETUP_J2EE.md) để lấy mẫu `.env`, lệnh backend đầy đủ, phương án quyền MySQL và cách xử lý lỗi.

## Tài khoản demo local

| Vai trò | Username |
|---|---|
| Admin | `admin01` |
| Owner | `owner01` |
| Staff | `staff01` |
| User | `user01` đến `user20` |

Email theo dạng `<username>@example.com`. Mật khẩu chung của **23 tài khoản demo ACTIVE** là `12345678`. Các thông tin này chỉ dành cho database demo cung cấp riêng. Database có **45 bản ghi tài khoản**, gồm 22 bản ghi được giữ để bảo toàn lịch sử và liên kết dữ liệu.

## Kiểm thử và triển khai

- Backend, từ `sporthub-api`: `.\mvnw.cmd -B test` và `.\mvnw.cmd -B package`. Dùng datasource test cô lập khi chạy các kiểm thử cần database.
- Frontend, từ `sporthub-user`: `npm ci`, `npm test` và `npm run build`.
- [SportHub CI](.github/workflows/ci.yml) chạy Maven test và đóng gói backend trên Ubuntu với Java 21 cho các nhánh và pull request được cấu hình. Quy trình này dừng ở bước kiểm thử và đóng gói. Xem [runbook triển khai](docs/DEPLOYMENT.md) để biết cấu hình hạ tầng AWS EC2 và Vercel.
