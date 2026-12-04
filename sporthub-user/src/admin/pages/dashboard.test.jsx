import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Page from './dashboard';
import { getDashboard } from '@/services/dashboardService';
import api from '@/config/axiosClient';
vi.mock('@/services/dashboardService', async (original) => ({
  ...(await original()),
  getDashboard: vi.fn(),
}));
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('@/services/authz', () => ({
  getAuthClaims: () => ({
    isAuthenticated: true,
    roles: ['ROLE_ADMIN'],
    permissions: [
      'MANAGE_BOOKINGS',
      'MANAGE_TOURNAMENTS',
      'VIEW_MATCHES',
      'VIEW_VENUES',
      'VIEW_COURTS',
      'VIEW_TEAMS',
    ],
  }),
}));
vi.mock('@/admin/components/admin-shell', () => ({
  useAdminSupportInbox: () => ({ canAccessSupport: true, openSupportCount: 1 }),
}));
vi.mock('@/services/use-venue-directory', () => ({
  useVenueDirectory: () => ({
    data: [{ id: 1, name: 'Nhà thi đấu thật', address: 'Địa chỉ thật', status: 'ACTIVE' }],
    loading: false,
    error: '',
    retry: vi.fn(),
  }),
}));
vi.mock('@/admin/components/venue-dashboard-map', () => ({
  VenueDashboardMap: () => <p>Bản đồ cơ sở từ API</p>,
}));
vi.mock('recharts', () => ({
  ResponsiveContainer: ({ children }) => <div>{children}</div>,
  ComposedChart: () => <p>Biểu đồ kết hợp gốc</p>,
  PieChart: () => <p>Biểu đồ tròn gốc</p>,
  BarChart: () => <p>Biểu đồ thanh gốc</p>,
  Area: () => null,
  Bar: () => null,
  CartesianGrid: () => null,
  Cell: () => null,
  Legend: () => null,
  Line: () => null,
  Pie: () => null,
  Tooltip: () => null,
  XAxis: () => null,
  YAxis: () => null,
}));
let snapshot;
beforeEach(() => {
  vi.resetAllMocks();
  snapshot = {
    today: '2026-12-03',
    from: '2026-11-27',
    to: '2026-12-03',
    generatedAt: '2026-12-03T03:00:00Z',
    scope: 'Toàn hệ thống',
    canViewBookings: true,
    canViewTournaments: true,
    canViewMatches: true,
    venueCount: 4,
    activeVenues: 3,
    courtCount: 12,
    todayBookings: 1,
    periodBookings: 5,
    confirmedValue: 360000,
    averageConfirmedBookingValue: 180000,
    daily: [{ day: '2026-12-03', bookings: 1, confirmedValue: 360000 }],
    bySport: [{ id: 1, name: 'Cầu lông', bookings: 5 }],
    byVenue: [{ id: 1, name: 'Nhà thi đấu thật', bookings: 5, confirmedValue: 360000 }],
    bookings: [
      {
        bookingId: 10,
        bookingCode: 'REAL10',
        day: '2026-12-03',
        courtId: 1,
        courtName: 'Sân thật',
        venueId: 1,
        venueName: 'Nhà thi đấu thật',
        sportName: 'Cầu lông',
        customerName: 'Khách từ API',
        status: 'CONFIRMED',
        slotCount: 4,
        ranges: [{ start: '18:00:00', end: '20:00:00' }],
      },
    ],
    tournaments: [
      {
        id: 9,
        name: 'Giải từ API',
        sportName: 'Cầu lông',
        status: 'ONGOING',
        startDate: '2026-12-01',
        endDate: '2026-12-05',
        approvedTeams: 4,
        maxTeams: 8,
      },
    ],
    matches: [
      {
        id: 1,
        tournamentId: 9,
        tournamentName: 'Giải từ API',
        homeName: 'Đội thực A',
        awayName: 'Đội thực B',
        status: 'IN_PROGRESS',
        courtName: 'Sân thật',
      },
    ],
    teams: [{ id: 1, name: 'Đội thực A', sportName: 'Cầu lông', tournaments: 1 }],
  };
  getDashboard.mockImplementation(async () => snapshot);
  api.get.mockResolvedValue({
    data: {
      totalElements: 1,
      content: [
        {
          id: 8,
          subject: 'Hỏi về lượt đặt thật',
          customer: { fullName: 'Khách hỗ trợ thật' },
          status: 'OPEN',
          lastMessageAt: '2026-12-03T10:00:00',
        },
      ],
    },
  });
});
afterEach(cleanup);
const mount = () =>
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
it('keeps the original dashboard layout and fills its rows from the API', async () => {
  const { container } = mount();
  await screen.findByText(/Khách từ API/);
  for (const cls of [
    'sports-page',
    'league-hero',
    'hero-match-grid',
    'sports-workspace',
    'workspace-tabs',
    'games-panel',
    'game-row',
    'standings-panel',
    'club-grid',
    'gallery-strip',
    'mini-stats',
  ])
    expect(container.querySelector('.' + cls)).toBeTruthy();
  expect(container.querySelector('.rd-page')).toBeNull();
  expect(screen.getByRole('heading', { name: 'Quản lý Sân & Giải đấu' })).toBeTruthy();
  expect(screen.getByText('18:00–20:00')).toBeTruthy();
  expect(screen.getByRole('link', { name: /REAL10/ }).getAttribute('href')).toBe(
    '/admin/bookings?venueId=1&bookingId=10',
  );
  expect(screen.queryByText(/12 SEP/)).toBeNull();
  expect(screen.queryByText('FC Sài Gòn Xanh')).toBeNull();
});
it('keeps the original chart types with actual data and range controls', async () => {
  mount();
  await screen.findByText(/Khách từ API/);
  fireEvent.click(screen.getByRole('button', { name: 'Thống kê' }));
  await screen.findByText('Giá trị đặt sân đã xác nhận');
  expect(screen.getByText(/chưa phải doanh thu đã đối soát/)).toBeTruthy();
  expect(screen.getByText('Biểu đồ kết hợp gốc')).toBeTruthy();
  expect(screen.getByText('Biểu đồ tròn gốc')).toBeTruthy();
  expect(screen.queryByText(/15.4%/)).toBeNull();
  expect(screen.getByText('Chưa có dữ liệu tỷ lệ lấp đầy theo khung giờ.')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: '30 ngày qua' }));
  await waitFor(() => expect(getDashboard).toHaveBeenLastCalledWith('30d', expect.anything()));
});
it('live cards and the live tab show actual teams without fabricated scores', async () => {
  mount();
  await screen.findByText(/Khách từ API/);
  expect(screen.getByText('Đội thực B')).toBeTruthy();
  expect(screen.queryByText('38:13')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Trực tiếp' }));
  expect(screen.getByRole('link', { name: /Đội thực A – Đội thực B/ }).getAttribute('href')).toBe(
    '/admin/matches?tournamentId=9',
  );
  fireEvent.click(screen.getByRole('button', { name: 'Giải đấu' }));
  expect(screen.getByText('Giải đấu đang diễn ra & Mở đăng ký')).toBeTruthy();
  expect(screen.getByText('4/8')).toBeTruthy();
});
it('the original message cards load real scoped conversations', async () => {
  mount();
  await screen.findByText(/Khách từ API/);
  fireEvent.click(screen.getByRole('button', { name: /Tin nhắn/ }));
  await screen.findByText('Hỏi về lượt đặt thật');
  expect(api.get).toHaveBeenCalledWith(
    '/staff/support/conversations',
    expect.objectContaining({ params: { page: 0, size: 6 } }),
  );
  expect(screen.getByText('Khách hỗ trợ thật')).toBeTruthy();
});
it('load failures never populate original cards with sample data', async () => {
  getDashboard.mockRejectedValue(Error('offline'));
  mount();
  await screen.findAllByRole('alert');
  expect(screen.queryByText(/Khách từ API/)).toBeNull();
  expect(screen.queryByText('Đội thực B')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
  await waitFor(() => expect(getDashboard).toHaveBeenCalledTimes(2));
});
it('section permissions still protect real customer and financial data', async () => {
  snapshot = {
    ...snapshot,
    canViewBookings: false,
    canViewTournaments: false,
    canViewMatches: false,
    todayBookings: null,
    confirmedValue: null,
    bookings: [],
    matches: [],
    tournaments: [],
    teams: [],
  };
  mount();
  await waitFor(() =>
    expect(
      screen.getByText('cơ sở thể thao').parentElement.querySelector('strong').textContent,
    ).toBe('4'),
  );
  expect(screen.queryByText(/Khách từ API/)).toBeNull();
  expect(screen.queryByRole('button', { name: 'Đặt sân', exact: true })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Thống kê' })).toBeNull();
  expect(screen.queryByText('360.000')).toBeNull();
});
it('empty API data keeps the original containers and truthful empty states', async () => {
  snapshot = { ...snapshot, todayBookings: 0, bookings: [], teams: [], matches: [] };
  mount();
  await screen.findByText('Không có lượt đặt phù hợp hôm nay.');
  expect(screen.getByText('Chưa có đội được duyệt.')).toBeTruthy();
  expect(screen.getByText('Hiện chưa có trận đang thi đấu.')).toBeTruthy();
});
