import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, within, waitFor, act } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Sidebar from './account-sidebar';
import Profile from '../pages/profile';
import History from './personal-match-history';
import PrivateTextPreview from '@/components/shared/private-text-preview';
import { userService } from '@/services/userService';
import { getMyMatchHistory } from '@/services/matchHistoryService';
vi.mock('@/services/userService', () => ({ userService: { getProfile: vi.fn() } }));
vi.mock('@/services/matchHistoryService', () => ({ getMyMatchHistory: vi.fn() }));
vi.mock('@/services/toast', () => ({ showToast: vi.fn(), showErrorAlert: vi.fn() }));
vi.mock('./profile-rank-summary', () => ({ default: () => null }));
vi.mock('@/user/components/profile-rank-summary', () => ({ default: () => null }));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({ data: [{ id: 2, name: 'Tennis' }] }),
}));
vi.mock('@/services/seasonService', () => ({
  seasonService: {
    seasons: async () => ({
      items: [{ id: 8, sportId: 2, seasonNumber: 1, name: 'Mùa thật', status: 'ACTIVE' }],
      total: 1,
    }),
  },
}));
beforeEach(() => {
  vi.resetAllMocks();
  getMyMatchHistory.mockResolvedValue({ data: { content: [], totalElements: 0, totalPages: 0 } });
});
const mount = (node, route = '/profile') =>
  render(<MemoryRouter initialEntries={[route]}>{node}</MemoryRouter>);
it('history uses a Season-style card, balanced controls and friendly empty state', async () => {
  mount(<History />);
  await screen.findByText('0 trận đấu');
  const title = screen.getByRole('heading', { name: 'Lịch sử thi đấu của tôi' });
  const card = title.closest('[data-slot="card"]');
  expect(card.className).toContain('rounded-2xl');
  expect(card.className).toContain('shadow-sm');
  expect(title.querySelector('.lucide-swords').className.baseVal).toContain('text-primary');
  expect(within(card).getByRole('group', { name: 'Bộ lọc lịch sử thi đấu' }).className).toContain(
    'xl:grid-cols-3',
  );
  expect(within(card).getByRole('combobox', { name: 'Lọc kết quả' }).className).toContain('h-12');
  expect(within(card).queryByRole('button', { name: 'Tải lại lịch sử' })).toBeNull();
  expect(
    within(card).getByRole('link', { name: 'Lịch sử theo mùa' }).closest('header'),
  ).toBeTruthy();
  expect(within(card).getByRole('link', { name: 'Khám phá giải đấu' }).className).toContain(
    'bg-brand-lime',
  );
  expect(screen.queryByText('0 bản ghi trận đấu')).toBeNull();
});
it('private identity preview opens by keyboard focus and closes with Escape without API calls', async () => {
  const user = userEvent.setup();
  mount(<PrivateTextPreview label="Email" value="my-own@example.invalid" />);
  await user.tab();
  expect(await screen.findByText('my-own@example.invalid', { selector: 'p' })).toBeTruthy();
  await user.keyboard('{Escape}');
  await waitFor(() =>
    expect(screen.queryByText('my-own@example.invalid', { selector: 'p' })).toBeNull(),
  );
  expect(userService.getProfile).not.toHaveBeenCalled();
});
it.each([
  ['/profile', 'Hồ sơ cá nhân'],
  ['/match-history', 'Lịch sử thi đấu'],
  ['/profile/season-history', 'Lịch sử mùa giải'],
  ['/change-password', 'Đổi mật khẩu'],
])('exact route %s activates only one green sidebar link', (route, label) => {
  mount(<Sidebar />, route);
  const nav = screen.getByRole('navigation');
  expect(nav.querySelectorAll('[aria-current="page"]')).toHaveLength(1);
  expect(within(nav).getByRole('link', { name: label }).className).toContain(
    'bg-primary/10 text-primary',
  );
  expect(screen.queryByText('Liên kết đăng nhập')).toBeNull();
});
it('long Google identity truncates without shrinking avatar and expands by focus/hover', async () => {
  const user = userEvent.setup();
  const username = 'google_' + 'a'.repeat(100),
    email = 'long'.repeat(30) + '@example.invalid';
  userService.getProfile.mockResolvedValue({
    id: 1,
    username,
    email,
    fullName: 'Tên dài '.repeat(15),
    roles: ['USER'],
  });
  mount(<Profile />);
  const trigger = await screen.findByRole('button', { name: `Tên đăng nhập: @${username}` });
  expect(trigger.className).toContain('truncate');
  expect(screen.getByRole('img').className).toContain('shrink-0');
  await user.hover(trigger);
  await screen.findByText(`@${username}`, { selector: 'p' });
  await user.unhover(trigger);
  await waitFor(() => expect(screen.queryByText(`@${username}`, { selector: 'p' })).toBeNull());
  const emailButton = screen.getByRole('button', { name: `Email: ${email}` });
  await user.click(emailButton);
  expect(await screen.findByText(email, { selector: 'p' })).toBeTruthy();
});
it('history sends Sport/Season filters to backend and does not filter just the current page', async () => {
  const user = userEvent.setup();
  mount(<History />);
  await screen.findByText('Bạn chưa có lịch sử thi đấu.');
  await user.click(screen.getByRole('combobox', { name: 'Môn thể thao' }));
  await user.click(await screen.findByRole('option', { name: 'Tennis' }));
  await waitFor(() =>
    expect(getMyMatchHistory).toHaveBeenLastCalledWith(0, 10, { result: undefined, sportId: 2 }),
  );
  await user.click(screen.getByRole('combobox', { name: /Chọn mùa giải/ }));
  await user.click(await screen.findByRole('option', { name: /Mùa thật/ }));
  await waitFor(() =>
    expect(getMyMatchHistory).toHaveBeenLastCalledWith(0, 10, {
      result: undefined,
      sportId: 2,
      seasonId: 8,
    }),
  );
  expect(screen.queryByRole('table')).toBeNull();
  expect(screen.queryByRole('navigation')).toBeNull();
});
it('changing Sport hides a late response from the previous filter', async () => {
  let resolve;
  getMyMatchHistory.mockReturnValueOnce(
    new Promise((r) => {
      resolve = r;
    }),
  );
  const user = userEvent.setup();
  mount(<History />);
  await user.click(await screen.findByRole('combobox', { name: 'Môn thể thao' }));
  await user.click(await screen.findByRole('option', { name: 'Tennis' }));
  await screen.findByText('Không có trận đấu phù hợp bộ lọc.');
  await act(async () =>
    resolve({
      data: { content: [{ matchId: 1, tournamentName: 'OLD' }], totalPages: 1, totalElements: 1 },
    }),
  );
  expect(screen.queryByText('OLD')).toBeNull();
});
