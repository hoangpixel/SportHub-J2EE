import { beforeEach, afterEach, describe, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, act, within } from '@testing-library/react';
import { MemoryRouter, useNavigate } from 'react-router-dom';
vi.mock('@/services/bookingService', () => ({
  bookingApi: {
    get: vi.fn(),
    payment: vi.fn(),
    paymentStatus: vi.fn(),
    pay: vi.fn(),
    cancellationQuote: vi.fn(),
    cancel: vi.fn(),
  },
  money: (v) => v + 'đ',
  apiError: () => 'Lỗi API',
}));
vi.mock('qrcode', () => ({
  default: { toDataURL: vi.fn().mockResolvedValue('data:image/png;base64,test') },
}));
import { bookingApi } from '@/services/bookingService';
import UserPaymentPage from './payment';
const booking = {
  id: 7,
  bookingCode: 'BK7',
  status: 'PENDING',
  bookingDate: '2030-01-02',
  details: [],
  subtotal: 100000,
  totalAmount: 100000,
  discountAmount: 0,
};
const receipt = {
  id: 9,
  bookingId: 7,
  status: 'PENDING',
  orderCode: 1000000000000001,
  checkoutUrl: 'https://pay.payos.vn/web/test',
  qrCode: 'test-qr',
};
beforeEach(() => {
  vi.clearAllMocks();
  bookingApi.get.mockResolvedValue(booking);
  bookingApi.payment.mockResolvedValue(null);
  bookingApi.paymentStatus.mockResolvedValue({ enabled: true });
  bookingApi.pay.mockResolvedValue(receipt);
});
afterEach(() => {
  cleanup();
  vi.useRealTimers();
});
const show = () =>
  render(
    <MemoryRouter initialEntries={['/payment?bookingId=7']}>
      <UserPaymentPage />
    </MemoryRouter>,
  );
function NavigablePayment() {
  const navigate = useNavigate();
  return (
    <>
      <button onClick={() => navigate('/payment?bookingId=8')}>Booking tiếp theo</button>
      <UserPaymentPage />
    </>
  );
}
const switchable = () =>
  render(
    <MemoryRouter initialEntries={['/payment?bookingId=7']}>
      <NavigablePayment />
    </MemoryRouter>,
  );
describe('payOS booking checkout', () => {
  it('opens one QR automatically when redirected from booking confirmation', async () => {
    render(
      <MemoryRouter
        initialEntries={[
          { pathname: '/payment', search: '?bookingId=7', state: { createQr: true } },
        ]}
      >
        <UserPaymentPage />
      </MemoryRouter>,
    );
    await screen.findByRole('link', { name: 'Mở trang thanh toán payOS' });
    expect(bookingApi.pay).toHaveBeenCalledExactlyOnceWith(7);
  });
  it('ignores a payment response after navigating to another booking', async () => {
    let resolvePayment;
    bookingApi.pay.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolvePayment = resolve;
        }),
    );
    bookingApi.get.mockImplementation((id) =>
      Promise.resolve(String(id) === '8' ? { ...booking, id: 8, bookingCode: 'BK8' } : booking),
    );
    switchable();
    fireEvent.click(await screen.findByRole('button', { name: 'Tạo QR payOS' }));
    await waitFor(() => expect(bookingApi.pay).toHaveBeenCalledTimes(1));
    fireEvent.click(screen.getByText('Booking tiếp theo'));
    await screen.findByText('BK8');
    await act(async () => {
      resolvePayment(receipt);
    });
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Tạo QR payOS' }).disabled).toBe(false),
    );
    expect(screen.queryByRole('link', { name: 'Mở trang thanh toán payOS' })).toBeNull();
    expect(screen.getByText('BK8')).toBeTruthy();
  });
  it('ignores a manual refresh response for the previous booking', async () => {
    let resolveRefresh;
    bookingApi.get.mockImplementation((id) =>
      Promise.resolve(String(id) === '8' ? { ...booking, id: 8, bookingCode: 'BK8' } : booking),
    );
    switchable();
    await screen.findByText('BK7');
    bookingApi.get.mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          resolveRefresh = resolve;
        }),
    );
    fireEvent.click(screen.getByRole('button', { name: 'Cập nhật trạng thái' }));
    fireEvent.click(screen.getByText('Booking tiếp theo'));
    await screen.findByText('BK8');
    await act(async () => {
      resolveRefresh(booking);
    });
    await waitFor(() =>
      expect(screen.getByRole('button', { name: 'Cập nhật trạng thái' }).disabled).toBe(false),
    );
    expect(screen.getByText('BK8')).toBeTruthy();
    expect(screen.queryByText('BK7')).toBeNull();
  });
  it('reloads the existing QR without creating another payment', async () => {
    bookingApi.payment.mockResolvedValue(receipt);
    show();
    expect(
      (await screen.findByRole('link', { name: 'Mở trang thanh toán payOS' })).getAttribute('href'),
    ).toBe(receipt.checkoutUrl);
    expect(await screen.findByAltText('VietQR thanh toán payOS')).toBeTruthy();
    expect(bookingApi.pay).not.toHaveBeenCalled();
    expect(screen.queryByText('Thanh toán mock')).toBeNull();
  });
  it('creates once on repeated clicks and waits for backend confirmation', async () => {
    show();
    const button = await screen.findByRole('button', { name: 'Tạo QR payOS' });
    fireEvent.click(button);
    fireEvent.click(button);
    await screen.findByRole('link', { name: 'Mở trang thanh toán payOS' });
    expect(bookingApi.pay).toHaveBeenCalledTimes(1);
    expect(
      screen.queryByText('Lịch của bạn đã được xác nhận. Bạn không cần thanh toán lại.'),
    ).toBeNull();
  });
  it('disables payment when configuration is unavailable', async () => {
    bookingApi.paymentStatus.mockResolvedValue({ enabled: false });
    show();
    expect(await screen.findByText('payOS hiện chưa khả dụng. Vui lòng thử lại sau.')).toBeTruthy();
    expect(screen.getByRole('button', { name: 'Tạo QR payOS' }).disabled).toBe(true);
    expect(bookingApi.pay).not.toHaveBeenCalled();
  });
  it('polls the backend even when the return URL claims payment succeeded', async () => {
    bookingApi.payment.mockResolvedValue(receipt);
    render(
      <MemoryRouter initialEntries={['/payment?bookingId=7&status=PAID&code=00&orderCode=123']}>
        <UserPaymentPage />
      </MemoryRouter>,
    );
    await screen.findByRole('link', { name: 'Mở trang thanh toán payOS' });
    expect(screen.queryByRole('link', { name: 'Xem sân đã đặt' })).toBeNull();
    bookingApi.get.mockResolvedValue({ ...booking, status: 'CONFIRMED' });
    await waitFor(
      () =>
        expect(
          screen.getByText('Lịch của bạn đã được xác nhận. Bạn không cần thanh toán lại.'),
        ).toBeTruthy(),
      { timeout: 6000 },
    );
  });
  it('blocks another transfer for a receipt requiring reconciliation', async () => {
    bookingApi.payment.mockResolvedValue({ ...receipt, reconciliationReason: 'AMOUNT_MISMATCH' });
    show();
    const warning = await screen.findByRole('alert');
    expect(warning.textContent).toContain(
      'Số tiền nhận được khác với số tiền của đơn. Không chuyển thêm tiền.',
    );
    expect(screen.queryByRole('link', { name: 'Mở trang thanh toán payOS' })).toBeNull();
    expect(screen.getByRole('button', { name: 'Tạo QR payOS' }).disabled).toBe(true);
  });
  it('summarizes confirmed court hours and shows the receipt without checkout', async () => {
    bookingApi.get.mockResolvedValue({
      ...booking,
      status: 'CONFIRMED',
      details: [
        { courtId: 1, courtName: 'Sân 1', startTime: '08:00:00', endTime: '08:30:00' },
        { courtId: 1, courtName: 'Sân 1', startTime: '08:30:00', endTime: '09:00:00' },
      ],
    });
    bookingApi.payment.mockResolvedValue({ ...receipt, status: 'COMPLETED' });
    show();
    await screen.findByRole('heading', { name: 'Đặt sân đã xác nhận' });
    expect(screen.getByText('08:00–09:00')).toBeTruthy();
    expect(screen.getByRole('link', { name: 'Xem sân đã đặt' }).getAttribute('href')).toBe(
      '/my-bookings',
    );
    const transaction = screen.getByRole('region', { name: 'Chi tiết giao dịch' });
    expect(
      within(transaction)
        .getAllByRole('definition')
        .map((item) => item.textContent),
    ).toEqual(['Đã thanh toán', String(receipt.orderCode)]);
    expect(screen.queryByRole('link', { name: 'Mở trang thanh toán payOS' })).toBeNull();
  });
  it('cancels an unpaid hold from checkout and links back to the same court and date', async () => {
    const scheduled = {
      ...booking,
      details: [
        { courtId: 16, timeSlotId: 3, courtName: 'Sân 16', startTime: '10:00', endTime: '11:00' },
      ],
    };
    bookingApi.get.mockResolvedValue(scheduled);
    bookingApi.payment.mockResolvedValue(receipt);
    bookingApi.cancellationQuote.mockResolvedValue({ cancellationEnabled: true, paidAmount: 0 });
    bookingApi.cancel.mockResolvedValue({ ...scheduled, status: 'CANCELLED' });
    show();

    fireEvent.click(await screen.findByRole('button', { name: 'Hủy thanh toán' }));
    const dialog = await screen.findByRole('dialog', { name: 'Hủy thanh toán cho đơn này?' });
    expect(bookingApi.cancel).not.toHaveBeenCalled();
    fireEvent.click(within(dialog).getByRole('button', { name: 'Xác nhận hủy' }));

    const chooseAgain = await screen.findByRole('link', { name: 'Chọn lại giờ sân' });
    expect(chooseAgain.getAttribute('href')).toBe('/court-booking/16?date=2030-01-02');
    expect(bookingApi.cancellationQuote).toHaveBeenCalledExactlyOnceWith(7);
    expect(bookingApi.cancel).toHaveBeenCalledExactlyOnceWith(7);
    expect(screen.queryByRole('link', { name: 'Mở trang thanh toán payOS' })).toBeNull();
  });

  it('does not cancel from checkout if the latest quote reports money already received', async () => {
    bookingApi.payment.mockResolvedValue(receipt);
    bookingApi.cancellationQuote.mockResolvedValue({
      cancellationEnabled: true,
      paidAmount: 100000,
    });
    show();

    fireEvent.click(await screen.findByRole('button', { name: 'Hủy thanh toán' }));
    fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận hủy' }));

    expect((await screen.findByRole('alert')).textContent).toContain('Hãy cập nhật trạng thái.');
    expect(bookingApi.cancel).not.toHaveBeenCalled();
    expect(screen.queryByRole('link', { name: 'Mở trang thanh toán payOS' })).toBeNull();
  });
});
