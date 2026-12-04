import { beforeEach, expect, it, vi } from 'vitest';
import client from '@/config/axiosClient';
import { getAdminRanks, getAdminRank, rankReadError } from './adminRankService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
const rank = {
  id: '9007199254740993',
  userId: '7',
  username: 'player',
  email: 'p@test.invalid',
  fullName: null,
  sportId: '2',
  sportName: 'Tennis',
  ratingPoints: -351,
  rankTier: 'IRON',
  wins: 1,
  losses: 1,
  draws: 1,
  rankedMatches: 3,
};
const page = (row = rank) => ({
  content: [row],
  number: 0,
  size: 20,
  totalElements: 1,
  totalPages: 1,
});
beforeEach(() => vi.resetAllMocks());
it('uses authenticated shared GET client with whitelisted search and filters and preserves BIGINT and negative Elo', async () => {
  client.get.mockResolvedValue({ data: page() });
  const result = await getAdminRanks({
    keyword: 'play',
    sportId: '2',
    tier: 'IRON',
    actorUserId: '999',
  });
  expect(client.get).toHaveBeenCalledWith('/admin/user-sport-ranks', {
    params: { keyword: 'play', sportId: '2', tier: 'IRON', page: 0, size: 20 },
  });
  expect(result.content[0].id).toBe('9007199254740993');
  expect(result.content[0].ratingPoints).toBe(-351);
});
it('detail uses actual rank ID and rejects mismatched response identity', async () => {
  client.get.mockResolvedValue({ data: rank });
  expect(await getAdminRank(rank.id)).toEqual(rank);
  expect(client.get).toHaveBeenCalledWith('/admin/user-sport-ranks/' + rank.id);
  await expect(getAdminRank('12')).rejects.toThrow('RANK_ID_MISMATCH');
});
it.each([null, 9007199254740993, '0', '01', '-1', '9223372036854775808'])(
  'rejects invalid detail identity %s without request',
  async (id) => {
    await expect(getAdminRank(id)).rejects.toThrow('INVALID_RANK_ID');
    expect(client.get).not.toHaveBeenCalled();
  },
);
it('empty page stays genuinely empty', async () => {
  client.get.mockResolvedValue({
    data: { content: [], number: 0, size: 20, totalElements: 0, totalPages: 0 },
  });
  expect((await getAdminRanks()).content).toEqual([]);
});
it.each([
  null,
  {},
  { ...page(), number: 1 },
  { ...page(), totalPages: 9 },
  page({ ...rank, id: 11 }),
  page({ ...rank, ratingPoints: undefined }),
  page({ ...rank, wins: -1 }),
  page({ ...rank, fullName: {} }),
  page({ ...rank, updatedAt: {} }),
])('rejects malformed response instead of inventing a Rank', async (data) => {
  client.get.mockResolvedValue({ data });
  await expect(getAdminRanks()).rejects.toThrow();
});
it.each([400, 401, 403, 404, 503, 500, undefined])(
  'maps %s safely and never retries',
  async (status) => {
    const error = { response: status ? { status } : undefined, message: 'private internal SQL' };
    client.get.mockRejectedValue(error);
    await expect(getAdminRanks()).rejects.toBe(error);
    expect(client.get).toHaveBeenCalledTimes(1);
    expect(rankReadError(error)).not.toContain('private internal SQL');
    expect(rankReadError(error)).not.toBe('');
  },
);
