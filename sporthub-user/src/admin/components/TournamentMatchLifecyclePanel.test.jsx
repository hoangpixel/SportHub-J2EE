import { chooseDropdownOption, findDropdownOption } from '@/test/choose-dropdown-option';
import { it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import Panel from './TournamentMatchLifecyclePanel';
import * as api from '@/services/tournamentMatchLifecycleService';
import { getTournament } from '@/services/tournamentManagementService';
import { getTournamentVenues, getTournamentCourts } from '@/services/tournamentLocationService';
vi.mock('@/services/tournamentMatchLifecycleService', async (original) => ({
  ...(await original()),
  capabilities: vi.fn(),
  submit: vi.fn(),
  inspectCommand: vi.fn(),
}));
vi.mock('@/services/tournamentManagementService', () => ({ getTournament: vi.fn() }));
vi.mock('@/services/tournamentLocationService', () => ({
  getTournamentVenues: vi.fn(),
  getTournamentCourts: vi.fn(),
}));
const A = '00000000-0000-4000-8000-000000000001',
  B = '00000000-0000-4000-8000-000000000002';
const base = {
  tournamentId: '1',
  matchId: '2',
  status: 'CREATED',
  version: '1',
  lastCommandId: null,
};
const scope = { ...base, identity: 'C'.repeat(64) };
const legacyKey = 'sporthub.match.lifecycle.99.1.2',
  key = legacyKey + '.' + scope.identity;
const changed = vi.fn(),
  failed = vi.fn();
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  api.capabilities.mockResolvedValue({ available: true, context: scope });
  api.submit.mockResolvedValue({});
  getTournament.mockResolvedValue({
    sportId: 6,
    matchDurationMinutes: 1,
    location: { venueId: 7 },
  });
  getTournamentVenues.mockResolvedValue([{ id: 7, name: 'Cơ sở A' }]);
  getTournamentCourts.mockResolvedValue([{ id: 8, name: 'Sân Pickleball' }]);
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(A);
});
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
function show(view = base) {
  return render(
    <Panel view={view} userId="99" canSchedule={true} onChanged={changed} onFailure={failed} />,
  );
}
async function fill() {
  await findDropdownOption(screen.getByLabelText('Sân thi đấu'), 'Sân Pickleball');
  await chooseDropdownOption(screen.getByLabelText('Sân thi đấu'), '8');
  fireEvent.change(screen.getByLabelText('Giờ thi đấu Việt Nam'), {
    target: { value: '2026-12-01T20:00' },
  });
}
it('CREATED explains lifecycle and schedules once using genuine court and UTC conversion', async () => {
  show();
  expect(screen.getByText(/Cần chọn sân và xếp lịch/)).toBeTruthy();
  await fill();
  const button = screen.getByRole('button', { name: 'Xác nhận xếp lịch' });
  fireEvent.click(button);
  fireEvent.click(button);
  await waitFor(() => expect(changed).toHaveBeenCalledTimes(1));
  expect(api.submit).toHaveBeenCalledTimes(1);
  expect(api.submit.mock.calls[0][4]).toEqual({
    commandId: A,
    expectedVersion: '1',
    courtId: '8',
    start: '2026-12-01T13:00:00.000Z',
    end: '2026-12-01T13:01:00.000Z',
  });
  expect(getTournamentCourts).toHaveBeenCalledWith('7', 6);
});
it('SCHEDULED exposes separate START with no client start time', async () => {
  show({ ...base, status: 'SCHEDULED', version: '2' });
  const button = screen.getByRole('button', { name: 'Bắt đầu trận đấu' });
  await waitFor(() => expect(button.disabled).toBe(false));
  fireEvent.click(button);
  await waitFor(() => expect(api.submit).toHaveBeenCalledTimes(1));
  expect(api.submit.mock.calls[0][2]).toBe('start');
  expect(api.submit.mock.calls[0][4]).toEqual({ commandId: A, expectedVersion: '2' });
});
it('unavailable writer never posts', async () => {
  api.capabilities.mockResolvedValue({ available: false });
  show();
  await screen.findByText('Máy chủ hiện chưa hỗ trợ xếp lịch hoặc bắt đầu trận.');
  expect(screen.getByLabelText('Sân thi đấu').disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(true);
  expect(api.submit).not.toHaveBeenCalled();
});
it('scheduling permission is separate from Match permission', async () => {
  render(<Panel view={base} userId="99" canSchedule={false} onChanged={changed} />);
  await screen.findByText(/Cần quyền quản lý giải đấu/);
  expect(screen.getByLabelText('Cơ sở thi đấu').disabled).toBe(true);
  expect(getTournamentVenues).not.toHaveBeenCalled();
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(true);
  expect(api.submit).not.toHaveBeenCalled();
});
it('court409 requests fresh read and retains the actual safe reason', async () => {
  api.submit.mockRejectedValue({
    response: { status: 409, data: { message: 'COURT_DAY_UNAVAILABLE' } },
  });
  show();
  await fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }));
  await waitFor(() => expect(failed).toHaveBeenCalled());
  expect(failed.mock.calls[0][0]).toContain('lịch hoạt động');
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(api.submit).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(false);
});
it('timeout/remount stays locked; only exact GET evidence unlocks without POST replay', async () => {
  api.submit.mockRejectedValue(Error('timeout'));
  const rendered = show();
  await fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }));
  await screen.findByText('Cần kiểm tra trạng thái của thao tác trước.');
  expect(sessionStorage.getItem(key)).not.toBeNull();
  rendered.unmount();
  const remount = show({ ...base, status: 'SCHEDULED', version: '2', lastCommandId: B });
  await screen.findByText('Cần kiểm tra trạng thái của thao tác trước.');
  expect(screen.getByRole('button', { name: 'Bắt đầu trận đấu' }).disabled).toBe(true);
  remount.rerender(
    <Panel
      view={{ ...base, status: 'SCHEDULED', version: '2', lastCommandId: A }}
      userId="99"
      canSchedule={true}
      onChanged={changed}
    />,
  );
  await waitFor(() => expect(sessionStorage.getItem(key)).toBeNull());
  expect(api.submit).toHaveBeenCalledTimes(1);
});
it('legacy unknown intent unlocks only after authenticated NOT_APPLIED GET; never replays POST', async () => {
  sessionStorage.setItem(
    legacyKey,
    JSON.stringify({ kind: 'schedule', commandId: A, version: '1' }),
  );
  show();
  expect(screen.getByLabelText('Sân thi đấu').disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(true);
  await waitFor(() => expect(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }).disabled).toBe(false));
  api.inspectCommand.mockResolvedValue({ outcome: 'NOT_APPLIED' });
  fireEvent.click(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }));
  await screen.findByText(/Máy chủ xác nhận thao tác trước chưa được lưu/);
  expect(sessionStorage.getItem(legacyKey)).toBeNull();
  expect(sessionStorage.getItem(legacyKey + '.resolved.' + A)).not.toBeNull();
  expect(api.submit).not.toHaveBeenCalled();
  await fill();
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(false);
});
it('lookup unavailable or changed version retains intent; later verified receipt clears it', async () => {
  sessionStorage.setItem(
    key,
    JSON.stringify({ kind: 'schedule', commandId: A, version: '1', context: scope.identity }),
  );
  show();
  expect(screen.getByLabelText('Sân thi đấu').disabled).toBe(true);
  await waitFor(() => expect(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }).disabled).toBe(false));
  api.inspectCommand.mockRejectedValue(Error('network'));
  fireEvent.click(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }));
  await screen.findByText(/Chưa đối chiếu được/);
  expect(sessionStorage.getItem(key)).not.toBeNull();
  api.inspectCommand.mockResolvedValue({ outcome: 'UNRESOLVED' });
  fireEvent.click(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }));
  await screen.findByText(/Chưa thể xác định lệnh gốc/);
  expect(sessionStorage.getItem(key)).not.toBeNull();
  api.inspectCommand.mockResolvedValue({ outcome: 'APPLIED' });
  fireEvent.click(screen.getByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' }));
  await screen.findByText(/Đã xác minh lệnh gốc đã được lưu/);
  expect(sessionStorage.getItem(key)).toBeNull();
  expect(api.submit).not.toHaveBeenCalled();
});
it('switching databases with identical numeric IDs does not reuse a scoped intent', async () => {
  sessionStorage.setItem(
    legacyKey + '.' + 'D'.repeat(64),
    JSON.stringify({ kind: 'schedule', commandId: A, version: '1', context: 'D'.repeat(64) }),
  );
  show();
  await fill();
  expect(screen.queryByRole('button', { name: 'Ki\u1ec3m tra tr\u1ea1ng th\u00e1i' })).toBeNull();
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(false);
  expect(api.submit).not.toHaveBeenCalled();
});
it('successful POST followed by a failed read never discards the original intent', async () => {
  changed.mockRejectedValue({ response: { status: 409 } });
  show();
  await fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }));
  await waitFor(() => expect(changed).toHaveBeenCalled());
  expect(sessionStorage.getItem(key)).not.toBeNull();
  expect(screen.getByRole('button', { name: 'Xác nhận xếp lịch' }).disabled).toBe(true);
  expect(api.submit).toHaveBeenCalledTimes(1);
});
