vi.mock('@/services/authz', () => ({
  hasPermission: () => true,
  getAuthClaims: vi.fn(() => ({ userId: 1, permissions: ['MANAGE_TOURNAMENTS'] })),
}));
vi.mock('@/services/tournamentRegistrationService', () => ({
  registrationCapabilities: async () => ({
    submitAvailable: false,
    approveAvailable: false,
    inventoryAvailable: false,
  }),
  registrationInventory: vi.fn(),
  approveRegistration: vi.fn(),
  registrationError: () => 'Đăng ký chưa khả dụng',
  registrationUnknown: () => false,
}));
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import Cards from './TournamentManagementCards';
import Detail from './TournamentManagementDetail';
import { getAuthClaims } from '@/services/authz';
const row = {
  id: 7,
  name: 'Actual Tournament',
  sportName: 'Football',
  status: 'UPCOMING',
  registrationStart: '2027-01-01',
  registrationEnd: '2027-01-02',
  startDate: '2027-01-03',
  endDate: '2027-01-05',
  maxTeams: 8,
  approvedTeams: 3,
  registeredTeams: 5,
  matches: 0,
  matchDurationMinutes: 37,
  breakDurationMinutes: 5,
  ranked: false,
  editable: true,
  version: 1,
  location: {
    venueId: 41,
    venueName: 'Actual Venue',
    defaultCourtId: null,
    defaultCourtName: null,
  },
};
afterEach(() => {
  cleanup();
  getAuthClaims.mockReset().mockReturnValue({ userId: 1, permissions: ['MANAGE_TOURNAMENTS'] });
});

it('skips registration in keyboard navigation for a tournament viewer', () => {
  getAuthClaims.mockReturnValue({ userId: 1, permissions: ['VIEW_TOURNAMENTS'] });
  render(<Detail row={row} statusNames={{ UPCOMING: 'Sắp diễn ra' }} />);
  expect(screen.queryByRole('tab', { name: 'Đăng ký & duyệt đội' })).toBeNull();
  fireEvent.keyDown(screen.getByRole('tab', { name: 'Tổng quan' }), { key: 'ArrowRight' });
  expect(
    screen.getByRole('tab', { name: 'Thể thức & lịch đấu' }).getAttribute('aria-selected'),
  ).toBe('true');
});
it('cards span responsive columns, show actual counts/location and compact accessible actions', () => {
  const onOpen = vi.fn();
  const { container } = render(
    <Cards rows={[row]} statusNames={{ UPCOMING: 'Sắp diễn ra' }} onOpen={onOpen} />,
  );
  const grid = screen.getByRole('region', { name: 'Danh sách giải đấu' });
  expect(grid.className).toContain('xl:grid-cols-3');
  expect(grid.className).toContain('md:grid-cols-2');
  expect(grid.className).toContain('grid-cols-1');
  expect(screen.getByText('Actual Venue')).toBeTruthy();
  expect(screen.getByText('Đội được duyệt')).toBeTruthy();
  for (const [label, kind] of [
    ['Xem', 'view'],
    ['Sửa', 'edit'],
    ['Preview', 'preview'],
    ['Hủy', 'cancel'],
  ]) {
    const b = screen.getByRole('button', { name: label + ' Actual Tournament' });
    expect(b.textContent).not.toContain('Actual Tournament');
    expect(b.getAttribute('title')).toBeTruthy();
    fireEvent.click(b);
    expect(onOpen).toHaveBeenLastCalledWith(kind, row);
  }
  expect(container.querySelector('h2').textContent).toBe('Actual Tournament');
});
it('detail stays in the parent modal and clearly groups real metadata, not roster/availability claims', () => {
  render(<Detail row={row} statusNames={{ UPCOMING: 'Sắp diễn ra' }} />);
  for (const title of ['Lịch trình', 'Địa điểm', 'Sức chứa', 'Cấu hình thi đấu'])
    expect(screen.getByRole('heading', { name: title })).toBeTruthy();
  expect(screen.getByText('Actual Venue')).toBeTruthy();
  expect(screen.getByText('Chưa được cấu hình')).toBeTruthy();
  expect(screen.getByText(/không thay thế việc đặt lịch/)).toBeTruthy();
  expect(screen.getByRole('link', { name: 'Điều hành trận đấu' }).getAttribute('href')).toBe(
    '/admin/matches?tournamentId=7',
  );
});
