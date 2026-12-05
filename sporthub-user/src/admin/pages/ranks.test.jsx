import { beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import AdminRanksPage from './ranks';
import * as api from '@/services/adminRankService';
import { getSports } from '@/services/sportService';
vi.mock('@/services/adminRankService', async (original) => ({
  ...(await original()),
  getAdminRanks: vi.fn(),
  getAdminRank: vi.fn(),
}));
vi.mock('@/services/sportService', () => ({ getSports: vi.fn() }));
const rank = {
  id: '9007199254740993',
  userId: '7',
  username: 'player',
  email: 'p@test.invalid',
  fullName: 'Real Player',
  sportId: '2',
  sportName: 'Tennis',
  ratingPoints: -351,
  rankTier: 'IRON',
  wins: 1,
  losses: 1,
  draws: 1,
  rankedMatches: 3,
};
const page = (rows = [rank], number = 0, total = rows.length) => ({
  content: rows,
  number,
  size: 20,
  totalElements: total,
  totalPages: Math.ceil(total / 20),
});
const deferred = () => {
  let resolve, reject;
  const promise = new Promise((yes, no) => {
    resolve = yes;
    reject = no;
  });
  return { promise, resolve, reject };
};
beforeEach(() => {
  vi.resetAllMocks();
  api.getAdminRanks.mockResolvedValue(page());
  api.getAdminRank.mockResolvedValue(rank);
  getSports.mockResolvedValue({
    data: { content: [{ id: 2, name: 'Tennis' }], number: 0, last: true },
  });
});
it('renders persisted values without mutation controls or invented membership/history', async () => {
  render(<AdminRanksPage />);
  await screen.findByText('Real Player');
  expect(screen.getByText('-351')).toBeTruthy();
  expect(within(screen.getByRole('table')).getByText('Sắt')).toBeTruthy();
  expect(screen.getByRole('table').querySelector('[data-rank-tier="IRON"] img')).toBeTruthy();
  expect(screen.queryByRole('button', { name: /Tạo Rank|Reset|Xóa|Chỉnh Elo/ })).toBeNull();
  expect(screen.queryByRole('navigation', { name: 'Phân trang Rank' })).toBeNull();
  expect(screen.getByRole('table').parentElement.className).toContain('overflow-x-auto');
});
it('applies search, sport and Tier together and resets page', async () => {
  render(<AdminRanksPage />);
  await screen.findByText('Real Player');
  fireEvent.change(screen.getByLabelText('Tìm tài khoản'), { target: { value: 'play' } });
  fireEvent.click(screen.getByLabelText('Môn thể thao'));
  fireEvent.click(await screen.findByRole('option', { name: 'Tennis' }));
  fireEvent.click(screen.getByLabelText('Bậc'));
  fireEvent.change(await screen.findByPlaceholderText('Nhập để tìm…'), { target: { value: 'sat' } });
  fireEvent.click(await screen.findByRole('option', { name: 'Sắt' }));
  expect(api.getAdminRanks).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng' }));
  await waitFor(() =>
    expect(api.getAdminRanks).toHaveBeenLastCalledWith({
      keyword: 'play',
      sportId: '2',
      tier: 'IRON',
      page: 0,
      size: 20,
    }),
  );
});
it('pagination requests authoritative next and previous pages', async () => {
  api.getAdminRanks.mockImplementation(async (args) => page([rank], args.page, 21));
  render(<AdminRanksPage />);
  await screen.findByText('Trang 1 / 2');
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await screen.findByText('Trang 2 / 2');
  expect(api.getAdminRanks).toHaveBeenLastCalledWith(expect.objectContaining({ page: 1 }));
  fireEvent.click(screen.getByRole('button', { name: 'Trước' }));
  await screen.findByText('Trang 1 / 2');
});
it('opens actual persisted detail in existing modal and closes without navigation', async () => {
  render(<AdminRanksPage />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem Rank của player' }));
  const modal = await screen.findByRole('dialog');
  await within(modal).findByText('Real Player');
  expect(api.getAdminRank).toHaveBeenCalledWith('9007199254740993');
  expect(within(modal).getByText(/Lịch sử Rank: chưa có nguồn/)).toBeTruthy();
  fireEvent.click(within(modal).getByRole('button', { name: 'Đóng' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});
it('loading then truly empty listing never becomes synthetic 0 Elo', async () => {
  const request = deferred();
  api.getAdminRanks.mockReturnValue(request.promise);
  render(<AdminRanksPage />);
  expect(screen.getByRole('status').textContent).toContain('Đang tải Rank');
  await act(async () => request.resolve(page([])));
  await screen.findByText(/Không có Rank phù hợp/);
  expect(screen.queryByRole('table')).toBeNull();
});
it.each([401, 403, 503, 500])(
  'shows safe %s error and no cached ranks, reload can recover',
  async (status) => {
    api.getAdminRanks.mockRejectedValueOnce({ response: { status } });
    render(<AdminRanksPage />);
    await screen.findByRole('alert');
    expect(screen.queryByText('Real Player')).toBeNull();
    fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
    await screen.findByText('Real Player');
  },
);
it('missing detail is 404 feedback, never invented 0/IRON or cached list detail', async () => {
  api.getAdminRank.mockRejectedValue({ response: { status: 404 } });
  render(<AdminRanksPage />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem Rank của player' }));
  const modal = await screen.findByRole('dialog');
  await within(modal).findByText(/Không tìm thấy Rank đã lưu/);
  expect(within(modal).queryByText('Real Player')).toBeNull();
  expect(within(modal).queryByText('Sắt')).toBeNull();
});
it('late pre-filter GET cannot replace latest successful query', async () => {
  const old = deferred();
  api.getAdminRanks
    .mockReturnValueOnce(old.promise)
    .mockResolvedValue(page([{ ...rank, username: 'latest', fullName: 'Latest Player' }]));
  render(<AdminRanksPage />);
  fireEvent.change(screen.getByLabelText('Tìm tài khoản'), { target: { value: 'latest' } });
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng' }));
  await screen.findByText('Latest Player');
  await act(async () => old.resolve(page()));
  expect(screen.queryByText('Real Player')).toBeNull();
});
it('late detail after closing cannot reopen or show stale profile', async () => {
  const old = deferred();
  api.getAdminRank.mockReturnValue(old.promise);
  render(<AdminRanksPage />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem Rank của player' }));
  const modal = await screen.findByRole('dialog');
  fireEvent.click(within(modal).getByRole('button', { name: 'Đóng' }));
  await act(async () => old.resolve(rank));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});
it('loads more Sport options without pretending first page is the entire inventory', async () => {
  getSports
    .mockResolvedValueOnce({
      data: { content: [{ id: 2, name: 'Tennis' }], number: 0, last: false },
    })
    .mockResolvedValueOnce({
      data: { content: [{ id: '9007199254740993', name: 'Bóng đá' }], number: 1, last: true },
    });
  render(<AdminRanksPage />);
  fireEvent.click(screen.getByLabelText('Môn thể thao'));
  await screen.findByRole('option', { name: 'Tennis' });
  fireEvent.click(screen.getByLabelText('Môn thể thao'));
  fireEvent.click(screen.getByRole('button', { name: 'Tải thêm môn thể thao' }));
  await waitFor(() => expect(getSports).toHaveBeenLastCalledWith('', 1, 50));
  fireEvent.click(screen.getByLabelText('Môn thể thao'));
  fireEvent.change(await screen.findByPlaceholderText('Nhập để tìm…'), { target: { value: 'bong da' } });
  fireEvent.click(await screen.findByRole('option', { name: 'Bóng đá' }));
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng' }));
  await waitFor(() =>
    expect(api.getAdminRanks).toHaveBeenLastCalledWith(expect.objectContaining({ sportId: '9007199254740993' })),
  );
});
