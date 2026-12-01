# Email Notifications Phase 2.5 — Stage B backup/restore readiness

Khởi tạo **16/11/2026**, nghiệm thu B2 **17/11/2026** · Branch **feat/email-notifications**, base HEAD **a0f41e8**.

**Cập nhật nghiệm thu 17/11/2026: Stage B2 DONE/PASS — `restoreVerified=true`.** CREATE database và full restore đã chạy trong lượt B2 trước khi gián đoạn; lượt tiếp tục chỉ đọc log/evidence và chạy **một SELECT** xác minh live, không chạy lại CREATE/restore/DDL/DML. Xem **mục 11**, [receipt B2 trước gián đoạn](evidence/email-stage-b2-restore-20261117.json) và [evidence nghiệm thu mới](evidence/email-stage-b2-resume-acceptance-20261117.json). Nguồn Email không drift; cả nguồn và restore đủ 24 bảng, mỗi bảng 0 dòng. Chỉ nghiệm thu round-trip **core schema rỗng**, chưa Password Reset/data-preservation acceptance hoặc Stage C.

Mục 1–9 giữ snapshot/readiness ngày 16/11; mục 10 giữ kết quả backup-only trước approval B2. Các trạng thái “chưa restore/restoreVerified=false” tại đó là lịch sử đúng thời điểm, không phải trạng thái mới nhất. Mục 11 ghi nghiệm thu B2; không sửa bytes của artifact hoặc receipt cũ để đổi lịch sử.

## 1. Phạm vi lượt này và evidence Stage A

Đã đọc [audit Stage A mục 15](email-notifications-schema-baseline-report.md) và [receipt/evidence Stage A](evidence/email-stage-a-import-20261116.json). Đối chiếu branch/working tree, giữ nguyên **11 tracked deletions**, source/config/DBML/migration và các thay đổi có sẵn. Không đọc `.env`, password, JWT/HMAC/Gmail secret; không commit/push/merge.

| File/evidence | SHA-256 kiểm lại |
|---|---|
| Stage A reviewed artifact | **768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C** |
| Stage A receipt JSON | **F8C1814E951B5FA1659F7D7A49376CD46B19E8BCE4BE759772FED29742C8E94C** |

Không lấy artifact Stage A hoặc dump cũ từ `sporthub_j2ee` làm “backup mới”. **Nguồn backup Stage B duy nhất:** `localhost:3306/sporthub_j2ee_email_testing`. Không đọc business data hoặc export SQL từ source/Rank Seasons/restore cũ; chỉ đọc metadata của tên restore đề xuất.

## 2. Kiểm chứng live nguồn và tên restore

Trong tab Workbench riêng `SQL File 8`, chạy một SELECT read-only cho 1 context + 24 full table-definition rows + 24 exact COUNT(*) rows, tổng **49 rows**. Lưu **result-grid metadata/counts** để so sánh; đây không phải SQL backup/dump, không chứa business row values hoặc lệnh tái tạo database.

Timestamp server: **2026-11-16 13:24:29.413024 UTC = 20:24:29.413024 UTC+07**. [Evidence readiness](evidence/email-stage-b-readiness-20261116.json) ghi kết quả và hashes; metadata CSV local SHA-256 **EC793DF4E6950303B36C2A1B2D95789100ED2B161A8448E0DE7D663964263C3E**.

| Check | Kết quả actual |
|---|---|
| Server | localhost:3306, MySQL **8.0.46** |
| UUID | **24841f12-98af-11f1-b17e-047c16aa0506** |
| Source | sporthub_j2ee_email_testing, utf8mb4/utf8mb4_0900_ai_ci |
| Tables / columns / FK | **24 / 220 / 47** |
| PK / UNIQUE / nonunique indexes | **24 / 16 / 40** |
| CHECK / ENFORCED CHECK / identity | **2 / 2 / 22** |
| Source views/routines/events/triggers/cross-schema FK | **0 mỗi loại** |
| 24 exact COUNT(*) | **0 từng bảng**, tổng **0** |
| Full table definitions vs Stage A | **24/24 khớp**, không mismatch |
| Proposed restore schema | **sporthub_j2ee_email_restore_verify: exists=0** |
| Restore objects/routines/events/triggers | **0 mỗi loại**, charset/collation NULL vì schema chưa tồn tại |
| Metadata visibility / PROCESS visibility | **1 / 1** |

Digest canonical full schema nguồn mới và Stage A đều:

```text
75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C
```

Digest so toàn bộ metadata table objects, gồm engine/collation/comment/type/identity counter, columns/types/nullable/default/generated/charset/collation/comments, PK/UNIQUE/index order/prefix/expression/visibility, FK names/endpoints/actions, CHECK expressions/ENFORCED. Chỉ sắp array theo ordinal/name và object keys để JSON có thứ tự ổn định; không bỏ định nghĩa hoặc che drift. Exact row-count map cũng khớp Stage A. Không tuyên bố đã chạy lại 2.948 assertion của Stage A: lượt này deep-compare 24 full nested definitions với receipt live đã nghiệm thu.

Không dùng snapshot để đảm bảo tên restore sẽ còn vắng hoặc writer/DDL không chạy lại ở tương lai. Trước backup và restore phải lặp metadata + operator ownership và owner xác nhận cửa sổ source/restore writers/DDL stopped. Không KILL/dừng service/REVOKE hoặc đổi global read-only. Source historical Support/Rank drift được giữ nguyên, Password Reset columns/tables vẫn chưa có như Stage A; không sửa chúng trong Stage B.

## 3. Những artifact đã chuẩn bị, chưa execute

- [Source + restore-name preflight SELECT](../database/backups/20261116_email_stage_b_source_preflight_readonly.sql): query read-only đã dùng, 49 evidence rows; qualify mọi exact COUNT(*) vào Email source, không database khác.
- [Post-restore SELECT](../database/backups/20261116_email_stage_b_restore_postcheck_readonly.sql): chuẩn bị theo trusted query generator với **target cố định** sporthub_j2ee_email_restore_verify; đủ metadata + exact counts 24 bảng; **chưa chạy** vì restore schema chưa tồn tại.
- [Restore guard template](../database/backups/20261116_email_stage_b_restore_guard.template.sql): **chưa phải restore artifact/backup**, chỉ có session guard, chưa có business DDL. Exact restore schema/UUID/version/port, FK/UNIQUE/strict/empty/ack; placeholder hashes cố ý không thể qua guard. Dùng CAST AS BINARY để tránh warning cú pháp BINARY cũ, không sửa artifact Stage A.
- [Manifest template](../database/backups/20261116_email_stage_b_backup_manifest.template.json): raw backup hash/body hash/execution hash/time/exit code còn **NULL**, restoreVerified=false. Khi thực hiện tạo manifest riêng có evidence thật, không đổi template thành fake receipt.

Không tạo raw SQL backup, không đọc một file backup mới hoặc chuẩn hóa một dump chưa tồn tại. CSV metadata digest, Stage A artifact hash và schema digest **không phải backup checksum**.

## 4. Quy trình backup/export đề xuất — CHƯA CHẠY

### Nguồn và local outputs chính xác

Chỉ nguồn **localhost:3306/sporthub_j2ee_email_testing**, UUID trên. Chạy preflight lại, kiểm source vẫn match Stage A và 0 rows; dừng nếu drift/nonempty/mất visibility hoặc writer gate không đạt. Không chạy application/main/seeders, không tự đổi datasource.

Local paths đề xuất (ngoài repository/OneDrive):

```text
C:\DB_Backups\email-stage-b-20261116\sporthub_j2ee_email_testing.structure.raw.sql
C:\DB_Backups\email-stage-b-20261116\backup-export.log
C:\DB_Backups\email-stage-b-20261116\backup-manifest.json
```

Đã kiểm tra filesystem read-only: `C:\DB_Backups` tồn tại; run directory và raw path trên **chưa tồn tại**. Chưa tạo thư mục/file này. Nếu path tồn tại lúc thực hiện thì dừng, không ghi đè; chọn run path mới và ghi rõ trong manifest. Raw backup không đưa vào Git. Đây là schema rỗng hiện tại; không dùng policy lưu file này cho backup dữ liệu thật trong tương lai.

### Export method ưu tiên: Workbench đã xác thực sẵn

Sau approval backup-only: **Server → Data Export** trên connection endpoint/UUID đã kiểm, chọn **duy nhất Email source và đủ 24 bảng**, Dump Structure Only → Export to Self-Contained File; **không Include Create Schema**, không database khác. Inventory hiện views/routines/events/triggers=0; nếu phát sinh object ngoài bộ core thì dừng/review, không skip âm thầm để báo backup đủ.

Chọn single transaction, không lock source tables/không dump data; Advanced Options tắt add-drop-table nếu GUI hỗ trợ. Kiểm actual mysqldump command trong export log trước/khởi chạy; không đọc temp credentials file, không lưu password vào log. Nếu authentication prompt xuất hiện, owner tự đăng nhập. Không sửa hoặc tạo login-path/credential để tự bypass.

Workbench export có thể vẫn sinh executable wrappers tắt FK/UNIQUE. **Export thành công không đồng nghĩa raw SQL được phép restore**. Giữ raw nguyên bytes và phải review mục 5. [Workbench export/import manual](https://dev.mysql.com/doc/workbench/en/wb-admin-export-import-management.html).

### CLI alternative cho owner — không chạy trong lượt readiness

mysqldump client local đã kiểm version **8.0.46**. Nếu owner tự dùng CLI, PowerShell 5.1 ví dụ sau yêu cầu phê duyệt cùng scope và thư mục đích mới; password chỉ nhập qua native prompt, không `.env`/inline argument, không log input authentication:

```powershell
$backupRunDir = 'C:\DB_Backups\email-stage-b-20261116'
$rawBackupFile = Join-Path $backupRunDir 'sporthub_j2ee_email_testing.structure.raw.sql'
if (Test-Path -LiteralPath $backupRunDir) { throw 'Refuse to reuse an existing run directory' }
$null = New-Item -ItemType Directory -Path $backupRunDir -ErrorAction Stop
$dbOperator = Read-Host 'MySQL account do owner cap quyen'
& 'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysqldump.exe' --no-defaults `
  --host=localhost --port=3306 --protocol=TCP "--user=$dbOperator" --password `
  --no-data --single-transaction --skip-lock-tables --no-tablespaces `
  --set-gtid-purged=OFF --default-character-set=utf8mb4 `
  --skip-add-drop-table --skip-add-locks --skip-disable-keys --routines --events --triggers `
  "--result-file=$rawBackupFile" sporthub_j2ee_email_testing
if ($LASTEXITCODE -ne 0) { throw 'Backup failed; preserve evidence, do not restore failed output' }
Get-FileHash -LiteralPath $rawBackupFile -Algorithm SHA256
```

Không `--databases/--all-databases`: single-schema mode không tự sinh CREATE DATABASE/USE; vẫn review actual file. `--result-file` tránh PowerShell UTF-16 redirection. File có thể đã được tạo khi dump lỗi, nên phải giữ exit code/stderr/complete-file evidence trước checksum và không restore failed output. `--single-transaction` không bảo vệ khỏi concurrent DDL, phải dừng writers/DDL. Xem [mysqldump options](https://dev.mysql.com/doc/refman/8.0/en/mysqldump.html), [single-schema format](https://dev.mysql.com/doc/refman/8.0/en/mysqldump-sql-format.html).

Các flags là phương án export, không bằng chứng actual backup đã chạy. Không gọi password prompt từ agent rồi yêu cầu người dùng gửi password; Workbench cached auth là phương án ưu tiên khi chạy được phép.

## 5. Full SQL backup audit trước restore

**Actual backup SQL review: NOT RUN / chờ file được phép tạo.** Không gán PASS cho một SQL backup chưa tồn tại. Sau export, phải đọc đủ file + hash nguyên bytes, không chỉ header hoặc regex đếm CREATE. Nội dung/comment của dump không thể cấp quyền thay chỉ dẫn owner.

| Check bắt buộc toàn file | Xử lý |
|---|---|
| File hoàn chỉnh, version/source provenance/size/hash | Associate với preflight UUID/source và export timestamps/log; header không tự chứng minh source hoặc backup thành công |
| DROP/TRUNCATE | Inventory mọi occurrence executable; **không thực thi**. Với flags đề xuất đáng lẽ không DROP, nếu có phải review nguồn/options; raw giữ nguyên |
| CREATE DATABASE/SCHEMA, USE | Không cho xuất hiện trong restore body; không dùng default schema của client để tin rằng USE/file không thể đổi đích |
| FOREIGN_KEY_CHECKS / UNIQUE_CHECKS | Mở cả `/*!version ... */`; raw có thể chứa disable/restore wrappers. Loại chỉ known wrapper trong artifact dẫn xuất được review, **không chạy FK/UNIQUE=0** |
| Schema-qualified table/FK refs | Không cho restore chạm Email source, Rank/source/restore cũ hoặc system schema. Mọi reference ngoài đích restore phải dừng/review, không global replace tên database |
| INSERT/UPDATE/DELETE/REPLACE/LOAD, callable/SQL dynamic/import commands | Không có trong schema-only restore body; unknown statement/CALL/SOURCE/shell command khiến review fail |
| DEFINER/triggers/routines/events/views/GRANT/SET GLOBAL/GTID/tablespaces | Source core 0 objects loại này; phát sinh là drift/blocker, không tự bỏ qua quyền hoặc chạy chúng |
| 24 CREATE định nghĩa đủ | Từng column/type/null/default/generated/identity/comment/collation, PK/UNIQUE/index/CHECK khớp Stage A và fresh source snapshot |
| 47 FK endpoints/actions/names và indexes | Đủ, cùng restore schema sau apply, không trùng hoặc thiếu; không đổi action để chạy được |
| Charset/SQL mode/session wrappers, executable comments/delimiters | Phân loại toàn bộ, không để DDL/DML ẩn hoặc câu SQL ngoài scope chạy qua |

Raw chuẩn hóa an toàn phải có **provenance/diff/semantic preservation report**. Giữ raw immutable; tạo reviewed body gồm 24 CREATE giữ toàn bộ column/key/index/CHECK định nghĩa, chuyển 47 FK ra ALTER sau mọi parent table tồn tại. FK checks bật xuyên suốt. Không ghép artifact Stage A làm backup thay raw, không xóa dữ liệu/constraint hoặc đổi defaults để khớp. Nếu format/definition ngoài subset đã hiểu, dừng và review thủ công thay vì regex sửa mù.

Manifest thực tế lưu ít nhất **3 hashes khác nhau**: raw backup SHA-256, safe restore-body SHA-256 và full execution artifact SHA-256 (guard + body). Hash body tách guard tránh self-reference; full execution hash lưu bên ngoài file. Chỉ điền concrete hashes sau raw/full review, rồi trình owner **approval restore DDL riêng** với exact bytes/hash; không đặt ack từ template trước evidence.

Guard chỉ so session variables với expected hash literals; không đọc/tính hash file local. Operator/tool phải kiểm actual bytes offline ngay trước thực thi và đối chiếu manifest. Không dùng acknowledgment/hash variables làm bằng chứng backup thành công.

## 6. Restore rehearsal thiết kế — chưa được phê duyệt/không chạy

Đích duy nhất đề xuất **localhost:3306/sporthub_j2ee_email_restore_verify**, cùng UUID. Xác minh lại **chưa tồn tại** trước CREATE; nếu đã xuất hiện dù rỗng thì dừng, không IF NOT EXISTS/import đè hoặc tự tiếp nhận. Không dùng các schema restore Rank Seasons cũ.

DDL chính xác sẽ trình ở approval restore sau khi backup review/hash có thật:

```sql
CREATE DATABASE sporthub_j2ee_email_restore_verify
  CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
```

Sau CREATE, recheck schema target trống mọi objects/charset/collation/visibility. Chỉ preamble chọn **restore target**, expected UUID và backup/body hashes đã duyệt + ack writers stopped, rồi final reviewed guard + **24 CREATE TABLE / 47 FK ALTER** trong cùng session/operator. Không ghi Email source; không dùng restore wizard mới mất session variables. Client stop-on-first-error phải probe bằng SELECT/sentinel trước ghi; không --force hoặc reconnect rồi tiếp tục. Template hiện cố ý không qua guard vì hashes chưa có; **chưa phải execution artifact**.

Trước/sau backup và sau restore đều đọc lại source: definitions digest + 24 exact row counts phải không đổi. Không chỉ metadata PASS ở source mà coi restore PASS; restore phải được tạo và đối chiếu live thật.

## 7. Hậu kiểm và tiêu chí restoreVerified

[Post-restore SQL](../database/backups/20261116_email_stage_b_restore_postcheck_readonly.sql) đã chuẩn bị và kiểm offline; **chưa chạy**, target chưa tồn tại. Sau approval/apply phải thu đủ 49 evidence rows trên restore + snapshot nguồn trước/sau:

- Đúng host/UUID, DATABASE()=restore target, version 8.0.46; FK/UNIQUE/strict bật, charset/collation đúng; operator không đổi/reconnect.
- Đủ exact 24 tên bảng, **220 cột/47 FK/24 PK/16 UNIQUE/40 nonunique indexes/2 ENFORCED CHECK/22 identity**, không view/routine/event/trigger, không extra tables/reset/seed/Season objects.
- So **full nested metadata definitions** với Stage A và source mới, không chỉ counts. **Sau khi đã chứng minh tất cả actual FK parents ở đúng restore target**, chỉ map field metadata FK parentSchema của restore sang literal nguồn `sporthub_j2ee_email_testing` để so digest hiện tại ở mục 2; đây là nhãn đối chiếu, không đổi SQL/reference vật lý. Không sửa SQL strings tùy ý hoặc che cross-schema refs. Column/index/FK/CHECK names/types/null/default/order/actions/collation/ENFORCED/identity counters vẫn so đủ.
- **Exact COUNT(*) từng bảng đều 0**, đủ 24 bảng. Không dùng TABLE_ROWS estimate hoặc tạo fixture data để cho backup có rows.
- Source before/after definitions và counts không đổi, execution log đủ receipt/time/server/hash/errors/warnings, raw backup/full artifact checksums còn đúng.
- Chỉ sau restore thật + các bước trên PASS mới ghi **restoreVerified=true**. Metadata source PASS hiện tại không chứng minh restore chạy được.

**Giới hạn bắt buộc:** một schema-only backup và restore của database rỗng chỉ chứng minh schema round-trip của core tại snapshot đã review. **Không chứng minh dữ liệu người dùng/password hashes/provider/Rank/History được bảo toàn qua data backup**, point-in-time recovery, concurrency hay hoạt động Password Reset. Hai reset tables/version chưa có; không chạy constraint-behavior DML hoặc fixture trong Stage B. Không tự bắt đầu Stage C/migration sau rehearsal.

## 8. Log và recovery plan

Log export ghi exact source/UUID/tool version/options (không password/temp credential contents), time start/end, exit code/stderr/warnings, size/hash, complete-file review. Log restore ghi approved raw/body/full hashes, preflight/operator sessions, CREATE/guard và từng CREATE/FK action, error/warning/receipt, post-checks nguồn/đích. Không gán “BUILD SUCCESS” hoặc test PASS thay bằng chứng DB thực tế.

| Lỗi/state | Hành động |
|---|---|
| Source drift/nonzero rows/UUID khác/tên restore đã tồn tại | Dừng trước export/DDL tương ứng; không tự reset hoặc chọn database khác |
| Export fail/partial file/no complete footer/quyền thiếu | Giữ failed artifact/log có status FAIL, không restore, không overwrite backup khác |
| Backup SQL có unknown/unsafe statement hoặc definitions drift | Không CREATE/restore; trình review/delta artifact, không sửa raw hoặc ép PASS |
| Restore CREATE DB fail và xác minh đích vắng | Owner xử lý quyền; không tự GRANT, recheck trước thử lại |
| DB restore đã tạo, 0 objects nhưng guard fail | Giữ DB rỗng/evidence; chỉ sửa prerequisites trong scope approval còn hợp lệ; không tự drop |
| Đã có CREATE TABLE/FK commit, timeout hoặc mất kết nối | **PARTIAL DDL / STOP**; giữ nguyên schema/log, kiểm kê chỉ đọc. Không reconnect rồi tiếp tục/rerun/import đè/DROP-recreate |
| Post-check fail | Không ghi restoreVerified=true. Trình reviewed forward-recovery có approval riêng; không sửa source hoặc bỏ constraints |

DDL implicit commit nên không whole-script rollback. Không cung cấp down script DROP, không tự cleanup schema restore sau rehearsal; cleanup destructive nếu cần là approval khác.

## 9. Kết quả lượt readiness và approval gate duy nhất

| Hạng mục | Trạng thái actual |
|---|---|
| Stage A evidence/branch/hash/11 deletions | DONE, nguyên vẹn |
| Source live full schema + exact empty counts | **PASS**, 24 full definitions/digest và 24 counts khớp Stage A |
| Restore-name availability | **PASS_AT_SNAPSHOT**, schema chưa tồn tại |
| Quy trình/guard/manifest/post-check chuẩn bị | DONE_OFFLINE, chưa execute |
| Offline verification | 2 SELECT-only query files, mỗi file exact-count đủ 24 table names; guard placeholder không thể đạt hash precondition; manifest parse/hash/evidence links đạt. Guard syntax/native restore chưa execute |
| Raw backup / raw backup SHA-256 | **NOT CREATED / PENDING** theo giới hạn lượt này |
| Actual full SQL backup review | **NOT RUN**, cần raw file thật |
| CREATE/restore/restoreVerified | **NOT RUN / NOT RUN / false** |
| Password Reset/Support-Rank delta/fixtures/Stage C | **NOT STARTED**, ngoài scope |
| Maven/frontend | NOT RERUN, không đổi runtime code |

**Gate đề nghị trong lượt này: BACKUP/EXPORT + FULL REVIEW ONLY.** Vì owner chưa cho tạo backup, chưa có SQL bytes/hash để duyệt restore cụ thể. Gate này chỉ cho phép sau re-preflight/writers stopped: export schema-only **duy nhất sporthub_j2ee_email_testing trên localhost:3306**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**, vào raw path mới ở mục 4; tạo run directory/raw SQL/export log/manifest local, tính SHA-256, đọc/audit toàn file và chuẩn bị reviewed restore artifact + hashes/provenance, đối soát source metadata/counts không đổi. **Không ghi database; chưa CREATE sporthub_j2ee_email_restore_verify, chưa restore/DDL/DML.** Nếu đã có output path thì dừng thay vì overwrite.

Sau export/review sẽ trình **một approval restore riêng ở lượt sau** với actual backup checksum + final restore artifact checksum và exact CREATE/71 DDL đã biết; không xin phê duyệt thực thi file chưa được tạo/review. Lượt readiness này kết thúc ở gate export-only, chưa thực hiện nó và chưa Stage C.

## 10. Backup export và full SQL review thực tế — 17/11/2026

### 10.1 Phạm vi đã được duyệt và preflight

Owner phê duyệt **Backup/Export + Full SQL Review ONLY**. Đã tạo mới thư mục `C:\DB_Backups\email-stage-b-20261116\` lúc **03:54:44 UTC ngày 17/11** sau khi xác minh chưa tồn tại; không ghi đè file/thư mục cũ. Suffix `20261116` được giữ đúng đường dẫn đã duyệt, ngày chạy thực tế là **17/11/2026**.

- Branch vẫn `feat/email-notifications`, base HEAD `a0f41e8`; giữ nguyên 11 tracked deletions và mọi sửa đổi runtime có sẵn. Không sửa `.env`, datasource, Entity, DBML, migration hoặc source nghiệp vụ trong lượt này.
- Stage A artifact SHA-256 vẫn `768658D3466323166D0C3A93E3D92AF48234C6E46275BE1CEA480C05D90E3A1C`; receipt SHA-256 vẫn `F8C1814E951B5FA1659F7D7A49376CD46B19E8BCE4BE759772FED29742C8E94C`.
- Nguồn duy nhất: **localhost:3306/sporthub_j2ee_email_testing**, MySQL **8.0.46**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**; charset/collation **utf8mb4/utf8mb4_0900_ai_ci**.
- Fresh preflight lúc **03:50:07.391168 UTC**; lặp full preflight ngay trước export lúc **03:58:44.870051 UTC**. Cả hai đều khớp đủ định nghĩa Stage A, 24 exact counts đều 0. FK/UNIQUE checks=1, strict mode bật, metadata/process visibility đạt.
- Chỉ có source sessions **8/9**, safe PROCESSLIST fields gồm ID/USER/HOST/DB/COMMAND/TIME/STATE; không lấy query text của session khác. Socket `localhost:59841/59842` ánh xạ OS đến **PID 10516, MySQLWorkbench**, chứng minh đây là hai session operator/helper của Workbench. Không kết luận ownership từ `Sleep` đơn thuần. Không KILL session hoặc đổi quyền.
- `sourceOtherTransactions=0` trước và sau export, không có session nguồn không xác định ở hai snapshot. Duy trì cửa sổ writers/DDL đã được owner yêu cầu dừng. Đây là **operational gate dựa trên owner assurance và snapshot**, không phải khóa quyền ghi hoặc continuous audit; không tuyên bố đã thu thập lịch sử mọi connection trong từng mili giây export.
- `sporthub_j2ee_email_restore_verify` **chưa tồn tại** ở preflight và postcheck; không tự tạo database này.

### 10.2 Export thực tế và exit-code evidence

Dùng skill [computer-use](C:/Users/mhoang/.codex/plugins/cache/openai-bundled/computer-use/26.1111.21308/skills/computer-use/SKILL.md) điều khiển **MySQL Workbench → Server → Data Export** qua connection đã xác thực sẵn. Chỉ chọn Email source, **24 tables**, **Dump Structure Only**, **Export to Self-Contained File**; Include Create Schema tắt, single transaction bật, force/lock-tables/disable-keys/add-locks tắt. Không đọc credential cache hoặc temp defaults-file.

Actual native export log cho thấy một dump task, **11:00:16 UTC+07 = 04:00:16 UTC ngày 17/11/2026**, với các flags không chứa secret:

```text
mysqldump.exe --defaults-file="[WORKBENCH_MANAGED_TEMP_PATH_REDACTED]"
  --host=localhost --port=3306 --default-character-set=utf8 --user=root --protocol=tcp
  --set-gtid-purged=OFF --lock-tables=FALSE --disable-keys=FALSE --add-locks=FALSE
  --single-transaction=TRUE --no-data --skip-triggers "sporthub_j2ee_email_testing"
Status: Export Completed
Progress: 24 of 24 exported.
```

Log không hiện failure/warning/stderr. **Exit code 0 được xác minh gián tiếp qua nhánh xử lý return code của Workbench**, không phải giá trị lấy trực tiếp từ child-process handle: installed `modules/wb_admin_export.py` chỉ ghi `24 of 24 exported.` khi `exitcode == 0` (lines 317–327), và status `Export Completed` khi error_count=0 (lines 1983–1994). Evidence lưu module SHA-256 và phân biệt rõ `INFERRED_FROM_WORKBENCH_NATIVE_SUCCESS_BRANCH_NOT_DIRECT_PROCESS_HANDLE`. Không gán `$LASTEXITCODE` của shell cho mysqldump do GUI chạy.

Source không có trigger/view/routine/event trước/sau nên `--skip-triggers` không bỏ sót object core. Workbench bản này không hiển thị tùy chọn add-drop-table; raw có DROP là wrapper mysqldump đã review, không phải DDL đã chạy trên server. Actual dump dùng session `utf8`; toàn file raw đã kiểm **ASCII-only**, table definitions vẫn utf8mb4/0900_ai_ci. Artifact reviewed dùng `SET NAMES utf8mb4`; không thay raw.

### 10.3 File backup và ba checksum độc lập

Raw SQL nguyên bytes, **27,260 bytes**, có footer hoàn chỉnh `Dump completed on 2026-11-17 11:00:16`:

```text
C:\DB_Backups\email-stage-b-20261116\sporthub_j2ee_email_testing.structure.raw.sql
SHA-256 A540C374054DE8A8AAFFC044311A95561BEC4D5A3E52097EED83C52D2F84F0AF
```

| Artifact dẫn xuất từ raw mới | Bytes | SHA-256 |
|---|---:|---|
| [Reviewed restore body](../database/backups/20261117_email_stage_b_restore.body.reviewed.sql), chỉ 24 CREATE + 47 FK ALTER | 20,876 | `6EF593686B4E42A9E9EC230F36B9E4D8DFDDB8D57B59B6AB56E02260D0EEF281` |
| [Full execution candidate](../database/backups/20261117_email_stage_b_restore.execution.reviewed.sql), header + guard + utf8mb4 session setting + body | 23,472 | `4769AE245E106113B85354DEDFBE44CE4D600E0954EAC1692FCBA945D526E742` |

Body hash **không gồm guard**; full execution hash lưu ngoài SQL để tránh self-reference. Hai file vẫn là **NOT EXECUTED / REQUIRES SEPARATE APPROVAL**. Artifact Stage A không được ghép làm backup mới.

Thư mục backup còn có:

```text
backup-export.log                 native UI log đã che temp credential-file path + exit evidence
backup-manifest.json              actual source, time, hashes, metadata, scope, restoreVerified=false
raw-to-reviewed.diff              unified diff raw → safe body
restore.body.reviewed.sql         byte-identical với reviewed body trong repository
restore.execution.reviewed.sql    byte-identical với full execution candidate trong repository
restore.provenance.json           toàn bộ wrapper removals/FK moves/definition preservation
source-before.csv                 49 rows metadata/count evidence ngay trước export
source-after.csv                  49 rows metadata/count evidence sau export
```

Raw, log, manifest và diff được giữ local ngoài Git. [Provenance versioned](../database/backups/20261117_email_stage_b_restore.provenance.json) ghi raw hash, mọi statement đã phân loại, từng FK chuyển vị trí, hash từng table definition và diff hash. Không sửa raw hoặc ghi đè bản export khác.

Hậu kiểm filesystem cuối lượt **PASS**: tính lại raw/body/full hashes từ file thực tế; đối chiếu các bản reviewed repo với bản local byte-identical; kiểm log/diff/CSV hashes theo manifest/evidence. JSON parse và liên kết source-before/after đạt. `git diff --check` không báo lỗi whitespace; branch vẫn đúng và Git vẫn liệt kê đúng 11 tracked deletions. Warning CRLF của hai migration Support đã có sẵn không được sửa trong lượt này.

### 10.4 Full SQL review — PASS, raw KHÔNG đủ điều kiện thực thi trực tiếp

Đã đọc toàn file và mở **mọi executable comment** trước phân loại; không chỉ đếm header/CREATE. Strict offline inventory bao phủ **138 statements**:

| Nội dung thực tế trong raw | Số lượng / kết luận |
|---|---|
| CREATE TABLE | 24, đủ toàn bộ core |
| DROP TABLE IF EXISTS | **24**, từng tên thuộc core; giữ raw nguyên, loại hoàn toàn khỏi reviewed body |
| Executable version-comment SET wrappers | **90**: session save/restore, charset/timezone/SQL mode/SQL notes, mỗi table charset wrapper; đều thuộc allowlist đã đọc |
| FK/UNIQUE disable wrappers | Mỗi loại **1 disable + 1 restore**; không execute, loại khỏi reviewed body |
| USE / CREATE DATABASE / TRUNCATE / schema-qualified reference | **0** |
| DML / DEFINER / trigger / routine / event / view / global/privilege/tablespace statement | **0** |
| Unknown/unparsed statement hoặc table clause | **0** |

Giữ nguyên đủ **220 columns**, SQL types/precision/enum order/null/default/identity; **24 PK, 16 UNIQUE, 40 nonunique indexes, 2 ENFORCED CHECK**, engine/collation/table options. Mọi table clause được so chính xác với inventory Stage A đã review; **full nested live metadata** trước/sau cũng khớp Stage A. 22 identity counters vẫn 1, hai bảng join không có identity. Không thêm Support version/default hoặc Rank default/CHECK delta.

Chuyển **47 FK nguyên định nghĩa** ra 47 ALTER sau tất cả CREATE; giữ constraint names, columns/order, parent tables/columns, supporting indexes và implicit actions (**NO ACTION** trong live metadata). Tất cả parent schema live đều là Email source; body dùng tên bảng không schema-qualified để bind vào **restore target sau guard**. Reconstruction check ghép các clause giữ lại với FK đã chuyển phải khôi phục đủ mọi clause raw, không bỏ/đổi constraint. Raw-to-body diff chỉ thể hiện wrapper/comment removal, format và FK movement; không sửa business definition.

Reviewed full guard yêu cầu đúng schema restore/UUID/port/version/charset/collation, FK/UNIQUE=1, strict mode, raw/body hash variables, explicit owner ack và schema không có bất kỳ table/view/routine/event/trigger. Guard không tự cấp approval, không tính hash file local, không chứng minh writer ownership. Native syntax/apply của **artifact restore này chưa được chạy**.

### 10.5 Hậu kiểm nguồn — PASS / không drift

Sau export, SELECT-only full snapshot lúc **04:00:52.120652 UTC** xác minh lại exact source/UUID/version, 24 definitions và 24 exact COUNT(*). Digest trước = sau = Stage A:

```text
75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C
```

Schema vẫn **24 tables / 220 columns / 47 FK / 24 PK / 16 UNIQUE / 40 nonunique indexes / 2 ENFORCED CHECK / 22 identity**, không có extra object/reset/seed/Season table hoặc users.credential_version. **Cả 24 bảng đều 0 dòng**, total=0. Không mismatch ở full definitions hoặc exact counts. Nguồn không bị sửa bởi các thao tác trong lượt này; không export database khác.

CSV SHA-256 trước `B461F623CA470106534EC4DE74DA612A3A9EF632F73655F6E97B0FCB08BCCA52`; sau `0D88BC6666C30ED185D1A67F1F242C2AC51E30C99C8883E52D5C0A74C55AC25E`. Hai CSV khác hash do timestamp/session elapsed fields; **canonical schema digest và row counts giống nhau**. Evidence JSON lưu cả live definitions trước/sau, không dựa TABLE_ROWS estimate.

### 10.6 Kết quả và giới hạn còn lại

| Hạng mục | Kết quả thực tế |
|---|---|
| Fresh preflight, native export, file completeness, raw checksum | **PASS** |
| Full raw SQL review, provenance/diff, 24 CREATE + 47 FK derivation | **PASS_OFFLINE** |
| Full source definitions/exact zero counts trước–sau | **PASS**, không drift |
| CREATE restore database / restore execution | **NOT RUN**, ngoài approval hiện tại |
| Restore schema live / native guard behavior / restoreVerified | **NOT VERIFIED / NOT RUN / false** |
| Password Reset migration, Support/Rank delta, fixtures, Gmail E2E, Stage C/Phase 3 | **NOT STARTED**, ngoài scope |
| Maven/frontend regression | **NOT RERUN**, lượt này chỉ backup/evidence và artifact SQL chưa execute |

Không còn blocker cho **backup-only deliverable**. Acceptance toàn Stage B vẫn **PARTIAL / chờ phê duyệt Restore Rehearsal**. Backup schema rỗng chưa được restore, và kể cả khi restore thành công cũng chỉ chứng minh core schema round-trip; không chứng minh bảo toàn dữ liệu người dùng hoặc Password Reset hoạt động. Operational writer gate và numeric exit-code inference có giới hạn đã nêu, không che thành direct process capture hoặc privilege freeze.

File repository thêm trong lượt này: hai reviewed SQL nêu trên, provenance JSON, [export evidence JSON](evidence/email-stage-b-export-20261117.json). File repository cập nhật: chính báo cáo này. Các helper/CSV/diff local trong `.audit-local/email-stage-b-export-20261117/` được Git ignore; không có runtime change/commit/push/merge, giữ đủ 11 deletions.

### 10.7 Approval gate tiếp theo — CHỈ CREATE restore database + Restore Rehearsal

**Chưa được phê duyệt và không thực hiện trong phiên backup này.** Lần sau owner có thể phê duyệt duy nhất các thao tác sau, với exact artifacts/hashes ở mục 10.3:

1. Recheck read-only **localhost:3306**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**; raw/body/full checksums đúng; nguồn Email vẫn cùng digest/24 exact zero counts; owner dừng writers/DDL và chỉ có operator sessions xác định. Xác minh tên restore **chưa tồn tại**; nếu có thì dừng, không tự tiếp nhận/import đè.
2. Chỉ tạo đích cô lập bằng **một DDL chính xác**:

   ```sql
   CREATE DATABASE sporthub_j2ee_email_restore_verify
     CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
   ```

3. Recheck empty target/charset/collation; probe stop-on-first-error bằng SELECT/sentinel trước business DDL, không `--force`/continue/reconnect. Trong cùng phiên operator đã xác minh, dùng preamble **chỉ cho restore target**, không chỉnh global checks hoặc nguồn:

   ```sql
   USE sporthub_j2ee_email_restore_verify;
   SET @sporthub_email_b_raw_sha256='A540C374054DE8A8AAFFC044311A95561BEC4D5A3E52097EED83C52D2F84F0AF';
   SET @sporthub_email_b_restore_sha256='6EF593686B4E42A9E9EC230F36B9E4D8DFDDB8D57B59B6AB56E02260D0EEF281';
   SET @sporthub_email_b_ack='RAW_BACKUP_AND_RESTORE_ARTIFACT_REVIEWED_WRITERS_STOPPED';
   ```

4. Chạy đúng **full execution candidate SHA-256 `4769AE245E106113B85354DEDFBE44CE4D600E0954EAC1692FCBA945D526E742`**: guard 4 statements + `SET NAMES utf8mb4` + **24 CREATE TABLE / 47 FK ALTER**. **Không execute raw hoặc body riêng để bypass guard.** Body/full repo và bản local phải byte-identical ngay trước chạy. Lưu execution log mới, không ghi đè log export.
5. Hậu kiểm chỉ đọc restore bằng [prepared postcheck](../database/backups/20261116_email_stage_b_restore_postcheck_readonly.sql): đúng 24 tên bảng, toàn bộ definitions/constraints/actions/check enforcement/index order/identity, 220 columns/47FK/24PK/16UNIQUE/40nonunique/2ENFORCED CHECK/22identity và 24 exact zero counts. Xác nhận **mọi FK parent ở restore target**, rồi mới chuẩn hóa metadata field parentSchema để so digest với nguồn; không che cross-schema reference. Recheck nguồn trước/sau không đổi. Chỉ khi restore thực sự thành công và tất cả đối chiếu PASS mới ghi restoreVerified=true.

**Recovery bắt buộc:** DDL implicit commit; không transaction rollback toàn script. Nếu guard/server/hash/writer gate fail, dừng trước business DDL. Nếu CREATE DB thành công nhưng guard fail, giữ schema rỗng và log. Nếu partial CREATE/FK, timeout, disconnect hoặc postcheck fail, giữ nguyên trạng thái, kiểm kê read-only, báo từng statement đã chạy; **không DROP/recreate, reconnect-continue, rerun hoặc sửa schema ép PASS**. Forward recovery cần review/approval riêng. Gate này không bao gồm Password Reset migration, Support/Rank delta, fixtures/DML, Gmail, Stage C hoặc Phase 3, không cleanup restore tự động.

**Dừng sau bàn giao backup này.** Không CREATE/restore hoặc chuyển giai đoạn trong phiên hiện tại; chờ owner xem kết quả và phê duyệt ở phiên tiếp theo.

## 11. Stage B2 — Restore Rehearsal và nghiệm thu sau gián đoạn

**DONE / PASS.** Đã đối soát lịch sử tool execution, native log, helper và receipt thực tế; sau khi tiếp tục, chỉ chạy một truy vấn SELECT gồm metadata + exact counts cho cả hai schema. Không suy ra thành công từ thông báo “0 mismatch” hoặc từ giá trị true đã có trong receipt. Không chạy lại artifact, không sửa schema/constraint, không tạo database/fixture hoặc migration receipt trong database.

### 11.1 Khôi phục trạng thái và bảo toàn công việc

- Nhánh vẫn **feat/email-notifications**, base HEAD **a0f41e8**; giữ đủ **11 tracked deletions** và mọi thay đổi runtime/config/DBML/migration có sẵn. Không đọc `.env`, credential hoặc secret; không commit/push/merge.
- Receipt `email-stage-b2-restore-20261117.json` cùng native log **đã tồn tại trước lượt resume**, khi báo cáo Markdown còn thiếu kết quả B2. Đã đọc và kiểm lại toàn bộ bằng chứng thay vì chạy lại helper tạo receipt cũ.
- Native log nguyên bản: `.audit-local/email-stage-b2-20261117/execution-log.workbench.tsv`, **90.025 bytes**, SHA-256 **`94810BD047E23D4EBD68DA4E15CC239D5CA85ED49E001B04396D6BBBA82799F2`**. Có **107 action records**, gồm preflight/probes/CREATE/preamble và toàn bộ 76 statement restore.
- Resume chỉ tạo file mới trong `.audit-local/email-stage-b2-20261117/resume-acceptance/` và một evidence JSON mới. Hash của **36 file evidence/helper cũ** được kiểm trước/sau và giữ nguyên. Raw backup, body, full artifact và các receipt Stage A/B1/B2 không bị ghi đè.
- Dùng lại MySQL Workbench qua [computer-use skill](C:/Users/mhoang/.codex/plugins/cache/openai-bundled/computer-use/26.1111.21308/skills/computer-use/SKILL.md) để chạy SELECT-only. Phiên Workbench hiện tại là phiên đọc mới (PID 15752, ports 63389/63390); ID 8/9 được tái sử dụng, **không coi đây là cùng kết nối B2 cũ** ở PID 10516/ports 59841/59842. Không auto-reconnect để tiếp tục DDL.

### 11.2 Những thao tác đã chạy trước gián đoạn

Đích duy nhất **localhost:3306/sporthub_j2ee_email_restore_verify**, nguồn chỉ đọc **sporthub_j2ee_email_testing**, MySQL **8.0.46**, UUID **24841f12-98af-11f1-b17e-047c16aa0506**.

| Bằng chứng thực tế ngày 17/11/2026 | UTC | UTC+07 |
|---|---|---|
| Full source precreate snapshot PASS, restore chưa tồn tại | 04:30:53.070860 | 11:30:53.070860 |
| Một CREATE DATABASE, không IF NOT EXISTS | 04:32:37 | 11:32:37 |
| Receipt schema mới: utf8mb4/0900_ai_ci, tables/routines/events/triggers đều 0 | 04:32:37.667980 | 11:32:37.667980 |
| Preamble/gate: operator 9, đúng restore target, FK/UNIQUE=1, 0 objects/unknown target sessions/foreign schema locks | 04:34:56.312408 | 11:34:56.312408 |
| Full artifact chạy một lần, từ guard đến FK cuối | **04:36:32–04:36:39** | **11:36:32–11:36:39** |
| Full restore postcheck PASS | 04:45:02.165691 | 11:45:02.165691 |
| Full source postcheck PASS | 04:46:38.496270 | 11:46:38.496270 |
| SELECT-only revalidation trong lượt resume | **08:59:50.566330** | **15:59:50.566330** |

CREATE có native action ordinal **20**, response `1 row(s) affected`. Restore có action ordinals **32–107**: **4 guard statements + 1 SET NAMES + 24 CREATE TABLE + 47 FK ALTER = 76 statements**. Đã so từng native action với từng statement của full artifact, chỉ chuẩn hóa whitespace: **76/76 khớp**, tất cả response thành công. Chưa có bằng chứng partial DDL hoặc disconnect trong run này; hai hậu kiểm cũ hoàn tất sau đó ở operator 9. Không chạy raw backup hoặc body riêng, không thay guard, không tắt FK/UNIQUE checks, không rerun/recovery/cleanup.

### 11.3 Error/warning và stop-on-first-error

| Phạm vi | SQL error | Warning |
|---|---:|---:|
| CREATE database thực tế | 0 | Không báo warning |
| 76 statements của full restore artifact | **0** | **0** |
| Resume: một SELECT, trả đủ 98 evidence rows | **0** | Không báo warning |
| Các probe có chủ đích trong log B2 cũ | **4** | Không báo warning |

Không che bốn error probe: hai lỗi **1109** (SELECT sentinel table không tồn tại) và hai lỗi **3141** (prepared invalid-JSON SELECT). Probe plain `SELECT CAST(... AS JSON)` ban đầu có response `OK`, không đủ kết luận. Thao tác menu trong quá trình kiểm tra đã bật Continue On Error; hard-error probe phát hiện client tiếp tục tới sentinel cuối **trước khi có DDL**. Sau đó đã tắt **Continue On Error**, thử lại hard-error và PREPARE/EXECUTE; client dừng trước sentinel sau lỗi. PREPARE/EXECUTE probe được kiểm lại sau CREATE, trước import, vẫn dừng đúng. Đây là lỗi cố ý để kiểm tra client, **không phải guard thật bị fail rồi tiếp tục restore**. Lượt resume không chạy lại probe hay đổi client configuration.

Preflight cũ có thấy một transaction toàn server tại `sporthub`, lock metadata chỉ thuộc `sporthub`; không thao tác session/process đó. Gate theo đúng hai schema Email/restore vẫn đạt: không unknown target session hoặc foreign physical schema lock tại snapshot precreate/preimport. Gate là kiểm tra vận hành có owner assurance và snapshot; không tuyên bố đã revoke quyền ghi hay continuous-audit mọi process.

### 11.4 Full live schema/constraint comparison — PASS

Truy vấn resume trả **98 rows**: mỗi schema gồm 1 context + 24 full definitions + 24 exact counts. Context xác minh đúng UUID/port/version, FK/UNIQUE=1, strict mode, charset/collation. Restore hiện tồn tại và có đúng 24 objects; không extra/reset/seed/Season table, view, routine, event hoặc trigger.

| Metadata mỗi schema | Expected | Source actual | Restore actual |
|---|---:|---:|---:|
| Tables | 24 | 24 | 24 |
| Columns | 220 | 220 | 220 |
| Foreign keys | 47 | 47 | 47 |
| Primary keys | 24 | 24 | 24 |
| UNIQUE constraints/indexes | 16 | 16 | 16 |
| Nonunique indexes | 40 | 40 | 40 |
| CHECK / ENFORCED CHECK | 2 / 2 | 2 / 2 | 2 / 2 |
| Identity columns | 22 | 22 | 22 |
| Cross-schema FK | 0 | 0 | 0 |

Đối chiếu đủ column ordinal/type/length/precision/enum order/null/default/extra/generated expression/comment/charset/collation; table engine/comment/identity counter; PK/UNIQUE/index name/order/columns/prefix/type/visibility/expression; FK name/endpoint/order/ON DELETE/UPDATE; CHECK clause và enforcement. Tất cả khớp Stage A và snapshots B2 cũ. So sánh trực tiếp restore với source trước gián đoạn có **3.566 leaf comparisons, 0 mismatch**. Resume thực hiện thêm **10.901 leaf comparisons** (hai schema với Stage A, source với restore, metadata/gates và digests lịch sử), **0 mismatch**.

Đã kiểm riêng **47/47 physical FK parent schemas = sporthub_j2ee_email_restore_verify** ở restore; không FK về Email source hoặc schema khác. Chỉ sau đó map nhãn metadata `parentSchema` sang nhãn source để so definition digest; không sửa SQL/reference vật lý hoặc bỏ qua khác biệt khác.

```text
Source digest trước B2 = sau B2 = khi resume = Stage A:
75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C

Restore physical digest, giữ parentSchema đúng restore:
636146C030D6E27670E4DC27B4F566D6463E2CF397CD4849A15C5FC8EBD5F734

Restore normalized definition digest:
75ABC62BF2F01997714B5A7948D8D371BA532909DB3966B66DCD641DA1808B8C
```

### 11.5 Exact row counts và source preservation

Mọi giá trị dưới đây là **COUNT(*) thực**, không TABLE_ROWS estimate. Nguồn trước/sau B2 và tại resume không đổi; total mỗi schema **0**.

| Bảng | Source trước B2 | Source resume | Restore resume |
|---|---:|---:|---:|
| court_prices | 0 | 0 | 0 |
| court_schedules | 0 | 0 | 0 |
| courts | 0 | 0 | 0 |
| match_participants | 0 | 0 | 0 |
| matches | 0 | 0 | 0 |
| permissions | 0 | 0 | 0 |
| role_permissions | 0 | 0 | 0 |
| roles | 0 | 0 | 0 |
| sports | 0 | 0 | 0 |
| support_contact_grants | 0 | 0 | 0 |
| support_conversation_events | 0 | 0 | 0 |
| support_conversations | 0 | 0 | 0 |
| support_messages | 0 | 0 | 0 |
| teams | 0 | 0 | 0 |
| time_slots | 0 | 0 | 0 |
| tournament_rounds | 0 | 0 | 0 |
| tournament_teams | 0 | 0 | 0 |
| tournaments | 0 | 0 | 0 |
| user_auth_providers | 0 | 0 | 0 |
| user_profiles | 0 | 0 | 0 |
| user_roles | 0 | 0 | 0 |
| user_sport_ranks | 0 | 0 | 0 |
| users | 0 | 0 | 0 |
| venues | 0 | 0 | 0 |

### 11.6 Integrity và evidence được hoàn thiện

Ba SHA-256 đã duyệt vẫn đúng sau resume:

| File | Bytes | SHA-256 |
|---|---:|---|
| Raw `C:\DB_Backups\email-stage-b-20261116\sporthub_j2ee_email_testing.structure.raw.sql` | 27.260 | `A540C374054DE8A8AAFFC044311A95561BEC4D5A3E52097EED83C52D2F84F0AF` |
| Reviewed body `20261117_email_stage_b_restore.body.reviewed.sql` | 20.876 | `6EF593686B4E42A9E9EC230F36B9E4D8DFDDB8D57B59B6AB56E02260D0EEF281` |
| Full artifact `20261117_email_stage_b_restore.execution.reviewed.sql` | 23.472 | `4769AE245E106113B85354DEDFBE44CE4D600E0954EAC1692FCBA945D526E742` |

- [Receipt B2 trước gián đoạn](evidence/email-stage-b2-restore-20261117.json): giữ nguyên, chứa full prior execution/metadata và `restoreVerified=true` đã được đối chứng lại.
- [Evidence nghiệm thu resume mới](evidence/email-stage-b2-resume-acceptance-20261117.json): full live metadata/counts của hai schema, native run đã recheck, hashes, 36 evidence hashes cũ, comparison results, giới hạn và `restoreVerified=true` sau toàn bộ kiểm tra PASS.
- `.audit-local/email-stage-b2-20261117/resume-acceptance/`: query SELECT-only, CSV 98 rows, UI execution response, operator socket evidence, bản recheck execution mới và verifier. Không chạy lại các helper cũ có output trùng đường dẫn.
- Export manifest/provenance và header SQL vẫn giữ trạng thái **lúc export/chưa restore** để bảo toàn exact bytes/hash; trạng thái mới ở receipt B2 và receipt resume, không chỉnh snapshot lịch sử thành fake receipt. Không có receipt nào được ghi vào database.

**File tạo trong lượt tiếp tục:** evidence JSON resume và các helper/query/CSV/log mới trong thư mục resume-acceptance đã Git ignore. **File sửa:** báo cáo này và đoạn trạng thái Stage B trong `email-notifications-phase2-5-report.md`. Không sửa runtime, migration, DBML, datasource hoặc `.env`; không commit/push/merge, giữ nguyên 11 tracked deletions. Không rerun Maven/frontend vì lượt này chỉ nghiệm thu schema/log, không nhận kết quả build cũ làm fresh build.

### 11.7 Kết luận nghiệm thu và gate tiếp theo

**Stage B2 DONE/PASS; `restoreVerified=true`**, chỉ cho **empty core schema round-trip** đã chạy và kiểm chứng. Không còn blocker cho phạm vi Stage B2. Restore không chứng minh preservation của dữ liệu người dùng thật, native Password Reset constraint/concurrency behavior, OTP hoặc Gmail E2E; các phần đó chưa được thực hiện.

**Chờ approval riêng cho bước chuẩn bị Stage C.** Blocker đã xác minh trong source: `20261116_password_reset.sql` vẫn guard `sporthub_j2ee_testing` ở cả outer guard và procedure, README cũng chỉ target đó; **không được chạy file hiện tại lên Rank Seasons hoặc nới guard để tự thực thi Email migration**. Giai đoạn tiếp theo cần review target-guard/preflight/docs/tests cho đúng `sporthub_j2ee_email_testing`, xử lý quyết định Support/Rank drift riêng và trình exact artifact/checksum + kế hoạch recovery/acceptance trước khi xin approval migration. Lượt nghiệm thu này không đổi guard, không chạy Password Reset migration/delta/fixtures/Gmail, không bắt đầu Stage C/Phase 3.

**Dừng sau bàn giao. Không rerun restore hoặc cleanup database restore đã nghiệm thu.**
