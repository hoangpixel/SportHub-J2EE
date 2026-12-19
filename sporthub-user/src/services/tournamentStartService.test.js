import { beforeEach, expect, it, vi } from 'vitest';
import { savedStart } from '@/test/fixtures/tournamentStart';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
import http from '@/config/axiosClient';
import * as api from './tournamentStartService';
beforeEach(() => vi.clearAllMocks());
it('reads persisted data and whitelists the exact original command without actor/Rank fields', async () => {
  http.get.mockResolvedValue({ data: savedStart() });
  expect((await api.getStructure(7)).fixtures[0].id).toBe('2001');
  http.post.mockResolvedValue({ data: savedStart() });
  const c = {
    commandId: savedStart().commandId,
    expectedVersion: 1,
    actorUserId: 999,
    rating: 999,
  };
  await api.startTournament(7, c);
  expect(http.post).toHaveBeenCalledExactlyOnceWith('/admin/tournaments/7/start', {
    commandId: c.commandId,
    expectedVersion: 1,
  });
});
it.each([403, 503, 500])('does not retry HTTP %s or invent a receipt', async (status) => {
  http.post.mockRejectedValue({ response: { status } });
  await expect(
    api.startTournament(7, { commandId: savedStart().commandId, expectedVersion: 1 }),
  ).rejects.toBeTruthy();
  expect(http.post).toHaveBeenCalledTimes(1);
});
it('timeout/malformed 2xx are unknown and never replayed', async () => {
  http.post.mockRejectedValueOnce(new Error('timeout'));
  await expect(
    api.startTournament(7, { commandId: savedStart().commandId, expectedVersion: 1 }),
  ).rejects.toThrow('timeout');
  expect(api.unknownStart(new Error())).toBe(true);
  http.post.mockResolvedValueOnce({ data: {} });
  await expect(
    api.startTournament(7, { commandId: savedStart().commandId, expectedVersion: 1 }),
  ).rejects.toThrow('INVALID_START_RESPONSE');
  expect(http.post).toHaveBeenCalledTimes(2);
});
it('rejects unsafe BIGINT shape, broken slots, duplicate entrants and wrong tournament', async () => {
  for (const mutate of [
    (v) => (v.tournamentId = 7),
    (v) => v.sources.pop(),
    (v) => (v.entrants[1] = v.entrants[0]),
    (v) => (v.sources[0].kind = 'Forged'),
  ]) {
    const v = savedStart();
    mutate(v);
    expect(() => api.validateStructure(v)).toThrow();
  }
  http.get.mockResolvedValue({ data: { ...savedStart(), tournamentId: '99' } });
  await expect(api.getStructure(7)).rejects.toThrow();
});
const inspection = {
  available: true,
  ready: true,
  tournamentId: '7',
  expectedVersion: '4',
  officialTeams: 3,
  initialMatches: 3,
  alreadyStarted: false,
  options: {
    fourTeams: 'Knockout',
    twelveTeams: 'ThreeGroups',
    tieBreaker: 'H2hFirst',
    hasFinal: false,
    hasThirdPlace: false,
  },
  blockers: [],
};
it('reads authoritative readiness as GET without a command or client authority', async () => {
  http.get.mockResolvedValue({ data: inspection });
  expect(await api.startReadiness(7)).toEqual(inspection);
  expect(http.get).toHaveBeenCalledExactlyOnceWith('/admin/tournaments/7/start-readiness');
  expect(http.post).not.toHaveBeenCalled();
});
it.each([
  { tournamentId: '8' },
  { ready: true, available: false },
  { expectedVersion: 4 },
  { expectedVersion: '9223372036854775807' },
  { officialTeams: 2 },
  { initialMatches: 0 },
  { blockers: ['RAW internal details'] },
  { options: null },
])('rejects incomplete/forged ready metadata %j', async (change) => {
  http.get.mockResolvedValue({ data: { ...inspection, ...change } });
  await expect(api.startReadiness(7)).rejects.toThrow();
  expect(http.post).not.toHaveBeenCalled();
});
it('keeps a domain blocker unavailable and localizes only safe reason codes', async () => {
  const blocked = {
    ...inspection,
    ready: false,
    expectedVersion: null,
    officialTeams: null,
    initialMatches: null,
    options: null,
    blockers: ['REGISTRATION_CLOSURE_REQUIRED'],
  };
  http.get.mockResolvedValue({ data: blocked });
  expect((await api.startReadiness(7)).ready).toBe(false);
  expect(api.startBlocker(blocked.blockers[0])).toContain('đóng đăng ký');
  expect(api.startBlocker('raw private details')).not.toContain('raw private details');
});
