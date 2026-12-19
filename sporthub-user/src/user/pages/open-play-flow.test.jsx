vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveCourtSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, within } from '@testing-library/react';
import { MemoryRouter, Routes, Route, useLocation } from 'react-router-dom';
import { useState } from 'react';
import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import OpenPlayCard from '@/user/components/open-play-card';
import UserMyBookingsPage from './my-bookings';
import OpenPlayDetailPage from './open-play-detail';
import { openPlayApi, openPlayAvailability } from '@/services/open-play';
import { isAuthenticated } from '@/services/authz';
import { bookingApi } from '@/services/bookingService';
vi.mock('@/services/authz', () => ({ isAuthenticated: vi.fn(() => true) }));
vi.mock('@/services/bookingService', async (original) => ({
  ...(await original()),
  bookingApi: { mine: vi.fn(), cancellationQuote: vi.fn(), cancel: vi.fn() },
}));
vi.mock('@/services/reviewService', () => ({
  reviewApi: { profile: async () => ({ id: 1 }) },
  reviewsByBooking: async () => new Map(),
  reviewError: () => '',
}));
vi.mock('@/services/open-play', async (original) => ({
  ...(await original()),
  openPlayApi: {
    get: vi.fn(),
    list: vi.fn(),
    myBookings: vi.fn(),
    publish: vi.fn(),
    join: vi.fn(),
    leave: vi.fn(),
  },
}));
const session = (patch = {}) => ({
  id: 9,
  title: 'Cầu lông tối',
  sportName: 'Cầu lông',
  level: 'ANY',
  venueName: 'SportHub',
  courtName: 'Sân 1',
  address: 'HCM',
  host: 'Huy',
  capacity: 4,
  existingGroupSize: 2,
  joinedAccounts: 0,
  participants: 2,
  remainingSlots: 2,
  status: 'OPEN',
  canJoin: true,
  canLeave: true,
  hostViewer: false,
  joined: false,
  feePerPersonVnd: 50000,
  startAt: '2099-12-02T18:00:00',
  endAt: '2099-12-02T19:00:00',
  joinDeadline: '2099-12-02T17:30:00',
  ...patch,
});
const booking = (patch = {}) => ({
  id: 10,
  bookingCode: 'SH10',
  status: 'CONFIRMED',
  courtName: 'Sân 1',
  venueName: 'SportHub',
  sportName: 'Cầu lông',
  startAt: '2099-12-02T18:00:00',
  endAt: '2099-12-02T19:00:00',
  defaultJoinDeadline: '2099-12-02T17:30:00',
  totalAmount: 100000,
  openPlayEligible: true,
  openPlayId: null,
  openPlayMaxCapacity: 8,
  ...patch,
});
const bookingPage = (rows) => ({
  content: rows.map((row) => ({ ...row, details: [], bookingDate: '2099-12-02' })),
  last: true,
});
function Where() {
  const location = useLocation();
  return <pre data-testid="location">{JSON.stringify(location)}</pre>;
}
function wrapper(node) {
  return render(
    <MemoryRouter initialEntries={['/my-bookings']}>
      <Routes>
        <Route path="/my-bookings" element={node} />
        <Route path="/open-play/:id" element={<Where />} />
        <Route path="/login" element={<Where />} />
      </Routes>
    </MemoryRouter>,
  );
}
beforeEach(() => {
  vi.clearAllMocks();
  isAuthenticated.mockReturnValue(true);
  bookingApi.mine.mockResolvedValue(bookingPage([booking()]));
});
afterEach(cleanup);
it('opens the refund form in a dialog and requires a nonblank reason before submitting', async () => {
  openPlayApi.myBookings.mockResolvedValue([]);
  bookingApi.cancellationQuote.mockResolvedValue({
    bookingId: 10,
    cancellationEnabled: true,
    bankDetailsRequired: true,
    paidAmount: 100000,
    refundPercentage: 80,
    refundAmount: 80000,
    retainedAmount: 20000,
    paidAt: '2099-12-02T15:00:00',
    evaluatedAt: '2099-12-02T16:00:00',
    startsAt: '2099-12-02T18:00:00',
    freeCancellationUntil: '2099-12-02T15:20:00',
    policyVersion: 'A-20261207',
  });
  bookingApi.cancel.mockResolvedValue({});
  wrapper(<UserMyBookingsPage />);
  const trigger = await screen.findByRole('button', { name: 'Xem mức hoàn và hủy' });
  fireEvent.click(trigger);
  let dialog = await screen.findByRole('dialog', { name: 'Hủy lượt đặt sân #10' });
  fireEvent.change(within(dialog).getByLabelText(/Lý do hủy/), { target: { value: 'Bản nháp' } });
  fireEvent.click(within(dialog).getByRole('button', { name: 'Giữ đặt sân' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(bookingApi.cancel).not.toHaveBeenCalled();

  fireEvent.click(trigger);
  dialog = await screen.findByRole('dialog', { name: 'Hủy lượt đặt sân #10' });
  const form = within(dialog);
  const reason = form.getByLabelText(/Lý do hủy/);
  expect(reason.required).toBe(true);
  expect(reason.value).toBe('');
  await chooseDropdownOption(form.getByLabelText('Ngân hàng'), 'Vietcombank');
  fireEvent.change(form.getByLabelText('Số tài khoản'), { target: { value: '00123456' } });
  fireEvent.change(form.getByLabelText('Tên chủ tài khoản'), { target: { value: 'Test Customer' } });
  const confirm = form.getByRole('button', { name: 'Xác nhận hủy' });
  fireEvent.change(reason, { target: { value: '   ' } });
  fireEvent.click(confirm);
  expect((await form.findByRole('alert')).textContent).toContain('Vui lòng nhập lý do hủy');
  expect(bookingApi.cancel).not.toHaveBeenCalled();

  fireEvent.change(reason, { target: { value: '  Thay đổi lịch chơi  ' } });
  fireEvent.click(confirm);
  await screen.findByText('Hủy đặt sân thành công · Chờ hoàn tiền');
  expect(bookingApi.cancel).toHaveBeenCalledExactlyOnceWith(10, 80000, {
    policyVersion: 'A-20261207',
    bankDetails: { bankName: 'Vietcombank', accountNumber: '00123456', accountHolder: 'Test Customer' },
    reason: 'Thay đổi lịch chơi',
  });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
});
it('uses backend remaining slots through full and reopened states', async () => {
  function Stateful() {
    const [s, set] = useState(session());
    return <OpenPlayCard detail session={s} onChanged={set} />;
  }
  openPlayApi.join.mockResolvedValue(
    session({
      participants: 4,
      remainingSlots: 0,
      joinedAccounts: 2,
      status: 'FULL',
      joined: true,
      canJoin: false,
    }),
  );
  openPlayApi.leave.mockResolvedValue(
    session({ participants: 3, remainingSlots: 1, joinedAccounts: 1 }),
  );
  wrapper(<Stateful />);
  expect(screen.getByText('Còn 2 chỗ')).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Tham gia' }));
  await screen.findByText('Đã đủ');
  fireEvent.click(screen.getByRole('button', { name: 'Rời kèo' }));
  await screen.findByText('Còn 1 chỗ');
});
it('prefills a booking without asking for its code and publishes group and VND fee', async () => {
  openPlayApi.myBookings.mockResolvedValue([booking()]);
  openPlayApi.publish.mockResolvedValue(session());
  wrapper(<UserMyBookingsPage />);
  fireEvent.click(await screen.findByRole('button', { name: 'Tìm thêm người' }));
  expect(screen.queryByLabelText('Mã đặt sân')).toBeNull();
  expect(screen.getAllByText(/02\/12\/2099/).length).toBeGreaterThan(0);
  fireEvent.change(screen.getByLabelText('Nhóm đã có (gồm chủ kèo)'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Phí dự kiến mỗi người (VND)'), {
    target: { value: '25000' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Đăng kèo' }));
  await waitFor(() =>
    expect(openPlayApi.publish).toHaveBeenCalledWith(
      expect.objectContaining({
        bookingId: 10,
        capacity: 4,
        existingGroupSize: 2,
        feePerPersonVnd: 25000,
        joinDeadline: '2099-12-02T17:30',
      }),
    ),
  );
  expect((await screen.findByTestId('location')).textContent).toContain('/open-play/9');
});
it('links an existing session and hides publishing for pending payments', async () => {
  const rows = [
    booking({ openPlayId: 9 }),
    booking({
      id: 11,
      bookingCode: 'SH11',
      status: 'PENDING',
      openPlayEligible: false,
      openPlayReason: 'Chờ thanh toán',
    }),
  ];
  openPlayApi.myBookings.mockResolvedValue(rows);
  bookingApi.mine.mockResolvedValue(bookingPage(rows));
  wrapper(<UserMyBookingsPage />);
  expect((await screen.findByRole('link', { name: 'Xem kèo' })).getAttribute('href')).toBe(
    '/open-play/9',
  );
  expect(screen.queryByRole('button', { name: 'Tìm thêm người' })).toBeNull();
});
it('sends guests to login with the exact public session return route', async () => {
  isAuthenticated.mockReturnValue(false);
  wrapper(<OpenPlayCard detail session={session()} />);
  fireEvent.click(screen.getByRole('link', { name: 'Tham gia' }));
  const location = JSON.parse((await screen.findByTestId('location')).textContent);
  expect(location.pathname).toBe('/login');
  expect(location.state.from.pathname).toBe('/open-play/9');
});
it('keeps a cancelled session readable and blocks joining and leaving', () => {
  wrapper(
    <OpenPlayCard
      detail
      session={session({ status: 'CANCELLED', joined: true, canJoin: false, canLeave: false })}
    />,
  );
  expect(screen.getByText('Buổi chơi đã bị hủy')).toBeTruthy();
  expect(screen.getByRole('button', { name: 'Rời kèo' }).disabled).toBe(true);
  expect(screen.getByText('Bạn đã tham gia kèo này.')).toBeTruthy();
});
it('locally disables expired sessions even if the loaded snapshot was open', () => {
  const s = session({ joinDeadline: '2000-01-01T10:00:00' });
  wrapper(<OpenPlayCard detail session={s} />);
  expect(screen.getByRole('button', { name: 'Tham gia' }).disabled).toBe(true);
  expect(openPlayAvailability(s).label).toBe('Đã đóng tham gia');
});
it('shares the actual public link and shows court collection of the VND fee', async () => {
  const writeText = vi.fn().mockResolvedValue();
  Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
  wrapper(<OpenPlayCard detail session={session()} />);
  expect(screen.getByText(/VND\/người · Thu tại sân/)).toBeTruthy();
  fireEvent.click(screen.getByRole('button', { name: 'Sao chép liên kết' }));
  await screen.findByText('Đã sao chép liên kết.');
  expect(writeText).toHaveBeenCalledWith(window.location.origin + '/open-play/9');
});
it('reads a public detail via GET and never substitutes mock data', async () => {
  openPlayApi.get.mockResolvedValue(session({ status: 'CANCELLED' }));
  render(
    <MemoryRouter initialEntries={['/open-play/9']}>
      <Routes>
        <Route path="/open-play/:id" element={<OpenPlayDetailPage />} />
      </Routes>
    </MemoryRouter>,
  );
  await screen.findByRole('heading', { name: 'Cầu lông tối' });
  expect(openPlayApi.get).toHaveBeenCalledWith('9', expect.any(AbortSignal));
  expect(screen.getByText('Buổi chơi đã bị hủy')).toBeTruthy();
});
it('reloads authoritative occupancy after losing a race for the final place', async () => {
  function Stateful() {
    const [s, set] = useState(session({ remainingSlots: 1 }));
    return <OpenPlayCard detail session={s} onChanged={set} />;
  }
  openPlayApi.join.mockRejectedValue({
    response: { status: 409, data: { message: 'Kèo đã đủ người.' } },
  });
  openPlayApi.get.mockResolvedValue(
    session({ remainingSlots: 0, participants: 4, status: 'FULL', canJoin: false }),
  );
  wrapper(<Stateful />);
  fireEvent.click(screen.getByRole('button', { name: 'Tham gia' }));
  await screen.findByText('Đã đủ');
  expect(screen.getByRole('alert').textContent).toBe('Kèo đã đủ người.');
  expect(screen.getByRole('button', { name: 'Tham gia' }).disabled).toBe(true);
});

it('shows the actual venue image and a clear fallback when it fails', () => {
  wrapper(<OpenPlayCard detail session={session({ venueImageUrl: '/uploads/venue-photo.jpg' })} />);
  const photo = screen.getByAltText('Cơ sở SportHub');
  expect(photo.getAttribute('src')).toBe('/uploads/venue-photo.jpg');
  fireEvent.error(photo);
  expect(screen.getByRole('img', { name: 'Cơ sở SportHub: Chưa có ảnh' })).toBeTruthy();
});

it('lets a legacy participant leave a pending booking without enabling new joins', async () => {
  function Stateful() {
    const [s, set] = useState(
      session({ status: 'UNAVAILABLE', joined: true, canJoin: false, canLeave: true }),
    );
    return <OpenPlayCard detail session={s} onChanged={set} />;
  }
  openPlayApi.leave.mockResolvedValue(
    session({ status: 'UNAVAILABLE', joined: false, canJoin: false, canLeave: true }),
  );
  wrapper(<Stateful />);
  expect(screen.getByRole('button', { name: 'Rời kèo' }).disabled).toBe(false);
  fireEvent.click(screen.getByRole('button', { name: 'Rời kèo' }));
  await waitFor(() => expect(openPlayApi.leave).toHaveBeenCalledWith(9));
  expect((await screen.findByRole('button', { name: 'Tham gia' })).disabled).toBe(true);
});

it('rejects total group fees above booking cost before publishing', async () => {
  openPlayApi.myBookings.mockResolvedValue([booking()]);
  wrapper(<UserMyBookingsPage />);
  fireEvent.click(await screen.findByRole('button', { name: 'Tìm thêm người' }));
  const fee = screen.getByLabelText('Phí dự kiến mỗi người (VND)');
  expect(fee.max).toBe('25000');
  fireEvent.change(fee, { target: { value: '25001' } });
  expect(screen.getByRole('button', { name: 'Đăng kèo' }).disabled).toBe(true);
  fireEvent.submit(fee.closest('form'));
  expect((await screen.findByRole('alert')).textContent).toContain('Tổng phí cả nhóm');
  expect(openPlayApi.publish).not.toHaveBeenCalled();
  expect(screen.getByLabelText('Giờ hết hạn tham gia').value).toBe('17');
  expect(screen.getByLabelText('Phút hết hạn tham gia').value).toBe('30');
});
it('overview shows only basic facts and opens detail without participation controls', async () => {
  wrapper(<OpenPlayCard session={session({ description: 'Full notes here' })} />);
  expect(screen.getByText('Còn 2 chỗ')).toBeTruthy();
  expect(screen.getByText('SportHub')).toBeTruthy();
  expect(screen.queryByText('Full notes here')).toBeNull();
  expect(screen.queryByText('Huy')).toBeNull();
  expect(screen.queryByText(/Hạn tham gia:/)).toBeNull();
  expect(screen.queryByRole('button', { name: 'Tham gia' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Rời kèo' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Sao chép liên kết' })).toBeNull();
  fireEvent.click(screen.getByRole('link', { name: 'Xem chi tiết' }));
  expect((await screen.findByTestId('location')).textContent).toContain('/open-play/9');
  expect(openPlayApi.join).not.toHaveBeenCalled();
  expect(openPlayApi.leave).not.toHaveBeenCalled();
});

it('detail highlights sport/time and links actual venue coordinates to Google Maps', () => {
  wrapper(
    <OpenPlayCard
      detail
      session={session({ venueLatitude: 10.7597031, venueLongitude: 106.6817595 })}
    />,
  );
  expect(screen.getByText('KHUNG GIỜ ĐÃ ĐẶT')).toBeTruthy();
  expect(screen.getByText('MÔN THỂ THAO')).toBeTruthy();
  const directions = screen.getByRole('link', { name: 'Chỉ đường' });
  expect(new URL(directions.href).searchParams.get('destination')).toBe('10.7597031,106.6817595');
  expect(directions.target).toBe('_blank');
  expect(new URL(screen.getByRole('link', { name: 'HCM' }).href).searchParams.get('query')).toBe(
    '10.7597031,106.6817595',
  );
});
