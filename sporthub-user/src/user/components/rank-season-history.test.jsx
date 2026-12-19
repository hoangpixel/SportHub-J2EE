vi.mock('@/services/seasonRegistrationV2', () => ({
  capabilities: async () => ({
    available: false,
    protocol: 'SEASON_REGISTRATION_V2',
    reason: 'NOT_READY',
  }),
}));
vi.mock('@/services/seasonService', () => ({
  seasonService: {
    history: async () => ({ items: [], total: 0, page: 0, size: 10 }),
    current: async () => ({ season: null, dataStatus: 'NO_CURRENT_SEASON' }),
    seasons: async () => ({ items: [], total: 0 }),
  },
}));
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import PersonalMatchHistory from './personal-match-history';
import ProfileSeasonHistory from './profile-season-history';
import RankSeasonsPage from '@/admin/pages/rank-seasons';
import { RankTierBadge, EloValue } from '@/components/shared/rank-tier';
import { getMyMatchHistory } from '@/services/matchHistoryService';
import { personalHistory, recordedTime, historyError } from '@/services/rank-history-contract';

vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({ data: [{ id: 1, name: 'Tennis', status: 'ACTIVE' }] }),
}));
vi.mock('@/services/matchHistoryService', () => ({ getMyMatchHistory: vi.fn() }));
beforeEach(() => vi.resetAllMocks());
afterEach(cleanup);
const mount = (element) => render(<MemoryRouter>{element}</MemoryRouter>);
const row = {
  matchId: 7,
  tournamentName: 'Giải API thật',
  result: 'LOSS',
  sportName: 'Tennis',
  ratingBefore: -1,
  ratingAfter: -17,
  ratingChange: -16,
  rankTierAfter: 'IRON',
  playedAt: '2026-11-28T08:30:00.123456',
};
const page = (content = [row], totalPages = 1, totalElements = content.length) => ({
  content,
  totalPages,
  totalElements,
});

it('shows persisted unranked players without inventing rating settlement', async () => {
  getMyMatchHistory.mockResolvedValue({
    data: page([
      {
        ...row,
        ranked: false,
        seasonId: 2,
        homePlayers: 'user02',
        awayPlayers: 'user03',
        ratingBefore: null,
        ratingAfter: null,
        ratingChange: null,
      },
    ]),
  });
  mount(<PersonalMatchHistory />);
  expect((await screen.findAllByText(/Không tính Elo/)).length).toBeGreaterThan(0);
  expect(screen.queryByText('user02')).toBeNull();
  fireEvent.click(screen.getAllByRole('button', { name: /Chi tiết hai đội:/ })[0]);
  expect(await screen.findByRole('heading', { name: 'Người chơi phía chủ nhà' })).toBeTruthy();
  expect(screen.getByText('user02')).toBeTruthy();
  expect(screen.getByText('user03')).toBeTruthy();
});
it('shows signed recorded delta with explicit ranked mode and season', async () => {
  getMyMatchHistory.mockResolvedValue({
    data: page([
      {
        ...row,
        ranked: true,
        seasonId: 2,
        seasonName: 'Mùa Pickleball mùa đông',
        matchName: 'Sao Mai – Bình Minh',
        homePlayers: 'rankdemo02',
        awayPlayers: 'rankdemo03',
      },
    ]),
  });
  mount(<PersonalMatchHistory />);
  expect(
    (
      await screen.findAllByText(
        (_, el) => el.tagName === 'P' && el.textContent === 'Thay đổi Elo: -16',
      )
    ).length,
  ).toBeGreaterThan(0);
  expect(
    screen.getAllByRole('button', {
      name: /Chi tiết trận đấu:.*Mùa Pickleball mùa đông.*Sao Mai – Bình Minh/s,
    }).length,
  ).toBeGreaterThan(0);
  fireEvent.click(screen.getAllByRole('button', { name: /Chi tiết trận đấu:/ })[0]);
  expect(await screen.findByText('Mùa Pickleball mùa đông')).toBeTruthy();
  expect(screen.getByText('Sao Mai – Bình Minh')).toBeTruthy();
  expect(screen.getByText('28/11/2026')).toBeTruthy();
  expect(screen.getByText('15:30')).toBeTruthy();
});

it('adapts only the Java zero-based Spring Page and preserves signed stored values', async () => {
  const data = page();
  getMyMatchHistory.mockResolvedValueOnce({ data });
  expect(await personalHistory(0, 'LOSS')).toBe(data);
  expect(getMyMatchHistory).toHaveBeenCalledWith(0, 10, { result: 'LOSS' });
  expect(data.content[0].ratingAfter).toBe(-17);
});

it('rejects .NET-shaped pages or malformed reads rather than inventing empty history', async () => {
  for (const data of [
    { items: [row], total: 1 },
    { content: null },
    { content: [null], totalPages: 1, totalElements: 1 },
  ]) {
    getMyMatchHistory.mockResolvedValueOnce({ data });
    await expect(personalHistory()).rejects.toThrow();
  }
});

it('renders server history while refusing to label a participant delta as verified', async () => {
  getMyMatchHistory.mockResolvedValue({ data: page() });
  mount(<PersonalMatchHistory />);
  expect(await screen.findAllByRole('heading', { name: 'Giải API thật' })).toBeTruthy();
  expect(screen.getAllByText('-17').length).toBeGreaterThan(0);
  expect(screen.queryByText('-16')).toBeNull();
  expect(screen.getByText('Chưa có dữ liệu thay đổi Elo.')).toBeTruthy();
  expect(screen.getAllByText('28/11/2026 · 15:30').length).toBeGreaterThan(0);
  expect(screen.queryByText(/Môn #undefined/)).toBeNull();
  fireEvent.click(
    screen.getAllByRole('button', { name: 'Thời gian thi đấu: 28/11/2026 · 15:30:00.123456' })[0],
  );
  expect(await screen.findByText('28/11/2026 · 15:30:00.123456')).toBeTruthy();
});

it('filter/page controls use Java preconditions and hide stale datasets during requests', async () => {
  getMyMatchHistory.mockResolvedValueOnce({ data: page([row], 2, 11) });
  mount(<PersonalMatchHistory />);
  await screen.findAllByRole('heading', { name: 'Giải API thật' });
  let finish;
  getMyMatchHistory.mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        finish = resolve;
      }),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  expect(screen.queryByRole('heading', { name: 'Giải API thật' })).toBeNull();
  await waitFor(() =>
    expect(getMyMatchHistory).toHaveBeenLastCalledWith(1, 10, { result: undefined }),
  );
  await act(async () => finish({ data: page([], 2, 11) }));
  getMyMatchHistory.mockResolvedValueOnce({ data: page([]) });
  await pickOption('Lọc kết quả', 'Hòa');
  await waitFor(() =>
    expect(getMyMatchHistory).toHaveBeenLastCalledWith(0, 10, { result: 'DRAW' }),
  );
  expect(await screen.findByText('Không có trận đấu phù hợp bộ lọc.')).toBeTruthy();
});

it('read errors are sanitized and manual refresh recovers without automatic retry', async () => {
  getMyMatchHistory.mockRejectedValueOnce({
    response: { status: 503, data: { message: 'secret SQL' } },
  });
  mount(<PersonalMatchHistory />);
  expect(
    within(await screen.findByRole('alert')).getByText('Dịch vụ lịch sử hiện chưa khả dụng.'),
  ).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Thử lại' })).toBeTruthy();
  expect(getMyMatchHistory).toHaveBeenCalledTimes(1);
  getMyMatchHistory.mockResolvedValueOnce({ data: page([]) });
  fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
  await screen.findByText('Bạn chưa có lịch sử thi đấu.');
  expect(screen.queryByText('secret SQL')).toBeNull();
});

it('Season history uses real empty catalog while administration cannot enable mutations', async () => {
  const first = mount(<ProfileSeasonHistory />);
  expect((await screen.findByRole('combobox', { name: 'Lọc môn lịch sử' })).disabled).toBe(false);
  expect(await screen.findByText(/Chưa có thành tích mùa giải phù hợp/)).toBeTruthy();
  first.unmount();
  mount(<RankSeasonsPage />);
  expect(screen.queryByRole('button', { name: /Reset Elo 50%/ })).toBeNull();
  expect(screen.getByText('Bạn không có quyền quản lý mùa.')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Tạo mùa' })).toBeNull();
  expect(getMyMatchHistory).not.toHaveBeenCalled();
});

it('ported tier presentation never computes tiers from Elo or fabricates missing rating', () => {
  render(
    <>
      <RankTierBadge tier="UNKNOWN" />
      <EloValue value={null} />
      <EloValue value={-17} tier="IRON" />
    </>,
  );
  expect(screen.getAllByText('Chưa xác định').length).toBe(2);
  expect(screen.getByText('-17')).toBeTruthy();
});

it('LocalDateTime stays unconverted and errors do not leak backend details', () => {
  expect(recordedTime(row.playedAt)).toBe('28/11/2026 · 15:30:00.123456');
  expect(recordedTime(null)).toBe('Chưa rõ thời gian');
  for (const status of [400, 401, 403, 404, 409, 503, 500])
    expect(historyError({ response: { status, data: { message: 'password SQL' } } })).not.toContain(
      'password SQL',
    );
});

async function pickOption(label, name) {
  await waitFor(() => expect(screen.getByRole('combobox', { name: label }).disabled).toBe(false));
  fireEvent.click(screen.getByRole('combobox', { name: label }));
  fireEvent.click(await screen.findByRole('option', { name, exact: true }));
  await waitFor(() => expect(screen.queryByRole('option', { name, exact: true })).toBeNull());
}
