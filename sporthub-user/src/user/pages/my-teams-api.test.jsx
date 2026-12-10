vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { inactiveSportMessage, requireActiveSport } from '@/services/sport-selection';

import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import MyTeams from './my-teams';
import * as api from '@/services/teamService';
import axiosClient from '@/config/axiosClient';

vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('../components/rank-panel', () => ({
  default: () => <div data-testid="rank-panel">Rank API panel</div>,
}));
vi.mock('@/services/teamService', async (importOriginal) => ({
  ...(await importOriginal()),
  getOwnTeams: vi.fn(),
  getTeam: vi.fn(),
  getTeamSports: vi.fn(),
  createTeam: vi.fn(),
  updateTeam: vi.fn(),
}));
const team = {
  id: 78,
  sportId: 3,
  ownerUserId: 42,
  sportName: 'Tennis',
  name: 'Đội từ server',
  status: 'ACTIVE',
  description: null,
  logoUrl: null,
};
const paged = (content = [team], number = 0, totalPages = 1, totalElements = content.length) => ({
  content,
  number,
  totalPages,
  totalElements,
});
const mount = () =>
  render(
    <MemoryRouter>
      <MyTeams />
    </MemoryRouter>,
  );
beforeEach(() => {
  vi.resetAllMocks();
  api.getOwnTeams.mockResolvedValue(paged());
  api.getTeam.mockResolvedValue(team);
  api.getTeamSports.mockResolvedValue(paged([{ id: 3, name: 'Tennis', status: 'ACTIVE' }]));
});
afterEach(cleanup);
async function detail() {
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Đội từ server' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
}

it('reads paginated server teams, selects only their IDs and shows no mock membership/statistics', async () => {
  api.getOwnTeams
    .mockResolvedValueOnce(paged([team], 0, 2, 21))
    .mockResolvedValueOnce(paged([{ ...team, id: 99, name: 'Trang hai' }], 1, 2, 21));
  mount();
  await screen.findByText('21 đội sở hữu');
  expect(api.getTeam).not.toHaveBeenCalled();
  const search = screen.getByRole('textbox', { name: 'Tìm tên đội trên trang' });
  expect(screen.getByText('Tìm kiếm đội').htmlFor).toBe(search.id);
  expect(search.className).toContain('h-11');
  expect(screen.getByRole('group', { name: 'Bộ lọc đội' }).className).toContain('lg:grid-cols-3');
  for (const name of ['Lọc môn trên trang', 'Lọc trạng thái trên trang'])
    expect(screen.getByRole('combobox', { name }).className).toContain('h-11');
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await screen.findByText('Trang hai');
  expect(api.getOwnTeams).toHaveBeenLastCalledWith(1);
  api.getTeam.mockResolvedValueOnce({ ...team, id: 99, name: 'Trang hai' });
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Trang hai' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  expect(api.getTeam).toHaveBeenCalledWith(99);
  expect(screen.queryByText(/Saigon Smash/)).toBeNull();
  expect(screen.queryByText(/thành viên khác|Tỷ lệ thắng/)).toBeNull();
  expect(screen.getByTestId('rank-panel')).toBeTruthy();
  for (const name of ['Mời thành viên', 'Xóa thành viên', 'Đăng ký giải'])
    expect(screen.queryByRole('button', { name })).toBeNull();
});

it('creates only after real sport selection and uses the server ID then refreshes list/detail', async () => {
  api.getTeamSports.mockResolvedValue(paged([
    { id: 3, name: 'Tennis', status: 'ACTIVE' },
    { id: 22, name: 'Môn đã ngừng', status: 'INACTIVE' },
    { id: 12, name: 'Cầu lông', status: 'ACTIVE' },
  ]));
  let resolve;
  api.createTeam.mockImplementationOnce(
    () =>
      new Promise((done) => {
        resolve = done;
      }),
  );
  const { container } = mount();
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  const sport = await screen.findByRole('combobox', { name: 'Môn thể thao của đội' });
  await waitFor(() => expect(sport.disabled).toBe(false));
  fireEvent.click(sport);
  expect((await screen.findAllByRole('option')).map((option) => option.dataset.optionValue))
    .toEqual(['12', '3']);
  fireEvent.change(screen.getByLabelText('Tìm môn thể thao của đội'), { target: { value: 'ten' } });
  fireEvent.click(await screen.findByRole('option', { name: 'Tennis' }));
  expect(sport.textContent).toContain('Tennis');

  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'New Team' } });
  fireEvent.submit(document.querySelector('form'));
  await waitFor(() => expect(api.createTeam).toHaveBeenCalledWith({
    sportId: 3,
    name: 'New Team',
    description: '',
    logoUrl: '',
  }));
  expect(screen.queryByText(/Máy chủ đã xác nhận/)).toBeNull();
  expect(screen.getByRole('button', { name: 'Đang chờ máy chủ…' }).disabled).toBe(true);
  await act(async () => resolve({ ...team, id: 1234, name: 'New Team' }));
  await waitFor(() => expect(api.getTeam).toHaveBeenCalledWith(1234));
  expect(api.getOwnTeams.mock.calls.length).toBe(2);
  expect(api.createTeam).toHaveBeenCalledTimes(1);
});

it('updates metadata only and presents a sanitized persisted 403 without fake success', async () => {
  api.updateTeam.mockRejectedValueOnce({ response: { status: 403 } });
  const { container } = mount();
  await detail();
  fireEvent.click(screen.getByRole('button', { name: 'Sửa thông tin đội' }));
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Changed' } });
  fireEvent.submit(document.querySelector('form'));
  const alert = await screen.findByText(api.teamApiError({ response: { status: 403 } }));
  expect(alert.getAttribute('role')).toBe('alert');
  expect(alert.textContent).toContain('Bạn không có quyền');
  expect(alert.textContent).not.toContain('MANAGE_TEAMS');
  expect(api.updateTeam).toHaveBeenCalledWith(78, {
    name: 'Changed',
    description: '',
    logoUrl: '',
  });
  expect(api.updateTeam).toHaveBeenCalledTimes(1);
  expect(screen.queryByText(/Máy chủ đã xác nhận/)).toBeNull();
});

it('shows the assigned sport in team details and keeps it out of the edit form and request', async () => {
  const existing = { ...team, sportId: 22, sportName: 'Môn đã ngừng' };
  api.getOwnTeams.mockResolvedValue(paged([existing]));
  api.getTeam.mockResolvedValue(existing);
  api.getTeamSports.mockResolvedValue(paged([
    { id: 22, name: existing.sportName, status: 'INACTIVE' },
  ]));
  api.updateTeam.mockResolvedValueOnce({ ...existing, name: 'Saved server name' });
  const { container } = mount();
  await detail();
  expect(within(screen.getByRole('dialog')).getByText(/Môn đã ngừng/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Sửa thông tin đội' }));
  const dialog = screen.getByRole('dialog');
  expect(within(dialog).queryByText(/Môn thể thao/)).toBeNull();
  expect(within(dialog).queryByText(existing.sportName)).toBeNull();
  expect(api.getTeamSports).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Changed' } });
  fireEvent.submit(document.querySelector('form'));
  await screen.findByText(/Máy chủ đã xác nhận lưu/);
  expect(api.updateTeam).toHaveBeenCalledExactlyOnceWith(existing.id, {
    name: 'Changed',
    description: '',
    logoUrl: '',
  });
  await waitFor(() => expect(api.getTeam).toHaveBeenCalledTimes(2));
  expect(api.getOwnTeams).toHaveBeenCalledTimes(2);
});

it('timeout/unknown create outcome locks repeat submission and offers manual reconciliation', async () => {
  api.createTeam.mockRejectedValueOnce({ code: 'ECONNABORTED' });
  const { container } = mount();
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');

  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Maybe saved' } });
  fireEvent.submit(document.querySelector('form'));
  await screen.findByText(/Kết quả chưa xác định; biểu mẫu đang khóa/);
  fireEvent.submit(document.querySelector('form'));
  expect(api.createTeam).toHaveBeenCalledTimes(1);
  expect(screen.queryByText(/Máy chủ đã xác nhận/)).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
  await waitFor(() => expect(api.getOwnTeams).toHaveBeenCalledTimes(2));
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
});

it.each([401, 403, 404, 503])(
  'read %s does not fall back to demo or fabricate empty ownership',
  async (status) => {
    api.getOwnTeams.mockRejectedValueOnce({ response: { status } });
    mount();
    expect(
      (await screen.findByText(api.teamApiError({ response: { status } }))).getAttribute('role'),
    ).toBe('alert');
    expect(screen.queryByRole('button', { name: /Xem đội / })).toBeNull();
    expect(api.getTeam).not.toHaveBeenCalled();
  },
);
it('empty read is explicit and detail failures cannot retain stale Team metadata', async () => {
  api.getTeam.mockRejectedValueOnce({ response: { status: 404 } });
  mount();
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Đội từ server' }));
  expect(await screen.findByRole('alert')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Sửa thông tin đội' })).toBeNull();
});

const acknowledgement = () =>
  screen.getByRole('button', { name: 'Tôi đã kiểm tra danh sách, mở lại biểu mẫu' });
function deferred() {
  let resolve;
  const promise = new Promise((done) => {
    resolve = done;
  });
  return { promise, resolve };
}
async function uncertainCreate(container) {
  api.createTeam.mockRejectedValueOnce({ code: 'ECONNABORTED' });
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');

  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Maybe saved' } });
  fireEvent.submit(document.querySelector('form'));
  await screen.findByText(/Kết quả chưa xác định; biểu mẫu đang khóa/);
}

it('timeout then Back cannot acknowledge a cached list or reopen either mutation form', async () => {
  const { container } = mount();
  await screen.findByText('1 đội sở hữu');
  await uncertainCreate(container);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  expect(acknowledgement().disabled).toBe(true);
  fireEvent.click(acknowledgement());
  expect(api.getOwnTeams).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Đội từ server' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  expect(screen.getByRole('button', { name: 'Sửa thông tin đội' }).disabled).toBe(true);
  expect(acknowledgement().disabled).toBe(true);
  expect(screen.getByText(/Một trang không chứng minh không có đội trùng/)).toBeTruthy();
  expect(screen.getByTestId('rank-panel')).toBeTruthy();
  for (const name of ['Mời thành viên', 'Xóa thành viên', 'Đăng ký giải'])
    expect(screen.queryByRole('button', { name })).toBeNull();
  expect(api.createTeam).toHaveBeenCalledTimes(1);
  expect(api.updateTeam).not.toHaveBeenCalled();
});

it('GET initiated before the unknown outcome cannot reconcile even when it resolves afterwards', async () => {
  const oldRead = deferred();
  const { container } = mount();
  await screen.findByText('1 đội sở hữu');
  api.getOwnTeams.mockReturnValueOnce(oldRead.promise);
  fireEvent.click(screen.getByRole('button', { name: 'Làm mới' }));
  expect(api.getOwnTeams).toHaveBeenCalledTimes(2);
  await uncertainCreate(container);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  await act(async () => oldRead.resolve(paged([{ ...team, name: 'Late pre-timeout GET' }])));
  await screen.findByText('Late pre-timeout GET');
  expect(acknowledgement().disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
  expect(api.createTeam).toHaveBeenCalledTimes(1);
});

it.each(['failed', 'timed-out', 'malformed'])(
  'post-timeout %s GET cannot enable acknowledgement',
  async (kind) => {
    const { container } = mount();
    await screen.findByText('1 đội sở hữu');
    await uncertainCreate(container);
    if (kind === 'malformed') {

      const actualApi = await vi.importActual('@/services/teamService');
      axiosClient.get.mockResolvedValueOnce({
        data: { content: [null], totalElements: 1, totalPages: 1, number: 0 },
      });
      api.getOwnTeams.mockImplementationOnce(actualApi.getOwnTeams);
    } else
      api.getOwnTeams.mockRejectedValueOnce(
        kind === 'failed' ? { response: { status: 503 } } : { code: 'ECONNABORTED' },
      );
    fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
    await waitFor(() => expect(screen.getAllByRole('alert').length).toBe(2));
    expect(api.getOwnTeams).toHaveBeenCalledTimes(2);
    expect(acknowledgement().disabled).toBe(true);
    expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
    expect(api.createTeam).toHaveBeenCalledTimes(1);
    expect(api.updateTeam).not.toHaveBeenCalled();
    if (kind === 'malformed')
      expect(axiosClient.get).toHaveBeenCalledWith('/teams/me', {
        timeout: 15000,
        params: { page: 0, size: 20 },
      });
  },
);

it('fresh post-timeout paginated GET requires explicit acknowledgement and never replays CREATE', async () => {
  api.getOwnTeams.mockResolvedValueOnce(paged([team], 0, 2, 21));
  const freshRead = deferred();
  const { container } = mount();
  await screen.findByText('21 đội sở hữu');
  await uncertainCreate(container);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  expect(acknowledgement().disabled).toBe(true);
  api.getOwnTeams.mockReturnValueOnce(freshRead.promise);
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  expect(api.getOwnTeams).toHaveBeenLastCalledWith(1);
  expect(acknowledgement().disabled).toBe(true);
  await act(async () => freshRead.resolve(paged([team], 1, 2, 21)));
  await waitFor(() => expect(acknowledgement().disabled).toBe(false));
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
  fireEvent.click(acknowledgement());
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');
  expect(screen.getByLabelText('Tên đội').value).toBe('');
  expect(api.createTeam).toHaveBeenCalledTimes(1);
  expect(api.updateTeam).not.toHaveBeenCalled();
});

it('a superseded post-timeout GET cannot unlock after the latest reload fails', async () => {
  const superseded = deferred();
  const { container } = mount();
  await screen.findByText('1 đội sở hữu');
  await uncertainCreate(container);
  api.getOwnTeams
    .mockReturnValueOnce(superseded.promise)
    .mockRejectedValueOnce({ response: { status: 503 } });
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
  expect(api.getOwnTeams).toHaveBeenCalledTimes(2);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
  await waitFor(() => expect(screen.getAllByRole('alert').length).toBe(2));
  await act(async () => superseded.resolve(paged()));
  expect(acknowledgement().disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
  expect(api.createTeam).toHaveBeenCalledTimes(1);
});

it('a second unknown mutation invalidates the successful reconciliation from the previous epoch', async () => {
  const { container } = mount();
  await screen.findByText('1 đội sở hữu');
  await uncertainCreate(container);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
  await waitFor(() => expect(acknowledgement().disabled).toBe(false));
  fireEvent.click(acknowledgement());
  await uncertainCreate(container);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  expect(acknowledgement().disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Tạo đội mới' }).disabled).toBe(true);
  expect(api.getOwnTeams).toHaveBeenCalledTimes(2);
  expect(api.createTeam).toHaveBeenCalledTimes(2);
});

it('unknown UPDATE stays locked through cached Back and unlocks only after fresh reload plus acknowledgement', async () => {
  api.updateTeam.mockRejectedValueOnce({ code: 'ETIMEDOUT' });
  const { container } = mount();
  await detail();
  fireEvent.click(screen.getByRole('button', { name: 'Sửa thông tin đội' }));
  fireEvent.submit(document.querySelector('form'));
  await screen.findByText(/Kết quả chưa xác định; biểu mẫu đang khóa/);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  expect(acknowledgement().disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại để đối soát' }));
  await waitFor(() => expect(acknowledgement().disabled).toBe(false));
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Đội từ server' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  expect(screen.getByRole('button', { name: 'Sửa thông tin đội' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  fireEvent.click(acknowledgement());
  fireEvent.click(screen.getByRole('button', { name: 'Xem đội Đội từ server' }));
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  expect(screen.getByRole('button', { name: 'Sửa thông tin đội' }).disabled).toBe(false);
  expect(api.updateTeam).toHaveBeenCalledTimes(1);
  expect(api.createTeam).not.toHaveBeenCalled();
});

it('matches source detail composition and displays only genuine owner metadata with unavailable controls', async () => {
  api.getTeam.mockResolvedValueOnce({
    ...team,
    ownerName: 'Người sở hữu từ máy chủ',
    description: 'Thông tin thực từ API',
  });
  mount();
  await detail();
  expect(screen.getByTestId('team-detail-layout').className).toContain('lg:grid-cols-3');
  expect(screen.getByText('Chủ đội: Người sở hữu từ máy chủ')).toBeTruthy();
  expect(screen.getByText('Thông tin thực từ API')).toBeTruthy();
  expect(screen.getByRole('heading', { name: 'Thành viên của đội' })).toBeTruthy();
  expect(screen.queryByText(/API inventory|Máy chủ yêu cầu chủ sở hữu|Sửa metadata/)).toBeNull();
  for (const name of ['Mời thành viên', 'Xóa thành viên', 'Đăng ký giải'])
    expect(screen.queryByRole('button', { name })).toBeNull();
});
it('does not create a team if the selected sport became inactive after opening the form', async () => {
  requireActiveSport.mockRejectedValueOnce(new Error(inactiveSportMessage));
  mount();
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');
  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'Still a draft' } });
  fireEvent.submit(document.querySelector('form'));
  expect(await screen.findByText(inactiveSportMessage)).toBeTruthy();
  expect(api.createTeam).not.toHaveBeenCalled();
  expect(screen.getByLabelText('Tên đội').value).toBe('Still a draft');
});

it('does not replay a double submit while a real create response is still pending', async () => {
  const pending = deferred();
  api.createTeam.mockReturnValueOnce(pending.promise);
  const { container } = mount();
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  fireEvent.click(screen.getByRole('button', { name: 'Tạo đội mới' }));
  await pickOption('Môn thể thao của đội', 'Tennis');

  fireEvent.change(screen.getByLabelText('Tên đội'), { target: { value: 'One request' } });
  fireEvent.submit(document.querySelector('form'));
  fireEvent.submit(document.querySelector('form'));
  await waitFor(() => expect(api.createTeam).toHaveBeenCalledTimes(1));
  expect(api.updateTeam).not.toHaveBeenCalled();
  await act(async () => pending.resolve({ ...team, id: 122, name: 'One request' }));
  await waitFor(() => expect(api.getTeam).toHaveBeenCalledWith(122));
  expect(api.createTeam).toHaveBeenCalledTimes(1);
});

it('opens the source-style team query route using the real requested ID and returns to own list', async () => {
  render(
    <MemoryRouter initialEntries={['/my-teams?team=78']}>
      <MyTeams />
    </MemoryRouter>,
  );
  await screen.findByRole('button', { name: 'Sửa thông tin đội' });
  expect(api.getTeam).toHaveBeenCalledWith(78);
  fireEvent.click(screen.getByRole('button', { name: 'Danh sách đội' }));
  await screen.findByRole('button', { name: 'Xem đội Đội từ server' });
  expect(api.getOwnTeams).toHaveBeenCalledTimes(1);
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

it.each([0, 1, 5, 6])(
  'own team pagination is shown only above five server items: %i',
  async (total) => {
    api.getOwnTeams.mockResolvedValue(paged(total ? [team] : [], 0, total ? 2 : 0, total));
    mount();
    await screen.findByText(total + ' đội sở hữu');
    expect(!!screen.queryByRole('navigation', { name: 'Phân trang đội' })).toBe(total > 5);
    if (total) expect(screen.getByText('Bạn là chủ đội')).toBeTruthy();
  },
);

async function pickOption(label, name) {
  await waitFor(() => expect(screen.getByRole('combobox', { name: label }).disabled).toBe(false));
  fireEvent.click(screen.getByRole('combobox', { name: label }));
  fireEvent.click(await screen.findByRole('option', { name, exact: true }));
  await waitFor(() => expect(screen.queryByRole('option', { name, exact: true })).toBeNull());
}
