import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, within, waitFor, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import RankPanel from './rank-panel';
import ProfileSeasonHistory, { SportProfileHistory } from './profile-season-history';
import PlayerPreview from '@/components/shared/player-preview';
import { RankEmblem } from '@/components/shared/rank-emblem';
import { seasonService as api } from '@/services/seasonService';
import { getSports } from '@/services/sportService';
import { getMyRank, getLeaderboard } from '@/services/rankService';
vi.mock('@/services/seasonService', () => ({
  seasonService: {
    history: vi.fn(),
    current: vi.fn(),
    seasons: vi.fn(),
    leaderboard: vi.fn(),
    own: vi.fn(),
  },
}));
vi.mock('@/services/sportService', () => ({ getSports: vi.fn() }));
vi.mock('@/services/rankService', () => ({ getMyRank: vi.fn(), getLeaderboard: vi.fn() }));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({
    data: [
      { id: 1, name: 'Tennis' },
      { id: 2, name: 'Pickleball' },
    ],
  }),
}));
const active = {
  id: 8,
  sportId: 1,
  seasonNumber: 2,
  name: 'Mùa hôm nay',
  status: 'ACTIVE',
  startAt: '2026-12-02T01:00:00Z',
  endAt: '2026-12-02T12:00:00Z',
};
const closed = { ...active, id: 7, seasonNumber: 1, name: 'Mùa đã chốt', status: 'CLOSED' };
const player = {
  userId: 5,
  username: 'player',
  fullName: 'Người chơi thật',
  ratingPoints: 100,
  rankTier: 'IRON',
  rankedMatches: 0,
  wins: 0,
  losses: 0,
  draws: 0,
  position: 1,
};
const mount = (node) => render(<MemoryRouter>{node ?? <RankPanel variant="full" />}</MemoryRouter>);
it.each(['CURRENT', 'FINAL'])(
  'highlights only the authenticated identity in %s season rows without changing position',
  async (state) => {
    const season = state === 'FINAL' ? closed : active;
    api.current.mockResolvedValue({ season, dataStatus: state });
    api.seasons.mockResolvedValue({ items: [season], total: 1 });
    api.leaderboard.mockResolvedValue({
      season,
      dataStatus: state,
      items: [
        { ...player, userId: 99, position: 8 },
        { ...player, position: 9 },
      ],
      total: 2,
    });
    mount();
    const table = await screen.findByRole('table');
    const rows = table.querySelectorAll('tbody tr');
    expect(rows[0].getAttribute('aria-current')).toBeNull();
    expect(rows[1].getAttribute('aria-current')).toBe('true');
    expect(rows[1].className).toContain('hover:bg-primary/15');
    expect(rows[1].className).toContain('dark:bg-primary/15');
    expect(rows[1].cells[0].className).toContain('[box-shadow:inset_4px_0_0_var(--primary)]');
    expect(rows[1].cells[0].textContent).toBe('9');
    expect(within(rows[0]).queryByText('Bạn')).toBeNull();
    expect(within(rows[1]).getByText('Bạn').querySelector('.lucide-user-round')).toBeTruthy();
    expect(within(rows[1]).getByText(player.fullName).className).toContain('font-semibold');
  },
);
it('shared history filters stay aligned and searchable with all sports selected', async () => {
  api.history.mockResolvedValue({ items: [], total: 0, page: 0, size: 10 });
  mount(<ProfileSeasonHistory />);
  const sport = await screen.findByRole('combobox', { name: 'Lọc môn lịch sử' });
  const season = screen.getByRole('combobox', { name: /Chọn mùa giải/ });
  expect(sport.className).toContain('h-12');
  expect(season.className).toContain('h-12');
  expect(season.disabled).toBe(true);
  expect(screen.getByRole('group', { name: 'Bộ lọc lịch sử mùa' }).className).toContain(
    'sm:grid-cols-2',
  );
  await userEvent.click(sport);
  expect((await screen.findAllByRole('option')).map((option) => option.dataset.optionValue))
    .toEqual(['', '2', '1']);
  await userEvent.type(await screen.findByLabelText('Tìm môn thể thao'), 'Tennis');
  await userEvent.click(await screen.findByRole('option', { name: 'Tennis' }));
  expect(screen.getByRole('combobox', { name: /Chọn mùa giải/ }).disabled).toBe(false);
  await userEvent.click(screen.getByRole('combobox', { name: /Chọn mùa giải/ }));
  await screen.findByLabelText('Tìm mùa theo tên hoặc số mùa');
});
beforeEach(() => {
  vi.resetAllMocks();
  getSports.mockResolvedValue({
    data: [
      { id: 1, name: 'Tennis' },
      { id: 2, name: 'Pickleball' },
    ],
  });
  getMyRank.mockResolvedValue({ data: player });
  getLeaderboard.mockResolvedValue({ data: { content: [], totalPages: 0 } });
  api.current.mockResolvedValue({ season: active, dataStatus: 'CURRENT' });
  api.seasons.mockResolvedValue({ items: [active, closed], total: 2 });
  api.leaderboard.mockResolvedValue({
    season: active,
    dataStatus: 'CURRENT',
    items: [player],
    total: 1,
  });
  api.own.mockResolvedValue({
    season: active,
    dataStatus: 'NOT_ENROLLED',
    current: null,
    final: null,
  });
});
it('loads real current season independent of matches and shows a single summary emblem with real tier', async () => {
  mount();
  await screen.findByRole('table');
  expect(api.current).toHaveBeenCalledWith('1');
  expect(api.leaderboard).toHaveBeenCalledWith('1', 8, { page: 1, size: 20 });
  const card = screen.getByRole('region', { name: 'Thành tích của bạn' });
  expect(within(card).getByText('Sắt')).toBeTruthy();
  expect(within(card).getAllByRole('button')).toHaveLength(1);
  expect(within(card).getByText(/thống kê tích lũy/)).toBeTruthy();
});
it('historical selection uses stored snapshot values and final position rather than live rank', async () => {
  const user = userEvent.setup();
  mount();
  await screen.findByRole('table');
  await user.click(screen.getByRole('combobox', { name: /Chọn mùa giải/ }));
  const option = await screen.findByRole('option', { name: /Mùa đã chốt/ });
  api.leaderboard.mockResolvedValue({
    season: closed,
    dataStatus: 'FINAL',
    items: [{ ...player, ratingPoints: 42, position: 9 }],
    total: 1,
  });
  await user.click(option);
  await screen.findByText('Elo cuối mùa');
  const table = screen.getByRole('table');
  expect(within(table).getByText('42')).toBeTruthy();
  expect(within(table).getByText('9')).toBeTruthy();
  expect(api.leaderboard).toHaveBeenLastCalledWith('1', 7, { page: 1, size: 20 });
});
it('sport changes reload seasons and hide stale board while waiting', async () => {
  const user = userEvent.setup();
  mount();
  await screen.findByRole('table');
  let resolve;
  api.current.mockReturnValue(
    new Promise((r) => {
      resolve = r;
    }),
  );
  await user.click(screen.getByRole('combobox', { name: 'Môn thể thao' }));
  await user.click(await screen.findByRole('option', { name: 'Pickleball' }));
  expect(screen.queryByRole('table')).toBeNull();
  await waitFor(() => expect(api.current).toHaveBeenLastCalledWith('2'));
  await act(async () => resolve({ season: null, dataStatus: 'NO_CURRENT_SEASON' }));
});
it('no seasons is normal empty state with live cumulative ranking explicitly labeled', async () => {
  api.current.mockResolvedValue({ season: null, dataStatus: 'NO_CURRENT_SEASON' });
  api.seasons.mockResolvedValue({ items: [], total: 0 });
  mount();
  await screen.findByText('Chưa có mùa giải cho môn thể thao này.');
  expect(screen.queryByRole('alert')).toBeNull();
  expect(api.leaderboard).not.toHaveBeenCalled();
});
it.each([403, 503, 500])(
  'real season HTTP %s errors are visible with retry and no fake board',
  async (status) => {
    api.current.mockRejectedValue({ response: { status } });
    mount();
    await screen.findByRole('alert');
    expect(screen.getByRole('button', { name: 'Thử lại' })).toBeTruthy();
    expect(screen.queryByRole('table')).toBeNull();
    expect(api.leaderboard).not.toHaveBeenCalled();
  },
);
it('personal not enrolled and enrolled without matches are distinct and never POST enrollment', async () => {
  const { unmount } = mount(
    <SportProfileHistory
      sportId="1"
      sports={[{ id: 1, name: 'Tennis' }]}
      onSportChange={() => {}}
    />,
  );
  await screen.findByText('Bạn chưa tham gia mùa giải này.');
  expect(api.own).toHaveBeenCalledWith('1', 8);
  unmount();
  api.own.mockResolvedValue({
    season: active,
    dataStatus: 'CURRENT',
    current: player,
    final: null,
  });
  mount(
    <SportProfileHistory
      sportId="1"
      sports={[{ id: 1, name: 'Tennis' }]}
      onSportChange={() => {}}
    />,
  );
  await userEvent.click(
    await screen.findAllByRole('button', { name: /Xem chi tiết/ }).then((items) => items[0]),
  );
  await screen.findByText('Bạn chưa có trận đấu xếp hạng.');
  expect(screen.getByRole('link', { name: 'Khám phá giải đấu' })).toBeTruthy();
});
it('personal archived result uses final snapshot and next season reset rating', async () => {
  api.current.mockResolvedValue({ season: null, dataStatus: 'NO_CURRENT_SEASON' });
  api.seasons.mockResolvedValue({ items: [closed], total: 1 });
  api.own.mockResolvedValue({
    season: closed,
    dataStatus: 'FINAL',
    current: null,
    final: { ...player, ratingPoints: 42, position: 9, nextSeasonInitialRating: 21 },
  });
  mount(
    <SportProfileHistory
      sportId="1"
      sports={[{ id: 1, name: 'Tennis' }]}
      onSportChange={() => {}}
    />,
  );
  await screen.findAllByText('#9');
  expect(screen.getAllByText('42').length).toBeGreaterThan(0);
  await userEvent.click(screen.getAllByRole('button', { name: /Xem chi tiết/ })[0]);
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByText('21')).toBeTruthy();
  expect(dialog.className).toContain('sm:max-w-[720px]');
  expect(api.own).toHaveBeenCalledWith('1', 7);
  await userEvent.keyboard('{Escape}');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});
it('player preview opens on avatar/name hover, preserves full name and current identity, closes on leave', async () => {
  const user = userEvent.setup();
  const fullName = 'Người chơi tên đầy đủ rất dài không cắt bớt';
  mount(<PlayerPreview player={{ ...player, fullName }} current />);
  const trigger = screen.getByRole('button', { name: `Xem người chơi ${fullName}` });
  await user.hover(within(trigger).getByRole('img'));
  await screen.findByText('@player');
  expect(screen.getAllByText(fullName).length).toBe(2);
  expect(screen.getAllByText('Bạn')).toHaveLength(2);
  expect(screen.getAllByRole('img').every((image) => image.querySelector('img') === null)).toBe(
    true,
  );
  await user.unhover(trigger);
  await waitFor(() => expect(screen.queryByText('@player')).toBeNull());
  await user.hover(within(trigger).getByText(fullName));
  await screen.findByText('@player');
});
it('player preview supports touch click and keyboard focus without fetching private data', async () => {
  const user = userEvent.setup();
  mount(<PlayerPreview player={player} />);
  await user.tab();
  await screen.findByText('@player');
  await user.keyboard('{Escape}');
  await waitFor(() => expect(screen.queryByText('@player')).toBeNull());
  await user.click(screen.getByRole('button', { name: /Xem người chơi/ }));
  await screen.findByText('@player');
  expect(api.current).not.toHaveBeenCalled();
  expect(screen.queryByText(/@.*\.com/)).toBeNull();
});
it('rank hover remains independent from player preview', async () => {
  const user = userEvent.setup();
  mount(
    <>
      <PlayerPreview player={player} />
      <RankEmblem tier="IRON" />
    </>,
  );
  await user.hover(screen.getByRole('button', { name: 'Bậc Sắt' }));
  await screen.findByText('Bậc Sắt');
  expect(screen.queryByText('@player')).toBeNull();
  await user.unhover(screen.getByRole('button', { name: 'Bậc Sắt' }));
  await waitFor(() => expect(screen.queryByText('Bậc Sắt')).toBeNull());
  await user.hover(screen.getByRole('button', { name: /Xem người chơi/ }));
  await screen.findByText('@player');
  expect(screen.queryByText('Bậc Sắt')).toBeNull();
});

it('aggregate starts with all sports and paginates only on the server', async () => {
  api.history.mockResolvedValue({
    items: [
      {
        season: closed,
        dataStatus: 'FINAL',
        final: { ...player, ratingPoints: 42, nextSeasonInitialRating: 21 },
      },
    ],
    total: 11,
    page: 0,
    size: 10,
  });
  mount(<ProfileSeasonHistory />);
  await screen.findAllByText('42');
  expect(api.history).toHaveBeenCalledWith({
    sportId: undefined,
    seasonId: undefined,
    page: 0,
    size: 10,
  });
  await userEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() =>
    expect(api.history).toHaveBeenLastCalledWith({
      sportId: undefined,
      seasonId: undefined,
      page: 1,
      size: 10,
    }),
  );
  expect(api.own).not.toHaveBeenCalled();
});
