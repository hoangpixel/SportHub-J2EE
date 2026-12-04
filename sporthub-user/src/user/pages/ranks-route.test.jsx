import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import App from '@/App';

vi.mock('@/user/components/user-layout', () => ({
  UserLayout: ({ children }) => <main>{children}</main>,
}));
vi.mock('@/user/pages/login', () => ({ default: () => <h1>Login route</h1> }));
vi.mock('@/user/pages/ranks', () => ({ default: () => <h1>Leaderboard route</h1> }));
beforeEach(() => localStorage.clear());

it('redirects a guest from the actual /ranks route to login', async () => {
  render(
    <MemoryRouter initialEntries={['/ranks']}>
      <App />
    </MemoryRouter>,
  );
  expect(await screen.findByRole('heading', { name: 'Login route' })).not.toBeNull();
  expect(screen.queryByRole('heading', { name: 'Leaderboard route' })).toBeNull();
});

it('lets an authenticated regular user enter the actual /ranks route', async () => {
  const claims = {
    sub: 'alice',
    userId: 1,
    roles: ['ROLE_USER'],
    exp: Math.floor(Date.now() / 1000) + 3600,
  };
  localStorage.setItem('accessToken', `e30.${btoa(JSON.stringify(claims))}.signature`);
  render(
    <MemoryRouter initialEntries={['/ranks']}>
      <App />
    </MemoryRouter>,
  );
  expect(await screen.findByRole('heading', { name: 'Leaderboard route' })).not.toBeNull();
});
