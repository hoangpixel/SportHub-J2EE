import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import TeamsPage from './teams';
import api from '@/config/axiosClient';
import { hasPermission } from '@/services/authz';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), put: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({ data: [{ id: 6, name: 'Pickleball' }] }),
}));
vi.mock('@/services/authz', () => ({ hasPermission: vi.fn() }));
vi.mock('@/services/toast', () => ({ showToast: vi.fn() }));
let team, actor, canEdit, members, total;
const member = (userId, status) => ({
  membershipId: userId,
  teamId: 7,
  userId,
  username: 'user' + userId,
  displayName: 'Người ' + userId,
  teamName: 'Đội thật',
  status,
  invitationGeneration: 1,
  version: 2,
  sportName: 'Pickleball',
  teamStatus: 'ACTIVE',
  logoUrl: null,
  teamRole: 'MEMBER',
});
const page = (content, totalElements = content.length, number = 0) => ({
  content,
  totalElements,
  totalPages: Math.ceil(totalElements / 20),
  number,
});
beforeEach(() => {
  vi.resetAllMocks();
  hasPermission.mockReturnValue(true);
  actor = 99;
  canEdit = true;
  total = 1;
  team = {
    id: 7,
    sportId: 6,
    sportName: 'Pickleball',
    ownerUserId: 10,
    ownerName: 'Chủ đội từ server',
    name: 'Đội thật',
    description: 'Mô tả thật',
    status: 'ACTIVE',
    logoUrl: null,
    createdAt: '2026-11-30T10:00:00',
    updatedAt: null,
  };
  members = [member(2, 'ACTIVE'), member(3, 'INVITED')];
  api.get.mockImplementation(async (url, options) => {
    if (url === '/admin/teams')
      return {
        data: page(
          [{ team: { ...team }, canEditMetadata: canEdit, canManageMembership: actor === 10 }],
          total,
          options.params.page,
        ),
      };
    if (url === '/admin/teams/7')
      return {
        data: { team: { ...team }, canEditMetadata: canEdit, canManageMembership: actor === 10 },
      };
    if (url === '/teams/7/members')
      return {
        data: { members: page(members), actorUserId: actor, ownerUserId: 10, teamActive: true },
      };
    throw Error('Unexpected GET ' + url);
  });
  api.put.mockImplementation(async (url, body) => {
    team = { ...team, ...body };
    return { status: 200, data: { ...team } };
  });
  api.post.mockImplementation(async (url, body) => {
    if (url === '/teams/7/membership-invitee')
      return {
        data: {
          userId: 4,
          username: 'user4',
          displayName: 'Người 4',
          status: null,
          invitationGeneration: 0,
          expectedVersion: 0,
        },
      };
    const userId = Number(url.split('/')[4]),
      operation = url.split('/').at(-1),
      state = { invite: 'INVITED', cancel: 'CANCELLED', remove: 'REMOVED' }[operation];
    members = members.filter((m) => m.userId !== userId);
    if (operation === 'invite') members.push({ ...member(userId, 'INVITED'), version: 1 });
    return {
      data: {
        auditId: 80,
        membershipId: userId,
        actorUserId: actor,
        commandId: body.commandId,
        teamId: 7,
        userId,
        status: state,
        version: body.expectedVersion + 1,
        invitationGeneration: body.invitationGeneration + (operation === 'invite' ? 1 : 0),
      },
    };
  });
});
const mount = () =>
  render(
    <MemoryRouter>
      <TeamsPage />
    </MemoryRouter>,
  );
it('toolbar uses one responsive row of 44px accessible controls and refresh icon', async () => {
  mount();
  await screen.findByText('Chủ đội: Chủ đội từ server');
  const toolbar = screen.getByLabelText('Công cụ quản lý đội');
  expect(toolbar.className).toContain('lg:grid-cols-');
  expect(within(toolbar).getByLabelText('Tìm tên đội').className).toContain('h-11');
  for (const name of ['Lọc môn thể thao', 'Lọc trạng thái']) {
    const trigger = within(toolbar).getByRole('combobox', { name });
    expect(trigger.className).toContain('h-11');
    expect(document.getElementById(trigger.getAttribute('aria-labelledby')).className).toBe(
      'sr-only',
    );
  }
  expect(within(toolbar).queryByRole('button', { name: 'Làm mới' })).toBeNull();
  expect(toolbar.querySelector('.lucide-search')).toBeTruthy();
});
it('management modal separates team/owner, formats stored date and retains authorized registration footer', async () => {
  actor = 10;
  mount();
  const dialog = await open();
  expect(within(dialog).getByRole('heading', { name: 'Quản lý đội' })).toBeTruthy();
  expect(within(dialog).getByRole('heading', { name: 'Đội thật' })).toBeTruthy();
  expect(within(dialog).getByText('Ngày tạo: 30/11/2026 10:00')).toBeTruthy();
  const ownerBox = within(dialog).getByRole('region', { name: 'Chủ đội' });
  expect(ownerBox.querySelector('.lucide-crown')).toBeTruthy();
  expect(within(ownerBox).getByText('Chủ đội từ server')).toBeTruthy();
  expect(
    within(dialog)
      .getByRole('button', { name: 'Chỉnh sửa thông tin đội' })
      .querySelector('.lucide-pencil'),
  ).toBeTruthy();
  const link = await within(dialog).findByRole('link', { name: 'Đăng ký giải' });
  expect(link.getAttribute('href')).toBe('/tournaments');
  expect(link.closest('footer')).toBeTruthy();
  expect(link.className).toContain('bg-brand-lime');
  expect(link.className).not.toContain('underline');
  expect(link.querySelector('.lucide-trophy')).toBeTruthy();
  expect(within(dialog).queryByText(/Thành viên và lời mời được phân nhóm/)).toBeNull();
});
async function open() {
  fireEvent.click(await screen.findByRole('button', { name: 'Chi tiết Đội thật' }));
  const dialog = await screen.findByRole('dialog');
  await within(dialog).findByText('Mô tả thật');
  return dialog;
}
it('lists actual owner and opens/closes a scrollable detail modal with ACTIVE and pending inventory', async () => {
  mount();
  await screen.findByText('Chủ đội: Chủ đội từ server');
  expect(screen.queryByRole('navigation', { name: 'Phân trang đội' })).toBeNull();
  const dialog = await open();
  await within(dialog).findByText('Người 2');
  expect(
    within(dialog).getByRole('tab', { name: 'Thành viên' }).getAttribute('aria-selected'),
  ).toBe('true');
  expect(within(dialog).queryByText('Người 3')).toBeNull();
  fireEvent.click(within(dialog).getByRole('tab', { name: 'Lời mời' }));
  await within(dialog).findByText('Người 3');
  expect(within(dialog).queryByText('Người 2')).toBeNull();
  expect(within(dialog).getAllByText(/Vai trò: Thành viên/).length).toBe(1);
  expect(within(dialog).queryByRole('button', { name: 'Mời thành viên' })).toBeNull();
  expect(within(dialog).queryByRole('button', { name: /Xóa Người|Chấp nhận/ })).toBeNull();
  expect(within(dialog).queryByRole('link', { name: 'Đăng ký giải' })).toBeNull();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Đóng' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(api.post).not.toHaveBeenCalled();
});
it('edits only metadata in the modal and verifies GET readback before showing success', async () => {
  mount();
  const dialog = await open();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Chỉnh sửa thông tin đội' }));
  fireEvent.change(within(dialog).getByLabelText('Tên đội'), { target: { value: 'Đội đã sửa' } });
  fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }));
  await within(dialog).findByText('Đã lưu và đọc lại thông tin đội từ máy chủ.');
  expect(api.put).toHaveBeenCalledExactlyOnceWith(
    '/teams/7',
    { name: 'Đội đã sửa', description: 'Mô tả thật', logoUrl: null },
    { timeout: 15000 },
  );
  expect(api.get.mock.calls.filter(([url]) => url === '/admin/teams/7').length).toBe(2);
});
it('owner removal requires confirmation and reason; only server-refreshed members disappear', async () => {
  actor = 10;
  mount();
  const dialog = await open();
  fireEvent.click(await within(dialog).findByRole('button', { name: 'Xóa Người 2' }));
  const confirm = await screen.findByRole('dialog', { name: 'Xác nhận thành viên' });
  fireEvent.click(within(confirm).getByRole('button', { name: 'Xác nhận' }));
  expect(api.post).not.toHaveBeenCalled();
  fireEvent.change(within(confirm).getByLabelText('Lý do xóa'), {
    target: { value: 'Rời đội theo yêu cầu' },
  });
  fireEvent.click(within(confirm).getByRole('button', { name: 'Xác nhận' }));
  await waitFor(() => expect(screen.queryByText('Người 2')).toBeNull());
  expect(api.post).toHaveBeenCalledExactlyOnceWith(
    '/teams/7/memberships/2/remove',
    expect.objectContaining({
      reason: 'Rời đội theo yêu cầu',
      invitationGeneration: 1,
      expectedVersion: 2,
      commandId: expect.any(String),
    }),
    { timeout: 15000 },
  );
  expect(api.get.mock.calls.filter(([url]) => url === '/teams/7/members').length).toBe(2);
});
it('owner invites a real looked-up account and pending never becomes ACTIVE; owner can cancel pending', async () => {
  actor = 10;
  mount();
  const dialog = await open();
  fireEvent.click(await within(dialog).findByRole('button', { name: 'Mời thành viên' }));
  const invite = await screen.findByRole('dialog', { name: 'Mời thành viên vào đội' });
  fireEvent.change(within(invite).getByLabelText('Email tài khoản'), {
    target: { value: 'user4@example.invalid' },
  });
  fireEvent.click(within(invite).getByRole('button', { name: 'Tìm tài khoản' }));
  await within(invite).findByText(/Người 4/);
  fireEvent.click(within(invite).getByRole('button', { name: 'Xác nhận' }));
  await within(dialog).findByText('Người 4');
  expect(api.post).toHaveBeenCalledWith(
    '/teams/7/memberships/4/invite',
    expect.objectContaining({ expectedVersion: 0, invitationGeneration: 0 }),
    { timeout: 15000 },
  );
  expect(within(dialog).getAllByText(/Đang chờ phản hồi/).length).toBe(2);
  fireEvent.click(within(dialog).getAllByRole('button', { name: 'Hủy lời mời' })[0]);
  fireEvent.click(
    within(await screen.findByRole('dialog', { name: 'Xác nhận thành viên' })).getByRole('button', {
      name: 'Xác nhận',
    }),
  );
  await waitFor(() => expect(screen.queryByText('Người 3')).toBeNull());
  expect(api.post.mock.calls.some(([url]) => url.endsWith('/cancel'))).toBe(true);
});
it.each([400, 401, 403, 404, 409, 503])(
  'real HTTP %s errors are shown without fake success or mutation retry',
  async (status) => {
    api.put.mockRejectedValue({ response: { status } });
    mount();
    const dialog = await open();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Chỉnh sửa thông tin đội' }));
    fireEvent.click(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }));
    await within(dialog).findByRole('alert');
    expect(api.put).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('Đã lưu và đọc lại thông tin đội từ máy chủ.')).toBeNull();
  },
);
it('unknown metadata outcome locks writes until explicit matching GET reconciliation, without replay', async () => {
  api.put.mockImplementation(async (url, body) => {
    team = { ...team, ...body };
    throw Error('Timeout');
  });
  mount();
  const dialog = await open();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Chỉnh sửa thông tin đội' }));
  fireEvent.change(within(dialog).getByLabelText('Tên đội'), {
    target: { value: 'Có thể đã lưu' },
  });
  fireEvent.submit(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }).closest('form'));
  await within(dialog).findByRole('alert');
  expect(within(dialog).getByRole('button', { name: 'Lưu thay đổi' }).disabled).toBe(true);
  fireEvent.click(within(dialog).getByRole('button', { name: 'Đóng' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Đối chiếu thông tin đội' }));
  await screen.findByText('Đã đối chiếu thông tin đội với máy chủ.');
  expect(api.put).toHaveBeenCalledTimes(1);
});
it('filters are server-side, pagination respects actual total and missing VIEW permission never reads teams', async () => {
  total = 6;
  const first = mount();
  await screen.findByRole('navigation', { name: 'Phân trang đội' });
  await pickOption('Lọc môn thể thao', 'Pickleball');
  await waitFor(() =>
    expect(api.get).toHaveBeenLastCalledWith(
      '/admin/teams',
      expect.objectContaining({ params: expect.objectContaining({ sportId: '6', page: 0 }) }),
    ),
  );
  first.unmount();
  api.get.mockClear();
  hasPermission.mockReturnValue(false);
  mount();
  await screen.findByRole('alert');
  expect(api.get).not.toHaveBeenCalled();
});

async function pickOption(label, name) {
  await waitFor(() => expect(screen.getByRole('combobox', { name: label }).disabled).toBe(false));
  fireEvent.click(screen.getByRole('combobox', { name: label }));
  fireEvent.click(await screen.findByRole('option', { name, exact: true }));
  await waitFor(() => expect(screen.queryByRole('option', { name, exact: true })).toBeNull());
}
