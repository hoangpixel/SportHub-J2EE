import { afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, cleanup, waitFor } from '@testing-library/react';
import SeasonTerminalPanel from './SeasonTerminalPanel';
import client from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/authz', () => ({
  hasPermission: () => true,
  getAuthClaims: () => ({ userId: 21 }),
}));
afterEach(() => {
  cleanup();
  vi.clearAllMocks();
  sessionStorage.clear();
});
const season = {
  id: '2',
  sportId: '2',
  name: 'Existing season',
  version: 3,
  status: 'CLOSING',
  endAt: '2026-01-01T00:00:00Z',
};
it('does not permit early reset of an ACTIVE season', () => {
  render(
    <SeasonTerminalPanel
      season={{ ...season, status: 'ACTIVE', endAt: '2099-01-01T00:00:00Z' }}
      onSaved={() => {}}
    />,
  );
  expect(screen.getByRole('button', { name: 'Kiểm tra điều kiện chốt mùa' }).disabled).toBe(true);
  expect(client.post).not.toHaveBeenCalled();
});
it('missing verified preview never permits a POST', async () => {
  client.get.mockResolvedValue({ data: { scope: { status: 'BLOCKED' } } });
  render(<SeasonTerminalPanel season={season} onSaved={() => {}} />);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra điều kiện chốt mùa' }));
  await screen.findByRole('alert');
  expect(client.post).not.toHaveBeenCalled();
});
it('an unresolved intent offers GET reconciliation without replaying POST', async () => {
  sessionStorage.setItem(
    'season-finalize:21:2:2',
    JSON.stringify({ commandId: '00000000-0000-4000-8000-000000000001', expectedVersion: 3 }),
  );
  client.get.mockRejectedValue(new Error('not found'));
  render(<SeasonTerminalPanel season={season} onSaved={() => {}} />);
  fireEvent.click(screen.getByRole('button', { name: 'Tra cứu kết quả yêu cầu gốc' }));
  await waitFor(() => expect(client.get).toHaveBeenCalled());
  expect(client.post).not.toHaveBeenCalled();
  await screen.findByRole('alert');
  expect(sessionStorage.getItem('season-finalize:21:2:2')).not.toBeNull();
});
it('requires an authoritative preview and explicit confirmation, sends one versioned UUID command', async () => {
  const saved = vi.fn();
  client.get.mockResolvedValue({
    data: {
      scope: { status: 'VERIFIED', sportId: 2, seasonId: 2, version: 3 },
      fingerprint: 'A'.repeat(64),
      projection: {
        total: 2,
        page: 0,
        size: 20,
        items: [
          { userId: '5', position: 1, fullName: 'Nguyễn Minh Anh', username: 'minhanh', avatarUrl: 'https://example.invalid/a.png', finalTier: 'IRON', finalRating: 1200, nextTier: 'IRON', nextRating: 600 },
          { userId: '6', position: 2, finalTier: 'BRONZE', finalRating: 900, nextTier: 'IRON', nextRating: 450 },
        ],
      },
    },
  });
  client.post.mockImplementation(async (path, command) => ({
    data: {
      protocol: 'SEASON_LIFECYCLE_V2',
      commandId: command.commandId,
      operation: 'FINALIZE',
      fingerprint: 'B'.repeat(64),
      seasonId: '2',
      sportId: '2',
      version: 4,
      status: 'CLOSED',
    },
  }));
  render(<SeasonTerminalPanel season={season} onSaved={saved} />);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra điều kiện chốt mùa' }));
  await screen.findByRole('dialog');
  const dialog = screen.getByRole('dialog');
  expect(dialog.className).toContain('season-finalization-dialog');
  expect(dialog.className).toContain('max-h-[90dvh]');
  const submit = screen.getByRole('button', { name: 'Chốt mùa và reset điểm' });
  expect(screen.getByText('Nguyễn Minh Anh')).toBeTruthy();
  expect(screen.getByText('@minhanh')).toBeTruthy();
  expect(screen.getByText('Người chơi #6')).toBeTruthy();
  expect(screen.getByLabelText('Ảnh đại diện của Nguyễn Minh Anh')).toBeTruthy();
  expect(submit.disabled).toBe(true);
  fireEvent.click(screen.getByRole('checkbox'));
  fireEvent.click(submit);
  fireEvent.click(submit);
  await waitFor(() => expect(saved).toHaveBeenCalledOnce());
  expect(client.post).toHaveBeenCalledOnce();
  const [path, command] = client.post.mock.calls[0];
  expect(path).toBe('/workflows/v2/sports/2/seasons/2/finalize');
  expect(command).toEqual({
    commandId: expect.stringMatching(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
    ),
    expectedVersion: 3,
    evidenceFingerprint: 'A'.repeat(64),
    confirmation: 'FINALIZE_SEASON_V1',
  });
});
it('unknown POST outcome retains original intent and never resubmits it', async () => {
  client.get.mockResolvedValue({
    data: {
      scope: { status: 'VERIFIED', sportId: 2, seasonId: 2, version: 3 },
      fingerprint: 'A'.repeat(64),
    },
  });
  client.post.mockRejectedValue(new Error('timeout'));
  render(<SeasonTerminalPanel season={season} onSaved={() => {}} />);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra điều kiện chốt mùa' }));
  await screen.findByRole('dialog');
  fireEvent.click(screen.getByRole('checkbox'));
  fireEvent.click(screen.getByRole('button', { name: 'Chốt mùa và reset điểm' }));
  await screen.findByRole('alert');
  expect(client.post).toHaveBeenCalledOnce();
  expect(sessionStorage.getItem('season-finalize:21:2:2')).not.toBeNull();
  client.get.mockRejectedValue(new Error('missing receipt'));
  fireEvent.click(screen.getByRole('button', { name: 'Tra cứu kết quả yêu cầu gốc' }));
  await waitFor(() => expect(client.get).toHaveBeenCalledTimes(2));
  expect(client.post).toHaveBeenCalledOnce();
});

it('uses the real void preview and sends the verified version and explicit reason', async () => {
  const saved = vi.fn();
  client.get.mockResolvedValue({
    data: {
      scope: { status: 'VERIFIED', sportId: 2, seasonId: 2, version: 3 },
      classification: 'B',
      fingerprint: 'A'.repeat(64),
    },
  });
  client.post.mockImplementation(async (_, command) => ({
    data: {
      protocol: 'SEASON_LIFECYCLE_V2',
      commandId: command.commandId,
      operation: 'VOID',
      fingerprint: 'B'.repeat(64),
      seasonId: '2',
      sportId: '2',
      version: 4,
      status: 'VOIDED',
    },
  }));
  render(<SeasonTerminalPanel season={season} onSaved={saved} />);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra điều kiện hủy mùa' }));
  await screen.findByRole('dialog', { name: 'Xác nhận hủy mùa' });
  const action = screen.getByRole('button', { name: 'Hủy mùa rỗng' });
  expect(client.get).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/sports/2/seasons/2/terminal-preview',
    { params: { operation: 'VOID' } },
  );
  expect(action.disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Lý do hủy mùa (1–500 ký tự)'), {
    target: { value: 'Mùa không có trận' },
  });
  fireEvent.click(action);
  await waitFor(() => expect(saved).toHaveBeenCalledOnce());
  expect(client.post).toHaveBeenCalledExactlyOnceWith('/workflows/v2/sports/2/seasons/2/void', {
    commandId: expect.any(String),
    expectedVersion: 3,
    evidenceFingerprint: 'A'.repeat(64),
    reason: 'Mùa không có trận',
  });
});
