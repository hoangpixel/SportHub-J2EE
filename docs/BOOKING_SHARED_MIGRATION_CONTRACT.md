# Đề xuất tích hợp Booking trên lịch sử migration chính thức

**Quyết định bàn giao mới nhất:** dùng nhánh cá nhân `feat/booking-payment-review` và lineage Booking riêng đã có để hoàn tất chức năng, theo trường hợp B người dùng cho phép. Runtime/MySQL8 đã kiểm chứng riêng, không phải nghiệm thu schema chung. Giữ nguyên V22, không sửa shared guard hoặc migration lịch sử để ép tích hợp. Hướng dẫn thực tế tại PAYOS_SETUP.md.

Cập nhật 03/12/2026 sau fetch và merge `origin/feat/spring-batch-accounts` tại `ca1bbf5` vào nhánh Booking; merge local `0f661f2`. V1–V15 Batch là nền chung được yêu cầu. V14/V15 Booking thử không đưa vào lịch sử chung.

## Source mới nhất và version ứng viên

Nhánh Batch mới bổ sung Batch Sport và UI báo cáo; shared guard vẫn nguyên vẹn V15, chưa hỗ trợ suffix mới. Nhánh này chưa có V16–V21. Không tự push hoặc merge develop.

Fetch mới cũng cập nhật `origin/feat/venue-court-schedule` lên `dd2dd4a`, có V16 open_play_booking_flow, V17 open_play_management, V18 tournament_operations, V19 open_play_direct_guests, V20 contract_payments và V21 staff_salary_receipts. Vì V19 đã có người dùng, ứng viên Booking **chưa từng áp dụng** được đổi thành:

`sporthub-api/src/main/resources/db/booking-integration-candidate/V22__booking_payment_voucher_review_payos.sql`

Không đổi version/checksum migration đã áp dụng. V22 chưa thấy trên các remote refs đã fetch; vẫn cần nhóm reserve chính thức trước rollout. Thư mục candidate không được RuntimeMigrationSelection chọn; không copy sang scanner chung hoặc thêm location để vượt guard.

**Xung đột cần người phụ trách schema giải quyết trước:** nhánh Venue hiện có `V15__venue_operations.sql`, khác V15 Batch chính thức; BatchSchemaVerifier không có trên nhánh đó. Guard Venue hỗ trợ tới V21 cho lineage Venue, không phải phần mở rộng tương thích V15 Batch. Không lấy guard đó thay vào nhánh Batch. Nhóm cần chốt map version/lineage cho phần Venue trước khi tích hợp V16–V21; không sao chép hoặc sửa migration người khác trong lượt Booking. Không bật out-of-order, không áp V22 rồi đưa các version thấp hơn vào sau.

## Delta schema chính xác so với V15 chính thức

API doanh thu Court đã bổ sung không cần schema mới: `GET /api/{admin|owner|staff}/dashboard/live/courts?from=&to=&venueId=&limit=100` trả courtId/courtName, snapshot venueId/venueName, paidBookingCount, grossRevenue/refundedAmount/revenue. Cùng quyền/phạm vi Dashboard, tính mỗi payment một lần. Booking nhiều Court cũ thiếu allocation trả courtId=null (Chưa phân bổ), không gán tiền giả cho một sân. Top-courts cũng hiển thị Venue snapshot sau chuyển Court. Các phần này không thay đổi ứng viên V22.

### Đối chiếu trùng lặp trước khi chốt contract chung

Fetch kiểm tra lại vẫn là Batch `ca1bbf5`, Venue `dd2dd4a`; chưa có shared contract mới. **Giữ nguyên ứng viên V22**, không tự tăng version theo các nhánh khác. Chỉ điều chỉnh/tích hợp sau quyết định của nhóm; bảng dưới là điểm phối hợp, không phải thay đổi nghiệp vụ đã thực hiện.

| Phần giao nhau | Kết quả đối chiếu và điều kiện tích hợp |
| --- | --- |
| Lịch sử V15 | Venue có `V15__venue_operations.sql`, Batch có `V15__shared_spring_batch.sql`. Không phải cùng migration; chủ shared infrastructure phải chốt lịch sử/version và verifier trước. Không lấy guard Venue thay Batch. |
| Booking/Court reservation | Cùng `bookings`, `booking_details`, unique booking_code và slot. `CourtBookingService` bên Venue còn tự tính giá/tạo đơn với String status/type; bản Booking hiện tại là adapter gọi BookingService chung, có quote/revision/voucher/replay. Merge không được ghi đè adapter hoặc tạo một luồng Booking thứ hai. V22 không tạo lại hai bảng gốc. |
| Open Play | Nhóm đã có `open_play_sessions`, `booking_participants`, `open_play_direct_guests`; publish đổi booking_type sang OPEN_PLAY. `capacity`, `join_deadline`, `existing_group_size` thuộc session, giao nhau về ý nghĩa với min_players/max_players/join_deadline trên Booking. Cần chốt nguồn dữ liệu có thẩm quyền; không tự đồng bộ/backfill hay dựng lại join/leave trong Booking. Court open_play_* thuộc migration nhóm, không copy vào V22. |
| Status và khóa lịch | OpenPlayService chấp nhận CONFIRMED/PAID; CourtMatchSchedulePolicy còn đọc CANCELED/REJECTED. Enum/preflight V22 chỉ nhận PENDING/CONFIRMED/COMPLETED/CANCELLED/EXPIRED. Cần phân biệt alias đọc tương thích với dữ liệu thực tế; không tự đổi PAID thành CONFIRMED hoặc coi là bằng chứng thanh toán. Chính sách hold hết hạn và thứ tự khóa Court/Booking/Session cần thống nhất khi ghép lịch. |
| Staff/Venue scope | Venue bổ sung venue_staff_assignments.staff_contract_id; ContractScope kiểm hợp đồng Staff còn hiệu lực, assignment, role và kỳ phí Owner đã đối soát. Booking hiện kiểm assignment active/User active. Chủ scope cần chốt policy chung trước khi nối API; không tự áp/rút quyền theo hợp đồng hoặc sửa Contract/Salary. |
| Tiền Contract/Salary | platform_payments, staff_salary_payments, staff_salary_receipt_events và contract_receiving_accounts khác payments/payos_webhook_events của Booking. Không trùng tên bảng nhưng dễ lẫn payment_id, provider_ref/external_ref, status PAID và doanh thu. Không gộp receipt/QR/số tiền DECIMAL(18,2) hợp đồng vào Payment Booking DECIMAL(12,2), không yêu cầu Owner liên kết ngân hàng để dùng payOS Booking. |

Chưa thấy SQL Venue V15–V21 tạo `payments`, `vouchers`, `reviews`, `voucher_usages`, `payos_webhook_events` hoặc thêm 11 cột Booking của V22. Đây là kết quả đọc refs hiện tại; phải đối chiếu lại **schema chính thức đã chốt** trước DDL để bỏ phần đã có, giữ nguyên checksum migration đã áp dụng. Không thực thi V22 hoặc tạo profile/lineage thay thế trong lúc chờ.

V1 có users/roles/permissions, Venue/Court, giá và lịch sân. V3 đã bổ sung giá Court và `venue_staff_assignments`; V4 đã tạo `bookings` và `booking_details`. Không tạo lại các bảng này, index/FK gốc hay hạ tầng Batch. V5–V15 không tạo 5 bảng nghiệp vụ mới dưới đây. SQL ứng viên chỉ chứa phần thiếu và một backfill có căn cứ.

Quy ước trong danh sách: `?` là NULL; những cột không có `?` là NOT NULL. Tất cả bảng mới dùng InnoDB, utf8mb4/utf8mb4_0900_ai_ci. `id BIGINT` của 4 bảng nghiệp vụ là PK AUTO_INCREMENT. SQL là đặc tả đầy đủ về tên/type/default/thứ tự cột, không phải output từ Hibernate auto-DDL.

| Bảng có sẵn | Bổ sung/thay đổi |
| --- | --- |
| bookings | Thêm `voucher_id BIGINT?`, `min_players INT?`, `max_players INT?`, `join_deadline DATETIME(6)?`, `cancelled_by BIGINT?`, `cancelled_at DATETIME(6)?`, `cancellation_source ENUM('CUSTOMER','COURT')?`, `cancellation_reason VARCHAR(500)?`, `request_fingerprint VARCHAR(64)?`, `quote_revision VARCHAR(64)?`, `created_by BIGINT?` (11 cột) |
| bookings | `booking_code VARCHAR(40)` → `VARCHAR(50)`; `status VARCHAR(30)` → ENUM(PENDING,CONFIRMED,COMPLETED,CANCELLED,EXPIRED); `booking_type VARCHAR(30)` → ENUM(PRIVATE,OPEN_PLAY); `created_at DATETIME(6) NULL` → NOT NULL. Không đổi ID, customer, ngày, tiền, note, updated_at hoặc unique booking_code |
| bookings | Thêm FK `fk_bookings_voucher(voucher_id → vouchers.id)`; MySQL tạo index hỗ trợ voucher_id. Không thêm FK cho created_by/cancelled_by vì Java giữ raw actor ID; không suy người thao tác cũ từ customer |
| booking_details | Thêm index thường `idx_booking_detail_occupancy(court_id,booking_date,time_slot_id)`; giữ `idx_booking_details_court_date`, `idx_booking_details_booking`, PK/FK V4. Không dùng unique occupancy vì nhiều đơn hết hạn/hủy có thể giữ cùng lịch sử slot; khóa Court/transaction vẫn thực hiện trong service |

| Bảng mới | Toàn bộ cột |
| --- | --- |
| vouchers (16) | `id BIGINT`, `code VARCHAR(50)`, `name VARCHAR(150)?`, `description VARCHAR(500)?`, `discount_type ENUM(PERCENTAGE,FIXED)`, `discount_value DECIMAL(12,2)`, `min_order_amount DECIMAL(12,2)?`, `max_discount_amount DECIMAL(12,2)?`, `start_at DATETIME(6)`, `end_at DATETIME(6)`, `usage_limit INT?`, `per_user_limit INT?`, `status VARCHAR(30)?`, `created_by BIGINT?`, `created_at DATETIME(6)?`, `updated_at DATETIME(6)?` |
| payments (23) | `id BIGINT`, `booking_id BIGINT`, `user_id BIGINT`, `payment_method ENUM(CASH,BANK_TRANSFER,MOMO,VNPAY)`, `transaction_code VARCHAR(100)?`, `amount DECIMAL(12,2)`, `refunded_amount DECIMAL(12,2) DEFAULT 0`, `refunded_at DATETIME(6)?`, `refund_transaction_code VARCHAR(100)?`, `status ENUM(PENDING,COMPLETED,FAILED,PARTIALLY_REFUNDED,REFUNDED)`, `paid_at DATETIME(6)?`, `created_at DATETIME(6)`, `updated_at DATETIME(6)?`, `order_code BIGINT?`, `payment_link_id VARCHAR(100)?`, `checkout_url VARCHAR(1000)?`, `qr_code TEXT?`, `provider_expires_at DATETIME(6)?`, `reconciliation_reason VARCHAR(40)?`, `received_amount DECIMAL(12,2) DEFAULT 0`, `revenue_owner_id BIGINT?`, `revenue_venue_id BIGINT?`, `refund_requested_amount DECIMAL(12,2) DEFAULT 0` |
| reviews (9) | `id BIGINT`, `booking_id BIGINT`, `court_id BIGINT`, `user_id BIGINT`, `rating INT`, `comment TEXT?`, `status VARCHAR(30)?`, `created_at DATETIME(6)`, `updated_at DATETIME(6)?` |
| voucher_usages (6) | `id BIGINT`, `voucher_id BIGINT`, `user_id BIGINT`, `booking_id BIGINT`, `discount_amount DECIMAL(12,2)`, `used_at DATETIME(6)` |
| payos_webhook_events (7) | `id VARCHAR(64)` PK, `payment_id BIGINT?`, `order_code BIGINT?`, `reference VARCHAR(100)?`, `amount DECIMAL(12,2)?`, `outcome VARCHAR(40)?`, `received_at DATETIME(6)?` |

Payment enum giữ tương thích entity hiện có, không kích hoạt MOMO/VNPAY hoặc provider mới. payOS online vẫn dùng BANK_TRANSFER và order_code. Không viết lại service Booking/payOS.

| Bảng | Unique/index/FK mới ngoài PK |
| --- | --- |
| vouchers | UNIQUE `uk_vouchers_code(code)`; INDEX `idx_vouchers_created_by(created_by)`; FK `fk_vouchers_created_by → users.id` |
| payments | UNIQUE `uk_payments_booking(booking_id)`, `uk_payments_transaction_code(transaction_code)`, `uk_payments_refund_transaction_code(refund_transaction_code)`, `uk_payos_order_code(order_code)`; INDEX `idx_payments_user(user_id)`; FK `fk_payments_booking → bookings.id`, `fk_payments_user → users.id` |
| reviews | UNIQUE `uk_reviews_booking(booking_id)`; INDEX `idx_reviews_court(court_id)`, `idx_reviews_user(user_id)`; FK `fk_reviews_booking → bookings.id`, `fk_reviews_court → courts.id`, `fk_reviews_user → users.id` |
| voucher_usages | UNIQUE `uk_voucher_user_booking(voucher_id,user_id,booking_id)`; INDEX `idx_voucher_usages_user(user_id)`, `idx_voucher_usages_booking(booking_id)`; FK `fk_voucher_usages_voucher → vouchers.id`, `fk_voucher_usages_user → users.id`, `fk_voucher_usages_booking → bookings.id` |
| payos_webhook_events | INDEX `ix_payos_event_reference(payment_id,reference)` không unique; PK digest dùng cho idempotency. Không thêm FK raw provider/reference/snapshot; giữ chứng cứ và attribution lịch sử |

Không thêm CHECK hoặc trigger nghiệp vụ mới; các kiểm tra quote/quota/status trong service và locking giữ nguyên. FK mới dùng mặc định MySQL RESTRICT/NO ACTION, không cascade xóa lịch sử. Tổng: 5 bảng/61 cột mới, 11 cột Booking, 4 thay đổi định nghĩa cột, 10 FK mới (9 bảng mới + voucher Booking). Tên constraint mới có nghĩa rõ ràng, không sao chép tên Hibernate sinh ngẫu nhiên từ SQL thử cũ.

## Dữ liệu và preflight

1. Trước business DDL, từ chối nếu đã có payments/vouchers/reviews/voucher_usages/payos_webhook_events. Không `CREATE IF NOT EXISTS` để che schema không đúng hoặc trộn lineage thử.
2. Từ chối status/type Booking không thuộc enum Java; không tự đổi trạng thái hoặc chuyển thành PAID.
3. `created_at` đã có thì giữ nguyên. Chỉ với bản ghi NULL: dùng MIN(booking_details.created_at) nếu có, sau đó fallback bookings.updated_at. Cả hai thiếu thì dừng để đối soát, không dùng thời gian hiện tại. Tiền, ID và lịch sử slot giữ nguyên.
4. Request fingerprint/revision, actor IDs, voucher và payment/snapshot của Booking cũ để NULL; không bịa giao dịch/Owner hưởng doanh thu hoặc nạp dữ liệu từ DB thử.
5. Không INSERT payment/review/voucher/usage, demo account, role grant hoặc credentials. RBAC catalog và optional demo phải dùng quy trình hiện tại, không khôi phục quyền từng bị thu hồi. Test có fixture riêng sau khi contract được duyệt.

Preflight dùng routine tạm `sporthub_booking_v22_preflight`, DROP sau thành công. Nếu SIGNAL/failure, MySQL DDL không transactional: routine/history lỗi có thể còn; giữ nguyên schema thất bại để chẩn đoán, không auto-retry/repair/clean. Kiểm tra privileges CREATE/ALTER ROUTINE trước rollout. Backup database có dữ liệu trước migration; chưa áp dụng ứng viên trong lượt chuẩn bị này.

## Các điểm chặn shared contract và thay đổi tối thiểu đề xuất

Không sửa các file dưới đây trong lượt chuẩn bị. Đây là thay đổi cần chủ shared infrastructure triển khai/duyệt, không phải quyền bypass đã được cấp.

| Điểm hiện tại | Chặn thực tế | Hướng thay đổi cần thống nhất |
| --- | --- | --- |
| RuntimeMigrationSelection.repositorySources/repositoryInventory | Scanner mặc định chỉ chấp nhận đúng V1–V12; thêm V22 vào db/migration bị từ chối inventory | Giữ contract prefix; chọn suffix từ manifest đã pin đúng path/name/SHA/checksum, không scan wildcard hoặc chấp nhận SQL tùy ý |
| RuntimeMigrationSelection.selectedSources/requireSelection | Team mode trả DevelopmentV13Bootstrap.sources(env); SelectedResources so sánh byte/map chính xác; Batch yêu cầu verified team runtime | Giữ cùng DataSource/EMF/TM và selection identity; manifest chuẩn mới nối suffix vào team mode mặc định, không thêm lineage/profile/flag Booking |
| DevelopmentV13Bootstrap.target/sources(env) | Target 15 khi Batch bật; inventory chỉ thêm Batch V15 | Target là version cuối manifest được duyệt; prefix V1–V15 bất biến, suffix đúng thứ tự. Không đánh đồng số dòng với version cuối |
| DevelopmentV13Bootstrap.history/installedTarget/verifyInstalled | Chỉ nhận empty/13/14/15; yêu cầu version bằng installed_rank; verifyInstalled chỉ gọi Batch khi rows.size()==15 | Chấp nhận các prefix hoàn chỉnh đã duyệt và đúng script/checksum/status/type/rank. Nếu manifest có gaps, đối chiếu version từ manifest, không giả version=rank. Không nhận partial/unknown/failed/duplicate suffix |
| DevelopmentV13Bootstrap.execute và Session callback | Tính migrationsExecuted bằng targetVersion - rows.size; session next++ theo số version; before-each chỉ có checks 12–15 | Đếm pending migrations từ manifest; callback theo index/version được chọn; trước suffix mới xác minh V15 đầy đủ, sau cùng xác minh toàn schema chính thức; giữ fail-once/STOP_WITHOUT_RETRY |
| BatchSchemaVerifier.verifyInstalled/history | COUNT history ==15; history facts.size()==15 rồi kiểm prefix V14 và V15 | Giữ history() như validator prefix15; thêm orchestrator xác thực TOÀN BỘ suffix rồi gọi prefix validator. verifyInstalled dùng full manifest/metadata, không đổi thành >=15 hoặc cắt history để bỏ qua phần lạ |
| TournamentUnrankedSchemaVerifier.verifyForward | History truyền toàn bộ vào BatchSchemaVerifier.history; table inventory phải đúng bằng các bảng prefix + Batch | Ghép chính xác 5 bảng mới vào expected table set; thêm BookingSchemaVerifier kiểm mọi cột/type/null/default/index/FK mới và bookings/booking_details cuối. Giữ nguyên trigger/definer/storage/Rank/Membership checks; extra table/column/key trái contract vẫn reject |
| LocalV11WorkflowConfiguration.verifyAccountHistory | Account enrollment trong Batch gọi BatchSchemaVerifier.history với toàn facts | Dùng chung orchestrator full history đã kiểm suffix; không chỉ sửa startup rồi để Account import/worker vẫn fail |
| BatchLineageGate.requireReady và WorkflowRuntimeReady/recheck | Worker và transaction recheck gọi các verifier nêu trên nhiều lần | Chứng minh cả startup và recheck đọc cùng manifest cuối; giữ actor/permission/transaction contract, không sửa Batch engine/resource nghiệp vụ |

Không cần vô hiệu hóa guard hoặc sửa migration V14/V15 để đạt yêu cầu. Nên thêm verifier Booking độc lập, có expectation được pin; nối vào orchestration của shared guard. Việc mở rộng parser chung cho ENUM/DECIMAL(12,2)/MODIFY chỉ thực hiện nếu chủ shared infrastructure chọn cách tái dùng model; không nới kiểu hoặc bỏ kiểm tra để parse được SQL.

## Phương án kiểm thử sau khi contract được chốt

Các bước sau là gate nghiệm thu bắt buộc, **chưa được công bố pass**:

| Gate | Kiểm tra |
| --- | --- |
| Source/selection | V1–V15 nguyên byte; V15 Batch chọn đúng một lần; suffix chỉ manifest được pin; default main tự chọn target cuối; candidate không còn nằm ở hai scanner |
| Cài sạch | Schema MySQL local mới, UTC/charset/grants đúng; dùng provider/guard thật cài toàn manifest; không bypass callbacks/verifier hoặc dùng BookingParityMigration |
| Upgrade V15 | Schema mới khác cài V15 chuẩn qua guard; seed fixture Booking gốc hợp lệ (created_at sẵn, recover từ detail, recover từ updated_at); chụp history/rows/Batch metadata và backup; nâng lên target cuối qua guard mới, kiểm ID/tiền/slot/lịch sử 15 migration/Batch không đổi |
| Negative migration | Mỗi ca trên schema mới riêng: created_at không phục hồi được, status/type sai, financial tables lạ, checksum sai, partial history, SQL source drift, thừa bảng/cột/index/FK, sai engine/collation; fail closed, giữ evidence/schema, không sửa assertion để pass |
| Hibernate/startup | `ddl-auto=validate`, `mvn spring-boot:run` main mặc định không migration flag/profile riêng. Restart không pending, không chạy lại migration/Job/seeder ngoài opt-in demo hiện có |
| Domain HTTP/MySQL | Chạy lại J2eeBookingMysqlIntegrationTest, VoucherManagementMysqlIntegrationTest, PayosMysqlIntegrationTest trên cả fresh/upgrade, gồm Review trong booking lifecycle, quote/replay/race/quota/refund/RBAC/doanh thu; fixture phải trỏ schema chính thức mới |
| Batch Account | Preview/import/export/history/error/report và exact command retry với quyền hiện tại; rollback business+report, từ chối cross actor/revocation; account rank enrollment và worker recheck không còn lỗi history; không tạo Venue/Court adapters |
| Provider/frontend | Webhook ký fixture biệt lập, sai/lặp/muộn/foreign order; QR/reload/polling và UI Account Batch bằng automated tests/browser nếu khả dụng; không chuyển tiền hoặc đổi shared webhook |
| Bàn giao | Package/build phù hợp, diff/history/SHA review, không credentials/backup/log trong commit. PAYOS_SETUP.md đổi sang startup chung thực tế, placeholder-only, đưa vào tài liệu nhóm theo yêu cầu mới; roadmap ghi số pass/fail/skip thật |

## Phần có thể kiểm chứng trước khi phê duyệt

Host MySQL9.6 được giữ nguyên. Đã tạo Docker mysql:8.0 (thực tế 8.0.46), listener 13308, volume riêng. Test V15 chính thức qua guard nguyên vẹn, metadata và restart đã đạt trên schema sporthub_j2ee_test_official15_0bea1b1e bằng user chỉ có grants trên đúng schema; không đổi SQL mode/guard để chấp nhận MySQL9.6.

Delta đã đối chiếu với metadata V15 MySQL8 thật tại target/booking-shared-preparation/official-v15-sporthub_j2ee_test_official15_0bea1b1e.json. Default main không profile/flag migration đã được chạy thử: Flyway V15 qua guard đạt, Hibernate dừng vì bookings.booking_type là VARCHAR trong V15, trong khi entity cần ENUM. Maven devtools trả BUILD SUCCESS nhưng ứng dụng không startup; không coi exit code đó là nghiệm thu.

`BookingSharedMigrationCandidateTest`: parse toàn bộ SQL MySQL bằng Flyway parser; kiểm tra delta 5 bảng, preflight và unique/occupancy; xác nhận provider hiện tại chỉ chọn V15 chính thức và vẫn reject suffix chưa duyệt. Không gọi DDL ứng viên.

`BookingOfficialV15MysqlTest`: opt-in **chỉ cài V15 chính thức** trên schema local mới qua SafeFlywayConfiguration + DevelopmentV13Bootstrap.execute không sửa, xác minh BatchSchemaVerifier thật và restart; xuất metadata/history không chứa credentials vào target/booking-shared-preparation. Không tạo verifier giả, không bật Hibernate update, không đưa V22 vào một provider thay thế để vượt guard.

```powershell
cd sporthub-api
mvn test '-Dtest=BookingSharedMigrationCandidateTest,DefaultV15StartupTest,BatchSchemaVerifierTest'
# Tạo đúng một schema mới V15, không thay DB trong DB_URL:
mvn test '-Dtest=BookingOfficialV15MysqlTest' '-Dsporthub.booking.official-v15.mysql=true'
```

Opt-in trên chỉ là test, không phải quy trình khởi động sản phẩm. Sau khi shared contract được chủ module thống nhất, tiếp tục trực tiếp triển khai orchestration đã duyệt và chạy các gate còn lại; không yêu cầu người dùng test thủ công từng bước.
