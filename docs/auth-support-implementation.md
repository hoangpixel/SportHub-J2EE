# Google Authentication và Support Chat — triển khai

## Kết quả và trạng thái kiểm thử

- Google Login thật đã được người dùng thử thành công trong trình duyệt ngày 04/11/2026. Client ID lấy từ biến môi trường, không ghi vào source.
- Lỗi xác minh ban đầu do verifier đặt dung sai đồng hồ bằng 0. Dùng dung sai 300 giây của thư viện Google, vẫn từ chối token hết hạn, sai issuer/audience/chữ ký. Thêm lỗi Google riêng để không bị đổi thành thông báo sai username/mật khẩu.
- Backend dùng Google API Client chính thức để kiểm tra chữ ký, issuer, audience, expiration, subject, issued-at và email_verified. Không dùng access token Google làm JWT SportHub.
- Test tích hợp kiểm tra Google-only tạo User/Profile/role USER, phát JWT nội bộ, login lại không tạo trùng, liên kết tài khoản password và tài khoản khóa. Lỗi Hibernate do thêm UserRole chưa managed vào collection đã được sửa.
- Lời chào nhận fullName trong LoginResponse cho cả login mật khẩu và Google; username kỹ thuật chỉ dùng làm định danh nội bộ.
- Smoke test REST + WebSocket chạy trên MySQL kiểm thử: password login, từ chối token giả, tạo hội thoại có tin nhắn đầu tiên, kiểm tra phạm vi, nhận xử lý, RESOLVED → OPEN, chặn gửi CLOSED cả hai phía, audit, nhân viên chủ động tạo, tìm khách hàng phân trang và private STOMP.
- Migration chạy thành công trên MySQL 8 bằng schema-only từ local và dữ liệu tổng hợp, giữ nguyên hash mật khẩu, tin nhắn và trạng thái CLOSED của mẫu cũ. Kiểm thử H2 cũng chạy trực tiếp cùng file SQL.
- Database chính chưa áp migration và không bị thay đổi bởi bước kiểm thử. Phiên backend do agent khởi động đang trỏ database kiểm thử riêng. Tên database nằm trong sporthub-api/target/verification-db-name.txt; .env backend không đổi.
- Kiểm tra giao diện tự động qua Brave bị dừng vì công cụ không xác định được URL đủ chắc chắn. Google Login được xác nhận bằng thao tác thật của người dùng; các màn chat còn cần kiểm tra trực quan theo checklist bên dưới.

## Build/test cuối

- mvn verify: 72 tests, 0 failures, 0 errors, 0 skipped.
- npm run build: PASS; còn cảnh báo bundle JavaScript lớn hơn 500 kB, không chặn build.
- Smoke REST/STOMP: PASS trên MySQL kiểm thử, 13 nhóm kiểm tra và nhận được notification private.

## Google và session

POST /api/auth/google nhận { idToken }, trả accessToken, tokenType, userId, username, roles, permissions và fullName.

POST /api/auth/google/link yêu cầu JWT SportHub hiện tại và { idToken, currentPassword }. Mật khẩu phải được xác nhận tại backend; sai mật khẩu trả 403 và không làm mất session đang đăng nhập. Không tự ghép tài khoản chỉ vì email trùng. Email trùng tài khoản chưa liên kết trả 409 cùng hướng dẫn đăng nhập tài khoản hiện có.

Danh tính GOOGLE được lưu theo sub, unique(provider, provider_subject) và unique(user_id, provider). User Google-only có password_hash NULL; không dùng mật khẩu giả. Không cấp quyền quản trị từ email Google. Username hợp lệ, duy nhất, được sinh bằng UUID; tên và avatar lưu trong UserProfile. Tài khoản không ACTIVE bị từ chối, cả JWT đã phát cũng kiểm tra lại trạng thái tài khoản.

## Chat và trạng thái

- User widget dùng select lịch sử hội thoại gọn, có tải thêm theo trang. Không tạo hội thoại khi chỉ mở widget. Tạo mới cần chủ đề và nội dung không rỗng, được lưu cùng transaction.
- ADMIN/OWNER/STAFF được cấp quyền có nút tạo hội thoại ngay dưới tìm kiếm; modal tìm User theo tên, username, email bằng API có debounce/phân trang.
- Ghi người khởi tạo, thời gian phân công/xử lý/đóng; giữ tin nhắn và audit CREATED, ASSIGNED, REASSIGNED, RESOLVED, REOPENED, CLOSED.
- Các thao tác ghi dùng khóa PESSIMISTIC_WRITE trên conversation trong transaction, thêm @Version. API nhận xử lý thủ công vẫn chống ghi đè và trả 409 khi xung đột. Theo yêu cầu cập nhật, người có quyền trả lời tự trở thành người phụ trách; đổi người trả lời tạo audit REASSIGNED và commit cùng tin nhắn.
- OPEN → RESOLVED; User phản hồi RESOLVED → OPEN có audit. OPEN/RESOLVED → CLOSED; CLOSED từ chối cả User và nhân viên gửi tin, không tự mở lại. Chỉ quản lý được mở lại bằng hành động riêng có lý do/audit.
- Audit hiển thị thông báo hệ thống, tên người nhận và thời gian. Dữ liệu hệ thống do backend tạo, không nhận sender ID hay message type từ client.
- WebSocket dùng /user/queue/support. Server chỉ gửi invalidation có conversationId đến tài khoản được phép, AFTER_COMMIT. UI tải lại bằng REST có kiểm tra quyền. Không phát nội dung chat qua topic công khai.
- SUBSCRIBE chỉ cho đúng private user queue; chặn /topic, /queue trực tiếp và queue của người khác. STOMP SEND bị chặn; mọi tin nhắn đi qua REST.
- Reconnect tự đăng ký lại; polling 15 giây và window focus làm fallback. Message/event được gộp theo ID; kết quả tải được đối chiếu conversation đang chọn để tránh lẫn luồng.

## Phân quyền và phạm vi

ADMIN có toàn quyền hệ thống. OWNER/STAFF cần VIEW_SUPPORT hoặc MANAGE_SUPPORT để xem, MANAGE_SUPPORT để tạo/trả lời/nhận xử lý. Vai trò frontend không thay thế kiểm tra backend.

Chưa có entity/service Booking hoặc cơ chế venue_staff/tournament_staff trong repository hiện tại. Vì vậy quyền liên hệ được cấp tường minh bằng support_contact_grants, không suy luận STAFF có toàn quyền. ADMIN cấp từng operator + customer + lý do; có thể ràng buộc venueId hoặc tournamentId. Khi cấp OWNER và khi truy cập, backend kiểm tra OWNER vẫn sở hữu sân hoặc tạo/quản lý giải đấu liên quan. Conversation do operator tạo lấy phạm vi từ grant; grant thuộc tài nguyên khác không cho đọc hoặc nhận xử lý conversation đó.

OWNER quản lý/chuyển giao trong phạm vi sở hữu; STAFF có MANAGE_SUPPORT và phạm vi phù hợp được trả lời, tự nhận phụ trách khi gửi tin. Người nhận chuyển giao cũng phải có MANAGE_SUPPORT và grant khớp phạm vi. User chỉ đọc dữ liệu của chính mình. Thu hồi grant chặn REST và tìm kiếm ngay; polling loại dữ liệu không còn truy cập được.

Hiện unique(operator_id, customer_id) cho một grant/phạm vi trên mỗi cặp nhân viên-khách hàng. Muốn đổi phạm vi cần thu hồi rồi cấp lại. ADMIN chịu trách nhiệm xác minh quan hệ khách hàng với tài nguyên khi cấp grant; chưa tự đồng bộ từ booking/team roster và chưa có UI quản lý grant. Đây là cơ chế cấp quyền explicit qua API, không phải tự động suy luận khách hàng theo lịch đặt sân.

OWNER mặc định cũ chưa có VIEW_SUPPORT/MANAGE_SUPPORT: ADMIN cấu hình qua màn quyền hiện có nếu muốn cho hỗ trợ. Không tự ghi đè các permission đã được cấu hình.

## API thêm và điều chỉnh

| API | Chức năng |
| --- | --- |
| POST /api/auth/google | Xác minh ID token và login/register |
| POST /api/auth/google/link | Liên kết Google với xác nhận mật khẩu |
| POST /api/support/conversations | subject + initialMessage bắt buộc, tạo nguyên tử |
| GET /api/support/conversations/{id} | Chi tiết có kiểm tra quyền |
| GET /api/support/conversations/{id}/events?page=0&size=30 | Audit phân trang |
| POST /api/staff/support/conversations | customerUserId + subject + initialMessage |
| GET /api/staff/support/conversations/customers?keyword=&page=0&size=10 | Khách hàng trong phạm vi |
| POST /api/staff/support/conversations/contact-grants | ADMIN cấp operatorId, customerUserId, reason, venueId hoặc tournamentId tùy chọn |
| DELETE /api/staff/support/conversations/contact-grants/{id} | ADMIN thu hồi |
| PUT /api/staff/support/conversations/{id}/assign | staffId; reason bắt buộc khi chuyển người |
| PUT /api/staff/support/conversations/{id}/status | status; reason bắt buộc khi mở lại |
| PUT /api/support/conversations/{id}/reopen | Chỉ User mở RESOLVED; CLOSED bị từ chối |

API messages, my conversations và danh sách staff được giữ. Contract tạo conversation bổ sung initialMessage bắt buộc; cả hai frontend đã cập nhật. size từ 1 đến 100, page không âm; nội dung tối đa 10000 ký tự, subject 200 ký tự. Lỗi 400 validation, 401 Google token/session, 403 quyền/reauthentication, 404 không tồn tại, 409 conflict, 503 không kết nối được Google.

## Migration và thiết lập

Repository dùng ddl-auto=update: Hibernate tạo bảng mới từ các entity. GoogleAuthSchemaCompatibility chạy trước Hibernate để tự gỡ NOT NULL của users.password_hash trên database cũ; không cần chạy SQL thủ công cho lỗi Google Login này. Database mới chưa có bảng users được để Hibernate tạo đúng mapping nullable. Cơ chế chỉ hoạt động ở chế độ update, kiểm tra metadata trước khi sửa và không cập nhật dữ liệu tài khoản. Các file SQL trong docs/database/migrations là bản migration tham khảo cho triển khai quản lý schema thủ công/validate; không chạy toàn bộ script nếu Hibernate đã tạo các bảng tương ứng. Kiểu ID thực tế của MySQL local đã kiểm tra là BIGINT. DBML hiện mô tả ID logic int; phần bổ sung có chú thích khác biệt này.

Thay đổi: users.password_hash nullable; thêm user_auth_providers, support_contact_grants, support_conversation_events; thêm initiated_by_user_id, assigned_at, resolved_at, closed_at, version, venue_id, tournament_id vào conversation. version của dữ liệu cũ được đặt 0. Không xóa/bịa audit cũ hay thời điểm phân công chưa biết.

Với cấu hình update hiện tại, khởi động lại backend sẽ tự sửa nullability và Hibernate tạo các bảng thiếu. Nếu triển khai theo migration thủ công: sao lưu theo quy trình của bạn, áp SQL trên schema phù hợp rồi dùng SPRING_JPA_HIBERNATE_DDL_AUTO=validate; chế độ validate không chạy cơ chế tự sửa. Không chạy lại SQL sau khi Hibernate đã tự tạo một phần bảng; kiểm tra trạng thái schema trước.

Biến môi trường:

- Backend: GOOGLE_CLIENT_ID (đã đọc từ sporthub-api/.env); giữ DB_URL, DB_USERNAME, DB_PASSWORD, JWT_SECRET, JWT_EXPIRATION và cấu hình Azure như hiện có.
- Frontend: VITE_GOOGLE_CLIENT_ID; VITE_API_URL mặc định http://localhost:8080/api. Đã tạo sporthub-user/.env.local từ Client ID backend; file này bị Git bỏ qua.
- Google Cloud: OAuth Client loại Web application, Authorized JavaScript origins bao gồm http://localhost:5173 (và origin HTTPS triển khai). Dùng cùng Client ID cho backend/frontend; không cần Client Secret cho luồng ID token này. Nếu app ở Testing, thêm tài khoản thử theo cấu hình consent screen. Khởi động lại Vite/backend sau khi đổi env.
- Backend cần truy cập HTTPS đến endpoint certificate của Google; máy chủ cần giờ đúng. Không log token Google/JWT.

Tài liệu Google: https://developers.google.com/identity/gsi/web/guides/verify-google-id-token và https://developers.google.com/identity/gsi/web/guides/display-button.

## Chạy kiểm thử

Backend: cd sporthub-api rồi mvn verify. Frontend: cd sporthub-user rồi npm run build.

Smoke test: chỉ chạy với database kiểm thử tổng hợp có fixture conversation #900001 của migrationfixture. Trong PowerShell đặt $env:SPORTHUB_SMOKE_TEST='1', rồi node sporthub-user/scripts/support-smoke.mjs từ repository root. Script kiểm tra fixture trước mọi thao tác ghi, tạo nhân viên mẫu riêng và không in token. Không chạy với database chính.

Checklist trình duyệt bằng các tài khoản riêng (có thể dùng 2 browser profile):

1. Google Login: chọn Google, kiểm tra JWT/session, tên và avatar; logout/login lại không tạo User trùng. Tài khoản password email trùng phải được yêu cầu đăng nhập rồi liên kết tại Hồ sơ. Thử sai mật khẩu xác nhận và tài khoản khóa.
2. User: mở widget không tạo dòng trống; tạo hai chủ đề, chọn lịch sử, tải tin cũ và refresh để kiểm tra vẫn còn.
3. Admin: mở Tin nhắn → nút tạo dưới tìm kiếm → chọn khách hàng, chủ đề, nội dung; User nhận hội thoại mới. Thử nội dung toàn khoảng trắng và tìm kiếm phân trang.
4. Staff/Owner: cấp permissions hỗ trợ; ADMIN tạo grant đúng customer/resource qua API. Kiểm tra không tìm/đọc được khách hàng ngoài phạm vi; OWNER không dùng được grant của sân người khác. Nếu cần Staff cùng xử lý hội thoại của OWNER, cấp grant cùng venue/tournament cho Staff.
5. Hai nhân viên cùng nhận một hội thoại: một thành công, một 409; chỉ quản lý chuyển giao được với lý do. Tên người phụ trách cập nhật phía User.
6. Đánh dấu Đã xử lý rồi User trả lời: thấy REOPENED và OPEN. Đóng hội thoại: cả hai màn khóa gửi; cố POST trực tiếp trả 409, lịch sử vẫn còn. User không có nút mở CLOSED; quản lý mở lại cần lý do.
7. Mất/kết nối lại WebSocket, đổi tab rồi quay lại, kiểm tra fallback; không có message trùng REST + WS. Thử subscribe topic hoặc queue tài khoản khác phải bị từ chối.
8. Responsive, dark mode, modal bàn phím/Escape và tin nhắn dài. Kiểm tra hiển thị thông báo hệ thống xen đúng thời gian.

## File sửa/tạo trong phạm vi triển khai

- docs/database/sporthub.dbml
- sporthub-api/.env.example
- sporthub-api/pom.xml
- sporthub-api/src/main/java/com/sporthub/config/SecurityConfig.java
- sporthub-api/src/main/java/com/sporthub/config/WebSocketConfig.java
- sporthub-api/src/main/java/com/sporthub/controller/StaffSupportController.java
- sporthub-api/src/main/java/com/sporthub/controller/SupportController.java
- sporthub-api/src/main/java/com/sporthub/dto/request/AssignSupportConversationRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/CreateSupportConversationRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/SendSupportMessageRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/UpdateSupportConversationStatusRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/response/LoginResponse.java
- sporthub-api/src/main/java/com/sporthub/dto/response/SupportConversationResponse.java
- sporthub-api/src/main/java/com/sporthub/entity/SupportConversation.java
- sporthub-api/src/main/java/com/sporthub/entity/User.java
- sporthub-api/src/main/java/com/sporthub/event/SupportRealtimePublisher.java
- sporthub-api/src/main/java/com/sporthub/exception/GlobalExceptionHandler.java
- sporthub-api/src/main/java/com/sporthub/repository/SupportConversationRepository.java
- sporthub-api/src/main/java/com/sporthub/repository/UserRepository.java
- sporthub-api/src/main/java/com/sporthub/security/CustomUserDetails.java
- sporthub-api/src/main/java/com/sporthub/security/JwtService.java
- sporthub-api/src/main/java/com/sporthub/security/WebSocketAuthInterceptor.java
- sporthub-api/src/main/java/com/sporthub/service/AuthService.java
- sporthub-api/src/main/java/com/sporthub/service/SupportService.java
- sporthub-api/src/main/resources/application.properties
- sporthub-user/src/admin/pages/messages.jsx
- sporthub-user/src/config/axiosClient.js
- sporthub-user/src/services/supportService.js
- sporthub-user/src/services/supportSocket.js
- sporthub-user/src/user/components/user-layout.jsx
- sporthub-user/src/user/pages/login.jsx
- sporthub-user/src/user/pages/profile.jsx
- docs/database/migrations/20261104_google_support.sql
- sporthub-api/src/main/java/com/sporthub/controller/GoogleAuthController.java
- sporthub-api/src/main/java/com/sporthub/dto/request/CreateStaffSupportConversationRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/GoogleLinkRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/GoogleLoginRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/request/SupportContactGrantRequest.java
- sporthub-api/src/main/java/com/sporthub/dto/response/SupportEventResponse.java
- sporthub-api/src/main/java/com/sporthub/entity/SupportContactGrant.java
- sporthub-api/src/main/java/com/sporthub/entity/SupportConversationEvent.java
- sporthub-api/src/main/java/com/sporthub/entity/UserAuthProvider.java
- sporthub-api/src/main/java/com/sporthub/event/SupportChangedEvent.java
- sporthub-api/src/main/java/com/sporthub/exception/GoogleAuthenticationException.java
- sporthub-api/src/main/java/com/sporthub/repository/SupportContactGrantRepository.java
- sporthub-api/src/main/java/com/sporthub/repository/SupportConversationEventRepository.java
- sporthub-api/src/main/java/com/sporthub/repository/TournamentRepository.java
- sporthub-api/src/main/java/com/sporthub/repository/UserAuthProviderRepository.java
- sporthub-api/src/main/java/com/sporthub/security/GoogleTokenVerifier.java
- sporthub-api/src/main/java/com/sporthub/service/GoogleAuthService.java
- sporthub-api/src/main/java/com/sporthub/service/SupportAccessPolicy.java
- sporthub-api/src/test/java/com/sporthub/security/GoogleTokenVerifierTest.java
- sporthub-api/src/test/java/com/sporthub/security/WebSocketAuthInterceptorTest.java
- sporthub-api/src/test/java/com/sporthub/service/GoogleAuthIntegrationTest.java
- sporthub-api/src/test/java/com/sporthub/service/GoogleAuthServiceTest.java
- sporthub-api/src/test/java/com/sporthub/service/SupportMigrationTest.java
- sporthub-api/src/test/java/com/sporthub/service/SupportRealtimePublisherTest.java
- sporthub-api/src/test/java/com/sporthub/service/SupportServiceIntegrationTest.java
- sporthub-user/.env.example
- sporthub-user/scripts/support-smoke.mjs
- sporthub-user/src/admin/components/create-support-dialog.jsx
- sporthub-user/src/components/auth/GoogleAccountLink.jsx
- sporthub-user/src/components/auth/GoogleSignIn.jsx
- sporthub-user/src/services/loginSession.js
- sporthub-user/src/user/components/support-widget.jsx

Các thay đổi có sẵn của người dùng trong SporthubApiApplication.java, pom.xml, .env.example và package-lock.json được giữ. Không commit, push hoặc merge.

Báo cáo này: docs/auth-support-implementation.md. Các file dist sinh bởi build đã được trả về bản tracked để không đưa artifact build vào thay đổi source.

## Cập nhật tự khởi tạo schema

- User.passwordHash khai báo nullable=true, length=255 rõ ràng.
- GoogleAuthSchemaCompatibility là HibernatePropertiesCustomizer, kiểm tra/sửa đúng ràng buộc legacy trước khi EntityManagerFactory khởi tạo. Không sửa cột có kiểu/kích thước/default khác dự kiến; lỗi quyền ALTER làm startup báo nguyên nhân rõ.
- Tests kiểm tra database mới, database cũ, khởi động lặp và chuỗi khởi tạo Spring/JPA thực tế; không chỉ chạy SQL tách rời.
- Hai file .sql giữ lại làm tài liệu triển khai và cho các hệ thống không cho ứng dụng tự đổi schema. Không đặt câu lệnh sửa database vào entity.

## Điều chỉnh chat theo phản hồi giao diện

- User: thông tin phụ trách chỉ hiển thị tên, bỏ roles kỹ thuật USER/ADMIN và ký tự thừa; lịch sử dùng select thay danh sách thẻ, có tải thêm theo trang.
- Admin: cập nhật realtime/polling ở chế độ nền, giữ DOM tin nhắn/danh sách, coalesce các sự kiện đang tải; giữ vị trí cuộn khi tải tin cũ và theo tin mới khi đang ở cuối.
- Không cần bấm Nhận xử lý trước khi trả lời. Backend lấy ID từ tài khoản đã xác thực và tự gán/chuyển người phụ trách trong transaction gửi tin; kiểm tra MANAGE_SUPPORT, role và scope trước khi đổi. User gửi tin không đổi người phụ trách; CLOSED vẫn chặn gửi.
- Modal khách hàng dùng Base UI Combobox kiểu Select2 có tìm kiếm trong dropdown, debounce API, tải thêm khi cuộn/nút, chọn bằng bàn phím và portal nằm trong dialog. Không thêm jQuery.
- Frontend có npm test (Vitest + Testing Library): 7 tests cho select 45 hội thoại, CLOSED, combobox tìm kiếm/phân trang/kết quả cũ đến muộn, realtime không làm mất DOM, tự nhận xử lý và chống trùng REST/WS.
- Backend bổ sung test tự nhận lần đầu, Owner/Staff thay nhau trả lời, không tạo event thừa, từ chối người ngoài scope/chỉ có VIEW, rollback handover khi lỗi lưu tin, gửi đồng thời và CLOSED không đổi người phụ trách.

Kết quả sau điều chỉnh chat: backend mvn verify 83 tests, 0 failures, 0 errors; frontend npm test 7/7 PASS và Vite build PASS.

Lịch sử User đã nâng cấp thành combobox kiểu Select2 đồng bộ ô chọn khách hàng: tìm chủ đề/mã/trạng thái có hỗ trợ không dấu, nhãn trạng thái và thời gian, tải thêm theo trang và tiếp tục tìm trang cũ khi chưa thấy kết quả. Frontend hiện có 8 tests đều PASS; build PASS.

## Tạo mật khẩu lần đầu cho tài khoản Google

Theo yêu cầu mới, đã bỏ toàn bộ khối liên kết Google khỏi trang Hồ sơ. Endpoint liên kết có xác thực lại được giữ để tương thích API cũ nhưng không còn giao diện tại Hồ sơ.

GET /api/users/me bổ sung hasPassword (boolean), không trả password hash. Trang đổi mật khẩu chỉ bỏ ô mật khẩu hiện tại khi backend trả rõ hasPassword=false; trạng thái thiếu hoặc lỗi tải không cho bỏ qua xác nhận.

PUT /api/users/me/password vẫn dùng newPassword + confirmPassword và oldPassword khi tài khoản đã có mật khẩu. Backend khóa dòng user, tự kiểm tra password_hash trong database; nếu NULL thì cho tạo mật khẩu đầu tiên, nếu đã có thì bắt buộc mật khẩu hiện tại đúng. Hai lần nhập mới phải trùng nhau, tối thiểu 8 ký tự, mật khẩu lưu bằng PasswordEncoder/BCrypt. Không tin cờ do client gửi để quyết định bỏ kiểm tra.

Sau khi tạo thành công, giao diện chuyển về đổi mật khẩu thông thường; Google Login vẫn hoạt động và password login được kiểm thử bằng username của cùng tài khoản. Hai yêu cầu tạo mật khẩu lần đầu đồng thời chỉ một thành công; yêu cầu còn lại phải xác nhận mật khẩu vừa được tạo. Nếu trạng thái frontend cũ hơn backend, lỗi cập nhật sẽ tải lại hasPassword để hiển thị đúng ô nhập. Không cần thêm migration cho thay đổi này.
