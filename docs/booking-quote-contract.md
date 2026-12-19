# Booking quote and request identity

P1.1 keeps both HTTP entry points and routes them through BookingService. It does not change
Payment/refund, Review, Team/TeamMember, Tournament or PayOS behavior.

## Server quote

`POST /api/bookings/quote` requires the current `CREATE_BOOKING` permission and accepts the
CreateBookingRequest shape: courtId, bookingDate, distinct timeSlotIds, bookingType (PRIVATE by
default), optional voucherCode and the existing OPEN_PLAY settings where applicable.

The response contains courtId, bookingDate, slots (timeSlotId/startTime/endTime/price), subtotal,
discountAmount, totalAmount, normalized voucherCode, voucherValid, message and revision.
Prices and voucher eligibility come from the backend, never from the draft's display total.
This is a preview, not a hold or quota reservation.

`revision` is an opaque 64-character SHA-256 content revision, not the .NET pending-booking
integer PriceRevision. It binds the current user, court/date/type, selected slot times and prices,
applicable price rows and update timestamps, voucher conditions/state and computed totals.
Redistributing prices across slots at the same total, or changing a voucher's dates at the same
discount, invalidates the revision. Quote and create share availability, pricing and voucher rules.
Court price writers already acquire the same Court-row lock.

An unavailable voucher returns a quote with voucherValid=false, the requested code, its error
message and the undiscounted proposal. It cannot be submitted successfully with that code.
The caller must apply a valid code or explicitly remove the code and obtain another quote.
Unavailable slots return a conflict; they are not silently removed from the selection.

## Confirmation

The UI submits the quoted selection with:

```json
{
  "courtId": 1,
  "bookingDate": "2030-01-01",
  "timeSlotIds": [1, 2],
  "bookingType": "PRIVATE",
  "voucherCode": "DEMO",
  "expectedTotal": 190000,
  "revision": "<the exact revision returned by the quote>",
  "requestId": "<a UUID retained for this confirmation attempt>"
}
```

If expectedTotal or revision no longer matches, create returns HTTP 409:

```json
{
  "status": 409,
  "code": "QUOTE_CHANGED",
  "message": "Booking quote changed; review the current quote and confirm again",
  "currentQuote": { "slots": [], "subtotal": 0, "discountAmount": 0, "totalAmount": 0,
    "voucherValid": true, "revision": "<fresh opaque revision>" }
}
```

The example omits response fields; actual slots and amounts are the current server values.
No booking or voucher usage is committed on conflict. The UI displays the new per-slot values
and requires a separate confirmation click. Invalid voucher proposals disable confirmation.
Other conflicts such as an occupied slot require refresh/reselection instead of auto-retry.

## Compatibility and replay

| Entry point | Existing contract retained | Additions |
| --- | --- | --- |
| POST /api/bookings | 1-48 slots, existing PRIVATE/OPEN_PLAY validation, full BookingResponse, HTTP 201 | optional expectedTotal, revision, requestId |
| POST /api/courts/{courtId}/reservations | date, 1-24 slots, required requestId/expectedTotal, BookingReceiptResponse; 201 first create / 200 replay | optional voucherCode, revision; delegates to the same engine |

Existing `/bookings` callers omitting all new fields retain server-priced creation without
preconfirmation/retry guarantees. The current React confirmation flow always uses all three new
fields. Existing reservations without revision retain their total comparison. A revision requires
expectedTotal. The voucher-only preview endpoint remains available to existing callers.

Both APIs deliberately share one global UUID namespace encoded by the existing unique
booking_code `SH` + UUID without hyphens. Two representations of the same PRIVATE request
may replay across APIs (bookingDate maps to date; courtId moves to the path). A reused ID for
another user or different content returns 409 and does not expose the other booking.

The immutable request fingerprint includes user/court/date, sorted slot IDs, type/settings, exact
note, normalized voucher code, normalized expectedTotal and the submitted revision. Slot order,
voucher letter case/outer whitespace and decimal trailing zeros do not create a new request.
Different presence/value of expectedTotal or revision is different content.

After locking the current User row, the engine checks the saved identity BEFORE rereading prices,
voucher validity, occupancy or the booking date. Same-user retries across courts serialize;
all writers then use the Court-row lock with READ_COMMITTED for fresh occupancy reads.
The existing unique booking_code is the final cross-user collision boundary. A valid replay returns
the saved booking ID and stored amounts, including after price changes, voucher expiry, hold
expiry, payment or cancellation. Its visible status is current; authorization still applies.

V7 adds nullable request_fingerprint and quote_revision to bookings. It does not alter V1-V6.
For pre-V7 reservation rows, replay verifies owner/court/date/slots/type/note/stored total and only
accepts the old contract without voucher/revision. Old BK-prefixed bookings remain readable.

## Browser recovery

Before sending, the UI saves requestId, quoted amounts/revision, request body and owner ID in
sessionStorage. An uncertain network/5xx outcome keeps that body frozen. Reload offers an exact
replay and does not fetch a new quote over a possibly already-created hold. A successful replay
opens the existing payment page. Account changes clear the other account's attempt. A definite
QUOTE_CHANGED response permits correcting the failed attempt and explicitly reconfirming.

## Verification

- J2eeBookingHttpIntegrationTest: price-only conflict/reconfirmation and quota rollback; per-slot
  redistribution at equal total; voucher-only revision; expired voucher; replay after date/voucher
  expiry; changed-content/foreign-user rejection; same-ID cross-API race; different customers
  contending across APIs; current-permission revocation. These are inherited by the MySQL suite.
- booking-confirm.test.jsx: reconfirmation, uncertain-response reload, invalid-voucher handling.
- j2ee-booking.e2e.mjs: real price update, 409, explicit reconfirmation, abort after a committed
  server response, reload/exact replay, pending-payment reload, and the baseline mock workflow.

Use the migration rehearsal to provision new isolated schemas through V7, then the MySQL test
session files as in the P0 runbook. MigrationStartupMysqlTest now expects V7. For a browser API:

```powershell
.\scripts\Invoke-IsolatedMysqlTest.ps1 -Mode Serve -BuildDirectory target/p11-build `
  -SessionFile target/p0/fresh-session.json
```

The standalone bootstrap also includes the two nullable columns for existing test callers; Flyway
remains the acceptance path. No group database, real gateway or develop branch is changed.
