import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import { BookingsTable } from './bookings-table';
import { adminBookingApi, mapManagedBooking } from '@/services/adminBookingService';

vi.mock('@/services/adminBookingService', async (importOriginal) => {
  const original = await importOriginal();
  return { ...original, adminBookingApi: { profile: vi.fn(), detail: vi.fn() } };
});

function slot(id, start, end, courtId = 1) {
  return {
    timeSlotId: id,
    courtId,
    courtName: 'Sân ' + courtId,
    startTime: start,
    endTime: end,
    unitPrice: 100000,
  };
}

function booking(id, details) {
  return {
    id,
    details,
    bookingCode: 'SH-' + id,
    userId: 21,
    bookingDate: '2026-12-04',
    status: 'PENDING',
    totalAmount: 1000000,
    discountAmount: 0,
  };
}

it('gộp các giờ liền nhau và vẫn mở được đầy đủ slot có đơn giá', async () => {
  const dto = booking(
    1,
    Array.from({ length: 10 }, (_, index) => {
      const hour = (value) => String(value).padStart(2, '0') + ':00:00';
      return slot(index + 1, hour(index + 7), hour(index + 8));
    }),
  );
  const split = booking(2, [slot(4, '14:00:00', '17:00:00'), slot(3, '07:00:00', '09:00:00')]);
  const legacy = booking(3, [slot(1, '07:00:00', '08:00:00'), slot(2, '08:00:00', '09:00:00', 2)]);
  adminBookingApi.profile.mockResolvedValue({ roles: ['ADMIN'], permissions: ['MANAGE_BOOKINGS'] });
  adminBookingApi.detail.mockResolvedValue(dto);

  render(
    <MemoryRouter>
      <BookingsTable
        rows={[dto, split, legacy].map(mapManagedBooking)}
        access={{ scope: 'admin' }}
        page={0}
        onPage={() => {}}
        onRefresh={() => {}}
      />
    </MemoryRouter>,
  );
  const list = within(screen.getByRole('table'));
  const first = within(list.getByRole('row', { name: /SH-1/ }));
  expect(first.getByText('07:00–17:00')).toBeTruthy();
  expect(first.getByText('10 giờ')).toBeTruthy();
  expect(first.queryByText(/PENDING|07:00:00–08:00:00/)).toBeNull();
  expect(list.getByText('07:00–09:00, 14:00–17:00')).toBeTruthy();
  expect(list.getByText('Xem lịch trong chi tiết')).toBeTruthy();

  fireEvent.click(first.getByRole('button', { name: 'Xem booking SH-1' }));
  const detail = within(await screen.findByRole('dialog'));
  expect(await detail.findByText('Slot #10')).toBeTruthy();
  expect(detail.getAllByText('100.000đ')).toHaveLength(10);
});
