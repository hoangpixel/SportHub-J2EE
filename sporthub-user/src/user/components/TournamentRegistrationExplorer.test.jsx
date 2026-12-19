import { findDropdownOption, chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen, fireEvent, waitFor } from '@testing-library/react';
import Explorer from './TournamentRegistrationExplorer';
import * as discovery from '@/services/tournamentDiscoveryService';
import { getOwnTeams } from '@/services/teamService';
import { getMembers } from '@/services/teamMembershipService';
import api from '@/config/axiosClient';
vi.mock('@/services/tournamentDiscoveryService', () => ({
  discoverTournaments: vi.fn(),
  discoverTournament: vi.fn(),
}));
vi.mock('@/services/teamService', () => ({ getOwnTeams: vi.fn() }));
vi.mock('@/services/teamMembershipService', () => ({ getMembers: vi.fn() }));
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
const tournament = {
  id: '14',
  name: 'Real ranked cup',
  sportId: '1',
  sportName: 'Real sport',
  ranked: true,
  status: 'UPCOMING',
  registeredTeams: 1,
  maxTeams: 3,
  registrationStart: '2027-01-01',
  registrationEnd: '2027-01-02',
  registrationAvailable: false,
};
beforeEach(() => {
  vi.resetAllMocks();
  api.get.mockResolvedValue({
    data: { available: false, protocol: 'SEASON_REGISTRATION_V2', reason: 'NOT_READY' },
  });
  discovery.discoverTournaments.mockResolvedValue({
    content: [tournament],
    number: 0,
    totalElements: 1,
    totalPages: 1,
  });
  discovery.discoverTournament.mockResolvedValue(tournament);
  getOwnTeams.mockResolvedValue({
    content: [
      { id: 22, sportId: 1, status: 'ACTIVE', name: 'Owned team' },
      { id: 23, sportId: 2, status: 'ACTIVE', name: 'Wrong sport' },
    ],
    number: 0,
    totalPages: 1,
  });
  getMembers.mockResolvedValue({
    actorUserId: 9,
    ownerUserId: 9,
    teamActive: true,
    members: {
      content: [
        { membershipId: 5, userId: 8, displayName: 'Accepted user', status: 'ACTIVE' },
        { membershipId: 6, userId: 7, displayName: 'Unaccepted user', status: 'INVITED' },
      ],
      number: 0,
      totalPages: 1,
    },
  });
});
afterEach(cleanup);
it('real IDs from GET select own team and ACTIVE members without claiming Rank eligibility or POST success', async () => {
  render(<Explorer />);
  await screen.findByText('Real ranked cup');
  fireEvent.click(screen.getByRole('button', { name: 'Xem giải thật' }));
  await findDropdownOption(await screen.findByLabelText('Đội sở hữu cùng môn'), 'Owned team');
  expect(discovery.discoverTournament).toHaveBeenCalledWith('14');
  expect(screen.queryByRole('option', { name: 'Wrong sport' })).toBeNull();
  await chooseDropdownOption(screen.getByLabelText('Đội sở hữu cùng môn'), '22');
  await screen.findByText(/Accepted user/);
  expect(getMembers).toHaveBeenCalledWith(22, 0);
  expect(screen.queryByText(/Unaccepted user/)).toBeNull();
  expect(screen.getByRole('button', { name: 'Gửi đề cử' }).disabled).toBe(true);
  expect(api.get).toHaveBeenCalledWith('/workflows/v2/capabilities', { timeout: 15000 });
  expect(screen.getByText(/không chứng minh đủ điều kiện Rank/)).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
});
it('MOCK transport: verified V2 capability submits only selected real IDs and a canonical command; 503 never becomes success', async () => {
  api.get.mockResolvedValue({
    data: { available: true, protocol: 'SEASON_REGISTRATION_V2', reason: 'VERIFIED_V2_SCHEMA' },
  });
  api.post.mockRejectedValue({ response: { status: 503 } });
  render(<Explorer />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem giải thật' }));
  await findDropdownOption(await screen.findByLabelText('Đội sở hữu cùng môn'), 'Owned team');
  await chooseDropdownOption(screen.getByLabelText('Đội sở hữu cùng môn'), '22');
  fireEvent.click(await screen.findByLabelText(/Accepted user/));
  fireEvent.click(screen.getByRole('button', { name: 'Gửi đề cử' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận gửi đề cử' }));
  await waitFor(() => expect(api.post).toHaveBeenCalledTimes(1));
  expect(api.post).toHaveBeenCalledWith(
    '/workflows/v2/tournaments/14/registrations',
    {
      commandId: expect.stringMatching(
        /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/,
      ),
      teamId: '22',
      memberUserIds: ['8'],
    },
    { timeout: 15000 },
  );
  await screen.findByText(/Schema và runtime Season/);
  expect(screen.queryByText(/Lệnh đã được ghi nhận/)).toBeNull();
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('missing own-team or Membership read cannot become a fabricated registration', async () => {
  getOwnTeams.mockRejectedValue({ response: { status: 403 } });
  render(<Explorer />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem giải thật' }));
  expect((await screen.findByRole('alert')).textContent).toContain('không có quyền');
  expect(screen.queryByRole('checkbox')).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('search and pagination use authoritative GET with no demo identifiers', async () => {
  discovery.discoverTournaments.mockResolvedValue({
    content: [tournament],
    number: 0,
    totalElements: 21,
    totalPages: 2,
  });
  render(<Explorer />);
  await screen.findByText('Real ranked cup');
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() => expect(discovery.discoverTournaments).toHaveBeenLastCalledWith('', 1));
  fireEvent.change(screen.getByLabelText('Tìm giải trên hệ thống'), { target: { value: 'Cup' } });
  await waitFor(() => expect(discovery.discoverTournaments).toHaveBeenLastCalledWith('Cup', 0));
  expect(api.post).not.toHaveBeenCalled();
});
