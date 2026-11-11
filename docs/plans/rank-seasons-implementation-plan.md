# SPORTHUB — KẾ HOẠCH TRIỂN KHAI RANK SEASONS

> **Trạng thái:** PLANNING — chưa triển khai tính năng Season  
> **Ngày lập:** 10/11/2026 · **Ngày bắt đầu dự kiến:** 11/11/2026  
> **Nhánh tính năng đề xuất:** `feat/rank-seasons`  
> **Phụ trách chính:** Hoàng (Rank / Elo / Match Result)  
> **Phối hợp:** Huy (Tournament / Bracket / Scheduling), Đạt (Team / Registration / Roster)  
> **Nguyên tắc:** Không chỉnh sửa dữ liệu ứng dụng chính cho đến khi migration được kiểm tra và chấp thuận.

## 1. Mục tiêu và quyết định đã chốt

Phát triển **mùa xếp hạng độc lập cho từng môn thể thao**. Mỗi môn có lịch và trạng thái mùa riêng; một môn có thể đang ở Mùa 2 trong khi môn khác vẫn ở Mùa 1.

**Quy tắc đã thống nhất:**

1. **Season theo sport:** mỗi Season thuộc đúng một `sport_id`; không dùng một mùa chung cho toàn hệ thống.
2. **Soft reset 50% Elo sau mỗi mùa:** `new_rating = floor(final_rating * 0.5)` (rating không âm); tính `rank_tier` mới bằng chính `EloService.tier()` hiện hành.
3. **Lưu kết quả cuối mùa bất biến:** điểm, tier, vị trí, số trận, thắng/thua/hòa của mùa trước phải xem lại được sau khi mở mùa mới.
4. **Không đổi công thức Elo đang chạy:** giữ K=32 và các quy tắc hiện có về rated/unranked, rank floor 0, idempotency của Match Result.
5. **Không biến Tournament thành Season:** `tournaments` vẫn là các giải đấu riêng lẻ; `rank_seasons` là chu kỳ xếp hạng cấp môn thể thao.

**Ví dụ:** Football mùa 1 kết thúc với 350 Elo / GOLD → mùa 2 khởi đầu 175 Elo / BRONZE; thành tích 350 Elo / GOLD của mùa 1 vẫn được lưu. Với 351 Elo → 175 Elo do `floor`.

## 2. Căn cứ source và phạm vi

Đã đối chiếu nhánh `develop` trên GitHub tại thời điểm lập kế hoạch:

- `docs/database/sporthub.dbml`: hiện mô tả 33 bảng, chưa có `rank_seasons` hoặc bảng lưu kết quả Rank cuối mùa.
- `UserSportRank`: mỗi `(user_id, sport_id)` chỉ có một record hiện tại; trường `ratingPoints`, `rankTier`, `rankedMatches`, `wins`, `losses`, `draws`.
- `RankService`: trả Rank cá nhân, leaderboard theo môn và cấp Rank để các module dùng chung; có locking read để tránh stale rating ở MySQL REPEATABLE READ.
- `EloService`: K=32; tier tính từ điểm, mỗi 100 điểm tăng một tier (đến CHALLENGER).
- `MatchLifecycleService.complete`: xác nhận kết quả, khóa rank, cập nhật Elo/thắng thua và ghi Match History trong một transaction.
- `RankController`: `/api/ranks/me` và `/api/ranks/leaderboard` hiện là API có yêu cầu đăng nhập theo contract.

**Lưu ý:** Source trên GitHub có thể tiếp tục thay đổi khi Huy/Đạt merge code. Trước khi code, chạy `git status`, cập nhật nhánh nền và rà soát các interface phụ thuộc. Không lấy tài liệu này làm bằng chứng các module Huy/Đạt đã hoàn thành.

**Trong phạm vi MVP:** database Season, lifecycle, lưu kết quả cuối mùa, reset Elo 50% an toàn, API read/admin, lịch tự động, UI xem mùa hiện tại và mùa trước, kiểm thử + audit.

**Ngoài phạm vi MVP:** thưởng cuối mùa, phần thưởng vật phẩm, season pass, matchmaking, rank decay theo thời gian không thi đấu, thay Elo K-factor, thiết kế lại Bracket/Booking.

## 3. Kiến trúc dữ liệu đề xuất (chưa thực thi DDL)

### 3.1. Bảng mới: `rank_seasons`

| Field đề xuất | Ý nghĩa |
|---|---|
| `id` (PK) | ID mùa |
| `sport_id` (FK → `sports.id`) | Môn thể thao của mùa |
| `season_number` | Số thứ tự mùa theo từng môn; UNIQUE (`sport_id`, `season_number`) |
| `name` | Ví dụ `Football — Season 1` |
| `start_at`, `end_at` | Mốc bắt đầu/kết thúc, xác định rõ múi giờ áp dụng |
| `status` | `UPCOMING`, `ACTIVE`, `CLOSING`, `CLOSED` |
| `reset_ratio` | Mặc định 0.50; **MVP cố định 50%**, không để admin tùy tiện sửa khi đã ACTIVE |
| `closed_at`, `created_at`, `updated_at` | Audit / vận hành |

**Invariant:** tại một thời điểm mỗi `sport_id` có **tối đa một `ACTIVE` hoặc `CLOSING`** (tùy policy mở mùa tiếp theo). Cần thiết kế ràng buộc DB hoặc cơ chế serialization rõ ràng, **không chỉ kiểm tra `exists()` rồi insert**. Có thể dùng generated column + UNIQUE tương thích MySQL 8, kết hợp transaction/locking theo `Sport`.

### 3.2. Bảng mới: `user_season_rank_results`

Lưu snapshot cuối mùa, **không bị sửa khi Elo của mùa mới thay đổi**:

- `id`, `season_id` (FK), `user_id` (FK), UNIQUE (`season_id`, `user_id`).
- `final_rating`, `final_tier`, `final_position` (vị trí xếp hạng với quy tắc đồng điểm rõ ràng).
- `ranked_matches`, `wins`, `losses`, `draws` — thống kê của **riêng mùa vừa kết thúc**.
- `next_season_initial_rating`, `archived_at` — dữ liệu đối soát và thời điểm lưu.
- Xem xét lưu `start_rating` và snapshot `season_start_at` để audit; chốt theo migration thực tế trước khi triển khai.

### 3.3. Điều chỉnh các bảng hiện tại

- `user_sport_ranks`: **MVP vẫn giữ duy nhất một row cho mỗi user + sport**, đại diện điểm và thống kê *mùa hiện tại*. Khi rollover, ghi snapshot trước rồi reset rating/tier, đặt `ranked_matches`, `wins`, `losses`, `draws` về 0. Không được mất lịch sử Match cũ.
- `matches`: đề xuất thêm `rank_season_id` nullable (FK + index). Trận ranked cần gắn với đúng Season **khi bắt đầu thi đấu** (hoặc thời điểm bất biến khác được nhóm chốt), không tính theo mùa đang ACTIVE ở lúc xem History. Trận unranked và trận legacy có thể `NULL`.
- `match_participants`: lưu tiếp rating trước/sau và kết quả như hiện tại; History lọc theo Season bằng quan hệ tới `matches.rank_season_id`. Không thêm dữ liệu trùng khi chưa cần.

**Phải có chiến lược dữ liệu cũ:** record Rank/History đã tạo trước khi có Season là dữ liệu *legacy/pre-season*. Không tự gán mọi trận cũ vào Mùa 1 hay reset rating cũ khi migration; chuẩn bị backfill/report có sự đồng ý riêng.

## 4. Vòng đời mùa và cách reset an toàn

```mermaid
flowchart TD
    A[Admin tạo mùa cho một môn] --> B[UPCOMING]
    B -->|Đến start_at + đủ điều kiện| C[ACTIVE]
    C -->|Đến end_at| D[CLOSING]
    D --> E{Còn trận thuộc mùa đang diễn ra?}
    E -->|Có| F[Chờ xử lý hoặc admin giải quyết]
    F --> E
    E -->|Không| G[Khóa sport / season và chốt leaderboard]
    G --> H[Lưu user_season_rank_results]
    H --> I[Giảm Elo 50% và đặt bộ đếm mùa mới = 0]
    I --> J[Đánh dấu mùa cũ CLOSED]
    J --> K[Kích hoạt mùa mới UPCOMING / ACTIVE theo lịch]
```

**Quy tắc xử lý biên bắt buộc:**

1. `CLOSING` không nhận trận ranked mới gắn vào mùa cũ. Trận đã `IN_PROGRESS` phải hoàn tất/giải quyết theo quy trình trước khi chốt; tuyệt đối không âm thầm tính kết quả ấy vào mùa mới.
2. Một trận đã bind `rank_season_id` không được đổi mùa khi ghi kết quả. Với trận bắt đầu sau mốc kết thúc nhưng chưa được gắn mùa, phải xử lý qua chính sách mở mùa mới; không tự backdate.
3. **Transaction + khóa đúng thứ tự:** Season/Sport lock để loại trừ rollover với complete; giữ nguyên thứ tự khóa user tăng dần trong Match Result. Phải thiết kế thứ tự khóa tổng thể tránh deadlock với Match/Booking/Court; không gắn `@Scheduled` vào code chưa thống nhất concurrency.
4. **Chống reset lặp:** mỗi Season chỉ được close một lần, snapshot có UNIQUE (`season_id`, `user_id`), trạng thái chuyển bằng conditional update/lock; chạy scheduler nhiều lần hoặc retry không được giảm 50% lần hai.
5. **Atomicity theo giới hạn thực tế:** với lượng user lớn, cân nhắc chốt snapshot + reset bằng batch checkpoint/idempotent và trạng thái `CLOSING`, không giữ transaction vô hạn. Thiết kế recovery sau crash; không để nửa số user ở mùa cũ và nửa số user ở mùa mới mà API vẫn báo ACTIVE.
6. **Leaderboard cuối mùa:** quy định đồng điểm (ví dụ `rating DESC`, `user_id ASC`) và cố định `final_position` trong snapshot. Không dùng leaderboard đang thay đổi để tái tạo kết quả mùa đã đóng.
7. Nếu mùa mới chưa được tạo: đóng mùa an toàn, giữ môn ở trạng thái không nhận rated match; thông báo cần Admin mở mùa tiếp. Không tự sinh mùa vô hạn nếu chưa có yêu cầu.

## 5. API đề xuất (chưa phải contract đã implement)

| API | Quyền dự kiến | Mục đích |
|---|---|---|
| `GET /api/rank-seasons/current?sportId=` | User đã đăng nhập | Mùa hiện tại của môn, trạng thái/thời gian |
| `GET /api/rank-seasons?sportId=` | User đã đăng nhập | Danh sách mùa của môn |
| `GET /api/rank-seasons/{seasonId}/leaderboard?page=&size=` | User đã đăng nhập | Bảng xếp hạng **cuối mùa đã CLOSED** |
| `GET /api/rank-seasons/{seasonId}/me` | User đã đăng nhập | Snapshot của chính người dùng |
| `POST /api/admin/rank-seasons` | Permission quản lý Season | Tạo mùa theo môn |
| `POST /api/admin/rank-seasons/{id}/close` | Permission quản lý Season | Yêu cầu close an toàn; có preflight, idempotency |

**Lưu ý API:** permission cụ thể phải thống nhất với `roles/permissions` hiện có; không mặc nhiên mở endpoint cho ADMIN dựa vào frontend. Không nhận `userId` để đọc lịch sử cá nhân của người khác qua `/me`. `GET /api/ranks/me` và `/api/ranks/leaderboard` giữ nguyên hành vi đọc mùa hiện tại để không phá frontend/API cũ. Các response cần thêm season metadata theo cách backward-compatible, có version/contract rõ ràng.

## 6. UI/UX đề xuất

- **Profile:** thẻ Rank mùa hiện tại + chọn môn, nhãn `Season N`; nút **Xem lịch sử mùa**.
- **Trang `/ranks`:** hiển thị tên mùa ACTIVE và thời gian còn lại; chọn Season trước để xem leaderboard chốt, bảo đảm phân biệt bảng *đang diễn ra* và bảng *đã chốt*.
- **Season History:** từng mùa có final rating/tier, hạng cuối mùa, thắng/thua/hòa; empty state cho người chưa tham dự hoặc môn chưa có mùa.
- **Admin:** tạo mùa, xem trạng thái, kiểm tra blockers (trận còn IN_PROGRESS), chủ động close/retry có xác nhận và audit; không có nút "Reset tất cả" thiếu kiểm soát.
- Giữ phong cách SportHub hiện có; responsive, dark mode nếu đang được hỗ trợ; không hardcode rank/mốc ngày.

## 7. Checklist triển khai cho ngày 11/11/2026

### Phase 0 — Chuẩn bị nhánh và baseline

- [ ] Xác nhận code cũ đã push, working tree sạch: `git status`, `git log -1 --oneline`.
- [ ] Tạo `feat/rank-seasons` từ `develop` mới nhất **nếu** phần Hoàng đã merge; nếu chưa, chốt strategy tạo từ feature branch chứa Rank rồi mở PR theo dependency. Không tự merge hoặc force push.
- [ ] Đọc lại DBML, RankService/EloService/MatchLifecycleService, repository, migration và audit gần nhất.
- [ ] Ghi baseline test/backend/frontend thực tế trước thay đổi.

### Phase 1 — Chốt đặc tả dữ liệu/nghiệp vụ

- [ ] Xác nhận mốc timezone (đề xuất UTC lưu DB, hiển thị Asia/Ho_Chi_Minh).
- [ ] Xác nhận khoảng thời gian tùy chỉnh theo môn do Admin nhập; không cố định 3 tháng.
- [ ] Chốt `CLOSING`, xử lý trận dở, trận cross-season, và thời điểm bind season cho match.
- [ ] Chốt chính sách legacy: mùa đầu tiếp nhận Elo có sẵn hay tạo Season 0; cách quy đổi thống kê cũ.
- [ ] Chốt quy tắc đồng điểm, ngày bắt đầu mùa sau, quyền Admin/permission, phương án retry/crash.
- [ ] Rà soát ảnh hưởng module của Huy/Đạt và bản nháp integration contract.

### Phase 2 — Migration & Entity

- [ ] Viết migration MySQL 8 cho bảng Season, snapshot, indexes/FK và `matches.rank_season_id` nullable; cập nhật DBML.
- [ ] Guard preflight schema/version/FK/orphan và backup/rollback plan; không áp dụng lên DB chính.
- [ ] Entity/Repository + test constraint: unique season numbering, một season live mỗi sport, unique snapshot.
- [ ] Test migration trên MySQL **test riêng** và **clone có dữ liệu**; verify không làm đổi Rank/History legacy.

### Phase 3 — Core Season Service

- [ ] Tạo/query/activate Season theo sport, validate khoảng ngày và trạng thái.
- [ ] Tích hợp `MatchLifecycleService.start/complete` với Season binding/locking mà không phá Elo cũ.
- [ ] Implement snapshot close + soft reset 50% + tier + zero season counters + idempotency.
- [ ] Scheduler gọi cùng một service với manual close; tuyệt đối không có logic reset song song ở hai nơi.
- [ ] Thử restart/retry/close cùng lúc và xử lý failure, không reset lặp.

### Phase 4 — API, frontend và tài liệu nhóm

- [ ] REST + DTO + security tests cho User/Admin; API Rank hiện có tiếp tục chạy.
- [ ] Profile/Ranks/Season History/Admin Season UI; loading/empty/error states và mobile.
- [ ] Viết `docs/audits/rank-seasons-implementation-audit.md`, cập nhật hợp đồng tích hợp cho Huy/Đạt.
- [ ] Viết test plan/dữ liệu demo riêng, không dùng fixture để tuyên bố end-to-end Tournament.

### Phase 5 — Kiểm thử chấp nhận & bàn giao

- [ ] Unit tests: `floor(350/2)=175`, `floor(351/2)=175`, 0→0; tier được tính lại bởi EloService.
- [ ] Integration: nhiều môn có mùa độc lập; User A có Rank cả Football/Badminton nhưng chỉ Football reset.
- [ ] Integration: Elo + Match History của mùa cũ bất biến sau rollover; mùa mới counters về 0.
- [ ] Concurrency: complete match đua với close Season; 2 scheduler close cùng lúc; retry sau crash; không mất/nhân đôi điểm hoặc snapshot.
- [ ] Authorization: User không close Season; không đọc dữ liệu riêng của người khác bằng `/me`.
- [ ] Migration smoke test MySQL, frontend tests, production build; **chạy `mvn clean verify` trên local ngoài sandbox**.
- [ ] Chuẩn bị demo: chốt mùa Football nhưng Badminton vẫn ACTIVE; xem lịch sử mùa cũ và bảng xếp hạng mùa mới.
- [ ] Chỉ commit/push nhánh Season sau khi review diff/secrets; mở PR và ghi rõ migration + dependencies.

## 8. Các tiêu chí hoàn thành (Definition of Done)

- [ ] Mỗi môn có Season và lịch độc lập; không có 2 mùa ACTIVE/CLOSING trùng cùng môn.
- [ ] Khi chốt mùa, **100% người có rank thuộc môn đó** được snapshot cuối mùa với dữ liệu và thứ hạng nhất quán.
- [ ] Reset chính xác `floor(final_rating × 0.5)`, tính lại tier, các bộ đếm mùa mới bắt đầu từ 0; không ảnh hưởng môn khác.
- [ ] Scheduler/manual close chạy lặp **không reset hai lần**; có chiến lược an toàn khi đang xử lý Match hoặc crash.
- [ ] Query Rank đang dùng không vỡ; Rank/History cũ có chính sách legacy rõ ràng.
- [ ] API/UI có thể xem lịch sử mùa cũ, leaderboard cuối mùa và mùa hiện tại.
- [ ] Migration kiểm chứng trên MySQL test/clone; audit ghi đúng pass/fail/blocked; không tự nhận đã test production.
- [ ] Các dependency Huy/Đạt được xác nhận hoặc ghi BLOCKED rõ ràng trước demo.

## 9. Rủi ro và quyết định còn mở (không tự suy đoán khi code)

| Vấn đề cần chốt | Đề xuất ban đầu | Vì sao quan trọng |
|---|---|---|
| Elo đã có trước Season | Lưu thành `legacy/pre-season`; quyết định có tiếp nhận làm điểm đầu Season 1 | Tránh đổi sai lịch sử |
| Trận qua ngày giao mùa | Bind một lần khi START; CLOSING chờ match đang chạy | Tránh một trận cập nhật nhầm hai mùa |
| Xếp hạng đồng điểm | `rating DESC`, `userId ASC` | Snapshot final_position tái lập được |
| Số liệu thắng/thua | Là số liệu mùa hiện tại, reset 0 sau khi archive | Không nhầm thống kê all-time |
| Sport chưa có Season | API trả trạng thái rõ; rated match fail closed hoặc giữ legacy theo quyết định | Tránh tính điểm ngầm |
| Lượng user lớn / scheduler crash | Batch checkpoint/idempotent + state `CLOSING` | Tránh reset nửa vời |
| Thi đấu và đóng mùa cùng lúc | Thiết kế global lock order với Match/Rank/Court/Booking | Tránh deadlock và sai Elo |

## 10. Buổi làm đầu tiên ngày mai

**Mục tiêu buổi đầu:** Chốt đặc tả và xây **migration + entity/schema** an toàn; chưa bật scheduler/reset lên database thật.

1. Xác nhận nhánh `feat/rank-seasons` và baseline đã được push/merge đúng cách.
2. Đối chiếu schema/contract mới nhất với những thay đổi Huy/Đạt.
3. Chốt 6 quyết định còn mở ở mục 9, ưu tiên legacy và trận xuyên mùa.
4. Cho Codex implement riêng **Phase 1–2** trong nhánh Season (không code toàn bộ cùng lúc); xuất audit + test migration.
5. Review audit/migration, rồi mới sang Season Service và kết nối Match Lifecycle.

---

**Ghi chú:** Kế hoạch là tài liệu triển khai, không phải khẳng định phần Season đã được viết hoặc thử nghiệm thành công. Mọi thay đổi DDL/DML lên database ứng dụng cần backup, clone verification và chấp thuận riêng.
