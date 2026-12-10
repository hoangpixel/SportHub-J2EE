vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { findDropdownOption, chooseDropdownOption, changeFormField, openDropdown } from '@/test/choose-dropdown-option';
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(() => true),
  getAuthClaims: () => ({ userId: '1', isAuthenticated: true }),
}));
vi.mock('@/services/seasonRegistrationV2', () => ({
  capabilities: async () => ({
    available: false,
    protocol: 'SEASON_REGISTRATION_V2',
    reason: 'NOT_READY',
  }),
}));
vi.mock('@/services/tournamentRegistrationService', () => ({
  registrationCapabilities: async () => ({
    submitAvailable: false,
    approveAvailable: false,
    inventoryAvailable: false,
  }),
  registrationInventory: vi.fn(),
  approveRegistration: vi.fn(),
  registrationError: () => 'Đăng ký chưa khả dụng',
  registrationUnknown: () => false,
}));
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { act, cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { hasPermission } from '@/services/authz';
import TournamentsPage from './tournaments';
import * as api from '@/services/tournamentManagementService';
import { getSports } from '@/services/sportService';
import * as locationApi from '@/services/tournamentLocationService';
vi.mock('@/services/tournamentLocationService', () => ({
  getTournamentVenues: vi.fn(),
  getTournamentCourts: vi.fn(),
  getLocationCapabilities: vi.fn(),
}));
vi.mock('@/services/tournamentManagementService', async (original) => ({
  ...(await original()),
  listTournaments: vi.fn(),
  getTournament: vi.fn(),
  createTournament: vi.fn(),
  updateTournament: vi.fn(),
  cancelTournament: vi.fn(),
  previewTournament: vi.fn(),
}));
vi.mock('@/services/sportService', () => ({
  getSports: vi.fn(),
}));
const options = {
  fourTeams: 'Knockout',
  twelveTeams: 'ThreeGroups',
  hasFinal: false,
  hasThirdPlace: false,
  tieBreaker: 'H2hFirst',
};
const row = {
  id: 7,
  name: 'Server Cup',
  description: 'Real description',
  sportId: 1,
  sportName: 'Sport A',
  status: 'UPCOMING',
  registrationStart: '2027-01-01',
  registrationEnd: '2027-01-02',
  startDate: '2027-01-03',
  endDate: '2027-01-05',
  maxTeams: 8,
  bracketType: 'SINGLE_ELIMINATION',
  options,
  ranked: false,
  minPlayersPerTeam: 1,
  maxPlayersPerTeam: 5,
  matchDurationMinutes: 37,
  breakDurationMinutes: 5,
  version: 1,
  registeredTeams: 0,
  approvedTeams: 0,
  matches: 0,
  editable: true,
};
const listing = (total = 1, page = 0) => ({
  content: [row],
  number: page,
  totalElements: total,
  totalPages: Math.ceil(total / 5),
});
beforeEach(() => {
  vi.resetAllMocks();
  hasPermission.mockReturnValue(true);
  locationApi.getTournamentVenues.mockResolvedValue([
    { id: 41, name: 'Real venue', status: 'ACTIVE' },
  ]);
  locationApi.getTournamentCourts.mockResolvedValue([
    { id: 61, venueId: 41, sportId: 1, name: 'Real court', status: 'AVAILABLE' },
  ]);
  locationApi.getLocationCapabilities.mockResolvedValue({
    venueSupported: true,
    defaultCourtSupported: false,
  });
  api.listTournaments.mockResolvedValue(listing());
  api.getTournament.mockResolvedValue(row);
  getSports.mockResolvedValue({
    data: {
      content: [
        {
          id: 1,
          name: 'Sport A',
          status: 'ACTIVE',
          defaultMatchDurationMinutes: 37,
        },
        {
          id: 2,
          name: 'Sport B',
          status: 'ACTIVE',
          defaultMatchDurationMinutes: 22,
        },
        {
          id: 3,
          name: 'Missing duration',
          status: 'ACTIVE',
          defaultMatchDurationMinutes: null,
        },
      ],
      totalPages: 1,
    },
  });
});
afterEach(cleanup);
async function open(label) {
  fireEvent.click(
    await screen.findByRole('button', {
      name: label,
    }),
  );
  const dialog = await screen.findByRole('dialog');
  if (label === 'Tạo giải đấu' || label.startsWith('Sửa ')) {
    await waitFor(() => expect(within(dialog).getByLabelText('Tên giải')).toBeTruthy());
    await waitFor(() => expect(within(dialog).queryByText('Đang tải cơ sở…')).toBeNull());
  }
  return dialog;
}
it('offers only ACTIVE sports in numeric ID order when creating a tournament', async () => {
  getSports.mockResolvedValue({
    data: {
      content: [
        { id: 2, name: 'Tennis', status: 'ACTIVE' },
        { id: 31, name: 'Retired sport', status: 'INACTIVE' },
        { id: 12, name: 'Football', status: 'ACTIVE' },
        { id: 44, name: 'Unknown status' },
      ],
      totalPages: 1,
    },
  });
  render(<TournamentsPage />);
  const dialog = await open('Tạo giải đấu');
  await openDropdown(within(dialog).getByLabelText('Môn thể thao'));
  expect((await screen.findAllByRole('option')).map((option) => option.dataset.optionValue))
    .toEqual(['', '12', '2']);
});

it.each([1, 5])('hides entire pagination for actual total %i', async (total) => {
  api.listTournaments.mockResolvedValue(listing(total));
  render(<TournamentsPage />);
  await screen.findByText('Server Cup');
  expect(
    screen.queryByRole('navigation', {
      name: 'Phân trang giải đấu',
    }),
  ).toBeNull();
});
it('pagination uses total not current content and preserves search through modals', async () => {
  api.listTournaments.mockResolvedValue(listing(6));
  render(<TournamentsPage />);
  await screen.findByText('Server Cup');
  fireEvent.change(screen.getByLabelText('Tìm giải'), {
    target: {
      value: 'Cup',
    },
  });
  await waitFor(() =>
    expect(api.listTournaments).toHaveBeenLastCalledWith(
      expect.objectContaining({
        keyword: 'Cup',
        page: 0,
      }),
    ),
  );
  fireEvent.click(
    screen.getByRole('button', {
      name: 'Sau',
    }),
  );
  await waitFor(() =>
    expect(api.listTournaments).toHaveBeenLastCalledWith(
      expect.objectContaining({
        page: 1,
      }),
    ),
  );
  const dialog = await open('Xem Server Cup');
  expect(within(dialog).getByText('Real description')).toBeTruthy();
  fireEvent.click(
    within(dialog).getByRole('button', {
      name: 'Đóng',
    }),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(screen.getByLabelText('Tìm giải').value).toBe('Cup');
  expect(screen.getByText('2/2 · 6 giải')).toBeTruthy();
});
it('create modal selects actual Sport duration and never accepts manual duration', async () => {
  render(<TournamentsPage />);
  const d = await open('Tạo giải đấu');
  await findDropdownOption(screen.getByLabelText('Môn thể thao'), 'Sport B');
  await chooseDropdownOption(within(d).getByLabelText('Môn thể thao'), '1');
  expect(within(d).getByText(/Thời lượng từ môn: 37/)).toBeTruthy();
  await chooseDropdownOption(within(d).getByLabelText('Môn thể thao'), '2');
  expect(within(d).getByText(/Thời lượng từ môn: 22/)).toBeTruthy();
  expect(within(d).queryByLabelText('Match duration')).toBeNull();
  await chooseDropdownOption(within(d).getByLabelText('Môn thể thao'), '3');
  fireEvent.submit(d.querySelector('form'));
  await screen.findByText('Môn chưa có thời lượng hợp lệ. Cần cấu hình môn trước.');
  expect(api.createTournament).not.toHaveBeenCalled();
});
it('edit and cancel are modals with server version, metadata and reason', async () => {
  api.updateTournament.mockResolvedValue({
    ...row,
    version: 2,
  });
  api.cancelTournament.mockResolvedValue({
    ...row,
    status: 'CANCELLED',
    version: 2,
  });
  render(<TournamentsPage />);
  let d = await open('Sửa Server Cup');
  expect(within(d).getByLabelText('Tên giải').value).toBe('Server Cup');
  expect(within(d).getByLabelText('Môn thể thao').disabled).toBe(true);
  fireEvent.change(within(d).getByLabelText('Tên giải'), {
    target: {
      value: 'Changed',
    },
  });
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.updateTournament).toHaveBeenCalledWith(
      7,
      expect.objectContaining({
        name: 'Changed',
        sportId: 1,
      }),
      1,
      expect.any(String),
    ),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  d = await open('Hủy Server Cup');
  fireEvent.submit(d.querySelector('form'));
  expect(api.cancelTournament).not.toHaveBeenCalled();
  fireEvent.change(within(d).getByLabelText('Lý do hủy'), {
    target: {
      value: 'Weather',
    },
  });
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.cancelTournament).toHaveBeenCalledWith(7, 'Weather', 1, expect.any(String)),
  );
});
it('503 stays unavailable and an unknown write is not replayed after closing', async () => {
  api.updateTournament
    .mockRejectedValueOnce({
      response: {
        status: 503,
      },
    })
    .mockRejectedValueOnce(Error('timeout'));
  render(<TournamentsPage />);
  let d = await open('Sửa Server Cup');
  await waitFor(() =>
    expect(within(d).getByRole('button', { name: 'Lưu giải đấu' }).disabled).toBe(false),
  );
  fireEvent.submit(d.querySelector('form'));
  await screen.findByText(
    'Chưa triển khai schema V6 được duyệt. Chức năng ghi hiện chưa khả dụng.',
  );
  expect(api.updateTournament).toHaveBeenCalledTimes(1);
  fireEvent.submit(d.querySelector('form'));
  await screen.findByText(/Kết quả ghi chưa rõ/);
  expect(api.updateTournament).toHaveBeenCalledTimes(2);
  fireEvent.submit(d.querySelector('form'));
  expect(api.updateTournament).toHaveBeenCalledTimes(2);
  fireEvent.click(
    within(d).getByRole('button', {
      name: 'Đóng',
    }),
  );
  expect(
    screen.getByRole('button', {
      name: 'Tạo giải đấu',
    }).disabled,
  ).toBe(true);
  expect(
    screen.getByRole('button', {
      name: 'Tôi đã kiểm tra kết quả',
    }).disabled,
  ).toBe(true);
});
it('preview modal explicitly uses three hypothetical teams with capacity eight', async () => {
  api.previewTournament.mockResolvedValue({
    actualTeamCount: 3,
    capacity: 8,
    totalMatches: 3,
    groupMatches: 3,
    knockoutMatches: 0,
    sequentialMinutes: 121,
    warnings: [],
    plan: {
      groups: [
        {
          name: 'Group A',
          teams: [
            {
              id: 1,
            },
            {
              id: 2,
            },
            {
              id: 3,
            },
          ],
          matches: [
            {
              id: 1,
              round: 1,
              homeTeamId: 1,
              awayTeamId: 2,
            },
          ],
        },
      ],
    },
    qualificationExample: [],
  });
  render(<TournamentsPage />);
  const d = await open('Preview Server Cup');
  fireEvent.click(
    within(d).getByRole('button', {
      name: 'Tính preview',
    }),
  );
  await screen.findByText('3/8 đội mẫu · 3 trận (3 vòng bảng + 0 loại trực tiếp)');
  expect(api.previewTournament).toHaveBeenCalledWith(
    expect.objectContaining({
      maxTeams: 8,
    }),
    [
      {
        id: 1,
        seed: 0,
        drawLot: 0,
      },
      {
        id: 2,
        seed: 1,
        drawLot: 1,
      },
      {
        id: 3,
        seed: 2,
        drawLot: 2,
      },
    ],
  );
  expect(within(d).getByText(/Chưa kiểm tra sân/)).toBeTruthy();
});
it('successful create uses selected Sport and server receipt then refreshes in place', async () => {
  api.createTournament.mockResolvedValue({
    ...row,
    id: 88,
  });
  render(<TournamentsPage />);
  const d = await open('Tạo giải đấu');
  await findDropdownOption(screen.getByLabelText('Môn thể thao'), 'Sport A');
  for (const [label, value] of [
    ['Tên giải', 'New Cup'],
    ['Môn thể thao', '1'],
    ['Mở đăng ký', '2027-01-01'],
    ['Đóng đăng ký', '2027-01-02'],
    ['Bắt đầu giải', '2027-01-03'],
    ['Kết thúc giải', '2027-01-05'],
  ])
    await changeFormField(within(d).getByLabelText(label), value);
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.createTournament).toHaveBeenCalledWith(
      expect.objectContaining({
        name: 'New Cup',
        sportId: 1,
        maxTeams: 8,
      }),
      expect.any(String),
    ),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(
    screen.getByText('Máy chủ đã xác nhận thay đổi. Danh sách đang được tải lại.'),
  ).toBeTruthy();
  expect(api.listTournaments.mock.calls.length).toBeGreaterThan(1);
});
it('dates report field-level errors and lifecycle-locked rows cannot be edited or cancelled', async () => {
  render(<TournamentsPage />);
  const d = await open('Tạo giải đấu');
  fireEvent.change(within(d).getByLabelText('Mở đăng ký'), {
    target: {
      value: '2027-01-05',
    },
  });
  fireEvent.change(within(d).getByLabelText('Đóng đăng ký'), {
    target: {
      value: '2027-01-01',
    },
  });
  fireEvent.submit(d.querySelector('form'));
  expect(await screen.findByText('Không trước ngày mở đăng ký.')).toBeTruthy();
  expect(api.createTournament).not.toHaveBeenCalled();
  cleanup();
  api.listTournaments.mockResolvedValue({
    ...listing(),
    content: [
      {
        ...row,
        editable: false,
        status: 'ONGOING',
      },
    ],
  });
  render(<TournamentsPage />);
  await screen.findByText('Server Cup');
  expect(
    screen.getByRole('button', {
      name: 'Sửa Server Cup',
    }).disabled,
  ).toBe(true);
  expect(
    screen.getByRole('button', {
      name: 'Hủy Server Cup',
    }).disabled,
  ).toBe(true);
});
it('preview from an unsaved create form needs no V6 write and returns to unchanged form', async () => {
  api.previewTournament.mockResolvedValue({
    actualTeamCount: 3,
    capacity: 8,
    totalMatches: 3,
    groupMatches: 3,
    knockoutMatches: 0,
    sequentialMinutes: 121,
    matchDurationMinutes: 37,
    warnings: [],
    plan: {
      groups: [],
    },
    qualificationExample: [],
  });
  render(<TournamentsPage />);
  let d = await open('Tạo giải đấu');
  await findDropdownOption(screen.getByLabelText('Môn thể thao'), 'Sport A');
  for (const [label, value] of [
    ['Tên giải', 'Unsaved'],
    ['Môn thể thao', '1'],
    ['Bắt đầu giải', '2027-01-03'],
    ['Kết thúc giải', '2027-01-05'],
  ])
    await changeFormField(within(d).getByLabelText(label), value);
  fireEvent.click(
    within(d).getByRole('button', {
      name: 'Xem trước thể thức',
    }),
  );
  d = await screen.findByRole('dialog');
  fireEvent.click(
    within(d).getByRole('button', {
      name: 'Tính preview',
    }),
  );
  await screen.findByText(/3\/8 đội mẫu/);
  expect(api.createTournament).not.toHaveBeenCalled();
  fireEvent.click(
    within(d).getByRole('button', {
      name: 'Quay lại biểu mẫu',
    }),
  );
  expect(screen.getByLabelText('Tên giải').value).toBe('Unsaved');
});

it.each(['create', 'edit'])(
  'dynamic %s form uses single-open collapsed cards and retains/prunes the same values',
  async (kind) => {
    api.getTournament.mockResolvedValue({
      ...row,
      maxTeams: 16,
      options: {
        ...options,
        twelveTeams: 'FourGroups',
        fourTeams: 'RoundRobin',
        hasFinal: true,
        hasThirdPlace: true,
      },
    });
    render(<TournamentsPage />);
    const d = await open(kind === 'create' ? 'Tạo giải đấu' : 'Sửa Server Cup');
    const card = (n) => within(d).getByRole('button', { name: 'Thể thức ' + n + ' đội' });
    const expand = (n) => fireEvent.click(card(n));
    expect(
      within(d)
        .getAllByRole('button', { name: /^Thể thức [0-9]+ đội$/ })
        .every((b) => b.getAttribute('aria-expanded') === 'false'),
    ).toBe(true);
    if (kind === 'create') {
      await findDropdownOption(screen.getByLabelText('Môn thể thao'), 'Sport A');
      for (const [label, value] of [
        ['Tên giải', 'Dynamic Cup'],
        ['Môn thể thao', '1'],
        ['Mở đăng ký', '2027-01-01'],
        ['Đóng đăng ký', '2027-01-02'],
        ['Bắt đầu giải', '2027-01-03'],
        ['Kết thúc giải', '2027-01-05'],
      ])
        await changeFormField(within(d).getByLabelText(label), value);
      await chooseDropdownOption(within(d).getByLabelText('Số đội tối đa'), '16');
      expand(4);
      await chooseDropdownOption(within(d).getByLabelText('Chế độ 4 đội'), 'RoundRobin');
      expand(12);
      expect(card(4).getAttribute('aria-expanded')).toBe('false');
      await chooseDropdownOption(within(d).getByLabelText('Số bảng 12 đội'), 'FourGroups');
      expand(5);
      fireEvent.click(within(d).getByLabelText('Chung kết sau vòng tròn 5 đội'));
    }
    expand(4);
    expect(within(d).getByLabelText('Chế độ 4 đội').dataset.value).toBe('RoundRobin');
    expand(12);
    expect(within(d).getByLabelText('Số bảng 12 đội').dataset.value).toBe('FourGroups');
    expect(api.createTournament).not.toHaveBeenCalled();
    expect(api.updateTournament).not.toHaveBeenCalled();
    await chooseDropdownOption(within(d).getByLabelText('Số đội tối đa'), '4');
    expect(within(d).queryByRole('button', { name: 'Thể thức 5 đội' })).toBeNull();
    expect(card(4).getAttribute('aria-expanded')).toBe('false');
    expand(4);
    expect(within(d).getByLabelText('Chế độ 4 đội').dataset.value).toBe('RoundRobin');
    await chooseDropdownOption(within(d).getByLabelText('Số đội tối đa'), '16');
    expand(12);
    expect(within(d).getByLabelText('Số bảng 12 đội').dataset.value).toBe('ThreeGroups');
    expand(5);
    expect(within(d).getByLabelText('Chung kết sau vòng tròn 5 đội').checked).toBe(false);
    await chooseDropdownOption(within(d).getByLabelText('Số đội tối đa'), '4');
    api.createTournament.mockResolvedValue(row);
    api.updateTournament.mockResolvedValue(row);
    fireEvent.submit(d.querySelector('form'));
    const writer = kind === 'create' ? api.createTournament : api.updateTournament;
    await waitFor(() => expect(writer).toHaveBeenCalled());
    const body = writer.mock.calls[0][kind === 'create' ? 0 : 1];
    expect(body.options).toMatchObject({
      fourTeams: 'RoundRobin',
      twelveTeams: 'ThreeGroups',
      hasFinal: false,
      hasThirdPlace: false,
    });
  },
);

it('Create loads real Venue/Court choices but never saves an unapproved default Court', async () => {
  render(<TournamentsPage />);
  const d = await open('Tạo giải đấu');
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Real venue');
  await chooseDropdownOption(within(d).getByLabelText('Môn thể thao'), '1');
  await chooseDropdownOption(within(d).getByLabelText('Cơ sở tổ chức'), '41');
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Real court');
  await chooseDropdownOption(within(d).getByLabelText('Sân thi đấu mặc định'), '61');
  await waitFor(() =>
    expect(within(d).getByRole('button', { name: 'Lưu giải đấu' }).disabled).toBe(true),
  );
  expect(api.createTournament).not.toHaveBeenCalled();
  expect(within(d).queryByLabelText('Cầu thủ tối thiểu')).toBeNull();
  expect(within(d).queryByLabelText('Cầu thủ tối đa')).toBeNull();
  await chooseDropdownOption(within(d).getByLabelText('Sân thi đấu mặc định'), '');
  await waitFor(() =>
    expect(within(d).getByRole('button', { name: 'Lưu giải đấu' }).disabled).toBe(false),
  );
});
it('Edit preserves legacy player limits while sending a real Venue selection', async () => {
  api.updateTournament.mockResolvedValue({
    ...row,
    location: { venueId: 41, venueName: 'Real venue', defaultCourtId: null },
  });
  render(<TournamentsPage />);
  const d = await open('Sửa Server Cup');
  await findDropdownOption(screen.getByLabelText('Cơ sở tổ chức'), 'Real venue');
  await chooseDropdownOption(within(d).getByLabelText('Cơ sở tổ chức'), '41');
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.updateTournament).toHaveBeenCalledWith(
      7,
      expect.objectContaining({
        minPlayersPerTeam: 1,
        maxPlayersPerTeam: 5,
        location: { venueId: 41, defaultCourtId: null },
      }),
      1,
      expect.any(String),
    ),
  );
});

it('verified V7 saves Court identity and reopening reads the authoritative saved selection', async () => {
  const saved = {
    ...row,
    version: 2,
    location: {
      venueId: 41,
      venueName: 'Real venue',
      defaultCourtId: 61,
      defaultCourtName: 'Real court',
      defaultCourtSupported: true,
    },
  };
  locationApi.getLocationCapabilities.mockResolvedValue({
    venueSupported: true,
    defaultCourtSupported: true,
  });
  api.updateTournament.mockResolvedValue(saved);
  render(<TournamentsPage />);
  let d = await open('Sửa Server Cup');
  await chooseDropdownOption(within(d).getByLabelText('Cơ sở tổ chức'), '41');
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Real court');
  await chooseDropdownOption(within(d).getByLabelText('Sân thi đấu mặc định'), '61');
  expect(within(d).getByRole('button', { name: 'Lưu giải đấu' }).disabled).toBe(false);
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.updateTournament).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ location: { venueId: 41, defaultCourtId: 61 } }),
      1,
      expect.any(String),
    ),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  api.getTournament.mockResolvedValue(saved);
  d = await open('Sửa Server Cup');
  await findDropdownOption(screen.getByLabelText('Sân thi đấu mặc định'), 'Real court');
  expect(within(d).getByLabelText('Sân thi đấu mặc định').dataset.value).toBe('61');
});
it('create and edit expose roster limits, send exact values and reload them from server', async () => {
  const saved = { ...row, name: 'Roster Cup', minPlayersPerTeam: 2, maxPlayersPerTeam: 4 };
  api.createTournament.mockImplementation(async () => {
    api.listTournaments.mockResolvedValue({ ...listing(1), content: [saved] });
    api.getTournament.mockResolvedValue(saved);
    return saved;
  });
  const first = render(<TournamentsPage />);
  let d = await open('Tạo giải đấu');
  for (const [label, value] of [
    ['Tên giải', 'Roster Cup'],
    ['Môn thể thao', '1'],
    ['Mở đăng ký', '2027-01-01'],
    ['Đóng đăng ký', '2027-01-02'],
    ['Bắt đầu giải', '2027-01-03'],
    ['Kết thúc giải', '2027-01-05'],
    ['Số vận động viên tối thiểu mỗi đội', '2'],
    ['Số vận động viên tối đa mỗi đội', '4'],
  ])
    await changeFormField(within(d).getByLabelText(label), value);
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.createTournament).toHaveBeenCalledWith(
      expect.objectContaining({ minPlayersPerTeam: 2, maxPlayersPerTeam: 4 }),
      expect.any(String),
    ),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  await screen.findByText('Roster Cup');
  first.unmount();
  render(<TournamentsPage />);
  d = await open('Sửa Roster Cup');
  expect(within(d).getByLabelText('Số vận động viên tối thiểu mỗi đội').value).toBe('2');
  expect(within(d).getByLabelText('Số vận động viên tối đa mỗi đội').value).toBe('4');
  fireEvent.change(within(d).getByLabelText('Số vận động viên tối đa mỗi đội'), {
    target: { value: '6' },
  });
  api.updateTournament.mockImplementation(async () => {
    const updated = { ...saved, maxPlayersPerTeam: 6, version: 2 };
    api.getTournament.mockResolvedValue(updated);
    api.listTournaments.mockResolvedValue({ ...listing(1), content: [updated] });
    return updated;
  });
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.updateTournament).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ minPlayersPerTeam: 2, maxPlayersPerTeam: 6 }),
      1,
      expect.any(String),
    ),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  d = await open('Sửa Roster Cup');
  expect(within(d).getByLabelText('Số vận động viên tối đa mỗi đội').value).toBe('6');
});
it.each([
  ['0', '2'],
  ['1', '101'],
  ['3', '2'],
  ['1.5', '2'],
])('invalid roster limits %s–%s prevent admin writes', async (minimum, maximum) => {
  render(<TournamentsPage />);
  const d = await open('Sửa Server Cup');
  fireEvent.change(within(d).getByLabelText('Số vận động viên tối thiểu mỗi đội'), {
    target: { value: minimum },
  });
  fireEvent.change(within(d).getByLabelText('Số vận động viên tối đa mỗi đội'), {
    target: { value: maximum },
  });
  fireEvent.submit(d.querySelector('form'));
  expect(d.querySelector('[aria-invalid="true"]')).not.toBeNull();
  expect(within(d).getByText(/Số (tối thiểu|tối đa) phải/)).toBeTruthy();
  expect(api.updateTournament).not.toHaveBeenCalled();
});
it('nullable limits remain empty with documented defaults and are sent as null when unchanged', async () => {
  api.getTournament.mockResolvedValue({ ...row, minPlayersPerTeam: null, maxPlayersPerTeam: null });
  api.updateTournament.mockResolvedValue({
    ...row,
    minPlayersPerTeam: null,
    maxPlayersPerTeam: null,
    version: 2,
  });
  render(<TournamentsPage />);
  const d = await open('Sửa Server Cup');
  expect(within(d).getByLabelText('Số vận động viên tối thiểu mỗi đội').placeholder).toBe(
    'Mặc định 1',
  );
  expect(within(d).getByLabelText('Số vận động viên tối đa mỗi đội').value).toBe('');
  fireEvent.submit(d.querySelector('form'));
  await waitFor(() =>
    expect(api.updateTournament).toHaveBeenCalledWith(
      7,
      expect.objectContaining({ minPlayersPerTeam: null, maxPlayersPerTeam: null }),
      1,
      expect.any(String),
    ),
  );
});

it('links tournament management directly to the filtered match operations page', async () => {
  render(<TournamentsPage />);
  const link = await screen.findByRole('link', { name: 'Điều hành Server Cup' });
  expect(link.getAttribute('href')).toBe('/admin/matches?tournamentId=7');
});

it('view-only tournament access hides create/image and disables edit/cancel', async () => {
  hasPermission.mockImplementation((permissions) => permissions.includes('VIEW_TOURNAMENTS'));
  render(<TournamentsPage />);
  await screen.findByText('Server Cup');
  expect(screen.queryByRole('button', { name: 'Tạo giải đấu' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Ảnh Server Cup' })).toBeNull();
  expect(screen.getByRole('button', { name: 'Sửa Server Cup' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Hủy Server Cup' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Xem Server Cup' })).toBeTruthy();
  expect(api.createTournament).not.toHaveBeenCalled();
  expect(api.updateTournament).not.toHaveBeenCalled();
});
