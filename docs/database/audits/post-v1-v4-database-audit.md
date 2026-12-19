# Post V1–V4 database audit

Date: 2026-11-23 (Asia/Bangkok). Overall: **PASS for V1–V4 metadata parity; WARN for acceptance limits below.**

## Connection verification — PASS

Audited directly through MySQL Workbench Computer Use. Existing connection `Local instance MySQL80`: Host **localhost**, Port **3306**, Login User **root**, Current User **root@localhost**, SSL TLS_AES_128_GCM_SHA256. Host setting was preserved. No credential was requested, read or stored.

First executed query:
```sql
SELECT DATABASE(), @@hostname, @@port, VERSION();
```
| DATABASE() | @@hostname | @@port | VERSION() |
| --- | --- | --- | --- |
| sporthub_j2ee_rank_parity_test_20261123 | DESKTOP-RCV23VL | 3306 | 8.0.46 |

Session metadata: foreign_key_checks=1, unique_checks=1, default_storage_engine=InnoDB. All 30 tables use InnoDB and utf8mb4_0900_ai_ci. Only SELECT statements were submitted during this audit; no data/DDL changes, fixtures, Flyway execution, backend or seeder startup. Historical Action Output entries from before this audit are not attributed to this audit.

## Evidence and method

The Workbench result grid was exported through its GUI to `.audit-local/post-v1-v4-inventory-20261123.csv` (489 rows, below the 1000-row UI limit). All comparison and report generation then read that local export and repository SQL offline; no shell/JDBC database connection was used. Raw export SHA256: `aa5ca67dfb60da221413dbe0a5afd0c2051f27a8385311675c95986175a63210`.

Workbench CSV encloses JSON cells without conventional doubled JSON quotes; parsing splits the first two commas then decodes the enclosed JSON. CHECK text contains export-escaped apostrophes; these are normalized for comparison. The complete decoded inventory is included below so the report does not depend on the ignored evidence file.

## Flyway history — PASS

| Version | Installed rank | Script | CRC32: history = local SQL | Success |
| --- | --- | --- | --- | --- |
| 1 | 1 | V1__core_schema.sql | -1525590702 | 1 |
| 2 | 2 | V2__password_reset.sql | -1355795529 | 1 |
| 3 | 3 | V3__venue_court_schedule.sql | 908248393 | 1 |
| 4 | 4 | V4__court_reservations.sql | 1823476782 | 1 |

Exactly four SQL history records; versions 1,2,3,4, no V5/V6 or baseline record. Local CRC32 was calculated over UTF-8 migration lines without line separators, with BOM excluded, and matched all four recorded checksums. Flyway CRC32 is distinct from manifest SHA256 and Git blob identity.

| Migration | Current byte SHA256 | Manifest verification |
| --- | --- | --- |
| V1__core_schema.sql | 4fab3c5795909fde576d00e75f5d48a3807cf56daa69ae91b5c3d75714eb63b0 | Matches pinned local-byte SHA256 |
| V2__password_reset.sql | 055d560069d87927fd0b9be650e6f4d5d1fa7b33a131aa01007443361a6353a5 | Matches pinned local-byte SHA256 |
| V3__venue_court_schedule.sql | 24b6e87e058963193b2dc0af4ef3c871ecc5d9af8fc0ae9ba2076483b9bf8120 | Matches pinned Git blob f2916b52df490f2264b432a0fea47898f021d5d4 |
| V4__court_reservations.sql | a29a47116162a914b92bf4e5392f3d341303d416d1335129ea1be314983c9a4e | Matches pinned Git blob 4ad2f59ba1ca39d3d0e44bc0f1e2b6e6e1e2cb3e |

## Migration parity — PASS

Compared 29 application tables, all 270 application columns (including ordinal position, type, nullability, default and auto_increment), 92 explicitly declared indexes, 54 FK definitions/actions and five enforced CHECK definitions against V1–V4. No missing or unexpected application tables/columns, no generated columns, no unexplained key/constraint differences. Flyway contributes one history table, ten columns and two indexes.

Expected MySQL representations: SQL type keyword case is normalized while enum literals preserve original case; DECIMAL default `0` is reported as `0.00`; omitted FK actions report NO ACTION. The two additional application indexes `bookings.fk_bookings_user(user_id)` and `booking_details.fk_booking_details_time_slot(time_slot_id)` are MySQL-created support indexes for V4 foreign keys. All indexes are visible BTREE, no prefixes or expression indexes. CHECK comparison normalizes server parentheses/backticks, whitespace and charset literal decoration.

`user_sport_ranks.rating_points` is signed INT; unique(user_id,sport_id) is present. Negative Elo is schema-compatible; no fixture was inserted to test behavior. Neither rank_seasons nor user_season_enrollments exists, as expected before V5/V6.

## Table inventory — PASS

| Table | Engine | Collation | Columns |
| --- | --- | --- | --- |
| booking_details | InnoDB | utf8mb4_0900_ai_ci | 7 |
| bookings | InnoDB | utf8mb4_0900_ai_ci | 12 |
| court_prices | InnoDB | utf8mb4_0900_ai_ci | 10 |
| court_schedules | InnoDB | utf8mb4_0900_ai_ci | 9 |
| courts | InnoDB | utf8mb4_0900_ai_ci | 15 |
| flyway_schema_history | InnoDB | utf8mb4_0900_ai_ci | 10 |
| match_participants | InnoDB | utf8mb4_0900_ai_ci | 11 |
| matches | InnoDB | utf8mb4_0900_ai_ci | 22 |
| password_reset_challenges | InnoDB | utf8mb4_0900_ai_ci | 14 |
| password_reset_rate_buckets | InnoDB | utf8mb4_0900_ai_ci | 6 |
| permissions | InnoDB | utf8mb4_0900_ai_ci | 3 |
| role_permissions | InnoDB | utf8mb4_0900_ai_ci | 2 |
| roles | InnoDB | utf8mb4_0900_ai_ci | 2 |
| sports | InnoDB | utf8mb4_0900_ai_ci | 8 |
| support_contact_grants | InnoDB | utf8mb4_0900_ai_ci | 8 |
| support_conversation_events | InnoDB | utf8mb4_0900_ai_ci | 10 |
| support_conversations | InnoDB | utf8mb4_0900_ai_ci | 15 |
| support_messages | InnoDB | utf8mb4_0900_ai_ci | 8 |
| teams | InnoDB | utf8mb4_0900_ai_ci | 9 |
| time_slots | InnoDB | utf8mb4_0900_ai_ci | 4 |
| tournament_rounds | InnoDB | utf8mb4_0900_ai_ci | 9 |
| tournament_teams | InnoDB | utf8mb4_0900_ai_ci | 6 |
| tournaments | InnoDB | utf8mb4_0900_ai_ci | 25 |
| user_auth_providers | InnoDB | utf8mb4_0900_ai_ci | 5 |
| user_profiles | InnoDB | utf8mb4_0900_ai_ci | 9 |
| user_roles | InnoDB | utf8mb4_0900_ai_ci | 2 |
| user_sport_ranks | InnoDB | utf8mb4_0900_ai_ci | 11 |
| users | InnoDB | utf8mb4_0900_ai_ci | 6 |
| venue_staff_assignments | InnoDB | utf8mb4_0900_ai_ci | 5 |
| venues | InnoDB | utf8mb4_0900_ai_ci | 17 |

## Column inventory

NULL denotes SQL metadata NULL (no non-null default). Empty Extra means no extra attribute; no generated expressions exist.

### booking_details

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | booking_id | bigint | NO | NULL |  |
| 3 | court_id | bigint | NO | NULL |  |
| 4 | time_slot_id | bigint | NO | NULL |  |
| 5 | booking_date | date | NO | NULL |  |
| 6 | unit_price | decimal(12,2) | NO | NULL |  |
| 7 | created_at | datetime(6) | YES | NULL |  |

### bookings

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | user_id | bigint | NO | NULL |  |
| 3 | booking_code | varchar(40) | NO | NULL |  |
| 4 | booking_date | date | NO | NULL |  |
| 5 | subtotal | decimal(12,2) | NO | NULL |  |
| 6 | discount_amount | decimal(12,2) | NO | NULL |  |
| 7 | total_amount | decimal(12,2) | NO | NULL |  |
| 8 | status | varchar(30) | NO | NULL |  |
| 9 | booking_type | varchar(30) | NO | NULL |  |
| 10 | note | varchar(500) | YES | NULL |  |
| 11 | created_at | datetime(6) | YES | NULL |  |
| 12 | updated_at | datetime(6) | YES | NULL |  |

### court_prices

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | YES | NULL |  |
| 3 | day_of_week | int | YES | NULL |  |
| 4 | effective_from | date | YES | NULL |  |
| 5 | effective_to | date | YES | NULL |  |
| 6 | price | decimal(12,2) | NO | NULL |  |
| 7 | status | varchar(30) | YES | NULL |  |
| 8 | updated_at | datetime(6) | YES | NULL |  |
| 9 | court_id | bigint | NO | NULL |  |
| 10 | time_slot_id | bigint | NO | NULL |  |

### court_schedules

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | close_time | time(6) | NO | NULL |  |
| 3 | created_at | datetime(6) | YES | NULL |  |
| 4 | day_of_week | int | NO | NULL |  |
| 5 | is_active | bit(1) | YES | NULL |  |
| 6 | open_time | time(6) | NO | NULL |  |
| 7 | updated_at | datetime(6) | YES | NULL |  |
| 8 | court_id | bigint | NO | NULL |  |
| 9 | available | bit(1) | NO | b'1' |  |

### courts

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | capacity | int | YES | NULL |  |
| 3 | court_type | varchar(100) | YES | NULL |  |
| 4 | created_at | datetime(6) | YES | NULL |  |
| 5 | description | text | YES | NULL |  |
| 6 | image_url | varchar(500) | YES | NULL |  |
| 7 | name | varchar(150) | NO | NULL |  |
| 8 | status | varchar(30) | YES | NULL |  |
| 9 | updated_at | datetime(6) | YES | NULL |  |
| 10 | sport_id | bigint | NO | NULL |  |
| 11 | venue_id | bigint | NO | NULL |  |
| 12 | price_per_hour | decimal(12,2) | NO | 0.00 |  |
| 13 | peak_price_per_hour | decimal(12,2) | YES | NULL |  |
| 14 | peak_start_time | time(6) | YES | NULL |  |
| 15 | peak_end_time | time(6) | YES | NULL |  |

### flyway_schema_history

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | installed_rank | int | NO | NULL |  |
| 2 | version | varchar(50) | YES | NULL |  |
| 3 | description | varchar(200) | NO | NULL |  |
| 4 | type | varchar(20) | NO | NULL |  |
| 5 | script | varchar(1000) | NO | NULL |  |
| 6 | checksum | int | YES | NULL |  |
| 7 | installed_by | varchar(100) | NO | NULL |  |
| 8 | installed_on | timestamp | NO | CURRENT_TIMESTAMP | DEFAULT_GENERATED |
| 9 | execution_time | int | NO | NULL |  |
| 10 | success | tinyint(1) | NO | NULL |  |

### match_participants

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | NO | NULL |  |
| 3 | match_id | bigint | NO | NULL |  |
| 4 | rank_tier_after | varchar(30) | YES | NULL |  |
| 5 | rank_tier_before | varchar(30) | YES | NULL |  |
| 6 | rating_after | int | YES | NULL |  |
| 7 | rating_before | int | YES | NULL |  |
| 8 | rating_change | int | NO | NULL |  |
| 9 | result | enum('WIN','LOSS','DRAW') | NO | NULL |  |
| 10 | tournament_team_id | bigint | NO | NULL |  |
| 11 | user_id | bigint | NO | NULL |  |

### matches

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | actual_end_at | datetime(6) | YES | NULL |  |
| 3 | actual_start_at | datetime(6) | YES | NULL |  |
| 4 | created_at | datetime(6) | YES | NULL |  |
| 5 | match_number | int | NO | NULL |  |
| 6 | next_match_slot | varchar(20) | YES | NULL |  |
| 7 | rating_processed_at | datetime(6) | YES | NULL |  |
| 8 | result_recorded_at | datetime(6) | YES | NULL |  |
| 9 | scheduled_end_at | datetime(6) | YES | NULL |  |
| 10 | scheduled_start_at | datetime(6) | YES | NULL |  |
| 11 | status | varchar(30) | YES | NULL |  |
| 12 | team1_score | int | YES | NULL |  |
| 13 | team2_score | int | YES | NULL |  |
| 14 | updated_at | datetime(6) | YES | NULL |  |
| 15 | court_id | bigint | YES | NULL |  |
| 16 | next_match_id | bigint | YES | NULL |  |
| 17 | result_recorded_by | bigint | YES | NULL |  |
| 18 | round_id | bigint | NO | NULL |  |
| 19 | tournament_team1_id | bigint | YES | NULL |  |
| 20 | tournament_team2_id | bigint | YES | NULL |  |
| 21 | tournament_id | bigint | NO | NULL |  |
| 22 | winner_tournament_team_id | bigint | YES | NULL |  |

### password_reset_challenges

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | user_id | bigint | NO | NULL |  |
| 3 | nonce | varchar(36) | NO | NULL |  |
| 4 | email_mac | varchar(64) | NO | NULL |  |
| 5 | otp_mac | varchar(64) | YES | NULL |  |
| 6 | grant_hash | varchar(64) | YES | NULL |  |
| 7 | expires_at | datetime(6) | NO | NULL |  |
| 8 | grant_expires_at | datetime(6) | YES | NULL |  |
| 9 | created_at | datetime(6) | NO | NULL |  |
| 10 | consumed_at | datetime(6) | YES | NULL |  |
| 11 | revoked_at | datetime(6) | YES | NULL |  |
| 12 | attempts | int | NO | NULL |  |
| 13 | credential_version | bigint | NO | NULL |  |
| 14 | state | varchar(12) | NO | NULL |  |

### password_reset_rate_buckets

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | bucket_key | varchar(64) | NO | NULL |  |
| 2 | window_start | datetime(6) | NO | NULL |  |
| 3 | next_request_at | datetime(6) | YES | NULL |  |
| 4 | request_count | int | NO | NULL |  |
| 5 | verify_count | int | NO | NULL |  |
| 6 | reset_count | int | NO | NULL |  |

### permissions

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | code | varchar(50) | NO | NULL |  |
| 3 | description | varchar(255) | YES | NULL |  |

### role_permissions

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | permission_id | bigint | NO | NULL |  |
| 2 | role_id | bigint | NO | NULL |  |

### roles

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | name | varchar(30) | NO | NULL |  |

### sports

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | NO | NULL |  |
| 3 | default_match_duration_minutes | int | NO | NULL |  |
| 4 | description | varchar(500) | YES | NULL |  |
| 5 | icon_url | varchar(500) | YES | NULL |  |
| 6 | name | varchar(100) | NO | NULL |  |
| 7 | status | enum('ACTIVE','INACTIVE') | NO | NULL |  |
| 8 | updated_at | datetime(6) | YES | NULL |  |

### support_contact_grants

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | NO | NULL |  |
| 3 | reason | varchar(500) | NO | NULL |  |
| 4 | customer_id | bigint | NO | NULL |  |
| 5 | granted_by | bigint | NO | NULL |  |
| 6 | operator_id | bigint | NO | NULL |  |
| 7 | tournament_id | bigint | YES | NULL |  |
| 8 | venue_id | bigint | YES | NULL |  |

### support_conversation_events

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | NO | NULL |  |
| 3 | event_type | varchar(30) | NO | NULL |  |
| 4 | new_assignee_id | bigint | YES | NULL |  |
| 5 | new_status | varchar(30) | YES | NULL |  |
| 6 | note | varchar(500) | YES | NULL |  |
| 7 | old_assignee_id | bigint | YES | NULL |  |
| 8 | old_status | varchar(30) | YES | NULL |  |
| 9 | actor_user_id | bigint | NO | NULL |  |
| 10 | conversation_id | bigint | NO | NULL |  |

### support_conversations

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | assigned_at | datetime(6) | YES | NULL |  |
| 3 | closed_at | datetime(6) | YES | NULL |  |
| 4 | created_at | datetime(6) | NO | NULL |  |
| 5 | last_message_at | datetime(6) | YES | NULL |  |
| 6 | resolved_at | datetime(6) | YES | NULL |  |
| 7 | status | enum('OPEN','RESOLVED','CLOSED') | NO | NULL |  |
| 8 | subject | varchar(200) | YES | NULL |  |
| 9 | updated_at | datetime(6) | YES | NULL |  |
| 10 | version | bigint | YES | NULL |  |
| 11 | assigned_staff_id | bigint | YES | NULL |  |
| 12 | customer_user_id | bigint | NO | NULL |  |
| 13 | initiated_by_user_id | bigint | YES | NULL |  |
| 14 | tournament_id | bigint | YES | NULL |  |
| 15 | venue_id | bigint | YES | NULL |  |

### support_messages

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | content | tinytext | NO | NULL |  |
| 3 | is_deleted | bit(1) | NO | NULL |  |
| 4 | edited_at | datetime(6) | YES | NULL |  |
| 5 | message_type | enum('TEXT') | NO | NULL |  |
| 6 | sent_at | datetime(6) | NO | NULL |  |
| 7 | conversation_id | bigint | NO | NULL |  |
| 8 | sender_id | bigint | NO | NULL |  |

### teams

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | YES | NULL |  |
| 3 | description | text | YES | NULL |  |
| 4 | logo_url | varchar(500) | YES | NULL |  |
| 5 | name | varchar(150) | NO | NULL |  |
| 6 | status | varchar(30) | YES | NULL |  |
| 7 | updated_at | datetime(6) | YES | NULL |  |
| 8 | owner_user_id | bigint | NO | NULL |  |
| 9 | sport_id | bigint | NO | NULL |  |

### time_slots

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | end_time | time(6) | NO | NULL |  |
| 3 | start_time | time(6) | NO | NULL |  |
| 4 | status | varchar(30) | YES | NULL |  |

### tournament_rounds

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | YES | NULL |  |
| 3 | end_date | date | YES | NULL |  |
| 4 | match_duration_minutes | int | YES | NULL |  |
| 5 | name | varchar(100) | YES | NULL |  |
| 6 | round_number | int | NO | NULL |  |
| 7 | start_date | date | YES | NULL |  |
| 8 | status | varchar(30) | YES | NULL |  |
| 9 | tournament_id | bigint | NO | NULL |  |

### tournament_teams

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | registered_at | datetime(6) | YES | NULL |  |
| 3 | registration_status | varchar(30) | YES | NULL |  |
| 4 | seed_number | int | YES | NULL |  |
| 5 | team_id | bigint | NO | NULL |  |
| 6 | tournament_id | bigint | NO | NULL |  |

### tournaments

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | auto_generate_bracket | bit(1) | NO | NULL |  |
| 3 | bracket_type | varchar(30) | NO | NULL |  |
| 4 | break_duration_minutes | int | NO | NULL |  |
| 5 | created_at | datetime(6) | YES | NULL |  |
| 6 | description | text | YES | NULL |  |
| 7 | end_date | date | NO | NULL |  |
| 8 | entry_fee | decimal(12,2) | YES | NULL |  |
| 9 | match_duration_minutes | int | YES | NULL |  |
| 10 | max_players_per_team | int | YES | NULL |  |
| 11 | max_rating_points | int | YES | NULL |  |
| 12 | max_teams | int | YES | NULL |  |
| 13 | min_players_per_team | int | YES | NULL |  |
| 14 | min_rating_points | int | YES | NULL |  |
| 15 | name | varchar(200) | NO | NULL |  |
| 16 | rank_eligibility_rule | varchar(30) | NO | NULL |  |
| 17 | is_ranked | bit(1) | NO | NULL |  |
| 18 | registration_end | date | YES | NULL |  |
| 19 | registration_start | date | YES | NULL |  |
| 20 | start_date | date | NO | NULL |  |
| 21 | status | varchar(30) | YES | NULL |  |
| 22 | updated_at | datetime(6) | YES | NULL |  |
| 23 | created_by | bigint | NO | NULL |  |
| 24 | sport_id | bigint | NO | NULL |  |
| 25 | venue_id | bigint | YES | NULL |  |

### user_auth_providers

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | NO | NULL |  |
| 3 | provider | varchar(20) | NO | NULL |  |
| 4 | provider_subject | varchar(255) | NO | NULL |  |
| 5 | user_id | bigint | NO | NULL |  |

### user_profiles

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | address | varchar(255) | YES | NULL |  |
| 3 | avatar_url | varchar(255) | YES | NULL |  |
| 4 | city | varchar(100) | YES | NULL |  |
| 5 | date_of_birth | date | YES | NULL |  |
| 6 | full_name | varchar(100) | YES | NULL |  |
| 7 | gender | varchar(20) | YES | NULL |  |
| 8 | phone | varchar(20) | YES | NULL |  |
| 9 | user_id | bigint | NO | NULL |  |

### user_roles

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | role_id | bigint | NO | NULL |  |
| 2 | user_id | bigint | NO | NULL |  |

### user_sport_ranks

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | created_at | datetime(6) | YES | NULL |  |
| 3 | draws | int | NO | NULL |  |
| 4 | losses | int | NO | NULL |  |
| 5 | rank_tier | varchar(30) | NO | NULL |  |
| 6 | ranked_matches | int | NO | NULL |  |
| 7 | rating_points | int | NO | NULL |  |
| 8 | updated_at | datetime(6) | YES | NULL |  |
| 9 | wins | int | NO | NULL |  |
| 10 | sport_id | bigint | NO | NULL |  |
| 11 | user_id | bigint | NO | NULL |  |

### users

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | email | varchar(100) | NO | NULL |  |
| 3 | password_hash | varchar(255) | YES | NULL |  |
| 4 | status | enum('ACTIVE','INACTIVE') | NO | NULL |  |
| 5 | username | varchar(50) | NO | NULL |  |
| 6 | credential_version | bigint | NO | 0 |  |

### venue_staff_assignments

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | venue_id | bigint | NO | NULL |  |
| 2 | user_id | bigint | NO | NULL |  |
| 3 | is_active | bit(1) | NO | NULL |  |
| 4 | assigned_at | datetime(6) | NO | NULL |  |
| 5 | revoked_at | datetime(6) | YES | NULL |  |

### venues

| # | Column | Type | Nullable | Default | Extra |
| --- | --- | --- | --- | --- | --- |
| 1 | id | bigint | NO | NULL | auto_increment |
| 2 | address | varchar(255) | NO | NULL |  |
| 3 | city | varchar(100) | YES | NULL |  |
| 4 | close_time | time(6) | YES | NULL |  |
| 5 | created_at | datetime(6) | YES | NULL |  |
| 6 | description | text | YES | NULL |  |
| 7 | district | varchar(100) | YES | NULL |  |
| 8 | image_url | varchar(500) | YES | NULL |  |
| 9 | latitude | decimal(10,7) | YES | NULL |  |
| 10 | longitude | decimal(10,7) | YES | NULL |  |
| 11 | name | varchar(200) | NO | NULL |  |
| 12 | open_time | time(6) | YES | NULL |  |
| 13 | phone | varchar(20) | YES | NULL |  |
| 14 | status | varchar(30) | YES | NULL |  |
| 15 | updated_at | datetime(6) | YES | NULL |  |
| 16 | ward | varchar(100) | YES | NULL |  |
| 17 | owner_id | bigint | NO | NULL |  |

## Index inventory — PASS

96 indexes total: 30 primary keys, 18 non-primary unique indexes, 48 ordinary indexes; 115 index-column entries.

| Table | Index | Kind | Ordered columns |
| --- | --- | --- | --- |
| booking_details | fk_booking_details_time_slot | INDEX | time_slot_id |
| booking_details | idx_booking_details_booking | INDEX | booking_id |
| booking_details | idx_booking_details_court_date | INDEX | court_id, booking_date |
| booking_details | PRIMARY | PRIMARY | id |
| bookings | fk_bookings_user | INDEX | user_id |
| bookings | PRIMARY | PRIMARY | id |
| bookings | uk_bookings_booking_code | UNIQUE | booking_code |
| court_prices | idx_court_prices_court | INDEX | court_id |
| court_prices | idx_court_prices_time_slot | INDEX | time_slot_id |
| court_prices | PRIMARY | PRIMARY | id |
| court_schedules | PRIMARY | PRIMARY | id |
| court_schedules | uk_court_schedules_court_day | UNIQUE | court_id, day_of_week |
| courts | idx_courts_sport | INDEX | sport_id |
| courts | idx_courts_venue | INDEX | venue_id |
| courts | PRIMARY | PRIMARY | id |
| flyway_schema_history | flyway_schema_history_s_idx | INDEX | success |
| flyway_schema_history | PRIMARY | PRIMARY | installed_rank |
| match_participants | idx_match_participant_team | INDEX | tournament_team_id |
| match_participants | idx_match_participant_user | INDEX | user_id |
| match_participants | PRIMARY | PRIMARY | id |
| match_participants | uk_match_participant_match_user | UNIQUE | match_id, user_id |
| matches | FK2tqi9ywalspufwx643diiyw7v | INDEX | result_recorded_by |
| matches | FKfw6mwemgqd1313202bwss0gwk | INDEX | tournament_team1_id |
| matches | FKhnnn9ew76f4qqb8mjpjkmngfi | INDEX | tournament_team2_id |
| matches | FKmmxefmy7q50kyv151r495ism3 | INDEX | winner_tournament_team_id |
| matches | idx_matches_court_schedule | INDEX | court_id, scheduled_start_at, scheduled_end_at |
| matches | idx_matches_next_match | INDEX | next_match_id |
| matches | idx_matches_round | INDEX | round_id |
| matches | idx_matches_tournament | INDEX | tournament_id |
| matches | PRIMARY | PRIMARY | id |
| matches | uk_matches_round_match_number | UNIQUE | round_id, match_number |
| password_reset_challenges | idx_password_reset_expiry | INDEX | expires_at |
| password_reset_challenges | PRIMARY | PRIMARY | id |
| password_reset_challenges | uk_password_reset_user | UNIQUE | user_id |
| password_reset_rate_buckets | idx_password_reset_rate_window | INDEX | window_start |
| password_reset_rate_buckets | PRIMARY | PRIMARY | bucket_key |
| permissions | PRIMARY | PRIMARY | id |
| permissions | uk_permissions_code | UNIQUE | code |
| role_permissions | FKn5fotdgk8d1xvo8nav9uv3muc | INDEX | role_id |
| role_permissions | PRIMARY | PRIMARY | permission_id, role_id |
| roles | PRIMARY | PRIMARY | id |
| roles | uk_roles_name | UNIQUE | name |
| sports | PRIMARY | PRIMARY | id |
| sports | UK_tj61or3k005spbrx0lgjpwtde | UNIQUE | name |
| support_contact_grants | FK1ywf3gl0j6ry8g2fchfcr5rwr | INDEX | customer_id |
| support_contact_grants | FK619yg1oubwsthrklghub7a5bv | INDEX | granted_by |
| support_contact_grants | FK7fjuq4cf1ci1jrj9ty5o4bh1s | INDEX | tournament_id |
| support_contact_grants | FKmxorv74exaw3t15t5vg1p0d5x | INDEX | venue_id |
| support_contact_grants | PRIMARY | PRIMARY | id |
| support_contact_grants | uk_support_contact | UNIQUE | operator_id, customer_id |
| support_conversation_events | FKq76axaa29s5ris7a9a3kvsdgr | INDEX | actor_user_id |
| support_conversation_events | idx_support_event_conversation | INDEX | conversation_id, id |
| support_conversation_events | PRIMARY | PRIMARY | id |
| support_conversations | FKaanr78pk5g9y2rbtktgtqupbc | INDEX | tournament_id |
| support_conversations | FKckmye105thbmgirym9scrwhde | INDEX | venue_id |
| support_conversations | FKjr8gm6d5k9789uvdpphaoeuo1 | INDEX | initiated_by_user_id |
| support_conversations | idx_support_customer | INDEX | customer_user_id |
| support_conversations | idx_support_staff | INDEX | assigned_staff_id |
| support_conversations | idx_support_status | INDEX | status |
| support_conversations | PRIMARY | PRIMARY | id |
| support_messages | idx_support_message_conversation | INDEX | conversation_id |
| support_messages | idx_support_message_sender | INDEX | sender_id |
| support_messages | idx_support_message_sent_at | INDEX | sent_at |
| support_messages | PRIMARY | PRIMARY | id |
| teams | idx_teams_owner_user | INDEX | owner_user_id |
| teams | idx_teams_sport | INDEX | sport_id |
| teams | PRIMARY | PRIMARY | id |
| time_slots | PRIMARY | PRIMARY | id |
| time_slots | uk_time_slots_start_end | UNIQUE | start_time, end_time |
| tournament_rounds | PRIMARY | PRIMARY | id |
| tournament_rounds | uk_tournament_rounds_tournament_round | UNIQUE | tournament_id, round_number |
| tournament_teams | FKfdh1y15gds2l1e08j7qlhm9e2 | INDEX | team_id |
| tournament_teams | PRIMARY | PRIMARY | id |
| tournament_teams | uk_tournament_teams_tournament_team | UNIQUE | tournament_id, team_id |
| tournaments | FKg9th3w94s0c70bexogt0g3syw | INDEX | created_by |
| tournaments | idx_tournaments_sport | INDEX | sport_id |
| tournaments | idx_tournaments_status | INDEX | status |
| tournaments | idx_tournaments_venue | INDEX | venue_id |
| tournaments | PRIMARY | PRIMARY | id |
| user_auth_providers | PRIMARY | PRIMARY | id |
| user_auth_providers | uk_auth_provider_subject | UNIQUE | provider, provider_subject |
| user_auth_providers | uk_auth_user_provider | UNIQUE | user_id, provider |
| user_profiles | PRIMARY | PRIMARY | id |
| user_profiles | uk_user_profiles_user | UNIQUE | user_id |
| user_roles | FKhfh9dx7w3ubf1co1vdev94g3f | INDEX | user_id |
| user_roles | PRIMARY | PRIMARY | role_id, user_id |
| user_sport_ranks | idx_rank_leaderboard | INDEX | sport_id, rating_points |
| user_sport_ranks | PRIMARY | PRIMARY | id |
| user_sport_ranks | uk_rank_user_sport | UNIQUE | user_id, sport_id |
| users | PRIMARY | PRIMARY | id |
| users | uk_users_email | UNIQUE | email |
| users | uk_users_username | UNIQUE | username |
| venue_staff_assignments | idx_venue_staff_user_active | INDEX | user_id, is_active |
| venue_staff_assignments | PRIMARY | PRIMARY | venue_id, user_id |
| venues | FKq22to1hxop8unjpmeawieega6 | INDEX | owner_id |
| venues | PRIMARY | PRIMARY | id |

## Foreign key inventory — PASS

| Table | Constraint | Column | References | ON UPDATE | ON DELETE |
| --- | --- | --- | --- | --- | --- |
| booking_details | fk_booking_details_booking | booking_id | bookings.id | NO ACTION | NO ACTION |
| booking_details | fk_booking_details_court | court_id | courts.id | NO ACTION | NO ACTION |
| booking_details | fk_booking_details_time_slot | time_slot_id | time_slots.id | NO ACTION | NO ACTION |
| bookings | fk_bookings_user | user_id | users.id | NO ACTION | NO ACTION |
| court_prices | FKb2ugocf4ltjitavypqvy5sby0 | time_slot_id | time_slots.id | NO ACTION | NO ACTION |
| court_prices | FKnxe50j4uudt7180en0x57lp69 | court_id | courts.id | NO ACTION | NO ACTION |
| court_schedules | FKng5egae5us8jm646ld017fxku | court_id | courts.id | NO ACTION | NO ACTION |
| courts | FKc588eogjvkwv2gfs9ulycwbk1 | venue_id | venues.id | NO ACTION | NO ACTION |
| courts | FKl47nyo4h27u5jruxs7utlo0va | sport_id | sports.id | NO ACTION | NO ACTION |
| match_participants | fk_match_participants_match | match_id | matches.id | NO ACTION | NO ACTION |
| match_participants | fk_match_participants_tournament_team | tournament_team_id | tournament_teams.id | NO ACTION | NO ACTION |
| match_participants | FKm35d91t9ubp6okh30tqgtmb6i | user_id | users.id | NO ACTION | NO ACTION |
| matches | FK2tqi9ywalspufwx643diiyw7v | result_recorded_by | users.id | NO ACTION | NO ACTION |
| matches | FK7tafcn2nqamuh4kq2fbhju8yc | next_match_id | matches.id | NO ACTION | NO ACTION |
| matches | FK9at6y4yc6k2kbtmqxkkh9xi0u | court_id | courts.id | NO ACTION | NO ACTION |
| matches | FKeeniokyjgo5k6rmhjujatn27i | tournament_id | tournaments.id | NO ACTION | NO ACTION |
| matches | FKfw6mwemgqd1313202bwss0gwk | tournament_team1_id | tournament_teams.id | NO ACTION | NO ACTION |
| matches | FKhnnn9ew76f4qqb8mjpjkmngfi | tournament_team2_id | tournament_teams.id | NO ACTION | NO ACTION |
| matches | FKmmxefmy7q50kyv151r495ism3 | winner_tournament_team_id | tournament_teams.id | NO ACTION | NO ACTION |
| matches | FKmtvwwbik21l08hnsk1sb5l4av | round_id | tournament_rounds.id | NO ACTION | NO ACTION |
| password_reset_challenges | fk_password_reset_user | user_id | users.id | RESTRICT | RESTRICT |
| role_permissions | FKegdk29eiy7mdtefy5c7eirr6e | permission_id | permissions.id | NO ACTION | NO ACTION |
| role_permissions | FKn5fotdgk8d1xvo8nav9uv3muc | role_id | roles.id | NO ACTION | NO ACTION |
| support_contact_grants | FK1ywf3gl0j6ry8g2fchfcr5rwr | customer_id | users.id | NO ACTION | NO ACTION |
| support_contact_grants | FK619yg1oubwsthrklghub7a5bv | granted_by | users.id | NO ACTION | NO ACTION |
| support_contact_grants | FK7fjuq4cf1ci1jrj9ty5o4bh1s | tournament_id | tournaments.id | NO ACTION | NO ACTION |
| support_contact_grants | FK7xygoi92a7qo83e2fld2n1jo0 | operator_id | users.id | NO ACTION | NO ACTION |
| support_contact_grants | FKmxorv74exaw3t15t5vg1p0d5x | venue_id | venues.id | NO ACTION | NO ACTION |
| support_conversation_events | FK5b3ig2wle998k5hcxi6mooqh0 | conversation_id | support_conversations.id | NO ACTION | NO ACTION |
| support_conversation_events | FKq76axaa29s5ris7a9a3kvsdgr | actor_user_id | users.id | NO ACTION | NO ACTION |
| support_conversations | FK9xfjj246nn0qkna2kstck2m9m | customer_user_id | users.id | NO ACTION | NO ACTION |
| support_conversations | FKaanr78pk5g9y2rbtktgtqupbc | tournament_id | tournaments.id | NO ACTION | NO ACTION |
| support_conversations | FKckmye105thbmgirym9scrwhde | venue_id | venues.id | NO ACTION | NO ACTION |
| support_conversations | FKh4i2pyvngtr62f4vqtxa3tmla | assigned_staff_id | users.id | NO ACTION | NO ACTION |
| support_conversations | FKjr8gm6d5k9789uvdpphaoeuo1 | initiated_by_user_id | users.id | NO ACTION | NO ACTION |
| support_messages | FKmnjbe8u4i9wt1eyo43px15nvc | conversation_id | support_conversations.id | NO ACTION | NO ACTION |
| support_messages | FKt3x5f2qc7d89medr0xxslx982 | sender_id | users.id | NO ACTION | NO ACTION |
| teams | FKc2kpkonbxgprdwilacrp2tkp8 | sport_id | sports.id | NO ACTION | NO ACTION |
| teams | FKn246hj465ii5pgja5g4q8ktoy | owner_user_id | users.id | NO ACTION | NO ACTION |
| tournament_rounds | FKogdi0xmnrcooq9e1rnge3mxfc | tournament_id | tournaments.id | NO ACTION | NO ACTION |
| tournament_teams | FKfdh1y15gds2l1e08j7qlhm9e2 | team_id | teams.id | NO ACTION | NO ACTION |
| tournament_teams | FKkbbpiasv8aqbh6uwc1m0wlvw4 | tournament_id | tournaments.id | NO ACTION | NO ACTION |
| tournaments | FKfbejtwetlh64k4r8qx57modfw | venue_id | venues.id | NO ACTION | NO ACTION |
| tournaments | FKg9th3w94s0c70bexogt0g3syw | created_by | users.id | NO ACTION | NO ACTION |
| tournaments | FKtfww9ee33aoy7mkoohd1t3d1o | sport_id | sports.id | NO ACTION | NO ACTION |
| user_auth_providers | FK36nn9pmlugyb6c34h3vakuai | user_id | users.id | NO ACTION | NO ACTION |
| user_profiles | FKjcad5nfve11khsnpwj1mv8frj | user_id | users.id | NO ACTION | NO ACTION |
| user_roles | FKh8ciramu9cc9q3qcqiv4ue8a6 | role_id | roles.id | NO ACTION | NO ACTION |
| user_roles | FKhfh9dx7w3ubf1co1vdev94g3f | user_id | users.id | NO ACTION | NO ACTION |
| user_sport_ranks | FK1aw9wr8cqdfn62c9hfa8hx7vw | sport_id | sports.id | NO ACTION | NO ACTION |
| user_sport_ranks | FK7o7uguh4exws50b0g42u14lje | user_id | users.id | NO ACTION | NO ACTION |
| venue_staff_assignments | fk_venue_staff_user | user_id | users.id | NO ACTION | NO ACTION |
| venue_staff_assignments | fk_venue_staff_venue | venue_id | venues.id | NO ACTION | NO ACTION |
| venues | FKq22to1hxop8unjpmeawieega6 | owner_id | users.id | NO ACTION | NO ACTION |

All FK referenced schemas equal the target schema. No cross-schema FK was observed.

## CHECK and trigger inventory — PASS

| Table.Constraint | Enforced | Clause |
| --- | --- | --- |
| court_prices.court_prices_chk_1 | YES | ((`day_of_week` >= 1) and (`day_of_week` <= 7)) |
| court_schedules.court_schedules_chk_1 | YES | ((`day_of_week` >= 1) and (`day_of_week` <= 7)) |
| password_reset_challenges.ck_password_reset_values | YES | ((`attempts` between 0 and 5) and (`credential_version` >= 0) and (`expires_at` > `created_at`) and (`state` in (_utf8mb4'PENDING',_utf8mb4'SENT',_utf8mb4'VERIFIED',_utf8mb4'CONSUMED',_utf8mb4'REVOKED')) and ((`state` not in (_utf8mb4'PENDING',_utf8mb4'SENT')) or ((`otp_mac` is not null) and (`grant_hash` is null))) and ((`state` <> _utf8mb4'VERIFIED') or ((`otp_mac` is null) and (`grant_hash` is not null) and (`grant_expires_at` is not null))) and ((`state` not in (_utf8mb4'CONSUMED',_utf8mb4'REVOKED')) or ((`otp_mac` is null) and (`grant_hash` is null)))) |
| password_reset_rate_buckets.ck_password_reset_rate_values | YES | ((`request_count` >= 0) and (`verify_count` >= 0) and (`reset_count` >= 0)) |
| users.ck_users_credential_version | YES | (`credential_version` >= 0) |

No triggers returned for the target schema. V1–V4 define no triggers. Five CHECK constraints are present and ENFORCED=YES. This is metadata verification; rejection of invalid records was not exercised.

## WARN / blockers before V5–V6

- No V1–V4 metadata blocker was found. This report does not authorize applying V5/V6.
- V5/V6 remain READY-FOR-REVIEW outside runtime. Owner must approve their exact source, test migration location and controlled apply/recovery plan. MySQL DDL implicit commits require preserving state and evidence on any failure; no automatic clean/repair/retry.
- Flyway DELIMITER parsing and actual V5/V6 PK/FK/CHECK/occupied-sport/activation/enrollment triggers remain NOT RUN.
- Genuine J7 activation/proof, immutable enrollment UPDATE behavior, rollback and concurrent Rank creation require separately approved acceptance; no fake ACTIVE proof was created here.
- Testing as root cannot prove runtime no-DELETE privileges. Runtime grants/DELETE policy and persistence opt-in/POST approval remain separate gates.

## Executed inventory SELECT

```sql
SELECT 'history' AS kind, version AS object_name, JSON_OBJECT('rank',installed_rank,'description',description,'script',script,'checksum',checksum,'success',success,'type',type) AS details FROM sporthub_j2ee_rank_parity_test_20261123.flyway_schema_history
UNION ALL SELECT 'table',TABLE_NAME,JSON_OBJECT('engine',ENGINE,'type',TABLE_TYPE,'collation',TABLE_COLLATION) FROM information_schema.TABLES WHERE TABLE_SCHEMA=DATABASE()
UNION ALL SELECT 'column',CONCAT(TABLE_NAME,'.',COLUMN_NAME),JSON_OBJECT('position',ORDINAL_POSITION,'type',COLUMN_TYPE,'nullable',IS_NULLABLE,'default',COLUMN_DEFAULT,'extra',EXTRA,'generation',GENERATION_EXPRESSION,'collation',COLLATION_NAME) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE()
UNION ALL SELECT 'index',CONCAT(TABLE_NAME,'.',INDEX_NAME,'.',SEQ_IN_INDEX),JSON_OBJECT('column',COLUMN_NAME,'non_unique',NON_UNIQUE,'type',INDEX_TYPE,'prefix',SUB_PART,'visible',IS_VISIBLE,'expression',EXPRESSION) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA=DATABASE()
UNION ALL SELECT 'fk',CONCAT(k.TABLE_NAME,'.',k.CONSTRAINT_NAME,'.',k.ORDINAL_POSITION),JSON_OBJECT('column',k.COLUMN_NAME,'ref_schema',k.REFERENCED_TABLE_SCHEMA,'ref_table',k.REFERENCED_TABLE_NAME,'ref_column',k.REFERENCED_COLUMN_NAME,'update',r.UPDATE_RULE,'delete',r.DELETE_RULE) FROM information_schema.KEY_COLUMN_USAGE k JOIN information_schema.REFERENTIAL_CONSTRAINTS r ON r.CONSTRAINT_SCHEMA=k.CONSTRAINT_SCHEMA AND r.CONSTRAINT_NAME=k.CONSTRAINT_NAME AND r.TABLE_NAME=k.TABLE_NAME WHERE k.CONSTRAINT_SCHEMA=DATABASE() AND k.REFERENCED_TABLE_NAME IS NOT NULL
UNION ALL SELECT 'check',CONCAT(t.TABLE_NAME,'.',t.CONSTRAINT_NAME),JSON_OBJECT('clause',c.CHECK_CLAUSE,'enforced',t.ENFORCED) FROM information_schema.TABLE_CONSTRAINTS t JOIN information_schema.CHECK_CONSTRAINTS c ON c.CONSTRAINT_SCHEMA=t.CONSTRAINT_SCHEMA AND c.CONSTRAINT_NAME=t.CONSTRAINT_NAME WHERE t.CONSTRAINT_SCHEMA=DATABASE() AND t.CONSTRAINT_TYPE='CHECK'
UNION ALL SELECT 'trigger',TRIGGER_NAME,JSON_OBJECT('table',EVENT_OBJECT_TABLE,'event',EVENT_MANIPULATION,'timing',ACTION_TIMING,'statement',ACTION_STATEMENT) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA=DATABASE()
UNION ALL SELECT 'server','checks',JSON_OBJECT('fk',@@foreign_key_checks,'unique',@@unique_checks,'engine',@@default_storage_engine,'user',CURRENT_USER())
ORDER BY kind, object_name;
```
