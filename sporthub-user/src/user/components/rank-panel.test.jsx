import { beforeEach, it, expect, vi } from 'vitest';
import { act, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import RankPanel from './rank-panel';
import RanksPage from '../pages/ranks';
import UserProfilePage from '../pages/profile';
import { getSports } from '@/services/sportService';
import { getMyRank, getLeaderboard } from '@/services/rankService';
import { userService } from '@/services/userService';
vi.mock('@/services/sportService', () => ({ getSports: vi.fn() }));
vi.mock('@/services/rankService', () => ({ getMyRank: vi.fn(), getLeaderboard: vi.fn() }));
vi.mock('@/services/userService', () => ({ userService: { getProfile: vi.fn() } }));
vi.mock('@/services/seasonService', () => ({
  seasonService: {
    current: async () => ({ season: null, dataStatus: 'NO_CURRENT_SEASON' }),
    seasons: async () => ({ items: [], total: 0 }),
  },
}));
vi.mock('@/services/toast', () => ({ showToast: vi.fn(), showErrorAlert: vi.fn() }));
const mine = {
  userId: 7,
  username: 'alice',
  fullName: 'Alice Sport',
  ratingPoints: 225,
  rankTier: 'SILVER',
  wins: 2,
  losses: 1,
  rankedMatches: 3,
};
const players = [
  { ...mine, avatarUrl: 'https://fixture.blob.core.windows.net/alice.png' },
  { userId: 8, fullName: 'Bob Player', ratingPoints: 200, rankTier: 'SILVER' },
  { userId: 9, username: 'charlie', ratingPoints: 180, rankTier: 'BRONZE' },
];
const sports = [
  { id: 1, name: 'Tennis' },
  { id: 2, name: 'SHFIXRH1 Badminton' },
];
const mount = (element = <RankPanel variant="full" />) =>
  render(<MemoryRouter>{element}</MemoryRouter>);
const summary = () => screen.getByRole('region', { name: 'Thành tích của bạn' });
it('centers all header and cell axes with a wider player column', async () => {
  mount();
  const table = await screen.findByRole('table');
  expect(table.className).toContain('[&_th]:text-center');
  expect(table.className).toContain('[&_td]:align-middle');
  const cols = table.querySelectorAll('col');
  expect(cols).toHaveLength(8);
  expect(cols[1].style.width).toBe('30%');
  expect(cols[0].style.width).toBe('6%');
  const trigger = within(table).getByRole('button', { name: 'Xem người chơi Alice Sport' });
  expect(trigger.className).toContain('justify-center');
  expect(within(trigger).getByText('Alice Sport').className).toContain('truncate');
  expect(within(trigger).getByText('Bạn').className).toContain('shrink-0');
});
const selectSport = async (user) => {
  await user.click(screen.getByRole('combobox', { name: 'Môn thể thao' }));
  await user.click(await screen.findByRole('option', { name: 'SHFIXRH1 Badminton' }));
};
beforeEach(() => {
  vi.resetAllMocks();
  localStorage.clear();
  getSports.mockResolvedValue({ data: { content: sports } });
  getMyRank.mockResolvedValue({ data: mine });
  getLeaderboard.mockImplementation((sport, page = 0) =>
    Promise.resolve({
      data: {
        content: players.slice(page * 2, page * 2 + 2),
        totalPages: 2,
        size: 2,
        totalElements: 3,
      },
    }),
  );
  userService.getProfile.mockResolvedValue({ ...mine, roles: ['USER'] });
});
it('uses real service parameters and API page size, respects boundaries and resets pagination on sport change', async () => {
  const user = userEvent.setup();
  mount();
  await screen.findByText('Alice Sport');
  expect(getSports).toHaveBeenCalledWith('', 0, 100);
  expect(getLeaderboard).toHaveBeenLastCalledWith('1', 0);
  expect(within(summary()).getByText('225')).not.toBeNull();
  expect(within(summary()).getByText('Trận ranked').nextElementSibling.textContent).toBe('3');
  expect(screen.getByRole('button', { name: 'Trước' }).disabled).toBe(true);
  await user.click(screen.getByRole('button', { name: 'Sau' }));
  await screen.findByText('charlie');
  expect(getLeaderboard).toHaveBeenLastCalledWith('1', 1);
  expect(
    within(screen.getByText('charlie').closest('tr')).getAllByRole('cell')[0].textContent,
  ).toBe('3');
  expect(screen.getByRole('button', { name: 'Sau' }).disabled).toBe(true);
  await user.click(screen.getByRole('button', { name: 'Trước' }));
  await screen.findByText('Alice Sport');
  await user.click(screen.getByRole('button', { name: 'Sau' }));
  await screen.findByText('charlie');
  await selectSport(user);
  await screen.findByText('Alice Sport');
  expect(getMyRank).toHaveBeenLastCalledWith('2');
  expect(getLeaderboard).toHaveBeenLastCalledWith('2', 0);
  expect(screen.getByRole('button', { name: 'Trước' }).disabled).toBe(true);
});
it('renders /ranks full with its heading, personal stats and leaderboard', async () => {
  mount(<RanksPage />);
  expect(screen.getByRole('heading', { level: 1, name: 'Bảng xếp hạng theo mùa' })).not.toBeNull();
  await screen.findByRole('table', { name: 'Xếp hạng người chơi môn Tennis' });
  expect(within(summary()).getByText('Thắng').nextElementSibling.textContent).toBe('2');
  expect(within(summary()).getByText('Thua').nextElementSibling.textContent).toBe('1');
  expect(screen.queryByRole('link', { name: 'Xem bảng xếp hạng' })).toBeNull();
});
it('renders actual Profile compact with a /ranks link and never requests the leaderboard', async () => {
  mount(<UserProfilePage />);
  await screen.findByRole('heading', { name: 'Alice Sport' });
  await screen.findByRole('region', { name: 'Xếp hạng hiện tại' });
  expect(screen.getByRole('link', { name: 'Xem bảng xếp hạng' }).getAttribute('href')).toBe(
    '/ranks',
  );
  expect(screen.queryByRole('table')).toBeNull();
  expect(screen.queryByText('Trận ranked')).toBeNull();
  expect(getLeaderboard).not.toHaveBeenCalled();
});
it('supports keyboard sport selection and a labeled disabled loading trigger', async () => {
  let resolve;
  getSports.mockImplementationOnce(
    () =>
      new Promise((r) => {
        resolve = r;
      }),
  );
  const user = userEvent.setup();
  mount(<RankPanel />);
  expect(screen.getByRole('combobox', { name: 'Môn thể thao' }).disabled).toBe(true);
  expect(screen.getByRole('status').textContent).toContain('Đang tải xếp hạng');
  await act(async () => resolve({ data: { content: sports } }));
  await screen.findByRole('region', { name: 'Thành tích của bạn' });
  screen.getByRole('combobox', { name: 'Môn thể thao' }).focus();
  await user.keyboard('{ArrowDown}');
  const newest = await screen.findByRole('option', { name: 'SHFIXRH1 Badminton' });
  expect(screen.getAllByRole('option')[0]).toBe(newest);
  await user.keyboard('{Home}{Enter}');
  await waitFor(() => expect(getMyRank).toHaveBeenLastCalledWith('2'));
});
it('allows sport switching while rank skeletons load without invented points', async () => {
  getMyRank.mockReturnValue(new Promise(() => {}));
  mount();
  await waitFor(() =>
    expect(screen.getByRole('combobox', { name: 'Môn thể thao' }).disabled).toBe(false),
  );
  expect(screen.getByRole('status').textContent).toContain('Đang tải xếp hạng');
  expect(screen.queryByRole('region', { name: 'Thành tích của bạn' })).toBeNull();
  expect(screen.queryByRole('table')).toBeNull();
});
it('shows rank API errors and retries the same sport', async () => {
  getMyRank.mockRejectedValueOnce({
    response: { data: { message: 'Không thể đọc rank lúc này.' } },
  });
  const user = userEvent.setup();
  mount();
  expect((await screen.findByRole('alert')).textContent).toContain('Không thể đọc rank lúc này.');
  expect(screen.queryByRole('region', { name: 'Thành tích của bạn' })).toBeNull();
  await user.click(screen.getByRole('button', { name: 'Thử lại' }));
  await screen.findByText('Alice Sport');
  expect(getMyRank).toHaveBeenLastCalledWith('1');
});
it('shows sports API errors and retries getSports before requesting a rank', async () => {
  getSports.mockRejectedValueOnce(new Error('offline'));
  const user = userEvent.setup();
  mount();
  expect((await screen.findByRole('alert')).textContent).toContain('Không thể tải môn thể thao.');
  expect(getMyRank).not.toHaveBeenCalled();
  await user.click(screen.getByRole('button', { name: 'Thử lại' }));
  await screen.findByText('Alice Sport');
  expect(getSports).toHaveBeenCalledTimes(2);
});
it('handles an empty sports list without rank calls', async () => {
  getSports.mockResolvedValue({ data: [] });
  mount();
  await screen.findByText('Chưa có môn thể thao');
  expect(getMyRank).not.toHaveBeenCalled();
  expect(getLeaderboard).not.toHaveBeenCalled();
  expect(screen.getByRole('combobox', { name: 'Môn thể thao' }).disabled).toBe(true);
});
it('shows API default 0/IRON and empty leaderboard without invented users or pagination', async () => {
  getMyRank.mockResolvedValue({
    data: { ...mine, ratingPoints: 0, rankTier: 'IRON', wins: 0, losses: 0, rankedMatches: 0 },
  });
  getLeaderboard.mockResolvedValue({ data: { content: [], totalPages: 0, totalElements: 0 } });
  mount();
  await screen.findByText('Chưa có người chơi được xếp hạng');
  expect(within(summary()).getByText('Sắt')).not.toBeNull();
  expect(within(summary()).getAllByText('0')).toHaveLength(4);
  expect(screen.queryByRole('table')).toBeNull();
  expect(screen.queryByRole('navigation', { name: 'Phân trang bảng xếp hạng' })).toBeNull();
});
it('does not fabricate 0/IRON when the personal rank response is missing', async () => {
  getMyRank.mockResolvedValue({ data: null });
  mount();
  await screen.findByText('Chưa có thông tin xếp hạng cá nhân');
  expect(screen.queryByRole('region', { name: 'Thành tích của bạn' })).toBeNull();
  expect(screen.getByRole('table')).not.toBeNull();
});
it('ignores a slower result for the previously selected sport', async () => {
  let resolve;
  getMyRank.mockImplementation((sport) =>
    sport === '1'
      ? new Promise((r) => {
          resolve = r;
        })
      : Promise.resolve({ data: { ...mine, ratingPoints: 452, rankTier: 'GOLD' } }),
  );
  const user = userEvent.setup();
  mount();
  await waitFor(() =>
    expect(screen.getByRole('combobox', { name: 'Môn thể thao' }).disabled).toBe(false),
  );
  await selectSport(user);
  await screen.findByText('452');
  await act(async () => resolve({ data: { ...mine, ratingPoints: 999, rankTier: 'CHALLENGER' } }));
  expect(within(summary()).getByText('452')).not.toBeNull();
  expect(screen.queryByText('999')).toBeNull();
});
it('highlights only matching API user IDs and displays API avatars or initials', async () => {
  mount();
  await screen.findByText('Alice Sport');
  const alice = screen.getByText('Alice Sport').closest('tr'),
    bob = screen.getByText('Bob Player').closest('tr');
  expect(alice.getAttribute('aria-current')).toBe('true');
  expect(within(alice).getByText('Bạn')).not.toBeNull();
  expect(bob.getAttribute('aria-current')).toBeNull();
  expect(alice.className).toContain('bg-primary/10');
  expect(alice.className).toContain('hover:bg-primary/15');
  expect(alice.className).toContain('dark:hover:bg-primary/20');
  expect(alice.cells[0].className).toContain('[box-shadow:inset_4px_0_0_var(--primary)]');
  expect(within(alice).getByText('Alice Sport').className).toContain('font-semibold');
  const badge = within(alice).getByText('Bạn');
  expect(badge.className).toContain('rounded-full');
  expect(badge.className).toContain('bg-primary');
  expect(badge.className).toContain('text-primary-foreground');
  expect(badge.querySelector('.lucide-user-round')).not.toBeNull();
  expect(bob.className).not.toContain('bg-primary/10');
  expect(
    screen
      .getByRole('img', { name: 'Ảnh đại diện của Alice Sport' })
      .querySelector('img')
      .getAttribute('src'),
  ).toBe(players[0].avatarUrl);
  const fallback = screen.getByRole('img', { name: 'Ảnh đại diện của Bob Player' });
  expect(fallback.querySelector('img')).toBeNull();
  expect(fallback.textContent).toBe('BP');
});
it('keeps server order and positions when the current user is between other players', async () => {
  getLeaderboard.mockResolvedValue({
    data: {
      content: [{ ...players[1], fullName: 'Alice Sport' }, players[0], players[2]],
      totalPages: 1,
      size: 20,
    },
  });
  mount();
  const table = await screen.findByRole('table');
  const rows = table.querySelectorAll('tbody tr');
  expect(rows[0].getAttribute('aria-current')).toBeNull();
  expect(rows[1].getAttribute('aria-current')).toBe('true');
  expect(Array.from(rows, (r) => r.cells[0].textContent)).toEqual(['1', '2', '3']);
  expect(within(rows[0]).queryByText('Bạn')).toBeNull();
  expect(within(rows[1]).getByText('Bạn')).toBeTruthy();
});
it('never identifies a player by name or stale storage when API userId is missing', async () => {
  localStorage.setItem('user', JSON.stringify({ userId: 7, username: 'alice' }));
  getMyRank.mockResolvedValue({ data: { ...mine, userId: null } });
  mount();
  await screen.findByText('Alice Sport');
  expect(screen.queryByText('Bạn')).toBeNull();
});
it('hides single-page pagination and shows three top medals', async () => {
  getLeaderboard.mockResolvedValue({ data: { content: players, totalPages: 1, size: 20 } });
  const { container } = mount();
  await screen.findByText('charlie');
  expect(screen.queryByRole('navigation', { name: 'Phân trang bảng xếp hạng' })).toBeNull();
  expect(container.querySelectorAll('tbody .lucide-medal')).toHaveLength(3);
});
it('does not repeat top medals on later pages', async () => {
  getLeaderboard.mockResolvedValue({ data: { content: players, totalPages: 2, size: 20 } });
  const user = userEvent.setup();
  const { container } = mount();
  await screen.findByText('charlie');
  await user.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() =>
    expect(
      within(screen.getByText('charlie').closest('tr')).getAllByRole('cell')[0].textContent,
    ).toBe('23'),
  );
  expect(container.querySelectorAll('tbody .lucide-medal')).toHaveLength(0);
});
it('keeps long names accessible and provides mobile tier layout and semantic column headers', async () => {
  const name = 'Người chơi có tên rất dài '.repeat(8);
  getLeaderboard.mockResolvedValue({
    data: { content: [{ ...players[0], fullName: name }], totalPages: 1 },
  });
  mount();
  const table = await screen.findByRole('table', { name: 'Xếp hạng người chơi môn Tennis' });
  expect(table.querySelector('[title]').getAttribute('title')).toBe(name);
  expect(table.classList.contains('table-fixed')).toBe(true);
  expect(table.querySelectorAll('th[scope="col"]')).toHaveLength(8);
  expect(table.querySelector('td.sm\\:table-cell').classList.contains('hidden')).toBe(true);
  expect(table.querySelector('div.sm\\:hidden').textContent).toContain('Bạc');
});
it('omits optional ranked match count if absent from the API', async () => {
  getMyRank.mockResolvedValue({ data: { ...mine, rankedMatches: undefined } });
  mount();
  await screen.findByText('Alice Sport');
  expect(within(summary()).queryByText('Trận ranked')).toBeNull();
});

it('opens the rank image when hovering the tier name in the leaderboard', async () => {
  const user = userEvent.setup();
  mount();
  const table = await screen.findByRole('table', { name: 'Xếp hạng người chơi môn Tennis' });
  const tierCell = table.querySelector('td.sm\\:table-cell');
  const trigger = within(tierCell).getByRole('button', { name: 'Bậc Bạc' });
  expect(within(tierCell).getAllByRole('button')).toHaveLength(1);
  await user.hover(within(trigger).getByText('Bạc'));
  const preview = await screen.findByRole('dialog', { name: 'Bậc Bạc' });
  expect(preview.querySelector('img').getAttribute('src')).toContain('bac.png');
  await user.unhover(trigger);
  await waitFor(() => expect(screen.queryByRole('dialog', { name: 'Bậc Bạc' })).toBeNull());
});
