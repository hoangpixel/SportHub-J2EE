# Hoàng — Redesign Rank & Leaderboard

Ngày **10/11/2026**, Asia/Bangkok. Hoàn tất triển khai frontend, component tests và production build. Chưa xác minh hình ảnh/layout bằng trình duyệt thực tế; giới hạn được ghi riêng bên dưới.

## Phạm vi và trạng thái repository

Đã đọc RankPanel, `/ranks`, Profile, rankService, DTO/service Rank (chỉ đọc để xác nhận field), UI primitives, Tailwind/CSS và design tokens. Repo có nhiều thay đổi chưa commit từ các đợt Auth/Avatar/Match/SQL và cả `application.properties` được sửa trước đợt này; giữ nguyên những thay đổi đó. Không sửa backend, service API, database, migration/fixture, module Huy/Đạt hoặc quyền truy cập.

Snapshot trước sửa các file liên quan nằm ở artifact local `sporthub-api/target/rank-ui/before.json`. Đối chiếu xác nhận `rankService.js`, `sportService.js` và `application.properties` không đổi trong đợt này. Không commit/push/merge.

## Giao diện trước và sau

| Thành phần | Trước | Sau |
| --- | --- | --- |
| `/ranks` | Tiêu đề đơn và một panel | Header SportHub Rankings, tiêu đề, subtitle, vùng nội dung max-width và spacing theo breakpoint |
| Chọn môn | Select đơn bên dưới heading | Toolbar theo chiều dọc trên mobile, căn ngang khi đủ rộng; icon, label, focus/disabled state, selected text rõ ràng |
| Rank cá nhân | Tier, điểm, thắng/thua trên một dòng | Card riêng có tier badge, Rating Points lớn, ô thống kê thắng/thua và ranked matches khi API có field |
| Leaderboard | Table văn bản bốn cột | Avatar thật/fallback, tên, tier badge, điểm căn phải với tabular numbers, medal cho top 1–3, divider/hover và highlight người dùng hiện tại |
| Mobile | Cuộn ngang bảng | Table fixed-width, ít cột hơn trên mobile; tier nằm dưới tên, tên dài truncate nhưng giữ title/accessible text, điểm lớn có thể xuống dòng |
| Pagination | Luôn hiện hai button và số trang | Chỉ hiện khi `totalPages > 1`, button chuẩn có icon, disabled theo page thật, vị trí người chơi theo page size API |
| Profile | Dùng panel chung nhưng chưa có compact contract rõ ràng | `variant="compact"`: selector, tier/points, thắng/thua, link sang `/ranks`; không gọi leaderboard |
| Loading/error/empty | Dòng văn bản | Skeleton có status, empty card, thông báo lỗi có nút thử lại; không tạo dữ liệu giả |

Tái sử dụng Select, Card, Badge, Button/buttonVariants, Skeleton và UserAvatar hiện có, cùng lucide-react. Không thêm thư viện hay sửa UI primitives/global CSS. Dùng màu nền/border/text theo design tokens trắng/đen/xám; chỉ tier/medal có accent nhẹ. Dark mode dùng tokens và `dark:` hiện có; skeleton tôn trọng reduced motion, không thêm animation nặng/gradient.

Popup dùng Portal của Select hiện có, chiều rộng theo trigger, max-height nhỏ hơn giữa 16rem và available viewport height, overscroll containment và scroll behavior. Không đặt popup trong vùng overflow của card/table. Compact và full cùng dùng logic và component, không duplicate các request.

## Dữ liệu và nghiệp vụ giữ nguyên

- `getSports('',0,100)`, `getMyRank(sportId)` và `getLeaderboard(sportId,page)` giữ nguyên service/endpoint/contract. Không lọc SHFIXRH1 hay môn nào bằng tên; test có chọn môn SHFIXRH1.
- Đổi môn reset page về 0. Effect cleanup bỏ qua response cũ; result gắn với sportId/page, không hiển thị kết quả của selection khác trong lúc chờ. Selector vẫn dùng được khi rank đang tải. Thử lại lỗi rank giữ môn/page; thử lại lỗi danh sách môn gọi lại getSports.
- `variant="full"` chỉ dùng trên `/ranks`; Profile dùng `variant="compact"`. Prop boolean `leaderboard` nội bộ cũ đã được thay tại toàn bộ call sites bằng variant rõ ràng. Route guard `/ranks` giữ nguyên.
- Không hardcode tên/tier/điểm/số trận/thứ hạng. Tier map chỉ ánh xạ **màu trình bày**, không định nghĩa threshold hoặc tính Elo. Giá trị thiếu hiển thị dấu gạch hoặc empty state; 0/IRON chỉ hiển thị khi API thật trả về.
- Vị trí = `page * response.size + rowIndex + 1`; fallback size 20 là default sẵn có của request service khi response không có size, không phải thứ hạng giả. Total players/total pages lấy metadata; không suy tổng số người từ page hiện tại. Medal chỉ áp dụng vị trí toàn cục 1–3.
- DTO Rank hiện có `avatarUrl`, dùng đúng URL API nếu có; thiếu/lỗi ảnh dùng UserAvatar initials từ fullName/username. Không sinh URL ảnh hoặc danh tính khác. Thiếu tên dùng nhãn “Chưa có tên”.
- Chỉ highlight “Bạn” khi `getMyRank().userId` và row.userId tồn tại, khớp sau chuẩn hóa string. Không so tên hoặc tin localStorage cũ để nhận diện người chơi.
- `rankedMatches` chỉ hiển thị ở full nếu có kiểu number. Không tạo count bằng cách cộng các field thay thế khi API không cung cấp.

## File thay đổi đợt này

1. `sporthub-user/src/user/components/rank-panel.jsx`: hai variant, shared summary/tier/loading/state/leaderboard helpers, responsive table, pagination và retry.
2. `sporthub-user/src/user/components/rank-panel.test.jsx`: cập nhật/ mở rộng thành 17 test, dùng actual page/profile và service mocks.
3. `sporthub-user/src/user/pages/ranks.jsx`: header, subtitle và dashboard layout; full variant.
4. `sporthub-user/src/user/pages/profile.jsx`: compact variant và `min-w-0` cho cột nội dung; các thay đổi avatar/profile có sẵn được giữ.
5. `docs/audits/hoang-rank-ui-redesign.md`: báo cáo này.

## Kiểm thử thực tế

Lệnh từ `sporthub-user`:

```powershell
npm.cmd test -- --reporter=dot src/user/components/rank-panel.test.jsx
npm.cmd test -- --reporter=dot
npm.cmd run build -- --outDir ../sporthub-api/target/rank-ui/frontend-build
```

| Kiểm tra | Kết quả |
| --- | --- |
| Rank component/page/profile tests mục tiêu | **17/17 đạt** |
| Toàn bộ frontend | **48/48 đạt, 14 file**, gồm route guard guest/authenticated hiện hữu |
| Production Vite build | **PASS**; output ở target riêng, không ghi đè bản dist có sẵn |
| `git diff --check` | Không có lỗi whitespace; Git có cảnh báo LF/CRLF ở một số file có sẵn |

Test bao phủ: chọn môn/reset page, metadata page-size và boundary Trước/Sau, full page/actual Profile compact, keyboard Select, trigger disabled khi tải sports, rank loading skeleton, lỗi sports/rank và retry, empty sports, empty leaderboard, API 0/IRON, personal rank null, response cũ, highlight bằng userId, ảnh API/initials, thiếu ID không nhận diện bằng tên/cache, top-three medal theo trang, pagination 0/1 trang, optional rankedMatches, tên dài/semantic table/mobile tier structure.

Build còn warning JS chunk >500 kB (bundle toàn ứng dụng khoảng **1.55 MB**, gzip **437 kB**); không thực hiện code splitting toàn app ngoài phạm vi redesign. Có warning outDir ngoài project root vì chủ động ghi build vào `sporthub-api/target/rank-ui`; không dùng emptyOutDir để xóa output sẵn có. Test change-password hiện hữu có log lỗi giả lập theo kịch bản test, suite vẫn đạt.

Bằng chứng local bị Git ignore: `sporthub-api/target/rank-ui/targeted-tests.log`, `frontend-tests.log`, `production-build.log`, `frontend-build/`. Tests dùng mock service với dữ liệu test; production components luôn gọi service hiện có, không chứa fixture users/points. Backend/database không thay nên không chạy lại backend/MySQL cho đợt UI này.

## Giới hạn chưa xác minh

Chưa mở UI bằng trình duyệt thực tế hoặc chụp screenshot trước/sau. Responsive test kiểm tra cấu trúc DOM/classes cho mobile, table semantics và tên dài; **jsdom không đo layout, overflow hoặc contrast thực tế**. Chưa xác nhận trực quan viewport 320/375/768/desktop, dropdown collision gần mép màn hình/mobile keyboard, zoom/font scaling, dark mode, screen reader, ảnh Google/Azure qua mạng hoặc REST/database triển khai hiện tại.

CSS breakpoint, token/dark styles, Portal bounds và reduced-motion đã được triển khai và build thành công; không coi đó là bằng chứng browser visual QA đã pass. Trước demo nên kiểm tra các viewport/interaction trên bằng tài khoản thật trong môi trường test đã được cấu hình an toàn. Các blocker tích hợp Huy/Đạt và kết luận schema/deployment ở audit trước không bị thay thế bởi redesign này.
