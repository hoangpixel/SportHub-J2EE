# Forgot Password — real-browser QA với mock API, 18/11/2026

**DONE trong phạm vi browser mock QA.** Kết quả cuối: **32/32 browser checks PASS**, frontend **66/66 PASS**, production build **PASS**. **Không phải Gmail/MySQL E2E. Stage C2 vẫn BLOCKED/tạm hoãn**, không có migration hay feature activation.

## 1. Môi trường và cơ chế cô lập

Nhánh `feat/email-notifications`; 11 tracked deletions giữ nguyên. Browser connector báo host unavailable; không có Playwright/Puppeteer trong repo. Dùng **Microsoft Edge 157.0.4341.60 / Chromium headless thật** đã cài trên Windows và CDP qua WebSocket built-in của Node 24, cùng Vite hiện có. Không cài dependency, không đổi package/lockfile.

Harness riêng render production `ModernAuthSlider` → `ForgotPassword` trong MemoryRouter, dùng CSS production. Đây là QA entry, không thêm route/feature mock vào application bundle. Vite bind **127.0.0.1** với port tự chọn, **envDir:false**, chỉ override API base sang `/api` trong QA; Google client ID rỗng. Edge dùng profile mới trong thư mục kết quả, không dùng profile/cookies/password của owner. Không đọc `.env` hoặc secret.

CDP intercept mọi page request: chỉ tiếp tục asset cùng origin Vite; ba POST password-reset được trả mock JSON hoặc lỗi kết nối giả; request ngoài origin bị chặn và làm QA fail. Lượt cuối ghi **26 mock API requests, 0 external page requests attempted, 0 page/transport exceptions**. Không backend main/seeders, MySQL, Gmail hoặc real account/password. Node/Edge/Vite chỉ phục vụ QA; đóng browser QA và Vite khi hoàn tất, giữ artifacts để review.

Desktop **1440×1000**; mobile emulation **390×844**, bổ sung viewport **320×740** và dark mode. Mobile là viewport/touch emulation, không thiết bị vật lý. Snapshot và Accessibility tree lấy từ engine Chromium thật, không jsdom.

Mock giữ contract TTL **300s**, cooldown **60s**, challenge mới sau resend; dữ liệu hoàn toàn synthetic `example.invalid`. QA chỉ dịch Date.now trong trang test để quan sát expiry/cooldown qua interval thật; không thay business constants/source hoặc giả lập server clock đã được kiểm chứng. Không dùng mock này để tuyên bố server enforcement/quota/JWT đã E2E.

## 2. Lỗi thực tế tìm thấy và đã sửa

| Lỗi quan sát trong browser | Sửa nhỏ đúng phạm vi | Bằng chứng hồi quy |
|---|---|---|
| Resend xóa OTP nhưng không focus lại input: step vẫn `otp`, effect cũ chỉ phụ thuộc step, focus mất khi nút resend bị disabled | Focus effect phụ thuộc thêm `challengeId`, chạy khi challenge mới được nhận | Browser desktop/mobile đều PASS; thêm assertion vào test resend sẵn có |
| Text lỗi dùng token destructive chung trên nền trắng chỉ **3.7631:1**, không đạt 4.5:1 cho chữ thường | Chỉ alert của Forgot Password dùng `text-red-700 dark:text-red-300`; không sửa global theme | Đo pixel màu render qua canvas/computed style: **6.4209:1 light desktop/mobile**, **8.9401:1 dark 320px** |

Giữ nguyên API, OTP/HMAC/grant, quota, TTL, resend rules, JWT, database và mặc định feature flag.

## 3. Các tình huống thực sự quan sát

Mỗi nhóm desktop/mobile chạy **15 checks**, thêm **2 checks** cho 320px/dark:

| Tình huống | Kết quả / giới hạn |
|---|---|
| Mở recovery từ màn đăng nhập, focus email, AX label, card không tràn ngang | PASS desktop/mobile |
| Email sai định dạng | Native HTML validity typeMismatch; submit không gọi mock API |
| Request đang chờ phản hồi | aria-busy true, email/nút submit disabled; screenshot loading trước khi release response |
| Request accepted | Generic message, không xác nhận account tồn tại; focus OTP, nút resend có cooldown |
| OTP sai | Mock 400; alert nhận focus, không render message provider giả |
| Contrast alert | PASS >=4.5:1 ở light/dark, đo từ browser render |
| Resend sau cooldown | Challenge mới, OTP cũ được xóa, cooldown mới và focus OTP |
| Verify đúng | Chuyển form password, focus input đầu |
| Password confirmation khác nhau | Lỗi local, không gọi reset API |
| Mất mạng lúc reset | Fetch bị fail bằng CDP; thông báo kiểm tra mạng, giữ input để retry; không có network tới backend |
| Reset mock thành công | Heading success nhận focus, storage không chứa session/proof, Tab + Enter quay về login; không tự login |
| OTP hết 300s | Input code được xóa, verify disabled và thông báo hết hạn |
| Grant hết 300s | Password được xóa, reset disabled |
| Request 503 | Thông báo chưa sẵn sàng, có thể thử lại thành công bằng mock |
| Verify 429 | Thông báo chung, không echo server body; error layout không tràn ngang |
| 320px và dark mode | Email dài xuống dòng, card không tràn ngang; AX OTP label, focus alert và contrast dark PASS |

Kiểm tra thực sự dùng browser focus/HTML validation, input/key events, click theo bounding rect, DOM/layout metrics và Accessibility.getFullAXTree. Quan sát screenshot light/dark/email/OTP/loading/lỗi/password/success/expiry; nội dung dài có thể cuộn dọc ở 320px, không bị chặn bởi container. Không gọi đây là chứng nhận WCAG đầy đủ.

## 4. Artifacts và kết quả cuối

Lượt cuối **18/11/2026 10:33:54.050–10:34:06.894 UTC+07**:

- Thư mục: `.audit-local/email-browser-qa-2026-11-18T03-33-54-047Z/`.
- [Report JSON thực tế](../../.audit-local/email-browser-qa-2026-11-18T03-33-54-047Z/report.json): **32 PASS / 0 FAIL**, **20 PNG screenshots**. SHA-256 report: **9A48731AC31CFA051985AAC706EC3A12A5D6C4F2DDCB607F1FD1C85A7C4C0E5C**.
- Ví dụ: [mobile OTP](../../.audit-local/email-browser-qa-2026-11-18T03-33-54-047Z/mobile-otp.png), [desktop network error](../../.audit-local/email-browser-qa-2026-11-18T03-33-54-047Z/desktop-network-error.png), [dark 320px error](../../.audit-local/email-browser-qa-2026-11-18T03-33-54-047Z/mobile-320-dark-error.png).
- `.audit-local/email-browser-qa-verification-20261118/frontend-tests.log`: **66 PASS / 15 files**, exit **0**. Thêm assertion resend focus vào test hiện có nên tổng test vẫn 66.
- `.audit-local/email-browser-qa-verification-20261118/frontend-build.log`: production build **PASS**, exit **0**, **2.942 modules**. Warning chunk >500 kB vẫn còn. Output tại `.../dist/` trong thư mục QA verification, không ghi đè production dist đang có.

Các lượt trước được giữ, không sửa thành PASS:

| Thư mục suffix UTC | Kết quả và phân loại |
|---|---|
| 03-27-45-840Z | Browser version đọc được nhưng Page.enable timeout trong sandbox, chưa chạy UI case; không tính browser PASS |
| 03-29-10-890Z | Ngoài sandbox, 4 PASS rồi bắt được lỗi focus resend thật |
| 03-29-41-576Z | Focus đã sửa; harness thay text bằng Ctrl+A chưa đúng, confirmation bị nối chuỗi nên không tới network case; đây là lỗi harness |
| 03-30-57-813Z | 9 PASS; phím Enter do harness gửi thiếu text carriage-return nên return-to-login chưa kích hoạt; sửa key-event của harness, không sửa app vì lỗi này |
| 03-32-00-905Z | **29 PASS** trước khi bổ sung đo contrast; không phải bộ check cuối |
| 03-33-29-466Z | 5 PASS rồi contrast assertion fail **3.7631:1**; defect UI thật |
| 03-33-54-047Z | **32 PASS**, sau hai sửa UI và sửa harness; kết quả cuối |

Chạy ngoài sandbox được tool approval chấp thuận để Edge renderer hoạt động; không tắt browser sandbox/security, không có approval rejection. Không hạ assertion hoặc gọi lỗi harness là lỗi sản phẩm. Các profile/artifact là profile QA mới, không lấy thông tin browser owner.

## 5. File thêm/sửa và tái lập

- `sporthub-user/src/components/auth/ForgotPassword.jsx`: hai sửa focus/contrast nêu trên.
- `sporthub-user/src/components/auth/ForgotPassword.test.jsx`: assertion focus ngay sau resend.
- `sporthub-user/scripts/forgot-password-browser-qa.mjs` — mới: real Edge CDP + local Vite + mock allowlist, checks, screenshots/report, cleanup tiến trình QA riêng.
- `sporthub-user/scripts/forgot-password-browser-qa-entry.jsx` — mới: QA entry qua production login component/CSS, không import từ app production.
- Báo cáo này; audit offline trước được bổ sung link tới kết quả browser mới. Không đổi package/dependencies/lockfile/backend.

Từ `sporthub-user`, trên Windows có Edge đã cài:

```powershell
node scripts/forgot-password-browser-qa.mjs
```

Mỗi lần tạo một thư mục timestamp mới; không ghi đè kết quả cũ. Không dùng script `support-smoke.mjs` vì script đó cần backend/database thật, ngoài phạm vi này.

Unit tests/build đã chạy bằng Vite/Vitest programmatic API `envDir:false` như lệnh trong audit offline, với output QA riêng. Không load `.env` hoặc bật `PASSWORD_RESET_ENABLED`. Backend 216 PASS/3 skipped là **kết quả lượt hardening trước**, không được chạy lại hoặc nhận là mới trong lượt browser QA này.

## 6. Chưa kiểm chứng và bước tiếp theo

Chưa kiểm chứng: Gmail delivery/Spam/OTP thật, MySQL migration/native constraints/runtime, JWT revocation qua backend browser E2E; Chrome/Firefox/Safari và iOS/Android vật lý, virtual keyboard/autofill/password manager, screen reader thực, toàn bộ WCAG/zoom/high-contrast/touch ergonomics. Full app routing ngoài recovery entry, mất response sau khi server đã đổi mật khẩu, tab/background timer throttling và timeout thật của mạng không được chứng minh bằng mock này. 503/429/mạng là response/failure được inject, không phải outage server thật. Native script runtime clock chỉ giúp test UI deadline.

**Đề xuất module tiếp: Support Email Notifications**, bắt đầu offline với MailService/fake và text templates cho xác nhận tiếp nhận/phản hồi; chốt recipient/permission contract trước, dispatch sau transaction commit và chống gửi trùng. Không triển khai module đó trong lượt này; không cần mở lại C2 để thiết kế/test fake riêng. Feature activation/SMTP E2E/deployment cần scope và approval riêng khi owner sẵn sàng.

Canonical migration SHA-256 vẫn **0761B60FB988DAF3E8CAF53B2D947B3C96A3DD75759F13489EF3BB647FA00B45**. Không MySQL/Gmail, backend main/seeders, DDL/DML/CALL/ACK, datasource/secret/flag change, commit/push/merge. 11 tracked deletions và evidence manual rehearsal/3141 giữ nguyên. **Dừng sau browser QA; Stage C2 không đổi trạng thái.**
