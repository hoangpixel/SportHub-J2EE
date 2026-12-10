import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Users from './users';
import { hasPermission } from '@/services/authz';
import { getAdminUsers } from '@/services/adminUserService';
vi.mock('@/services/authz', () => ({ hasPermission: vi.fn(() => true) }));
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
  vi.mocked(hasPermission).mockImplementation(() => true);
  vi.mocked(getAdminUsers).mockReset().mockResolvedValue({
    data: { content: [], totalPages: 0, totalElements: 0 },
  });
});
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
