import { chooseDropdownOption, openDropdown } from '@/test/choose-dropdown-option';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { it, expect, vi, beforeEach } from 'vitest';
import api from '@/config/axiosClient';
import {
  InvoiceDetails,
  PayrollState,
  ReceivingAccount,
  PayrollDetails,
} from './contract-payment-details';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn(), put: vi.fn(), post: vi.fn() } }));
beforeEach(() => vi.clearAllMocks());
it('shows partial payroll and overdue independently', () => {
  render(<PayrollState period={{ payment_status: 'PARTIAL', overdue: true }} />);
  expect(screen.getByText('Trả một phần')).toBeTruthy();
  expect(screen.getByText('Quá hạn')).toBeTruthy();
});
it('opens real invoice and QR without confirming payment', async () => {
  api.get.mockResolvedValue({
    data: {
      id: 7,
      status: 'UNPAID',
      currency: 'VND',
      amount_due: 100000,
      transfer_reference: 'SHPHI7',
      period_start_at: '2026-12-01T00:00:00',
      period_end_at: '2027-01-01T00:00:00',
      due_at: '2026-12-10T00:00:00',
    },
  });
  api.post.mockResolvedValue({
    data: {
      bankBin: '970436',
      accountNumber: '123456',
      accountHolder: 'SPORT HUB',
      amount: 100000,
      transferContent: 'SHPHI7',
      qrUrl: 'https://img.vietqr.io/image/test.png',
    },
  });
  const u = userEvent.setup();
  render(<InvoiceDetails id={7} owner />);
  await u.click(screen.getByRole('button', { name: 'Chi tiết hóa đơn' }));
  await u.click(await screen.findByRole('button', { name: 'Xem hướng dẫn chuyển khoản / VietQR' }));
  expect(await screen.findByAltText('VietQR thanh toán phí nền tảng')).toBeTruthy();
  expect(api.get).toHaveBeenCalledWith('/contracts/platform-invoices/7', expect.any(Object));
  expect(api.post).toHaveBeenCalledTimes(1);
  expect(api.post).toHaveBeenCalledWith('/owner/platform-invoices/7/vietqr');
  expect(screen.getByText('Chưa thanh toán')).toBeTruthy();
});
it('keeps bank form values when API rejects a save', async () => {
  api.get.mockResolvedValue({ data: {} });
  api.put.mockRejectedValue({ response: { data: { message: 'Không lưu được tài khoản nhận' } } });
  const u = userEvent.setup();
  render(<ReceivingAccount />);
  await u.click(screen.getByRole('button', { name: 'Cấu hình tài khoản nhận' }));
  await chooseDropdownOption(screen.getByLabelText('Ngân hàng'), '970436');
  await u.type(screen.getByLabelText('Số tài khoản'), '123456');
  await u.type(screen.getByLabelText('Tên chủ tài khoản'), 'SPORT HUB');
  await u.click(screen.getByRole('button', { name: 'Lưu tài khoản' }));
  await waitFor(() => expect(api.put).toHaveBeenCalledTimes(1));
  expect((await screen.findAllByText('Không lưu được tài khoản nhận')).length).toBeGreaterThan(0);
  expect(screen.getByLabelText('Số tài khoản').value).toBe('123456');
});

const payroll = {
  id: 9,
  currency: 'VND',
  net_amount: 100000,
  paid_amount: 40000,
  remaining_amount: 60000,
  confirmed_received_amount: 0,
  pending_receipt_amount: 40000,
  disputed_receipt_amount: 0,
  payment_status: 'PARTIAL',
  overdue: false,
  can_acknowledge: true,
  payments: [
    {
      id: 31,
      amount: 40000,
      external_ref: 'SAL31',
      verified_by_username: 'owner',
      receipt_status: 'PENDING',
      receipt_events: [],
    },
  ],
};
it('staff confirms a particular payment then reloads backend totals', async () => {
  api.get
    .mockResolvedValueOnce({ data: payroll })
    .mockResolvedValueOnce({
      data: {
        ...payroll,
        confirmed_received_amount: 40000,
        pending_receipt_amount: 0,
        payments: [{ ...payroll.payments[0], receipt_status: 'CONFIRMED' }],
      },
    });
  api.post.mockResolvedValue({});
  const u = userEvent.setup();
  render(<PayrollDetails id={9} />);
  await u.click(screen.getByRole('button', { name: 'Lịch sử trả lương' }));
  await u.click(await screen.findByRole('button', { name: 'Xác nhận đã nhận' }));
  await u.click(screen.getByRole('button', { name: 'Xác nhận đã nhận đủ tiền' }));
  expect(await screen.findByText('Staff đã nhận')).toBeTruthy();
  expect(api.post).toHaveBeenCalledWith('/staff/salary-payments/31/receipt', {
    status: 'CONFIRMED',
    note: '',
  });
  expect(api.get).toHaveBeenCalledTimes(2);
  expect(screen.queryByRole('button', { name: 'Xác nhận đã nhận' })).toBeNull();
});
it('owner sees receipt state without staff-only controls', async () => {
  api.get.mockResolvedValue({ data: { ...payroll, can_acknowledge: false } });
  const u = userEvent.setup();
  render(<PayrollDetails id={9} />);
  await u.click(screen.getByRole('button', { name: 'Lịch sử trả lương' }));
  expect(await screen.findByText('Chờ Staff xác nhận')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Xác nhận đã nhận' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Chưa nhận / Sai số tiền' })).toBeNull();
});
it('staff can report an issue and keeps the reason when submission fails', async () => {
  api.get.mockResolvedValue({ data: payroll });
  api.post.mockRejectedValue({ response: { data: { message: 'Chưa gửi được phản hồi' } } });
  const u = userEvent.setup();
  render(<PayrollDetails id={9} />);
  await u.click(screen.getByRole('button', { name: 'Lịch sử trả lương' }));
  await u.click(await screen.findByRole('button', { name: 'Chưa nhận / Sai số tiền' }));
  await u.type(screen.getByLabelText('Mô tả vấn đề'), 'Chưa nhận tiền');
  await u.click(screen.getByRole('button', { name: 'Gửi phản hồi cho chủ sân' }));
  await waitFor(() =>
    expect(api.post).toHaveBeenCalledWith('/staff/salary-payments/31/receipt', {
      status: 'DISPUTED',
      note: 'Chưa nhận tiền',
    }),
  );
  expect((await screen.findAllByText('Chưa gửi được phản hồi')).length).toBeGreaterThan(0);
  expect(screen.getByLabelText('Mô tả vấn đề').value).toBe('Chưa nhận tiền');
});

it('canceling the SweetAlert confirmation sends no receipt', async () => {
  api.get.mockResolvedValue({ data: payroll });
  const u = userEvent.setup();
  render(<PayrollDetails id={9} />);
  await u.click(screen.getByRole('button', { name: 'Lịch sử trả lương' }));
  await u.click(await screen.findByRole('button', { name: 'Xác nhận đã nhận' }));
  expect(await screen.findByText('Xác nhận đã nhận lương?')).toBeTruthy();
  expect(screen.queryByRole('form')).toBeNull();
  await u.click(screen.getByRole('button', { name: 'Hủy', exact: true }));
  expect(api.post).not.toHaveBeenCalled();
});
it('failed SweetAlert confirmation stays open and allows retry', async () => {
  api.get
    .mockResolvedValueOnce({ data: payroll })
    .mockResolvedValueOnce({
      data: { ...payroll, payments: [{ ...payroll.payments[0], receipt_status: 'CONFIRMED' }] },
    });
  api.post
    .mockRejectedValueOnce({ response: { data: { message: 'Chưa ghi nhận được xác nhận' } } })
    .mockResolvedValueOnce({});
  const u = userEvent.setup();
  render(<PayrollDetails id={9} />);
  await u.click(screen.getByRole('button', { name: 'Lịch sử trả lương' }));
  await u.click(await screen.findByRole('button', { name: 'Xác nhận đã nhận' }));

  const confirm = screen.getByRole('button', { name: 'Xác nhận đã nhận đủ tiền' });
  Object.defineProperty(confirm, 'offsetWidth', { configurable: true, get: () => 1 });
  await u.click(confirm);
  expect(await screen.findByText('Chưa ghi nhận được xác nhận')).toBeTruthy();
  await u.click(await screen.findByRole('button', { name: 'Xác nhận đã nhận đủ tiền' }));
  expect(await screen.findByText('Staff đã nhận')).toBeTruthy();
  expect(api.post).toHaveBeenCalledTimes(2);
});

it('searches banks without accents and automatically saves the selected bank BIN', async () => {
  api.get.mockResolvedValue({ data: {} });
  api.put.mockResolvedValue({});
  const u = userEvent.setup();
  render(<ReceivingAccount />);
  await u.click(screen.getByRole('button', { name: 'Cấu hình tài khoản nhận' }));
  expect(screen.queryByLabelText('Tìm ngân hàng')).toBeNull();
  const bank = screen.getByLabelText('Ngân hàng');
  await openDropdown(bank);
  const search = screen.getByLabelText('Tìm ngân hàng');
  await u.type(search, 'ngoai thuong');
  expect(await screen.findByRole('option', { name: /^Vietcombank/ })).toBeTruthy();
  expect(screen.queryByRole('option', { name: /Agribank/ })).toBeNull();
  await u.clear(search);
  await u.type(search, '970436');
  expect(await screen.findByRole('option', { name: /^Vietcombank/ })).toBeTruthy();
  expect(screen.queryByRole('option', { name: /Agribank/ })).toBeNull();
  await chooseDropdownOption(bank, '970436');
  expect(screen.getByLabelText('Mã BIN ngân hàng').value).toBe('970436');
  expect(screen.getByLabelText('Mã BIN ngân hàng').readOnly).toBe(true);
  await waitFor(() => expect(bank.getAttribute('aria-expanded')).toBe('false'));
  fireEvent.change(screen.getByLabelText('Số tài khoản'), { target: { value: '123456' } });
  fireEvent.change(screen.getByLabelText('Tên chủ tài khoản'), { target: { value: 'SPORT HUB' } });
  fireEvent.click(screen.getByRole('button', { name: 'Lưu tài khoản' }));
  await waitFor(() =>
    expect(api.put).toHaveBeenCalledWith('/contracts/receiving-account', {
      bankBin: '970436',
      accountNumber: '123456',
      accountHolder: 'SPORT HUB',
    }),
  );
});
it('preselects saved bank and retains legacy BINs outside the catalog', async () => {
  api.get.mockResolvedValue({
    data: { bank_bin: '999999', account_number: '012345', account_holder: 'STAFF' },
  });
  const u = userEvent.setup();
  render(<ReceivingAccount />);
  await screen.findByText(/STAFF.*999999/);
  await u.click(screen.getByRole('button', { name: 'Cấu hình tài khoản nhận' }));
  expect(screen.getByLabelText('Ngân hàng').dataset.value).toBe('999999');
  expect(screen.getByLabelText('Số tài khoản').value).toBe('012345');
  await chooseDropdownOption(screen.getByLabelText('Ngân hàng'), '970422');
  expect(screen.getByLabelText('Mã BIN ngân hàng').value).toBe('970422');
  expect(screen.getByLabelText('Số tài khoản').value).toBe('012345');
});

it('shows a retry message instead of a broken QR image when the image provider fails', async () => {
  api.get.mockResolvedValue({
    data: {
      id: 7,
      status: 'UNPAID',
      currency: 'VND',
      amount_due: 100000,
      transfer_reference: 'SHPHI7',
    },
  });
  api.post.mockResolvedValue({
    data: {
      bankBin: '970436',
      accountNumber: '123456',
      accountHolder: 'SPORT HUB',
      amount: 100000,
      transferContent: 'SHPHI7',
      qrUrl: 'https://img.vietqr.io/image/test.png',
    },
  });
  const user = userEvent.setup();
  render(<InvoiceDetails id={7} owner />);
  await user.click(screen.getByRole('button', { name: 'Chi tiết hóa đơn' }));
  await user.click(
    await screen.findByRole('button', { name: 'Xem hướng dẫn chuyển khoản / VietQR' }),
  );
  fireEvent.error(await screen.findByAltText('VietQR thanh toán phí nền tảng'));
  expect(screen.queryByAltText('VietQR thanh toán phí nền tảng')).toBeNull();
  expect(screen.getByRole('button', { name: 'Tải lại mã QR' })).toBeTruthy();
  expect(api.post).toHaveBeenCalledTimes(1);
});

it('names invoices by the real plan and owner instead of database IDs', async () => {
  api.get.mockResolvedValue({
    data: {
      id: 3,
      status: 'UNPAID',
      plan_name: 'Gói Arena',
      owner_username: 'owner01',
      currency: 'VND',
      amount_due: 2000,
      transfer_reference: 'SHPHI3',
      period_start_at: '2027-01-03T05:50:00',
      period_end_at: '2027-02-03T05:50:00',
    },
  });
  const user = userEvent.setup();
  render(<InvoiceDetails id={3} owner />);
  await user.click(screen.getByRole('button', { name: 'Chi tiết hóa đơn' }));
  expect(
    await screen.findByRole('heading', { name: 'Hóa đơn phí nền tảng · Gói Arena' }),
  ).toBeTruthy();
  expect(screen.getByText(/Chủ sân: owner01/)).toBeTruthy();
  expect(screen.queryByRole('heading', { name: /#3/ })).toBeNull();
  expect(screen.getByText('SHPHI3')).toBeTruthy();
});
