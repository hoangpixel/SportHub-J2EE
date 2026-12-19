vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
  requireActiveCourtSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { chooseDropdownOption } from '@/test/choose-dropdown-option';
﻿import { beforeEach, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import UserCourtBookingPage from './court-booking';
import {
  getCourtById,
  getCourts,
  getCourtAvailability,
  getCourtSchedule,
  getCourtPrices,
  getTimeSlots,
} from '@/services/courtService';
import { getVenue } from '@/services/venueService';
import { recurringApi } from '@/services/recurringBookingService';

vi.mock('@/services/courtService', () => ({
  getCourtById: vi.fn(),
  getCourts: vi.fn(),
  getCourtAvailability: vi.fn(),
  getCourtSchedule: vi.fn(),
  getCourtPrices: vi.fn(),
  getTimeSlots: vi.fn(),
  courtError: () => 'Không tải được lịch',
}));
vi.mock('@/services/venueService', () => ({ getVenue: vi.fn() }));
vi.mock('@/services/recurringBookingService', async (importOriginal) => ({
  ...(await importOriginal()),
  recurringApi: { quote: vi.fn(), submit: vi.fn() },
}));
vi.mock('@/services/payment-session', () => ({
  paymentSessionToken: () => null,
  subscribePaymentSession: () => () => {},
}));

const date = '2099-01-05';
const courtOne = {
  id: 1,
  venueId: 7,
  name: 'Sân số 1',
  status: 'AVAILABLE',
  sportName: 'Football',
};
const courtTwo = { ...courtOne, id: 2, name: 'Sân số 2' };
const makeSlot = (timeSlotId, startTime, endTime, available = true) => ({
  timeSlotId,
  startTime,
  endTime,
  price: 3000,
  available,
});
const twoSlots = [
  makeSlot(30, '08:00', '09:00'),
  makeSlot(31, '09:00', '09:30'),
  makeSlot(32, '09:30', '10:00', false),
];

beforeEach(() => {
  sessionStorage.clear();
  getCourtById.mockResolvedValue({ data: courtOne });
  getVenue.mockResolvedValue({ data: { id: 7, name: 'SportHub', address: 'Địa chỉ sân' } });
  getCourts.mockResolvedValue({ data: { content: [courtOne, courtTwo], totalPages: 1 } });
  getCourtSchedule.mockResolvedValue({ data: [] });
  getCourtAvailability.mockImplementation(async (id) => ({
    data: id === 1 ? [makeSlot(30, '08:00', '09:00')] : twoSlots,
  }));
});

test('selects a 90-minute plan on another court and passes each real slot once to Booking Confirm', async () => {
  render(
    <MemoryRouter initialEntries={['/court-booking/1?date=' + date]}>
      <Routes>
        <Route path="/court-booking/:courtId" element={<UserCourtBookingPage />} />
        <Route path="/booking-confirm" element={<h1>Xác nhận</h1>} />
      </Routes>
    </MemoryRouter>,
  );

  const other = await screen.findByRole('row', { name: /Sân số 2/ });
  expect(within(other).getByRole('button', { name: /09:30 – 10:00.*Đã đặt/ }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: '90 phút' }).disabled).toBe(true);
  fireEvent.click(within(other).getByRole('button', { name: 'Sân số 2' }));
  fireEvent.click(screen.getByRole('button', { name: '90 phút' }));
  fireEvent.click(screen.getByRole('button', { name: '08:00' }));
  expect(screen.getByText('90 phút (2 khung giờ)')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục đặt sân' }));
  await screen.findByRole('heading', { name: 'Xác nhận' });
  const draft = JSON.parse(sessionStorage.getItem('bookingDraft'));
  expect(draft).toMatchObject({ courtId: 2, bookingDate: date, courtName: 'Sân số 2' });
  expect(draft.slots.map((slot) => slot.timeSlotId)).toEqual([30, 31]);
});

test('submits a recurring request with an advisory conflict and opens My Bookings', async () => {
  getCourtById.mockResolvedValue({ data: { ...courtOne, recurringEnabled: true } });
  getCourtSchedule.mockResolvedValue({
    data: [{ dayOfWeek: 1, openTime: '07:00', closeTime: '22:00', isActive: true }],
  });
  getCourtPrices.mockResolvedValue({ data: [{ timeSlotId: 30, price: 3000, status: 'ACTIVE' }] });
  getTimeSlots.mockResolvedValue({
    data: [
      { id: 30, startTime: '08:00', endTime: '09:00', status: 'ACTIVE' },
      { id: 31, startTime: '09:00', endTime: '10:00', status: 'ACTIVE' },
    ],
  });
  const base = {
    endDate: '2099-04-04',
    minSessions: 12,
    totalMinutes: 0,
    subtotal: 0,
    discountPercent: 0,
    discountAmount: 0,
    totalAmount: 0,
    canConfirm: false,
  };
  recurringApi.quote
    .mockRejectedValueOnce({
      response: { status: 500, data: { message: 'Internal server exception' } },
    })
    .mockResolvedValueOnce({
      ...base,
      sessions: [{ date, conflict: 'Khung giờ bị trùng' }],
    });
  recurringApi.submit.mockResolvedValueOnce({ id: 7, status: 'REQUESTED' });
  render(
    <MemoryRouter initialEntries={['/court-booking/1?date=' + date + '&mode=recurring']}>
      <Routes>
        <Route path="/court-booking/:courtId" element={<UserCourtBookingPage />} />
        <Route path="/my-bookings" element={<h1>Lịch đặt cố định</h1>} />
      </Routes>
    </MemoryRouter>,
  );

  await chooseDropdownOption(await screen.findByLabelText('Thời hạn'), '3');
  fireEvent.click(screen.getByRole('button', { name: 'Thứ 2' }));
  fireEvent.click(await screen.findByRole('button', { name: '08:00 – 09:00' }));
  expect(screen.queryByRole('button', { name: '09:00 – 10:00' })).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Xem lịch và giá tham khảo' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Chưa tính được giá tham khảo');
  expect(screen.queryByText('Internal server exception')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Xem lịch và giá tham khảo' }));
  expect(await screen.findByText('Ưu đãi cần ít nhất 4 buổi mỗi tháng.')).toBeTruthy();
  expect(screen.getByText('Cần xem lại giờ')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Gửi yêu cầu' }));
  expect((await screen.findByRole('alert')).textContent).toContain('Nhập số điện thoại hoặc Zalo');
  expect(recurringApi.submit).not.toHaveBeenCalled();
  fireEvent.change(screen.getByLabelText('Số điện thoại hoặc Zalo'), {
    target: { value: '0901234567' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Gửi yêu cầu' }));
  await screen.findByRole('heading', { name: 'Lịch đặt cố định' });
  expect(recurringApi.submit).toHaveBeenCalledWith({
    contact: '0901234567',
    note: '',
    selection: expect.objectContaining({ months: 3, timeSlotIds: [30] }),
  });
});
