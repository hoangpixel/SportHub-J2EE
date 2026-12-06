import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { minimumCourtPrice } from './venue-detail-view.mjs';
import {
  cleanVenueDescription,
  facilityNamesFromDescription,
  packVenueDescriptionWithFacilities,
} from '../../services/venue-facilities.mjs';

const date = '2026-11-20';
const row = { status: 'ACTIVE', slotStartTime: '06:00:00', slotEndTime: '06:30:00', price: 130000 };

test('court cards show actual configured minimum with its slot duration, not hourly hints', () => {
  assert.deepEqual(
    minimumCourtPrice(
      [row, { ...row, price: 150000, slotStartTime: '17:00', slotEndTime: '17:30' }],
      { pricePerHour: 999999 },
      date,
    ),
    { duration: 30, min: 130000, max: 130000 },
  );
  assert.equal(
    minimumCourtPrice([{ ...row, slotEndTime: '07:30', price: 200000 }], {}, date).duration,
    90,
  );
});

test('missing, expired, future, inactive and invalid prices never fabricate a card price', () => {
  for (const prices of [
    [],
    [{ ...row, status: 'INACTIVE' }],
    [{ ...row, effectiveTo: '2026-11-19' }],
    [{ ...row, effectiveFrom: '2026-11-21' }],
    [{ ...row, price: null }],
    [{ ...row, price: -1 }],
    [{ ...row, slotEndTime: '05:00' }],
  ]) {
    assert.equal(minimumCourtPrice(prices, { pricePerHour: 100000 }, date), null);
  }
  assert.equal(minimumCourtPrice([{ ...row, price: 0 }], {}, date).min, 0);
});

test('public venue description and facilities use the existing API metadata separately', () => {
  const description = packVenueDescriptionWithFacilities(
    'Venue description',
    ['Parking', 'Changing room'],
    123,
  );
  assert.equal(cleanVenueDescription(description), 'Venue description');
  assert.deepEqual(facilityNamesFromDescription(description), ['Parking', 'Changing room']);
  assert.equal(cleanVenueDescription(null), '');
  assert.deepEqual(facilityNamesFromDescription(null), []);
});

test('detail page keeps real APIs, pagination, retries, court links and NET layout without mock or write APIs', () => {
  const source = readFileSync(new URL('../pages/venue-detail.jsx', import.meta.url), 'utf8');
  assert.match(source, /getVenue\(id, controller.signal\)/);
  assert.match(source, /getCourts\(\s*\{\s*venueId: id,\s*status: 'AVAILABLE',\s*page,\s*size: 12,\s*sortBy: 'name',\s*direction: 'asc'\s*\},\s*controller\.signal,?\s*\)/);
  assert.match(source, /getCourtPrices\(court.id, controller.signal\)/);
  assert.match(source, /cleanVenueDescription\(venue.description\)/);
  assert.match(source, /facilityNamesFromDescription\(venue.description\)/);
  assert.doesNotMatch(source, /\{venue.description\}|mock-data|reserveCourt|createBooking/);
  assert.match(source, /user-venue-gallery/);
  assert.match(source, /user-venue-sidebar/);
  assert.match(source, /\}, \[id, page, revision\]\)/);
  assert.match(source, /result\.totalPages > 1/);
  assert.match(source, /disabled=\{page === 0\}\s+onClick=\{\(\) => setPage\(page - 1\)\}/);
  assert.match(source, /disabled=\{page \+ 1 >= result\.totalPages\}\s+onClick=\{\(\) => setPage\(page \+ 1\)\}/);
  assert.match(source, /to=\{'\/court-booking\/' \+ court\.id\}>\s*Xem lịch trống/);
  assert.match(source, /if \(error \|\| !venue\)[\s\S]*?<SweetNotice>[\s\S]*?onClick=\{\(\) => setRevision\(\(value\) => value \+ 1\)\}>\s*Thử lại[\s\S]*?<\/SweetNotice>/);
});
