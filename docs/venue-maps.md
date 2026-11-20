# Venue maps (Person 2 frontend)

The Leaflet maps, styling, markers, search/area controls, popups, location picker
and Vietnamese geographic labels are ported from the NET frontend. Locations
come from the existing J2EE API, never the dashboard's legacy mock collection.

## Entry points

- User home: area explorer in the discovery section.
- User `/venues`: area explorer with city/district/ward and sport filtering.
- Admin dashboard, Co so tab: active venues within the current role's scope.
- Venue create/edit (list and detail): Add Location, click or drag the pin,
  confirm coordinates, then save the venue using its existing owner API.

`status: ACTIVE` replaces NET's `isActive` flag. Both latitude and longitude
remain optional. Missing/invalid coordinates are counted but never replaced
with fabricated locations. The API currently omits total court counts, so the
map does not invent a zero count. Map data loads all Spring pages (100/page),
independently of the paginated results list.

## Existing API contracts

- `GET /api/venues`: public/admin active venue map collection.
- `GET /api/owner/venues`: owner's own paginated venues.
- `GET /api/staff/venues`, then `GET /api/venues/{id}`: assigned staff venues
  and full coordinate data (assignment summaries omit coordinates).
- `POST /api/owner/venues`, `PUT /api/owner/venues/{id}`: existing venue writes,
  including numeric `latitude` and `longitude` from the confirmed picker.
- `POST /api/owner/venues/geocode`: address lookup matching the NET contract.

The geocoding endpoint is added without changing database schema, booking,
payment or conflict logic.
Authorization and errors remain enforced by the existing API.

## External maps and geocoding

OpenStreetMap supplies tiles with its attribution preserved. Like NET, address
lookup uses Photon through `POST /api/owner/venues/geocode`, like NET. The
frontend uses the existing authenticated Axios client; it no longer calls
Photon directly. Opening the picker can send its address through the backend
to Photon; the panel discloses this. Lookup is debounced, cached and cancelled on address changes or
closing; manual pins and saved coordinates are not silently overwritten. Map
selection remains usable when address lookup fails. No browser geolocation
permission or user's current location is requested.

Tile loading and address lookup need internet access and are subject to the
external services' availability and usage policies. A production deployment
may need its own configured geocoding provider. No service credentials
are embedded in this migration.

### Geocoding API

The request fields are `street` (5-255 characters), `ward` (optional, up to
100), `district` (optional, up to 100), and `city` (2-100). Either `ward` or
`district` is required. Input is trimmed. The server appends `Vietnam` to the
provider query and requests `countrycode=VN&limit=1`. It never accepts an
upstream URL from the request.

```json
{"street":"123 Nguyen Hue","ward":"Ben Nghe","district":"Quan 1","city":"Ho Chi Minh"}
```

Successful lookups return an object with
`location: { latitude: number, longitude: number, displayName: string }`.
No result returns exactly `{"location":null}`, not invented coordinates.

Authentication uses the existing JWT/security configuration. A valid active
account must have the `OWNER` or `ADMIN` role and `VIEW_VENUES` permission,
matching NET's management restriction. Missing/invalid login returns 401;
insufficient role/permission returns 403; invalid input returns 400 using
J2EE's existing validation/error envelope. This endpoint neither creates nor
updates a venue.

The backend caches up to 1000 queries case-insensitively (24 hours for a result,
10 minutes for no result). Only one uncached lookup runs at a time, with a
1100ms minimum interval between provider requests. Busy requests return 429
with `Retry-After: 2`; provider/timeout/invalid JSON failures return 503 with
the NET-compatible user message and no upstream details. Cached requests do
not consume the provider interval. Cache/rate limiting are per application
instance, as in NET, not distributed across replicas.

Set `VENUE_GEOCODING_BASE_URL` to override the default
`https://photon.komoot.io` in trusted server configuration. Connection and read
timeouts are each 8 seconds. The server sends its own SportHub User-Agent and
never forwards the user's JWT to Photon. This proxy needs no schema changes
or new dependencies.

The browser aborts stale requests and keeps manual pins; an already-running
synchronous provider request can continue on the server until completion or
timeout. This is a transport difference from NET's cancellation-token forwarding.

## Validation

Run the map and location tests with:

```powershell
node --test src/services/venue-map.test.mjs src/services/venue-location-search.test.mjs
```

For isolated browser checks, start Vite and visit
`/tests/venue-map-browser.html`. This test-only entry uses explicitly synthetic
fixtures and blocks form submissions; it is not included in the production
build or app routing. Exercise markers/search/area/reset/zoom, admin map,
empty states and both create/edit pickers at desktop and narrow viewports.
Verify the modal scroll area and footer remain separate after opening a map.
Real venue persistence still requires a running authenticated J2EE API.

### Results (2026-11-20)

- 26 tests passed: map/API adapters, location lookup state, facilities,
  schedule utilities and operational-status utilities.
- Production build passed using an isolated output directory:
  `npm.cmd run build -- --outDir ../sporthub-api/target/venue-map-frontend`.
- Browser fixture: real OSM tiles loaded; public markers/popups, search,
  district selection, zoom/reset, admin map and empty map were exercised.
- Create picker: clicking the map and confirming updated numeric coordinates
  in the form without submitting a venue.
- At 390 x 844, map content did not overflow horizontally. The edit dialog was
  820px tall, its scroll body was 691px with 1765px of content, and its footer
  stayed inside the viewport. Lower form inputs remained accessible by scroll.
- The normal `/venues` route rendered its API-error state because the local
  API at the configured `http://localhost:8080/api` was unreachable. Real API
  marker loading, authenticated role flows and database persistence have not
  been verified in the browser; no backend was started or database modified.
- Vite still reports the large-JavaScript-chunk warning. Dependency installation
  reports 19 audit findings; no unrelated dependency upgrade was attempted.

### Geocoding proxy follow-up (2026-11-20)

- `mvn.cmd -o "-Dtest=VenueGeocodingServiceTest,VenueGeocodingControllerTest,OwnerVenueImageControllerTest,OwnerVenueDeleteControllerTest,VenueServiceTest" test`
  passed 54 tests, including 40 geocoding service/controller cases.
- The controller tests use the real Spring Security configuration and JWT
  filter with mocked account/provider dependencies. They cover owner/admin
  success, anonymous/invalid-token 401, role/permission/account 403, validation
  400, null results, busy 429/Retry-After and provider failure 503.
- Service tests cover coordinate order/precision, query encoding, Vietnam
  restriction, request headers, cache expiry/bounds, concurrent requests,
  throttle recovery, malformed provider data and failed-request recovery.
- The 27 focused frontend tests passed, including the authenticated Axios
  geocoding adapter, address normalization, abort-signal forwarding and
  unchanged API failures.
- `npm.cmd run build -- --outDir ../sporthub-api/target/venue-geocoding-frontend`
  passed, retaining the existing large-chunk warning.
- Provider responses are simulated in automated tests. Live Photon calls and
  an authenticated browser round-trip against a running backend were not
  verified in this follow-up. No database/schema changes were required or run.
