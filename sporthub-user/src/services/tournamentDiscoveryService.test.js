import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import { discoverTournaments, discoverTournament } from './tournamentDiscoveryService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
const row = {
  id: '9007199254740993',
  sportId: '1',
  name: 'Real',
  sportName: 'Sport',
  status: 'UPCOMING',
  ranked: true,
  registrationAvailable: false,
  registeredTeams: 0,
};
it('reads exact paths and preserves BIGINT strings without conversion', async () => {
  api.get
    .mockResolvedValueOnce({ data: { content: [row], number: 0, totalElements: 1, totalPages: 1 } })
    .mockResolvedValueOnce({ data: row });
  expect((await discoverTournaments('', 0)).content[0].id).toBe(row.id);
  expect((await discoverTournament(row.id)).id).toBe(row.id);
  expect(api.get).toHaveBeenNthCalledWith(1, '/tournaments', {
    timeout: 15000,
    params: { keyword: '', page: 0, size: 20 },
  });
  expect(api.get).toHaveBeenLastCalledWith('/tournaments/' + row.id, { timeout: 15000 });
});
it('rejects numeric unsafe IDs, wrong detail scope and malformed page instead of showing invented availability', async () => {
  for (const bad of [
    { ...row, id: 9007199254740992 },
    { ...row, registrationAvailable: undefined },
  ]) {
    api.get.mockResolvedValueOnce({ data: bad });
    await expect(discoverTournament(row.id)).rejects.toThrow();
  }
  api.get.mockResolvedValueOnce({ data: { ...row, id: '7' } });
  await expect(discoverTournament(row.id)).rejects.toThrow();
  api.get.mockResolvedValueOnce({
    data: { content: [row], number: 2, totalElements: 1, totalPages: 1 },
  });
  await expect(discoverTournaments('', 0)).rejects.toThrow();
});
