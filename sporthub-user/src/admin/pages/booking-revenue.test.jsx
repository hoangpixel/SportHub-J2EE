// @vitest-environment jsdom
import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, within, fireEvent, waitFor, cleanup } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
const api = vi.hoisted(() => ({
  profile: vi.fn(),
  live: vi.fn(),
  liveTop: vi.fn(),
  liveCourts: vi.fn(),
}));
vi.mock('@/services/bookingRevenueService', () => ({
  dashboardApi: api,
  dashboardAccess: (p) => p.scope,
}));
vi.mock('@/services/adminPaymentService', () => ({
  paymentSessionToken: () => 'local-test',
  subscribePaymentSession: () => () => {},
  paymentError: (e) => e.message,
}));
import Dashboard from './booking-revenue';
beforeEach(() => {
  vi.clearAllMocks();
  api.profile.mockResolvedValue({ scope: 'owner' });
  api.live.mockResolvedValue({
    bookingCount: 2,
    completedBookingCount: 1,
    reviewCount: 0,
    averageRating: null,
    revenue: 170000,
    grossRevenue: 200000,
    refundedAmount: 30000,
    monthlyRevenue: [],
  });
  api.liveTop.mockResolvedValue([]);
  api.liveCourts.mockResolvedValue([
    {
      courtId: 1,
      courtName: 'Court A',
      venueId: 9,
      venueName: 'Venue A',
      paidBookingCount: 2,
      grossRevenue: 200000,
      refundedAmount: 30000,
      revenue: 170000,
    },
  ]);
});
afterEach(cleanup);
const show = () =>
  render(
    <MemoryRouter>
      <Dashboard />
    </MemoryRouter>,
  );
it('shows actual court gross/refund/net amounts and passes date/venue filters to the scoped API', async () => {
  show();
  const table = await screen.findByRole('table');
  expect(within(table).getByText('Court A · Venue A')).toBeTruthy();
  expect(within(table).getByText('200.000đ')).toBeTruthy();
  expect(within(table).getByText('30.000đ')).toBeTruthy();
  expect(within(table).getByText('170.000đ')).toBeTruthy();
  fireEvent.change(screen.getByLabelText('Từ ngày'), { target: { value: '2030-01-01' } });
  fireEvent.change(screen.getByLabelText('Mã cơ sở'), { target: { value: '9' } });
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng bộ lọc' }));
  await waitFor(() =>
    expect(api.liveCourts).toHaveBeenLastCalledWith('owner', 'local-test', {
      from: '2030-01-01',
      venueId: '9',
    }),
  );
});
it('shows unallocated legacy money without inventing a court', async () => {
  api.liveCourts.mockResolvedValue([
    {
      courtId: null,
      courtName: null,
      venueId: 9,
      venueName: 'Venue A',
      paidBookingCount: 1,
      grossRevenue: 100000,
      refundedAmount: 0,
      revenue: 100000,
    },
  ]);
  show();
  expect(await screen.findByText('Chưa phân bổ · Venue A')).toBeTruthy();
});
it('does not fetch revenue when the profile has no dashboard grant', async () => {
  api.profile.mockResolvedValue({ scope: null });
  show();
  await screen.findByRole('alert');
  expect(api.liveCourts).not.toHaveBeenCalled();
  expect(api.live).not.toHaveBeenCalled();
});
