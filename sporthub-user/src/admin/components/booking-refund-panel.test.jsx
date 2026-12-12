import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { AdminBookingRefund } from './booking-refund-panel';
import { CustomerRefund } from '@/user/components/booking-refund-form';
import { bookingRefundApi } from '@/services/bookingRefundService';

vi.mock('@/services/bookingRefundService', async (importOriginal) => ({
  ...await importOriginal(),
  bookingRefundApi: {
    adminGet: vi.fn(),
    adminUpdate: vi.fn(),
    confirm: vi.fn(),
    correct: vi.fn(),
    saveBill: vi.fn(),
  },
}));

afterEach(() => {
  cleanup();
  vi.clearAllMocks();
});

const request = {
  bookingId: 81,
  amount: 240000,
  status: 'PENDING',
  requestedAt: '2026-12-07T16:46:00',
  dueAt: '2026-12-10T16:46:00',
  bankName: 'Test Bank',
  accountHolder: 'Test Customer',
  accountNumber: '00012345',
  accountLastFour: '2345',
};

it('lets the assigned admin confirm with the actual transfer details and bill', async () => {
  bookingRefundApi.adminGet.mockResolvedValue(request);
  bookingRefundApi.adminUpdate
    .mockResolvedValueOnce({ ...request, status: 'PROCESSING', handledByMe: true })
    .mockResolvedValueOnce({ ...request, status: 'RECONCILING', handledByMe: true });
  bookingRefundApi.confirm.mockResolvedValue({ ...request, status: 'REFUNDED', hasBill: true });
  const onConfirmed = vi.fn();
  render(<AdminBookingRefund bookingId={81} onConfirmed={onConfirmed} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Nhận xử lý' }));
  const openTransfer = await screen.findByRole('button', { name: 'Bắt đầu chuyển khoản' });
  expect(screen.queryByText('00012345')).toBeNull();
  fireEvent.click(openTransfer);
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận bắt đầu' }));
  expect(await screen.findByText('00012345')).toBeTruthy();
  expect(bookingRefundApi.adminUpdate).toHaveBeenLastCalledWith(81, 'begin-transfer');
  fireEvent.click(screen.getByRole('button', { name: 'Đối soát giao dịch' }));
  const billInput = await screen.findByLabelText(/Chứng từ hoàn tiền/);
  expect(billInput.required).toBe(true);
  fireEvent.change(billInput, {
    target: { files: [new File(['QA'], 'bank-receipt.pdf', { type: 'application/pdf' })] },
  });
  expect(screen.getByText('bank-receipt.pdf')).toBeTruthy();
  expect(screen.queryByLabelText('Thông tin ngân hàng cần sửa')).toBeNull();
  fireEvent.change(screen.getByLabelText('Mã giao dịch ngân hàng'), { target: { value: 'BANK-QA-01' } });
  fireEvent.change(screen.getByLabelText(/Thời điểm chuyển/), { target: { value: '2026-12-07T18:10' } });
  fireEvent.change(screen.getByLabelText(/Số tiền đã chuyển/), { target: { value: '240000' } });
  const transferForm = screen.getByRole('button', { name: 'Xác nhận đã chuyển' }).closest('form');
  fireEvent.submit(transferForm);
  await waitFor(() => expect(onConfirmed).toHaveBeenCalledOnce());
  const [bookingId, form] = bookingRefundApi.confirm.mock.calls[0];
  expect(bookingId).toBe(81);
  expect(form.get('transactionCode')).toBe('BANK-QA-01');
  expect(form.get('transferredAt')).toBe('2026-12-07T18:10');
  expect(form.get('amount')).toBe('240000');
  expect(form.has('bill')).toBe(true);
});

it('shows a completed refund with masked bank details and downloads the customer receipt', async () => {
  bookingRefundApi.saveBill.mockResolvedValue(undefined);
  render(<CustomerRefund refund={{
    ...request, status: 'REFUNDED', hasBill: true, transferredAt: '2026-12-08T08:15:00',
  }} />);
  expect(screen.getByText('Đã hoàn tiền').className).toContain('text-success-ink');
  expect(screen.getByText('08:15 · 08/12/2026')).toBeTruthy();
  expect(screen.getByText('•••• 2345')).toBeTruthy();
  expect(screen.queryByText(request.accountNumber)).toBeNull();
  expect(screen.queryByText(request.accountHolder)).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Tải chứng từ hoàn tiền' }));
  await waitFor(() => expect(bookingRefundApi.saveBill).toHaveBeenCalledExactlyOnceWith(81));
});

it('lets another admin reconcile an existing transfer without starting or releasing it', async () => {
  bookingRefundApi.adminGet.mockResolvedValue({
    ...request, status: 'RECONCILING', handledByMe: false, accountNumber: null, accountHolder: null,
  });
  render(<AdminBookingRefund bookingId={81} />);
  expect(await screen.findByRole('button', { name: 'Đối soát giao dịch' })).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Bắt đầu chuyển khoản' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Trả về hàng chờ' })).toBeNull();
});

it('opens the bank correction separately and asks for confirmation before releasing a request', async () => {
  bookingRefundApi.adminGet.mockResolvedValue({ ...request, status: 'PROCESSING', handledByMe: true });
  bookingRefundApi.adminUpdate.mockResolvedValue({
    ...request, status: 'NEEDS_DETAILS', correctionNote: 'Kiểm tra tên chủ tài khoản',
  });
  render(<AdminBookingRefund bookingId={81} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Trả về hàng chờ' }));
  expect(screen.getByRole('button', { name: 'Xác nhận chưa chuyển tiền' })).toBeTruthy();
  expect(bookingRefundApi.adminUpdate).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Quay lại yêu cầu' }));
  fireEvent.click(screen.getByRole('button', { name: 'Yêu cầu sửa thông tin' }));
  expect(screen.queryByLabelText('Mã giao dịch')).toBeNull();
  fireEvent.change(screen.getByLabelText('Thông tin ngân hàng cần sửa'), {
    target: { value: 'Kiểm tra tên chủ tài khoản' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi yêu cầu cập nhật' }));
  await screen.findByText('Kiểm tra tên chủ tài khoản');
  expect(bookingRefundApi.adminUpdate).toHaveBeenCalledExactlyOnceWith(81, 'correction', {
    reason: 'Kiểm tra tên chủ tài khoản',
  });
});

it('shows the legacy bank and submits the newly selected bank name with account leading zeros', async () => {
  const onUpdate = vi.fn();
  bookingRefundApi.correct.mockResolvedValue(request);
  render(<CustomerRefund refund={{ ...request, status: 'NEEDS_DETAILS' }} onUpdate={onUpdate} />);
  const bank = screen.getByLabelText('Ngân hàng');
  expect(bank.dataset.value).toBe('Test Bank');
  await chooseDropdownOption(bank, 'Vietcombank');
  fireEvent.change(screen.getByLabelText('Số tài khoản'), { target: { value: '00098765' } });
  fireEvent.change(screen.getByLabelText('Tên chủ tài khoản'), { target: { value: 'Test Customer' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi lại thông tin' }));
  await waitFor(() => expect(onUpdate).toHaveBeenCalledWith(request));
  expect(bookingRefundApi.correct).toHaveBeenCalledWith(81, {
    bankName: 'Vietcombank', accountNumber: '00098765', accountHolder: 'Test Customer',
  });
});
import { chooseDropdownOption } from '@/test/choose-dropdown-option';
