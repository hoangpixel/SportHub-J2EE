import { beforeEach, expect, test, vi } from 'vitest';
import { fireEvent, render, screen, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import UserCourtBookingPage from './court-booking';
import { getCourtById, getCourts, getCourtAvailability, getCourtSchedule } from '@/services/courtService';
import { getVenue } from '@/services/venueService';

vi.mock('@/services/courtService', () => ({
  getCourtById: vi.fn(), getCourts: vi.fn(), getCourtAvailability: vi.fn(), getCourtSchedule: vi.fn(),
  courtError: () => 'Không tải được lịch',
}));
vi.mock('@/services/venueService', () => ({ getVenue: vi.fn() }));
vi.mock('@/services/payment-session', () => ({
  paymentSessionToken: () => null, subscribePaymentSession: () => () => {},
}));

const date = '2099-01-05';
const courtOne = { id: 1, venueId: 7, name: 'Sân số 1', status: 'AVAILABLE', sportName: 'Football' };
const courtTwo = { ...courtOne, id: 2, name: 'Sân số 2' };
const makeSlot = (timeSlotId, startTime, endTime, available = true) => ({ timeSlotId, startTime, endTime, price: 3000, available });
const twoSlots = [makeSlot(30, '08:00', '09:00'), makeSlot(31, '09:00', '09:30'), makeSlot(32, '09:30', '10:00', false)];

beforeEach(() => {
  sessionStorage.clear();
  getCourtById.mockResolvedValue({ data: courtOne });
  getVenue.mockResolvedValue({ data: { id: 7, name: 'SportHub', address: 'Địa chỉ sân' } });
  getCourts.mockResolvedValue({ data: { content: [courtOne, courtTwo], totalPages: 1 } });
  getCourtSchedule.mockResolvedValue({ data: [] });
  getCourtAvailability.mockImplementation(async id => ({ data: id === 1 ? [makeSlot(30, '08:00', '09:00')] : twoSlots }));
});

test('selects a 90-minute plan on another court and passes each real slot once to Booking Confirm', async () => {
  render(<MemoryRouter initialEntries={['/court-booking/1?date=' + date]}><Routes>
    <Route path="/court-booking/:courtId" element={<UserCourtBookingPage />} />
    <Route path="/booking-confirm" element={<h1>Xác nhận</h1>} />
  </Routes></MemoryRouter>);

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
  expect(draft.slots.map(slot => slot.timeSlotId)).toEqual([30, 31]);
});
