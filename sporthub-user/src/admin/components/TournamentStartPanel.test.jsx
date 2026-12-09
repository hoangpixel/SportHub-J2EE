vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(() => true),
  getAuthClaims: () => ({ userId: '1', isAuthenticated: true }),
}));
vi.mock('./tournaments/bracket', () => ({
  Bracket: ({ structure }) => (
    <table>
      <tbody>
        {structure.fixtures.map((f) => (
          <tr key={f.id}>
            <td>#{f.id}</td>
          </tr>
        ))}
        <tr>
          <td>{structure.groups[0]?.name}</td>
        </tr>
      </tbody>
    </table>
  ),
}));
vi.mock('@/services/tournamentStartService', () => ({
  competitionCapabilities: vi.fn(),
  startReadiness: vi.fn(),
  startBlocker: (code) =>
    ({
      REGISTRATION_CLOSURE_REQUIRED: 'Cần bằng chứng đóng đăng ký hợp lệ.',
      ALREADY_STARTED: 'Giải đã được khởi tạo; hãy xem cấu trúc đã lưu.',
    })[code] || 'Chưa đủ điều kiện.',
  getStructure: vi.fn(),
  startTournament: vi.fn(),
  unknownStart: vi.fn(),
  startError: () => 'Safe error',
}));
import * as api from '@/services/tournamentStartService';
import { savedStart } from '@/test/fixtures/tournamentStart';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import Panel from './TournamentStartPanel';
beforeEach(() => {
  vi.clearAllMocks();
  api.competitionCapabilities.mockResolvedValue({ available: false });
  api.startReadiness.mockResolvedValue({
    available: true,
    ready: true,
    tournamentId: '7',
    expectedVersion: '1',
    officialTeams: 3,
    initialMatches: 3,
    alreadyStarted: false,
    blockers: [],
  });
  api.getStructure.mockRejectedValue({ response: { status: 404 } });
  api.startTournament.mockReset();
  api.unknownStart.mockImplementation(
    (e) => !e?.response || (e.response.status >= 500 && e.response.status !== 503),
  );
});
afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.restoreAllMocks();
});
const row = { id: 7, status: 'UPCOMING', bracketType: 'SINGLE_ELIMINATION', approvedTeams: 3 };
it('unavailable start stays disabled and never opens a misleading confirmation or writes', async () => {
  const fetch = vi.spyOn(globalThis, 'fetch');
  const { container } = render(<Panel row={row} />);
  await waitFor(() => expect(api.competitionCapabilities).toHaveBeenCalled());
  const button = screen.getByRole('button', { name: 'Bắt đầu giải' });
  expect(button.disabled).toBe(true);
  fireEvent.click(button);
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(api.startTournament).not.toHaveBeenCalled();
  expect(fetch).not.toHaveBeenCalled();
  expect(container.querySelector('[aria-label]').className).toContain('min-w-0');
  fetch.mockRestore();
});
it('refresh/remount keeps the gate blocked and does not invent a persisted bracket', () => {
  const a = render(<Panel row={row} />);
  expect(screen.getByText(/Máy chủ chưa xác nhận điều kiện/)).toBeTruthy();
  a.unmount();
  render(<Panel row={row} />);
  expect(screen.getByText(/Máy chủ chưa xác nhận điều kiện/)).toBeTruthy();
  expect(screen.queryByRole('table')).toBeNull();
});
it('does not offer start in ongoing or cancelled states and never infers permission from owner', () => {
  const a = render(<Panel row={{ ...row, status: 'ONGOING' }} />);
  expect(screen.queryByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' })).toBeNull();
  a.rerender(<Panel row={{ ...row, status: 'CANCELLED' }} />);
  expect(screen.queryByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' })).toBeNull();
});

it('reuses the actual-count format summary without resolving any winner or roster', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  render(
    <Panel
      row={{
        ...row,
        maxTeams: 8,
        options: {
          fourTeams: 'Knockout',
          twelveTeams: 'ThreeGroups',
          hasFinal: false,
          hasThirdPlace: false,
          tieBreaker: 'H2hFirst',
        },
      }}
    />,
  );
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(false),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Bắt đầu giải' }));
  expect(screen.getByRole('button', { name: 'Thể thức 3 đội' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Thể thức 8 đội' })).toBeNull();
});
it('MOCK contract: one confirmed POST then authoritative GET displays saved groups/matches and survives remount', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.getStructure
    .mockRejectedValueOnce({ response: { status: 404 } })
    .mockResolvedValue(savedStart());
  api.startTournament.mockResolvedValue(savedStart());
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(savedStart().commandId);
  const view = render(<Panel row={{ ...row, version: 1 }} />);
  await waitFor(() => expect(api.getStructure).toHaveBeenCalledTimes(1));
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Tải cấu trúc' }).disabled).toBe(false),
  );
  fireEvent.click(screen.getByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' }));
  const confirm = within(screen.getByRole('dialog')).getByRole('button', {
    name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i',
  });
  fireEvent.click(confirm);
  fireEvent.click(confirm);
  await screen.findByRole('table');
  expect(api.startTournament).toHaveBeenCalledTimes(1);
  expect(api.startTournament).toHaveBeenCalledWith(7, {
    commandId: savedStart().commandId,
    expectedVersion: '1',
  });
  expect(screen.getByText('Group A')).toBeTruthy();
  expect(screen.getByText('#2001')).toBeTruthy();
  view.unmount();
  render(<Panel row={{ ...row, status: 'ONGOING' }} />);
  await screen.findByRole('table');
  expect(api.startTournament).toHaveBeenCalledTimes(1);
});
it('timeout retains original intent across remount and never resubmits automatically', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.getStructure.mockRejectedValue({ response: { status: 404 } });
  api.startTournament.mockRejectedValue(new Error('timeout'));
  const view = render(<Panel row={{ ...row, version: 1 }} />);
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Tải cấu trúc' }).disabled).toBe(false),
  );
  fireEvent.click(screen.getByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' }));
  fireEvent.click(
    within(screen.getByRole('dialog')).getByRole('button', {
      name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i',
    }),
  );
  await screen.findByRole('alert');
  expect(sessionStorage.getItem('sporthub.start.intent.7')).toBeTruthy();
  view.unmount();
  render(<Panel row={{ ...row, version: 1 }} />);
  await screen.findByRole('status');
  expect(api.startTournament).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' }));
  expect(
    within(screen.getByRole('dialog')).getByRole('button', {
      name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i',
    }).disabled,
  ).toBe(true);
});

it('successful POST followed by failed authoritative GET keeps the intent locked', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.getStructure
    .mockRejectedValueOnce({ response: { status: 404 } })
    .mockRejectedValueOnce({ response: { status: 503 } });
  api.startTournament.mockResolvedValue(savedStart());
  render(<Panel row={{ ...row, version: 1 }} />);
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'T\u1ea3i c\u1ea5u tr\u00fac' }).disabled).toBe(
      false,
    ),
  );
  fireEvent.click(screen.getByRole('button', { name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i' }));
  fireEvent.click(
    within(screen.getByRole('dialog')).getByRole('button', {
      name: 'B\u1eaft \u0111\u1ea7u gi\u1ea3i',
    }),
  );
  await screen.findByRole('alert');
  expect(sessionStorage.getItem('sporthub.start.intent.7')).toBeTruthy();
  expect(api.startTournament).toHaveBeenCalledTimes(1);
  expect(screen.queryByRole('table')).toBeNull();
});
it('reports the actual unavailable-runtime reason; reload rechecks capability without calling structure or START', async () => {
  api.competitionCapabilities.mockResolvedValue({
    available: false,
    reason: 'TOURNAMENT_STRUCTURE_STORAGE_NOT_APPROVED',
  });
  render(<Panel row={row} />);
  await screen.findByText(/Máy chủ chưa đăng ký hoặc phê duyệt/);
  await screen.findByText(/Đã kiểm tra điều kiện. Chưa gọi tải cấu trúc/);
  fireEvent.click(screen.getByRole('button', { name: 'Tải cấu trúc' }));
  await waitFor(() => expect(api.competitionCapabilities).toHaveBeenCalledTimes(2));
  expect(api.competitionCapabilities).toHaveBeenLastCalledWith(7, expect.any(AbortSignal));
  expect(api.getStructure).not.toHaveBeenCalled();
  expect(api.startTournament).not.toHaveBeenCalled();
  expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(true);
});
it('capability available plus structure404 displays a genuine empty state, never a fake bracket', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  render(<Panel row={row} />);
  await screen.findByText(/Chưa có dữ liệu cấu trúc đã lưu được xác minh/);
  expect(api.getStructure).toHaveBeenCalledWith(7);
  expect(screen.queryByRole('table')).toBeNull();
  expect(api.startTournament).not.toHaveBeenCalled();
});
it.each([401, 403, 503])(
  'capability HTTP%s is visible as a capability error, never empty structure or a write',
  async (status) => {
    api.competitionCapabilities.mockRejectedValue({ response: { status } });
    render(<Panel row={row} />);
    expect((await screen.findByRole('alert')).textContent).toBe(
      'Không kiểm tra được điều kiện khởi tạo: Safe error',
    );
    expect(api.getStructure).not.toHaveBeenCalled();
    expect(screen.queryByText(/chưa trả cấu trúc có thể xác minh/)).toBeNull();
    expect(api.startTournament).not.toHaveBeenCalled();
  },
);
it.each([403, 503])(
  'structure HTTP%s remains visible and disables START after failed verification',
  async (status) => {
    api.competitionCapabilities.mockResolvedValue({ available: true });
    api.getStructure.mockRejectedValue({ response: { status } });
    render(<Panel row={row} />);
    expect((await screen.findByRole('alert')).textContent).toBe(
      'Không tải được cấu trúc: Safe error',
    );
    expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(true);
    expect(api.startTournament).not.toHaveBeenCalled();
  },
);
it('an unrecognized capability reason is never rendered as raw server content', async () => {
  api.competitionCapabilities.mockResolvedValue({
    available: false,
    reason: 'INTERNAL_CONNECTION_DETAILS',
  });
  render(<Panel row={row} />);
  await screen.findByText(/chưa có lý do chi tiết được xác minh/);
  expect(screen.queryByText(/INTERNAL_CONNECTION_DETAILS/)).toBeNull();
  expect(api.startTournament).not.toHaveBeenCalled();
});
it('global capability ON never overrides a per-tournament closure blocker or creates fixtures', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.startReadiness.mockResolvedValue({
    available: true,
    ready: false,
    tournamentId: '7',
    alreadyStarted: false,
    blockers: ['REGISTRATION_CLOSURE_REQUIRED'],
  });
  render(<Panel row={row} />);
  await screen.findByText('Cần bằng chứng đóng đăng ký hợp lệ.');
  expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(true);
  expect(api.getStructure).not.toHaveBeenCalled();
  expect(api.startTournament).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Tải cấu trúc' }));
  await waitFor(() => expect(api.startReadiness).toHaveBeenCalledTimes(2));
  expect(api.startTournament).not.toHaveBeenCalled();
});
it('confirmation uses authoritative observed version and teams, never stale row version or automatic POST', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.startReadiness.mockResolvedValue({
    available: true,
    ready: true,
    tournamentId: '7',
    expectedVersion: '4',
    officialTeams: 3,
    initialMatches: 3,
    alreadyStarted: false,
    blockers: [],
  });
  api.startTournament.mockRejectedValue({ response: { status: 409 } });
  render(<Panel row={{ ...row, version: 1, approvedTeams: 0 }} />);
  await screen.findByText(/Đã xác minh 3 đội chính thức · 3 trận ban đầu · Phiên bản 4/);
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(false),
  );
  expect(api.startTournament).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Bắt đầu giải' }));
  const dialog = screen.getByRole('dialog');
  expect(within(dialog).getByText('Theo 3 đội đã duyệt')).toBeTruthy();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Bắt đầu giải' }));
  await screen.findByRole('alert');
  expect(api.startTournament).toHaveBeenCalledExactlyOnceWith(7, {
    commandId: expect.any(String),
    expectedVersion: '4',
  });
});
it('already-started readiness only reads original structure and never enables another START', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.startReadiness.mockResolvedValue({
    available: true,
    ready: false,
    tournamentId: '7',
    alreadyStarted: true,
    blockers: ['ALREADY_STARTED'],
  });
  api.getStructure.mockResolvedValue(savedStart());
  render(<Panel row={row} />);
  await screen.findByRole('table');
  expect(screen.queryByRole('button', { name: 'Bắt đầu giải' })).toBeNull();
  expect(api.startTournament).not.toHaveBeenCalled();
});
it('readiness permission failure stays visible without reading structure or offering START', async () => {
  api.competitionCapabilities.mockResolvedValue({ available: true });
  api.startReadiness.mockRejectedValue({ response: { status: 403 } });
  render(<Panel row={row} />);
  expect((await screen.findByRole('alert')).textContent).toBe(
    'Không kiểm tra được điều kiện của giải: Safe error',
  );
  expect(api.getStructure).not.toHaveBeenCalled();
  expect(screen.getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(true);
});
