import { expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { AdminShell } from './admin-shell';

vi.mock('@/hooks/use-current-user-profile', () => ({
  default: () => ({ fullName: 'Admin Profile', username: 'admin', avatarUrl: null }),
}));
vi.mock('@/services/supportService', () => ({
  getStaffSupportConversations: vi.fn().mockResolvedValue({ data: { totalElements: 0 } }),
}));
vi.mock('@/services/supportSocket', () => ({
  createSupportSocket: () => ({ activate: vi.fn(), deactivate: vi.fn() }),
  subscribeSupportInbox: () => ({ unsubscribe: vi.fn() }),
}));

function mount(roles, permissions = []) {
  const claims = { sub: 'admin', userId: 1, roles, permissions, exp: Math.floor(Date.now() / 1000) + 3600 };
  localStorage.setItem('accessToken', 'e30.' + btoa(JSON.stringify(claims)) + '.signature');
  function Page() {
    const { pathname } = useLocation();
    return <AdminShell><main data-testid="current-page">{pathname}</main></AdminShell>;
  }
  return render(<MemoryRouter initialEntries={['/admin']}><Page /></MemoryRouter>);
}

it('keeps branding, account and navigation fixed across dashboard, schedule and venues', async () => {
  const user = userEvent.setup();
  const { container } = mount(['ROLE_ADMIN']);
  const sidebar = container.querySelector('aside');
  const links = () => [...sidebar.querySelectorAll('nav a')].map(link => [link.getAttribute('href'), link.textContent]);
  const originalLinks = links();
  expect(sidebar.querySelector('.venue-brand')).not.toBeNull();
  expect(within(sidebar).getByText('Admin Profile')).not.toBeNull();
  expect(originalLinks.length).toBeGreaterThan(10);
  for (const route of ['/admin/schedule', '/admin/venues', '/admin']) {
    await user.click(sidebar.querySelector('nav a[href="' + route + '"]'));
    expect(screen.getByTestId('current-page').textContent).toBe(route);
    expect(container.querySelector('aside')).toBe(sidebar);
    expect(links()).toEqual(originalLinks);
    expect(sidebar.querySelector('.venue-rail-account')).not.toBeNull();
    expect(container.firstChild.classList.contains('admin-shell')).toBe(true);
  }
});

it('retains permission filtering for non-admin users', () => {
  const { container } = mount(['ROLE_OWNER'], ['VIEW_COURTS']);
  const sidebar = container.querySelector('aside');
  expect(sidebar.querySelector('nav a[href="/admin/schedule"]')).not.toBeNull();
  expect(sidebar.querySelector('nav a[href="/admin/users"]')).toBeNull();
  expect(sidebar.querySelector('nav a[href="/admin/permissions"]')).toBeNull();
});

it('keeps the selected theme applied while navigating between venues and schedule', async () => {
  const user = userEvent.setup();
  const { container } = mount(['ROLE_ADMIN']);
  const themeToggle = container.querySelector('button[aria-label="Chuyển sang chế độ tối"]');

  await user.click(themeToggle);
  expect(document.documentElement.classList.contains('dark')).toBe(true);
  expect(localStorage.getItem('theme')).toBe('dark');

  for (const route of ['/admin/venues', '/admin/schedule', '/admin/venues']) {
    await user.click(container.querySelector('aside nav a[href="' + route + '"]'));
    expect(screen.getByTestId('current-page').textContent).toBe(route);
    expect(document.documentElement.classList.contains('dark')).toBe(true);
  }

  await user.click(container.querySelector('button[aria-label="Chuyển sang chế độ sáng"]'));
  expect(document.documentElement.classList.contains('dark')).toBe(false);
  expect(localStorage.getItem('theme')).toBe('light');
});
