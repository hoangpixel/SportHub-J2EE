import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor, within, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import BatchImportExportButton from './BatchImportExportButton';
import { batchService as api } from '@/services/batchService';
import { jobTime, rowErrorLabels, batchFilterChips } from './batchLabels';
vi.mock('@/services/batchService', () => ({
  batchService: {
    configuration: vi.fn(),
    preview: vi.fn(),
    history: vi.fn(),
    job: vi.fn(),
    startImport: vi.fn(),
    startExport: vi.fn(),
    template: vi.fn(),
    catchUp: vi.fn(),
    download: vi.fn(),
    errors: vi.fn(),
  },
  batchError: () => 'Lỗi thực tế',
  saveBatchBlob: vi.fn(),
}));
const permissions = vi.hoisted(() => ({ rank: true }));
vi.mock('@/services/authz', () => ({
  hasPermission: (code) => permissions.rank && code === 'MANAGE_RANK_SEASONS',
  getAuthClaims: () => ({ userId: 7 }),
}));
const config = {
  id: 'ACCOUNT',
  importColumns: ['username', 'email', 'fullName', 'password'],
  secretColumns: ['password'],
  exportColumns: ['username', 'email'],
  maxBytes: 2000000,
  maxRows: 1000,
  instructions: ['Rank được khởi tạo theo mùa hiện tại.'],
  catchUp: {
    path: '/admin/batch/ACCOUNT/rank-catch-up',
    permission: 'MANAGE_RANK_SEASONS',
    label: 'Bổ sung Rank còn thiếu',
    targetKey: 'userId',
  },
  importAllowed: true,
  exportAllowed: true,
};
const preview = {
  token: 'opaque',
  digest: 'digest',
  total: 1,
  valid: 1,
  invalid: 0,
  rows: [
    {
      row: 2,
      values: {
        username: 'player01',
        email: 'player@example.test',
        fullName: 'Player',
        password: 'MustNeverRender',
      },
      errors: [],
    },
  ],
};
beforeEach(() => {
  vi.resetAllMocks();
  permissions.rank = true;
  sessionStorage.clear();
  api.configuration.mockResolvedValue(config);
  api.history.mockResolvedValue([]);
  api.preview.mockResolvedValue(preview);
  api.startImport.mockResolvedValue({ id: '8' });
  api.startExport.mockResolvedValue({ id: '9' });
  api.job.mockResolvedValue({
    id: '8',
    resource: 'ACCOUNT',
    operation: 'IMPORT',
    status: 'COMPLETED',
    processed: 1,
    success: 1,
    total: 1,
    rows: [{ rowNumber: 2, outcome: 'SUCCESS', code: 'CREATED' }],
    errors: [],
  });
});
async function open() {
  render(
    <BatchImportExportButton
      resource="ACCOUNT"
      filters={{ keyword: 'needle', status: 'ACTIVE' }}
    />,
  );
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
}
async function inspect() {
  await userEvent.upload(
    screen.getByLabelText('Chọn file CSV'),
    new File(
      ['username,email,fullName,password\nplayer01,player@example.test,Player,MustNeverRender'],
      'accounts.csv',
      { type: 'text/csv' },
    ),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Kiểm tra dữ liệu' }));
  await screen.findByRole('region', { name: 'Kết quả kiểm tra CSV' });
}
it('requires preview confirmation, redacts passwords and uses actual committed job counts', async () => {
  await open();
  await inspect();
  expect(screen.queryByText('MustNeverRender')).toBeNull();
  const confirm = screen.getByRole('button', { name: 'Xác nhận nhập' });
  expect(confirm.disabled).toBe(true);
  expect(api.startImport).not.toHaveBeenCalled();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(confirm);
  await screen.findByText(/Tác vụ #8/);
  expect(api.startImport).toHaveBeenCalledExactlyOnceWith(
    'ACCOUNT',
    expect.objectContaining({
      previewToken: 'opaque',
      digest: 'digest',
      commandId: expect.stringMatching(/^[a-f0-9-]{36}$/),
    }),
  );
  expect(JSON.stringify(api.startImport.mock.calls)).not.toContain('MustNeverRender');
  expect(screen.getByText(/Đã lưu: 1/)).toBeTruthy();
  expect(sessionStorage.length).toBe(0);
});
it('network uncertainty persists intent and never resubmits POST; history recovers exact command', async () => {
  api.startImport.mockRejectedValue(new Error('network'));
  await open();
  await inspect();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận nhập' }));
  await screen.findByText(/Kết quả lệnh chưa rõ/);
  expect(screen.getByRole('button', { name: 'Xác nhận nhập' }).disabled).toBe(true);
  expect(api.startImport).toHaveBeenCalledTimes(1);
  const command = api.startImport.mock.calls[0][1].commandId;
  api.history.mockResolvedValue([
    {
      id: '8',
      resource: 'ACCOUNT',
      commandId: command,
      status: 'COMPLETED',
      operation: 'IMPORT',
      success: 1,
      processed: 1,
    },
  ]);
  await userEvent.click(screen.getByRole('button', { name: 'Đối chiếu lịch sử' }));
  await waitFor(() => expect(screen.queryByText(/Kết quả lệnh chưa rõ/)).toBeNull());
  expect(api.startImport).toHaveBeenCalledTimes(1);
});
it('exports allowlisted columns with current filters and shows persisted history', async () => {
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledWith(
      'ACCOUNT',
      expect.objectContaining({
        filters: { keyword: 'needle', status: 'ACTIVE' },
        columns: ['username', 'email'],
      }),
    ),
  );
  expect(JSON.stringify(api.startExport.mock.calls)).not.toContain('password');
  await userEvent.click(await screen.findByRole('button', { name: 'Đóng chi tiết' }));
  await userEvent.click(screen.getByRole('tab', { name: 'Lịch sử xử lý' }));
  await screen.findByText('Chưa có tác vụ trên trang này.');
  expect(api.history).toHaveBeenCalledWith('ACCOUNT', 0);
});
it('resource configuration denies import controls without fake jobs', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    id: 'VENUE',
    importAllowed: false,
    catchUp: {},
    importColumns: ['name'],
    secretColumns: [],
    exportColumns: ['name'],
  });
  render(<BatchImportExportButton resource="VENUE" />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  expect((await screen.findByRole('button', { name: 'Tải file mẫu' })).disabled).toBe(true);
  expect(screen.getByLabelText('Chọn file CSV').disabled).toBe(true);
  expect(api.preview).not.toHaveBeenCalled();
  expect(api.startImport).not.toHaveBeenCalled();
});
it('provides hidden file picker, real drop selection, removal and configured size rejection', async () => {
  await open();
  const input = screen.getByLabelText('Chọn file CSV');
  expect(input.className).toContain('sr-only');
  const picker = vi.spyOn(input, 'click');
  await userEvent.click(screen.getByRole('button', { name: 'Chọn tệp' }));
  expect(picker).toHaveBeenCalledOnce();
  const file = new File(['data'], 'drop.csv', { type: 'text/csv' });
  fireEvent.drop(screen.getByRole('group', { name: 'Khu vực tải CSV' }), {
    dataTransfer: { files: [file] },
  });
  await screen.findByText('drop.csv');
  expect(screen.getByRole('button', { name: 'Kiểm tra dữ liệu' }).disabled).toBe(false);
  await userEvent.click(screen.getByRole('button', { name: 'Bỏ tệp đã chọn' }));
  expect(screen.queryByText('drop.csv')).toBeNull();
  expect(screen.getByRole('button', { name: 'Kiểm tra dữ liệu' }).disabled).toBe(true);
  fireEvent.drop(screen.getByRole('group', { name: 'Khu vực tải CSV' }), {
    dataTransfer: { files: [new File(['x'.repeat(config.maxBytes + 1)], 'large.csv')] },
  });
  await screen.findByRole('alert');
  expect(api.preview).not.toHaveBeenCalled();
  expect(screen.getByRole('button', { name: 'Kiểm tra dữ liệu' }).disabled).toBe(true);
});
it('renders summary and Vietnamese public labels, deduplicates errors and blocks zero-valid confirmation', async () => {
  api.preview.mockResolvedValue({
    ...preview,
    valid: 0,
    invalid: 1,
    rows: [{ ...preview.rows[0], errors: ['INVALID_EMAIL', 'INVALID_EMAIL', 'FUTURE_POLICY'] }],
  });
  await open();
  await inspect();
  expect(screen.getByRole('heading', { name: 'Nhập / Xuất tài khoản' })).toBeTruthy();
  expect(screen.getByRole('columnheader', { name: 'Tên đăng nhập' })).toBeTruthy();
  expect(screen.getByRole('columnheader', { name: 'Họ và tên' })).toBeTruthy();
  expect(screen.queryByRole('columnheader', { name: /password/i })).toBeNull();
  expect(screen.queryByText('MustNeverRender')).toBeNull();
  expect(screen.getByText('Email không hợp lệ · Mã kiểm tra: FUTURE_POLICY')).toBeTruthy();
  expect(
    screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }).getAttribute('aria-disabled'),
  ).toBe('true');
  expect(screen.getByRole('button', { name: 'Xác nhận nhập' }).disabled).toBe(true);
  expect(rowErrorLabels(['INVALID_EMAIL', 'INVALID_EMAIL'])).toEqual(['Email không hợp lệ']);
});
it('exports all scope with selected public fields and no secret columns', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    exportColumns: ['username', 'email', 'password'],
  });
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.queryByRole('checkbox', { name: 'password' })).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Bỏ chọn tất cả' }));
  expect(screen.getByRole('button', { name: 'Bắt đầu xuất' }).disabled).toBe(true);
  await userEvent.click(screen.getByRole('checkbox', { name: 'Tên đăng nhập' }));
  await userEvent.click(screen.getByRole('radio', { name: /Tất cả dữ liệu được phép/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledWith(
      'ACCOUNT',
      expect.objectContaining({ filters: {}, columns: ['username'] }),
    ),
  );
});
it('keeps catch-up separate and explicitly labeled without triggering it on open', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    catchUp: {
      ...config.catchUp,
      label: 'Bổ sung Rank còn thiếu',
      description: 'Không reset Elo.',
    },
  });
  await open();
  expect(api.catchUp).not.toHaveBeenCalled();
  const summary = screen.getByText('Bổ sung Rank còn thiếu', { selector: 'summary' });
  await userEvent.click(summary);
  await userEvent.type(screen.getByRole('textbox', { name: 'ID tài khoản' }), '24');
  await userEvent.click(screen.getByRole('button', { name: 'Bổ sung Rank còn thiếu' }));
  await waitFor(() =>
    expect(api.catchUp).toHaveBeenCalledExactlyOnceWith(
      'ACCOUNT',
      expect.objectContaining({ permission: 'MANAGE_RANK_SEASONS' }),
      '24',
    ),
  );
});
it('formats offset-less timestamps without assuming UTC and loads structured history automatically', async () => {
  expect(jobTime('2026-12-02T15:00:01.123456')).toBe('02/12/2026 15:00:01 (giờ máy chủ)');
  expect(jobTime('2026-12-02T15:00:01Z')).toContain('22:00:01');
  api.history.mockResolvedValue([
    {
      id: '11',
      operation: 'EXPORT',
      status: 'COMPLETED',
      createdAt: '2026-12-02T15:00:01.123456',
      success: 26,
    },
  ]);
  await open();
  await waitFor(() => expect(api.history).toHaveBeenCalledWith('ACCOUNT', 0));
  await userEvent.click(screen.getByRole('tab', { name: 'Lịch sử xử lý' }));
  expect(await screen.findByRole('button', { name: 'Chi tiết tác vụ 11' })).toBeTruthy();
  expect(screen.getByText('Hoàn tất')).toBeTruthy();
  expect(screen.getByText('26 thành công')).toBeTruthy();
  await userEvent.click(screen.getByRole('button', { name: 'Chi tiết tác vụ 11' }));
  await waitFor(() => expect(api.job).toHaveBeenCalledWith('11'));
  expect(api.startImport).not.toHaveBeenCalled();
  expect(api.startExport).not.toHaveBeenCalled();
});
it('uses presentation overrides for another resource without account labels or APIs', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    id: 'VENUE',
    importColumns: ['name'],
    secretColumns: [],
    exportColumns: ['name'],
    catchUp: {},
    instructions: ['Chỉ nhập địa điểm được phép.'],
  });
  render(
    <BatchImportExportButton
      resource="VENUE"
      presentation={{
        title: 'Nhập / Xuất địa điểm',
        fields: { name: 'Tên địa điểm' },
        policyTitles: ['Chính sách địa điểm'],
      }}
    />,
  );
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByText('Chính sách địa điểm');
  expect(screen.getByRole('heading', { name: 'Nhập / Xuất địa điểm' })).toBeTruthy();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.getByRole('checkbox', { name: 'Tên địa điểm' })).toBeTruthy();
  expect(screen.queryByText('Bổ sung Rank còn thiếu')).toBeNull();
  expect(api.startExport).not.toHaveBeenCalled();
});
it('hides catch-up without Rank permission and preserves job polling without another POST', async () => {
  permissions.rank = false;
  api.job
    .mockResolvedValueOnce({
      id: '8',
      operation: 'IMPORT',
      status: 'STARTED',
      processed: 0,
      success: 0,
      total: 1,
    })
    .mockResolvedValue({
      id: '8',
      operation: 'IMPORT',
      status: 'COMPLETED',
      processed: 1,
      success: 1,
      total: 1,
      rows: [],
    });
  await open();
  expect(screen.queryByRole('textbox', { name: 'ID tài khoản' })).toBeNull();
  await inspect();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận nhập' }));
  await screen.findByText('Đang cập nhật tiến độ từ máy chủ…');
  await screen.findByText('Hoàn tất', {}, { timeout: 3000 });
  expect(screen.getByText(/Đã lưu: 1/)).toBeTruthy();
  expect(api.startImport).toHaveBeenCalledTimes(1);
  expect(api.catchUp).not.toHaveBeenCalled();
});
it('shows no-filter message for sorting-only inputs without changing export payload', async () => {
  render(
    <BatchImportExportButton
      resource="ACCOUNT"
      filters={{ keyword: '', status: '', role: '', sortBy: 'id', direction: 'desc' }}
    />,
  );
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.getByRole('radio', { name: /Xuất theo bộ lọc hiện tại/ })).toBeTruthy();
  expect(
    screen.getByText('Chưa áp dụng bộ lọc. Kết quả xuất giống với tất cả dữ liệu được phép'),
  ).toBeTruthy();
  expect(screen.queryByText('id')).toBeNull();
  expect(screen.queryByText('desc')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledWith(
      'ACCOUNT',
      expect.objectContaining({ filters: { sortBy: 'id', direction: 'desc' } }),
    ),
  );
});
it('renders translated filter chips while keeping actual role/status and sort payload', async () => {
  render(
    <BatchImportExportButton
      resource="ACCOUNT"
      filters={{
        status: 'ACTIVE',
        role: 'USER',
        keyword: 'alice',
        sortBy: 'username',
        direction: 'asc',
      }}
    />,
  );
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.getByText('Trạng thái: Đang hoạt động')).toBeTruthy();
  expect(screen.getByText('Vai trò: Người dùng')).toBeTruthy();
  expect(screen.getByText('Tìm kiếm: alice')).toBeTruthy();
  expect(screen.queryByText('asc')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledWith(
      'ACCOUNT',
      expect.objectContaining({
        filters: {
          status: 'ACTIVE',
          role: 'USER',
          keyword: 'alice',
          sortBy: 'username',
          direction: 'asc',
        },
      }),
    ),
  );
});
it('opens a nested detail dialog and Escape preserves history page, scroll and focus', async () => {
  const first = Array.from({ length: 20 }, (_, i) => ({
    id: String(i + 1),
    operation: 'IMPORT',
    status: 'COMPLETED',
    success: 1,
  }));
  const item = {
    id: '21',
    operation: 'EXPORT',
    status: 'COMPLETED',
    createdAt: '2026-12-02T15:00:00.123456',
    success: 7,
    processed: 7,
  };
  api.history.mockImplementation((resource, page) => Promise.resolve(page === 0 ? first : [item]));
  api.job.mockResolvedValue(item);
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Lịch sử xử lý' }));
  await userEvent.click(screen.getByRole('button', { name: 'Sau' }));
  const detail = await screen.findByRole('button', { name: 'Chi tiết tác vụ 21' });
  const body = screen.getByTestId('batch-scroll-body');
  body.scrollTop = 155;
  await userEvent.click(detail);
  const dialog = await screen.findByRole('dialog', { name: 'Chi tiết tác vụ #21' });
  expect(dialog.className).toContain('sm:max-w-[700px]');
  expect(dialog.className).toContain('z-[70]');
  expect(screen.getAllByRole('dialog', { hidden: true })).toHaveLength(2);
  expect(within(dialog).getByText('02/12/2026 15:00:00 (giờ máy chủ)')).toBeTruthy();
  expect(within(dialog).getByRole('button', { name: 'Tải CSV' })).toBeTruthy();
  await userEvent.keyboard('{Escape}');
  await waitFor(() =>
    expect(screen.queryByRole('dialog', { name: 'Chi tiết tác vụ #21' })).toBeNull(),
  );
  expect(screen.getByRole('dialog', { name: 'Nhập / Xuất tài khoản' })).toBeTruthy();
  expect(screen.getByRole('tab', { name: 'Lịch sử xử lý' }).getAttribute('aria-selected')).toBe(
    'true',
  );
  expect(screen.getByText('Trang 2')).toBeTruthy();
  expect(body.scrollTop).toBe(155);
  await waitFor(() => expect(document.activeElement).toBe(detail));
  expect(screen.queryByRole('region', { name: 'Tiến độ tác vụ' })).toBeNull();
  expect(api.startImport).not.toHaveBeenCalled();
  expect(api.startExport).not.toHaveBeenCalled();
});
it('keeps error reports and interrupted messaging in nested details without export download', async () => {
  const item = {
    id: '31',
    operation: 'IMPORT',
    status: 'FAILED',
    success: 2,
    rejected: 1,
    processed: 3,
    total: 5,
    reconciliationRequired: true,
    rows: [{ rowNumber: 4, outcome: 'UNRESOLVED', code: 'ROW_STOPPED_RECONCILE' }],
  };
  api.history.mockResolvedValue([item]);
  api.job.mockResolvedValue(item);
  api.errors.mockResolvedValue(item.rows);
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Lịch sử xử lý' }));
  await userEvent.click(await screen.findByRole('button', { name: 'Chi tiết tác vụ 31' }));
  const dialog = await screen.findByRole('dialog', { name: 'Chi tiết tác vụ #31' });
  expect(within(dialog).getByRole('alert').textContent).toContain('Không restart');
  expect(within(dialog).getByText('Dòng 4')).toBeTruthy();
  expect(within(dialog).queryByRole('button', { name: 'Tải CSV' })).toBeNull();
  await userEvent.click(within(dialog).getByRole('button', { name: 'Tải báo cáo dòng' }));
  await waitFor(() => expect(api.errors).toHaveBeenCalledWith('31'));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Đóng chi tiết' }));
  await screen.findByRole('dialog', { name: 'Nhập / Xuất tài khoản' });
  expect(api.startImport).not.toHaveBeenCalled();
});
it('supports resource-specific filter labels and values without displaying raw identifier or sorting codes', () => {
  const chips = batchFilterChips(
    { venueId: 12, status: 'ACTIVE', sortBy: 'id', direction: 'asc' },
    {
      filterLabels: { venueId: 'Cơ sở', status: 'Trạng thái' },
      filterValues: { venueId: { 12: 'Trung tâm thể thao' }, status: { ACTIVE: 'Đang hoạt động' } },
    },
  );
  expect(chips).toEqual([
    { key: 'venueId', label: 'Cơ sở', value: 'Trung tâm thể thao' },
    { key: 'status', label: 'Trạng thái', value: 'Đang hoạt động' },
  ]);
  expect(batchFilterChips({ courtId: 123 }, {})).toEqual([
    { key: 'courtId', label: 'Điều kiện', value: 'Đã chọn' },
  ]);
});

it('SPORT uses localized fields and export permission independently of import', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    id: 'SPORT',
    importColumns: ['name', 'description', 'defaultMatchDurationMinutes'],
    secretColumns: [],
    exportColumns: [
      'name',
      'description',
      'defaultMatchDurationMinutes',
      'status',
      'iconUrl',
      'createdAt',
      'updatedAt',
    ],
    instructions: ['Chỉ tạo môn mới.'],
    catchUp: {},
    importAllowed: false,
  });
  render(<BatchImportExportButton resource="SPORT" filters={{ keyword: 'pickle' }} />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  expect((await screen.findByRole('button', { name: 'Tải file mẫu' })).disabled).toBe(true);
  expect(screen.getByRole('heading', { name: 'Nhập / Xuất môn thể thao' })).toBeTruthy();
  expect(screen.queryByText('Tự động khởi tạo Rank')).toBeNull();
  expect(screen.queryByText('Bảo mật mật khẩu')).toBeNull();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.getByRole('checkbox', { name: 'Thời lượng trận mặc định (phút)' })).toBeTruthy();
  expect(screen.getByText('Xuất toàn bộ danh mục môn thể thao')).toBeTruthy();
  expect(screen.queryByRole('radio')).toBeNull();
  expect(screen.queryByText('Bộ lọc đang áp dụng')).toBeNull();
  expect(screen.queryByText('Tìm kiếm: pickle')).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledWith(
      'SPORT',
      expect.objectContaining({
        filters: {},
        columns: expect.arrayContaining(['name', 'createdAt']),
      }),
    ),
  );
  expect(api.startImport).not.toHaveBeenCalled();
  expect(api.preview).not.toHaveBeenCalled();
});

it('SPORT retains export column selection while always exporting all data', async () => {
  api.configuration.mockResolvedValue({
    ...config,
    id: 'SPORT',
    importColumns: ['name', 'description', 'defaultMatchDurationMinutes'],
    secretColumns: [],
    exportColumns: ['name', 'status'],
    catchUp: {},
  });
  render(<BatchImportExportButton resource="SPORT" filters={{ keyword: 'must-not-be-sent' }} />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  await userEvent.click(screen.getByRole('button', { name: 'Bỏ chọn tất cả' }));
  expect(screen.getByRole('button', { name: 'Bắt đầu xuất' }).disabled).toBe(true);
  await userEvent.click(screen.getByRole('checkbox', { name: 'Tên môn thể thao' }));
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  await waitFor(() =>
    expect(api.startExport).toHaveBeenCalledExactlyOnceWith(
      'SPORT',
      expect.objectContaining({ filters: {}, columns: ['name'] }),
    ),
  );
  expect(api.startImport).not.toHaveBeenCalled();
});

it('SPORT imports its exact columns and refreshes only after the committed result', async () => {
  const done = vi.fn();
  api.configuration.mockResolvedValue({
    ...config,
    id: 'SPORT',
    importColumns: ['name', 'description', 'defaultMatchDurationMinutes'],
    secretColumns: [],
    exportColumns: ['name'],
    catchUp: {},
    instructions: ['Chỉ tạo môn thể thao mới.'],
    exportAllowed: false,
  });
  api.preview.mockResolvedValue({
    token: 'sport-token',
    digest: 'sport-digest',
    total: 1,
    valid: 1,
    invalid: 0,
    rows: [
      {
        row: 2,
        values: { name: 'Demo Sport', description: 'Demo', defaultMatchDurationMinutes: '15' },
        errors: [],
      },
    ],
  });
  api.job.mockResolvedValue({
    id: '8',
    resource: 'SPORT',
    operation: 'IMPORT',
    status: 'COMPLETED',
    success: 1,
    processed: 1,
    total: 1,
    rows: [],
    errors: [],
  });
  render(<BatchImportExportButton resource="SPORT" onImportComplete={done} />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await userEvent.upload(
    screen.getByLabelText('Chọn file CSV'),
    new File(['name,description,defaultMatchDurationMinutes\nDemo Sport,Demo,15'], 'sports.csv', {
      type: 'text/csv',
    }),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Kiểm tra dữ liệu' }));
  await screen.findByRole('columnheader', { name: 'Tên môn thể thao' });
  expect(
    screen.getByRole('columnheader', { name: 'Thời lượng trận mặc định (phút)' }),
  ).toBeTruthy();
  expect(api.preview).toHaveBeenCalledWith('SPORT', expect.any(File));
  expect(done).not.toHaveBeenCalled();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận nhập' }));
  await waitFor(() =>
    expect(done).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({ resource: 'SPORT', success: 1 }),
    ),
  );
  expect(api.startImport).toHaveBeenCalledExactlyOnceWith(
    'SPORT',
    expect.objectContaining({ previewToken: 'sport-token', digest: 'sport-digest' }),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Đóng chi tiết' }));
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  expect(screen.getByRole('button', { name: 'Bắt đầu xuất' }).disabled).toBe(true);
  expect(api.startExport).not.toHaveBeenCalled();
});

it('notifies optional completion callback only after confirmed committed import, once per job', async () => {
  const done = vi.fn();
  render(<BatchImportExportButton resource="ACCOUNT" onImportComplete={done} />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await inspect();
  expect(done).not.toHaveBeenCalled();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận nhập' }));
  await waitFor(() =>
    expect(done).toHaveBeenCalledExactlyOnceWith(
      expect.objectContaining({ id: '8', operation: 'IMPORT', status: 'COMPLETED', success: 1 }),
    ),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Đóng chi tiết' }));
  await userEvent.click(screen.getByRole('tab', { name: 'Lịch sử xử lý' }));
  expect(done).toHaveBeenCalledTimes(1);
});

it('does not notify completion for failed import or export jobs', async () => {
  const done = vi.fn();
  api.job.mockResolvedValue({
    id: '8',
    operation: 'IMPORT',
    status: 'FAILED',
    success: 0,
    rows: [],
    errors: [],
  });
  render(<BatchImportExportButton resource="ACCOUNT" onImportComplete={done} />);
  await userEvent.click(screen.getByRole('button', { name: 'Nhập / Xuất' }));
  await screen.findByRole('button', { name: 'Tải file mẫu' });
  await inspect();
  await userEvent.click(screen.getByRole('checkbox', { name: /Xác nhận chỉ nhập/ }));
  await userEvent.click(screen.getByRole('button', { name: 'Xác nhận nhập' }));
  await screen.findByText('Thất bại');
  expect(done).not.toHaveBeenCalled();
});

it('does not label completed export as uncertain when history cannot load', async () => {
  api.history.mockRejectedValue(new Error('timeout'));
  api.job.mockResolvedValue({
    id: '9',
    operation: 'EXPORT',
    status: 'COMPLETED',
    processed: 4,
    success: 4,
    rows: [],
    errors: [],
  });
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  const dialog = await screen.findByRole('dialog', { name: 'Chi tiết tác vụ #9' });
  expect(within(dialog).getByText('Hoàn tất')).toBeTruthy();
  expect(within(dialog).queryByRole('alert')).toBeNull();
  expect(screen.queryByText(/Kết quả lệnh chưa rõ/)).toBeNull();
  expect(api.startExport).toHaveBeenCalledTimes(1);
});
it('retries only the CSV download after failure and clears its error on success', async () => {
  api.job.mockResolvedValue({
    id: '9',
    operation: 'EXPORT',
    status: 'COMPLETED',
    processed: 4,
    success: 4,
    rows: [],
    errors: [],
  });
  api.download
    .mockRejectedValueOnce(new Error('timeout'))
    .mockResolvedValue(new Blob(['name\nSân A'], { type: 'text/csv' }));
  await open();
  await userEvent.click(screen.getByRole('tab', { name: 'Xuất dữ liệu' }));
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu xuất' }));
  const dialog = await screen.findByRole('dialog', { name: 'Chi tiết tác vụ #9' });
  await userEvent.click(within(dialog).getByRole('button', { name: 'Tải CSV' }));
  await within(dialog).findByRole('alert');
  expect(within(dialog).getByText('Hoàn tất')).toBeTruthy();
  expect(api.startExport).toHaveBeenCalledTimes(1);
  await userEvent.click(within(dialog).getByRole('button', { name: 'Tải CSV' }));
  await waitFor(() => expect(within(dialog).queryByRole('alert')).toBeNull());
  expect(api.download).toHaveBeenCalledTimes(2);
  expect(api.startExport).toHaveBeenCalledTimes(1);
  expect(sessionStorage.length).toBe(0);
});
