import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import SportsPage from './sports';
import { getSports } from '@/services/sportService';
import { applySportRankBackfill, previewSportRankBackfill } from '@/services/sportRankBackfill';

const state = vi.hoisted(() => ({ allowed: false }));
vi.mock('@/services/authz', () => ({
  hasPermission: (permission) => state.allowed && permission === 'MANAGE_RANK_SEASONS',
}));
vi.mock('@/services/sportService', () => ({
  getSports: vi.fn(), createSport: vi.fn(), deleteSport: vi.fn(), updateSport: vi.fn(), updateSportIcon: vi.fn(),
}));
vi.mock('@/services/sportRankBackfill', () => ({
  applySportRankBackfill: vi.fn(), previewSportRankBackfill: vi.fn(),
}));

const plan = {
  eligible: 14, alreadyRanked: 1, missingRanks: 13, ineligible: 10, conflicts: 0,
  plannedRanks: 13, plannedEnrollments: 0, canApply: true, fingerprint: 'TEST_PLAN',
};

beforeEach(() => {
  vi.resetAllMocks();
  state.allowed = false;
  getSports.mockResolvedValue({ data: {
    content: [{ id: '7', name: 'Football', status: 'ACTIVE', defaultMatchDurationMinutes: 90 }],
    totalElements: 1, totalPages: 1,
  } });
});

const mount = () => render(<MemoryRouter><SportsPage /></MemoryRouter>);
async function open() {
  state.allowed = true;
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Bổ sung Rank cho Football' }));
  return screen.getByRole('dialog');
}

it('hides the action without permission', async () => {
  mount();
  await screen.findByText('Football');
  expect(screen.queryByRole('button', { name: 'Bổ sung Rank cho Football' })).toBeNull();
});

it('requires confirmation, submits once, verifies the receipt and refreshes preview', async () => {
  previewSportRankBackfill.mockResolvedValueOnce(plan)
    .mockResolvedValueOnce({ ...plan, canApply: false, plannedRanks: 0, reason: 'NO_MISSING_RANKS' });
  let complete;
  applySportRankBackfill.mockImplementation(() => new Promise((resolve) => { complete = resolve; }));
  const dialog = await open();
  const submit = await within(dialog).findByRole('button', { name: 'Bổ sung 13 Rank' });
  expect(submit.disabled).toBe(true);
  fireEvent.click(within(dialog).getByRole('checkbox'));
  fireEvent.click(submit);
  fireEvent.submit(submit.form);
  expect(applySportRankBackfill).toHaveBeenCalledExactlyOnceWith('7', 'TEST_PLAN');
  complete({ createdRanks: 13, createdEnrollments: 0, alreadyRanked: 1, skipped: 10, conflicts: 0, failed: 0 });
  await within(dialog).findByText(/Đã tạo 13 Rank/);
  await within(dialog).findByText('Mọi tài khoản đủ điều kiện đã có Rank.');
  expect(previewSportRankBackfill).toHaveBeenCalledTimes(2);
});

it('requires a fresh preview after an unknown outcome and does not auto-retry the write', async () => {
  previewSportRankBackfill.mockResolvedValue(plan);
  applySportRankBackfill.mockRejectedValue(Error('timeout'));
  const dialog = await open();
  const submit = await within(dialog).findByRole('button', { name: 'Bổ sung 13 Rank' });
  fireEvent.click(within(dialog).getByRole('checkbox'));
  fireEvent.click(submit);
  await within(dialog).findByText(/Chưa xác định kết quả/);
  expect(applySportRankBackfill).toHaveBeenCalledTimes(1);
  expect(previewSportRankBackfill).toHaveBeenCalledTimes(1);
  fireEvent.click(within(dialog).getByRole('button', { name: 'Tải lại kế hoạch' }));
  await waitFor(() => expect(previewSportRankBackfill).toHaveBeenCalledTimes(2));
});

it('shows the reason and season link in a blocked plan', async () => {
  previewSportRankBackfill.mockResolvedValue({ ...plan, canApply: false, plannedRanks: 0, reason: 'SEASON_ENDED' });
  const dialog = await open();
  await within(dialog).findByText('Mùa ACTIVE đã hết hạn.');
  expect(within(dialog).getByRole('link').getAttribute('href')).toBe('/admin/rank-seasons');
  expect(within(dialog).getByRole('button', { name: 'Bổ sung Rank' }).disabled).toBe(true);
});
