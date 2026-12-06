import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { cleanVenueDescription, packVenueDescriptionWithFacilities } from './venue-facilities.mjs';

const page = readFileSync(new URL('../user/pages/venues.jsx', import.meta.url), 'utf8');
const detail = readFileSync(new URL('../user/pages/venue-detail.jsx', import.meta.url), 'utf8');
const routes = readFileSync(new URL('../App.jsx', import.meta.url), 'utf8');

test('directory cards strip facility metadata before truncating the visible description', () => {
  const description = packVenueDescriptionWithFacilities('Public description', ['Parking'], 42);
  assert.equal(cleanVenueDescription(description), 'Public description');
  assert.equal(cleanVenueDescription(null), '');
  assert.equal(cleanVenueDescription('<!--FACILITIES:{bad}-->'), '');
  assert.match(page, /cleanVenueDescription\(venue.description\)/);
  assert.doesNotMatch(page, /\{venue.description\}/);
});

test('directory cards align image proportions, body heights and bottom actions', () => {
  assert.match(page, /data-venue-result-grid\s+className="grid auto-rows-fr/);
  assert.match(page, /data-venue-result-card\s+className="group h-full min-w-0 gap-0/);
  assert.match(page, /aspect-\[16\/10\] shrink-0 overflow-hidden/);
  assert.match(page, /<CardContent className="flex min-w-0 flex-1 flex-col gap-2\.5 p-4"/);
  assert.match(page, /<p className="line-clamp-2 [^"]*\[overflow-wrap:anywhere\]">\s*\{description\}/);
  assert.match(page, /className="mt-auto [^"]*border-t[^"]*">\s*<Link[\s\S]*?>\s*Xem sân và lịch/);
  assert.match(page, /<SportImage\s+src=\{venue\.imageUrl\}\s+alt=\{venue\.name\}\s+className="size-full object-cover/);
});

test('the venue directory loads real venues and links through venue details to court booking', () => {
  assert.match(page, /getVenues\(filters, controller\.signal\)/);
  assert.match(page, /const filters = \{\s*keyword,\s*city:[^,]+,\s*district:[^,]+,\s*ward:[^,]+,\s*sportId:[^,]+,\s*status: 'ACTIVE',\s*page: queryPage,\s*size: 12,\s*sortBy,\s*direction,/);
  assert.match(page, /const queryPage = nearby\.position \? 0 : page/);
  assert.match(page, /fetchVenueMapPages\(getVenues, filters, controller\.signal\)/);
  assert.match(page, /result\.content\.slice\(page \* 12, \(page \+ 1\) \* 12\)/);
  assert.match(page, /const href = '\/venues\/' \+ venue\.id/);
  assert.match(page, /to=\{href\}[^>]*>\s*Xem sân và lịch/);
  assert.match(page, /result\.totalPages > 1/);
  assert.match(routes, /path="\/venues\/:id"/);
  assert.match(detail, /to=\{'\/court-booking\/' \+ court\.id\}>\s*Xem lịch trống/);
  assert.match(routes, /path="\/court-booking\/:courtId"/);
  assert.doesNotMatch(page + detail, /mock-data|reserveCourt|createBooking/);
});
