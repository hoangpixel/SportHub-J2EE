import test from 'node:test';
import assert from 'node:assert/strict';
import {
  filterVenueStaff,
  canChangeOperationalStatus,
  operationsError,
  operationalStatuses,
} from './venue-operations-utils.mjs';

const staff = [
  { username: 'minh', fullName: 'Minh Huy', isActive: true },
  { username: 'staff2', fullName: null, isActive: false },
];

test('staff filtering searches names/usernames and handles revoked assignments', () => {
  assert.deepEqual(filterVenueStaff(staff, ' HUY ', 'true'), [staff[0]]);
  assert.deepEqual(filterVenueStaff(staff, 'STAFF2', 'false'), [staff[1]]);
  assert.deepEqual(filterVenueStaff(staff, '', ''), staff);
  assert.deepEqual(filterVenueStaff(staff, 'missing', ''), []);
});

test('status writes require permission and an active venue/court', () => {
  const court = { configuredStatus: 'AVAILABLE', status: 'AVAILABLE' };
  assert.equal(canChangeOperationalStatus(court, false), false);
  assert.equal(canChangeOperationalStatus(court, true), true);
  assert.equal(canChangeOperationalStatus({ ...court, status: 'INACTIVE' }, true), false);
  assert.equal(
    canChangeOperationalStatus({ configuredStatus: 'INACTIVE', status: 'INACTIVE' }, true),
    false,
  );
  assert.equal(
    canChangeOperationalStatus({ configuredStatus: 'UNKNOWN', status: 'UNKNOWN' }, true),
    false,
  );
  assert.equal(
    canChangeOperationalStatus({ configuredStatus: 'MAINTENANCE', status: 'MAINTENANCE' }, true),
    true,
  );
});

test('configuration controls never offer booking/session statuses', () => {
  assert.deepEqual(
    operationalStatuses.map(([value]) => value),
    ['AVAILABLE', 'UNAVAILABLE', 'MAINTENANCE'],
  );
});

test('API failures remain failures, not empty data or unsupported-API placeholders', () => {
  assert.match(operationsError({ response: { status: 403 } }), /OPERATE_COURTS/);
  assert.match(operationsError({ response: { status: 404 } }), /khởi động lại backend/);
  assert.match(operationsError({ response: { status: 401 } }), /đăng nhập lại/);
  assert.equal(
    operationsError({ response: { status: 409, data: { message: 'Conflict from API' } } }),
    'Conflict from API',
  );
  assert.match(operationsError({}), /Vui lòng thử lại/);
});
