import { afterEach, it, expect } from 'vitest';
import { getAuthClaims, isAuthenticated } from './authz';
const token = (claims) => `e30.${btoa(JSON.stringify(claims))}.signature`;
afterEach(() => localStorage.clear());
it('uses SportHub numeric userId and subject username', () => {
  localStorage.setItem(
    'accessToken',
    token({
      sub: 'alice',
      userId: 42,
      exp: Math.floor(Date.now() / 1000) + 3600,
      roles: ['ROLE_USER'],
    }),
  );
  expect(getAuthClaims()).toMatchObject({ userId: 42, username: 'alice', isAuthenticated: true });
});
it('rejects malformed and expired sessions even if stored user claims remain', () => {
  localStorage.setItem('user', JSON.stringify({ roles: ['ADMIN'] }));
  for (const value of ['broken', token({ sub: 'alice', exp: 1 })]) {
    localStorage.setItem('accessToken', value);
    expect(isAuthenticated()).toBe(false);
    expect(getAuthClaims().roles).toEqual([]);
  }
});
