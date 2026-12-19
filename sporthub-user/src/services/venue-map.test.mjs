import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { venuePosition, venueCoordinatePayload, venueMapMarkers } from './venue-map.mjs';
import {
  publicVenueAreas,
  publicVenueMapData,
  searchPublicVenues,
  groupVenueMarkers,
} from './public-venue-map.mjs';
import { fetchVenueMapPages, lookupVenueAddress } from './venue-map-api.mjs';

const venue = {
  id: 1,
  name: 'Sân Nguyễn Huệ',
  status: 'ACTIVE',
  address: '123 Nguyễn Huệ',
  city: 'Hồ Chí Minh',
  district: 'Quận 1',
  ward: 'Bến Nghé',
  latitude: '10.77',
  longitude: '106.7',
};

test('coordinates accept J2EE decimals, zero and boundaries but never manufacture a zero marker', () => {
  assert.deepEqual(venuePosition(venue), [10.77, 106.7]);
  for (const position of [
    [0, 0],
    [-90, -180],
    [90, 180],
  ]) {
    assert.deepEqual(venuePosition({ latitude: position[0], longitude: position[1] }), position);
  }
  for (const location of [
    {},
    { latitude: null, longitude: null },
    { latitude: '', longitude: ' ' },
    { latitude: false, longitude: 0 },
    { latitude: 91, longitude: 0 },
    { latitude: 0, longitude: 181 },
  ]) {
    assert.equal(venuePosition(location), null);
  }
  assert.deepEqual(venueCoordinatePayload({}), { latitude: null, longitude: null });
  assert.deepEqual(venueCoordinatePayload(venue), { latitude: 10.77, longitude: 106.7 });
  assert.throws(() => venueCoordinatePayload({ latitude: 10 }));
});

test('markers use ACTIVE status, real IDs and coordinates, excluding inactive or invalid venues', () => {
  assert.deepEqual(
    venueMapMarkers([
      venue,
      { ...venue, id: 2, status: 'INACTIVE' },
      { ...venue, id: 3, status: 'PENDING' },
      { ...venue, id: 4, latitude: null },
    ]).map((marker) => marker.id),
    [1],
  );
  const data = publicVenueMapData([venue, { ...venue, id: 2, latitude: null }]);
  assert.equal(data.missingCoordinates, 1);
  assert.equal(data.markers[0].detailPath, '/venues/1');
  assert.deepEqual(data.markers[0].position, [10.77, 106.7]);
});

test('area filtering separates identical district names across cities and supports wards and all', () => {
  const venues = [
    venue,
    { ...venue, id: 2, city: 'Hà Nội' },
    { ...venue, id: 3, ward: 'Khác' },
    { ...venue, id: 4, status: 'INACTIVE' },
  ];
  assert.equal(publicVenueAreas(venues).length, 2);
  assert.deepEqual(
    publicVenueMapData(venues, {
      city: venue.city,
      district: venue.district,
      ward: venue.ward,
    }).venues.map((item) => item.id),
    [1],
  );
  assert.equal(
    publicVenueMapData(venues, { city: 'all', district: 'all', ward: 'all' }).venues.length,
    3,
  );
  assert.deepEqual(searchPublicVenues(venues, 'san nguyen hue'), venues);
  assert.deepEqual(searchPublicVenues(venues, 'nonexistent'), []);
});

test('clustering retains all original marker coordinates and changes keys when membership changes', () => {
  const markers = venueMapMarkers([venue, { ...venue, id: 2 }, { ...venue, id: 3, latitude: 21 }]);
  const project = ([latitude, longitude]) => ({ x: latitude * 100, y: longitude * 100 });
  const groups = groupVenueMarkers(markers, project);
  assert.equal(groups.length, 2);
  assert.equal(groups[0].members.length, 2);
  assert.notEqual(groups[0].key, groupVenueMarkers(markers.slice(0, 1), project)[0].key);
  assert.deepEqual(markers[0].position, [10.77, 106.7]);
});

test('map collection loads every Spring page, deduplicates IDs and keeps API filters and abort signal', async () => {
  const calls = [];
  const signal = new AbortController().signal;
  const venues = await fetchVenueMapPages(
    async (params, receivedSignal) => {
      calls.push(params);
      assert.equal(receivedSignal, signal);
      return {
        data: {
          content: params.page === 0 ? [venue] : [venue, { ...venue, id: 2 }],
          totalPages: 2,
        },
      };
    },
    { sportId: 7, status: 'ACTIVE' },
    signal,
  );
  assert.deepEqual(
    venues.map((item) => item.id),
    [1, 2],
  );
  assert.deepEqual(
    calls.map((params) => params.page),
    [0, 1],
  );
  assert.ok(
    calls.every(
      (params) => params.size === 100 && params.sportId === 7 && params.status === 'ACTIVE',
    ),
  );
});

test('malformed pages and failed requests remain errors, not empty successful maps', async () => {
  for (const data of [
    [],
    {},
    { content: [], totalPages: -1 },
    { content: [venue], totalPages: 0 },
  ]) {
    await assert.rejects(fetchVenueMapPages(async () => ({ data })));
  }
  await assert.rejects(
    fetchVenueMapPages(async () => {
      throw new Error('offline');
    }),
    /offline/,
  );
  const controller = new AbortController();
  controller.abort();
  await assert.rejects(
    fetchVenueMapPages(
      async () => assert.fail('aborted requests must not load'),
      {},
      controller.signal,
    ),
  );
  assert.deepEqual(
    await fetchVenueMapPages(async () => ({ data: { content: [], totalPages: 0 } })),
    [],
  );
});

test('geocoding uses the authenticated J2EE endpoint, NET request contract and cancellation signal', async () => {
  const signal = new AbortController().signal;
  const result = await lookupVenueAddress(
    async (url, body, options) => {
      assert.equal(options.signal, signal);
      assert.equal(url, '/owner/venues/geocode');
      assert.deepEqual(body, {
        street: venue.address,
        city: venue.city,
        district: venue.district,
        ward: '',
      });
      return { data: { location: { latitude: 10.77, longitude: 106.7, displayName: venue.name } } };
    },
    { address: venue.address, province: venue.city, district: venue.district },
    { signal },
  );
  assert.deepEqual(result, { latitude: 10.77, longitude: 106.7, displayName: venue.name });
});

test('empty geocoding stays empty; invalid results and network failures cannot replace saved coordinates', async () => {
  assert.equal(await lookupVenueAddress(async () => ({ data: { location: null } }), {}), null);
  for (const data of [
    {},
    { location: undefined },
    { location: { latitude: 100, longitude: 300 } },
  ]) {
    await assert.rejects(lookupVenueAddress(async () => ({ data }), {}));
  }
  for (const status of [401, 403, 429, 503]) {
    const error = { response: { status, data: { message: 'API failure' } } };
    await assert.rejects(
      lookupVenueAddress(async () => {
        throw error;
      }, {}),
      (failure) => failure === error,
    );
  }
});

test('venue service sends geocoding through the shared authenticated Axios client, never a direct provider fetch', async () => {
  const signal = new AbortController().signal;
  const axiosClient = {
    post: async (url, body, options) => {
      assert.equal(url, '/owner/venues/geocode');
      assert.equal(body.street, venue.address);
      assert.equal(options.signal, signal);
      return { data: { location: null } };
    },
  };
  const source = readFileSync(new URL('./venueService.js', import.meta.url), 'utf8')
    .replace(/^import .*;$/gm, '')
    .replace(/^export /gm, '');
  const context = vm.createContext({ axiosClient, fetchVenueMapPages, lookupVenueAddress });
  vm.runInContext(`${source}\nthis.lookup = geocodeVenueAddress;`, context);
  assert.equal(await context.lookup(venue, { signal }), null);
  assert.doesNotMatch(
    readFileSync(new URL('./venue-map-api.mjs', import.meta.url), 'utf8'),
    /photon\.komoot|\bfetch\(/,
  );
});

test('admin, owner and staff maps use their existing API scopes, never mock data', async () => {
  const calls = [];
  const axiosClient = {
    get: async (url, options = {}) => {
      calls.push({ url, ...options });
      if (url === '/staff/venues') return { data: [{ id: 1 }] };
      if (url === '/venues/1') return { data: venue };
      return { data: { content: [venue], totalPages: 1 } };
    },
  };
  const source = readFileSync(new URL('./venueService.js', import.meta.url), 'utf8')
    .replace(/^import .*;$/gm, '')
    .replace(/^export /gm, '');
  const context = vm.createContext({ axiosClient, fetchVenueMapPages, lookupVenueAddress });
  vm.runInContext(`${source}\nthis.load = getManagedVenueMapData;`, context);
  const signal = new AbortController().signal;
  for (const [roles, path] of [
    [['ADMIN'], '/venues'],
    [['OWNER'], '/owner/venues'],
    [['STAFF'], '/staff/venues'],
  ]) {
    calls.length = 0;
    assert.equal((await context.load(roles, signal))[0].id, 1);
    assert.equal(calls[0].url, path);
    assert.ok(calls.every((call) => call.signal === signal));
  }
});

test('both public routes, dashboard tab and the shared create/edit form are wired to maps', () => {
  const source = (file) => readFileSync(new URL(`../${file}`, import.meta.url), 'utf8');
  for (const file of ['user/pages/home.jsx', 'user/pages/venues.jsx'])
    assert.match(source(file), /<VenueAreaMapResource/);
  assert.match(source('admin/pages/dashboard.jsx'), /<VenueDashboardMap/);
  const editor = source('admin/components/venue-editor.jsx');
  assert.match(editor, /<VenueLocationPanel/);
  assert.match(editor, /venueCoordinatePayload\(coordinates\)/);
  assert.match(editor, /venue-editor-body/);
  assert.match(source('components/shared/venue-map.jsx'), /<MapboxMap/);
  assert.match(source('components/shared/mapbox-map.jsx'), /new mapboxgl.Map/);
  assert.match(source('components/shared/mapbox-map.jsx'), /<VenueMapLabels/);
  assert.doesNotMatch(source('user/components/venue-area-map-resource.jsx'), /mock-data/);
  assert.doesNotMatch(source('admin/components/venue-dashboard-map.jsx'), /mock-data/);
});
