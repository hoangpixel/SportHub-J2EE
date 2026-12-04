import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import VenueDetailPage from './venue-detail';
import VenuesPage from './venues';
import { adminReviewApi } from '@/services/adminReviewService';
import {
  getManagementVenue,
  getManagementVenueCourts,
  getManagementVenues,
  updateVenueFacilities,
} from '@/services/venueService';
import { bookingAttendance } from '@/services/bookingAttendance';

vi.mock('@/services/venueService', async (importOriginal) => ({
  ...(await importOriginal()),
  getManagementVenue: vi.fn(),
  getManagementVenueCourts: vi.fn(),
  getManagementVenues: vi.fn(),
  updateVenueFacilities: vi.fn(),
}));
vi.mock('@/services/sportService', () => ({ getSports: vi.fn().mockResolvedValue({ data: [] }) }));
vi.mock('@/components/batch/BatchImportExportButton', () => ({ default: () => null }));
vi.mock('@/services/bookingAttendance', () => ({
  bookingAttendance: { list: vi.fn(), scan: vi.fn(), update: vi.fn() },
}));
vi.mock('@/admin/components/check-in-camera', () => ({
  default: ({ onCode }) => <button onClick={() => onCode('test-qr')}>Mô phỏng mã QR</button>,
}));
vi.mock('@/services/adminReviewService', async (importOriginal) => ({
  ...(await importOriginal()),
  adminReviewApi: { list: vi.fn() },
}));

beforeEach(() => {
  getManagementVenue.mockResolvedValue({
    data: { id: 1, name: 'Real Marid', ownerUsername: 'owner01', status: 'ACTIVE' },
  });
  getManagementVenueCourts.mockResolvedValue({
    data: { content: [], totalPages: 0, totalElements: 0 },
  });
  bookingAttendance.list.mockResolvedValue([]);
});

afterEach(() => {
  cleanup();
  localStorage.clear();
  vi.clearAllMocks();
});

function setSession(permissions, role = 'STAFF') {
  const claims = { sub: 'staff01', userId: 3, roles: [role], permissions };
  localStorage.setItem('accessToken', 'e30.' + btoa(JSON.stringify(claims)) + '.signature');
}

function mount(permissions, role) {
  setSession(permissions, role);
  render(
    <MemoryRouter initialEntries={['/admin/venues/1']}>
      <Routes>
        <Route path="/admin/venues/:id" element={<VenueDetailPage />} />
      </Routes>
    </MemoryRouter>,
  );
}

it('hides court tabs and their requests when staff can only view the venue', async () => {
  localStorage.setItem(
    'user',
    JSON.stringify({ roles: ['OWNER'], permissions: ['VIEW_COURTS', 'UPDATE_OWN_VENUE'] }),
  );
  mount(['VIEW_VENUES']);
  const tabs = within(await screen.findByRole('tablist'));
  expect(tabs.getAllByRole('tab').map((tab) => tab.textContent)).toEqual(['Tiện ích (0)']);
  expect(screen.queryByRole('link', { name: 'Xem lịch sân' })).toBeNull();
  expect(getManagementVenueCourts).not.toHaveBeenCalled();
});

it('keeps court tabs available to staff with court view access', async () => {
  mount(['VIEW_VENUES', 'VIEW_COURTS', 'UPDATE_OWN_VENUE']);
  const tabs = within(await screen.findByRole('tablist'));
  expect(tabs.getByRole('tab', { name: 'Vận hành sân' })).toBeTruthy();
  expect(tabs.queryByRole('tab', { name: 'Vận hành sân & Check-in' })).toBeNull();
  expect(tabs.getByRole('tab', { name: 'Bảng giá' })).toBeTruthy();
  expect(tabs.queryByRole('tab', { name: 'Nhân viên phụ trách' })).toBeNull();
  expect(tabs.queryByRole('tab', { name: 'Đánh giá' })).toBeNull();
  await screen.findByText('Cơ sở chưa có sân.');
  expect(getManagementVenueCourts).toHaveBeenCalledOnce();
});

it('lets assigned staff with operation permission save facilities on their venue', async () => {
  const { data } = await getManagementVenue();
  updateVenueFacilities.mockResolvedValue({
    data: { ...data, description: '<!--FACILITIES:["Wifi"]-->' },
  });

  mount(['VIEW_VENUES', 'OPERATE_COURTS']);
  const wifi = await screen.findByRole('button', { name: /Wifi/ });
  fireEvent.click(wifi);

  await waitFor(() => expect(wifi.getAttribute('aria-pressed')).toBe('true'));
  expect(updateVenueFacilities).toHaveBeenCalledWith(1, ['Wifi'], expect.any(AbortSignal));
  expect(screen.queryByRole('button', { name: 'Chỉnh sửa cơ sở' })).toBeNull();
});

it('lets assigned staff review a scanned booking before confirming a selected court', async () => {
  const first = {
    id: 11,
    bookingId: 10,
    bookingCode: 'BOOK10',
    customerName: 'Khách A',
    courtId: 1,
    courtName: 'Sân 1',
    day: '2026-12-04',
    startsAt: '2026-12-04T18:00:00',
    endsAt: '2026-12-04T19:00:00',
    status: 'READY',
    action: 'CHECK_IN',
  };
  const second = { ...first, id: 12, courtId: 2, courtName: 'Sân 2' };
  bookingAttendance.scan.mockResolvedValue([first, second]);
  bookingAttendance.update.mockResolvedValue({
    ...second,
    status: 'IN_USE',
    action: 'CHECK_OUT',
    checkedInAt: '2026-12-04T18:00:00',
  });
  mount(['VIEW_VENUES', 'OPERATE_COURTS']);
  fireEvent.click(await screen.findByRole('tab', { name: 'Vận hành sân & Check-in' }));
  fireEvent.click(await screen.findByRole('button', { name: 'Quét QR' }));
  fireEvent.click(screen.getByRole('button', { name: 'Mô phỏng mã QR' }));
  const scan = (await screen.findByRole('heading', { name: 'Booking từ mã QR' })).parentElement
    .parentElement;
  expect(bookingAttendance.update).not.toHaveBeenCalled();
  const row = within(scan).getByText('Sân 2').closest('li');
  fireEvent.click(within(row).getByRole('button', { name: 'Xác nhận check-in' }));
  expect(await within(row).findByText('Đang sử dụng')).toBeTruthy();
  expect(bookingAttendance.update).toHaveBeenCalledWith(1, second);
});

it('loads the current venue reviews when opening the authorized tab', async () => {
  const review = {
    id: 8,
    userId: 4,
    bookingId: 16,
    courtId: 1,
    courtName: 'Sân 1',
    venueId: 1,
    username: 'user01',
    rating: 5,
    comment: 'Sân tốt',
    status: 'HIDDEN',
    createdAt: '2026-12-03T10:00:00',
  };
  adminReviewApi.list.mockResolvedValue({
    content: [review],
    number: 0,
    totalPages: 1,
    totalElements: 1,
    last: true,
  });
  mount(['VIEW_VENUES', 'MODERATE_REVIEWS'], 'ADMIN');
  const tab = await screen.findByRole('tab', { name: 'Đánh giá' });
  expect(adminReviewApi.list).not.toHaveBeenCalled();
  fireEvent.click(tab);
  expect(await screen.findByText('Sân tốt')).toBeTruthy();
  expect(screen.getByText('Đã ẩn')).toBeTruthy();
  expect(adminReviewApi.list).toHaveBeenCalledWith('admin', 0, expect.any(String), 10, {
    venueId: 1,
    signal: expect.any(AbortSignal),
  });
});

it('uses the venue list totals for the venue cards', async () => {
  setSession(['VIEW_VENUES']);
  getManagementVenues.mockResolvedValue({
    data: {
      content: [
        {
          id: 1,
          name: 'Real Marid',
          status: 'ACTIVE',
          reviewCount: 3,
          publicReviewCount: 2,
          averageRating: 4.67,
          totalCourts: 1,
        },
      ],
      totalPages: 1,
      totalElements: 1,
    },
  });
  render(
    <MemoryRouter>
      <VenuesPage />
    </MemoryRouter>,
  );
  expect(await screen.findByText('4,67 · 3 đánh giá')).toBeTruthy();
  expect(screen.getByText('1 sân')).toBeTruthy();
  expect(getManagementVenueCourts).not.toHaveBeenCalled();
});
