import { chooseDropdownOption, findDropdownOption } from '@/test/choose-dropdown-option';
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(() => true),
  getAuthClaims: () => ({ userId: '1', isAuthenticated: true }),
}));
import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { hasPermission } from '@/services/authz';
import MatchesPage, { StaffMatchControl } from './matches';
import {
  getStaffMatches,
  getMatchTournaments,
  startMatch,
  recordMatchResult,
} from '@/services/matchService';
vi.mock('@/services/matchService', () => ({
  getStaffMatches: vi.fn(),
  getMatchTournaments: vi.fn(),
  startMatch: vi.fn(),
  recordMatchResult: vi.fn(),
}));
vi.mock('@/admin/components/TournamentResultV2Panel', () => ({
  default: ({ tournamentId, initialMatchId, matchMetadata, onBusyChange }) => (
    <div>
      <p>
        V2 giải {tournamentId} trận {initialMatchId} · {matchMetadata.team1Name}
      </p>
      <button onClick={() => onBusyChange(true)}>Giả lập đang xử lý</button>
    </div>
  ),
}));
const match = {
  id: 10,
  tournamentId: 7,
  tournamentName: 'Giải giao lưu',
  status: 'SCHEDULED',
  team1TournamentTeamId: 1,
  team2TournamentTeamId: 2,
  team1Name: 'A',
  team2Name: 'B',
};
const mount = (url = '/admin/matches') =>
  render(
    <MemoryRouter initialEntries={[url]}>
      <MatchesPage />
    </MemoryRouter>,
  );
beforeEach(() => {
  vi.resetAllMocks();
  hasPermission.mockReturnValue(true);
  getStaffMatches.mockResolvedValue({ data: { content: [match], last: false } });
  getMatchTournaments.mockResolvedValue({ data: [{ id: 7, name: 'Giải giao lưu' }] });
});
it('opens the guarded V2 operator for the exact match without legacy commands', async () => {
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Điều hành trận đấu' }));
  await screen.findByText('V2 giải 7 trận 10 · A');
  expect(startMatch).not.toHaveBeenCalled();
  expect(recordMatchResult).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Giả lập đang xử lý' }));
  expect(screen.getByRole('button', { name: 'Đóng điều hành trận đấu' }).disabled).toBe(true);
});
it('initializes the server tournament filter from the tournament page link', async () => {
  mount('/admin/matches?tournamentId=7');
  await waitFor(() => expect(getStaffMatches).toHaveBeenLastCalledWith(0, '7', {}));
  await findDropdownOption(screen.getByLabelText('Giải đấu'), 'Giải giao lưu');
  expect(screen.getByLabelText('Giải đấu').dataset.value).toBe('7');
});
it('scoreboard does not directly submit start or result commands', () => {
  const operate = vi.fn();
  render(<StaffMatchControl match={match} onOperate={operate} />);
  fireEvent.click(screen.getByRole('button', { name: 'Điều hành trận đấu' }));
  expect(operate).toHaveBeenCalledWith(match);
  expect(startMatch).not.toHaveBeenCalled();
  expect(recordMatchResult).not.toHaveBeenCalled();
});
it('filters server pages and clears the route tournament and all filters', async () => {
  mount();
  await findDropdownOption(screen.getByLabelText('Giải đấu'), 'Giải giao lưu');
  fireEvent.click(screen.getByLabelText('Giải đấu'));
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() => expect(getStaffMatches).toHaveBeenLastCalledWith(1, undefined, {}));
  await chooseDropdownOption(screen.getByLabelText('Giải đấu'), '7');
  await chooseDropdownOption(screen.getByLabelText('Trạng thái'), 'IN_PROGRESS');
  fireEvent.change(screen.getByLabelText('Ngày thi đấu'), { target: { value: '2099-12-02' } });
  await waitFor(() =>
    expect(getStaffMatches).toHaveBeenLastCalledWith(0, '7', {
      status: 'IN_PROGRESS',
      day: '2099-12-02',
    }),
  );
  fireEvent.change(screen.getByPlaceholderText('Tìm tên đội thi đấu…'), {
    target: { value: 'Đội A' },
  });
  await waitFor(() =>
    expect(getStaffMatches).toHaveBeenLastCalledWith(0, '7', {
      status: 'IN_PROGRESS',
      day: '2099-12-02',
      keyword: 'Đội A',
    }),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Xóa bộ lọc' }));
  await waitFor(() => expect(getStaffMatches).toHaveBeenLastCalledWith(0, undefined, {}));
});

it('marks only scheduled matches whose start time has passed as late', () => {
  const old = { ...match, scheduledStartAt: '2020-01-01T10:00:00' };
  const { rerender } = render(<StaffMatchControl match={old} onOperate={vi.fn()} />);
  expect(screen.getByText('Trễ lịch')).toBeTruthy();
  rerender(<StaffMatchControl match={{ ...old, status: 'IN_PROGRESS' }} onOperate={vi.fn()} />);
  expect(screen.queryByText('Trễ lịch')).toBeNull();
  rerender(
    <StaffMatchControl
      match={{ ...old, scheduledStartAt: '2099-01-01T10:00:00' }}
      onOperate={vi.fn()}
    />,
  );
  expect(screen.queryByText('Trễ lịch')).toBeNull();
});

it('view-only operators see match information without mounting mutation controls', async () => {
  hasPermission.mockImplementation((permissions) => permissions.includes('VIEW_MATCHES'));
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Xem trận đấu' }));
  expect(screen.getByRole('region', { name: 'Thông tin trận đấu' })).toBeTruthy();
  expect(screen.queryByText('V2 giải 7 trận 10 · A')).toBeNull();
  expect(startMatch).not.toHaveBeenCalled();
  expect(recordMatchResult).not.toHaveBeenCalled();
});
it('missing read permission issues no match or tournament request', async () => {
  hasPermission.mockReturnValue(false);
  mount();
  await screen.findByRole('alert');
  expect(getStaffMatches).not.toHaveBeenCalled();
  expect(getMatchTournaments).not.toHaveBeenCalled();
});
