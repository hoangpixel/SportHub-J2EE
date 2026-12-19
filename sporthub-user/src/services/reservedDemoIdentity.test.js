import { afterEach, expect, it, vi } from 'vitest';
import { reservedDemoIdentityErrors } from './reservedDemoIdentity';

afterEach(() => vi.unstubAllEnvs());

it.each([
  ['user00', false],
  ['user01', true],
  ['user09', true],
  ['user10', true],
  ['user20', true],
  ['user21', false],
  ['USER10', true],
  ['user1', false],
  ['user9', false],
  ['user100', false],
  ['admin01', true],
  ['owner01', true],
  ['staff01', true],
])('checks username and email boundaries for %s', (identity, reserved) => {
  vi.stubEnv('VITE_VERCEL_ENV', 'production');
  const errors = reservedDemoIdentityErrors({
    username: `  ${identity}  `,
    email: `  ${identity}@EXAMPLE.COM  `,
  });
  expect(Object.keys(errors)).toEqual(reserved ? ['username', 'email'] : []);
});

it('allows lookalikes on the example domain and demo email names on other domains', () => {
  vi.stubEnv('VITE_VERCEL_ENV', 'production');
  for (const email of ['other@example.com', 'user10@example.net', 'user10@example.com.vn']) {
    expect(reservedDemoIdentityErrors({ username: 'user21', email })).toEqual({});
  }
});

it.each([undefined, 'preview', 'development'])(
  'leaves demo identities available when VITE_VERCEL_ENV is %s',
  (environment) => {
    vi.stubEnv('VITE_VERCEL_ENV', environment);
    expect(reservedDemoIdentityErrors({ username: 'user01', email: 'user01@example.com' })).toEqual({});
  },
);
