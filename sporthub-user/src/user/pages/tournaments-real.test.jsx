import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import Page from './tournaments';
import api from '@/config/axiosClient';
import { hasPermission } from '@/services/authz';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(),
  getAuthClaims: () => ({ userId: 10, username: 'owner' }),
}));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({ data: [{ id: 6, name: 'Pickleball' }] }),
}));
let t, registration, members, minimum, available, proof, teams, commandRecords;
const page = (content) => ({
  content,
  number: 0,
  totalPages: content.length ? 1 : 0,
  totalElements: content.length,
});
const member = (id, status = 'ACTIVE') => ({
  membershipId: id + 10,
  teamId: 7,
  userId: id,
  username: 'user' + id,
  displayName: 'Người ' + id,
  teamName: 'Pickleball 1',
  sportName: 'Pickleball',
  teamStatus: 'ACTIVE',
  status,
  invitationGeneration: 1,
  version: 2,
  logoUrl: null,
});
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  commandRecords = new Map();
  hasPermission.mockReturnValue(true);
  registration = null;
  minimum = 1;
  available = true;
  proof = true;
  t = {
    id: '2',
    sportId: '6',
    name: 'ACC_V11_REGISTRATION_01',
    sportName: 'Pickleball',
    status: 'UPCOMING',
    ranked: false,
    registrationAvailable: false,
    registeredTeams: 1,
    maxTeams: 3,
    registrationStart: '2020-01-01',
    registrationEnd: '2098-12-01',
    startDate: '2099-01-01',
    endDate: '2099-01-02',
    venueName: 'Nhà thi đấu thật',
    description: 'Mô tả từ server',
    format: 'ROUND_ROBIN',
    entryFee: 0,
    minPlayersPerTeam: 1,
    maxPlayersPerTeam: 2,
  };
  members = [member(1), member(3, 'INVITED')];
  const own = {
    id: 7,
    ownerUserId: 10,
    ownerName: 'Nguyễn Minh Anh',
    sportId: 6,
    sportName: 'Pickleball',
    name: 'Pickleball 1',
    status: 'ACTIVE',
    description: null,
    logoUrl: null,
    createdAt: null,
    updatedAt: null,
  };
  teams = [
    own,
    { ...own, id: 8, ownerUserId: 20, name: 'Đội người khác' },
    { ...own, id: 9, sportId: 2, name: 'Đội khác môn' },
    { ...own, id: 11, status: 'INACTIVE', name: 'Đội inactive' },
  ];
  api.get.mockImplementation(async (url, options) => {
    if (url === '/tournaments') return { data: page([t]) };
    if (url === '/tournaments/2/competition')
      return {
        data: {
          protocol: 'TOURNAMENT_COMPETITION_V1',
          tournamentId: '2',
          status: 'UPCOMING',
          format: 'UNGENERATED',
          dataStatus: 'PENDING',
          championshipStatus: 'NOT_APPLICABLE',
          finalMatchId: null,
          entries: [],
          groups: [],
          rounds: [],
        },
      };
    if (url === '/tournaments/2') return { data: { ...t } };
    if (url === '/workflows/v2/capabilities')
      return { data: { protocol: 'SEASON_REGISTRATION_V2', available, reason: 'TEST_ONLY' } };
    if (url === '/teams/me') return { data: page(teams) };
    if (url === '/teams/7/members')
      return {
        data: { members: page(members), actorUserId: 10, ownerUserId: 10, teamActive: true },
      };
    if (url === '/workflows/v2/tournaments/2/registrations/own')
      return {
        data: {
          tournamentId: '2',
          teamId: '7',
          seasonId: '1',
          content: registration ? [registration] : [],
        },
      };
    if (url === '/workflows/v2/tournaments/2/registration-preparation') {
      if (!proof) throw { response: { status: 409 } };
      return {
        data: {
          tournamentId: '2',
          teamId: '7',
          seasonId: '1',
          minimum,
          maximum: 2,
          observedAt: '2026-11-30T00:00:00Z',
          players: members
            .filter((m) => m.status === 'ACTIVE')
            .map((m) => ({
              userId: String(m.userId),
              membershipId: String(m.membershipId),
              generation: '1',
            })),
        },
      };
    }
    if (url.includes('/registration-commands/')) {
      const saved = commandRecords.get(url.split('/').at(-1));
      if (!saved) throw { response: { status: 404 } };
      return { data: saved };
    }
    throw Error('UNEXPECTED_GET:' + url);
  });
  api.post.mockImplementation(async (url, body) => {
    const amend = url.endsWith('/amend'),
      version = amend ? '2' : '1';
    registration = {
      id: '90',
      teamId: '7',
      status: 'PENDING',
      version,
      nominationVersion: version,
      nominatedUserIds: body.memberUserIds,
      frozenPlayers: [],
    };
    const response = {
      data: {
        protocol: 'SEASON_REGISTRATION_V2',
        commandId: body.commandId,
        operation: amend ? 'AMEND' : 'SUBMIT',
        fingerprint: 'A'.repeat(64),
        auditId: body.commandId,
        registrationId: '90',
        tournamentId: '2',
        teamId: '7',
        seasonId: '1',
        previousStatus: null,
        status: 'PENDING',
        expectedVersion: amend ? '1' : '0',
        version,
        nominationVersion: version,
        occurredAt: '2026-11-30T00:00:00Z',
        reason: null,
        rosterFingerprint: null,
        frozenPlayers: [],
      },
    };
    commandRecords.set(body.commandId, {
      receipt: response.data,
      memberUserIds: [...body.memberUserIds],
    });
    return response;
  });
});
const mount = (path = '/tournaments/2') =>
  render(
    <MemoryRouter initialEntries={[path]}>
      <Routes>
        <Route path="/tournaments" element={<Page />} />
        <Route path="/tournaments/:id" element={<Page />} />
      </Routes>
    </MemoryRouter>,
  );
it('completed results button navigates to read-only evidence without any Tournament command', async () => {
  t.status = 'COMPLETED';
  const original = api.get.getMockImplementation();
  api.get.mockImplementation((url, options) =>
    url === '/tournaments/2/competition'
      ? Promise.reject({ response: { status: 409 } })
      : original(url, options),
  );
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Xem kết quả' }));
  await screen.findByRole('alert');
  expect(api.get).toHaveBeenCalledWith('/tournaments/2/competition', { timeout: 15000 });
  expect(api.post).not.toHaveBeenCalled();
});
async function register() {
  fireEvent.click(await screen.findByRole('button', { name: 'Đăng ký đội' }));
  fireEvent.click(await screen.findByRole('radio'));
  await screen.findByText(/Yêu cầu/);
}
async function choose() {
  fireEvent.click(await screen.findByRole('checkbox', { name: /Người 1/ }));
  fireEvent.click(screen.getByRole('checkbox', { name: /Tôi xác nhận/ }));
}
it('renders only actual card ID=2 with real dates, status, capacity and venue and opens real detail route', async () => {
  mount('/tournaments');
  const link = await screen.findByRole('link', { name: 'Xem chi tiết ACC_V11_REGISTRATION_01' });
  expect(screen.getByText(/1\/3 đội chính thức/)).toBeTruthy();
  expect(screen.getByText(/Nhà thi đấu thật/)).toBeTruthy();
  expect(screen.queryByText('SportHub Badminton Open 2026')).toBeNull();
  expect(screen.queryByText('Giải đấu từ máy chủ')).toBeNull();
  expect(link.getAttribute('href')).toBe('/tournaments/2');
  fireEvent.click(link);
  await screen.findByText('Mô tả từ server');
  expect(api.get).toHaveBeenCalledWith('/tournaments/2', { timeout: 15000 });
  fireEvent.click(screen.getByRole('button', { name: 'Xem lịch thi đấu' }));
  await screen.findByText('Chưa có lịch thi đấu.');
  expect(api.get).toHaveBeenCalledWith('/tournaments/2/competition', { timeout: 15000 });
  expect(document.querySelector('[data-bracket-match]')).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('only owned ACTIVE same-sport team is selectable, pending member never eligible and owner never inferred', async () => {
  mount();
  await register();
  expect(screen.getAllByRole('radio')).toHaveLength(1);
  expect(screen.queryByText('Đội người khác')).toBeNull();
  expect(screen.getAllByRole('checkbox')).toHaveLength(2);
  expect(screen.queryByRole('checkbox', { name: /Người 3/ })).toBeNull();
  expect(screen.getByText(/Lời mời đang chờ phản hồi/)).toBeTruthy();
  expect(screen.queryByRole('checkbox', { name: 'Nguyễn Minh Anh' })).toBeNull();
  expect(screen.getByRole('img', { name: 'Ảnh đại diện của Nguyễn Minh Anh' })).toBeTruthy();
  expect(screen.getByText('@owner')).toBeTruthy();
  expect(screen.getByText('Đội trưởng')).toBeTruthy();
  expect(screen.getByText('Chưa kích hoạt tư cách cầu thủ')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Kích hoạt tư cách cầu thủ' })).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
});

async function openActivation() {
  fireEvent.click(screen.getByRole('button', { name: 'Kích hoạt tư cách cầu thủ' }));
  return within(await screen.findByRole('dialog', { name: 'Tham gia đội với tư cách cầu thủ' }));
}

const activationReceipt = (data, status, version) => ({
  data: {
    auditId: version,
    membershipId: 20,
    teamId: 7,
    userId: 10,
    actorUserId: 10,
    commandId: data.commandId,
    status,
    version,
    invitationGeneration: 1,
  },
});

it.each(['Hủy', 'Close', 'Escape'])('dismisses activation by %s without sending a command', async (action) => {
  mount();
  await register();
  const dialog = await openActivation();
  expect(dialog.getByText('Pickleball 1')).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
  if (action === 'Escape') await userEvent.keyboard('{Escape}');
  else fireEvent.click(dialog.getByRole('button', { name: action }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(api.post).not.toHaveBeenCalled();
});

it('shows the owner checkbox only after activation and a fresh server preparation', async () => {
    const owner = { ...member(10), displayName: 'Nguyễn Minh Anh', username: 'owner' };
    mount();
    await register();
    const dialog = await openActivation();
    expect(api.post).not.toHaveBeenCalled();
    api.post
      .mockImplementationOnce(async (_, data) => activationReceipt(data, 'INVITED', 1))
      .mockImplementationOnce(async (_, data) => {
        members.push(owner);
        return activationReceipt(data, 'ACTIVE', 2);
      });
    const submit = dialog.getByRole('button', { name: 'Xác nhận tham gia' });
    fireEvent.click(submit);
    fireEvent.click(submit);
    const checkbox = await screen.findByRole('checkbox', { name: 'Nguyễn Minh Anh' });
    expect(api.post.mock.calls.map(([url]) => url)).toEqual([
      '/teams/7/memberships/10/invite',
      '/teams/7/memberships/10/accept',
    ]);
    expect(api.post.mock.calls[0][1]).toMatchObject({ invitationGeneration: 0, expectedVersion: 0 });
    expect(api.post.mock.calls[1][1]).toMatchObject({ invitationGeneration: 1, expectedVersion: 1 });
    expect(checkbox.checked).toBe(false);
    expect(screen.getByRole('checkbox', { name: 'Người 1' })).toBeTruthy();
    expect(screen.queryByRole('button', { name: 'Kích hoạt tư cách cầu thủ' })).toBeNull();
    fireEvent.click(checkbox);
    expect(screen.getByText('Đã chọn 1/2 cầu thủ')).toBeTruthy();
});

it.each([false, true])('blocks resending activation after an unknown result, invite confirmed=%s', async (invited) => {
  if (invited) api.post.mockImplementationOnce(async (_, data) => activationReceipt(data, 'INVITED', 1));
  api.post.mockRejectedValueOnce(new Error('timeout'));
  const view = mount();
  await register();
  const dialog = await openActivation();
  fireEvent.click(dialog.getByRole('button', { name: 'Xác nhận tham gia' }));
  const alert = await dialog.findByRole('alert');
  expect(alert.textContent).toMatch(invited ? /Lời mời đã được tạo/ : /Chưa xác định được kết quả/);
  expect(dialog.getByRole('button', { name: 'Xác nhận tham gia' }).disabled).toBe(true);
  expect(api.post).toHaveBeenCalledTimes(invited ? 2 : 1);
  view.unmount();
  mount();
  await register();
  expect(screen.queryByRole('button', { name: 'Kích hoạt tư cách cầu thủ' })).toBeNull();
  expect(screen.queryByRole('checkbox', { name: 'Nguyễn Minh Anh' })).toBeNull();
  expect(api.post).toHaveBeenCalledTimes(invited ? 2 : 1);
});
it('shows the opening time for a ranked registration conflict and loads only prepared players on retry', async () => {
  t.ranked = true;
  t.registrationStart = '2026-12-04';
  let beforeOpening = true;
  const request = api.get.getMockImplementation();
  api.get.mockImplementation((url, options) =>
    beforeOpening && url.endsWith('/registration-preparation')
      ? Promise.reject({
          response: { status: 409, data: { message: 'REGISTRATION_NOT_OPEN_YET' } },
        })
      : request(url, options),
  );
  mount();
  fireEvent.click(
    await screen.findByRole('button', { name: /^(Đăng ký đội|Xem đăng ký của đội)$/ }),
  );
  fireEvent.click(await screen.findByRole('radio'));
  expect((await screen.findByRole('alert')).textContent).toMatch(
    /chưa mở đăng ký.*07:00.*04\/12\/2026.*giờ Việt Nam/i,
  );
  expect(screen.queryByRole('checkbox', { name: /Người 1/ })).toBeNull();
  expect(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).disabled).toBe(true);
  beforeOpening = false;
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái và người chơi' }));
  expect((await screen.findByRole('checkbox', { name: /Người 1/ })).checked).toBe(false);
  expect(screen.queryByRole('checkbox', { name: /Người 3|owner/ })).toBeNull();
  expect(screen.queryByRole('alert')).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('minimum roster from server disables one-player submission and explains missing player', async () => {
  minimum = 2;
  mount();
  await register();
  await choose();
  expect(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).disabled).toBe(true);
  expect(screen.getByText(/cần ít nhất 2/)).toBeTruthy();
  expect(api.post).not.toHaveBeenCalled();
});
it('submits exact SUBMIT DTO with UUID and explicit nominees then GETs PENDING; refresh never replays', async () => {
  const first = mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText(/Đã gửi đăng ký thành công!/);
  expect(api.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/2/registrations',
    {
      commandId: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab]/),
      teamId: '7',
      memberUserIds: ['1'],
    },
    { timeout: 15000 },
  );
  expect(screen.getByText('Đăng ký đã được gửi')).toBeTruthy();
  expect(screen.queryByText(/Đã được duyệt ·/)).toBeNull();
  first.unmount();
  mount();
  await register();
  await screen.findByText('Đăng ký đã được gửi');
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('APPROVED readback disables nomination editing and does not fabricate new registration', async () => {
  registration = {
    id: '90',
    teamId: '7',
    status: 'APPROVED',
    version: '2',
    nominationVersion: '1',
    nominatedUserIds: ['1'],
    frozenPlayers: [],
  };
  mount();
  await register();
  await screen.findByText('Đội đã được duyệt tham gia giải');
  expect(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).disabled).toBe(true);
  expect(api.post).not.toHaveBeenCalled();
});
it.each([
  ['PENDING', 'Chờ duyệt'],
  ['APPROVED', 'Đã duyệt'],
  ['REJECTED', 'Bị từ chối'],
])('renders %s from the saved nominees and keeps draft selection separate', async (status, badge) => {
  members.push({ ...member(10), displayName: 'Nguyễn Minh Anh' });
  registration = {
    id: '90',
    teamId: '7',
    status,
    version: status === 'PENDING' ? '1' : '2',
    nominationVersion: '1',
    nominatedUserIds: ['10', '99'],
    frozenPlayers: [],
  };
  mount();
  await register();
  const card = within(screen.getByRole('region', { name: 'Trạng thái đăng ký' }));
  if (status === 'PENDING') {
    fireEvent.click(screen.getByRole('checkbox', { name: 'Người 1' }));
    expect(screen.getByText('Đã chọn 1/2 cầu thủ')).toBeTruthy();
  }
  expect(card.getByText(badge)).toBeTruthy();
  expect(card.getByText('Pickleball 1')).toBeTruthy();
  expect(card.getByText('2 cầu thủ đã đề cử')).toBeTruthy();
  expect(card.getByText('Nguyễn Minh Anh')).toBeTruthy();
  expect(card.getByText('Đội trưởng')).toBeTruthy();
  expect(card.getByText('Chưa tải được tên cầu thủ')).toBeTruthy();
  expect(card.queryByText('Người 1')).toBeNull();
  expect(card.queryByText(/Phiên bản|Lần đề cử|99/)).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('PENDING supports explicit amend command and version, never another SUBMIT', async () => {
  registration = {
    id: '90',
    teamId: '7',
    status: 'PENDING',
    version: '1',
    nominationVersion: '1',
    nominatedUserIds: ['1'],
    frozenPlayers: [],
  };
  mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Lưu đề cử mới' }));
  await screen.findByText('Đăng ký đã được gửi');
  expect(api.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/2/registrations/90/amend',
    expect.objectContaining({ expectedVersion: '1', memberUserIds: ['1'] }),
    { timeout: 15000 },
  );
});
it.each([400, 401, 403, 404, 409, 422, 503])(
  'HTTP %s errors show truthful failure without implicit retry or fake PENDING',
  async (status) => {
    api.post.mockRejectedValue({ response: { status } });
    mount();
    await register();
    await choose();
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
    await screen.findByRole('alert');
    expect(api.post).toHaveBeenCalledTimes(1);
    expect(registration).toBeNull();
    expect(screen.queryByText(/Đã gửi đăng ký thành công!/)).toBeNull();
  },
);
it('revoked membership/proof blocks submit on recheck, without posting', async () => {
  mount();
  await register();
  await choose();
  proof = false;
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByRole('alert');
  expect(api.post).not.toHaveBeenCalled();
});
it('runtime OFF and no registration permission keep button disabled', async () => {
  available = false;
  const first = mount();
  await screen.findByText(/Đăng ký chưa khả dụng/);
  expect(screen.getByRole('button', { name: 'Đăng ký đội' }).disabled).toBe(true);
  first.unmount();
  available = true;
  hasPermission.mockReturnValue(false);
  mount();
  await screen.findByText(/Bạn cần đăng nhập/);
  expect(screen.getByRole('button', { name: 'Đăng ký đội' }).disabled).toBe(true);
  expect(api.post).not.toHaveBeenCalled();
});
it('timeout survives remount; matching PENDING without a command receipt cannot clear unknown', async () => {
  api.post.mockImplementation(async (url, body) => {
    registration = {
      id: '90',
      teamId: '7',
      status: 'PENDING',
      version: '1',
      nominationVersion: '1',
      nominatedUserIds: body.memberUserIds,
      frozenPlayers: [],
    };
    throw Error('TIMEOUT');
  });
  const first = mount();
  await register();
  await choose();
  fireEvent.submit(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).closest('form'));
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  expect(screen.queryByRole('button', { name: 'Lưu đề cử mới' })).toBeNull();
  first.unmount();
  mount();
  await register();
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  expect(screen.getByRole('button', { name: 'Lưu đề cử mới' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText(/Chưa có đủ bằng chứng xác nhận lệnh gốc/);
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(sessionStorage.length).toBe(1);
  expect(screen.getByRole('button', { name: 'Lưu đề cử mới' }).disabled).toBe(true);
});
it('unknown with no committed registration stays unresolved after GET, never resubmits', async () => {
  api.post.mockRejectedValue({ response: { status: 500 } });
  mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText(/Chưa có đủ bằng chứng xác nhận lệnh gốc/);
  expect(sessionStorage.length).toBe(1);
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('filters and pagination use server contracts and never a mock list', async () => {
  const get = api.get.getMockImplementation();
  api.get.mockImplementation((url, o) =>
    url === '/tournaments'
      ? Promise.resolve({
          data: { content: [t], number: o.params.page, totalPages: 2, totalElements: 21 },
        })
      : get(url, o),
  );
  mount('/tournaments');
  fireEvent.click(await screen.findByRole('button', { name: 'Sau' }));
  await waitFor(() =>
    expect(api.get).toHaveBeenLastCalledWith(
      '/tournaments',
      expect.objectContaining({ params: expect.objectContaining({ page: 1 }) }),
    ),
  );
  const calls = api.get.mock.calls.length;
  await chooseDropdownOption(screen.getByLabelText('Môn thể thao'), '6');
  expect(api.get.mock.calls.length).toBe(calls);
  fireEvent.click(screen.getByRole('button', { name: 'Lọc giải đấu' }));
  await waitFor(() =>
    expect(api.get).toHaveBeenLastCalledWith(
      '/tournaments',
      expect.objectContaining({ params: expect.objectContaining({ page: 0, sportId: '6' }) }),
    ),
  );
});
it('closed registration still reads APPROVED state but never permits new submission', async () => {
  t.registrationEnd = '2020-01-02';
  proof = false;
  registration = {
    id: '90',
    teamId: '7',
    status: 'APPROVED',
    version: '2',
    nominationVersion: '1',
    nominatedUserIds: ['1'],
    frozenPlayers: [],
  };
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Xem đăng ký của đội' }));
  fireEvent.click(await screen.findByRole('radio'));
  await screen.findByText('Đội đã được duyệt tham gia giải');
  expect(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).disabled).toBe(true);
  expect(api.post).not.toHaveBeenCalled();
});
it('zero ACTIVE members cannot fabricate owner eligibility or satisfy minimum', async () => {
  members = [member(3, 'INVITED')];
  mount();
  await register();
  expect(screen.getByText(/Đội chỉ có 0 cầu thủ/)).toBeTruthy();
  expect(screen.queryByRole('checkbox', { name: /Người/ })).toBeNull();
  expect(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }).disabled).toBe(true);
  expect(api.post).not.toHaveBeenCalled();
});
it('POST receipt followed by failed GET keeps unresolved state instead of reporting success', async () => {
  const get = api.get.getMockImplementation(),
    post = api.post.getMockImplementation();
  let accepted = false;
  api.post.mockImplementation(async (url, body) => {
    const response = await post(url, body);
    accepted = true;
    return response;
  });
  api.get.mockImplementation((url, o) =>
    accepted && url.endsWith('/registrations/own')
      ? Promise.reject({ response: { status: 503 } })
      : get(url, o),
  );
  mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  expect(screen.queryByText(/Đã gửi đăng ký thành công!/)).toBeNull();
  expect(sessionStorage.length).toBe(1);
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('maximum roster locks additional selections, keeps explicit selected count and never adds owner', async () => {
  members = [member(1), member(2), member(4)];
  mount();
  await register();
  fireEvent.click(screen.getByRole('checkbox', { name: /Người 1/ }));
  fireEvent.click(screen.getByRole('checkbox', { name: /Người 2/ }));
  expect(screen.getByRole('checkbox', { name: /Người 4/ }).disabled).toBe(true);
  expect(screen.getByText(/Tối đa 2 vận động viên/)).toBeTruthy();
  expect(screen.getByText(/Đã chọn 2\/2 cầu thủ/)).toBeTruthy();
  fireEvent.click(screen.getByRole('checkbox', { name: /Người 1/ }));
  expect(screen.getByRole('checkbox', { name: /Người 4/ }).disabled).toBe(false);
  expect(api.post).not.toHaveBeenCalled();
});
it('detail renders authoritative three-team round robin in Vietnamese despite legacy SINGLE_ELIMINATION', async () => {
  t.format = 'SINGLE_ELIMINATION';
  t.registeredTeams = 3;
  t.competitionFormat = {
    atCapacity: { kind: 'ROUND_ROBIN', teamCount: 3, groups: 1, initialMatches: 3 },
    withApprovedTeams: { kind: 'ROUND_ROBIN', teamCount: 3, groups: 1, initialMatches: 3 },
  };
  mount();
  await screen.findByText(/Dự kiến khi đủ số đội tối đa: Vòng tròn/);
  expect(screen.getByText(/Theo số đội đã duyệt hiện tại: Vòng tròn/)).toBeTruthy();
  expect(screen.queryByText(/SINGLE_ELIMINATION/)).toBeNull();
  expect(api.post).not.toHaveBeenCalled();
});
it('historical accepted receipt plus a later valid PENDING revision confirms success without another POST', async () => {
  const post = api.post.getMockImplementation();
  api.post.mockImplementation(async (u, b) => {
    const response = await post(u, b);
    registration = { ...registration, version: '2', nominationVersion: '2' };
    return response;
  });
  mount();
  await register();
  await choose();
  const submit = screen.getByRole('button', { name: 'Xác nhận đăng ký đội' });
  fireEvent.click(submit);
  fireEvent.click(submit);
  await screen.findByText('Đã gửi đăng ký thành công!');
  expect(
    screen.getByText(
      'Đang chờ Ban tổ chức xét duyệt',
    ),
  ).toBeTruthy();
  expect(screen.getByText('Đăng ký đã được gửi')).toBeTruthy();
  expect(sessionStorage.length).toBe(0);
  expect(api.post).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái và người chơi' }));
  await screen.findByText(/Yêu cầu/);
  expect(screen.queryByText('Đã gửi đăng ký thành công!')).toBeNull();
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('review advances request version but not nomination revision, and only server APPROVED produces approval feedback', async () => {
  const post = api.post.getMockImplementation();
  api.post.mockImplementation(async (u, b) => {
    const response = await post(u, b);
    registration = { ...registration, status: 'APPROVED', version: '2', nominationVersion: '1' };
    return response;
  });
  mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText('Đội của bạn đã được duyệt tham gia giải!');
  expect(screen.getByText('Đội đã được duyệt tham gia giải')).toBeTruthy();
  expect(screen.queryByText('Đã gửi đăng ký thành công!')).toBeNull();
  expect(sessionStorage.length).toBe(0);
  expect(api.post).toHaveBeenCalledTimes(1);
});
it.each([{ id: '91' }, { nominatedUserIds: ['99'] }])(
  'accepted POST with different readback %j remains unresolved',
  async (change) => {
    const post = api.post.getMockImplementation();
    api.post.mockImplementation(async (u, b) => {
      const response = await post(u, b);
      registration = { ...registration, ...change };
      return response;
    });
    mount();
    await register();
    await choose();
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
    await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
    expect(screen.queryByText('Đã gửi đăng ký thành công!')).toBeNull();
    expect(sessionStorage.length).toBe(1);
    fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
    await screen.findByText(/Chưa có đủ bằng chứng xác nhận lệnh gốc/);
    expect(sessionStorage.length).toBe(1);
    expect(api.post).toHaveBeenCalledTimes(1);
  },
);
it('retained valid receipt survives failed GET and remount; matching GET-only recovery clears exactly that intent', async () => {
  const get = api.get.getMockImplementation(),
    post = api.post.getMockImplementation();
  let fail = false;
  api.post.mockImplementation(async (u, b) => {
    const response = await post(u, b);
    fail = true;
    return response;
  });
  api.get.mockImplementation((u, o) =>
    fail && u.endsWith('/registrations/own')
      ? Promise.reject({ response: { status: 503 } })
      : get(u, o),
  );
  const first = mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  const marker = JSON.parse(sessionStorage.getItem(sessionStorage.key(0)));
  expect(marker.receipt.commandId).toBe(marker.commandId);
  first.unmount();
  fail = false;
  mount();
  await register();
  expect(screen.getByRole('button', { name: 'Lưu đề cử mới' }).disabled).toBe(true);
  expect(screen.queryByText('Đã gửi đăng ký thành công!')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText('Đã gửi đăng ký thành công!');
  expect(sessionStorage.length).toBe(0);
  expect(api.post).toHaveBeenCalledTimes(1);
});
it('a delayed older team read cannot overwrite the newer confirmed registration head', async () => {
  const get = api.get.getMockImplementation(),
    post = api.post.getMockImplementation();
  let fail = false,
    hold = false,
    release;
  api.post.mockImplementation(async (u, b) => {
    const response = await post(u, b);
    fail = true;
    return response;
  });
  api.get.mockImplementation(async (u, o) => {
    if (fail && u.endsWith('/registrations/own')) throw { response: { status: 503 } };
    if (hold && u === '/teams/7/members') {
      await new Promise((resolve) => {
        release = resolve;
      });
      hold = false;
    }
    return get(u, o);
  });
  mount();
  await register();
  await choose();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận đăng ký đội' }));
  await screen.findByText(/Chưa xác minh được kết quả gửi đăng ký/);
  fail = false;
  hold = true;
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại trạng thái và người chơi' }));
  await waitFor(() => expect(release).toBeTypeOf('function'));
  registration = { ...registration, status: 'APPROVED', version: '2', nominationVersion: '1' };
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText('Đội của bạn đã được duyệt tham gia giải!');
  release();
  await waitFor(() =>
    expect(api.get.mock.calls.filter(([u]) => u.endsWith('/registration-preparation')).length).toBe(
      3,
    ),
  );
  expect(screen.getByText('Đội đã được duyệt tham gia giải')).toBeTruthy();
  expect(screen.queryByText('Đăng ký đã được gửi')).toBeNull();
  expect(api.post).toHaveBeenCalledTimes(1);
});
const oldCommand = '66c895b4-ea30-4ef4-8019-27ac86c6f98d';
function legacyCommand(operation = 'SUBMIT', status = 'PENDING') {
  const amend = operation === 'AMEND',
    version = amend ? '3' : '1';
  const saved = {
    protocol: 'SEASON_REGISTRATION_V2',
    commandId: oldCommand,
    operation,
    fingerprint: 'A'.repeat(64),
    auditId: oldCommand,
    registrationId: '90',
    tournamentId: '2',
    teamId: '7',
    seasonId: '1',
    previousStatus: amend ? 'PENDING' : null,
    status: 'PENDING',
    expectedVersion: amend ? '2' : '0',
    version,
    nominationVersion: version,
    occurredAt: '2026-11-30T00:00:00Z',
    reason: null,
    rosterFingerprint: null,
    frozenPlayers: [],
  };
  registration = {
    id: '90',
    teamId: '7',
    status,
    version: amend ? '4' : status === 'APPROVED' ? '2' : '1',
    nominationVersion: amend && status === 'PENDING' ? '4' : version,
    nominatedUserIds: ['1'],
    frozenPlayers: [],
  };
  commandRecords.set(oldCommand, { receipt: saved, memberUserIds: ['1'] });
  sessionStorage.setItem(
    'tournament-registration:pending:10:2',
    JSON.stringify({
      teamId: '7',
      commandId: oldCommand,
      players: ['1'],
      version: saved.expectedVersion,
      operation,
    }),
  );
}
it.each(['SUBMIT', 'AMEND'])(
  'recovers original legacy %s command by GET after remount without receipt or POST replay',
  async (operation) => {
    legacyCommand(operation);
    const first = mount();
    await register();
    expect(screen.getByRole('button', { name: 'Lưu đề cử mới' }).disabled).toBe(true);
    first.unmount();
    mount();
    await register();
    fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
    await screen.findByText(
      operation === 'AMEND' ? 'Đã cập nhật đề cử thành công!' : 'Đã gửi đăng ký thành công!',
    );
    expect(sessionStorage.length).toBe(0);
    expect(api.post).not.toHaveBeenCalled();
    expect(api.get).toHaveBeenCalledWith(
      '/workflows/v2/tournaments/2/registration-commands/' + oldCommand,
      { timeout: 15000, params: { teamId: '7' } },
    );
  },
);
it('recovery only reports approval from server APPROVED, preserving the original AMEND receipt', async () => {
  legacyCommand('AMEND', 'APPROVED');
  mount();
  await register();
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText('Đội của bạn đã được duyệt tham gia giải!');
  expect(screen.getByText('Đội đã được duyệt tham gia giải')).toBeTruthy();
  expect(sessionStorage.length).toBe(0);
  expect(api.post).not.toHaveBeenCalled();
});
it.each([403, 404, 409, 503])(
  'recovery HTTP %s cannot clear even matching PENDING state',
  async (status) => {
    legacyCommand();
    const get = api.get.getMockImplementation();
    api.get.mockImplementation((u, o) =>
      u.includes('/registration-commands/') ? Promise.reject({ response: { status } }) : get(u, o),
    );
    mount();
    await register();
    fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
    await screen.findByText(/Chưa có đủ bằng chứng xác nhận lệnh gốc/);
    expect(sessionStorage.length).toBe(1);
    expect(screen.getByRole('button', { name: 'Lưu đề cử mới' }).disabled).toBe(true);
    expect(api.post).not.toHaveBeenCalled();
  },
);
it('matching current nominees cannot authenticate a different historical nominee set or command UUID', async () => {
  legacyCommand();
  commandRecords.get(oldCommand).memberUserIds = ['99'];
  mount();
  await register();
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await screen.findByText(/Chưa có đủ bằng chứng xác nhận lệnh gốc/);
  expect(sessionStorage.length).toBe(1);
  commandRecords.get(oldCommand).memberUserIds = ['1'];
  commandRecords.get(oldCommand).receipt.commandId = '76c895b4-ea30-4ef4-8019-27ac86c6f98d';
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu đăng ký' }));
  await waitFor(() =>
    expect(api.get.mock.calls.filter(([u]) => u.includes('/registration-commands/')).length).toBe(
      2,
    ),
  );
  expect(sessionStorage.length).toBe(1);
  expect(api.post).not.toHaveBeenCalled();
});

it('uses tournament image before venue image and falls back after a failed load', async () => {
  t.bannerUrl = 'https://example.com/tournament.png';
  t.venueImageUrl = 'https://example.com/venue.png';
  mount('/tournaments');
  const image = await screen.findByRole('img', { name: 'Ảnh ACC_V11_REGISTRATION_01' });
  expect(image.getAttribute('src')).toBe(t.bannerUrl);
  fireEvent.error(image);
  expect(image.getAttribute('src')).toBe(t.venueImageUrl);
});
it('old tournaments without a custom image use their venue image', async () => {
  t.venueImageUrl = 'https://example.com/venue.png';
  mount();
  const image = await screen.findByRole('img', { name: 'Ảnh ACC_V11_REGISTRATION_01' });
  expect(image.getAttribute('src')).toBe(t.venueImageUrl);
  expect(api.post).not.toHaveBeenCalled();
});
