import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import * as service from './tournamentManagementService';
vi.mock('@/config/axiosClient', () => ({
  default: {
    get: vi.fn(),
    post: vi.fn(),
    put: vi.fn(),
  },
}));
const row = {
  id: 7,
  name: 'Cup',
  sportId: 1,
  status: 'UPCOMING',
  version: 1,
};
beforeEach(() => vi.resetAllMocks());
it.each(['ACTIVE_SEASON_REQUIRED', 'TOURNAMENT_OUTSIDE_SEASON', 'SPORT_DURATION_NOT_CONFIGURED'])(
  'shows server conflict %s without POST retry',
  (reason) => {
    expect(
      service.tournamentError({ response: { status: 409, data: { message: reason } } }, true),
    ).toContain(reason);
    expect(api.post).not.toHaveBeenCalled();
  },
);
it('reads exact paginated paths and validates server identifiers', async () => {
  api.get
    .mockResolvedValueOnce({
      data: {
        content: [row],
        number: 1,
        totalPages: 2,
        totalElements: 6,
      },
    })
    .mockResolvedValueOnce({
      data: row,
    });
  expect(
    (
      await service.listTournaments({
        page: 1,
        size: 5,
      })
    ).totalElements,
  ).toBe(6);
  expect(api.get).toHaveBeenNthCalledWith(1, '/admin/tournaments', {
    params: {
      page: 1,
      size: 5,
    },
  });
  await service.getTournament(7);
  expect(api.get).toHaveBeenLastCalledWith('/admin/tournaments/7');
  api.get.mockResolvedValueOnce({
    data: {
      ...row,
      id: 9007199254740992,
    },
  });
  await expect(service.getTournament(7)).rejects.toThrow('INVALID_SERVER_RESPONSE');
});
it('writes whitelisted business fields with stable command and version only', async () => {
  api.post.mockResolvedValue({
    data: row,
  });
  api.put.mockResolvedValue({
    data: row,
  });
  await service.createTournament(
    {
      name: 'Cup',
      ownerUserId: 999,
      actorUserId: 999,
      seasonId: 999,
      matchDurationMinutes: 90,
    },
    'command',
  );
  const request = api.post.mock.calls[0][1];
  expect(request.commandId).toBe('command');
  for (const field of ['ownerUserId', 'actorUserId', 'seasonId', 'matchDurationMinutes'])
    expect(request.tournament).not.toHaveProperty(field);
  await service.updateTournament(
    7,
    {
      name: 'Cup',
    },
    2,
    'edit',
  );
  expect(api.put.mock.calls[0][1].expectedVersion).toBe(2);
  await service.cancelTournament(7, 'Reason', 2, 'cancel');
  expect(api.post).toHaveBeenLastCalledWith('/admin/tournaments/7/cancel', {
    reason: 'Reason',
    expectedVersion: 2,
    commandId: 'cancel',
  });
});
it.each([400, 401, 403, 404, 409, 503])('handles %i without leaking backend messages', (status) => {
  const error = {
    response: {
      status,
      data: {
        message: 'secret SQL',
      },
    },
  };
  expect(service.tournamentError(error, true)).not.toContain('secret SQL');
  expect(service.uncertainTournamentWrite(error)).toBe(false);
});
it('does not retry an unknown write and rejects malformed successful response', async () => {
  api.post.mockRejectedValueOnce(Error('timeout'));
  await expect(service.createTournament({}, 'one')).rejects.toThrow();
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(service.uncertainTournamentWrite(Error())).toBe(true);
  api.post.mockResolvedValueOnce({
    data: null,
  });
  await expect(service.createTournament({}, 'two')).rejects.toThrow('INVALID_SERVER_RESPONSE');
  expect(api.post).toHaveBeenCalledTimes(2);
});
it('preview uses explicit sample entrants independently of capacity', async () => {
  const result = {
    source: 'HYPOTHETICAL',
    plan: {
      groups: [],
    },
    qualificationExample: [],
    totalMatches: 3,
  };
  api.post.mockResolvedValue({
    data: result,
  });
  const entrants = [1, 2, 3].map((id, index) => ({ id, seed: index, drawLot: index }));
  await service.previewTournament(
    {
      sportId: 1,
      maxTeams: 8,
      options: {},
    },
    entrants,
  );
  expect(api.post.mock.calls[0][1]).toMatchObject({
    maxTeams: 8,
    entrants,
  });
});

it('location payload carries identities only and leaves legacy requests unchanged', async () => {
  api.post.mockResolvedValue({ data: row });
  await service.createTournament(
    {
      name: 'Cup',
      location: {
        venueId: 41,
        defaultCourtId: null,
        ownerId: 999,
        venueName: 'Forged',
        defaultCourtSupported: true,
      },
    },
    'command',
  );
  expect(api.post.mock.calls[0][1].tournament.location).toEqual({
    venueId: 41,
    defaultCourtId: null,
  });
  expect(service.tournamentInput({ name: 'Legacy' }).location).toBeUndefined();
});

it('reports Venue/Court constraints without claiming V6 is absent or leaking internal errors', () => {
  expect(
    service.tournamentError(
      {
        response: { status: 503, data: { message: 'DEFAULT_COURT_REQUIRES_REVIEWED_V7_ROLLOUT' } },
      },
      true,
    ),
  ).toContain('Sân mặc định cần V7');
  expect(
    service.tournamentError(
      { response: { status: 409, data: { message: 'TOURNAMENT_LOCATION_UNAVAILABLE' } } },
      true,
    ),
  ).toContain('không còn khả dụng');
});
