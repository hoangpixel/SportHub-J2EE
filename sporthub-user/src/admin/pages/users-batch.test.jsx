import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { it, expect, vi, beforeEach } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import Users from './users';
import { hasPermission } from '@/services/authz';
vi.mock('@/services/authz', () => ({ hasPermission: vi.fn(() => true) }));
vi.mock('@/services/accessControlService', () => ({ getRoles: async () => ({ data: [] }) }));
vi.mock('@/services/adminUserService', () => ({
  getAdminUsers: async () => ({ data: { content: [], totalPages: 0, totalElements: 0 } }),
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
beforeEach(() => vi.mocked(hasPermission).mockImplementation(() => true));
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
