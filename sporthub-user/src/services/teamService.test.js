import { beforeEach, expect, it, vi } from 'vitest';
import axiosClient from '@/config/axiosClient';
import {
  getOwnTeams,
  getTeam,
  getTeamSports,
  createTeam,
  updateTeam,
  uncertainTeamMutation,
  teamApiError,
} from './teamService';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn(), put: vi.fn() } }));
const team = {
  id: 78,
  sportId: 3,
  ownerUserId: 42,
  sportName: 'Tennis',
  name: 'Server Team',
  status: 'ACTIVE',
  description: null,
  logoUrl: null,
  createdAt: null,
  updatedAt: null,
};
beforeEach(() => vi.resetAllMocks());

it('reads only own paged teams and selected real ID using the existing Axios client', async () => {
  axiosClient.get.mockResolvedValueOnce({
    data: { content: [team], totalElements: 21, totalPages: 2, number: 1 },
  });
  expect((await getOwnTeams(1)).content).toEqual([team]);
  expect(axiosClient.get).toHaveBeenLastCalledWith('/teams/me', {
    timeout: 15000,
    params: { page: 1, size: 20 },
  });
  axiosClient.get.mockResolvedValueOnce({ data: team });
  expect(await getTeam(78)).toEqual(team);
  expect(axiosClient.get).toHaveBeenLastCalledWith('/teams/78', { timeout: 15000 });
});

it('create/update whitelist metadata and require expected status/server generated identity', async () => {
  const request = {
    sportId: 3,
    name: 'Server Team',
    description: '',
    logoUrl: '',
    ownerUserId: 999,
    actorUserId: 999,
    memberCount: 1,
    status: 'APPROVED',
  };
  axiosClient.post.mockResolvedValueOnce({ status: 201, data: team });
  expect(await createTeam(request)).toEqual(team);
  expect(axiosClient.post).toHaveBeenCalledWith(
    '/teams',
    { sportId: 3, name: 'Server Team', description: null, logoUrl: null },
    { timeout: 15000 },
  );
  axiosClient.put.mockResolvedValueOnce({ status: 200, data: team });
  await updateTeam(78, request);
  expect(axiosClient.put).toHaveBeenCalledWith(
    '/teams/78',
    { name: 'Server Team', description: null, logoUrl: null },
    { timeout: 15000 },
  );
});

it('rejects null, malformed pages and wrong-detail IDs without inventing Team state', async () => {
  for (const data of [
    null,
    { content: [], totalElements: 0, totalPages: 0 },
    { content: [team, team], totalElements: 2, totalPages: 1, number: 0 },
  ]) {
    axiosClient.get.mockResolvedValueOnce({ data });
    await expect(getOwnTeams()).rejects.toThrow();
  }
  axiosClient.get.mockResolvedValueOnce({ data: { ...team, id: 99 } });
  await expect(getTeam(78)).rejects.toThrow();
  axiosClient.get.mockResolvedValueOnce({ data: { ...team, id: Number.MAX_SAFE_INTEGER + 1 } });
  await expect(getTeam(78)).rejects.toThrow();
});

it('invalid 2xx mutation response stays unknown rather than successful', async () => {
  for (const response of [
    { status: 201, data: null },
    { status: 200, data: team },
    { status: 201, data: { ...team, sportId: 99 } },
  ]) {
    axiosClient.post.mockResolvedValueOnce(response);
    try {
      await createTeam({ sportId: 3, name: 'Team' });
      throw new Error('should reject');
    } catch (error) {
      expect(error.outcomeUnknown).toBe(true);
    }
  }
});

it.each([400, 401, 403, 404, 409, 503])(
  'handles %s without leaking errors or retrying mutations',
  async (status) => {
    const error = { response: { status, data: { message: 'secret SQL' } } };
    axiosClient.put.mockRejectedValueOnce(error);
    await expect(updateTeam(78, { name: 'Team' })).rejects.toBe(error);
    expect(axiosClient.put).toHaveBeenCalledTimes(1);
    expect(teamApiError(error)).not.toContain('secret SQL');
    expect(uncertainTeamMutation(error)).toBe(status >= 500);
  },
);

it('timeouts/network errors are uncertain and never generate another create', async () => {
  const error = { code: 'ECONNABORTED' };
  axiosClient.post.mockRejectedValueOnce(error);
  await expect(createTeam({ sportId: 3, name: 'Team' })).rejects.toBe(error);
  expect(uncertainTeamMutation(error)).toBe(true);
  expect(axiosClient.post).toHaveBeenCalledTimes(1);
});

it('sports picker uses real paged public sports reads', async () => {
  const data = {
    content: [{ id: 3, name: 'Tennis', status: 'ACTIVE' }],
    totalPages: 1,
    totalElements: 1,
    number: 0,
  };
  axiosClient.get.mockResolvedValueOnce({ data });
  expect(await getTeamSports()).toBe(data);
  expect(axiosClient.get).toHaveBeenLastCalledWith('/sports', {
    params: { keyword: undefined, page: 0, size: 20, activeOnly: true },
  });
});

it('accepts only a typed server owner display name without inventing membership facts', async () => {
  axiosClient.get.mockResolvedValueOnce({ data: { ...team, ownerName: 'Public owner name' } });
  expect((await getTeam(78)).ownerName).toBe('Public owner name');
  axiosClient.get.mockResolvedValueOnce({ data: { ...team, ownerName: { userId: 42 } } });
  await expect(getTeam(78)).rejects.toThrow('INVALID_TEAM_RESPONSE');
});
