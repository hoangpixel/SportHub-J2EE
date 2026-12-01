import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { cleanVenueDescription, packVenueDescriptionWithFacilities } from './venue-facilities.mjs';

const page = readFileSync(new URL('../user/pages/venues.jsx', import.meta.url), 'utf8');

test('directory cards strip facility metadata before truncating the visible description', () => {
  const description = packVenueDescriptionWithFacilities('Public description', ['Parking'], 42);
  assert.equal(cleanVenueDescription(description), 'Public description');
  assert.equal(cleanVenueDescription(null), '');
  assert.equal(cleanVenueDescription('<!--FACILITIES:{bad}-->'), '');
  assert.match(page, /cleanVenueDescription\(venue.description\)/);
  assert.doesNotMatch(page, /\{venue.description\}/);
});

test('directory cards align image proportions, body heights and bottom actions', () => {
  assert.match(page, /data-venue-result-grid className="grid auto-rows-fr/);
  assert.match(page, /data-venue-result-card className="group h-full min-w-0 gap-0/);
  assert.match(page, /aspect-\[16\/10\] shrink-0 overflow-hidden/);
  assert.match(page, /flex min-w-0 flex-1 flex-col gap-3 p-4/);
  assert.match(page, /line-clamp-2 min-h-10 break-words/);
  assert.match(page, /className="mt-auto pt-1"/);
  assert.match(page, /<SportImage src=\{venue.imageUrl\}/);
});

test('venue and court cards keep real API loading, filters, pagination and route destinations', () => {
  assert.match(page, /viewMode === 'court' \? getCourtCatalog : getVenues/);
  assert.match(page, /page, size: 12, sortBy, direction/);
  assert.ok(page.includes('/court-booking/${venue.id}'));
  assert.match(page, /\/venues\/\$\{venue.id\}/);
  assert.match(page, /result.totalPages > 1/);
  assert.doesNotMatch(page, /mock-data|reserveCourt|createBooking/);
});
