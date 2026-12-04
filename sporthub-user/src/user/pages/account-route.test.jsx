import { it, expect, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import App from '@/App';
vi.mock('@/user/components/user-layout', () => ({
  UserLayout: ({ children }) => <main>{children}</main>,
}));
vi.mock('@/user/pages/profile', () => ({ default: () => <h1>My private profile</h1> }));
it('legacy account links URL redirects authenticated users to profile', async () => {
  localStorage.setItem(
    'accessToken',
    `e30.${btoa(JSON.stringify({ sub: 'user', userId: 1, roles: ['ROLE_USER'], exp: Math.floor(Date.now() / 1000) + 3600 }))}.signature`,
  );
  render(
    <MemoryRouter initialEntries={['/account-links']}>
      <App />
    </MemoryRouter>,
  );
  expect(await screen.findByRole('heading', { name: 'My private profile' })).toBeTruthy();
  localStorage.clear();
});
