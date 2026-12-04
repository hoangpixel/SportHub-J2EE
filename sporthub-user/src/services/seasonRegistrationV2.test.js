import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import * as service from './seasonRegistrationV2';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const id = '20d08858-a0a9-4d8c-bd0c-8beecf88fa4a';
const receipt = {
  protocol: 'SEASON_REGISTRATION_V2',
  commandId: id,
  operation: 'SUBMIT',
  fingerprint: 'A'.repeat(64),
  auditId: id,
  registrationId: '3',
  tournamentId: '7',
  teamId: '4',
  seasonId: '9',
  previousStatus: null,
  status: 'PENDING',
  expectedVersion: '0',
  version: '1',
  nominationVersion: '1',
  occurredAt: '2026-11-29T00:00:00Z',
  reason: null,
  rosterFingerprint: null,
  frozenPlayers: [],
};
beforeEach(() => vi.resetAllMocks());
it('uses new namespace and whitelists server-owned authority out of POST', async () => {
  api.post.mockResolvedValue({ data: receipt });
  await expect(
    service.submitNomination('7', {
      commandId: id,
      teamId: '4',
      memberUserIds: ['9007199254740993'],
      actorUserId: 1,
      seasonId: 99,
    }),
  ).resolves.toEqual(receipt);
  expect(api.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/7/registrations',
    { commandId: id, teamId: '4', memberUserIds: ['9007199254740993'] },
    { timeout: 15000 },
  );
});
it('rejects unsafe numeric BIGINT while preserving decimal strings', () => {
  expect(() => service.workflowId(9007199254740993)).toThrow();
  expect(service.workflowId('9007199254740993')).toBe('9007199254740993');
  expect(() => service.workflowId('9223372036854775808')).toThrow();
});
it('never repeats an uncertain POST', async () => {
  const e = Error('timeout');
  api.post.mockRejectedValue(e);
  await expect(
    service.submitNomination(7, { commandId: id, teamId: 4, memberUserIds: [8] }),
  ).rejects.toBe(e);
  expect(service.workflowUnknown(e)).toBe(true);
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('503 is unavailable, not fabricated success or unknown', async () => {
  const e = { response: { status: 503 } };
  api.post.mockRejectedValue(e);
  await expect(
    service.submitNomination(7, { commandId: id, teamId: 4, memberUserIds: [8] }),
  ).rejects.toBe(e);
  expect(service.workflowUnknown(e)).toBe(false);
  expect(service.workflowError(e)).toMatch(/chưa được phê duyệt/);
});
it('rejects freeze-at-submit and wrong-receipt payloads', async () => {
  api.post.mockResolvedValue({ data: { ...receipt, frozenPlayers: [{ userId: '8' }] } });
  await expect(
    service.submitNomination(7, { commandId: id, teamId: 4, memberUserIds: [8] }),
  ).rejects.toMatchObject({ outcomeUnknown: true });
  api.post.mockResolvedValue({ data: { ...receipt, teamId: '99' } });
  await expect(
    service.submitNomination(7, { commandId: id, teamId: 4, memberUserIds: [8] }),
  ).rejects.toMatchObject({ outcomeUnknown: true });
});
it('reject requires meaningful reason before any mutation', async () => {
  await expect(
    service.reviewRegistration(7, { id: '3', version: '1' }, 'REJECT', id, ' '),
  ).rejects.toThrow();
  expect(api.post).not.toHaveBeenCalled();
});
it('approval preserves negative Rank and explicit unranked nulls', async () => {
  const approved = {
    ...receipt,
    operation: 'APPROVE',
    previousStatus: 'PENDING',
    status: 'APPROVED',
    expectedVersion: '1',
    version: '2',
    rosterFingerprint: 'B'.repeat(64),
    frozenPlayers: [
      {
        userId: '8',
        membershipId: '5',
        generation: '2',
        ranked: true,
        rankId: '11',
        enrollmentId: '12',
        rating: -351,
        tier: 'IRON',
      },
    ],
  };
  api.post.mockResolvedValue({ data: approved });
  expect(
    (await service.reviewRegistration(7, { id: '3', version: '1' }, 'APPROVE', id)).frozenPlayers[0]
      .rating,
  ).toBe(-351);
  expect(api.post.mock.calls[0][1]).toEqual({ commandId: id, expectedVersion: '1' });
});
it('capability false is a valid truthful response', async () => {
  api.get.mockResolvedValue({
    data: { protocol: 'SEASON_REGISTRATION_V2', available: false, reason: 'NOT_READY' },
  });
  expect((await service.capabilities()).available).toBe(false);
});
it('does not reinterpret historical V1 receipts', async () => {
  api.post.mockResolvedValue({ data: { ...receipt, protocol: 'SUBMIT_V1' } });
  await expect(
    service.submitNomination(7, { commandId: id, teamId: 4, memberUserIds: [8] }),
  ).rejects.toMatchObject({ outcomeUnknown: true });
});
it('rejection uses exact optimistic version and no nomination replacement', async () => {
  api.post.mockResolvedValue({
    data: {
      ...receipt,
      operation: 'REJECT',
      status: 'REJECTED',
      previousStatus: 'PENDING',
      expectedVersion: '1',
      version: '2',
      reason: 'Roster incomplete',
    },
  });
  await service.reviewRegistration(7, { id: '3', version: '1' }, 'REJECT', id, 'Roster incomplete');
  expect(api.post.mock.calls[0][1]).toEqual({
    commandId: id,
    expectedVersion: '1',
    reason: 'Roster incomplete',
  });
});

it('close-registration command has durable scoped receipt and no retry', async () => {
  api.post.mockResolvedValue({
    data: {
      protocol: 'SEASON_REGISTRATION_V2',
      commandId: id,
      fingerprint: 'C'.repeat(64),
      tournamentId: '7',
      seasonId: '9',
      version: '2',
      occurredAt: '2026-11-29T00:00:00Z',
    },
  });
  await service.closeTournamentRegistration('7', '1', id);
  expect(api.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/7/registration-close',
    { commandId: id, expectedVersion: '1' },
    { timeout: 15000 },
  );
});
