import { beforeEach, expect, it, vi } from 'vitest';
import axiosClient from '@/config/axiosClient';
import {
  membershipCommand,
  submitTournamentRegistration,
  approveTournamentRegistration,
  teamTournamentError,
} from './teamTournamentService';

vi.mock('@/config/axiosClient', () => ({ default: { post: vi.fn() } }));
const command = {
  commandId: 'aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee',
  invitationGeneration: 1,
  expectedVersion: 2,
  reason: ' original ',
};
beforeEach(() => vi.resetAllMocks());

it('sends each membership route with only the exact immutable command payload', async () => {
  for (const operation of ['invite', 'accept', 'decline', 'cancel', 'leave', 'remove']) {
    const receipt = { auditId: 8, commandId: command.commandId };
    axiosClient.post.mockResolvedValueOnce({ data: receipt });
    expect(
      await membershipCommand(operation, 11, 22, {
        ...command,
        actorUserId: 999,
        permissions: ['ADMIN'],
        rating: 100,
      }),
    ).toBe(receipt);
    expect(axiosClient.post).toHaveBeenLastCalledWith(
      `/teams/11/memberships/22/${operation}`,
      command,
    );
  }
});

it('uses tournament entry ID for approval and never sends actor/rating/grant facts', async () => {
  axiosClient.post.mockRejectedValue({ response: { status: 503 } });
  await expect(
    submitTournamentRegistration(4, {
      commandId: 'a8d5650d-a343-426d-b0af-af19e1a6bd1b',
      teamId: 2,
      memberUserIds: [8, 5],
      actorUserId: 999,
    }),
  ).rejects.toEqual({ response: { status: 503 } });
  expect(axiosClient.post).toHaveBeenLastCalledWith(
    '/tournaments/4/registrations',
    { commandId: 'a8d5650d-a343-426d-b0af-af19e1a6bd1b', teamId: 2, memberUserIds: [8, 5] },
    { timeout: 15000 },
  );
  await expect(
    approveTournamentRegistration(4, 7, {
      commandId: 'a8d5650d-a343-426d-b0af-af19e1a6bd1b',
      expectedVersion: 1,
      actorUserId: 999,
    }),
  ).rejects.toEqual({ response: { status: 503 } });
  expect(axiosClient.post).toHaveBeenLastCalledWith(
    '/tournaments/4/registrations/7/approve',
    { commandId: 'a8d5650d-a343-426d-b0af-af19e1a6bd1b', expectedVersion: 1 },
    { timeout: 15000 },
  );
});

it.each([400, 401, 403, 404, 409, 503, 500])(
  'rejects %s without generating success, cache state or automatic retries',
  async (status) => {
    const error = { response: { status, data: { message: 'secret SQL password' } } };
    axiosClient.post.mockRejectedValueOnce(error);
    await expect(membershipCommand('invite', 11, 22, command)).rejects.toBe(error);
    expect(axiosClient.post).toHaveBeenCalledTimes(1);
    expect(teamTournamentError(error)).not.toContain('secret SQL password');
    expect(teamTournamentError(error).length).toBeGreaterThan(20);
    if (status === 503) expect(teamTournamentError(error)).toContain('chưa khả dụng');
  },
);

it('rejects empty or unrelated membership receipts instead of fabricating success', async () => {
  for (const data of [null, {}, { auditId: 8, commandId: 'other' }]) {
    axiosClient.post.mockResolvedValueOnce({ data });
    await expect(membershipCommand('accept', 11, 22, command)).rejects.toThrow('biên nhận');
  }
});

it('rejects unsupported operations and invalid server IDs without HTTP calls', async () => {
  await expect(membershipCommand('promote-admin', 11, 22, command)).rejects.toThrow();
  await expect(
    membershipCommand('invite', Number.MAX_SAFE_INTEGER + 1, 22, command),
  ).rejects.toThrow();
  await expect(approveTournamentRegistration(0, 7, { expectedVersion: 1 })).rejects.toThrow();
  expect(axiosClient.post).not.toHaveBeenCalled();
});

it('keeps network/unknown results uncertain and does not suggest a blind retry', () => {
  expect(teamTournamentError(new Error('internal details'))).toContain('Không tự gửi lại');
});
