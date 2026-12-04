import { it, expect, vi, beforeEach } from 'vitest';
import api from '@/config/axiosClient';
import { seasonService } from './seasonService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
const season = {
  id: 8,
  sportId: 2,
  name: 'Season',
  status: 'CLOSED',
  startAt: '2026-01-01T00:00:00Z',
  endAt: '2026-02-01T00:00:00Z',
};
it('uses exact authenticated read routes and one-based page params, never writes', async () => {
  api.get.mockResolvedValue({ data: { items: [], total: 0 } });
  await seasonService.seasons(2, { page: 1, size: 20 });
  expect(api.get).toHaveBeenLastCalledWith('/ranks/sports/2/seasons', {
    params: { page: 1, size: 20 },
    timeout: 15000,
  });
  api.get.mockResolvedValue({ data: { items: [], total: 0, season, dataStatus: 'FINAL' } });
  await seasonService.leaderboard(2, 8, { page: 2, size: 20 });
  expect(api.get.mock.calls.at(-1)[0]).toBe('/ranks/sports/2/seasons/8/leaderboard');
  api.get.mockResolvedValue({
    data: { season, dataStatus: 'FINAL', finalResult: { ratingPoints: 42 } },
  });
  expect((await seasonService.own(2, 8)).final.ratingPoints).toBe(42);
  api.get.mockResolvedValue({ data: { season: null, dataStatus: 'NO_CURRENT_SEASON' } });
  await seasonService.current(2);
  expect(api.get.mock.calls.at(-1)[0]).toBe('/ranks/sports/2/seasons/current');
  expect(api.post).not.toHaveBeenCalled();
});
it('propagates HTTP errors and rejects malformed pages rather than returning fake empty seasons', async () => {
  const error = { response: { status: 503 } };
  api.get.mockRejectedValue(error);
  await expect(seasonService.current(2)).rejects.toBe(error);
  api.get.mockResolvedValue({ data: { items: null, total: 0 } });
  await expect(seasonService.seasons(2)).rejects.toThrow();
});
it('rejects cross-sport or wrong-season responses and malformed current instead of rendering stale data', async () => {
  api.get.mockResolvedValue({ data: { items: [season], total: 1 } });
  await expect(seasonService.seasons(9)).rejects.toThrow();
  api.get.mockResolvedValue({ data: { season, dataStatus: 'FINAL' } });
  await expect(seasonService.own(2, 99)).rejects.toThrow();
  api.get.mockResolvedValue({ data: {} });
  await expect(seasonService.current(2)).rejects.toThrow();
});

it('aggregate is zero based, scope checked and read only', async () => {
  api.get.mockResolvedValue({
    data: {
      items: [{ season, dataStatus: 'FINAL', finalResult: { ratingPoints: 42 } }],
      total: 1,
      page: 0,
      size: 10,
    },
  });
  expect((await seasonService.history({ page: 0, size: 10 })).items[0].final.ratingPoints).toBe(42);
  expect(api.get).toHaveBeenLastCalledWith('/ranks/seasons/me', {
    params: { page: 0, size: 10 },
    timeout: 15000,
  });
  await expect(seasonService.history({ sportId: 9, page: 0, size: 10 })).rejects.toThrow();
  await expect(seasonService.history({ page: 1, size: 10 })).rejects.toThrow();
  expect(api.post).not.toHaveBeenCalled();
});
