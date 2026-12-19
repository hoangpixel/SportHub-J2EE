import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import Panel from './TournamentOperationsPanel';
import * as api from '@/services/tournamentOperationsService';
import { hasPermission } from '@/services/authz';
vi.mock('@/services/authz', () => ({ hasPermission: vi.fn() }));
vi.mock('@/services/tournamentOperationsService', async (original) => ({
  ...(await original()),
  getTournamentOperations: vi.fn(),
  operateTournament: vi.fn(),
}));
const row = { id: 7, status: 'ONGOING', endDate: '2026-12-02' };
const overview = () => ({
  revision: 0,
  status: 'ONGOING',
  endDate: '2026-12-02',
  pendingMatches: 3,
  liveMatches: 0,
  completedMatches: 2,
  history: [],
});
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  hasPermission.mockReturnValue(true);
  api.getTournamentOperations.mockResolvedValue(overview());
});
afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.restoreAllMocks();
});
async function openStop() {
  render(<Panel row={row} />);
  const button = await screen.findByRole('button', { name: 'Dừng giải' });
  await waitFor(() => expect(button.disabled).toBe(false));
  fireEvent.click(button);
}
function fill() {
  fireEvent.change(screen.getByRole('textbox', { name: 'Lý do' }), {
    target: { value: 'Không đủ thời gian thi đấu' },
  });
  fireEvent.click(screen.getByRole('checkbox'));
}
it('stop requires reason and explicit confirmation; stores history without score inputs', async () => {
  api.operateTournament.mockResolvedValue({
    ...overview(),
    status: 'CANCELLED',
    revision: 1,
    history: [
      {
        commandId: 'saved',
        revision: 1,
        operation: 'STOP',
        actorName: 'admin01',
        reason: 'Không đủ thời gian thi đấu',
        occurredAt: '2026-12-03T03:00:00',
      },
    ],
  });
  await openStop();
  const submit = screen.getByRole('button', { name: 'Xác nhận dừng giải' });
  expect(submit.disabled).toBe(true);
  fill();
  fireEvent.click(submit);
  await screen.findByText('Đã dừng giải. Các trận chưa bắt đầu không thể tiếp tục.');
  expect(api.operateTournament).toHaveBeenCalledExactlyOnceWith(
    7,
    'stop',
    expect.objectContaining({
      expectedRevision: 0,
      endDate: null,
      reason: 'Không đủ thời gian thi đấu',
    }),
  );
  expect(screen.queryByRole('button', { name: 'Dừng giải' })).toBeNull();
  expect(screen.getByText(/admin01/)).toBeTruthy();
});
it('live matches disable both changes', async () => {
  api.getTournamentOperations.mockResolvedValue({ ...overview(), liveMatches: 1 });
  render(<Panel row={row} />);
  await screen.findByText(/Hoàn tất các trận đang đấu/);
  expect(screen.getByRole('button', { name: 'Gia hạn giải' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Dừng giải' }).disabled).toBe(true);
});
it('no management permission hides the controls and does not fetch', () => {
  hasPermission.mockReturnValue(false);
  render(<Panel row={row} />);
  expect(screen.queryByText('Điều chỉnh tiến độ giải')).toBeNull();
  expect(api.getTournamentOperations).not.toHaveBeenCalled();
});
it('network failure persists an intent and never replays the write', async () => {
  api.operateTournament.mockRejectedValue(Error('timeout'));
  await openStop();
  fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận dừng giải' }));
  await screen.findByText(/Đang chờ đối chiếu thao tác trước/);
  expect(sessionStorage.length).toBe(1);
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật thông tin' }));
  await waitFor(() => expect(api.getTournamentOperations).toHaveBeenCalledTimes(2));
  expect(api.operateTournament).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('button', { name: 'Xác nhận dừng giải' }).disabled).toBe(true);
});
it('409 shows a specific guard error without reporting success', async () => {
  api.operateTournament.mockRejectedValue({
    response: { status: 409, data: { message: 'LIVE_MATCHES_MUST_FINISH' } },
  });
  await openStop();
  fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận dừng giải' }));
  await screen.findByText('Còn trận đang thi đấu. Hoàn tất trận trước khi thay đổi giải.');
  expect(sessionStorage.length).toBe(0);
  expect(screen.queryByText(/Đã dừng giải/)).toBeNull();
});
it('extension submits only the end date and operational reason', async () => {
  api.operateTournament.mockResolvedValue({ ...overview(), revision: 1, endDate: '2099-12-04' });
  render(<Panel row={row} />);
  const button = await screen.findByRole('button', { name: 'Gia hạn giải' });
  await waitFor(() => expect(button.disabled).toBe(false));
  fireEvent.click(button);
  fireEvent.change(screen.getByLabelText('Ngày kết thúc mới'), { target: { value: '2099-12-04' } });
  fill();
  fireEvent.click(screen.getByRole('button', { name: 'Lưu ngày kết thúc mới' }));
  await screen.findByText(/Đã gia hạn giải/);
  expect(api.operateTournament).toHaveBeenCalledExactlyOnceWith(
    7,
    'extend',
    expect.objectContaining({ endDate: '2099-12-04', expectedRevision: 0 }),
  );
});

it('shows the bound ranking season in Vietnamese and prevents dates beyond its limit', async () => {
  api.getTournamentOperations.mockResolvedValue({
    ...overview(),
    season: {
      name: 'Pickleball mùa xuân',
      status: 'ACTIVE',
      startAt: '2026-12-01T00:00:00Z',
      endAt: '2099-12-05T00:00:00Z',
      latestTournamentEndDate: '2099-12-04',
      expired: false,
    },
  });
  render(<Panel row={row} />);
  await screen.findByText('Mùa xếp hạng · Pickleball mùa xuân');
  expect(screen.getByText(/Ngày kết thúc giải tối đa: 04\/12\/2099/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Gia hạn giải' }));
  const input = screen.getByLabelText('Ngày kết thúc mới');
  expect(input.max).toBe('2099-12-04');
  fill();
  fireEvent.change(input, { target: { value: '2099-12-05' } });
  expect(screen.getByRole('button', { name: 'Lưu ngày kết thúc mới' }).disabled).toBe(true);
  expect(screen.getByText(/Ngày đã nhập vượt giới hạn/)).toBeTruthy();
  expect(api.operateTournament).not.toHaveBeenCalled();
  fireEvent.change(input, { target: { value: '2099-12-04' } });
  expect(screen.getByRole('button', { name: 'Lưu ngày kết thúc mới' }).disabled).toBe(false);
});
it('expired season explains why extension is unavailable while stop remains usable', async () => {
  api.getTournamentOperations.mockResolvedValue({
    ...overview(),
    season: {
      name: 'Mùa cũ',
      status: 'ACTIVE',
      startAt: '2026-12-01T00:00:00Z',
      endAt: '2026-12-02T00:00:00Z',
      latestTournamentEndDate: '2026-12-01',
      expired: true,
    },
  });
  render(<Panel row={row} />);
  await screen.findByText(/Mùa xếp hạng đã hết thời gian/);
  expect(screen.getByRole('button', { name: 'Gia hạn giải' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Dừng giải' }).disabled).toBe(false);
});
it('missing bound season does not permit a guessed extension', async () => {
  api.getTournamentOperations.mockResolvedValue({ ...overview(), season: null });
  render(<Panel row={row} />);
  await screen.findByText(/Chưa xác định được mùa xếp hạng/);
  expect(screen.getByRole('button', { name: 'Gia hạn giải' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Dừng giải' }).disabled).toBe(false);
});
