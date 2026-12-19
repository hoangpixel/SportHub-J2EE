vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { it, expect, vi, beforeEach, afterEach } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Page from './my-teams';
import * as teams from '@/services/teamService';
import * as membership from '@/services/teamMembershipService';
import { uploadTeamLogo } from '@/services/teamLogoService';
vi.mock('@/services/teamService', async (original) => ({
  ...(await original()),
  getOwnTeams: vi.fn(),
  getTeam: vi.fn(),
  getTeamSports: vi.fn(),
  createTeam: vi.fn(),
  updateTeam: vi.fn(),
}));
vi.mock('@/services/teamMembershipService', async (original) => ({
  ...(await original()),
  getMembers: vi.fn(),
  getInvitations: vi.fn(),
  getJoinedTeams: vi.fn(),
  executeMembership: vi.fn(),
}));
vi.mock('@/services/teamLogoService', async (original) => ({
  ...(await original()),
  uploadTeamLogo: vi.fn(),
}));
vi.mock('../components/rank-panel', () => ({
  default: () => <div data-testid="unchanged-rank">Existing Rank panel</div>,
}));
const page = (content) => ({ content, number: 0, totalPages: 1, totalElements: content.length });
const team = {
  id: 7,
  sportId: 3,
  ownerUserId: 1,
  name: 'Owned Team',
  sportName: 'Tennis',
  status: 'ACTIVE',
  logoUrl: 'https://example.invalid/old.png',
};
const invite = {
  membershipId: 8,
  teamId: 9,
  userId: 1,
  version: 1,
  invitationGeneration: 1,
  teamName: 'Inviting Team',
  sportName: 'Tennis',
  teamStatus: 'ACTIVE',
  status: 'INVITED',
  displayName: 'Player',
  username: 'player',
};
beforeEach(() => {
  vi.resetAllMocks();
  vi.stubGlobal(
    'URL',
    class extends URL {
      static createObjectURL() {
        return 'blob:local-preview';
      }
      static revokeObjectURL = vi.fn();
    },
  );
  teams.getOwnTeams.mockResolvedValue(page([team]));
  teams.getTeam.mockResolvedValue(team);
  teams.getTeamSports.mockResolvedValue(page([{ id: 3, name: 'Tennis', status: 'ACTIVE' }]));
  membership.getInvitations.mockResolvedValue(page([invite]));
  membership.getJoinedTeams.mockResolvedValue(
    page([{ id: 10, name: 'Joined Team', sportName: 'Tennis', status: 'ACTIVE' }]),
  );
  membership.getMembers.mockResolvedValue({
    actorUserId: 1,
    ownerUserId: 1,
    teamActive: true,
    members: page([]),
  });
  uploadTeamLogo.mockResolvedValue('https://example.invalid/new.png');
  teams.createTeam.mockResolvedValue(team);
});
afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
});
function open() {
  return render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
}
async function create() {
  open();
  await screen.findByText('Owned Team');
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'New Team' } });
}
it('create modal is compact with one heading and a centered hidden-file logo picker', async () => {
  await create();
  const dialog = screen.getByRole('dialog');
  expect(dialog.className).toContain('sm:max-w-[540px]');
  expect(within(dialog).getAllByRole('heading', { name: 'Tạo đội mới' })).toHaveLength(1);
  expect(within(dialog).queryByLabelText('Danh sách đội thống nhất')).toBeNull();
  expect(within(dialog).queryByText(/Tải ảnh lên sẽ được hỗ trợ sau/)).toBeNull();
  expect(within(dialog).getByLabelText('Chọn ảnh').className).toContain('hidden');
  expect(within(dialog).getByRole('button', { name: 'Chọn logo đội' }).className).toContain(
    'size-24',
  );
  expect(within(dialog).getByRole('button', { name: 'Tạo đội' })).toBeTruthy();
  expect(within(dialog).getByRole('button', { name: 'Hủy bỏ' })).toBeTruthy();
  expect(within(dialog).getByRole('button', { name: 'Close' })).toBeTruthy();
  expect(within(dialog).queryByRole('button', { name: 'Tải lại để đối soát' })).toBeNull();
});
it('owned, joined and invitation cards share a grid with explicit category filters and preserved Rank', async () => {
  open();
  await screen.findByText('Joined Team');
  const grid = screen.getByLabelText('Danh sách đội thống nhất');
  expect(within(grid).getByText('Owned Team')).toBeTruthy();
  expect(within(grid).getByText('Inviting Team')).toBeTruthy();
  expect(screen.getByTestId('unchanged-rank')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: /^Đội tham gia/ }));
  expect(within(grid).queryByText('Owned Team')).toBeNull();
  expect(within(grid).getByText('Joined Team')).toBeTruthy();
  expect(membership.executeMembership).not.toHaveBeenCalled();
});
it('create dialog supports preview, reselect/remove, image validation and upload before create', async () => {
  await create();
  expect(screen.queryByLabelText('URL logo HTTPS')).toBeNull();
  const input = screen.getByLabelText('Chọn ảnh');
  fireEvent.change(input, {
    target: { files: [new File(['x'], 'x.svg', { type: 'image/svg+xml' })] },
  });
  await screen.findByText(/Chọn ảnh JPG/);
  expect(uploadTeamLogo).not.toHaveBeenCalled();
  const file = new File(['png-fixture'], 'x.png', { type: 'image/png' });
  fireEvent.change(input, { target: { files: [file] } });
  await waitFor(() =>
    expect(
      screen.getAllByRole('img').some((i) => i.getAttribute('src') === 'blob:local-preview'),
    ).toBe(true),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Bỏ ảnh vừa chọn' }));
  expect(screen.queryByRole('button', { name: 'Bỏ ảnh vừa chọn' })).toBeNull();
  fireEvent.change(input, { target: { files: [file] } });
  fireEvent.submit(screen.getByLabelText('Tên đội').closest('form'));
  await waitFor(() =>
    expect(teams.createTeam).toHaveBeenCalledWith({
      sportId: 3,
      name: 'New Team',
      description: '',
      logoUrl: 'https://example.invalid/new.png',
    }),
  );
  expect(uploadTeamLogo).toHaveBeenCalledTimes(1);
  expect(teams.createTeam).toHaveBeenCalledTimes(1);
});
it('failed upload keeps dialog and entered data and never creates a Team', async () => {
  await create();
  uploadTeamLogo.mockRejectedValue(Error('storage unavailable'));
  fireEvent.change(screen.getByLabelText('Chọn ảnh'), {
    target: { files: [new File(['png'], 'x.png', { type: 'image/png' })] },
  });
  fireEvent.submit(screen.getByLabelText('Tên đội').closest('form'));
  await screen.findByText(/Không tải được logo/);
  expect(screen.getByLabelText('Tên đội').value).toBe('New Team');
  expect(teams.createTeam).not.toHaveBeenCalled();
});
it('cancel before saving does not upload; definitive metadata failure reuses the uploaded image', async () => {
  await create();
  fireEvent.change(screen.getByLabelText('Chọn ảnh'), {
    target: { files: [new File(['png'], 'x.png', { type: 'image/png' })] },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Hủy bỏ' }));
  expect(uploadTeamLogo).not.toHaveBeenCalled();
  expect(teams.createTeam).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Retry Team' } });
  fireEvent.change(screen.getByLabelText('Chọn ảnh'), {
    target: { files: [new File(['png'], 'x.png', { type: 'image/png' })] },
  });
  teams.createTeam.mockRejectedValueOnce({ response: { status: 400 } });
  fireEvent.submit(screen.getByLabelText('Tên đội').closest('form'));
  await screen.findByRole('alert');
  expect(screen.getByLabelText('Tên đội').value).toBe('Retry Team');
  fireEvent.submit(screen.getByLabelText('Tên đội').closest('form'));
  await waitFor(() => expect(teams.createTeam).toHaveBeenCalledTimes(2));
  expect(uploadTeamLogo).toHaveBeenCalledTimes(1);
});
it('edit preserves existing logo unless a new image is selected', async () => {
  open();
  await screen.findByText('Owned Team');
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Owned Team' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  fireEvent.click(screen.getByRole('button', { name: 'Sửa thông tin đội' }));
  fireEvent.submit(screen.getByLabelText('Tên đội').closest('form'));
  await waitFor(() =>
    expect(teams.updateTeam).toHaveBeenCalledWith(7, {
      name: 'Owned Team',
      description: '',
      logoUrl: 'https://example.invalid/old.png',
    }),
  );
  expect(uploadTeamLogo).not.toHaveBeenCalled();
});
it('invitation confirm/cancel never submits until explicit confirmation and refreshes server lists', async () => {
  open();
  await screen.findByText('Inviting Team');
  fireEvent.click(screen.getByRole('button', { name: 'Tham gia' }));
  expect(membership.executeMembership).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Hủy' }));
  expect(membership.executeMembership).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Tham gia' }));
  membership.executeMembership.mockResolvedValue({});
  membership.getInvitations.mockResolvedValue(page([]));
  membership.getJoinedTeams.mockResolvedValue(
    page([{ id: 9, name: 'Inviting Team', sportName: 'Tennis', status: 'ACTIVE' }]),
  );
  const confirm = screen.getByRole('button', { name: 'Xác nhận tham gia' });
  fireEvent.click(confirm);
  fireEvent.click(confirm);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(membership.executeMembership).toHaveBeenCalledTimes(1);
  await waitFor(() =>
    expect(screen.getByRole('link', { name: 'Xem đội Inviting Team' })).toBeTruthy(),
  );
});

async function pickOption(label, name) {
  await waitFor(() => expect(screen.getByRole('combobox', { name: label }).disabled).toBe(false));
  fireEvent.click(screen.getByRole('combobox', { name: label }));
  fireEvent.click(await screen.findByRole('option', { name, exact: true }));
  await waitFor(() => expect(screen.queryByRole('option', { name, exact: true })).toBeNull());
}
