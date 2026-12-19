import { findDropdownOption, chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import Panel from './TournamentResultV2Panel';
import * as api from '@/services/tournamentResultV2Service';
import * as auth from '@/services/authz';
import { getTournament } from '@/services/tournamentManagementService';
import { getTournamentVenues, getTournamentCourts } from '@/services/tournamentLocationService';
import * as lifecycle from '@/services/tournamentMatchLifecycleService';
vi.mock('@/services/tournamentManagementService', () => ({
  getTournament: vi
    .fn()
    .mockResolvedValue({ sportId: 6, matchDurationMinutes: 15, location: { venueId: 7 } }),
}));
vi.mock('@/services/tournamentLocationService', () => ({
  getTournamentVenues: vi.fn().mockResolvedValue([{ id: 7, name: 'Venue' }]),
  getTournamentCourts: vi.fn().mockResolvedValue([{ id: 8, name: 'Court' }]),
}));
vi.mock('@/services/tournamentMatchLifecycleService', async (original) => ({
  ...(await original()),
  capabilities: vi.fn().mockResolvedValue({ available: true }),
  submit: vi.fn(),
}));

vi.mock('@/services/tournamentResultV2Service', async (original) => ({
  ...(await original()),
  fixtures: vi.fn(),
  readMatch: vi.fn(),
  frozenPlayers: vi.fn(),
  frozenPlayerDetails: vi.fn(),
  attest: vi.fn(),
  record: vi.fn(),
  readCompetition: vi.fn(),
}));
vi.mock('@/services/authz', () => ({ getAuthClaims: vi.fn(), hasPermission: vi.fn() }));

const A = '00000000-0000-4000-8000-000000000099',
  R = '00000000-0000-4000-8000-000000000098',
  S = '00000000-0000-4000-8000-000000000097';
const key = 'sporthub.result.v2.99.4.9';
const base = () => ({
  tournamentId: '4',
  matchId: '9',
  version: '3',
  status: 'IN_PROGRESS',
  stage: 'GROUP',
  homeEntryId: '901',
  awayEntryId: '902',
  lastCommandId: S,
  attestationCommandId: null,
});
const attested = () => ({ ...base(), attestationCommandId: A });
const complete = () => ({ ...attested(), version: '4', status: 'COMPLETED', lastCommandId: R });
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  auth.getAuthClaims.mockReturnValue({ isAuthenticated: true, userId: '99' });
  auth.hasPermission.mockReturnValue(true);
  api.fixtures.mockResolvedValue({
    number: 0,
    size: 20,
    totalElements: 1,
    totalPages: 1,
    content: [
      {
        id: '9',
        tournamentId: '4',
        team1TournamentTeamId: '901',
        team2TournamentTeamId: '902',
        team1Name: 'Home FC',
        team2Name: 'Away FC',
        roundName: 'Round 1',
        status: 'IN_PROGRESS',
      },
    ],
  });
  api.readMatch.mockResolvedValue(base());
  api.frozenPlayers.mockImplementation((id) =>
    Promise.resolve(id === '901' ? ['7', '10'] : ['8', '11']),
  );
  api.frozenPlayerDetails.mockImplementation(async (id) =>
    (await api.frozenPlayers(id)).map((userId) => ({
      userId,
      fullName:
        {
          '7': 'Nguyễn Minh An',
          '8': 'Trần Quốc Bảo',
          '10': 'Lê Văn Cường',
          '11': 'Phạm Hoàng Dũng',
        }[userId] || 'Cầu thủ hợp lệ',
    })),
  );
  api.readCompetition.mockRejectedValue({ response: { status: 503 } });
  vi.spyOn(crypto, 'randomUUID').mockReturnValueOnce(A).mockReturnValue(R);
});
afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.restoreAllMocks();
});
beforeEach(() => {
  getTournament.mockResolvedValue({
    sportId: 6,
    matchDurationMinutes: 15,
    location: { venueId: 7 },
  });
  getTournamentVenues.mockResolvedValue([{ id: 7, name: 'Venue' }]);
  getTournamentCourts.mockResolvedValue([{ id: 8, name: 'Court' }]);
  lifecycle.capabilities.mockResolvedValue({ available: true });
});
it('CREATED uses verified initial read and shows scheduling rather than a result conflict', async () => {
  api.readMatch.mockResolvedValue({
    ...base(),
    status: 'CREATED',
    version: '1',
    lastCommandId: null,
  });
  render(<Panel tournamentId="4" />);
  await findDropdownOption(screen.getByLabelText('Trận đấu đã lưu'), /Home FC/);
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }), '9');
  await screen.findByRole('button', { name: 'Xác nhận xếp lịch' });
  expect(screen.getByText(/Cần chọn sân và xếp lịch/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Lưu kết quả trận đấu' })).toBeNull();
  expect(api.frozenPlayers).not.toHaveBeenCalled();
  expect(api.attest).not.toHaveBeenCalled();
  expect(lifecycle.submit).not.toHaveBeenCalled();
});
it('committed score and winner are rendered only after an authoritative competition GET', async () => {
  api.readMatch.mockResolvedValue(complete());
  render(<Panel tournamentId="4" />);
  await findDropdownOption(screen.getByLabelText('Trận đấu đã lưu'), /Home FC/);
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }), '9');
  await screen.findByText('Trận đấu đã kết thúc');
  api.readCompetition.mockResolvedValue({
    groups: [{ number: 1, name: 'Group A', rows: [] }],
    matches: [
      { matchId: '9', matchStatus: 'COMPLETED', homeScore: 11, awayScore: 7, winnerEntryId: '901' },
    ],
  });
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại bảng xếp hạng' }));
  await screen.findByText(/Đã kết thúc · 11 – 7/);
  expect(screen.getByRole('heading', { name: 'Bảng A' })).toBeTruthy();
  expect(screen.queryByText(/COMPLETED/)).toBeNull();
  expect(api.readCompetition).toHaveBeenCalledWith('4', '9');
  expect(api.record).not.toHaveBeenCalled();
});
async function open() {
  render(<Panel tournamentId="4" />);
  await findDropdownOption(screen.getByLabelText('Trận đấu đã lưu'), /Home FC/);
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }), '9');
  await screen.findByLabelText('Nguyễn Minh An');
}
function fair() {
  fireEvent.change(screen.getByLabelText('Tinh thần thể thao đội 1'), { target: { value: '0' } });
  fireEvent.change(screen.getByLabelText('Tinh thần thể thao đội 2'), { target: { value: '-2' } });
  if (!screen.getByLabelText(/Tôi xác nhận cả hai tổng/).checked)
    fireEvent.click(screen.getByLabelText(/Tôi xác nhận cả hai tổng/));
}
function score(home = '2', away = '1') {
  fireEvent.click(screen.getByLabelText('Nguyễn Minh An'));
  fireEvent.click(screen.getByLabelText('Trần Quốc Bảo'));
  fireEvent.change(screen.getByLabelText('Điểm đội 1'), { target: { value: home } });
  fireEvent.change(screen.getByLabelText('Điểm đội 2'), { target: { value: away } });
}
it.each(['CREATED', 'IN_PROGRESS', 'COMPLETED'])(
  'opens and closes help without a write or losing inputs in %s',
  async (status) => {
    api.readMatch.mockResolvedValue(status === 'COMPLETED' ? complete() : { ...base(), status });
    render(<Panel tournamentId="4" initialMatchId="9" />);
    if (status === 'IN_PROGRESS') {
      await screen.findByLabelText('Nguyễn Minh An');
      score();
      fair();
    } else if (status === 'COMPLETED') {
      await screen.findByText('Trận đấu đã kết thúc');
    } else {
      await screen.findByText(/Cần chọn sân và xếp lịch/);
    }
    const button = screen.getByRole('button', { name: 'Giải thích Elo và Fair Play' });
    expect(button.type).toBe('button');
    fireEvent.click(button);
    expect(button.getAttribute('aria-expanded')).toBe('true');
    expect(screen.getByRole('region', { name: 'Cách tính Elo và Fair Play' })).toBeTruthy();
    expect(screen.getByText('+24')).toBeTruthy();
    expect(screen.getByText('−8')).toBeTruthy();
    fireEvent.click(screen.getByRole('button', { name: 'Đóng giải thích' }));
    expect(button.getAttribute('aria-expanded')).toBe('false');
    expect(document.activeElement).toBe(button);
    expect(screen.queryByRole('region', { name: 'Cách tính Elo và Fair Play' })).toBeNull();
    if (status === 'IN_PROGRESS') {
      expect(screen.getByLabelText('Nguyễn Minh An').checked).toBe(true);
      expect(screen.getByLabelText('Trần Quốc Bảo').checked).toBe(true);
      expect(screen.getByLabelText('Điểm đội 1').value).toBe('2');
      expect(screen.getByLabelText('Điểm đội 2').value).toBe('1');
      expect(screen.getByLabelText('Tinh thần thể thao đội 2').value).toBe('-2');
    }
    expect(api.attest).not.toHaveBeenCalled();
    expect(api.record).not.toHaveBeenCalled();
    expect(lifecycle.submit).not.toHaveBeenCalled();
  },
);
it('explains a rejected sportsmanship confirmation in Vietnamese', async () => {
  const code = 'EXPLICIT_FINAL_TOTALS_REQUIRED';
  api.attest.mockRejectedValue({ response: { status: 400, data: { message: code } } });
  await open();
  fair();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('Điểm phải là số nguyên từ 0 trở xuống.');
  expect(alert.textContent).not.toContain(code);
  expect(api.record).not.toHaveBeenCalled();
});
it('attestation first then separate actual-player RESULT, version/IDs and fresh persisted completion', async () => {
  await open();
  score();
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  fair();
  api.attest.mockResolvedValue({ commandId: A });
  api.readMatch.mockResolvedValue(attested());
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByText(/Đã lưu xác nhận tinh thần thể thao/);
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(false),
  );
  expect(api.attest).toHaveBeenCalledWith('4', '9', {
    commandId: A,
    expectedVersion: '3',
    homeFairPlay: 0,
    awayFairPlay: -2,
  });
  expect(api.record).not.toHaveBeenCalled();
  api.record.mockResolvedValue({ commandId: R });
  api.readMatch.mockResolvedValue(complete());
  fireEvent.click(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }));
  await screen.findByText(/Đã xác minh trận đã hoàn tất/);
  expect(api.record.mock.calls[0][2]).toEqual({
    commandId: R,
    expectedVersion: '3',
    homeScore: 2,
    awayScore: 1,
    team1Players: ['7'],
    team2Players: ['8'],
  });
  expect(api.attest).toHaveBeenCalledTimes(1);
  expect(api.record).toHaveBeenCalledTimes(1);
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(screen.queryByText('2 : 1')).toBeNull();
});
it('fair-play requires explicit zero and both confirmation, never defaults', async () => {
  await open();
  expect(screen.getByLabelText('Tinh thần thể thao đội 1').value).toBe('');
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }).disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Tinh thần thể thao đội 1'), { target: { value: '0' } });
  fireEvent.click(screen.getByLabelText(/Tôi xác nhận cả hai tổng/));
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }).disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Tinh thần thể thao đội 2'), { target: { value: '0' } });
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }).disabled).toBe(false);
});
it('GROUP draw permitted but actual roster selection required', async () => {
  api.readMatch.mockResolvedValue(attested());
  await open();
  fireEvent.change(screen.getByLabelText('Điểm đội 1'), { target: { value: '1' } });
  fireEvent.change(screen.getByLabelText('Điểm đội 2'), { target: { value: '1' } });
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  fireEvent.click(screen.getByLabelText('Nguyễn Minh An'));
  fireEvent.click(screen.getByLabelText('Trần Quốc Bảo'));
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(false);
});
it('knockout ties stay disabled', async () => {
  api.readMatch.mockResolvedValue({ ...attested(), stage: 'KNOCKOUT' });
  await open();
  score('1', '1');
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Điểm đội 2'), { target: { value: '0' } });
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(false);
});
it('503 Match read is unavailable and cannot enable controls', async () => {
  api.readMatch.mockRejectedValue({ response: { status: 503 } });
  render(<Panel tournamentId="4" />);
  await findDropdownOption(screen.getByLabelText('Trận đấu đã lưu'), /Home FC/);
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }), '9');
  await screen.findByText(/hiện chưa khả dụng/);
  expect(screen.queryByRole('button', { name: 'Xác nhận tinh thần thể thao' })).toBeNull();
  expect(api.attest).not.toHaveBeenCalled();
  expect(api.record).not.toHaveBeenCalled();
});
it('permission claim required and roles alone never enable UI or GET', () => {
  auth.hasPermission.mockReturnValue(false);
  render(<Panel tournamentId="4" />);
  expect(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }).disabled).toBe(true);
  expect(api.fixtures).not.toHaveBeenCalled();
  expect(api.readMatch).not.toHaveBeenCalled();
});
it('unknown attestation locks double-submit and remount, unchanged GET cannot unlock', async () => {
  await open();
  fair();
  api.attest.mockRejectedValue(Error('timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByRole('alert');
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  expect(api.attest).toHaveBeenCalledTimes(1);
  expect(JSON.parse(sessionStorage.getItem(key)).commandId).toBe(A);
  cleanup();
  await open();
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }).disabled).toBe(true);
  expect(api.attest).toHaveBeenCalledTimes(1);
});
it('fresh GET with original attestation ref reconciles unknown without replay', async () => {
  await open();
  fair();
  api.attest.mockRejectedValue(Error('timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByRole('alert');
  api.readMatch.mockResolvedValue(attested());
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByText(/Đã lưu xác nhận tinh thần thể thao/);
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(api.record).not.toHaveBeenCalled();
  expect(api.attest).toHaveBeenCalledTimes(1);
});
it.each([
  [400, 'EXPLICIT_SCORES_REQUIRED', 'Nhập tỷ số cho cả hai đội, kể cả khi tỷ số là 0.'],
  [409, 'MATCH_NOT_RECORDABLE', 'Trận không ở trạng thái cho phép ghi kết quả. Hãy tải lại trận để kiểm tra.'],
  [403, 'PERSISTED_MATCH_PERMISSION_REQUIRED', 'Bạn không có quyền ghi kết quả cho trận này.'],
  [409, 'UNKNOWN_RESULT_CONFLICT', 'Máy chủ từ chối lưu tỷ số. Hãy tải lại trận để kiểm tra.'],
])('shows a Vietnamese score rejection for HTTP %i %s', async (status, code, copy) => {
  api.readMatch.mockResolvedValue(attested());
  api.record.mockRejectedValue({ response: { status, data: { message: code } } });
  await open();
  score();
  crypto.randomUUID.mockReset().mockReturnValue(R);
  fireEvent.click(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }));
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain(copy);
  expect(alert.textContent).not.toContain(code);
  expect(screen.queryByRole('region', { name: 'Kết quả đã lưu' })).toBeNull();
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(api.record).toHaveBeenCalledTimes(1);
});

it('unknown result keeps locked until original completed command GET, never replays', async () => {
  api.readMatch.mockResolvedValue(attested());
  await open();
  score();
  crypto.randomUUID.mockReset().mockReturnValue(R);
  api.record.mockRejectedValue({ response: { status: 500, data: { message: 'Unexpected storage failure' } } });
  fireEvent.click(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }));
  const alert = await screen.findByRole('alert');
  expect(alert.textContent).toContain('Chưa xác định được tỷ số đã được lưu hay chưa.');
  expect(alert.textContent).not.toContain('Unexpected storage failure');
  api.readMatch.mockResolvedValue(attested());
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByLabelText('Nguyễn Minh An');
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  api.readMatch.mockResolvedValue(complete());
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByText(/Đã xác minh trận đã hoàn tất/);
  expect(api.record).toHaveBeenCalledTimes(1);
});
it('409 invalidates cached view and forces new GET/version', async () => {
  await open();
  fair();
  api.attest.mockRejectedValue({ response: { status: 409 } });
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByRole('alert');
  expect(screen.queryByLabelText('Tinh thần thể thao đội 1')).toBeNull();
  expect(sessionStorage.getItem(key)).toBeNull();
  api.readMatch.mockResolvedValue({ ...base(), version: '4' });
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByLabelText('Tinh thần thể thao đội 1');
  fair();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await waitFor(() =>
    expect(api.attest).toHaveBeenLastCalledWith(
      '4',
      '9',
      expect.objectContaining({ expectedVersion: '4' }),
    ),
  );
});
it('unavailable frozen roster blocks writes and never substitutes membership', async () => {
  api.frozenPlayers.mockRejectedValue({ response: { status: 409 } });
  render(<Panel tournamentId="4" />);
  await findDropdownOption(screen.getByLabelText('Trận đấu đã lưu'), /Home FC/);
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Trận đấu đã lưu' }), '9');
  await screen.findByRole('alert');
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }).disabled).toBe(true);
  expect(api.attest).not.toHaveBeenCalled();
});
it('full standings are read only through genuine API, failure has no fake table', async () => {
  await open();
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại bảng xếp hạng' }));
  await screen.findByRole('alert');
  expect(api.readCompetition).toHaveBeenCalledWith('4', '9');
  expect(screen.queryByRole('table')).toBeNull();
});

it('failed GET cannot acknowledge uncertain write, later unrelated command cannot unlock', async () => {
  await open();
  fair();
  api.attest.mockRejectedValue(Error('timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByRole('alert');
  api.readMatch.mockRejectedValue(Error('GET timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByRole('alert');
  expect(sessionStorage.getItem(key)).not.toBeNull();
  api.readMatch.mockResolvedValue({ ...base(), attestationCommandId: R });
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trận đấu' }));
  await screen.findByLabelText('Nguyễn Minh An');
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  expect(sessionStorage.getItem(key)).not.toBeNull();
  expect(api.attest).toHaveBeenCalledTimes(1);
});
it('late full-read started before mutation cannot restore stale standings', async () => {
  await open();
  let resolve;
  api.readCompetition.mockImplementation(
    () =>
      new Promise((r) => {
        resolve = r;
      }),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại bảng xếp hạng' }));
  fair();
  api.attest.mockRejectedValue(Error('timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' }));
  await screen.findByRole('alert');
  resolve({ groups: [{ number: 1, name: 'STALE GROUP', rows: [] }] });
  await waitFor(() => expect(api.attest).toHaveBeenCalledTimes(1));
  expect(screen.queryByText('STALE GROUP')).toBeNull();
});

it('opens a specific match from the management page without paging or reselecting fixtures', async () => {
  const busy = vi.fn();
  render(
    <Panel
      tournamentId="4"
      initialMatchId={9}
      matchMetadata={{
        id: 9,
        tournamentId: 4,
        team1TournamentTeamId: 901,
        team2TournamentTeamId: 902,
        team1Name: 'Home FC',
        team2Name: 'Away FC',
      }}
      onBusyChange={busy}
    />,
  );
  await screen.findByLabelText('Nguyễn Minh An');
  expect(api.fixtures).not.toHaveBeenCalled();
  expect(api.readMatch).toHaveBeenCalledWith('4', '9');
  expect(screen.queryByLabelText('Trận đấu đã lưu')).toBeNull();
  expect(screen.getByText('Home FC', { selector: '.match-summary-team strong' })).toBeTruthy();
  expect(screen.getByText('Away FC', { selector: '.match-summary-team strong' })).toBeTruthy();
  expect(screen.getByLabelText('Hai đội đối đầu')).toBeTruthy();
  await waitFor(() => expect(busy).toHaveBeenLastCalledWith(false));
});

it('shows saved scores instead of empty player and score forms for completed matches', async () => {
  api.readMatch.mockResolvedValue(complete());
  render(
    <Panel
      tournamentId="4"
      initialMatchId={9}
      matchMetadata={{
        id: 9,
        status: 'COMPLETED',
        team1Score: 11,
        team2Score: 8,
        team1TournamentTeamId: 901,
        team2TournamentTeamId: 902,
        team1Name: 'Home FC',
        team2Name: 'Away FC',
      }}
    />,
  );
  await screen.findByText('Trận đấu đã kết thúc');
  expect(screen.getByText('11 : 8')).toBeTruthy();
  expect(screen.queryByLabelText('Điểm đội 1')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Lưu kết quả trận đấu' })).toBeNull();
  expect(api.frozenPlayers).not.toHaveBeenCalled();
  expect(api.record).not.toHaveBeenCalled();
});

it('explains a rejected initial read without blaming score or player input', async () => {
  api.readMatch.mockRejectedValue({ response: { status: 400 } });
  render(<Panel tournamentId="4" initialMatchId={9} />);
  await screen.findByText(/máy chủ từ chối yêu cầu đọc/);
  expect(screen.queryByLabelText('Điểm đội 1')).toBeNull();
  expect(api.attest).not.toHaveBeenCalled();
  expect(api.record).not.toHaveBeenCalled();
});
it('recovers a concurrent completion during roster loading by read only', async () => {
  api.readMatch.mockResolvedValueOnce(base()).mockResolvedValue(complete());
  api.frozenPlayers.mockRejectedValue({ response: { status: 409 } });
  render(
    <Panel
      tournamentId="4"
      initialMatchId={9}
      matchMetadata={{
        id: 9,
        status: 'COMPLETED',
        team1Score: 2,
        team2Score: 5,
        team1TournamentTeamId: 901,
        team2TournamentTeamId: 902,
        team1Name: 'Home FC',
        team2Name: 'Away FC',
      }}
    />,
  );
  await screen.findByText('Trận đấu đã kết thúc');
  expect(screen.getByText('2 : 5')).toBeTruthy();
  expect(screen.queryByLabelText('Điểm đội 1')).toBeNull();
  expect(api.record).not.toHaveBeenCalled();
  expect(api.attest).not.toHaveBeenCalled();
});
it('standings failure does not discard the selected players or the active result form', async () => {
  await open();
  score();
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại bảng xếp hạng' }));
  await screen.findByText(/Chưa tải được bảng xếp hạng/);
  expect(screen.getByLabelText('Nguyễn Minh An').checked).toBe(true);
  expect(screen.getByLabelText('Điểm đội 1').value).toBe('2');
  expect(screen.getByRole('button', { name: 'Xác nhận tinh thần thể thao' })).toBeTruthy();
  expect(api.record).not.toHaveBeenCalled();
});
it('names the roster request failure and blocks all mutations until a successful read', async () => {
  api.frozenPlayerDetails.mockRejectedValue({ response: { status: 400 } });
  render(<Panel tournamentId="4" initialMatchId={9} />);
  await screen.findByText(/Bạn chưa nhập sai tỷ số/);
  expect(screen.getByRole('button', { name: 'Lưu kết quả trận đấu' }).disabled).toBe(true);
  expect(api.attest).not.toHaveBeenCalled();
  expect(api.record).not.toHaveBeenCalled();
});
