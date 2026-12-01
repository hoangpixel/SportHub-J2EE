# Person 2: production data sources

Home venue cards, sport filters, sport discovery cards and venue/sport statistics
now use the same J2EE APIs as the venue management and map screens. There is no
fallback to fixtures when requests fail. Static branding assets are not venue data.

## API contracts

- Public venues: GET /api/venues, status=ACTIVE, sortBy=id, direction=asc.
- Public sports: GET /api/sports; only ACTIVE entries are offered for selection.
- Both collections load every Spring Page, deduplicate IDs and preserve real IDs.
- Home search sends the numeric sport ID in the existing sport query parameter.
- Managed dashboard: ADMIN uses the existing public active-venue collection;
  OWNER uses GET /api/owner/venues; STAFF uses GET /api/staff/venues followed by
  GET /api/venues/{id} for the full venue data, as in the existing map service.
- Existing Axios JWT handling and existing backend authorization remain unchanged.

Cards use name, address, imageUrl, openTime and closeTime from the response.
No image means a missing-image state, not a fabricated venue photograph.
Sport names, descriptions and iconUrl come from the sports API.
The venue response has no rating, booking-popularity rank, amenities collection,
minimum price or court count. Home cards no longer invent these values or label
venues as most booked. Users follow the existing detail link to view court prices.
The managed dashboard no longer calls a configured court count "available courts".

Requests have loading, empty, failure and retry states. Failures clear prior data;
aborted/stale requests cannot update the unmounted resource. Unknown statistics
show a dash instead of a misleading zero. Successful empty collections show zero.

## Verification (2026-11-20)

- 34 focused frontend tests passed (including 7 new directory/resource tests).
- Production build passed with output in sporthub-api/target/venue-real-data-frontend
  to avoid overwriting existing dist work. Existing large-bundle warning remains.
- Read-only requests to the running localhost:8080 API returned 11 venues and
  6 sports. The actual localhost:5173 homepage rendered API venue names/IDs,
  opening hours, sport descriptions and counts of 11 venues, 8 cities, 6 sports.
- Checked the homepage at 1280px and 390px; no horizontal document overflow.
- localhost:5173 is the backend's currently allowed frontend CORS origin.
  A temporary 127.0.0.1:5179 preview correctly showed API errors, not sample data.
  No backend security/CORS changes were made for the preview.
- Authenticated admin/owner/staff browser flows were not re-verified in this pass;
  role routing remains covered by the existing venue-map service tests.
- No database writes, schema changes or fixture deletions were performed.

## Deliberately preserved outside Person 2

This is not a claim that all application modules are free of mocks. Booking,
payments, vouchers, reviews/testimonials, teams, matches, tournaments, open-play
and analytics still contain contributor-owned fixtures and static example data.
Their imports (including the remaining tournament import on home and booking /
match / tournament imports on dashboard) and the shared mock-data file are kept
intact per the assignment boundary. They require their respective real API work.
Test-only fixtures remain isolated from production data loading.
