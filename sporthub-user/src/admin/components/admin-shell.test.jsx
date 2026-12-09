import { expect, it, vi } from 'vitest';
import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Route, Routes, useLocation } from 'react-router-dom';
import { AdminShell } from './admin-shell';
import AccessRoute from '@/components/auth/AccessRoute';

const adminPermissions = [
  'VIEW_VENUES',
  'VIEW_COURTS',
  'MANAGE_BOOKINGS',
  'VIEW_SPORTS',
  'VIEW_TOURNAMENTS',
  'VIEW_MATCHES',
  'VIEW_TEAMS',
  'VIEW_PAYMENTS',
  'MANAGE_VOUCHERS',
  'VIEW_USERS',
  'VIEW_ROLES',
  'VIEW_PERMISSIONS',
  'MODERATE_REVIEWS',
  'VIEW_USER_SPORT_RANKS',
  'MANAGE_RANK_SEASONS',
];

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

function session(roles, permissions) {
  const claims = {
    sub: 'admin',
    userId: 1,
    roles,
    permissions,
    exp: Math.floor(Date.now() / 1000) + 3600,
  };
  localStorage.setItem('accessToken', 'e30.' + btoa(JSON.stringify(claims)) + '.signature');
}

function mount(roles, permissions = []) {
  session(roles, permissions);
  function Page() {
    const { pathname } = useLocation();
    return (
      <AdminShell>
        <main data-testid="current-page">{pathname}</main>
      </AdminShell>
    );
  }
  return render(
    <MemoryRouter initialEntries={['/admin']}>
      <Page />
    </MemoryRouter>,
  );
}

it('keeps branding, account and navigation fixed across dashboard, schedule and venues', async () => {
  const user = userEvent.setup();
  const { container } = mount(['ROLE_ADMIN'], adminPermissions);
  const sidebar = container.querySelector('aside');
  const links = () =>
    [...sidebar.querySelectorAll('nav a')].map((link) => [
      link.getAttribute('href'),
      link.textContent,
    ]);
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
  const { container } = mount(['ROLE_ADMIN'], adminPermissions);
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

it('matches the Owner menu to supported pages and hides voucher management for view-only grants', () => {
  mount(['ROLE_OWNER'], ['VIEW_OWNER_DASHBOARD', 'VIEW_PAYMENTS', 'VIEW_VOUCHERS', 'VIEW_ROLES']);
  const rail = within(screen.getByRole('navigation', { name: 'Điều hướng quản trị' }));
  expect(rail.getByRole('link', { name: 'Đánh giá' })).toBeTruthy();
  expect(rail.getByRole('link', { name: 'Thanh toán' })).toBeTruthy();
  expect(rail.getByRole('link', { name: 'Hợp đồng' })).toBeTruthy();
  expect(rail.queryByRole('link', { name: 'Mã giảm giá' })).toBeNull();
  expect(rail.queryByRole('link', { name: 'Phân quyền' })).toBeNull();
});

it('shows Staff dashboard and booking in both menus while hiding unsupported pages', () => {
  mount(
    ['ROLE_STAFF'],
    ['VIEW_VENUES', 'MANAGE_BOOKINGS', 'VIEW_PAYMENTS', 'VIEW_VOUCHERS', 'MODERATE_REVIEWS'],
  );
  for (const name of ['Điều hướng quản trị', 'Danh mục']) {
    const menu = within(screen.getByRole('navigation', { name }));
    expect(menu.getByRole('link', { name: /^Tổng quan$/i })).toBeTruthy();
    expect(menu.getByRole('link', { name: /^Đặt sân$/i })).toBeTruthy();
    expect(menu.queryByRole('link', { name: /^(Thanh toán|Mã giảm giá|Đánh giá)$/i })).toBeNull();
  }
  const sidebar = within(screen.getByRole('navigation', { name: 'Điều hướng quản trị' }));
  expect(sidebar.getByRole('link', { name: 'Hợp đồng' })).toBeTruthy();
});

it('does not show Rank management without the explicit grant', () => {
  mount(
    ['ROLE_ADMIN'],
    adminPermissions.filter((value) => value !== 'VIEW_USER_SPORT_RANKS'),
  );
  expect(screen.queryByRole('link', { name: 'Quản lý Rank' })).toBeNull();
  expect(screen.getByRole('link', { name: 'Mùa xếp hạng' })).toBeTruthy();
});

it.each([
  ['/admin/contracts', 'ADMIN', [], true],
  ['/admin/contracts', 'OWNER', [], true],
  ['/admin/contracts', 'STAFF', ['VIEW_VENUES', 'MANAGE_BOOKINGS'], true],
  ['/admin/payments', 'STAFF', ['VIEW_PAYMENTS'], false],
  ['/admin/reviews', 'OWNER', ['VIEW_OWNER_DASHBOARD'], true],
  ['/admin/reviews', 'STAFF', ['MODERATE_REVIEWS'], false],
  ['/admin/vouchers', 'OWNER', ['VIEW_VOUCHERS'], false],
  ['/admin/vouchers', 'ADMIN', ['MANAGE_VOUCHERS'], true],
  ['/admin/venues', 'OWNER', ['VIEW_VENUES'], false],
  ['/admin/venues', 'OWNER', ['VIEW_VENUES', 'CREATE_VENUE'], true],
  ['/admin/venues', 'STAFF', ['VIEW_VENUES'], true],
  ['/admin/schedule', 'STAFF', ['VIEW_VENUES'], false],
  ['/admin/bookings', 'STAFF', ['MANAGE_BOOKINGS'], true],
  ['/admin/bookings/operations', 'STAFF', ['MANAGE_BOOKINGS'], false],
  ['/admin/bookings/operations', 'STAFF', ['VIEW_OWNER_BOOKINGS'], true],
])(
  'applies the page policy to direct navigation for %s as %s',
  (page, role, permissions, allowed) => {
    session(['ROLE_' + role], permissions);
    render(
      <MemoryRouter initialEntries={[page]}>
        <Routes>
          <Route
            path={page}
            element={
              <AccessRoute adminPage={page}>
                <h1>Trang quản trị</h1>
              </AccessRoute>
            }
          />
          <Route path="/" element={<h1>Trang chủ</h1>} />
        </Routes>
      </MemoryRouter>,
    );
    expect(
      screen.getByRole('heading', { name: allowed ? 'Trang quản trị' : 'Trang chủ' }),
    ).toBeTruthy();
  },
);
