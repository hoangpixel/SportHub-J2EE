import { render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, expect, it, vi } from 'vitest';
import api from '@/config/axiosClient';
import { getAuthClaims } from '@/services/authz';
import ContractsPage from './contracts';

vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), post: vi.fn() } }));
vi.mock('@/services/authz', () => ({ getAuthClaims: vi.fn() }));
vi.mock('@/components/shared/owner-operations', () => ({ useOwnerOperations: () => ({ allowed: true }) }));

const active = {
  id: 1,
  plan_name: 'Gói tiêu chuẩn',
  owner_username: 'owner01',
  status: 'ACTIVE',
  invoice_id: 10,
  invoice_status: 'UNPAID',
};
const billing = [
  active,
  active,
  { ...active, invoice_id: 11, invoice_status: 'PAID' },
  { id: 2, plan_name: 'Gói đang xét duyệt', status: 'PENDING_APPROVAL' },
  { id: 3, plan_name: 'Gói hết hạn', status: 'EXPIRED', stored_status: 'ACTIVE' },
  { id: 4, plan_name: 'Gói quá hạn phí', status: 'PAST_DUE', stored_status: 'ACTIVE' },
];
const employment = {
  id: 5,
  staff_username: 'staff01',
  owner_username: 'owner01',
  agreed_rate: 1000000,
  currency: 'VND',
};

beforeEach(() => {
  api.get.mockReset().mockImplementation(async (url) => ({
    data: {
      '/owner/billing': billing,
      '/admin/platform-contracts': billing,
      '/owner/staff-contracts': [{ ...employment, status: 'ACCEPTED' }],
      '/staff/contracts': [{ ...employment, status: 'OFFERED' }],
    }[url] ?? [],
  }));
  api.post.mockReset().mockResolvedValue({});
});

it('starts Owner on platform billing with distinct effective contracts and unpaid invoices', async () => {
  getAuthClaims.mockReturnValue({ roles: ['ROLE_OWNER'] });
  render(<ContractsPage />);

  expect(screen.getByRole('heading', { name: 'Hợp đồng nền tảng' })).toBeTruthy();
  expect(screen.getAllByRole('tab').map((tab) => tab.textContent.trim())).toEqual([
    'Hợp đồng nền tảng',
    'Hợp đồng nhân viên',
  ]);
  expect(screen.getByRole('button', { name: 'Đăng ký hợp đồng nền tảng' })).toBeTruthy();
  const row = await screen.findByRole('row', { name: /Gói tiêu chuẩn/ });
  for (const label of [
    'Hợp đồng nền tảng còn hiệu lực',
    'Yêu cầu chờ duyệt',
    'Hóa đơn chưa thanh toán',
  ]) {
    expect(screen.getByText(label).nextElementSibling.textContent).toBe('1');
  }

  expect(api.get.mock.calls.map(([url]) => url)).toEqual([
    '/platform-plans', '/owner/billing', '/owner/staff-contracts',
  ]);
  await userEvent.click(within(row).getByRole('button', { name: 'Chi tiết' }));
  expect(screen.getByRole('dialog')).toBeTruthy();
  expect(screen.getAllByText('Phí nền tảng · Gói tiêu chuẩn')).toHaveLength(2);
});

it('keeps Owner employment invitations and activation without a payroll action', async () => {
  getAuthClaims.mockReturnValue({ roles: ['ROLE_OWNER'] });
  render(<ContractsPage />);
  await userEvent.click(screen.getByRole('tab', { name: 'Hợp đồng nhân viên' }));
  expect(screen.getByRole('button', { name: 'Mời nhân viên ký hợp đồng' })).toBeTruthy();
  await userEvent.click(await screen.findByRole('button', { name: 'Kích hoạt' }));
  expect(api.post).toHaveBeenCalledWith('/owner/staff-contracts/5/activate', undefined);
  expect(screen.queryByRole('button', { name: /chốt.*lương|trả lương/i })).toBeNull();
});

it('keeps Staff contract acceptance and loads no billing or payroll', async () => {
  getAuthClaims.mockReturnValue({ roles: ['ROLE_STAFF'] });
  render(<ContractsPage />);
  expect(screen.getByRole('heading', { name: 'Hợp đồng làm việc' })).toBeTruthy();
  const accept = await screen.findByRole('button', { name: 'Chấp nhận hợp đồng' });
  expect(api.get.mock.calls.map(([url]) => url)).toEqual(['/staff/contracts']);
  await userEvent.click(accept);
  expect(api.post).toHaveBeenCalledWith('/staff/contracts/5/accept', undefined);
  expect(screen.queryByText(/phiếu lương|kỳ lương/i)).toBeNull();
});

it('keeps both Admin tabs and the contract approval actions', async () => {
  getAuthClaims.mockReturnValue({ roles: ['ROLE_ADMIN'] });
  render(<ContractsPage />);

  expect(screen.getAllByRole('tab').map((tab) => tab.textContent.trim())).toEqual([
    'Gói nền tảng',
    'Hợp đồng nền tảng',
  ]);
  await userEvent.click(screen.getByRole('tab', { name: 'Hợp đồng nền tảng' }));
  const row = await screen.findByRole('row', { name: /Gói đang xét duyệt/ });
  await userEvent.click(within(row).getByRole('button', { name: 'Chi tiết' }));
  expect(screen.getByRole('button', { name: 'Duyệt hợp đồng' })).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Từ chối' })).toBeTruthy();
});
