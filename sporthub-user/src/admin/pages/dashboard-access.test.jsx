import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import DashboardPage from './dashboard';
import { getDashboard } from '@/services/dashboardService';

vi.mock('@/hooks/use-current-user-profile', () => ({ default: () => null }));
vi.mock('@/admin/components/venue-dashboard-map', () => ({
  VenueDashboardMap: () => <p>Bản đồ cơ sở</p>,
}));
vi.mock('@/services/use-venue-directory', () => ({
  useVenueDirectory: () => ({ data: [] }),
}));
vi.mock('@/services/dashboardService', async (importOriginal) => ({
  ...(await importOriginal()),
  getDashboard: vi.fn(),
}));

afterEach(() => {
  cleanup();
  localStorage.clear();
});

it('opens the venue panel when staff can view venues alone', async () => {
  const claims = { sub: 'staff01', userId: 3, roles: ['STAFF'], permissions: ['VIEW_VENUES'] };
  localStorage.setItem('accessToken', 'e30.' + btoa(JSON.stringify(claims)) + '.signature');
  getDashboard.mockResolvedValue({
    canViewBookings: false,
    canViewMatches: false,
    canViewTournaments: false,
  });

  render(
    <MemoryRouter>
      <DashboardPage />
    </MemoryRouter>,
  );

  expect(await screen.findByText('Bản đồ cơ sở')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Cơ sở' }).getAttribute('aria-pressed')).toBe('true');
  for (const name of ['Đặt sân', 'Trực tiếp', 'Tin nhắn', 'Thống kê', 'Giải đấu']) {
    expect(screen.queryByRole('button', { name })).toBeNull();
  }
  expect(screen.queryByRole('link', { name: 'Xem danh sách đội' })).toBeNull();
});
