import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import * as service from './tournamentRegistrationService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const commandId = 'a8d5650d-a343-426d-b0af-af19e1a6bd1b';
const submit = {
  contractVersion: 'SUBMIT_V1',
  auditId: '1',
  commandId,
  event: 'SUBMIT',
  commandFingerprint: 'A'.repeat(64),
  entryId: '7',
  tournamentId: '4',
  teamId: '2',
  sportId: '1',
  actorUserId: '9',
  registrationStatusAtSubmission: 'PENDING',
  registrationVersionAtSubmission: '1',
  captureState: 'FROZEN',
  capturedAt: '2027-01-01T00:00:00.000000Z',
  memberCount: 1,
  members: [
    {
      userId: '8',
      membershipId: '11',
      membershipGeneration: '1',
      ratingPointsSnapshot: -300,
      rankTierSnapshot: 'IRON',
    },
  ],
};
beforeEach(() => vi.resetAllMocks());
it('MOCK contract sends only reviewed command fields and returns original validated receipt', async () => {
  api.post.mockResolvedValue({ data: submit });
  expect(
    await service.submitRegistration('4', {
      commandId,
      teamId: 2,
      memberUserIds: [8],
      actorUserId: 999,
      rating: 100,
    }),
  ).toBe(submit);
  expect(api.post).toHaveBeenCalledWith(
    '/tournaments/4/registrations',
    { commandId, teamId: 2, memberUserIds: [8] },
    { timeout: 15000 },
  );
});
it('MOCK approval uses entry ID, expected version and original submission receipt without recapture', async () => {
  const data = {
    contractVersion: 'APPROVE_V1',
    auditId: '2',
    commandId: 'b8d5650d-a343-426d-b0af-af19e1a6bd1b',
    event: 'APPROVE',
    commandFingerprint: 'B'.repeat(64),
    captureFingerprint: 'C'.repeat(64),
    entryId: '7',
    tournamentId: '4',
    teamId: '2',
    sportId: '1',
    actorUserId: '9',
    previousStatus: 'PENDING',
    newStatus: 'APPROVED',
    expectedVersion: '1',
    newVersion: '2',
    approvedAt: submit.capturedAt,
    submission: submit,
  };
  api.post.mockResolvedValue({ data });
  expect(
    await service.approveRegistration('4', '7', {
      commandId: data.commandId,
      expectedVersion: 1,
      actorUserId: 999,
    }),
  ).toBe(data);
  expect(api.post).toHaveBeenCalledWith(
    '/tournaments/4/registrations/7/approve',
    { commandId: data.commandId, expectedVersion: 1 },
    { timeout: 15000 },
  );
});
it.each([null, {}, { ...submit, teamId: '3' }, { ...submit, members: [] }])(
  'empty or inconsistent 2xx is uncertain, never fake success',
  async (data) => {
    api.post.mockResolvedValue({ data });
    await expect(
      service.submitRegistration(4, { commandId, teamId: 2, memberUserIds: [8] }),
    ).rejects.toMatchObject({ outcomeUnknown: true });
    expect(api.post).toHaveBeenCalledTimes(1);
  },
);
it.each([400, 401, 403, 404, 409, 503, 500])(
  'HTTP %i is sanitized and never automatically retried',
  async (status) => {
    const e = { response: { status, data: { message: 'private SQL secret' } } };
    api.post.mockRejectedValue(e);
    await expect(
      service.submitRegistration(4, { commandId, teamId: 2, memberUserIds: [8] }),
    ).rejects.toBe(e);
    expect(api.post).toHaveBeenCalledTimes(1);
    expect(service.registrationError(e)).not.toContain('private SQL secret');
    expect(service.registrationUnknown(e)).toBe(status === 500);
  },
);
it('unsafe numeric IDs, duplicate players, noncanonical command and wrong approval version never POST', async () => {
  for (const request of [
    { commandId, teamId: 2, memberUserIds: [8, 8] },
    { commandId: commandId.toUpperCase(), teamId: 2, memberUserIds: [8] },
    { commandId, teamId: Number.MAX_SAFE_INTEGER + 1, memberUserIds: [8] },
  ])
    await expect(service.submitRegistration(4, request)).rejects.toThrow();
  await expect(
    service.approveRegistration(4, 7, { commandId, expectedVersion: 2 }),
  ).rejects.toThrow();
  expect(api.post).not.toHaveBeenCalled();
});
it('network timeout remains unknown without automatic replay', async () => {
  const e = Object.assign(Error('timeout'), { code: 'ECONNABORTED' });
  api.post.mockRejectedValue(e);
  await expect(service.approveRegistration(4, 7, { commandId, expectedVersion: 1 })).rejects.toBe(
    e,
  );
  expect(service.registrationUnknown(e)).toBe(true);
  expect(api.post).toHaveBeenCalledTimes(1);
});
