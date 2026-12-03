# Voucher management API

All management routes require MANAGE_VOUCHERS. VIEW_VOUCHERS grants only the existing customer preview route. JWT authentication reloads current persisted user/role grants on each request; existing effective ADMIN authorization is unchanged.

## Search and read

GET /api/admin/vouchers?page=0&size=10&keyword=save&status=ACTIVE

- keyword is optional, trimmed, maximum 150 characters; it searches code, name and description without case sensitivity. Percent, underscore and exclamation characters are literal text, not user-controlled SQL wildcards.
- status is optional and must be ACTIVE or INACTIVE. Omit it for all states.
- Filtering happens before pagination/counting; results sort by descending ID. page must be nonnegative, size 1–100, and page/size must fit the supported offset range. Invalid filters return 400.
- GET /api/admin/vouchers/{id} reads the current editable state; missing IDs return 404.
- VoucherResponse retains its existing fields and adds revision, a SHA-256 token over current saved terms/status/update time. This requires no migration.

## Full edit

PUT /api/admin/vouchers/{id} accepts all CreateVoucherRequest fields plus required expectedRevision from the latest detail response. Code must remain unchanged: saved bookings and request replay refer to this code. Create another voucher for a new code. Editable fields are name, description, discountType, discountValue, minOrderAmount, maxDiscountAmount, startAt, endAt, usageLimit and perUserLimit. The existing status route remains separate.

The server locks the voucher row using the same row lock as quote/payment code. It rejects stale revisions or renamed codes with 409. Simultaneous edits based on one revision cannot silently overwrite each other. Existing validation applies to required fields, length/decimal precision, percentage at most 100, positive quotas and startAt before endAt.

An edit cannot lower global or per-user quota below occupied usage. Occupancy uses the existing policy: paid/refunded bookings remain consumed, confirmed/completed bookings hold quota, active pending holds occupy it, and expired/cancelled unpaid holds release it. The edit uses READ_COMMITTED and checks quota under the voucher lock. It never updates existing Booking totals/details, Payment amounts or VoucherUsage discount history.

Booking quote includes voucher financial/validity/quota state. Edits affecting that state invalidate a previously quoted revision: both booking entry points return 409 QUOTE_CHANGED with currentQuote. Clients must confirm the new quote. Replay of an already-saved request returns its saved booking before reevaluating current voucher terms. Payment mock charges the saved booking amount.

## Admin UI

The search button applies keyword/status to the complete server inventory and resets pagination to the first page. Edit opens a fresh detail response and retains its revision; the code is read-only. Save requires confirmation and then reads the saved record back. Stale edits require reopening the latest record. On an uncertain network result, the UI reads to reconcile and never automatically retries the write. Revoked management access clears the form/inventory. A session change remounts the page, discarding data from the previous session.

## Verification

VoucherManagementHttpIntegrationTest covers real HTTP/security/persistence on isolated H2; VoucherManagementMysqlIntegrationTest runs the same cases on a verified private MySQL session when sporthub.mysql-test.run=true. The inherited booking cases cover both booking endpoints, quote changes, replay, slot races and the mock workflow. New cases cover server search/pagination, literal wildcard text, validation, concurrent edits, occupied/released quota, permission grant/revocation and saved amounts after edits. Frontend tests cover search requests, fresh edit revisions, conflict, uncertain writes and revoked access.
