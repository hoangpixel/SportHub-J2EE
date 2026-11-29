# Support Policy B — Final acceptance (academic project)

Ngày 20/11/2026. Owner đã quyết định chấp nhận các coverage gaps Browser còn lại trong phạm vi đồ án học tập.

**POLICY B: ACCEPTED FOR ACADEMIC PROJECT SCOPE.** Không phải production-ready, không phải approval rollout, migration, gửi Gmail thêm hoặc bật email dài hạn.

## 1. Kết quả được nghiệm thu

| Hạng mục | Trạng thái | Phạm vi / nguồn |
|---|---|---|
| Backend offline | 300 PASS | Offline allowlist đã cô lập; tests external/unknown loại khỏi scope không được coi PASS |
| Frontend offline | 147 PASS | Suite jsdom/mock đã chạy trước đây |
| MySQL REST E2E | PASS trong phạm vi đã thử | 198 assertions PASS sau sửa expectation harness, không suy exhaustive coverage |
| MySQL realtime | 6/6 PASS | Recipient matrix và revoke đã thử |
| Browser Edge thật | 23 checks PASS; **PARTIAL — OWNER ACCEPTED WITH KNOWN LIMITATIONS** | Giữ nguyên PARTIAL, không đổi NOT RUN thành PASS |
| Gmail E2E | **PASS, owner-assisted** | 6 SMTP accepted, 6 Message-ID khác nhau; owner-reported U=2/A=2/G=2/N=0 |
| Policy B | **ACCEPTED FOR ACADEMIC PROJECT SCOPE** | Quyết định owner trong cuộc trò chuyện ngày 20/11/2026 |

Gmail Inbox/Spam do **owner kiểm tra trực tiếp**; Codex đọc resolver/SMTP receipts và read-only DB postcheck, không tự truy cập Gmail. N nằm trong allowlist nhưng không được resolver chọn; không dùng allowlist block để ép negative PASS. Không có unexpected recipient/duplicate theo receipts và số lượng owner báo. Chưa đối chiếu từng Inbox header Message-ID hoặc thời gian negative observation định lượng.

Các lỗi harness trước vẫn giữ evidence: initial email-field expectation, hidden SweetAlert textarea selector và history combobox selector. Không xóa failed runs, không mô tả mọi lần chạy đều PASS.

## 2. Phạm vi chức năng

- GENERAL cần STAFF ACTIVE với GENERAL permission tường minh; VIEW-only không ghi.
- SCOPED giữ permission/grant đúng customer/resource; OWNER thêm ownership, GENERAL không bypass SCOPED.
- ADMIN ACTIVE global; USER isolation; multi-role không bỏ ownership check.
- Listing SQL/count/pagination và detail/messages/events/resolver/realtime dùng authorization tương ứng; backend recheck quyền khi ghi.
- UI có live profile route guard, 403 fail-closed, cache replacement và generation/revision fences.
- Email text, after-commit, fresh resolver, dedup process-local; SMTP failure không rollback Support đã commit.
- Policy B không thêm schema/Entity hoặc Flyway migration. Không sửa V1/V2/canonical/DBML trong nghiệm thu.

## 3. Backlog đã chấp nhận nhưng CHƯA hoàn tất

Backlog chi tiết tại [docs/support-policy-b.md](../support-policy-b.md). Mọi dòng giữ trạng thái thật:

| ID | Phạm vi chưa chứng minh / vấn đề | Trạng thái |
|---|---|---|
| BROWSER-01 | Revoke trên loaded prefix >50 kết hợp ticket chuyển page 0/page 1 | NOT RUN kết hợp; hai phần đã thử riêng |
| BROWSER-02 | PB-04 old HTTP-error đến sau new allowed route check | NOT RUN nhánh này; old allowed 200 sau new forbidden đã thử |
| BROWSER-03 | Toàn bộ customer history pagination, concurrent contexts/multi-tab cross-account | PARTIAL coverage |
| RACE-01 | Mọi timing request/revoke/logout, authorize→SMTP, concurrent scope/page shifts | NOT EXHAUSTIVE |
| UI-01 | Header desktop contrast, full accessibility và mọi staff/mobile variant | OPEN observation / chưa audit đầy đủ |
| MAIL-01 | SMTP thật cho mọi venue/tournament/OWNER permutation | NOT RUN; campaign GENERAL đã PASS |
| MAIL-02 | Live SMTP failure/uncertain delivery/restart, durable delivery | NOT RUN live; dedup chỉ in-process, không outbox/exactly-once/auto retry |
| MAIL-03 | Inbox per-message header correlation, Inbox-vs-Spam và cửa sổ quan sát negative | Chưa đủ evidence chi tiết; aggregate owner-reported đã được chấp nhận |
| DOC-01 | Sai lệch DBML lịch sử: Ref/type/default/index precision | OPEN, không sửa trong scope |

Quyết định academic acceptance không đóng backlog, không tự triển khai production hardening. Không bật retry hoặc gửi thêm để bù; mọi task tiếp theo cần phạm vi riêng.

## 4. Evidence và trạng thái môi trường

Evidence local đã được đọc ở các lượt nghiệm thu, không chạy lại trong lượt tài liệu:

~~~text
.audit-local/policy-b-full-offline-20261119-1795080773783/report.md
.audit-local/policy-b-api-e2e-20261119-1795091335472/report.md
.audit-local/policy-b-browser-live-20261119-1795094098246/report.md
.audit-local/policy-b-gmail-final-verification-20261120-1795143790761/report.md
~~~

Theo hậu kiểm Gmail trước lượt này: database E2E riêng có 22 users/60 conversations/81 messages; nhóm fixture cũ giữ counts 18/58/76; schema 27 tables/251 columns/48 FK, V1/V2 checksums không đổi. Đây không phải một database query mới trong lượt tài liệu. Không thay đổi, reset hoặc cleanup fixtures.

.audit-local/ đã ignore: raw receipts/logs, owner mailbox approval, native browser profiles/session data, compiled launchers và local evidence **không nằm trong commit đề xuất**. Không upload/archive cả thư mục; nếu cần chia sẻ chứng cứ phải review từng artifact đã làm sạch. Báo cáo này chỉ lưu tổng hợp không có mailbox thực, secret, Message-ID hoặc raw payload. Git checkpoint không phải backup toàn bộ working tree/database.

## 5. Git inventory và phân loại

Branch feat/email-notifications; HEAD trước lượt tài liệu 6da5934be385ef634a95d5a9f7a7486552f3b25e. Upstream local cache origin/feat/email-notifications cùng SHA tại lúc đọc; **chưa xác minh GitHub live trong lượt này**. Không kết luận remote hiện tại chưa tiến lên từ cached ref.

Phạm vi Policy B đề xuất: **20 paths = 9 backend + 9 frontend + 2 docs**, gồm 19 paths Policy B đã có và báo cáo nghiệm thu mới. Không phải toàn bộ working tree.

Hậu kiểm `git status --short --untracked-files=all`: **61 paths = 20 Policy B + 9 deletions HOLD + 2 legacy SQL + 30 untracked có trước**. Index rỗng. `git diff --check` exit 0; các cảnh báo LF→CRLF không phải whitespace error và không được xử lý bằng sửa config/file ngoài scope. Hai tài liệu untracked được kiểm tra riêng: không trailing whitespace, có newline cuối và không chứa mailbox Gmail thực. Chưa phải staged-content secrets scan.

### Commit 1 — backend, 9 paths

Message: feat(support): enforce Policy B access and notification scope

~~~text
sporthub-api/src/main/java/com/sporthub/constant/Permissions.java
sporthub-api/src/main/java/com/sporthub/dto/response/SupportConversationResponse.java
sporthub-api/src/main/java/com/sporthub/seeder/PermissionSeeder.java
sporthub-api/src/main/java/com/sporthub/service/SupportAccessPolicy.java
sporthub-api/src/main/java/com/sporthub/service/SupportService.java
sporthub-api/src/main/java/com/sporthub/service/supportmail/SupportEmailRecipientResolver.java
sporthub-api/src/test/java/com/sporthub/service/SupportPolicyBTest.java
sporthub-api/src/test/java/com/sporthub/service/SupportServiceIntegrationTest.java
sporthub-api/src/test/java/com/sporthub/service/SupportEmailIntegrationTest.java
~~~

### Commit 2 — frontend, 9 paths

Message: fix(ui): enforce current Support permissions and stale response guards

~~~text
sporthub-user/src/App.jsx
sporthub-user/src/admin/components/admin-shell.jsx
sporthub-user/src/admin/pages/messages.jsx
sporthub-user/src/admin/pages/messages.test.jsx
sporthub-user/src/admin/components/admin-shell.support.test.jsx
sporthub-user/src/components/auth/SupportAccessRoute.jsx
sporthub-user/src/components/auth/SupportAccessRoute.test.jsx
sporthub-user/src/services/supportAccess.js
sporthub-user/src/services/supportAccess.test.js
~~~

### Commit 3 — docs, 2 paths

Message: docs(support): record academic acceptance and known limitations

~~~text
docs/support-policy-b.md
docs/audits/support-policy-b-final-acceptance-20261120.md
~~~

### Thay đổi có trước, KHÔNG đưa vào ba commit trên

- Chín deletions HOLD bên dưới: không stage/restore/commit.
- Hai SQL Google/Support lịch sử 20261104_google_password_nullable.sql và 20261104_google_support.sql: status từng báo M nhưng read-only git diff/numstat hiện không có textual delta; có LF→CRLF warnings. Không normalize, restage hoặc sửa Git configuration; loại khỏi Policy B scope và review riêng nếu còn báo thay đổi.
- Tài liệu audit/checkpoint Email cũ, docs/audits/evidence/, docs/database/backups/, docs/database/baselines/, docs/database/bootstrap_fresh_e2e_20261118.sql và sporthub-api/scripts/email-c2-input-controller*.cjs: thay đổi có trước, không tự commit theo approval Policy B.
- .env thật, secrets, raw database dumps, .audit-local/, browser profiles, logs/build output: không stage. Không đọc .env/credentials để lập báo cáo.

Chín HOLD paths:

~~~text
docs/audits/hoang-integration-contracts.md
docs/audits/hoang-j2ee-final-audit.md
docs/audits/hoang-j2ee-review-round-2.md
docs/audits/hoang-match-history-fk-fix.md
docs/audits/hoang-rank-ui-redesign.md
docs/audits/hoang-ui-and-sql-seed-audit.md
docs/database/dev-seeds/README.md
docs/database/dev-seeds/sporthub-rank-history-cleanup.sql
docs/database/dev-seeds/sporthub-rank-history-seed.sql
~~~

Nếu không stage deletions, các file HOLD vẫn có trong HEAD/remote, nhưng working tree local vẫn thiếu chúng. Ba dev-seed files thiếu ảnh hưởng khả năng tái tạo fixture Rank bằng scripts tại local; không coi checkpoint Policy B là đã giải quyết chuyện đó. Không restore khi chưa có owner approval riêng.

## 6. Kế hoạch commit/push — CHỈ ĐỀ XUẤT

**Chưa được phép staging/commit/push trong lượt này.** Cần owner review manifest cuối và approval riêng. Không dùng git add ., git add -A hoặc bulk git add -u.

Sau approval Git mới:

1. Xác minh branch/HEAD/index rỗng, hash/code không drift và toàn bộ 20 paths; source/test phải đúng trạng thái đã test. Có file thay đổi thêm hoặc staged ngoài scope thì STOP, không tự reset/unstage/restore.
2. Xác minh remote thật bằng lệnh read-only sau; remote cần còn đúng baseline đã review. Nếu remote tiến lên/diverge, không tự merge/rebase/force push. Nếu không kết nối được remote, dừng trước commit/push theo checkpoint plan.

~~~powershell
git ls-remote origin refs/heads/feat/email-notifications
git rev-parse HEAD
~~~

3. Chỉ stage **một nhóm explicit paths** ở trên mỗi lần. Ví dụ tạo mảng $backend/$frontend/$docs bằng đúng danh sách tương ứng rồi dùng git add -- $backend. Không stage cả 20 để vô tình commit hết vào commit đầu.
4. Trước mỗi commit: git diff --cached --name-status, git diff --cached --check, kiểm tra staged contents và scoped secrets scan. Xác nhận không deletion HOLD, .env, raw evidence/dumps/build output. Chưa chạy staged secret scan vì index hiện rỗng; không thay cho bước này bằng kết quả nghiệm thu chức năng.
5. Commit từng nhóm bằng đúng message, kiểm tra git show --stat và names thực tế; sau mỗi commit index phải rỗng trước nhóm kế. Chỉ khi cả ba commit đúng phạm vi mới chuẩn bị push. Không tạo commit phụ cho evidence.
6. Trước push: git ls-remote lại, bảo đảm remote vẫn baseline; cached refs không đủ. Nếu bị từ chối, giữ local commits và STOP, không force hoặc tự tích hợp.

~~~powershell
git push origin HEAD:refs/heads/feat/email-notifications
git rev-parse HEAD
git ls-remote origin refs/heads/feat/email-notifications
git status --short --untracked-files=all
~~~

7. Đối chiếu remote SHA=local HEAD, remote tree chứa đủ 20 paths và commit không chứa chín deletions HOLD; báo mọi nội dung local vẫn chưa được backup remote.

## 7. Kết luận và bảo toàn lượt này

Owner acceptance đã được ghi nhận **chỉ trong tài liệu**. Chỉ docs/support-policy-b.md và báo cáo này được thêm/sửa ở repository; production source/test/database/migrations/DBML không thay đổi. Không tests/build/server/SMTP/migration hoặc network push. Không stage/commit/push.

**Academic acceptance: CONFIRMED. Git staging/commit/push: PENDING OWNER REVIEW.** Không coi quyết định chấp nhận học tập là production readiness hoặc Git mutation approval.
