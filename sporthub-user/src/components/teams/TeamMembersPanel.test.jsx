import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, act, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import TeamMembersPanel from './TeamMembersPanel';
import userEvent from '@testing-library/user-event';
import * as api from '@/services/teamMembershipService';
vi.mock('@/services/teamMembershipService', () => ({
  getMembers: vi.fn(),
  getInvitations: vi.fn(),
  getJoinedTeams: vi.fn(),
  lookupInvitee: vi.fn(),
  newMembershipIntent: vi.fn(),
  executeMembership: vi.fn(),
  membershipError: () => 'Quản lý thành viên chưa khả dụng.',
  membershipUnknown: vi.fn(),
}));
const member = {
  membershipId: 7,
  teamId: 3,
  userId: 2,
  username: 'actual',
  displayName: 'Người thật',
  teamName: 'Đội thật',
  sportName: 'Bóng đá',
  teamStatus: 'ACTIVE',
  logoUrl: null,
  status: 'ACTIVE',
  invitationGeneration: 1,
  version: 2,
};
const paged = (content) => ({
  content,
  number: 0,
  totalElements: content.length,
  totalPages: content.length ? 1 : 0,
});
const directory = (rows = [member]) => ({
  members: paged(rows),
  actorUserId: 1,
  ownerUserId: 1,
  teamActive: true,
});
const open = (teamId = 3) =>
  render(
    <MemoryRouter>
      <TeamMembersPanel teamId={teamId} />
    </MemoryRouter>,
  );
it.each([false, true])(
  'member avatar uses player profile URL rather than team logo; admin=%s',
  async (adminView) => {
    const user = userEvent.setup();
    api.getMembers.mockResolvedValue(
      directory([
        {
          ...member,
          avatarUrl: 'https://example.invalid/player.png',
          logoUrl: 'https://example.invalid/team.png',
        },
      ]),
    );
    render(
      <MemoryRouter>
        <TeamMembersPanel teamId={3} adminView={adminView} />
      </MemoryRouter>,
    );
    const avatar = await screen.findByRole('img', { name: 'Ảnh đại diện của Người thật' });
    expect(avatar.querySelector('img').getAttribute('src')).toBe(
      'https://example.invalid/player.png',
    );
    await user.hover(avatar);
    await waitFor(() =>
      expect(document.querySelector(`[data-image-preview="${230}"]`)).toBeTruthy(),
    );
    expect(document.querySelector(`[data-image-preview="${230}"] img`).getAttribute('src')).toBe(
      'https://example.invalid/player.png',
    );
  },
);
it('server-verified manager can invite without becoming the owner or activating subject', async () => {
  api.getMembers.mockResolvedValue({ ...directory(), actorUserId: 99, canManageMembership: true });
  open();
  fireEvent.click(await screen.findByRole('button', { name: 'Mời thành viên' }));
  fireEvent.change(screen.getByLabelText('Email tài khoản'), { target: { value: 'invitee' } });
  fireEvent.click(screen.getByRole('button', { name: 'Tìm tài khoản' }));
  await screen.findByText(/Người được mời/);
  expect(api.lookupInvitee).toHaveBeenCalledWith(3, 'invitee');
  fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận' }));
  await waitFor(() => expect(api.executeMembership).toHaveBeenCalledTimes(1));
  expect(api.newMembershipIntent).toHaveBeenCalledWith(
    'invite',
    3,
    expect.objectContaining({ userId: 4 }),
    null,
  );
});
beforeEach(() => {
  vi.resetAllMocks();
  api.getMembers.mockResolvedValue(directory());
  api.getInvitations.mockResolvedValue(paged([{ ...member, status: 'INVITED', version: 1 }]));
  api.getJoinedTeams.mockResolvedValue(
    paged([{ id: 3, name: 'Đội tham gia thật', sportName: 'Sport', status: 'ACTIVE' }]),
  );
  api.lookupInvitee.mockResolvedValue({
    userId: 4,
    username: 'invitee',
    displayName: 'Người được mời',
    invitationGeneration: 0,
    expectedVersion: 0,
  });
  api.newMembershipIntent.mockImplementation((operation, teamId, subject, reason) => ({
    operation,
    teamId,
    userId: subject.userId,
    request: {
      commandId: '00000000-0000-4000-8000-000000000001',
      invitationGeneration: subject.invitationGeneration,
      expectedVersion: subject.expectedVersion ?? subject.version,
      reason,
    },
  }));
  api.executeMembership.mockResolvedValue({ auditId: 8 });
  api.membershipUnknown.mockReturnValue(false);
});
afterEach(cleanup);
it('503 shows truthful unavailable state and never calls a writer', async () => {
  api.getMembers.mockRejectedValue({ response: { status: 503 } });
  open();
  await screen.findByRole('alert');
  expect(screen.queryByRole('button', { name: 'Mời thành viên' })).toBeNull();
  expect(api.executeMembership).not.toHaveBeenCalled();
  expect(screen.queryByText('Người thật')).toBeNull();
});
it('owner looks up exact email, confirms invite once and refreshes only after API success', async () => {
  let done;
  api.executeMembership.mockImplementationOnce(
    () =>
      new Promise((r) => {
        done = r;
      }),
  );
  open();
  await screen.findByText('Người thật');
  fireEvent.click(screen.getByRole('button', { name: 'Mời thành viên' }));
  fireEvent.change(screen.getByLabelText('Email tài khoản'), {
    target: { value: 'person@example.invalid' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Tìm tài khoản' }));
  await screen.findByText(/Người được mời/);
  expect(api.lookupInvitee).toHaveBeenCalledWith(3, 'person@example.invalid');
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  expect(screen.queryByText(/Máy chủ đã xác nhận/)).toBeNull();
  expect(api.getMembers).toHaveBeenCalledTimes(1);
  await act(async () => done({ auditId: 8 }));
  await waitFor(() => expect(api.getMembers).toHaveBeenCalledTimes(2));
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
  expect(api.executeMembership.mock.calls[0][0]).toMatchObject({
    operation: 'invite',
    teamId: 3,
    userId: 4,
  });
});
it('remove needs confirmation and a reason, then displays authoritative refreshed list', async () => {
  open();
  await screen.findByText('Người thật');
  fireEvent.click(screen.getByRole('button', { name: 'Xóa Người thật' }));
  expect(api.executeMembership).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  expect(api.executeMembership).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Lý do xóa'), { target: { value: 'Không còn tham gia' } });
  api.getMembers.mockResolvedValueOnce(directory([]));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText(/Chưa có thành viên/);
  expect(api.executeMembership.mock.calls[0][0]).toMatchObject({
    operation: 'remove',
    teamId: 3,
    userId: 2,
    request: { expectedVersion: 2, reason: 'Không còn tham gia' },
  });
});
it('nonowner cannot invite/remove others; owner row is never removable', async () => {
  api.getMembers.mockResolvedValue({ ...directory([{ ...member, userId: 1 }]), actorUserId: 2 });
  open();
  await screen.findByText('Người thật');
  expect(screen.queryByRole('button', { name: 'Mời thành viên' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Xóa Người thật' })).toBeNull();
  expect(api.executeMembership).not.toHaveBeenCalled();
});
it('inbox handles accept/decline and links joined team from real IDs', async () => {
  open(null);
  await screen.findByRole('button', { name: 'Chấp nhận' });
  expect(screen.getByRole('link', { name: /Đội tham gia thật/ }).getAttribute('href')).toBe(
    '/my-teams?team=3',
  );
  fireEvent.click(screen.getByRole('button', { name: 'Chấp nhận' }));
  expect(api.executeMembership).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tham gia' }));
  await waitFor(() => expect(api.executeMembership).toHaveBeenCalledTimes(1));
  expect(api.executeMembership.mock.calls[0][0]).toMatchObject({
    operation: 'accept',
    teamId: 3,
    userId: 2,
  });
});
it('expired invitation keeps confirmation open with the real error and never retries automatically', async () => {
  api.executeMembership.mockRejectedValue({ response: { status: 409 } });
  open(null);
  await screen.findByRole('button', { name: 'Chấp nhận' });
  fireEvent.click(screen.getByRole('button', { name: 'Từ chối' }));
  expect(api.executeMembership).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận từ chối' }));
  await screen.findByText(api.membershipError({ response: { status: 409 } }));
  expect(screen.getByRole('dialog')).toBeTruthy();
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
  expect(api.executeMembership.mock.calls[0][0].operation).toBe('decline');
});
it('timeout never shows success or automatically retries and locks new actions', async () => {
  api.executeMembership.mockRejectedValue({ code: 'ECONNABORTED' });
  api.membershipUnknown.mockReturnValue(true);
  open();
  await screen.findByText('Người thật');
  fireEvent.click(screen.getByRole('button', { name: 'Xóa Người thật' }));
  fireEvent.change(screen.getByLabelText('Lý do xóa'), { target: { value: 'Lý do' } });
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText(/Kết quả chưa xác định/);
  expect(screen.queryByText(/Máy chủ đã xác nhận/)).toBeNull();
  expect(screen.getByRole('button', { name: 'Xác nhận' }).disabled).toBe(true);
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
});

it('500 invite locks resubmission until a fresh member read and explicit acknowledgement', async () => {
  api.executeMembership.mockRejectedValueOnce({
    response: { status: 500, data: { message: 'MEMBERSHIP_REQUEST_FAILED' } },
  });
  api.membershipUnknown.mockReturnValue(true);
  open();
  await screen.findByText('Người thật');
  fireEvent.click(screen.getByRole('button', { name: 'Mời thành viên' }));
  fireEvent.change(screen.getByLabelText('Email tài khoản'), {
    target: { value: 'user02@example.com' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Tìm tài khoản' }));
  await screen.findByText(/Người được mời/);
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText(/Kết quả chưa xác định/);
  const acknowledge = () => screen.getByRole('button', { name: 'Tôi đã kiểm tra, tiếp tục' });
  expect(acknowledge().disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Xác nhận' }).disabled).toBe(true);
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
  api.getMembers.mockResolvedValueOnce(directory([]));
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại thành viên' }));
  await waitFor(() => expect(acknowledge().disabled).toBe(false));
  expect(screen.queryByRole('button', { name: 'Mời thành viên' })).toBeNull();
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
  fireEvent.click(acknowledge());
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(screen.getByRole('button', { name: 'Mời thành viên' }).disabled).toBe(false);
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
});

it.each([1, 5, 6])(
  'member pagination uses actual total %i, not current page length',
  async (total) => {
    api.getMembers.mockResolvedValue({
      ...directory(),
      members: { ...paged([member]), totalElements: total, totalPages: 2 },
    });
    open();
    await screen.findByText('Người thật');
    const nav = screen.queryByRole('navigation', { name: 'Phân trang thành viên' });
    expect(!!nav).toBe(total > 5);
    if (nav) {
      fireEvent.click(within(nav).getByRole('button', { name: 'Trang sau' }));
      await waitFor(() => expect(api.getMembers).toHaveBeenLastCalledWith(3, 1));
    }
  },
);
it.each([1, 5, 6])(
  'invitations and joined teams independently gate pagination using total %i',
  async (total) => {
    api.getInvitations.mockResolvedValue({
      ...paged([{ ...member, status: 'INVITED', version: 1 }]),
      totalElements: total,
      totalPages: 2,
    });
    api.getJoinedTeams.mockResolvedValue({
      ...paged([{ id: 8, name: 'Joined', sportName: 'Tennis', status: 'ACTIVE' }]),
      totalElements: total,
      totalPages: 2,
    });
    open(null);
    await screen.findByRole('button', { name: 'Chấp nhận' });
    const invitations = screen.queryByRole('navigation', { name: 'Phân trang lời mời' }),
      joined = screen.queryByRole('navigation', { name: 'Phân trang đội tham gia' });
    expect(!!invitations).toBe(total > 5);
    expect(!!joined).toBe(total > 5);
    if (joined) {
      fireEvent.click(within(joined).getByRole('button', { name: 'Trang sau' }));
      await waitFor(() => expect(api.getJoinedTeams).toHaveBeenLastCalledWith(1));
      expect(api.getInvitations).toHaveBeenLastCalledWith(0);
    }
  },
);
it('pending card becomes a joined card only after confirmed acceptance and authoritative refresh', async () => {
  api.getJoinedTeams
    .mockResolvedValueOnce(paged([]))
    .mockResolvedValue(
      paged([{ id: 3, name: 'Đội thật', sportName: 'Bóng đá', status: 'ACTIVE' }]),
    );
  api.getInvitations
    .mockResolvedValueOnce(paged([{ ...member, status: 'INVITED', version: 1 }]))
    .mockResolvedValue(paged([]));
  const first = open(null);
  await screen.findByRole('button', { name: 'Chấp nhận' });
  expect(screen.queryByText('Bạn là thành viên')).toBeNull();
  expect(screen.getByText('Đang chờ phản hồi')).toBeTruthy();
  expect(screen.getByText(/Bóng đá/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Chấp nhận' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận tham gia' }));
  await screen.findByText('Bạn là thành viên');
  expect(screen.queryByRole('button', { name: 'Chấp nhận' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Từ chối' })).toBeNull();
  expect(screen.getByRole('link', { name: 'Xem đội Đội thật' }).getAttribute('href')).toBe(
    '/my-teams?team=3',
  );
  expect(api.executeMembership).toHaveBeenCalledTimes(1);
  first.unmount();
  open(null);
  await screen.findByText('Bạn là thành viên');
  expect(screen.queryByRole('button', { name: 'Chấp nhận' })).toBeNull();
});
