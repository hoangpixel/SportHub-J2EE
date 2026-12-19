import { it, expect, vi } from 'vitest';
import api from '@/config/axiosClient';
import { initializeMyRanks } from './rankInitializationService';
vi.mock('@/config/axiosClient', () => ({ default: { post: vi.fn() } }));
it('explicit catchup sends no actor, Rank or Season authority', async () => {
  api.post.mockResolvedValue({ data: { deferredSportIds: [6] } });
  expect((await initializeMyRanks()).deferredSportIds).toEqual([6]);
  expect(api.post).toHaveBeenLastCalledWith('/auth/rank-initialization', {}, { timeout: 15000 });
});
it('network failure and invalid reply cannot invent success or auto retry', async () => {
  api.post.mockClear();
  api.post.mockRejectedValueOnce(Error('network'));
  await expect(initializeMyRanks()).rejects.toThrow();
  expect(api.post).toHaveBeenCalledTimes(1);
  api.post.mockResolvedValue({ data: {} });
  await expect(initializeMyRanks()).rejects.toThrow('INVALID_RANK_INITIALIZATION_RESPONSE');
  expect(api.post).toHaveBeenCalledTimes(2);
});
