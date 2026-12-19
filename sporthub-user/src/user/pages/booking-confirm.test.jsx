vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveCourtSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { beforeEach, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import UserBookingConfirmPage from './booking-confirm';
import { bookingApi } from '@/services/bookingService';

vi.mock('@/services/bookingService', () => ({
  bookingApi: { profile: vi.fn(), bookingQuote: vi.fn(), create: vi.fn() },
  money: (value) => `${Number(value || 0)}đ`,
  apiError: (error) => error.response?.data?.message || 'Network error',
  readBookingDraft: () => JSON.parse(sessionStorage.getItem('bookingDraft') || 'null'),
}));
const quote = {
  courtId: 1,
  bookingDate: '2030-01-01',
  slots: [{ timeSlotId: 1, startTime: '18:00', endTime: '19:00', price: 100000 }],
  subtotal: 100000,
  discountAmount: 0,
  totalAmount: 100000,
  voucherCode: null,
  voucherValid: true,
  revision: 'a'.repeat(64),
};
const mount = () =>
  render(
    <MemoryRouter initialEntries={['/booking-confirm']}>
      <Routes>
        <Route path="/booking-confirm" element={<UserBookingConfirmPage />} />
        <Route path="/payment" element={<p>Payment destination</p>} />
      </Routes>
    </MemoryRouter>,
  );
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  localStorage.setItem('accessToken', 'test-token');
  sessionStorage.setItem(
    'bookingDraft',
    JSON.stringify({
      courtId: 1,
      bookingDate: '2030-01-01',
      courtName: 'Court',
      slots: quote.slots,
    }),
  );
  bookingApi.profile.mockResolvedValue({ id: 1, username: 'customer' });
  bookingApi.bookingQuote.mockResolvedValue(quote);
});
test('uses server quote and requires an explicit second confirmation after price conflict', async () => {
  const next = {
    ...quote,
    subtotal: 120000,
    totalAmount: 120000,
    revision: 'b'.repeat(64),
    slots: [{ ...quote.slots[0], price: 120000 }],
  };
  bookingApi.create
    .mockRejectedValueOnce({
      response: { status: 409, data: { code: 'QUOTE_CHANGED', currentQuote: next } },
    })
    .mockResolvedValueOnce({ id: 5 });
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Đặt sân và thanh toán' }));
  const confirm = await screen.findByRole('button', { name: 'Xác nhận báo giá mới' });
  expect(screen.getByLabelText('Tổng tiền dự kiến').textContent).toBe('120000đ');
  expect(bookingApi.create).toHaveBeenCalledTimes(1);
  fireEvent.click(confirm);
  await screen.findByText('Payment destination');
  const [oldBody, newBody] = bookingApi.create.mock.calls.map((call) => call[0]);
  expect(newBody.requestId).toBe(oldBody.requestId);
  expect(newBody.revision).toBe(next.revision);
  expect(newBody.expectedTotal).toBe(120000);
});
test('lost response and reload replay exactly the frozen body without obtaining a new quote', async () => {
  bookingApi.create
    .mockRejectedValueOnce(new Error('response lost'))
    .mockResolvedValueOnce({ id: 8 });
  const first = mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Đặt sân và thanh toán' }));
  await screen.findByRole('button', { name: 'Thử lại yêu cầu' });
  const original = bookingApi.create.mock.calls[0][0];
  first.unmount();
  mount();
  const retry = await screen.findByRole('button', { name: 'Thử lại yêu cầu' });
  await waitFor(() => expect(retry.disabled).toBe(false));
  fireEvent.click(retry);
  await screen.findByText('Payment destination');
  expect(bookingApi.create.mock.calls[1][0]).toEqual(original);
  expect(bookingApi.bookingQuote).toHaveBeenCalledTimes(1);
});
test('an unavailable voucher cannot be silently removed and paid without user action', async () => {
  bookingApi.bookingQuote
    .mockResolvedValueOnce(quote)
    .mockResolvedValueOnce({
      ...quote,
      voucherCode: 'EXPIRED',
      voucherValid: false,
      message: 'Voucher expired',
    })
    .mockResolvedValueOnce(quote);
  mount();
  expect((await screen.findByLabelText('Tổng tiền dự kiến')).textContent).toBe('100000đ');
  fireEvent.change(screen.getByLabelText('Mã giảm giá'), { target: { value: 'EXPIRED' } });
  fireEvent.click(screen.getByRole('button', { name: 'Áp dụng' }));
  await screen.findByText('Voucher expired');
  expect(screen.getByRole('button', { name: 'Đặt sân và thanh toán' }).disabled).toBe(true);
  expect(bookingApi.create).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Bỏ mã' }));
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Đặt sân và thanh toán' }).disabled).toBe(false),
  );
});
