import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function auth(decoded, storedUser = null, token = 'test-token') {
  const source = readFileSync(new URL('./authz.js', import.meta.url), 'utf8')
    .replace(/^import .*;\r?\n/gm, '')
    .replace(/^export /gm, '');
  return vm.runInNewContext(
    source + '\n({ getAuthClaims, hasPermission, hasRole, canManageVenue });',
    {
      jwtDecode: () => decoded,
      localStorage: {
        getItem: (key) =>
          key === 'accessToken' ? token : storedUser ? JSON.stringify(storedUser) : null,
      },
      console,
    },
  );
}

test('J2EE subject is username while userId is the numeric database ID', () => {
  const api = auth({
    sub: 'owner-a',
    userId: 17,
    roles: ['ROLE_OWNER'],
    permissions: ['UPDATE_OWN_VENUE'],
  });
  const claims = api.getAuthClaims();
  assert.equal(claims.userId, 17);
  assert.equal(claims.username, 'owner-a');
  assert.equal(api.hasPermission('UPDATE_OWN_VENUE'), true);
  assert.equal(api.hasRole(['OWNER']), true);
});

test('stored profile display names never replace the J2EE subject username', () => {
  const claims = auth(
    { sub: 'owner-a', userId: 17 },
    { fullName: 'Owner Display Name', userId: 99 },
  ).getAuthClaims();
  assert.equal(claims.username, 'owner-a');
  assert.equal(claims.userId, 17);
});

test('explicit username claims and NET numeric subject remain compatible', () => {
  const claims = auth({
    sub: '42',
    unique_name: 'net-owner',
    email: 'owner@example.test',
  }).getAuthClaims();
  assert.equal(claims.username, 'net-owner');
  assert.equal(claims.userId, '42');
  assert.equal(claims.email, 'owner@example.test');
});

test('NET name identifier and name claims take precedence over subject fallback', () => {
  const claims = auth({
    sub: 'legacy-subject',
    'http://schemas.xmlsoap.org/ws/2005/05/identity/claims/nameidentifier': '91',
    'http://schemas.xmlsoap.org/ws/2005/05/identity/claims/name': 'legacy-owner',
  }).getAuthClaims();
  assert.equal(claims.userId, '91');
  assert.equal(claims.username, 'legacy-owner');
});

test('missing JWT stays unauthenticated even when a stored user exists', () => {
  const api = auth({}, { username: 'owner-a', permissions: ['UPDATE_OWN_VENUE'] }, null);
  assert.equal(api.getAuthClaims().isAuthenticated, false);
  assert.equal(api.hasPermission('UPDATE_OWN_VENUE'), false);
});

test('fixed claims enable owner-only controls, not edits of somebody else venues', () => {
  const api = auth({ sub: 'owner-a', userId: 17, permissions: ['UPDATE_OWN_VENUE'] });
  const canEdit = (venue) => api.canManageVenue(venue, 'UPDATE_OWN_VENUE');
  assert.equal(canEdit({ ownerUsername: 'owner-a' }), true);
  assert.equal(canEdit({ ownerUsername: 'owner-b' }), false);
  assert.equal(canEdit({ ownerUsername: null }), false);
  const admin = auth({ sub: 'admin', userId: 1, roles: ['ROLE_ADMIN'] });
  assert.equal(admin.hasPermission('UPDATE_OWN_VENUE'), true);
});

test('venue list and detail retain explicit permission and ownership checks', () => {
  const list = readFileSync(new URL('../admin/pages/venues.jsx', import.meta.url), 'utf8');
  const detail = readFileSync(new URL('../admin/pages/venue-detail.jsx', import.meta.url), 'utf8');
  const listGate = list.match(/const canEdit = ([^;]+);/);
  const ownership = detail.match(/const ownsVenue = [^;]+;/);
  const detailGate = detail.match(/const canEdit = ([^;]+);/);
  assert.ok(listGate && ownership && detailGate);
  assert.match(list, /\{canEdit && \(\s*<button\b[^>]*onClick=\{onEdit\}/);
  assert.match(detail, /\{canEdit && \(\s*<Button onClick=\{\(\) => setEditing\(true\)\}>/);
  assert.match(detail, /\{editing && canEdit && \(\s*<VenueEditor/);

  const grant = 'UPDATE_OWN_VENUE';
  const venue = { ownerUsername: 'owner01' };
  for (const [allowed, username, permissions, expected] of [
    [true, 'owner01', [grant], true],
    [false, 'owner01', [grant], false],
    [true, 'other-owner', [grant], false],
    [true, 'owner01', [], false],
  ]) {
    const { canManageVenue } = auth({ sub: username, userId: 17, roles: ['OWNER'], permissions });
    assert.equal(vm.runInNewContext(listGate[1], { allowed, venue, canManageVenue }), expected);
    assert.equal(
      vm.runInNewContext(ownership[0] + detailGate[1], {
        allowed, username, venue, permissions, isOwner: true, isAdmin: false,
      }),
      expected,
    );
  }
  assert.equal(
    vm.runInNewContext(ownership[0] + detailGate[1], {
      allowed: true, username: 'staff01', venue, permissions: [grant], isOwner: false, isAdmin: false,
    }),
    false,
  );
});

test('admin with the required permission can manage other owners venues; other roles cannot', () => {
  const venue = { ownerUsername: 'owner-b' };
  for (const permission of ['UPDATE_OWN_VENUE', 'DELETE_OWN_VENUE', 'MANAGE_OWN_COURTS']) {
    const admin = auth({
      sub: 'admin',
      userId: 1,
      roles: ['ROLE_ADMIN'],
      permissions: [permission],
    });
    assert.equal(admin.canManageVenue(venue, permission), true);
    for (const role of ['OWNER', 'STAFF', 'USER']) {
      const other = auth({ sub: 'other', userId: 2, roles: [role], permissions: [permission] });
      assert.equal(other.canManageVenue(venue, permission), false);
    }
    assert.equal(
      auth({ sub: 'admin', userId: 1, roles: ['ADMIN'] }).canManageVenue(venue, permission),
      true,
    );
  }
});

test('admin has all permissions without an explicit permissions claim', () => {
  for (const role of ['ADMIN', 'ROLE_ADMIN', 'admin']) {
    const api = auth({ sub: 'admin', userId: 1, roles: [role] });
    assert.equal(api.hasPermission('MANAGE_OWN_COURTS'), true);
    assert.equal(
      api.hasPermission(['CREATE_VENUE', 'UPDATE_OWN_VENUE', 'DELETE_OWN_VENUE'], true),
      true,
    );
    assert.equal(api.hasPermission(['OPERATE_COURTS', 'VIEW_COURTS']), true);
    assert.equal(api.canManageVenue({ ownerUsername: 'other-owner' }, 'MANAGE_OWN_COURTS'), true);
  }
});

test('non-admin and logged-out users do not inherit admin permissions', () => {
  for (const role of ['OWNER', 'STAFF', 'USER']) {
    const api = auth({ sub: 'member', roles: [role], permissions: ['VIEW_COURTS'] });
    assert.equal(api.hasPermission('VIEW_COURTS'), true);
    assert.equal(api.hasPermission('MANAGE_OWN_COURTS'), false);
    assert.equal(api.hasPermission(['VIEW_COURTS', 'MANAGE_OWN_COURTS'], true), false);
  }
  const loggedOut = auth({}, { roles: ['ADMIN'] }, null);
  assert.equal(loggedOut.hasPermission('MANAGE_OWN_COURTS'), false);
  assert.equal(loggedOut.canManageVenue({ ownerUsername: 'other' }, 'UPDATE_OWN_VENUE'), false);
});
