import { beforeEach, expect, it, vi } from 'vitest';
import axios from '@/config/axiosClient';
import {
  getMembers,
  getInvitations,
  getJoinedTeams,
  lookupInvitee,
  executeMembership,
  newMembershipIntent,
  membershipUnknown,
  membershipError,
} from './teamMembershipService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const row = {
  membershipId: 7,
  teamId: 3,
  userId: 2,
  username: 'member',
  displayName: 'Thành viên thật',
  teamName: 'Đội thật',
  sportName: 'Bóng đá',
  teamStatus: 'ACTIVE',
  logoUrl: null,
  status: 'INVITED',
  invitationGeneration: 1,
  version: 1,
};
const page = { content: [row], number: 0, totalElements: 1, totalPages: 1 };
beforeEach(() => vi.clearAllMocks());
it('reads persisted paginated directory with exact Team scope and no invented count', async () => {
  axios.get.mockResolvedValue({
    data: { members: page, actorUserId: 1, ownerUserId: 1, teamActive: true },
  });
  expect((await getMembers(3)).members.content[0]).toEqual(row);
  expect(axios.get).toHaveBeenCalledWith(
    '/teams/3/members',
    expect.objectContaining({ params: { page: 0, size: 20 } }),
  );
  axios.get.mockResolvedValue({
    data: {
      members: { ...page, content: [{ ...row, teamId: 9 }] },
      actorUserId: 1,
      ownerUserId: 1,
      teamActive: true,
    },
  });
  await expect(getMembers(3)).rejects.toThrow('INVALID_MEMBERSHIP_RESPONSE');
});
it('inbox reads actual invitations and rejects fabricated or corrupt statuses', async () => {
  axios.get.mockResolvedValue({ data: page });
  expect((await getInvitations()).content[0].status).toBe('INVITED');
  axios.get.mockResolvedValue({ data: { ...page, content: [{ ...row, status: 'ACTIVE' }] } });
  await expect(getInvitations()).rejects.toThrow();
});
it('joined list uses separate gated read and rejects duplicate server identities', async () => {
  const data = {
    ...page,
    content: [{ id: 3, name: 'Đội thật', sportName: 'Sport', status: 'ACTIVE' }],
  };
  axios.get.mockResolvedValue({ data });
  expect((await getJoinedTeams()).content[0].id).toBe(3);
  axios.get.mockResolvedValue({
    data: { ...data, totalElements: 2, content: [...data.content, ...data.content] },
  });
  await expect(getJoinedTeams()).rejects.toThrow();
});
it('exact email lookup carries no actor or role and returns real retry preconditions', async () => {
  axios.post.mockResolvedValue({
    data: {
      userId: 2,
      username: 'member',
      displayName: 'Tên thật',
      status: 'REMOVED',
      invitationGeneration: 1,
      expectedVersion: 3,
    },
  });
  expect((await lookupInvitee(3, 'person@example.invalid')).expectedVersion).toBe(3);
  expect(axios.post).toHaveBeenCalledWith(
    '/teams/3/membership-invitee',
    { email: 'person@example.invalid' },
    expect.any(Object),
  );
});
it('invite sends immutable command and validates committed receipt scope, no automatic replay', async () => {
  const subject = { userId: 2, invitationGeneration: 0, expectedVersion: 0 };
  const intent = newMembershipIntent('invite', 3, subject);
  axios.post.mockResolvedValue({
    data: {
      auditId: 8,
      membershipId: 7,
      actorUserId: 1,
      teamId: 3,
      userId: 2,
      commandId: intent.request.commandId,
      status: 'INVITED',
      invitationGeneration: 1,
      version: 1,
    },
  });
  expect((await executeMembership(intent)).auditId).toBe(8);
  expect(axios.post).toHaveBeenCalledTimes(1);
  expect(axios.post).toHaveBeenCalledWith(
    '/teams/3/memberships/2/invite',
    intent.request,
    expect.any(Object),
  );
});
it('remove whitelists payload, requires original server versions and rejects fake 2xx', async () => {
  const intent = newMembershipIntent(
    'remove',
    3,
    { ...row, status: 'ACTIVE', version: 2 },
    'Lý do',
  );
  axios.post.mockResolvedValue({ data: {} });
  let failure;
  try {
    await executeMembership(intent);
  } catch (e) {
    failure = e;
  }
  expect(membershipUnknown(failure)).toBe(true);
  expect(axios.post).toHaveBeenCalledTimes(1);
  expect(intent.request).toMatchObject({
    expectedVersion: 2,
    invitationGeneration: 1,
    reason: 'Lý do',
  });
});
it('403/503/timeouts have safe feedback and never create success or retry', async () => {
  for (const status of [403, 503]) {
    const e = { response: { status, data: { message: 'MEMBERSHIP_RUNTIME_NOT_READY' } } };
    axios.post.mockRejectedValueOnce(e);
    await expect(
      executeMembership(
        newMembershipIntent('invite', 3, {
          userId: 2,
          invitationGeneration: 0,
          expectedVersion: 0,
        }),
      ),
    ).rejects.toEqual(e);
    expect(membershipError(e)).not.toContain('SQL');
  }
  const timeout = { code: 'ECONNABORTED' };
  axios.post.mockRejectedValueOnce(timeout);
  await expect(
    executeMembership(
      newMembershipIntent('invite', 3, { userId: 2, invitationGeneration: 0, expectedVersion: 0 }),
    ),
  ).rejects.toEqual(timeout);
  expect(membershipUnknown(timeout)).toBe(true);
  expect(axios.post).toHaveBeenCalledTimes(3);
});

it('owner invite then invitee accept uses original committed IDs and refreshes actual server state', async () => {
  const candidate = {
    userId: 1,
    username: 'user02',
    displayName: 'User two',
    status: null,
    invitationGeneration: 0,
    expectedVersion: 0,
  };
  axios.post.mockResolvedValueOnce({ data: candidate });
  expect(await lookupInvitee(2, 'user02@example.com')).toEqual(candidate);
  const invite = newMembershipIntent('invite', 2, candidate);
  const invited = {
    auditId: 10,
    membershipId: 9,
    actorUserId: 2,
    teamId: 2,
    userId: 1,
    commandId: invite.request.commandId,
    status: 'INVITED',
    invitationGeneration: 1,
    version: 1,
  };
  axios.post.mockResolvedValueOnce({ data: invited });
  expect(await executeMembership(invite)).toEqual(invited);
  const entry = {
    ...row,
    membershipId: 9,
    teamId: 2,
    userId: 1,
    username: 'user02',
    status: 'INVITED',
  };
  axios.get.mockResolvedValueOnce({
    data: { content: [entry], number: 0, totalElements: 1, totalPages: 1 },
  });
  const inbox = await getInvitations();
  const accept = newMembershipIntent('accept', 2, inbox.content[0]);
  expect(accept.request).toMatchObject({ invitationGeneration: 1, expectedVersion: 1 });
  const accepted = {
    ...invited,
    auditId: 11,
    actorUserId: 1,
    commandId: accept.request.commandId,
    status: 'ACTIVE',
    version: 2,
  };
  axios.post.mockResolvedValueOnce({ data: accepted });
  expect(await executeMembership(accept)).toEqual(accepted);
  const directory = {
    actorUserId: 2,
    ownerUserId: 2,
    teamActive: true,
    members: {
      content: [{ ...entry, status: 'ACTIVE', version: 2 }],
      number: 0,
      totalElements: 1,
      totalPages: 1,
    },
  };
  axios.get.mockResolvedValue({ data: directory });
  expect((await getMembers(2)).members.content[0].status).toBe('ACTIVE');
  expect((await getMembers(2)).members.content[0].version).toBe(2);
  expect(axios.post).toHaveBeenCalledTimes(3);
  expect(axios.post.mock.calls[1][0]).toBe('/teams/2/memberships/1/invite');
  expect(axios.post.mock.calls[2][0]).toBe('/teams/2/memberships/1/accept');

});
it('500 invite is unknown and never silently replayed or interpreted as permission failure', async () => {
  const intent = newMembershipIntent('invite', 2, {
    userId: 1,
    invitationGeneration: 0,
    expectedVersion: 0,
  });
  const failure = { response: { status: 500, data: { message: 'MEMBERSHIP_REQUEST_FAILED' } } };
  axios.post.mockRejectedValueOnce(failure);
  await expect(executeMembership(intent)).rejects.toBe(failure);
  expect(membershipUnknown(failure)).toBe(true);
  expect(axios.post).toHaveBeenCalledTimes(1);
});
