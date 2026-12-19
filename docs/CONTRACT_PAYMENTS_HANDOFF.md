# Hợp đồng và thanh toán — bàn giao J2EE

Triển khai trên `D:\J2EE\SportHub-J2EE`. Tham chiếu các controller Billing, ReceivingAccounts, Staff của SportHub .NET tại `D:\NET\SportHub`. Không thay đổi thanh toán booking/payOS của khách.

## Chức năng

- Gói nền tảng bật/tắt; Owner chỉ thấy gói đang mở, Admin vẫn sửa được gói đã tắt. Giá, điều khoản, hạn mức và tên gói được lưu theo hợp đồng.
- Duyệt hợp đồng tạo hóa đơn đầu tiên cùng transaction. Duyệt lại bị từ chối, không sinh thêm hóa đơn. Các kỳ tiếp theo nối tiếp kỳ trước, không chồng kỳ hoặc vượt ngày kết thúc hợp đồng.
- Hóa đơn có hạn thanh toán và mã `SHPHI{id}`. Owner xem chi tiết, tạo hướng dẫn/VietQR; tài khoản nhận lấy từ Admin đã duyệt và được chụp lại ở lần cấp QR đầu tiên. Thay tài khoản không làm đổi QR hóa đơn cũ.
- Đối soát thủ công kiểm tra số tiền, tiền tệ, mã hóa đơn (khi gửi), mã giao dịch ngân hàng và trạng thái. Khóa contract trước invoice. Gửi lại cùng giao dịch trả thành công mà không ghi thêm. Unique keys giữ an toàn khi tranh chấp giữa nhiều hóa đơn.
- Staff chấp nhận chuyển sang `ACCEPTED`, chưa cấp quyền vận hành. Owner kích hoạt sau đó; nếu bắt đầu trong tương lai thì `SCHEDULED`, scheduler hiện có kích hoạt đến ngày. Các hợp đồng ACTIVE/SCHEDULED cũ tiếp tục hoạt động.
- Kỳ lương nằm trong khoảng đã ký và đã được kích hoạt, không chồng kỳ, không ở tương lai, không vượt chấm dứt. Số tiền dùng BigDecimal ở backend; trả nhiều đợt, không vượt số dư; cùng mã/cùng kỳ/cùng số tiền không ghi lặp.
- Backend trả số dư, trạng thái chưa trả/trả một phần/đã trả và dấu quá hạn độc lập. Owner/Staff xem từng lần trả và thông tin nhận tiền của Staff trong đúng phạm vi.
- Trang Thanh toán dùng dữ liệu đã đối soát thật, không còn mock. Admin xem phí nền tảng; Owner xem phí nền tảng và tiền lương của mình; Staff xem lương của mình. Tổng tiền tách theo tiền tệ.

## API

Giữ nguyên các API hợp đồng cũ. Bổ sung:

| API | Quyền |
| --- | --- |
| GET /api/admin/platform-plans | Admin, gồm gói đã tắt |
| GET/PUT /api/contracts/receiving-account | Admin hoặc Staff, tài khoản nhận của chính mình |
| GET /api/contracts/platform-invoices/{id} | Admin hoặc Owner sở hữu hóa đơn |
| POST /api/owner/platform-invoices/{id}/vietqr | Owner sở hữu hóa đơn |
| GET /api/contracts/payroll/{id}/payments | Owner sở hữu hoặc Staff nhận lương |
| GET /api/contracts/payment-history | Admin/Owner/Staff, dữ liệu được giới hạn theo tài khoản |

Plan nhận thêm `isActive` tùy chọn; client cũ khi sửa không gửi trường này sẽ giữ trạng thái gói. Verify nhận thêm `invoiceReference` tùy chọn; giao diện mới luôn gửi mã hóa đơn và mã giao dịch riêng. Client cũ vẫn dùng ID hóa đơn trên URL và được kiểm tra số tiền/tiền tệ/trùng giao dịch.

## Migration và cấu hình

- V20__contract_payments.sql chỉ mở rộng hợp đồng/hóa đơn hiện có và thêm contract_receiving_accounts. Đã đăng ký V20 với bộ xác minh nguồn, lịch sử và metadata Flyway; giữ nguyên V1–V19.
- Môi trường dev đang bật DB_AUTO_MIGRATE_V15 áp dụng forward migration qua cơ chế hiện có. Không repair/baseline/drop schema để cài lại.
- Admin vào Hợp đồng → Cấu hình tài khoản nhận: nhập BIN ngân hàng 6 chữ số, số tài khoản và tên chủ tài khoản thật. Admin duyệt nào thì hóa đơn lấy tài khoản của Admin đó.
- Staff có thể cấu hình tài khoản nhận trên trang Hợp đồng để Owner xem khi trả lương.
- QR dùng ảnh VietQR tại img.vietqr.io, chứa BIN, tài khoản, số tiền và mã hóa đơn. Số tiền phải là VND nguyên, lớn hơn 0. Chưa cấu hình ngân hàng sẽ báo lỗi rõ; không dùng tài khoản giả.
- J2EE chưa có tích hợp SePay: chưa thêm webhook hay tự đối soát. Cần Admin kiểm tra giao dịch ngân hàng thật rồi xác nhận. Không có nút tự đánh dấu trả tiền từ phía Owner.

## Kiểm tra thực chạy ngày 03/12/2026

- 46 kiểm thử backend qua: workflow nền tảng, bất biến snapshot, hạn mức, chu kỳ, quyền Owner/Staff, kỳ lương, trả một phần/trả đủ, trùng mã, đối soát đồng thời, xóa hợp đồng chưa phát sinh tiền và lịch sử migration.
- 5 kiểm thử frontend qua: form điều khoản, tìm kiếm/phân trang, hiển thị trả một phần và quá hạn, mở QR không ghi nhận tiền, giữ giá trị form khi API báo lỗi.
- Build frontend thành công; còn cảnh báo bundle lớn hiện có.
- Đối chiếu chỉ đọc MySQL thật: lịch sử V1–V20 hợp lệ, toàn bộ schema verifier qua, các hóa đơn có hạn/mã tham chiếu và hợp đồng cũ có tên gói snapshot.
- Smoke test API thật bằng admin01/owner01/staff01: danh sách hợp đồng/gói, phiếu lương và lịch sử thanh toán trả dữ liệu đúng endpoint. Không tạo giao dịch hay đổi hợp đồng thật khi smoke test.
- Chưa kiểm thử chuyển tiền ngân hàng thật, QR bằng ứng dụng ngân hàng, webhook SePay hoặc bố cục bằng trình duyệt trên desktop/mobile. Không tự khởi chạy/dừng backend của người dùng.

Lệnh kiểm tra backend dùng build riêng để tránh tranh chấp `.class` với IDE:

```powershell
mvn -q '-Dsporthub.build.directory=target/contracts-verification' '-Dtest=ContractPaymentsWorkflowTest,PlatformSettlementConcurrencyTest,ContractBusinessRulesTest,ContractLifecycleFixTest,PlatformContractDeleteTest,DevelopmentV13BootstrapTest,OpenPlayDirectGuestsMigrationTest,TournamentOperationsMigrationTest' test
```

Frontend:

```powershell
npm test -- src/admin/components/contract-payment-details.test.jsx src/admin/components/contract-forms.test.jsx
npm run build
```

## Demo

1. Admin mở /admin/contracts, cấu hình tài khoản nhận thật và tạo/bật gói.
2. Owner đăng ký gói, đọc/đồng ý điều khoản. Admin duyệt; kiểm tra một hóa đơn được sinh.
3. Owner mở chi tiết hóa đơn và VietQR, kiểm tra tài khoản/số tiền/nội dung. Chỉ Admin đối soát sau khi thực nhận tiền; Owner xem hợp đồng và quyền sử dụng được cập nhật.
4. Owner mời Staff; Staff chấp nhận; quay lại Owner kích hoạt. Staff chỉ vận hành khi đã kích hoạt và đủ điều kiện phân công.
5. Với hợp đồng đã có thời gian làm việc thực tế, Owner chốt kỳ, ghi nhận trả một phần rồi phần còn lại. Staff xem phiếu lương/lịch sử. Không lùi thời gian hợp đồng sản xuất để ép chốt kỳ mẫu.
6. Mở /admin/payments để xem các giao dịch đã xác nhận theo tài khoản đang đăng nhập.

## Bổ sung xác nhận nhận lương của Staff (V21)

- API mới: POST /api/staff/salary-payments/{id}/receipt với body {"status":"CONFIRMED","note":""} hoặc {"status":"DISPUTED","note":"Lý do chưa nhận/sai số tiền"}. Chỉ Staff hưởng khoản lương đó được gọi.
- Khoản cũ chưa có phản hồi mang trạng thái PENDING (Chờ Staff xác nhận). Không chuyển dữ liệu cũ thành đã nhận.
- Mỗi lần trả có lịch sử phản hồi gồm trạng thái, người thực hiện, thời điểm, ghi chú. V21 thêm bảng staff_salary_receipt_events, khóa duy nhất cho payment/status và hai trigger ngăn sửa/xóa lịch sử.
- Staff báo vấn đề phải nhập lý do tối đa 500 ký tự. Sau khi đối chiếu và thực nhận đủ, Staff có thể xác nhận; cả phản hồi cũ và xác nhận mới được giữ lại. Đã xác nhận không chuyển ngược sang có vấn đề. Gửi lặp cùng phản hồi không tạo thêm lịch sử.
- Backend khóa từng khoản lương khi nhận phản hồi. Staff khác hoặc Owner không thể xác nhận thay kể cả gọi API trực tiếp.
- Chi tiết phiếu lương tách số tiền Owner ghi trả, Staff đã xác nhận nhận, chờ xác nhận và có vấn đề. Phản hồi không xóa/sửa giao dịch gốc, không mở thêm số dư được ghi trả và không phát sinh chuyển tiền.
- Staff mở /admin/contracts → Phiếu lương → Lịch sử trả lương → Xác nhận đã nhận hoặc Chưa nhận / Sai số tiền. Owner xem cùng lịch sử và trạng thái tại Kỳ lương; /admin/payments cũng có cột Staff nhận tiền.
- 51 kiểm thử backend và 8 kiểm thử frontend qua; build frontend thành công. Đã thử DDL V21, metadata và trigger bất biến trên schema MySQL tạm riêng rồi dọn schema tạm. Schema dev thật được kiểm tra chỉ đọc và có lịch sử V1–V21 hợp lệ. Chưa kiểm tra trực quan bằng trình duyệt hoặc thao tác ngân hàng thật.

Lệnh backend bổ sung kiểm thử xác nhận lương:

```powershell
mvn -q '-Dsporthub.build.directory=target/receipt-verification' '-Dtest=ContractPaymentsWorkflowTest,SalaryReceiptConcurrencyTest,SalaryReceiptMigrationTest,PlatformSettlementConcurrencyTest,ContractBusinessRulesTest,ContractLifecycleFixTest,PlatformContractDeleteTest,DevelopmentV13BootstrapTest,OpenPlayDirectGuestsMigrationTest,TournamentOperationsMigrationTest' test
```
