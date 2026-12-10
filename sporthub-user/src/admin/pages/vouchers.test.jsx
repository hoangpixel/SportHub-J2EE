import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import VouchersPage from './vouchers';
import { voucherAdminApi as api, findVoucher } from '@/services/adminVoucherService';
vi.mock('@/services/adminVoucherService', async (importOriginal) => {
  const actual = await importOriginal();
  return {
    ...actual,
    voucherAdminApi: {
      profile: vi.fn(),
      list: vi.fn(),
      detail: vi.fn(),
      update: vi.fn(),
      create: vi.fn(),
      status: vi.fn(),
      usages: vi.fn(),
    },
    findVoucher: vi.fn(),
  };
});
let voucher, denied;
const page = (content, number = 0, total = content.length) => ({
  content,
  number,
  totalElements: total,
  totalPages: Math.ceil(total / 10),
  last: (number + 1) * 10 >= total,
});
beforeEach(() => {
  vi.resetAllMocks();
  localStorage.setItem('accessToken', 'voucher-session');
  denied = false;
  voucher = {
    id: 7,
    code: 'EDIT_ME',
    name: 'Original voucher',
    description: 'Original terms',
    discountType: 'FIXED',
    discountValue: 10000,
    minOrderAmount: 0,
    maxDiscountAmount: null,
    startAt: '2030-01-01T10:00:00',
    endAt: '2030-02-01T10:00:00',
    usageLimit: 5,
    perUserLimit: 2,
    status: 'ACTIVE',
    revision: 'a'.repeat(64),
  };
  api.profile.mockImplementation(async () => ({
    permissions: denied ? ['VIEW_VOUCHERS'] : ['MANAGE_VOUCHERS'],
  }));
  api.list.mockImplementation(async (number, token, size, filters) =>
    page([{ ...voucher }], number),
  );
  api.detail.mockImplementation(async () => ({ ...voucher }));
  api.update.mockImplementation(async (id, body) => {
    voucher = { ...voucher, ...body, revision: 'b'.repeat(64) };
    return { ...voucher };
  });
  findVoucher.mockImplementation(async () => ({ ...voucher }));
});
const mount = () =>
  render(
    <MemoryRouter>
      <VouchersPage />
    </MemoryRouter>,
  );
async function edit() {
  fireEvent.click(await screen.findByRole('button', { name: 'Sửa EDIT_ME' }));
  return screen.findByLabelText('Tên voucher');
}
async function confirm() {
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra và lưu sửa' }));
  const dialog = await screen.findByRole('dialog', { name: 'Xác nhận voucher' });
  fireEvent.click(within(dialog).getByRole('button', { name: 'Xác nhận lưu voucher' }));
}
it('searches on the server across pages and resets page when filters are applied', async () => {
  api.list.mockImplementation(async (number, token, size, filters) =>
    page([{ ...voucher }], number, filters.keyword ? 1 : 12),
  );
  mount();
  await screen.findByText('Original voucher · Original terms');
  fireEvent.click(screen.getByRole('button', { name: 'Trang sau' }));
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith(1, 'voucher-session', 10, {
      keyword: '',
      status: undefined,
    }),
  );
  fireEvent.change(screen.getByLabelText('Tìm voucher'), { target: { value: ' OTHER ' } });
  await chooseDropdownOption(screen.getByLabelText('Lọc trạng thái voucher'), 'INACTIVE');
  fireEvent.click(screen.getByRole('button', { name: 'Tìm kiếm' }));
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith(0, 'voucher-session', 10, {
      keyword: 'OTHER',
      status: 'INACTIVE',
    }),
  );

  await screen.findByText('Original voucher · Original terms');
});
it('loads current terms, keeps code immutable and saves changes with the current revision', async () => {
  mount();
  const name = await edit();
  expect(api.detail).toHaveBeenCalledWith(7, 'voucher-session');
  expect(screen.getByLabelText('Mã voucher').readOnly).toBe(true);
  fireEvent.change(name, { target: { value: 'Edited voucher' } });
  fireEvent.change(screen.getByLabelText('Giá trị giảm'), { target: { value: '20000' } });
  await confirm();
  await waitFor(() => expect(api.update).toHaveBeenCalledTimes(1));
  expect(api.update.mock.calls[0][1]).toMatchObject({
    name: 'Edited voucher',
    discountValue: '20000',
    expectedRevision: 'a'.repeat(64),
    code: 'EDIT_ME',
  });
  await screen.findByText('Edited voucher · Original terms');
  await waitFor(() => expect(screen.queryByLabelText('Tên voucher')).toBeNull());
  expect(screen.getByRole('status').textContent).toContain('Đã xác minh dữ liệu được lưu');
});
it('does not retry stale edits and reloads a new revision before a later edit', async () => {
  api.update.mockImplementation(async () => {
    voucher = { ...voucher, name: 'Other administrator', revision: 'c'.repeat(64) };
    throw { response: { status: 409 } };
  });
  mount();
  const name = await edit();
  fireEvent.change(name, { target: { value: 'My stale edit' } });
  await confirm();
  await screen.findByText(/Mã đã tồn tại hoặc dữ liệu có xung đột/);
  expect(api.update).toHaveBeenCalledTimes(1);
  expect(screen.getByLabelText('Tên voucher').value).toBe('My stale edit');
  fireEvent.click(screen.getByRole('button', { name: 'Đóng form' }));
  fireEvent.click(screen.getByRole('button', { name: 'Sửa EDIT_ME' }));
  await waitFor(() =>
    expect(screen.getByLabelText('Tên voucher').value).toBe('Other administrator'),
  );
});
it('keeps the create draft after validation and confirmation cancellation', async () => {
  api.create.mockImplementation(async (body) => {
    voucher = { ...voucher, ...body };
    return voucher;
  });
  mount();
  await screen.findByText('Original voucher · Original terms');
  fireEvent.click(screen.getByRole('button', { name: 'Tạo voucher' }));
  const form = screen.getByRole('dialog', { name: 'Tạo mã giảm giá' });
  const field = (label, value) =>
    fireEvent.change(within(form).getByLabelText(label), { target: { value } });
  const check = within(form).getByRole('button', { name: 'Kiểm tra và tạo' });
  field('Mã voucher', 'X');
  field('Giá trị giảm', '10000');
  field('Bắt đầu', '2030-01-01T10:00');
  field('Kết thúc', '2030-02-01T10:00');
  field('Tên voucher', 'Draft voucher');
  fireEvent.click(check);
  expect(within(form).getByRole('alert').textContent).toContain('Mã gồm 3–50');
  expect(api.create).not.toHaveBeenCalled();
  field('Mã voucher', 'qa_modal');
  fireEvent.click(check);
  const confirmation = screen.getByRole('dialog', { name: 'Xác nhận voucher' });
  fireEvent.click(within(confirmation).getByRole('button', { name: 'Hủy' }));
  expect(within(form).getByLabelText('Tên voucher').value).toBe('Draft voucher');
  expect(api.create).not.toHaveBeenCalled();
  fireEvent.click(check);
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận lưu voucher' }));
  await screen.findByText('Draft voucher');
  expect(api.create).toHaveBeenCalledExactlyOnceWith(
    expect.objectContaining({ code: 'QA_MODAL', startAt: '2030-01-01T10:00' }),
    'voucher-session',
  );
  expect(screen.queryByRole('dialog')).toBeNull();
});
it('reconciles a lost update response by reading without sending another mutation', async () => {
  api.update.mockImplementation(async (id, body) => {
    voucher = { ...voucher, ...body, revision: 'b'.repeat(64) };
    api.detail.mockRejectedValueOnce(new Error('read offline'));
    throw { isAxiosError: true, code: 'ECONNABORTED' };
  });
  mount();
  const name = await edit();
  fireEvent.change(name, { target: { value: 'Stored despite timeout' } });
  await confirm();
  await screen.findByText(/Chưa rõ kết quả/);
  expect(api.update).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại kết quả' }));
  await waitFor(() => expect(screen.queryByLabelText('Tên voucher')).toBeNull());
  expect(api.update).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('status').textContent).toContain('Đã xác minh dữ liệu được lưu');
});
it('hides management from view-only users and clears the edit form after grant revocation', async () => {
  mount();
  await edit();
  denied = true;
  api.update.mockRejectedValue({ response: { status: 403 } });
  await confirm();
  await screen.findByText(/Cần quyền MANAGE_VOUCHERS/);
  expect(screen.queryByLabelText('Tên voucher')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Sửa EDIT_ME' })).toBeNull();
});
it('view-only users never request the management inventory', async () => {
  denied = true;
  mount();
  await screen.findByText(/Cần quyền MANAGE_VOUCHERS/);
  expect(api.list).not.toHaveBeenCalled();
});
