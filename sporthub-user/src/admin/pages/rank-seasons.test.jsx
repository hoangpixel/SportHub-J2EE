vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { changeFormField, chooseDropdownOption, openDropdown } from '@/test/choose-dropdown-option';
import { beforeEach, expect, it, vi } from 'vitest';
import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import RankSeasonsPage, { CreateSeasonDialog, SeasonDetail, SeasonFilters } from './rank-seasons';
import { RankReadinessPage, RankSchedulerPage, ReadinessView } from '@/admin/components/season-monitoring';
import client from '@/config/axiosClient';
import { hasPermission } from '@/services/authz';

vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(),
  getAuthClaims: () => ({ userId: 42 }),
}));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: async () => ({
    data: [
      { id: 6, name: 'Pickleball', status: 'ACTIVE' },
      { id: 12, name: 'Tennis', status: 'ACTIVE' },
    ],
  }),
}));
vi.mock('@/services/toast', () => ({ showToast: vi.fn() }));
let rows, available;
const fixture = (extra = {}) => ({
  id: '9',
  sportId: '6',
  number: 1,
  name: 'Mùa kiểm thử',
  status: 'UPCOMING',
  version: 1,
  startAt: '2020-01-01T00:00:00Z',
  endAt: '2099-12-01T00:00:00Z',
  activatedAt: null,
  enrolledUsers: '0',
  ...extra,
});
const mount = (element = <RankSeasonsPage />, url = '/admin/rank-seasons') =>
  render(
    <MemoryRouter initialEntries={[url]}>{element}</MemoryRouter>,
  );
const mountDetail = () => mount(<SeasonDetail id="9" />, '/admin/rank-seasons/9?sportId=6');

it.each([
  ['NOT_VERIFIED', 'VERIFIED', 'Chưa xác minh', 'Đã xác minh'],
  ['BLOCKED', 'MISSING', 'Cần xử lý trước khi xác minh', 'Thiếu minh chứng'],
  ['NOT_AUTHORIZED', 'NOT_ELIGIBLE', 'Không có quyền kiểm tra', 'Không đủ điều kiện'],
  ['UNKNOWN', 'UNRECOGNIZED', 'Chưa xác định', 'Chưa xác định'],
  [null, undefined, 'Chưa xác định', 'Chưa xác định'],
])('formats season evidence (%s / %s) for administrators', (finalizationEvidence, voidEvidence, finalLabel, voidLabel) => {
  mount(<ReadinessView data={{ seasonId: '9', finalizationEvidence, voidEvidence }} />);
  const valueFor = (label) => screen.getByText(label, { selector: 'dt' }).nextElementSibling.textContent;
  expect(valueFor('Minh chứng chốt')).toBe(finalLabel);
  expect(valueFor('Minh chứng hủy')).toBe(voidLabel);
  const technical = screen.getByText('Thông tin kỹ thuật').closest('details');
  expect(technical.open).toBe(false);
  const debug = JSON.parse(technical.querySelector('pre').textContent);
  expect(debug['Minh chứng chốt']).toBe(finalizationEvidence);
  expect(debug['Minh chứng hủy']).toBe(voidEvidence);
});

it('localizes match statuses and rank tiers in season readiness rows', () => {
  mount(<ReadinessView data={{
    seasonId: '9',
    ranks: { items: [{ id: '1', rankTier: 'IRON', currentRating: 0, activationVersion: 2 }] },
    matches: { items: [
      { id: '2', tournamentId: '5', status: 'SCHEDULED' },
      { id: '3', tournamentId: '5', status: 'UNRECOGNIZED' },
    ] },
  }} />);
  expect(screen.getByText(/Sắt · 0 Elo/)).toBeTruthy();
  expect(screen.getByText('Giải #5 · Chờ thi đấu')).toBeTruthy();
  expect(screen.getByText('Giải #5 · Chưa xác định trạng thái trận')).toBeTruthy();
});

beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  rows = [];
  available = true;
  hasPermission.mockReturnValue(true);
  client.get.mockImplementation(async (url, { params } = {}) => {
    if (url === '/workflows/v2/capabilities')
      return { data: { protocol: 'SEASON_REGISTRATION_V2', available, reason: 'TEST_BOUNDARY' } };
    if (url === '/rank-seasons/9') {
      const row = rows.find((r) => r.id === '9');
      if (!row) throw { response: { status: 404 } };
      return { data: {
        season: { ...row, seasonNumber: row.number, enrollmentCount: row.enrolledUsers, sportName: 'Pickleball' },
        audits: { items: [], total: 0 }, finalization: null, voidAudit: null,
      } };
    }
    if (url === '/rank-seasons') {
      const filtered = rows.filter(r => (!params.sportId || r.sportId === params.sportId)
        && (!params.status || r.status === params.status)
        && (!params.search || r.name.includes(params.search) || String(r.number) === params.search));
      return { data: { items: filtered.slice(params.page * 20, (params.page + 1) * 20)
        .map(r => ({ ...r, sportName: r.sportName ?? 'Pickleball', seasonNumber:r.number, enrollmentCount:r.enrolledUsers })),
        total: filtered.length, page: params.page, size: 20 } };
    }
    if (url === '/workflows/v2/sports/6/seasons') {
      const filtered = rows.filter(
        (r) =>
          (!params.status || r.status === params.status) &&
          (!params.keyword || r.name.includes(params.keyword)),
      );
      return {
        data: {
          content: filtered.slice(params.page * 20, (params.page + 1) * 20),
          total: String(filtered.length),
          page: params.page,
          size: 20,
        },
      };
    }
    throw Error('UNEXPECTED_READ:' + url);
  });
  client.post.mockImplementation(async (url, body) => {
    const operation = url.endsWith('/activate')
      ? 'ACTIVATE'
      : url.endsWith('/close')
        ? 'CLOSE'
        : 'CREATE';
    if (operation === 'CREATE')
      rows = [
        fixture({ number: body.number, name: body.name, startAt: body.startAt, endAt: body.endAt }),
      ];
    else
      rows = [
        {
          ...rows[0],
          version: rows[0].version + 1,
          status: operation === 'ACTIVATE' ? 'ACTIVE' : 'CLOSING',
        },
      ];
    return {
      data: {
        protocol: 'SEASON_LIFECYCLE_V2',
        commandId: body.commandId,
        operation,
        sportId: '6',
        seasonId: '9',
        auditId: '1',
        version: rows[0].version,
        occurredAt: '2026-11-30T00:00:00Z',
      },
    };
  });
});
async function createForm() {
  const opener = await screen.findByRole('button', { name: 'Tạo mùa' });
  await waitFor(() => expect(opener.disabled).toBe(false));
  fireEvent.click(opener);
  const dialog = screen.getByRole('dialog');
  for (const [name, value] of [
    ['Môn thể thao', '6'],
    ['Số mùa', '1'],
    ['Tên mùa giải', 'Mùa kiểm thử'],
    ['Bắt đầu (giờ Việt Nam)', '2026-11-30T07:00'],
    ['Kết thúc (giờ Việt Nam)', '2026-12-05T07:00'],
  ])
    await changeFormField(within(dialog).getByLabelText(name), value);
  await waitFor(() =>
    expect(within(dialog).getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(false),
  );
  return dialog;
}
it('sorts season sport options numerically and only filters the creation list', async () => {
  const sports = [
    { id: 6, name: 'Pickleball', status: 'ACTIVE' },
    { id: 21, name: 'Retired sport', status: 'INACTIVE' },
    { id: '12', name: 'Tennis', status: 'ACTIVE' },
    { id: 30, name: 'Unknown status' },
  ];
  const onSport = vi.fn();
  const view = mount(<SeasonFilters sports={sports} sportId="6" onSport={onSport} />);
  const filter = screen.getByRole('combobox', { name: 'Môn thể thao' });
  expect(filter.textContent).toContain('Pickleball');
  await openDropdown(filter);
  expect((await screen.findAllByRole('option')).map((option) => option.dataset.optionValue))
    .toEqual(['', '30', '21', '12', '6']);
  await chooseDropdownOption(filter, 21);
  expect(onSport).toHaveBeenCalledWith('21');
  view.unmount();

  mount(<CreateSeasonDialog open available sports={sports} />);
  const dialog = screen.getByRole('dialog');
  await openDropdown(within(dialog).getByLabelText('Môn thể thao'));
  expect((await screen.findAllByRole('option')).map((option) => option.dataset.optionValue))
    .toEqual(['', '12', '6']);
  expect([...dialog.querySelector('select').options].map((option) => option.value))
    .toEqual(['', '12', '6']);
});

it('reuses the original create modal, sends only the V2 DTO with Vietnam-to-UTC times and reads persisted rows', async () => {
  mount();
  const dialog = await createForm();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Tạo mùa' }));
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 1: Mùa kiểm thử' });
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/sports/6/seasons',
    {
      commandId: expect.stringMatching(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab]/),
      number: 1,
      name: 'Mùa kiểm thử',
      startAt: '2026-11-30T00:00:00.000Z',
      endAt: '2026-12-05T00:00:00.000Z',
    },
    { timeout: 15000 },
  );
  expect(screen.queryByText('Season và enrollment V2')).toBeNull();
  expect(
    screen.getByRole('link', { name: 'Xem chi tiết mùa 1: Mùa kiểm thử' }).getAttribute('href'),
  ).toContain('?sportId=6');
  expect(
    client.get.mock.calls.filter(([url]) => url === '/rank-seasons').length,
  ).toBeGreaterThanOrEqual(2);
  expect(sessionStorage.length).toBe(0);
});
it('detail and activation use server status/version and read back ACTIVE without legacy endpoints', async () => {
  rows = [fixture({ version: 7 })];
  mountDetail();
  fireEvent.click(await screen.findByRole('button', { name: 'Kích hoạt mùa' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText('Đang diễn ra');
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/sports/6/seasons/9/activate',
    {
      commandId: expect.any(String),
      expectedVersion: '7',
    },
    { timeout: 15000 },
  );
  expect(await screen.findByText('Bản số 8')).toBeTruthy();
  expect(client.get.mock.calls.every(([url]) => url.startsWith('/workflows/v2/') || url.startsWith('/rank-seasons'))).toBe(true);
  expect(screen.queryByRole('button', { name: /Chốt mùa|Hủy mùa/ })).toBeNull();
});
it.each([400, 403, 409, 503])(
  'shows actual create HTTP %s rejection without legacy fallback or automatic retry',
  async (status) => {
    client.post.mockRejectedValue({ response: { status } });
    mount();
    const dialog = await createForm();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Tạo mùa' }));
    await waitFor(() => expect(screen.getAllByRole('alert').length).toBeGreaterThan(0));
    expect(client.post).toHaveBeenCalledTimes(1);
    expect(rows).toEqual([]);
    expect(sessionStorage.length).toBe(0);
    expect(within(dialog).getByLabelText('Tên mùa giải').value).toBe('Mùa kiểm thử');
    expect(screen.queryByRole('link', { name: 'Xem chi tiết mùa 1: Mùa kiểm thử' })).toBeNull();
  },
);
it('capability OFF and revoked frontend permission keep writes unavailable', async () => {
  available = false;
  const first = mount();
  await screen.findByText(/Chức năng quản lý mùa hiện chưa khả dụng/);
  expect(client.get.mock.calls.some(([url]) => url.endsWith('/seasons'))).toBe(false);
  expect(screen.getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(true);
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(client.post).not.toHaveBeenCalled();
  first.unmount();
  available = true;
  hasPermission.mockReturnValue(false);
  mount();
  expect(screen.queryByRole('button', { name: 'Tạo mùa' })).toBeNull();
  await screen.findByRole('alert');
  expect(client.post).not.toHaveBeenCalled();
});
it('unknown POST remains blocked across remount; only explicit GET reconciliation releases it', async () => {
  client.post.mockImplementation(async (url, body) => {
    rows = [fixture({ name: body.name, startAt: body.startAt, endAt: body.endAt })];
    throw Error('TIMEOUT');
  });
  const first = mount();
  const dialog = await createForm();
  fireEvent.submit(dialog.querySelector('form'));
  fireEvent.submit(dialog.querySelector('form'));
  await screen.findByText(/Kết quả thao tác chưa được xác nhận/);
  await waitFor(() =>
    expect(within(dialog).getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(true),
  );
  expect(client.post).toHaveBeenCalledTimes(1);
  first.unmount();
  mount();
  expect(screen.getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(true);
  fireEvent.click(await screen.findByRole('button', { name: 'Đối chiếu kết quả với máy chủ' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(false));
  expect(client.post).toHaveBeenCalledTimes(1);
  expect(sessionStorage.length).toBe(0);
});
it('a committed receipt followed by a failed read stays blocked and never claims create success', async () => {
  let accepted = false;
  client.post.mockImplementation(async (url, body) => {
    accepted = true;
    return {
      data: {
        protocol: 'SEASON_LIFECYCLE_V2',
        commandId: body.commandId,
        operation: 'CREATE',
        sportId: '6',
        seasonId: '9',
        auditId: '1',
        version: 1,
        occurredAt: '2026-11-30T00:00:00Z',
      },
    };
  });
  const get = client.get.getMockImplementation();
  client.get.mockImplementation((url, options) =>
    accepted && url.endsWith('/seasons')
      ? Promise.reject({ response: { status: 503 } })
      : get(url, options),
  );
  mount();
  const dialog = await createForm();
  fireEvent.submit(dialog.querySelector('form'));
  await screen.findByText(/Kết quả thao tác chưa được xác nhận/);
  await waitFor(() => expect(client.post).toHaveBeenCalledTimes(1));
  expect(sessionStorage.length).toBe(1);
  expect(screen.queryByRole('link', { name: 'Xem chi tiết mùa 1: Mùa kiểm thử' })).toBeNull();
});
it('defaults to all sports, paginates across sports, and resets the page when filtering', async () => {
  rows = Array.from({ length: 21 }, (_, i) =>
    fixture({
      id: String(i + 1),
      number: i + 1,
      name: 'Mùa ' + (i + 1),
      ...(i % 2 === 0 ? { sportId: '12', sportName: 'Tennis' } : {}),
    }),
  );
  mount();
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 1: Mùa 1' });
  const filter = screen.getByRole('combobox', { name: 'Môn thể thao' });
  expect(filter.textContent).toBe('Tất cả môn thể thao');
  const table = screen.getByRole('table', { name: 'Danh sách mùa giải xếp hạng' });
  expect(within(table).getAllByText('Tennis').length).toBeGreaterThan(0);
  expect(within(table).getAllByText('Pickleball').length).toBeGreaterThan(0);
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 21: Mùa 21' });
  expect(client.get).toHaveBeenLastCalledWith(
    '/rank-seasons',
    expect.objectContaining({ params: expect.objectContaining({ page: 1, sportId: undefined }) }),
  );
  await chooseDropdownOption(filter, 6);
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 2: Mùa 2' });
  expect(screen.queryByRole('link', { name: 'Xem chi tiết mùa 1: Mùa 1' })).toBeNull();
  await chooseDropdownOption(screen.getByLabelText('Trạng thái mùa'), 'ACTIVE');
  await waitFor(() =>
    expect(client.get).toHaveBeenLastCalledWith(
      '/rank-seasons',
      expect.objectContaining({
        params: expect.objectContaining({ page: 0, sportId: '6', status: 'ACTIVE' }),
      }),
    ),
  );
  await screen.findByText('Chưa có dữ liệu mùa.');
});

it('honors a sport in the list URL until the operator clears it', async () => {
  rows = [
    fixture({ name: 'Mùa Pickleball' }),
    fixture({ id: '10', sportId: '12', sportName: 'Tennis', name: 'Mùa Tennis' }),
  ];
  mount(<RankSeasonsPage />, '/admin/rank-seasons?sportId=12');
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 1: Mùa Tennis' });
  expect(screen.queryByRole('link', { name: 'Xem chi tiết mùa 1: Mùa Pickleball' })).toBeNull();
  const filter = screen.getByRole('combobox', { name: 'Môn thể thao' });
  expect(filter.textContent).toBe('Tennis');
  const requests = client.get.mock.calls.filter(([url]) => url === '/rank-seasons');
  expect(requests.length).toBeGreaterThan(0);
  expect(requests.every(([, options]) => options.params.sportId === '12')).toBe(true);
  await chooseDropdownOption(filter, '');
  await screen.findByRole('link', { name: 'Xem chi tiết mùa 1: Mùa Pickleball' });
  expect(filter.textContent).toBe('Tất cả môn thể thao');
});

it('shows loading before the all-sports empty state', async () => {
  const get = client.get.getMockImplementation();
  let finish;
  client.get.mockImplementation((url, options) =>
    url === '/rank-seasons' ? new Promise((resolve) => { finish = resolve; }) : get(url, options),
  );
  mount();
  await waitFor(() => expect(finish).toBeTypeOf('function'));
  expect(screen.getByRole('combobox', { name: 'Môn thể thao' }).textContent).toBe('Tất cả môn thể thao');
  expect(screen.getByText('Đang tải dữ liệu mùa…')).toBeTruthy();
  expect(screen.queryByText('Chưa có dữ liệu mùa.')).toBeNull();
  await act(async () => finish({ data: { items: [], total: 0, page: 0, size: 20 } }));
  expect(await screen.findByText('Chưa có dữ liệu mùa.')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Sau' }).disabled).toBe(true);
});
it('closing an ended ACTIVE season only invokes close and reads CLOSING, never finalize/reset', async () => {
  rows = [fixture({ status: 'ACTIVE', version: 4, endAt: '2021-01-01T00:00:00Z' })];
  mountDetail();
  fireEvent.click(await screen.findByRole('button', { name: 'Ngừng nhận trận xếp hạng mới' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText('Đang đối soát');
  expect(client.post).toHaveBeenCalledExactlyOnceWith(
    '/workflows/v2/sports/6/seasons/9/close',
    {
      commandId: expect.any(String),
      expectedVersion: '4',
    },
    { timeout: 15000 },
  );
  expect(await screen.findByText('Bản số 5')).toBeTruthy();
});
it('activation conflict displays 409 and refreshes the authoritative version without re-POST', async () => {
  rows = [fixture({ version: 3 })];
  client.post.mockImplementation(async () => {
    rows = [fixture({ version: 8 })];
    throw { response: { status: 409 } };
  });
  mountDetail();
  fireEvent.click(await screen.findByRole('button', { name: 'Kích hoạt mùa' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Dữ liệu đã thay đổi');
  await screen.findByText('Bản số 8');
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('GET cannot clear an unknown create when no matching committed season is found', async () => {
  client.post.mockRejectedValue({ response: { status: 500 } });
  mount();
  const dialog = await createForm();
  fireEvent.submit(dialog.querySelector('form'));
  await waitFor(() => expect(sessionStorage.length).toBe(1));
  await waitFor(() =>
    expect(within(dialog).getByRole('button', { name: 'Hủy' }).disabled).toBe(false),
  );
  fireEvent.click(within(dialog).getByRole('button', { name: 'Hủy' }));
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Đối chiếu kết quả với máy chủ' }).disabled).toBe(
      false,
    ),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Đối chiếu kết quả với máy chủ' }));
  await screen.findByText(/Chưa đối chiếu được kết quả/);
  expect(sessionStorage.length).toBe(1);
  expect(client.post).toHaveBeenCalledTimes(1);
});
it('invalid receipt command identity never reports success and blocks a second POST', async () => {
  client.post.mockResolvedValue({
    data: { protocol: 'SEASON_LIFECYCLE_V2', commandId: 'forged', operation: 'CREATE' },
  });
  mount();
  const dialog = await createForm();
  fireEvent.submit(dialog.querySelector('form'));
  await waitFor(() =>
    expect(within(dialog).getByRole('button', { name: 'Tạo mùa' }).disabled).toBe(true),
  );
  await waitFor(() => expect(client.post).toHaveBeenCalledTimes(1));
  fireEvent.submit(dialog.querySelector('form'));
  expect(client.post).toHaveBeenCalledTimes(1);
  expect(sessionStorage.length).toBe(1);
});
it.each([403, 503])(
  'failed authoritative GET %s displays the error and never falls back to legacy reads',
  async (status) => {
    const get = client.get.getMockImplementation();
    client.get.mockImplementation((url, options) =>
      url === '/rank-seasons' ? Promise.reject({ response: { status } }) : get(url, options),
    );
    mount();
    const error = await screen.findByRole('alert');
    expect(error.textContent).toContain(
      status === 403 ? 'không có quyền' : 'Không thể tải dữ liệu mùa giải',
    );
    expect(client.post).not.toHaveBeenCalled();
    expect(client.get.mock.calls.every(([url]) => url.startsWith('/workflows/v2/') || url.startsWith('/rank-seasons'))).toBe(true);
    expect(screen.queryByText('Chưa có dữ liệu mùa.')).toBeNull();
  },
);

it('keeps the tools collapsed and restores keyboard focus after closing the create dialog', async () => {
  const user = userEvent.setup();
  mount();
  const toggle = screen.getByText('Công cụ quản trị nâng cao');
  expect(toggle.parentElement.open).toBe(false);
  await user.click(toggle);
  expect(toggle.parentElement.open).toBe(true);
  expect(screen.getByRole('link', { name: 'Kiểm tra điều kiện' }).getAttribute('href')).toBe(
    '/admin/rank-seasons/readiness',
  );
  const opener = screen.getByRole('button', { name: 'Tạo mùa' });
  await waitFor(() => expect(opener.disabled).toBe(false));
  opener.focus();
  await user.keyboard('{Enter}');
  await screen.findByRole('dialog', { name: 'Tạo mùa xếp hạng' });
  await user.keyboard('{Escape}');
  await waitFor(() => expect(document.activeElement).toBe(opener));
});

it('retries a failed list and preserves the reference column order with the actual enrollment count', async () => {
  const get = client.get.getMockImplementation();
  let fail = true;
  client.get.mockImplementation((url, options) => {
    if (fail && url === '/rank-seasons') return Promise.reject({ response: { status: 503 } });
    return get(url, options);
  });
  rows = [fixture({ enrolledUsers: '17' })];
  mount();
  const retry = await screen.findByRole('button', { name: 'Thử lại' });
  expect(screen.queryByRole('table')).toBeNull();
  fail = false;
  fireEvent.click(retry);
  const table = await screen.findByRole('table', { name: 'Danh sách mùa giải xếp hạng' });
  expect(
    within(table)
      .getAllByRole('columnheader')
      .map((cell) => cell.textContent),
  ).toEqual([
    'Mùa',
    'Môn',
    'Trạng thái',
    'Thời gian địa phương',
    'Người chơi đầu mùa',
    'Phiên bản dữ liệu',
    'Thao tác',
  ]);
  expect(within(table).getByText('17 đã ghi nhận')).toBeTruthy();
});

it('reloads persisted lifecycle and terminal audit for a closed season', async () => {
  rows = [fixture({ status: 'CLOSED', version: 4 })];
  const get = client.get.getMockImplementation();
  const event = {
    id: '1', source: 'MANUAL', actorUserId: '21', previousStatus: 'CLOSING', newStatus: 'CLOSED',
    previousVersion: 3, newVersion: 4, occurredAt: '2026-12-05T00:00:00Z', snapshotCount: 20,
  };
  client.get.mockImplementation(async (url, options) => {
    const result = await get(url, options);
    return url === '/rank-seasons/9'
      ? { data: { ...result.data, audits: { items: [event], total: 1 }, finalization: event } }
      : result;
  });
  const first = mountDetail();
  await screen.findByText('Snapshot: 20', { exact: true });
  first.unmount();
  mountDetail();
  await screen.findByText('Snapshot: 20', { exact: true });
  expect(client.get.mock.calls.filter(([url]) => url === '/rank-seasons/9')).toHaveLength(2);
});

it('reads the overview and keeps unknown evidence and scheduler capability visible', async () => {
  const get = client.get.getMockImplementation();
  client.get.mockImplementation(async (url, options) => {
    if (url === '/rank-seasons/readiness') return { data: {
      items: [{ id: '6', name: 'Pickleball', dataReadiness: 'UNKNOWN_OR_UNVERIFIABLE',
        findings: [{ code: 'WORKFLOW_EVIDENCE_NOT_CHECKED', description: 'Kiểm tra theo mùa' }] }],
      total: 3, needsReviewCount: 2, consistentCount: 0, dataReadiness: 'UNKNOWN_OR_UNVERIFIABLE',
    } };
    if (url === '/rank-seasons/scheduler') return { data: {
      enabled: false, configured: true, runtimeMode: 'V27_WORKFLOW_V2', reason: 'V27_AUTOMATION_UNAVAILABLE',
      pollIntervalSeconds: 60, batchSize: 100, lastTick: null,
    } };
    return get(url, options);
  });
  const first = mount(<RankReadinessPage />);
  await screen.findByText('Môn có dữ liệu nhất quán');
  expect(client.get).toHaveBeenCalledWith('/rank-seasons/readiness',
    { params: { page: 0, size: 10 }, timeout: 15000 });
  first.unmount();
  mount(<RankSchedulerPage />);
  await waitFor(() => expect(client.get).toHaveBeenCalledWith('/rank-seasons/scheduler', { timeout: 15000 }));
  expect(await screen.findByText(/V27 chưa hỗ trợ/)).toBeTruthy();
  expect(screen.getByText('Chế độ từ máy chủ: Vận hành V27.')).toBeTruthy();
  const technical = screen.getByText('Thông tin kỹ thuật').closest('details');
  expect(technical.open).toBe(false);
  expect(JSON.parse(technical.querySelector('pre').textContent)['Chế độ vận hành']).toBe('V27_WORKFLOW_V2');
});
