import { chooseDropdownOption } from '@/test/choose-dropdown-option';
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(() => true),
  getAuthClaims: () => ({ userId: '1', isAuthenticated: true }),
}));
import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor, fireEvent, within } from '@testing-library/react';
import { MemoryRouter, useLocation, useNavigate } from 'react-router-dom';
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
function HistoryControls() {
  const navigate = useNavigate();
  const location = useLocation();
  return (
    <>
      <output aria-label="URL hiện tại">{location.pathname + location.search}</output>
      <button onClick={() => navigate(-1)}>Browser Back</button>
      <button onClick={() => navigate(1)}>Browser Forward</button>
    </>
  );
}
const mount = (url = '/admin/matches') =>
  render(
    <MemoryRouter initialEntries={[url]}>
      <MatchesPage />
      <HistoryControls />
    </MemoryRouter>,
  );
beforeEach(() => {
  vi.resetAllMocks();
  hasPermission.mockReturnValue(true);
  getStaffMatches.mockResolvedValue({ data: { content: [match], last: false } });
  getMatchTournaments.mockResolvedValue({
    data: [{ id: 7, name: 'Giải giao lưu' }, { id: 8, name: 'Giải cầu lông' }],
  });
});
it('sorts tournament cards by numeric ID and lets users search and clear the results', async () => {
  getMatchTournaments.mockResolvedValue({
    data: [{ id: 7, name: 'Giải giao lưu' }, { id: 12, name: 'Giải cầu lông' }],
  });
  mount();
  const region = screen.getByRole('region', { name: 'Danh sách giải đấu' });
  const links = await within(region).findAllByRole('link');
  expect(links.map((link) => link.getAttribute('href'))).toEqual([
    '/admin/matches?tournamentId=12',
    '/admin/matches?tournamentId=7',
  ]);
  expect(links[0].textContent).toBe('Điều hành trận đấu');
  expect(within(region).queryByRole('combobox')).toBeNull();
  expect(region.querySelector('time')).toBeNull();
  fireEvent.change(screen.getByLabelText('Tìm giải theo tên'), {
    target: { value: 'cau long' },
  });
  expect(screen.queryByRole('link', { name: /Giải giao lưu/ })).toBeNull();
  expect(screen.getByRole('link', { name: 'Điều hành trận đấu — Giải cầu lông' })).toBeTruthy();
  fireEvent.change(screen.getByLabelText('Tìm giải theo tên'), { target: { value: 'không có' } });
  expect(screen.getByText('Không tìm thấy giải phù hợp')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Xóa tìm kiếm' }));
  expect(within(region).getAllByRole('link')).toHaveLength(2);
  expect(screen.queryByRole('region', { name: 'Danh sách trận đấu' })).toBeNull();
  expect(getStaffMatches).not.toHaveBeenCalled();
});

it('uses URL history for opening a tournament, returning to the list, and going back or forward', async () => {
  getStaffMatches.mockResolvedValue({
    data: { content: [match, { ...match, id: 11, tournamentId: 8, team1Name: 'Đội ngoài phạm vi' }], last: true },
  });
  mount();
  fireEvent.click(await screen.findByRole('link', { name: 'Điều hành trận đấu — Giải giao lưu' }));
  expect(screen.getByLabelText('URL hiện tại').textContent).toBe('/admin/matches?tournamentId=7');
  await screen.findByRole('button', { name: 'Điều hành trận đấu' });
  expect(screen.getAllByRole('button', { name: 'Điều hành trận đấu' })).toHaveLength(1);
  expect(screen.queryByText('Đội ngoài phạm vi')).toBeNull();
  expect(getStaffMatches).toHaveBeenCalledExactlyOnceWith(0, '7', {});
  fireEvent.click(screen.getByRole('link', { name: 'Quay lại danh sách giải' }));
  await screen.findByRole('link', { name: 'Điều hành trận đấu — Giải cầu lông' });
  expect(screen.getByLabelText('URL hiện tại').textContent).toBe('/admin/matches');
  expect(getStaffMatches).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Browser Back' }));
  await screen.findByRole('button', { name: 'Điều hành trận đấu' });
  expect(screen.getByLabelText('URL hiện tại').textContent).toBe('/admin/matches?tournamentId=7');
  fireEvent.click(screen.getByRole('button', { name: 'Browser Forward' }));
  await screen.findByRole('link', { name: 'Điều hành trận đấu — Giải cầu lông' });
  expect(screen.getByLabelText('URL hiện tại').textContent).toBe('/admin/matches');
  expect(getStaffMatches).toHaveBeenCalledTimes(2);
});

it('shows a catalogue API error, retries, and shows an empty result', async () => {
  getMatchTournaments.mockRejectedValueOnce(new Error('offline')).mockResolvedValue({ data: [] });
  mount();
  expect(screen.getByText('Đang tải danh sách giải đấu…')).toBeTruthy();
  expect(await screen.findByRole('alert')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
  expect(await screen.findByText('Chưa có giải đấu')).toBeTruthy();
  expect(getStaffMatches).not.toHaveBeenCalled();
});

it('opens the guarded V2 operator for the exact match without legacy commands', async () => {
  getStaffMatches.mockResolvedValue({
    data: { content: [{ ...match, status: 'CREATED' }], last: true },
  });
  mount('/admin/matches?tournamentId=7');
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
  expect(await screen.findByRole('heading', { name: 'Giải giao lưu' })).toBeTruthy();
});
it('keeps unknown API errors and match statuses out of the match list display', async () => {
  getStaffMatches
    .mockRejectedValueOnce({ response: { status: 500, data: { message: 'Unexpected server error' } } })
    .mockResolvedValueOnce({ data: {
      content: [{ ...match, status: 'UNRECOGNIZED_STATUS', roundName: 'Round 2' }],
      last: true,
    } });
  mount('/admin/matches?tournamentId=7');
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toBe('Không thể tải trận đấu. Hãy thử lại.');
  fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
  expect(await screen.findByText('Chưa xác định trạng thái trận')).toBeTruthy();
  expect(screen.getByText('Vòng 2')).toBeTruthy();
  expect(screen.queryByText(/Unexpected server error|UNRECOGNIZED_STATUS/)).toBeNull();
});
it('opens the existing completed match results in the selected tournament', async () => {
  getStaffMatches.mockResolvedValue({
    data: { content: [{ ...match, status: 'COMPLETED', team1Score: 2, team2Score: 1 }], last: true },
  });
  mount('/admin/matches?tournamentId=7');
  fireEvent.click(await screen.findByRole('button', { name: 'Xem trận đấu' }));
  expect(await screen.findByText('V2 giải 7 trận 10 · A')).toBeTruthy();
  expect(recordMatchResult).not.toHaveBeenCalled();
});
it('scoreboard does not directly submit start or result commands', () => {
  const operate = vi.fn();
  render(<StaffMatchControl match={match} onOperate={operate} />);
  fireEvent.click(screen.getByRole('button', { name: 'Điều hành trận đấu' }));
  expect(operate).toHaveBeenCalledWith(match);
  expect(startMatch).not.toHaveBeenCalled();
  expect(recordMatchResult).not.toHaveBeenCalled();
});
it('filters server pages and clears filters within the selected tournament', async () => {
  mount('/admin/matches?tournamentId=7');
  await screen.findByRole('button', { name: 'Điều hành trận đấu' });
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() => expect(getStaffMatches).toHaveBeenLastCalledWith(1, '7', {}));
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
  await waitFor(() => expect(getStaffMatches).toHaveBeenLastCalledWith(0, '7', {}));
  expect(screen.getByLabelText('URL hiện tại').textContent).toBe('/admin/matches?tournamentId=7');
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
  fireEvent.click(await screen.findByRole('link', { name: 'Xem trận đấu — Giải giao lưu' }));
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
