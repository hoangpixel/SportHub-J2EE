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
  bookingRefundApi.adminUpdate.mockResolvedValue({ ...request, status: 'PROCESSING', handledByMe: true });
  bookingRefundApi.confirm.mockResolvedValue({ ...request, status: 'REFUNDED', hasBill: true });
  const onConfirmed = vi.fn();
  render(<AdminBookingRefund bookingId={81} onConfirmed={onConfirmed} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Nhận xử lý' }));
  const openTransfer = await screen.findByRole('button', { name: 'Ghi nhận chuyển khoản' });
  expect(screen.queryByLabelText('Mã giao dịch')).toBeNull();
  fireEvent.click(openTransfer);
  const billInput = await screen.findByLabelText(/Chứng từ hoàn tiền/);
  expect(billInput.required).toBe(true);
  expect(screen.queryByLabelText('Thông tin ngân hàng cần sửa')).toBeNull();
  expect(screen.getByText(/Hệ thống tự tạo mã đối soát hoàn tiền/)).toBeTruthy();
  fireEvent.change(screen.getByLabelText(/Thời điểm chuyển/), { target: { value: '2026-12-07T18:10' } });
  fireEvent.change(screen.getByLabelText(/Số tiền đã chuyển/), { target: { value: '240000' } });
  const transferForm = screen.getByRole('button', { name: 'Xác nhận đã chuyển' }).closest('form');
  fireEvent.submit(transferForm);
  await waitFor(() => expect(onConfirmed).toHaveBeenCalledOnce());
  const [bookingId, form] = bookingRefundApi.confirm.mock.calls[0];
  expect(bookingId).toBe(81);
  expect(form.has('transactionCode')).toBe(false);
  expect(form.get('transferredAt')).toBe('2026-12-07T18:10');
  expect(form.get('amount')).toBe('240000');
  expect(form.has('bill')).toBe(true);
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

it('submits corrected bank details for the same request and preserves account leading zeros', async () => {
  const onUpdate = vi.fn();
  bookingRefundApi.correct.mockResolvedValue(request);
  render(<CustomerRefund refund={{ ...request, status: 'NEEDS_DETAILS' }} onUpdate={onUpdate} />);
  fireEvent.change(screen.getByLabelText('Ngân hàng'), { target: { value: 'Test Bank' } });
  fireEvent.change(screen.getByLabelText('Số tài khoản'), { target: { value: '00098765' } });
  fireEvent.change(screen.getByLabelText('Tên chủ tài khoản'), { target: { value: 'Test Customer' } });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi lại thông tin' }));
  await waitFor(() => expect(onUpdate).toHaveBeenCalledWith(request));
  expect(bookingRefundApi.correct).toHaveBeenCalledWith(81, {
    bankName: 'Test Bank', accountNumber: '00098765', accountHolder: 'Test Customer',
  });
});
