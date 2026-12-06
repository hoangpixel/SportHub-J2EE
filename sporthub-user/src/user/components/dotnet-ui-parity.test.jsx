import SeasonUnavailable from '@/admin/components/season-unavailable';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen, fireEvent, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import RankSeasonsPage from '@/admin/pages/rank-seasons';
import PermissionsPage from '@/admin/pages/permissions';
import TeamsPage from '@/admin/pages/teams';
import { ProfileSidebar } from '@/user/pages/profile';
import { RankEmblem } from '@/components/shared/rank-emblem';
import { getRankAsset, rankAssets } from '@/services/rank-assets';
import { seasonService } from '@/services/seasonService';
import teamWorkspaceApi from '@/services/teamWorkspace-adapter';
import { saveRolePermissions } from '@/services/access-control-ui';
import * as accessApi from '@/services/accessControlParityApi';
import client from '@/config/axiosClient';
import Swal from 'sweetalert2';
import { hasPermission } from '@/services/authz';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), put: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/parity-adapters', () => ({
  getPublicSports: vi
    .fn()
    .mockResolvedValue({ data: [{ id: 3, name: 'Tennis', status: 'ACTIVE' }] }),
}));
vi.mock('@/services/authz', () => ({
  hasPermission: vi.fn(() => true),
  getAuthClaims: () => ({
    userId: 1,
    isAuthenticated: true,
    permissions: ['MANAGE_ROLE_PERMISSIONS'],
    roles: [],
  }),
}));
vi.mock('sweetalert2', () => ({
  default: { fire: vi.fn().mockResolvedValue({ isConfirmed: true }) },
}));
const mount = (x) => render(<MemoryRouter>{x}</MemoryRouter>);
it.each([[['CREATE_TEAM']], [['MANAGE_TEAMS']], [[]]])(
  'does not expose administrative create without both grants: %j',
  async (grants) => {
    hasPermission.mockImplementation((code) => code === 'VIEW_TEAMS' || grants.includes(code));
    client.get.mockResolvedValue({
      data: { content: [], number: 0, totalElements: 0, totalPages: 0 },
    });
    mount(<TeamsPage />);
    await screen.findByText('Chưa có đội phù hợp bộ lọc.');
    expect(screen.queryByRole('button', { name: 'Tạo đội mới' })).toBeNull();
    expect(screen.queryByRole('dialog')).toBeNull();
    expect(client.post).not.toHaveBeenCalled();
  },
);
beforeEach(() => {
  vi.clearAllMocks();
  hasPermission.mockImplementation(() => true);
});
afterEach(cleanup);
it('keeps season management fail closed when the server capability is unavailable', async () => {
  client.get.mockImplementation(async (path) =>
    path === '/workflows/v2/capabilities' ? { data: { available: false } } : { data: [] },
  );
  mount(<RankSeasonsPage />);
  expect(screen.getByRole('heading', { name: 'Mùa xếp hạng' })).toBeTruthy();
  expect(await screen.findByText(/Chức năng quản lý mùa hiện chưa khả dụng/)).toBeTruthy();
  const create = screen.getByRole('button', { name: 'Tạo mùa' });
  expect(create.disabled).toBe(true);
  fireEvent.click(create);
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(screen.queryByRole('button', { name: /Kết thúc mùa giải.*Reset Elo/ })).toBeNull();
  const tools = screen.getByText('Công cụ quản trị nâng cao').closest('details');
  tools.open = true;
  expect(
    within(tools)
      .getByRole('link', { name: /Lịch tự động/ })
      .getAttribute('href'),
  ).toBe('/admin/rank-seasons/scheduler');
  expect(client.post).not.toHaveBeenCalled();
});
it('shows the original confirmation safeguards but cannot confirm with missing authoritative Season identity', async () => {
  mount(<SeasonUnavailable />);
  fireEvent.click(screen.getByRole('button', { name: 'Xem giao diện xác nhận (không gửi)' }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByText(/Thành tích cuối mùa sẽ được lưu bất biến/)).toBeTruthy();
  expect(within(dialog).getByRole('button', { name: 'Xác nhận chốt mùa' }).disabled).toBe(true);
  expect(client.post).not.toHaveBeenCalled();
});
it.each([
  {
    path: '/rank-seasons',
    options: { params: { sportId: 3, page: 0, size: 20 }, timeout: 15000 },
    read: (params) => seasonService.list(params),
    data: { items: [], page: 0, size: 20, total: 0 },
  },
  {
    path: '/rank-seasons/9',
    options: { params: { sportId: 3, auditPage: 0, auditSize: 20 }, timeout: 15000 },
    read: (params) => seasonService.detail(9, params),
    data: {
      season: { id: '9', sportId: '3', status: 'ACTIVE' },
      audits: { items: [], page: 0, size: 20, total: 0 },
      finalization: null,
      voidAudit: null,
    },
  },
  {
    path: '/rank-seasons/readiness',
    options: { params: { page: 0, size: 10 }, timeout: 15000 },
    read: (params) => seasonService.readiness(null, params),
    data: { items: [], page: 0, size: 10, total: 0 },
  },
  {
    path: '/rank-seasons/9/readiness',
    options: { params: { sportId: 3, page: 0, size: 10 }, timeout: 15000 },
    read: (params) => seasonService.readiness(9, params),
    data: { seasonId: '9', status: 'ACTIVE', findings: [] },
  },
  {
    path: '/rank-seasons/scheduler',
    options: { timeout: 15000 },
    read: () => seasonService.scheduler(),
    data: { enabled: false, runtimeMode: 'V27_WORKFLOW_V2', reason: 'V27_AUTOMATION_UNAVAILABLE' },
  },
])('reads $path through the admin GET contract', async ({ path, options, read, data }) => {
  client.get.mockResolvedValueOnce({ data });
  await expect(read(options.params)).resolves.toEqual(data);
  expect(client.get).toHaveBeenCalledExactlyOnceWith(path, options);
  expect(client.post).not.toHaveBeenCalled();
  expect(client.put).not.toHaveBeenCalled();
});
it('unavailable legacy Season commands and global Team transports remain blocked', async () => {
  for (const name of [
    'preview',
    'completionPreview',
    'complete',
    'finalize',
    'create',
    'transition',
    'void',
    'mine',
    'matches',
  ])
    await expect(seasonService[name](999, {})).rejects.toMatchObject({
      code: 'SEASON_WRITE_UNAVAILABLE',
      response: { status: 503 },
    });
  await expect(teamWorkspaceApi.list()).rejects.toMatchObject({ response: { status: 503 } });
  await expect(teamWorkspaceApi.invite(999, {})).rejects.toMatchObject({
    response: { status: 503 },
  });
  expect(client.get).not.toHaveBeenCalled();
  expect(client.post).not.toHaveBeenCalled();
  expect(client.put).not.toHaveBeenCalled();
});
it('admin team page uses global inventory, displays server owner and never treats own teams as global', async () => {
  client.get.mockResolvedValueOnce({
    data: {
      content: [
        {
          team: {
            id: 7,
            sportId: 3,
            sportName: 'Tennis',
            ownerUserId: 9,
            ownerName: 'Actual owner',
            name: 'Actual team',
            status: 'ACTIVE',
            description: null,
            logoUrl: null,
            createdAt: null,
            updatedAt: null,
          },
          canEditMetadata: false,
          canManageMembership: false,
        },
      ],
      number: 0,
      totalElements: 1,
      totalPages: 1,
    },
  });
  mount(<TeamsPage />);
  await screen.findByText('Chủ đội: Actual owner');
  expect(screen.getByRole('button', { name: 'Chi tiết Actual team' })).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Tạo đội mới' })).toBeTruthy();
  expect(client.get).toHaveBeenCalledExactlyOnceWith('/admin/teams', expect.any(Object));
  expect(client.post).not.toHaveBeenCalled();
});
it('uses every backend permission and preserves hidden assignments with sensitive explicit-save confirmation', async () => {
  const catalog = [
    { id: 1, code: 'VIEW_TEAMS', description: 'Xem đội' },
    { id: 2, code: 'FINALIZE_RANK_SEASONS', description: 'Chốt mùa' },
    ...Array.from({ length: 40 }, (_, i) => ({
      id: i + 3,
      code: 'BACKEND_CAPABILITY_' + i,
      description: 'Backend supplied',
    })),
  ];
  let desired = ['VIEW_TEAMS'];
  const roles = () => [
    { id: 1, name: 'ADMIN', permissions: ['VIEW_TEAMS'] },
    { id: 2, name: 'STAFF', permissions: [...desired] },
  ];
  client.get.mockImplementation((url) =>
    Promise.resolve({ data: url.endsWith('/permissions') ? catalog : roles() }),
  );
  client.put.mockImplementation((url, body) => {
    desired = body.permissionCodes;
    return Promise.resolve({ status: 200, data: roles()[1] });
  });
  mount(<PermissionsPage />);
  await screen.findByRole('button', { name: 'STAFF' });
  expect(screen.getByLabelText(/BACKEND_CAPABILITY_39/).disabled).toBe(true);
  expect(screen.getByText(/ADMIN chỉ đọc/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'STAFF' }));
  fireEvent.change(screen.getByRole('textbox', { name: 'Tìm quyền' }), {
    target: { value: 'FINALIZE' },
  });
  fireEvent.click(screen.getByRole('checkbox', { name: /FINALIZE_RANK_SEASONS/ }));
  expect(client.put).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Lưu phân quyền' }));
  await waitFor(() => expect(client.put).toHaveBeenCalledTimes(1));
  expect(client.put).toHaveBeenCalledWith('/admin/access/roles/2/permissions', {
    permissionCodes: ['VIEW_TEAMS', 'FINALIZE_RANK_SEASONS'],
  });
  expect(Swal.fire).toHaveBeenCalledWith(
    expect.objectContaining({ title: 'Xác nhận thay đổi quyền nhạy cảm' }),
  );
  expect(
    client.get.mock.calls.every(([url]) =>
      ['/admin/access/roles', '/admin/access/permissions'].includes(url),
    ),
  ).toBe(true);
});
it('detects observed stale permission catalogs without pretending Java has an atomic expectedPermissions contract', async () => {
  client.get.mockResolvedValueOnce({
    data: [{ id: 2, name: 'STAFF', permissions: ['CHANGED_SERVER_GRANT'] }],
  });
  await expect(
    saveRolePermissions(accessApi, 2, ['VIEW_TEAMS'], ['VIEW_TEAMS', 'MANAGE_TEAMS']),
  ).rejects.toMatchObject({ code: 'ROLE_CHANGED' });
  expect(client.put).not.toHaveBeenCalled();
});
it('ports every actual rank image and distinguishes unknown/missing tier without deriving it from rating', () => {
  expect(Object.keys(rankAssets)).toHaveLength(10);
  for (const tier of Object.keys(rankAssets)) expect(getRankAsset(tier).src).toMatch(/\.png/);
  expect(getRankAsset('UNKNOWN').src).toBeNull();
  render(<RankEmblem tier="IRON" enablePreview={false} />);
  expect(screen.getByRole('img', { name: 'Bậc Sắt' })).toBeTruthy();
  expect(document.querySelector('img').getAttribute('src')).toContain('sat.png');
});
it('keeps the source ProfileSidebar ordering and aliases without changing authentication behavior', () => {
  mount(<ProfileSidebar activeTab="seasons" />);
  const nav = screen.getByRole('navigation', { name: 'Quản lý tài khoản' });
  expect(
    within(nav)
      .getAllByRole('link')
      .slice(0, 6)
      .map((x) => x.textContent.trim()),
  ).toEqual([
    'Hồ sơ cá nhân',
    'Lịch sử thi đấu',
    'Lịch sử mùa giải',
    'Đổi mật khẩu',
    'Lịch đặt của tôi',
    'Đội của tôi',
  ]);
  expect(
    within(nav).getByRole('link', { name: 'Lịch sử mùa giải' }).getAttribute('aria-current'),
  ).toBe('page');
});
