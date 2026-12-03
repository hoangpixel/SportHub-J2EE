# Setup payOS — Booking J2EE

Bàn giao nhánh cá nhân **feat/booking-payment-review**. Booking/Payment/Voucher/Review đã chạy và kiểm thử trên MySQL8 Docker riêng với lineage Booking V1–V15 có sẵn. **Chưa nghiệm thu schema chung Spring Batch**; không áp V14/V15 Booking thử hoặc ứng viên V22 vào DB nhóm. V22 được giữ ngoài provider để hợp nhất sau khi shared contract được duyệt.

## Kênh và file cấu hình

Dùng kênh hiện có tại https://my.payos.vn → thông tin tích hợp: Client ID, API Key, Checksum Key. Một kênh nhận tiền chung; Owner/Staff không cần liên kết ngân hàng riêng. Doanh thu nội bộ không có nghĩa tiền đã chuyển cho từng Owner.

Backend tự đọc `sporthub-api/.env` khi chạy từ thư mục sporthub-api; CLI/JVM/OS ưu tiên cao hơn file. Chỉ placeholder được đưa lên Git:

```dotenv
PAYOS_ENABLED=false
PAYOS_CLIENT_ID=YOUR_CHANNEL_CLIENT_ID
PAYOS_API_KEY=YOUR_CHANNEL_API_KEY
PAYOS_CHECKSUM_KEY=YOUR_CHANNEL_CHECKSUM_KEY
PAYOS_RETURN_URL=http://localhost:5173/payment
PAYOS_CANCEL_URL=http://localhost:5173/payment
```

Điền khóa hợp lệ trong file riêng, bật PAYOS_ENABLED=true và restart khi đến lượt dùng kênh. Không đưa khóa xuống frontend, terminal output hoặc Git. Thiếu khóa/tắt provider không làm dừng các module khác, không fallback sang mock.

## Chạy bản Booking độc lập

Dùng MySQL8 local riêng và DB đã migrate đúng **Booking V15**. Không dùng DB V15 Batch hoặc V15 Venue thay thế. DB_URL/username/password/JWT_SECRET nằm trong .env riêng; JWT_SECRET là Base64 của ít nhất 32 byte ngẫu nhiên.

Ví dụ URL cho MySQL8 Docker riêng (cổng của máy mình là 13308):

```dotenv
DB_URL=jdbc:mysql://localhost:13308/sporthub_dev_booking_your_name?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC
DB_USERNAME=YOUR_PRIVATE_DATABASE_USER
DB_PASSWORD=YOUR_PRIVATE_DATABASE_PASSWORD
JWT_SECRET=YOUR_BASE64_SECRET
```

Nếu schema đã là Booking V15, chạy ngay bằng profile **runtime đã có sẵn**, không tạo profile/lineage mới:

```powershell
cd sporthub-api
mvn spring-boot:run '-Dspring-boot.run.profiles=runtime'
```

Profile này phục vụ schema Booking đã được migrate: Hibernate validate, migration/seed/mock tắt. Không coi đây là nghiệm thu chạy chung Batch. Đợt bàn giao đã chạy main thật, API và QR qua quy trình này.

Chỉ với schema Booking local mới do mình sở hữu: tạo schema rỗng trước, lấy UUID đúng server bằng SELECT @@server_uuid; sau đó một lần migrate có kiểm tra schema/UUID. Thay tên/UUID placeholder bằng giá trị đã xác minh:

```powershell
mvn spring-boot:run '-Dspring-boot.run.profiles=migrate' '-Dspring-boot.run.arguments=--sporthub.booking.parity-migration=true --sporthub.migration.enabled=true --sporthub.migration.schema=sporthub_dev_booking_your_name --sporthub.migration.server-uuid=YOUR_LOCAL_MYSQL_UUID'
```

Sau startup thành công, Ctrl+C rồi chạy runtime. Backup trước nâng DB có dữ liệu; không repair/baseline/clean/ddl-auto=update hoặc sửa history. Không chạy lệnh migrate Booking trên DB nhóm.

Frontend tại terminal khác từ repository root:

```powershell
cd sporthub-user
npm run dev
```

Dùng http://localhost:5173, backend localhost:8080. Nếu giữ .NET ở 5173, có thể dùng Vite 5174 và đặt `$env:FRONTEND_ORIGIN='http://localhost:5174'` trước khi chạy backend; PAYOS_RETURN_URL/CANCEL_URL trong file riêng cũng dùng cổng frontend đó. Không đổi callback kênh chỉ để đổi cổng UI.

## Webhook/tunnel và dùng chung với .NET

Route cố định: `/api/payments/payos/webhook`; backend không tự đăng ký/đổi webhook. Không có biến PAYOS_WEBHOOK_URL. Ví dụ với cloudflared đã có:

```powershell
cloudflared tunnel --url http://localhost:8080
```

URL kênh: `https://YOUR-TUNNEL.trycloudflare.com/api/payments/payos/webhook`. Tunnel đổi URL thì người quản lý kênh thống nhất lượt sử dụng trước khi cập nhật dashboard payOS. Không gọi confirm-webhook để kiểm read-only vì nó thay cấu hình.

Một kênh có một webhook: ghi URL cũ → người đang dùng kết thúc lượt → chuyển sang J2EE → kiểm thử → khôi phục URL cũ. Không ghi đè webhook .NET/đồng đội. Java dùng orderCode `[10^15,2×10^15)`; .NET đã đối chiếu tại 7f7cc24 dùng `[10^14,10^15)`. Mã hợp lệ không thuộc DB Java được ACK nhưng không xác nhận booking Java. Kiểm tra lại nếu .NET đổi cách sinh mã.

## Tạo QR và xác nhận

1. Customer chọn sân/ngày/slot, lấy quote server, áp voucher và tạo Booking.
2. Payment → Tạo QR payOS. Backend dùng số tiền đã lưu; reload/retry giữ cùng intent/orderCode/link. Không chuyển vào QR đã hết hạn.
3. Chỉ khi người dùng chủ động test tiền thật: kiểm tra người nhận, số tiền và hạn giữ chỗ rồi tự chuyển đúng QR. Return URL chỉ mở màn hình; webhook xác thực mới xác nhận Payment/Booking. UI polling mỗi 4 giây.
4. Dashboard lọc ngày/Venue; bảng doanh thu Court tính payment một lần dù nhiều slot, dùng Venue/Owner snapshot. Mock/pending không tính vào doanh thu thật. Khoản nhiều Court cũ không có allocation được ghi Chưa phân bổ.
5. Sai tiền/muộn/đã hủy/link sai chuyển đối soát; không mở lại sân. Refund requested chỉ là yêu cầu hoàn, không phải đã hoàn tiền; chưa có chứng từ thì không tự ghi REFUNDED.

API Customer: GET `/api/payments/payos/status` trả enabled; POST `/api/payments/payos/bookings/{id}` tạo/tái dùng link; GET cùng path đọc trạng thái đúng chủ booking.

## Kiểm thử và lỗi thường gặp

```powershell
cd sporthub-api
mvn test '-Dtest=PayosGatewayTest,PayosHttpIntegrationTest'
```

Các webhook fixture ký bằng key test chạy trên DB biệt lập, không phải chuyển khoản ngân hàng. Lượt bàn giao đã tạo QR/link thật 90.000đ qua API runtime và xác minh reuse/PENDING; không chuyển tiền, không thay webhook, chưa nghiệm thu callback ngân hàng/Live. QR cũ sẽ hết hạn; tạo Booking mới khi demo.

- Hibernate validate sai schema: kiểm tra đúng Booking V15; không ép kiểu/schema hoặc tắt guard để chạy DB chung.
- payOS chưa cấu hình: kiểm tra PAYOS_ENABLED/ba khóa trong file riêng và OS/JVM override; restart sau thay đổi .env.
- Tạo link timeout: giữ Booking và thử lại cùng Booking, không tự tạo mã thanh toán khác.
- Webhook 400: kiểm tra checksum/payload; không tắt chữ ký.
- Đã chuyển nhưng chưa xác nhận: kiểm tra tunnel/callback đúng lượt, orderCode/amount/deadline và cảnh báo đối soát; không xác nhận bằng query return URL.
- Owner/Staff 403: kiểm tra quyền persisted và Venue assignment; không đổi OwnerId từ frontend để vượt phạm vi.

Tài liệu chính thức: https://payos.vn/docs/api/ và https://payos.vn/docs/tich-hop-webhook/kiem-tra-du-lieu-voi-signature/.
