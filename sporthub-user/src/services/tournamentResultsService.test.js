import { beforeEach, describe, it, expect, vi } from 'vitest';
import api from '@/config/axiosClient';
import * as service from './tournamentResultsService';
import { resultView, resultCommand } from '@/test/fixtures/tournamentResults';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
beforeEach(() => vi.resetAllMocks());
it('reads only persisted tournament scope and validates shape', async () => {
  api.get.mockResolvedValue({ data: resultView() });
  expect((await service.readResults('7')).matches[0].matchId).toBe('1001');
  expect(api.get).toHaveBeenCalledWith('/admin/tournaments/7/results');
  api.get.mockResolvedValue({ data: { ...resultView(), tournamentId: '8' } });
  await expect(service.readResults('7')).rejects.toThrow();
});
it('whitelists score command and preserves original UUID/version with no actor/team/Elo', async () => {
  const v = resultView();
  api.post.mockResolvedValue({
    data: {
      ...v,
      commandId: resultCommand,
      fingerprint: 'A'.repeat(64),
      matchId: '1001',
      version: '2',
    },
  });
  await service.recordResult('7', '1001', {
    commandId: resultCommand,
    expectedVersion: '1',
    homeScore: 2,
    awayScore: 1,
    actorUserId: 99,
    winner: 999,
    rating: 3000,
  });
  expect(api.post).toHaveBeenCalledExactlyOnceWith('/admin/tournaments/7/matches/1001/result', {
    commandId: resultCommand,
    expectedVersion: '1',
    homeScore: 2,
    awayScore: 1,
  });
});
it('rejects malformed/empty/duplicate/scored status and unsafe numeric identities', () => {
  for (const mutate of [
    (v) => (v.matches = []),
    (v) => v.matches.push(v.matches[0]),
    (v) => (v.matches[0].matchId = 9007199254740992),
    (v) => (v.matches[0].homeScore = 1),
    (v) => (v.groups[0].rows[0].points = 99),
  ]) {
    const v = resultView();
    mutate(v);
    expect(() => service.validateResults(v)).toThrow();
  }
});
it.each([403, 409, 503])('propagates %s without retry or invented success', async (status) => {
  api.post.mockRejectedValue({ response: { status } });
  await expect(
    service.recordResult('7', '1001', {
      commandId: resultCommand,
      expectedVersion: '1',
      homeScore: 2,
      awayScore: 1,
    }),
  ).rejects.toEqual({ response: { status } });
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(service.resultError({ response: { status } })).toBeTruthy();
});
it('timeout remains unknown and is never retried', async () => {
  const e = Error('timeout');
  api.post.mockRejectedValue(e);
  await expect(
    service.recordResult('7', '1001', {
      commandId: resultCommand,
      expectedVersion: '1',
      homeScore: 2,
      awayScore: 1,
    }),
  ).rejects.toBe(e);
  expect(service.uncertain(e)).toBe(true);
  expect(service.uncertain({ response: { status: 503 } })).toBe(true);
  expect(api.post).toHaveBeenCalledTimes(1);
});
