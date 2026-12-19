import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import userEvent from '@testing-library/user-event';
import Page from '@/admin/pages/tournaments';
import client from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/sportService', () => ({
  getSports: async () => ({
    data: {
      content: [{ id: 6, name: 'Pickleball', status: 'ACTIVE', defaultMatchDurationMinutes: 30 }],
      totalPages: 1,
    },
  }),
}));
vi.mock('@/services/authz', () => ({
  getAuthClaims: () => ({
    userId: 10,
    isAuthenticated: true,
    roles: ['ROLE_ADMIN'],
    permissions: permitted ? ['MANAGE_TOURNAMENTS'] : [],
  }),
  hasPermission: () => permitted,
}));
let tournament, entries, closed, inventoryFailure, permitted;
const frozen = {
  userId: '8',
  fullName: 'Nguyễn Văn An',
  membershipId: '5',
  generation: '1',
  ranked: false,
  rankId: null,
  enrollmentId: null,
  rating: null,
  tier: null,
};
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  closed = false;
  inventoryFailure = false;
  permitted = true;
  tournament = {
    id: 3,
    name: 'ACC_V11_FULL_FLOW_01',
    sportId: 6,
    sportName: 'Pickleball',
    status: 'UPCOMING',
    description: 'Giải thử nghiệm',
    registrationStart: '2026-11-30',
    registrationEnd: '2026-12-01',
    startDate: '2026-12-02',
    endDate: '2026-12-03',
    maxTeams: 3,
    ranked: false,
    minPlayersPerTeam: 1,
    maxPlayersPerTeam: 2,
    matchDurationMinutes: 30,
    breakDurationMinutes: 5,
    version: 1,
    editable: true,
    registeredTeams: 0,
    approvedTeams: 0,
    matches: 0,
    options: {
      fourTeams: 'Knockout',
      twelveTeams: 'ThreeGroups',
      hasFinal: false,
      hasThirdPlace: false,
      tieBreaker: 'H2hFirst',
    },
  };
  entries = [
    {
      id: '11',
      teamId: '7',
      status: 'PENDING',
      version: '1',
      nominationVersion: '1',
      nominatedUserIds: ['8'],
      nominatedPlayers: [{ userId: '8', fullName: 'Nguyễn Văn An' }],
      teamName: 'Đội Sao Mai',
      frozenPlayers: [],
    },
  ];
  client.get.mockImplementation(async (url, options) => {
    if (url === '/admin/tournaments')
      return { data: { content: [{ ...tournament }], number: 0, totalElements: 1, totalPages: 1 } };
    if (url === '/admin/tournaments/3') return { data: { ...tournament } };
    if (url === '/workflows/v2/capabilities')
      return {
        data: { protocol: 'SEASON_REGISTRATION_V2', available: true, reason: 'TEST_BOUNDARY' },
      };
    if (url === '/workflows/v2/tournaments/3/registrations') {
      if (inventoryFailure) throw { response: { status: 503 } };
      const filter = options?.params?.status;
      const count = (s) => String(entries.filter((e) => e.status === s).length);
      const content = entries.filter((e) => !filter || e.status === filter);
      return {
        data: {
          tournamentId: '3',
          seasonId: '1',
          pending: count('PENDING'),
          approved: count('APPROVED'),
          rejected: count('REJECTED'),
          maximum: '3',
          closed,
          closeVersion: closed ? '2' : '1',
          readyForStart: false,
          page: options.params.page,
          size: 20,
          total: String(content.length),
          content,
        },
      };
    }
    if (url === '/workflows/v2/tournaments/3/registrations/11/approval-preview')
      return {
        data: {
          registrationId: '11',
          expectedVersion: '1',
          frozen: false,
          ranked: false,
          seasonId: '1',
          observedAt: '2026-11-30T00:00:00Z',
          proposedPlayers: [frozen],
        },
      };
    if (url === '/admin/tournaments/3/competition-capabilities')
      return { data: { available: false } };
    if (url === '/staff/matches') throw { response: { status: 503 } };
    throw Error('UNEXPECTED_READ:' + url);
  });
  client.post.mockImplementation(async (url, body) => {
    if (url.endsWith('/registration-close')) {
      closed = true;
      return {
        data: {
          protocol: 'SEASON_REGISTRATION_V2',
          commandId: body.commandId,
          tournamentId: '3',
          seasonId: '1',
          version: '2',
          fingerprint: 'A'.repeat(64),
          occurredAt: '2026-11-30T00:00:00Z',
        },
      };
    }
    const approve = url.endsWith('/approve');
    entries = [
      {
        ...entries[0],
        status: approve ? 'APPROVED' : 'REJECTED',
        version: '2',
        frozenPlayers: approve ? [frozen] : [],
        rejectionReason: body.reason,
      },
    ];
    return {
      data: {
        protocol: 'SEASON_REGISTRATION_V2',
        commandId: body.commandId,
        operation: approve ? 'APPROVE' : 'REJECT',
        auditId: body.commandId,
        fingerprint: 'A'.repeat(64),
        registrationId: '11',
        tournamentId: '3',
        teamId: '7',
        seasonId: '1',
        expectedVersion: '1',
        version: '2',
        nominationVersion: '1',
        occurredAt: '2026-11-30T00:00:00Z',
        status: approve ? 'APPROVED' : 'REJECTED',
        rosterFingerprint: approve ? 'B'.repeat(64) : null,
        frozenPlayers: approve ? [frozen] : [],
      },
    };
  });
});
async function open({ approved = false } = {}) {
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
  fireEvent.click(await screen.findByRole('button', { name: 'Xem ACC_V11_FULL_FLOW_01' }));
  const dialog = await screen.findByRole('dialog');
  if (approved) {
    fireEvent.click(within(dialog).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
    await within(dialog).findByText('Đội hình đã chốt');
  } else {
    await within(dialog).findByRole('button', { name: 'Xem và duyệt' });
  }
  return dialog;
}
it('pending defaults to registration, summary uses API counts, modal has viewport layout and tabs preserve filter/state', async () => {
  const dialog = await open();
  expect(
    within(dialog).getByRole('tab', { name: 'Đăng ký & duyệt đội' }).getAttribute('aria-selected'),
  ).toBe('true');
  expect(dialog.className).toContain('sm:w-[95vw]');
  expect(dialog.className).toContain('sm:max-w-[1440px]');
  expect(dialog.className).toContain('overflow-hidden');
  const before = client.get.mock.calls.filter(([u]) => u.endsWith('/registrations')).length;
  await chooseDropdownOption(within(dialog).getByLabelText('Lọc trạng thái đăng ký'), 'PENDING');
  await waitFor(() =>
    expect(client.get.mock.calls.filter(([u]) => u.endsWith('/registrations')).length).toBe(
      before + 1,
    ),
  );
  fireEvent.click(within(dialog).getByRole('tab', { name: 'Tổng quan' }));
  const term = within(dialog).getByText('Tổng số đăng ký');
  expect(term.parentElement.textContent).toContain('1');
  expect(within(dialog).getByText('Đã duyệt / sức chứa').parentElement.textContent).toContain(
    '0/3',
  );
  expect(within(dialog).getByText('Đăng ký chưa đóng')).toBeTruthy();
  fireEvent.click(within(dialog).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
  fireEvent.click(within(dialog).getByRole('button', { name: 'Tải lại đăng ký' }));
  await waitFor(() =>
    expect(client.get.mock.calls.filter(([u]) => u.endsWith('/registrations')).length).toBe(
      before + 2,
    ),
  );
  fireEvent.click(within(dialog).getByRole('tab', { name: 'Tổng quan' }));
  expect(within(dialog).getByRole('tab', { name: 'Tổng quan' }).getAttribute('aria-selected')).toBe(
    'true',
  );
  fireEvent.click(within(dialog).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
  expect(within(dialog).getByLabelText('Lọc trạng thái đăng ký').dataset.value).toBe('PENDING');
  expect(client.post).not.toHaveBeenCalled();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Đóng' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});
it.each([null, 'https://example.invalid/player-avatar.jpg'])(
  'renders approval avatar from preview (%s), with initials if missing or broken',
  async (avatarUrl) => {
    const get = client.get.getMockImplementation();
    client.get.mockImplementation(async (url, options) => {
      const response = await get(url, options);
      if (url.endsWith('/approval-preview'))
        response.data.proposedPlayers = [{ ...frozen, avatarUrl }];
      return response;
    });
    const outer = await open();
    fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
    const dialog = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
    const avatar = await within(dialog).findByRole('img', { name: 'Ảnh đại diện của Nguyễn Văn An' });
    const image = avatar.querySelector('img');
    if (avatarUrl) {
      expect(image.getAttribute('src')).toBe(avatarUrl);
      expect(image.classList.contains('object-cover')).toBe(true);
      fireEvent.load(image);
      expect(image.classList.contains('invisible')).toBe(false);
      fireEvent.error(image);
      expect(image.classList.contains('invisible')).toBe(true);
    } else {
      expect(image).toBeNull();
    }
    expect(within(avatar).getByText('VA')).toBeTruthy();
    expect(client.post).not.toHaveBeenCalled();
  },
);
it('shows the nominated player profile on hover and keyboard focus without writing', async () => {
  const person = entries[0].nominatedPlayers[0];
  const email = 'nguyen.' + 'a'.repeat(75) + '@example.invalid';
  Object.assign(person, {
    username: 'nguyen' + 'a'.repeat(50),
    email,
    avatarUrl: 'https://example.invalid/avatar.png',
    currentRankTier: 'GOLD',
    currentElo: 1200,
  });
  const user = userEvent.setup();
  const outer = await open();
  const trigger = await within(outer).findByRole('button', { name: /Nguyễn Văn An: Hồ sơ cầu thủ/ });
  await user.hover(trigger);
  const emailField = await screen.findByText(email);
  expect(emailField.getAttribute('title')).toBe(email);
  expect(emailField.classList.contains('truncate')).toBe(true);
  expect(screen.getByText(person.username).getAttribute('title')).toBe(person.username);
  expect(screen.getByText('Xếp hạng hiện tại · Pickleball')).toBeTruthy();
  expect(screen.getByText('1200 Elo')).toBeTruthy();
  const avatar = screen.getByRole('img', { name: 'Ảnh đại diện của Nguyễn Văn An' });
  expect(avatar.querySelector('img').getAttribute('src')).toBe(person.avatarUrl);
  await user.unhover(trigger);
  await waitFor(() => expect(screen.queryByText(email)).toBeNull());
  await user.tab();
  const focus = vi.spyOn(trigger, 'matches').mockImplementation((selector) => selector === ':focus-visible');
  try {
    fireEvent.focus(trigger);
    expect(await screen.findByText(email)).toBeTruthy();
  } finally {
    focus.mockRestore();
  }
  expect(client.post).not.toHaveBeenCalled();
});

it('opens the frozen player profile on click and labels the saved Elo separately', async () => {
  entries[0] = {
    ...entries[0],
    status: 'APPROVED',
    version: '2',
    frozenPlayers: [{ ...frozen, ranked: true, rankId: '9', enrollmentId: '10', tier: 'SILVER', rating: 810 }],
  };
  const outer = await open({ approved: true });
  const [, trigger] = within(outer).getAllByRole('button', { name: /Nguyễn Văn An: Hồ sơ cầu thủ/ });
  fireEvent.click(trigger);
  expect(await screen.findByText('Xếp hạng lúc duyệt · Pickleball')).toBeTruthy();
  expect(screen.getByText('810 Elo')).toBeTruthy();
  expect(screen.getAllByText('Chưa có thông tin').length).toBeGreaterThanOrEqual(2);
  const avatar = screen.getByRole('img', { name: 'Ảnh đại diện của Nguyễn Văn An' });
  expect(within(avatar).getByText('VA')).toBeTruthy();
  expect(client.post).not.toHaveBeenCalled();
});

it('preview is READ only; explicit confirmation approves once and verifies GET state before rendering frozen roster', async () => {
  const outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
  const confirm = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
  await within(confirm).findByText(/Nguyễn Văn An/);
  expect(client.post).not.toHaveBeenCalled();
  expect(outer.hasAttribute('data-nested-dialog-open')).toBe(true);
  expect(within(confirm).getByText(/Đội hình sẽ được khóa/)).toBeTruthy();
  expect(within(confirm).getByText('Đội Sao Mai')).toBeTruthy();
  expect(within(confirm).getByText('Pickleball')).toBeTruthy();
  expect(within(confirm).getByText('Đã duyệt 0/3 đội · Còn 3 suất')).toBeTruthy();
  expect(within(confirm).getByRole('img', { name: 'Ảnh đại diện của Nguyễn Văn An' })).toBeTruthy();
  expect(within(confirm).queryByText(/Mùa #/)).toBeNull();
  expect(confirm.className).toContain('sm:max-w-2xl');
  const submit = within(confirm).getByRole('button', { name: 'Duyệt đội' });
  fireEvent.click(submit);
  fireEvent.click(submit);
  await within(outer).findByText('Đội hình đã chốt');
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/3/registrations/11/approve',
    { commandId: expect.any(String), expectedVersion: '1' },
    { timeout: 15000 },
  );
  expect(client.get.mock.calls.filter(([u]) => u.endsWith('/registrations')).length).toBe(2);
  expect(sessionStorage.length).toBe(0);
});
it('reject requires reason and confirmation; close uses exact binding closeVersion then GET readback', async () => {
  const outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Từ chối' }));
  const confirm = await screen.findByRole('dialog', { name: 'Từ chối đăng ký' });
  expect(within(confirm).getByRole('button', { name: 'Xác nhận' }).disabled).toBe(true);
  fireEvent.change(within(confirm).getByLabelText('Lý do từ chối'), {
    target: { value: 'Chưa đủ điều kiện' },
  });
  fireEvent.click(within(confirm).getByRole('button', { name: 'Xác nhận' }));
  await within(outer).findByText('Lý do từ chối: Chưa đủ điều kiện');
  expect(client.post).toHaveBeenCalledWith(
    '/workflows/v2/tournaments/3/registrations/11/reject',
    expect.objectContaining({ reason: 'Chưa đủ điều kiện', expectedVersion: '1' }),
    { timeout: 15000 },
  );
  fireEvent.click(within(outer).getByRole('button', { name: 'Đóng đăng ký mới' }));
  const close = await screen.findByRole('dialog', { name: 'Đóng đăng ký mới' });
  expect(client.post).toHaveBeenCalledTimes(1);
  fireEvent.click(within(close).getByRole('button', { name: 'Xác nhận' }));
  await within(outer).findByText(/Đã đóng đăng ký/);
  expect(client.post).toHaveBeenLastCalledWith(
    '/workflows/v2/tournaments/3/registration-close',
    { commandId: expect.any(String), expectedVersion: '1' },
    { timeout: 15000 },
  );
});
it('START and results are lazy, unavailable in Vietnamese, never mock fixtures and keyboard tabs work', async () => {
  const outer = await open();
  expect(client.get.mock.calls.some(([u]) => u === '/staff/matches')).toBe(false);
  const overview = within(outer).getByRole('tab', { name: 'Tổng quan' });
  overview.focus();
  fireEvent.keyDown(overview, { key: 'End' });
  const result = within(outer).getByRole('tab', { name: 'Kết quả & bảng điểm' });
  expect(document.activeElement).toBe(result);
  expect(result.getAttribute('aria-selected')).toBe('true');
  await within(outer).findByText(
    'Chức năng kết quả trận đấu hiện chưa khả dụng. Không thể ghi dữ liệu.',
  );
  expect(within(outer).queryByRole('table')).toBeNull();
  fireEvent.click(within(outer).getByRole('tab', { name: 'Thể thức & lịch đấu' }));
  await within(outer).findByText(/Máy chủ chưa xác nhận điều kiện/);
  expect(within(outer).getByRole('button', { name: 'Bắt đầu giải' }).disabled).toBe(true);
  expect(client.post).not.toHaveBeenCalled();
});
it.each([403, 409, 503])(
  'approval HTTP %s never reports saved success or repeats POST',
  async (status) => {
    client.post.mockRejectedValue({ response: { status } });
    const outer = await open();
    fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
    const dialog = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
    await within(dialog).findByText(/Nguyễn Văn An/);
    fireEvent.click(within(dialog).getByRole('button', { name: 'Duyệt đội' }));
    await within(dialog).findByRole('alert');
    expect(client.post).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('Đội hình đã chốt')).toBeNull();
  },
);
it('POST timeout survives tabs and closing/reopening modal without replay', async () => {
  client.post.mockRejectedValue(Error('TIMEOUT'));
  let outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
  const confirm = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
  await within(confirm).findByText(/Nguyễn Văn An/);
  fireEvent.click(within(confirm).getByRole('button', { name: 'Duyệt đội' }));
  await within(confirm).findByRole('alert');
  fireEvent.click(within(confirm).getByRole('button', { name: 'Hủy' }));
  await waitFor(() =>
    expect(screen.queryByRole('dialog', { name: 'Duyệt đội tham gia giải' })).toBeNull(),
  );
  fireEvent.click(within(outer).getByRole('tab', { name: 'Tổng quan' }));
  fireEvent.click(within(outer).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
  expect(within(outer).getByText(/Kết quả ghi chưa rõ/)).toBeTruthy();
  expect(within(outer).queryByRole('button', { name: 'Xem và duyệt' })).toBeNull();
  expect(within(outer).getByRole('button', { name: 'Tôi đã đối chiếu dữ liệu mới' }).disabled).toBe(
    true,
  );
  fireEvent.click(within(outer).getByRole('button', { name: 'Đóng' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  fireEvent.click(screen.getByRole('button', { name: 'Xem ACC_V11_FULL_FLOW_01' }));
  outer = await screen.findByRole('dialog');
  await within(outer).findByRole('button', { name: 'Xem và duyệt' });
  expect(within(outer).getByRole('button', { name: 'Xem và duyệt' }).disabled).toBe(true);
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('accepted POST with failed GET does not show success and stays unresolved', async () => {
  const post = client.post.getMockImplementation();
  client.post.mockImplementation(async (u, b) => {
    const response = await post(u, b);
    inventoryFailure = true;
    return response;
  });
  const outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
  const confirm = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
  await within(confirm).findByText(/Nguyễn Văn An/);
  fireEvent.click(within(confirm).getByRole('button', { name: 'Duyệt đội' }));
  await within(confirm).findByRole('alert');
  expect(within(confirm).getByRole('button', { name: 'Duyệt đội' }).disabled).toBe(true);
  expect(sessionStorage.length).toBe(1);
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('no request opens overview; ongoing opens format and refresh never overrides explicit selection', async () => {
  entries = [];
  let outer = await openEmpty();
  expect(within(outer).getByRole('tab', { name: 'Tổng quan' }).getAttribute('aria-selected')).toBe(
    'true',
  );
  fireEvent.click(within(outer).getByRole('button', { name: 'Đóng' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  tournament.status = 'ONGOING';
  const registrationReads = () => client.get.mock.calls.filter(([url]) => url.endsWith('/registrations')).length;
  const initialRegistrationReads = registrationReads();
  fireEvent.click(screen.getByRole('button', { name: 'Xem ACC_V11_FULL_FLOW_01' }));
  outer = await screen.findByRole('dialog');
  await within(outer).findByText(/Máy chủ chưa xác nhận điều kiện/);
  expect(
    within(outer).getByRole('tab', { name: 'Thể thức & lịch đấu' }).getAttribute('aria-selected'),
  ).toBe('true');
  expect(registrationReads()).toBe(initialRegistrationReads);
  fireEvent.click(within(outer).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
  await waitFor(() => expect(registrationReads()).toBe(initialRegistrationReads + 1));
});
async function openEmpty() {
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
  fireEvent.click(await screen.findByRole('button', { name: 'Xem ACC_V11_FULL_FLOW_01' }));
  const d = await screen.findByRole('dialog');
  await within(d).findByText('Đăng ký chưa đóng');
  await waitFor(() => expect(within(d).getByRole('button', { name: 'Đóng' }).disabled).toBe(false));
  return d;
}
it('cancelled approval preview never leaks into CLOSE at 3/3; confirm only closes using binding version once', async () => {
  tournament.version = 9;
  entries.push(
    ...[12, 13].map((id) => ({
      id: String(id),
      teamId: String(id),
      status: 'APPROVED',
      version: '2',
      nominationVersion: '1',
      nominatedUserIds: ['8'],
      nominatedPlayers: [{ userId: '8', fullName: 'Nguyễn Văn An' }],
      teamName: 'Đội Sao Mai',
      frozenPlayers: [frozen],
    })),
  );
  const outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
  const approval = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
  await within(approval).findByText(/Nguyễn Văn An/);
  fireEvent.click(within(approval).getByRole('button', { name: 'Hủy' }));
  await waitFor(() =>
    expect(screen.queryByRole('dialog', { name: 'Duyệt đội tham gia giải' })).toBeNull(),
  );
  entries = entries.map((row) => ({
    ...row,
    status: 'APPROVED',
    version: '2',
    frozenPlayers: [frozen],
  }));
  fireEvent.click(within(outer).getByRole('button', { name: 'Tải lại đăng ký' }));
  await waitFor(() =>
    expect(within(outer).getByText('Đã duyệt / Sức chứa').parentElement.textContent).toBe(
      'Đã duyệt / Sức chứa3 / 3',
    ),
  );
  fireEvent.click(within(outer).getByRole('button', { name: 'Đóng đăng ký mới' }));
  const close = await screen.findByRole('dialog', { name: 'Đóng đăng ký mới' });
  expect(within(close).queryByText(/Xác nhận duyệt sẽ/)).toBeNull();
  expect(within(close).queryByText(/Người chơi #/)).toBeNull();
  expect(within(close).queryByText(/Không có bản chụp xếp hạng/)).toBeNull();
  expect(within(close).getByText('Đã duyệt: 3/3 đội')).toBeTruthy();
  expect(within(close).getByText('Chờ duyệt: 0 đội')).toBeTruthy();
  expect(within(close).getByText('Trạng thái: Chưa đóng đăng ký')).toBeTruthy();
  expect(within(close).getByText('Phiên bản đóng đăng ký: 1')).toBeTruthy();
  expect(client.post).not.toHaveBeenCalled();
  const submit = within(close).getByRole('button', { name: 'Xác nhận' });
  fireEvent.click(submit);
  fireEvent.click(submit);
  await within(outer).findByText(/Đã đóng đăng ký/);
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/tournaments/3/registration-close',
    { commandId: expect.any(String), expectedVersion: '1' },
    { timeout: 15000 },
  );
  expect(sessionStorage.length).toBe(0);
  expect(client.get.mock.calls.filter(([u]) => u.endsWith('/approval-preview'))).toHaveLength(1);
});
it('completed approval clears preview before the next CLOSE confirmation', async () => {
  const outer = await open();
  fireEvent.click(within(outer).getByRole('button', { name: 'Xem và duyệt' }));
  const approve = await screen.findByRole('dialog', { name: 'Duyệt đội tham gia giải' });
  await within(approve).findByText(/Nguyễn Văn An/);
  fireEvent.click(within(approve).getByRole('button', { name: 'Duyệt đội' }));
  await within(outer).findByText('Đội hình đã chốt');
  fireEvent.click(within(outer).getByRole('button', { name: 'Đóng đăng ký mới' }));
  const close = await screen.findByRole('dialog', { name: 'Đóng đăng ký mới' });
  expect(within(close).queryByText(/Xác nhận duyệt sẽ|Người chơi #/)).toBeNull();
  expect(within(close).getByText('Đã duyệt: 1/3 đội')).toBeTruthy();
  expect(client.post).toHaveBeenCalledTimes(1);
  fireEvent.click(within(close).getByRole('button', { name: 'Xác nhận' }));
  await within(outer).findByText(/Đã đóng đăng ký/);
  expect(client.post.mock.calls.map(([url]) => url)).toEqual([
    '/workflows/v2/tournaments/3/registrations/11/approve',
    '/workflows/v2/tournaments/3/registration-close',
  ]);
});
it.each(['receipt', 'readback', 'state', 'timeout'])(
  'CLOSE %s failure retains unknown marker and cannot repeat POST or render approval content',
  async (failure) => {
    entries = entries.map((row) => ({
      ...row,
      status: 'APPROVED',
      version: '2',
      frozenPlayers: [frozen],
    }));
    const original = client.post.getMockImplementation();
    client.post.mockImplementation(async (u, b) => {
      if (failure === 'timeout') throw Error('TIMEOUT');
      const value = await original(u, b);
      if (failure === 'receipt') value.data.version = '9';
      if (failure === 'readback') inventoryFailure = true;
      if (failure === 'state') closed = false;
      return value;
    });
    const outer = await openEmpty();
    fireEvent.click(within(outer).getByRole('tab', { name: 'Đăng ký & duyệt đội' }));
    fireEvent.click(within(outer).getByRole('button', { name: 'Đóng đăng ký mới' }));
    const close = await screen.findByRole('dialog', { name: 'Đóng đăng ký mới' });
    const submit = within(close).getByRole('button', { name: 'Xác nhận' });
    fireEvent.click(submit);
    await within(close).findByRole('alert');
    expect(submit.disabled).toBe(true);
    fireEvent.click(submit);
    expect(within(close).queryByText(/Xác nhận duyệt sẽ|Người chơi #/)).toBeNull();
    expect(within(close).getByText('Phiên bản đóng đăng ký: 1')).toBeTruthy();
    expect(client.post).toHaveBeenCalledExactlyOnceWith(
      '/workflows/v2/tournaments/3/registration-close',
      { commandId: expect.any(String), expectedVersion: '1' },
      { timeout: 15000 },
    );
    expect(JSON.parse(sessionStorage.getItem('registration.review.10.3'))).toMatchObject({
      operation: 'CLOSE',
      version: '1',
    });
  },
);
it('available capability never replaces registration permission or invents summary counts', async () => {
  permitted = false;
  render(
    <MemoryRouter>
      <Page />
    </MemoryRouter>,
  );
  fireEvent.click(await screen.findByRole('button', { name: 'Xem ACC_V11_FULL_FLOW_01' }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).queryByText('Tổng số đăng ký')).toBeNull();
  expect(within(dialog).queryByRole('tab', { name: 'Đăng ký & duyệt đội' })).toBeNull();
  expect(within(dialog).queryByRole('button', { name: 'Tải lại đăng ký' })).toBeNull();
  expect(within(dialog).queryByRole('button', { name: 'Xem và duyệt' })).toBeNull();
  expect(client.get.mock.calls.some(([u]) => u.endsWith('/registrations'))).toBe(false);
  expect(client.post).not.toHaveBeenCalled();
});
