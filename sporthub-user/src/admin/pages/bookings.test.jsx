import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import Page from './venue-bookings';
import api from '@/config/axiosClient';
vi.mock('@/config/axiosClient', () => ({ default: { get: vi.fn() } }));
vi.mock('@/services/authz', async (original) => ({ ...(await original()), hasRole: () => true }));
const row = {
  bookingId: 10,
  bookingCode: 'BOOK10',
  courtId: 1,
  courtName: 'Sân Pickleball 1',
  venueName: 'Phú Thọ',
  day: '2026-12-07',
  customerName: 'Huy Lê',
  status: 'CONFIRMED',
  durationMinutes: 120,
  ranges: [{ start: '18:00:00', end: '20:00:00' }],
  slots: [
    { id: 1, start: '18:00:00', end: '18:30:00', price: 50000 },
    { id: 2, start: '18:30:00', end: '19:00:00', price: 50000 },
    { id: 3, start: '19:00:00', end: '19:30:00', price: 50000 },
    { id: 4, start: '19:30:00', end: '20:00:00', price: 50000 },
  ],
  courtSubtotal: 200000,
  bookingSubtotal: 200000,
  discountAmount: 0,
  totalAmount: 200000,
  note: 'Giao lưu',
};
let response;
beforeEach(() => {
  vi.resetAllMocks();
  response = { content: [row], totalElements: 13, totalPages: 2 };
  api.get.mockImplementation(async (url) => {
    if (url === '/venues')
      return { data: { content: [{ id: 1, name: 'Phú Thọ' }], totalPages: 1 } };
    if (url.endsWith('/booking-courts')) return { data: [{ id: 1, name: 'Sân Pickleball 1' }] };
    if (url.endsWith('/bookings')) return { data: response };
    throw Error(url);
  });
});
afterEach(cleanup);
function mount(path = '/admin/bookings') {
  return render(
    <MemoryRouter initialEntries={[path]}>
      <Page />
    </MemoryRouter>,
  );
}
it('one compact row opens slot prices in a centered detail dialog on demand', async () => {
  mount();
  await screen.findByText('18:00–20:00');
  expect(screen.getByText('2 giờ · 4 khung giờ')).toBeTruthy();
  expect(within(screen.getByRole('table')).getByText('Đã xác nhận')).toBeTruthy();
  expect(screen.queryByText('18:00–18:30')).toBeNull();
  fireEvent.click(
    screen.getByRole('button', { name: 'Chi tiết BOOK10 Sân Pickleball 1 07/12/2026' }),
  );
  const dialog = await screen.findByRole('dialog', { name: 'Chi tiết đặt sân · BOOK10' });
  expect(within(dialog).getByText('18:00–18:30')).toBeTruthy();
  expect(within(dialog).getByText('Tổng tiền cả lượt đặt')).toBeTruthy();
  expect(dialog.querySelector('[data-slot=modal-scroll-body]')).not.toBeNull();
  fireEvent.click(within(dialog).getByRole('button', { name: 'Đóng chi tiết' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(screen.queryByText('18:00–18:30')).toBeNull();
});
it('server paging and filters use the grouped endpoint', async () => {
  mount();
  await screen.findByText('18:00–20:00');
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() =>
    expect(api.get).toHaveBeenCalledWith(
      '/operations/venues/bookings',
      expect.objectContaining({ params: expect.objectContaining({ page: 1, size: 12 }) }),
    ),
  );
  await chooseDropdownOption(screen.getByLabelText('Trạng thái'), 'PENDING');
  await waitFor(() =>
    expect(api.get).toHaveBeenCalledWith(
      '/operations/venues/bookings',
      expect.objectContaining({ params: expect.objectContaining({ page: 0, status: 'PENDING' }) }),
    ),
  );
});
it('disjoint intervals remain distinct and linked booking is preserved until cleared', async () => {
  response = {
    ...response,
    content: [
      {
        ...row,
        ranges: [
          { start: '18:00:00', end: '19:00:00' },
          { start: '20:00:00', end: '21:00:00' },
        ],
      },
    ],
  };
  mount('/admin/bookings?venueId=1&bookingId=10');
  await screen.findByText('18:00–19:00');
  expect(screen.getByText('20:00–21:00')).toBeTruthy();
  expect(screen.queryByText('18:00–21:00')).toBeNull();
  expect(api.get).toHaveBeenCalledWith(
    '/operations/venues/1/bookings',
    expect.objectContaining({ params: expect.objectContaining({ bookingId: '10' }) }),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Xem tất cả lượt đặt' }));
  await waitFor(() =>
    expect(screen.queryByText('Đang xem lượt đặt liên quan từ trang quản lý.')).toBeNull(),
  );
});
it('shows a useful empty state', async () => {
  response = { content: [], totalElements: 0, totalPages: 0 };
  mount();
  await screen.findByText('Không có lượt đặt phù hợp');
});

it('opens details from the booking code and closes on Escape', async () => {
  mount();
  await screen.findByText('18:00–20:00');
  fireEvent.click(screen.getByRole('button', { name: 'BOOK10', exact: true }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByText('Giao lưu')).toBeTruthy();
  expect(within(dialog).getByText('Huy Lê')).toBeTruthy();
  fireEvent.keyDown(dialog, { key: 'Escape', code: 'Escape' });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(
    screen.getByRole('button', { name: 'Chi tiết BOOK10 Sân Pickleball 1 07/12/2026' }),
  ).toBeTruthy();
});

it('starts in all venues and restores that view after selecting an empty venue', async () => {
  mount();
  await screen.findByText('18:00–20:00');
  expect(screen.getByLabelText('Cơ sở').dataset.value).toBe('');
  expect(within(screen.getByRole('table')).getByText('Phú Thọ')).toBeTruthy();
  const all = response;
  response = { content: [], totalElements: 0, totalPages: 0 };
  await chooseDropdownOption(screen.getByLabelText('Cơ sở'), '1');
  await screen.findByText('Không có lượt đặt phù hợp');
  expect(api.get).toHaveBeenCalledWith('/operations/venues/1/bookings', expect.anything());
  response = all;
  fireEvent.click(screen.getByRole('button', { name: 'Xem tất cả cơ sở' }));
  await screen.findByText('18:00–20:00');
  expect(screen.getByLabelText('Cơ sở').dataset.value).toBe('');
});
