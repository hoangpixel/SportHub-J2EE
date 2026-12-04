import { beforeEach, it, expect, vi } from 'vitest';
import client from '@/config/axiosClient';
import * as api from './tournamentResultV2Service';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const A = '00000000-0000-4000-8000-000000000099',
  R = '00000000-0000-4000-8000-000000000098';
const view = () => ({
  tournamentId: '4',
  matchId: '9',
  version: '3',
  status: 'IN_PROGRESS',
  stage: 'GROUP',
  homeEntryId: '901',
  awayEntryId: '902',
  lastCommandId: A,
  attestationCommandId: A,
});
beforeEach(() => vi.resetAllMocks());
it('reads committed competition projection through the selected authenticated Match scope', async () => {
  const data = {
    protocol: 'TOURNAMENT_RESULT_V1',
    tournamentId: '4',
    startCommandId: A,
    generationFingerprint: 'A'.repeat(64),
    groups: [],
    matches: [9, 10].map((id) => ({
      matchId: String(id),
      fixture: id - 8,
      round: 1,
      group: null,
      bronze: false,
      homeEntryId: null,
      awayEntryId: null,
      homeScore: null,
      awayScore: null,
      winnerEntryId: null,
      loserEntryId: null,
      matchStatus: 'CREATED',
      version: '1',
      lastCommandId: null,
      canRecord: false,
    })),
  };
  client.get.mockResolvedValue({ data });
  expect(await api.readCompetition('4', '9')).toEqual(data);
  expect(client.get.mock.calls[0][0]).toBe('/admin/tournaments/4/matches/9/competition-results-v2');
  expect(client.post).not.toHaveBeenCalled();
  client.get.mockResolvedValue({ data: { ...data, tournamentId: '5' } });
  await expect(api.readCompetition('4', '9')).rejects.toThrow();
});
it('uses exact V2 GET scope and validates persisted version and IDs', async () => {
  client.get.mockResolvedValue({ data: view() });
  expect(await api.readMatch('4', '9')).toEqual(view());
  expect(client.get).toHaveBeenCalledWith('/admin/tournaments/4/matches/9/result-v2', {
    timeout: 15000,
  });
  client.get.mockResolvedValue({ data: { ...view(), matchId: '10' } });
  await expect(api.readMatch('4', '9')).rejects.toThrow();
});
it('attests intentional zero with no authority fields and exact receipt', async () => {
  client.post.mockResolvedValue({
    data: {
      protocol: 'FAIR_PLAY_ATTEST_V1',
      commandId: A,
      matchId: '9',
      tournamentId: '4',
      version: '1',
      fingerprint: 'A'.repeat(64),
      auditFingerprint: 'B'.repeat(64),
      finalizedAt: '2026-11-30T01:00:00.123456Z',
    },
  });
  await api.attest('4', '9', {
    commandId: A,
    expectedVersion: '3',
    homeFairPlay: 0,
    awayFairPlay: -2,
    actor: 999,
  });
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/admin/tournaments/4/matches/9/fair-play-attestation',
    { commandId: A, expectedVersion: '3', homeFairPlay: 0, awayFairPlay: -2 },
    { timeout: 15000 },
  );
});
it('rejects omitted positive totals and malformed returned receipts without retry', async () => {
  for (const value of [undefined, 1])
    await expect(
      api.attest('4', '9', {
        commandId: A,
        expectedVersion: '3',
        homeFairPlay: value,
        awayFairPlay: 0,
      }),
    ).rejects.toThrow();
  expect(client.post).not.toHaveBeenCalled();
  client.post.mockResolvedValue({ data: {} });
  await expect(
    api.attest('4', '9', { commandId: A, expectedVersion: '3', homeFairPlay: 0, awayFairPlay: 0 }),
  ).rejects.toThrow();
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('validates real frozen roster IDs and rejects duplicates or unsafe BIGINT', async () => {
  client.get.mockResolvedValue({ data: [7, 8] });
  expect(await api.frozenPlayers('901')).toEqual(['7', '8']);
  for (const data of [[7, 7], [9007199254740992], []]) {
    client.get.mockResolvedValue({ data });
    await expect(api.frozenPlayers('901')).rejects.toThrow();
  }
  expect(() => api.serverId('9223372036854775808')).toThrow();
});
it('submits actual selected users with a separate ID, version and no Elo or fair-play inputs', async () => {
  client.post.mockResolvedValue({
    data: {
      protocol: 'TOURNAMENT_MATCH_V2',
      commandId: R,
      tournamentId: '4',
      matchId: '9',
      version: '4',
      fingerprint: 'A'.repeat(64),
      generationFingerprint: 'B'.repeat(64),
      startCommandId: A,
    },
  });
  await api.record(
    '4',
    '9',
    {
      commandId: R,
      expectedVersion: '3',
      homeScore: 0,
      awayScore: 0,
      team1Players: ['7'],
      team2Players: ['8'],
      actor: 1,
      homeFairPlay: -9,
    },
    view(),
    ['7'],
    ['8'],
  );
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/admin/tournaments/4/matches/9/result-v2',
    {
      commandId: R,
      expectedVersion: '3',
      homeScore: 0,
      awayScore: 0,
      team1Players: ['7'],
      team2Players: ['8'],
    },
    { timeout: 15000 },
  );
});
it('GROUP draw works, KO tie and forged/repeated players never post', async () => {
  const c = {
    commandId: R,
    expectedVersion: '3',
    homeScore: 1,
    awayScore: 1,
    team1Players: ['7'],
    team2Players: ['8'],
  };
  await expect(
    api.record('4', '9', c, { ...view(), stage: 'KNOCKOUT' }, ['7'], ['8']),
  ).rejects.toThrow();
  for (const players of [['99'], ['7', '7'], []])
    expect(() => api.selectedPlayers(players, ['8'], ['7'], ['8'])).toThrow();
  expect(() => api.selectedPlayers(['7'], ['7'], ['7'], ['7'])).toThrow();
  expect(client.post).not.toHaveBeenCalled();
});
it('never reuses attestation ID or stale version or absent report', async () => {
  const c = {
    commandId: R,
    expectedVersion: '3',
    homeScore: 2,
    awayScore: 1,
    team1Players: ['7'],
    team2Players: ['8'],
  };
  for (const [command, v] of [
    [{ ...c, commandId: A }, view()],
    [{ ...c, expectedVersion: '2' }, view()],
    [c, { ...view(), attestationCommandId: null }],
  ])
    await expect(api.record('4', '9', command, v, ['7'], ['8'])).rejects.toThrow();
  expect(client.post).not.toHaveBeenCalled();
});
it.each([400, 401, 403, 404, 409, 500, 503])(
  'propagates %s once without replay and gives safe message',
  async (status) => {
    const error = { response: { status } };
    client.post.mockRejectedValue(error);
    await expect(
      api.attest('4', '9', {
        commandId: A,
        expectedVersion: '3',
        homeFairPlay: 0,
        awayFairPlay: 0,
      }),
    ).rejects.toBe(error);
    expect(client.post).toHaveBeenCalledTimes(1);
    expect(api.errorMessage(error)).toBeTruthy();
    expect(api.unknownOutcome(error)).toBe(status >= 500);
  },
);
it('preserves version strings above JS safe precision and fails on timeout without replay', async () => {
  client.post.mockRejectedValue(Error('timeout'));
  await expect(
    api.attest('4', '9', {
      commandId: A,
      expectedVersion: '9007199254740993',
      homeFairPlay: 0,
      awayFairPlay: 0,
    }),
  ).rejects.toThrow();
  expect(client.post.mock.calls[0][1].expectedVersion).toBe('9007199254740993');
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('fixture metadata is scoped to actual Match and pages use real totals', async () => {
  const page = {
    number: 0,
    size: 20,
    totalElements: 21,
    totalPages: 2,
    content: [
      {
        id: 9,
        tournamentId: 4,
        status: 'IN_PROGRESS',
        team1TournamentTeamId: 901,
        team2TournamentTeamId: 902,
        team1Name: 'Home',
        team2Name: 'Away',
      },
    ],
  };
  client.get.mockResolvedValue({ data: page });
  const result = await api.fixtures('4');
  expect(result.totalElements).toBe(21);
  expect(result.content[0].id).toBe('9');
  client.get.mockResolvedValue({
    data: { ...page, content: [{ ...page.content[0], tournamentId: 5 }] },
  });
  await expect(api.fixtures('4')).rejects.toThrow();
});

it('loads approved player names without changing ID membership or exposing other profile fields', async () => {
  client.get.mockResolvedValue({
    data: [{ userId: '7', fullName: 'Nguyễn Minh An', email: 'private@example.test' }],
  });
  expect(await api.frozenPlayerDetails('901')).toEqual([
    { userId: '7', fullName: 'Nguyễn Minh An' },
  ]);
  expect(client.get.mock.calls[0][0]).toBe('/staff/matches/roster/901/players');
  client.get.mockResolvedValue({ data: [{ userId: '7', fullName: '' }] });
  await expect(api.frozenPlayerDetails('901')).rejects.toThrow();
});
