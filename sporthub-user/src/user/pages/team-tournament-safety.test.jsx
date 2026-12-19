import { discoverTournament } from '@/services/tournamentDiscoveryService';
import client from '@/config/axiosClient';
vi.mock('@/services/tournamentDiscoveryService', () => ({
  discoverTournaments: async () => ({ content: [], totalElements: 0, totalPages: 0, number: 0 }),
  discoverTournament: vi.fn(),
}));
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import MyTeams from './my-teams';
import Tournaments from './tournaments';
import AdminTeams from '@/admin/pages/teams';
import AdminTournaments from '@/admin/pages/tournaments';
import AdminTournamentDetail from '@/admin/pages/tournament-detail';
import DemoDataNotice from '@/components/shared/DemoDataNotice';
import * as tournamentApi from '@/services/tournamentManagementService';

vi.mock('@/services/tournamentManagementService', () => ({
  listTournaments: async () => ({ content: [], totalElements: 0, totalPages: 0, number: 0 }),
  getTournament: vi.fn(),
  createTournament: vi.fn(),
  updateTournament: vi.fn(),
  cancelTournament: vi.fn(),
  previewTournament: vi.fn(),
  tournamentError: () => 'Không tải được giải',
}));
vi.mock('@/services/sportService', () => ({
  getSports: async () => ({ data: { content: [], totalPages: 0 } }),
}));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: vi.fn().mockResolvedValue({ data: [] }),
}));
vi.mock('@/services/teamService', () => ({
  getOwnTeams: async () => ({ content: [], totalElements: 0, totalPages: 0, number: 0 }),
  getTeam: vi.fn(),
  getTeamSports: vi.fn(),
  createTeam: vi.fn(),
  updateTeam: vi.fn(),
  uncertainTeamMutation: vi.fn(),
  teamApiError: () => 'Không tải được đội',
}));
vi.mock('../components/rank-panel', () => ({
  default: () => <div data-testid="real-rank-panel">RankPanel API integration</div>,
}));
afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});
const open = (page) => render(<MemoryRouter>{page}</MemoryRouter>);

it('real Team page keeps Rank reads separate and does not show demo membership', async () => {
  open(<MyTeams />);
  expect(await screen.findByText('Bạn chưa có đội sở hữu trên trang này.')).toBeTruthy();
  expect(screen.queryByRole('note')).toBeNull();
  expect(screen.getByTestId('real-rank-panel')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Mời thành viên' })).toBeNull();
});
it('empty authoritative tournament inventory has no demo registration or successful bracket', async () => {
  const alert = vi.spyOn(window, 'alert').mockImplementation(() => {});
  open(<Tournaments />);
  await screen.findByText('Chưa có giải phù hợp.');
  expect(screen.queryByRole('button', { name: /Đăng ký|Xác nhận/ })).toBeNull();
  expect(screen.queryByText('SportHub Badminton Open 2026')).toBeNull();
  expect(alert).not.toHaveBeenCalled();
});

it('admin Team rejects ungranted reads while real Tournament metadata UI never fabricates a write', async () => {
  const post = vi.spyOn(client, 'post');
  const first = open(<AdminTeams />);
  await screen.findByText('Bạn không có quyền xem danh sách đội.');
  expect(screen.queryByRole('button', { name: 'Tạo đội mới' })).toBeNull();
  expect(post).not.toHaveBeenCalled();
  expect(screen.queryByRole('button', { name: 'Lưu đội' })).toBeNull();
  first.unmount();
  open(<AdminTournaments />);
  await screen.findByText('Chưa có giải đấu phù hợp.');
  expect(screen.queryByRole('note')).toBeNull();
  expect(tournamentApi.createTournament).not.toHaveBeenCalled();
  expect(tournamentApi.updateTournament).not.toHaveBeenCalled();
  expect(tournamentApi.cancelTournament).not.toHaveBeenCalled();
  expect(screen.queryByRole('button', { name: 'Duyệt đội' })).toBeNull();
});

it('demo notice never represents status labels as real eligibility or permissions', () => {
  render(<DemoDataNotice detail />);
  expect(screen.getByRole('note').textContent).toContain('không chứng minh quyền');
});

it('admin tournament details never substitute demo entries when the server record is unavailable', async () => {
  tournamentApi.getTournament.mockRejectedValue({ response: { status: 404 } });
  const post = vi.spyOn(client, 'post');
  render(
    <MemoryRouter initialEntries={['/admin/tournaments/1']}>
      <Routes>
        <Route path="/admin/tournaments/:id" element={<AdminTournamentDetail />} />
      </Routes>
    </MemoryRouter>,
  );
  expect((await screen.findByRole('alert')).textContent).toBe('Không tải được giải');
  expect(tournamentApi.getTournament).toHaveBeenCalledWith(1);
  expect(screen.queryByRole('note')).toBeNull();
  expect(screen.queryByRole('button', { name: /Duyệt đội|Cập nhật tỷ số/ })).toBeNull();
  expect(post).not.toHaveBeenCalled();
});


vi.mock('@/services/teamMembershipService', () => ({
  getMembers: async () => {
    throw { response: { status: 503 } };
  },
  getInvitations: async () => {
    throw { response: { status: 503 } };
  },
  getJoinedTeams: async () => {
    throw { response: { status: 503 } };
  },
  lookupInvitee: vi.fn(),
  newMembershipIntent: vi.fn(),
  executeMembership: vi.fn(),
  membershipError: () => 'Quản lý thành viên chưa được mở.',
  membershipUnknown: () => false,
}));
