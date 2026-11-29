vi.mock('@/services/tournamentDiscoveryService',()=>({discoverTournaments:async()=>({content:[],totalElements:0,totalPages:0,number:0}),discoverTournament:vi.fn()}));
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

vi.mock('@/services/tournamentManagementService',()=>({listTournaments:async()=>({content:[],totalElements:0,totalPages:0,number:0}),getTournament:vi.fn(),createTournament:vi.fn(),updateTournament:vi.fn(),cancelTournament:vi.fn(),previewTournament:vi.fn(),tournamentError:()=> 'Không tải được giải'}));
vi.mock('@/services/sportService',()=>({getSports:async()=>({data:{content:[],totalPages:0}})}));
vi.mock('@/services/parity-adapters',()=>({getPublicSports:vi.fn().mockResolvedValue({data:[]})}));
vi.mock('@/services/teamService', () => ({ getOwnTeams: async () => ({ content: [], totalElements: 0, totalPages: 0, number: 0 }), getTeam: vi.fn(), getTeamSports: vi.fn(), createTeam: vi.fn(), updateTeam: vi.fn(), uncertainTeamMutation: vi.fn(), teamApiError: () => 'Không tải được đội' }));
vi.mock('../components/rank-panel', () => ({ default: () => <div data-testid="real-rank-panel">RankPanel API integration</div> }));
afterEach(() => { cleanup(); vi.restoreAllMocks(); });
const open = page => render(<MemoryRouter>{page}</MemoryRouter>);

it('real Team page keeps Rank reads separate and does not show demo membership', async () => {
  open(<MyTeams />);
  expect(await screen.findByText('Bạn chưa có đội sở hữu trên trang này.')).toBeTruthy();
  expect(screen.queryByRole('note')).toBeNull();
  expect(screen.getByTestId('real-rank-panel')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Mời thành viên' }).disabled).toBe(true);
});
it('tournament registration cannot simulate success or navigate to a successful bracket', () => {
  const alert = vi.spyOn(window, 'alert').mockImplementation(() => {});
  open(<Tournaments />);
  fireEvent.click(screen.getAllByRole('button', { name: /Xem chi tiết/ })[0]);
  const register = screen.getAllByRole('button').find(button => /Đăng ký/i.test(button.textContent));
  expect(register).toBeTruthy();
  fireEvent.click(register);
  const confirm = screen.getAllByRole('button').find(button => /Xác nhận/i.test(button.textContent));
  expect(confirm).toBeTruthy();
  fireEvent.click(confirm);
  expect(screen.getByRole('alert').textContent).toContain('Chưa thể lưu thay đổi');
  expect(alert).not.toHaveBeenCalled();
});

it('admin Team demo remains disabled while real Tournament metadata UI never fabricates a write', async () => {
  const first = open(<AdminTeams />);
  fireEvent.click(screen.getByRole('button', { name: /Tạo đội/ }));
  expect(screen.getByRole('button', { name: 'Lưu đội' }).disabled).toBe(true);
  first.unmount();
  open(<AdminTournaments />);
  await screen.findByText('Chưa có giải đấu phù hợp.');
  expect(screen.queryByRole('note')).toBeNull();
  expect(tournamentApi.createTournament).not.toHaveBeenCalled();
  expect(tournamentApi.updateTournament).not.toHaveBeenCalled();
  expect(tournamentApi.cancelTournament).not.toHaveBeenCalled();
  expect(screen.queryByRole('button',{name:'Duyệt đội'})).toBeNull();
});

it('demo notice never represents status labels as real eligibility or permissions', () => {
  render(<DemoDataNotice detail />);
  expect(screen.getByRole('note').textContent).toContain('không chứng minh quyền');
});

it('admin tournament details cannot approve a demo entry or record a demo Match', () => {
  render(<MemoryRouter initialEntries={['/admin/tournaments/1']}><Routes>
    <Route path="/admin/tournaments/:id" element={<AdminTournamentDetail />} />
  </Routes></MemoryRouter>);
  expect(screen.getByRole('note').textContent).toContain('Dữ liệu minh họa');
  for (const button of screen.getAllByRole('button').filter(button => /Duyệt đội|Cập nhật tỷ số|Chỉnh sửa/.test(button.textContent))) {
    expect(button.disabled).toBe(true);
  }
});

// Keep page contract tests offline; Membership is covered by its own focused tests.
vi.mock('@/services/teamMembershipService', () => ({
  getMembers: async()=>{throw {response:{status:503}};}, getInvitations: async()=>{throw {response:{status:503}};},
  getJoinedTeams: async()=>{throw {response:{status:503}};}, lookupInvitee:vi.fn(),newMembershipIntent:vi.fn(),executeMembership:vi.fn(),
  membershipError:()=> 'Quản lý thành viên chưa được mở.',membershipUnknown:()=>false,
}));
