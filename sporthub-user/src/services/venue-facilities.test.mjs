import test from 'node:test';
import assert from 'node:assert/strict';
import {
  cleanVenueDescription,
  facilityNamesFromDescription,
  packVenueDescriptionWithFacilities,
} from './venue-facilities.mjs';

test('facility metadata round-trips without leaking into the visible description', () => {
  const encoded = packVenueDescriptionWithFacilities('Intro text', ['Wifi', 'Parking'], 12);
  assert.equal(cleanVenueDescription(encoded), 'Intro text');
  assert.deepEqual(facilityNamesFromDescription(encoded), ['Wifi', 'Parking']);
});

test('malformed or missing facility metadata produces an empty list', () => {
  assert.deepEqual(facilityNamesFromDescription('Plain description'), []);
  assert.deepEqual(facilityNamesFromDescription('Text\n<!--FACILITIES:{bad}-->'), []);
});
