vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveCourtSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent } from '@testing-library/react';
import { useState } from 'react';
vi.mock('@/services/bookingService', () => ({
  bookingApi: { courts: vi.fn(), availability: vi.fn() },
  money: (v) => v + 'đ',
  apiError: () => 'Lỗi API',
  bookingDateToday: () => '2030-01-01',
}));
vi.mock('@/services/adminBookingService', () => ({
  adminBookingApi: { customers: vi.fn(), quoteFor: vi.fn(), createFor: vi.fn() },
}));
import { bookingApi } from '@/services/bookingService';
import { adminBookingApi } from '@/services/adminBookingService';
import CreateForCustomer from './create-for-customer';
beforeEach(() => {
  vi.clearAllMocks();
  adminBookingApi.customers.mockResolvedValue([{ id: 2, username: 'customer' }]);
  bookingApi.courts.mockResolvedValue({ content: [{ id: 3, name: 'Court A' }] });
  bookingApi.availability.mockResolvedValue([
    { timeSlotId: 4, available: true, startTime: '18:00', endTime: '19:00', price: 100000 },
  ]);
  adminBookingApi.quoteFor.mockResolvedValue({
    voucherValid: true,
    totalAmount: 90000,
    subtotal: 100000,
    discountAmount: 10000,
    revision: 'a'.repeat(64),
  });
});
it('quotes for the selected customer and reuses the same request after an ambiguous response', async () => {
  adminBookingApi.createFor
    .mockRejectedValueOnce(Error('timeout'))
    .mockResolvedValueOnce({ bookingCode: 'BK1', userId: 2, createdBy: 1 });
  function Harness() {
    const [open, setOpen] = useState(true);
    return <>
      <button type="button" onClick={() => setOpen(true)}>Mở form</button>
      <CreateForCustomer open={open} onOpenChange={setOpen} onCreated={vi.fn()} />
    </>;
  }
  render(<Harness />);
  await chooseDropdownOption(screen.getByLabelText('Khách hàng'), '2');
  await chooseDropdownOption(screen.getByLabelText('Sân'), '3');
  fireEvent.click(await screen.findByRole('button', { name: /18:00–19:00/ }));
  fireEvent.click(screen.getByRole('button', { name: 'Lấy báo giá' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Xác nhận đặt sân' }));
  await screen.findByRole('alert');
  const first = adminBookingApi.createFor.mock.calls[0];
  expect(first[0]).toBe('2');
  expect(first[1].expectedTotal).toBe(90000);
  expect(first[1].requestId).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Đóng', exact: true }));
  fireEvent.click(await screen.findByRole('button', { name: 'Mở form' }));
  expect(screen.getByLabelText('Khách hàng').disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra lại lượt đặt' }));
  await screen.findByText('BK1');
  expect(adminBookingApi.createFor.mock.calls[1]).toEqual(first);
});
