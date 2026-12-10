import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { it, expect, vi, beforeEach, afterEach } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Users from './users';
import { hasPermission } from '@/services/authz';
import { createAdminUser, getAdminUsers, updateAdminUser, updateAdminUserStatus } from '@/services/adminUserService';
import { showErrorAlert } from '@/services/toast';
vi.mock('@/services/authz', () => ({ hasPermission: vi.fn(() => true) }));
vi.mock('@/services/toast', () => ({ showErrorAlert: vi.fn(), showToast: vi.fn() }));
vi.mock('@/services/accessControlService', () => ({ getRoles: async () => ({ data: [] }) }));
vi.mock('@/services/adminUserService', () => ({
  getAdminUsers: vi.fn(),
  createAdminUser: vi.fn(),
  deactivateAdminUser: vi.fn(),
  updateAdminUser: vi.fn(),
  updateAdminUserAvatar: vi.fn(),
  updateAdminUserRoles: vi.fn(),
  updateAdminUserStatus: vi.fn(),
}));
vi.mock('@/components/batch/BatchImportExportButton', () => ({
  default: ({ resource, filters }) => (
    <div data-testid="batch-adapter">
      {resource}
      <pre>{JSON.stringify(filters)}</pre>
    </div>
  ),
}));
beforeEach(() => {
  vi.clearAllMocks();
  vi.mocked(hasPermission).mockImplementation(() => true);
  vi.mocked(getAdminUsers).mockReset().mockResolvedValue({
    data: { content: [], totalPages: 0, totalElements: 0 },
  });
});
afterEach(() => vi.unstubAllEnvs());
it('keeps create action and wires actual account filters to shared resource button', async () => {
  render(
    <MemoryRouter>
      <Users />
    </MemoryRouter>,
  );
  await screen.findByRole('button', { name: 'Thêm người dùng' });
  expect(screen.getByTestId('batch-adapter').textContent).toContain('ACCOUNT');
  await chooseDropdownOption(screen.getByRole('combobox', { name: 'Lọc trạng thái người dùng' }), 'ACTIVE');
  await waitFor(() =>
    expect(screen.getByTestId('batch-adapter').textContent).toContain('"status":"ACTIVE"'),
  );
});
it('does not expose Batch without account view permission', async () => {
  vi.mocked(hasPermission).mockImplementation(() => false);
  render(
    <MemoryRouter>
      <Users />
    </MemoryRouter>,
  );
  await screen.findByText('Danh sách tài khoản');
  expect(screen.queryByTestId('batch-adapter')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Thêm người dùng' })).toBeNull();
});

it('previews an avatar from the list without exposing contact data or fetching another record', async () => {
  vi.mocked(getAdminUsers).mockResolvedValue({
    data: {
      content: [{
        id: 7,
        username: 'sample',
        fullName: 'Người dùng mẫu',
        email: 'private@example.invalid',
        phone: '0912345678',
        roles: ['USER'],
        status: 'ACTIVE',
      }],
      totalPages: 1,
      totalElements: 1,
    },
  });
  const user = userEvent.setup();
  render(
    <MemoryRouter>
      <Users />
    </MemoryRouter>,
  );
  const trigger = await screen.findByRole('button', { name: 'Xem ảnh Người dùng mẫu' });
  const table = trigger.closest('[data-slot="table-container"]');
  await user.hover(trigger);
  const popup = await screen.findByRole('dialog', { name: 'Người dùng mẫu' });
  expect(table.contains(popup)).toBe(false);
  expect(within(popup).getByText('@sample')).toBeTruthy();
  expect(within(popup).getByRole('img', { name: 'Ảnh đại diện của Người dùng mẫu' })).toBeTruthy();
  expect(popup.textContent).not.toMatch(/private@example\.invalid|0912345678/);
  expect(getAdminUsers).toHaveBeenCalledTimes(1);
});

it.each([false, true])('blocks reserved production identities in the Admin form (edit: %s)', async (editing) => {
  vi.stubEnv('VITE_VERCEL_ENV', 'production');
  vi.mocked(getAdminUsers).mockResolvedValue({
    data: {
      content: [{ id: 7, username: 'existing21', email: 'other@example.com', status: 'ACTIVE' }],
      totalPages: 1,
      totalElements: 1,
    },
  });
  render(
    <MemoryRouter>
      <Users />
    </MemoryRouter>,
  );
  await userEvent.click(await screen.findByRole('button', {
    name: editing ? 'Sửa' : 'Thêm người dùng',
  }));
  const dialog = await screen.findByRole('dialog');
  const username = within(dialog).getByLabelText(/Tên đăng nhập/);
  const email = within(dialog).getByLabelText(/Email/);
  if (!editing) {
    fireEvent.change(within(dialog).getByLabelText(/Mật khẩu/), {
      target: { value: 'Synthetic-password' },
    });
  }
  fireEvent.change(username, { target: { value: '  USER20 ' } });
  fireEvent.change(email, { target: { value: 'user01@example.com' } });
  expect(within(dialog).getAllByRole('alert')).toHaveLength(2);
  fireEvent.submit(username.closest('form'));
  expect(createAdminUser).not.toHaveBeenCalled();
  expect(updateAdminUser).not.toHaveBeenCalled();
  fireEvent.change(username, { target: { value: 'user00' } });
  fireEvent.change(email, { target: { value: 'user00@example.com' } });
  expect(within(dialog).queryByRole('alert')).toBeNull();
});

it.each([
  ['production', ' USER10 ', 'other@example.com', /Tên đăng nhập này được dành riêng/],
  ['production', 'regular21', 'OWNER01@EXAMPLE.COM', /Email này được dành riêng/],
  ['production', 'user21', 'user21@example.com', null],
  ['development', 'user01', 'user01@example.com', null],
])('checks identity before reactivation in %s for %s', async (environment, username, email, error) => {
  vi.stubEnv('VITE_VERCEL_ENV', environment);
  vi.mocked(getAdminUsers).mockResolvedValue({
    data: {
      content: [{ id: 7, username, email, status: 'INACTIVE' }],
      totalPages: 1,
      totalElements: 1,
    },
  });
  render(
    <MemoryRouter>
      <Users />
    </MemoryRouter>,
  );
  await userEvent.click(await screen.findByRole('button', { name: 'Kích hoạt' }));

  if (error) {
    expect(showErrorAlert).toHaveBeenCalledWith('Không thể kích hoạt tài khoản', expect.stringMatching(error));
    expect(updateAdminUserStatus).not.toHaveBeenCalled();
  } else {
    expect(updateAdminUserStatus).toHaveBeenCalledExactlyOnceWith(7, 'ACTIVE');
    expect(showErrorAlert).not.toHaveBeenCalled();
  }
});
