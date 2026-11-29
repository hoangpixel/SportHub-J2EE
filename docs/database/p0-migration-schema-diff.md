# P0 schema diff: V1-V4 -> integrated V6

Source: checked-out migration files and JDBC metadata from a read-only local source probe. No customer rows or credentials are included. V1-V4 are unchanged. The starting repository has **four**, not six, migrations.

| Path | Application tables | History |
| --- | ---: | --- |
| Existing source | 18 | None |
| Flyway V1-V4 reference | 29 | 1-4 |
| Flyway clean install | 35 | 1-6 |
| Upgraded legacy clone | 35 | explicit baseline 4 + 5-6 |

## V4 -> V6

| Table | Added columns / tables | Changed existing definitions |
| --- | --- | --- |
| bookings | voucher_id, min_players, max_players, join_deadline, cancelled_by, cancelled_at, cancellation_source, cancellation_reason | `booking_code`: `varchar(40) NOT NULL` -> `varchar(50) NOT NULL`<br>`status`: `varchar(30) NOT NULL` -> `enum('PENDING','CONFIRMED','COMPLETED','CANCELLED','EXPIRED') NOT NULL`<br>`booking_type`: `varchar(30) NOT NULL` -> `enum('PRIVATE','OPEN_PLAY') NOT NULL`<br>`created_at`: `datetime(6) DEFAULT NULL` -> `datetime(6) NOT NULL` |
| payments | New table: id, amount, created_at, paid_at, payment_method, refund_transaction_code, refunded_amount, refunded_at, status, transaction_code, updated_at, booking_id, user_id | - |
| reviews | New table: id, comment, created_at, rating, status, updated_at, booking_id, court_id, user_id | - |
| team_members | New table: id, joined_at, member_role, team_id, user_id | - |
| tournament_team_members | New table: id, rank_calculated_at, rank_code_snapshot, rank_version_snapshot, rating_points_snapshot, username_snapshot, tournament_team_id, user_id | - |
| tournament_teams | submitted_by, team_name_snapshot, registration_policy_version, roster_locked_at, reviewed_by, reviewed_at, decision_reason | - |
| voucher_usages | New table: id, discount_amount, used_at, booking_id, user_id, voucher_id | - |
| vouchers | New table: id, code, created_at, description, discount_type, discount_value, end_at, max_discount_amount, min_order_amount, name, per_user_limit, start_at, status, updated_at, usage_limit, created_by | - |

## Existing source -> upgraded clone

New tables: `match_participants`, `matches`, `password_reset_challenges`, `password_reset_rate_buckets`, `support_contact_grants`, `support_conversation_events`, `support_conversations`, `support_messages`, `team_members`, `teams`, `tournament_rounds`, `tournament_team_members`, `tournament_teams`, `tournaments`, `user_auth_providers`, `user_sport_ranks`, `venue_staff_assignments`.

| Existing table | Added columns | Existing columns changed |
| --- | --- | --- |
| court_schedules | available | - |
| courts | price_per_hour, peak_price_per_hour, peak_start_time, peak_end_time | - |
| users | credential_version | `password_hash`: `varchar(255) NOT NULL` -> `varchar(255) DEFAULT NULL` |

## Constraints and data behavior

- V5: Booking voucher FK; occupancy index (court_id, booking_date, time_slot_id); Payment booking/user FKs, unique transaction/refund codes, and unique booking_id; Review booking/court/user FKs and unique booking_id; Voucher code unique; VoucherUsage unique (voucher_id,user_id,booking_id) and all three FKs. Existing equivalent source FKs/uniques are retained.
- V6: TeamMember team/user FKs and unique (team_id,user_id); registration submitter FK; roster registration/user FKs and unique (tournament_team_id,user_id). Existing registrations receive nullable metadata only. No fabricated captains, roster, rating or approval.
- Booking code widens 40 -> 50; status/type are validated before native ENUM conversion. Unknown values abort, rather than being normalized or discarded. No PayOS columns are introduced.
- For old null booking created_at, recover MIN(detail.created_at), then updated_at. If none exists, stop before business DDL. No NOW() backfill. Totals, unit prices, IDs and existing references are preserved.
- V4 adoption adds credential_version=0 and catalog legacy defaults exactly as V2/V3 define. court_schedules.available copies is_active. Existing slot prices remain authoritative; default price_per_hour=0 is not an inferred commercial price.
- Clone adoption compares existing column types/nullability to an actual V4 database, aligns required indexes/FKs, widens users.password_hash nullability for Google users, verifies source-column row hashes, then performs an explicit offline baseline 4. It refuses unknown tables or existing Flyway history. It cannot target the configured source.
- The rehearsal exports full SHOW CREATE TABLE metadata for source/V4/fresh/clone plus private row counts/hashes under ignored target/p0. No FK checks, strict mode or guard is disabled. The normal application still rejects a nonempty schema without history.
- Flyway/MySQL DDL is not transactional. A rejected run may retain its helper routine/failed history entry. The harness never drops, reuses or repairs such schemas. Diagnose the data first and rehearse on a new copy.
