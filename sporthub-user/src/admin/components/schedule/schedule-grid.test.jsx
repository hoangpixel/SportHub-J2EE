vi.mock('@/services/sport-selection', async (importOriginal) => ({
  ...(await importOriginal()),
  requireActiveSport: vi.fn(async () => ({ status: 'ACTIVE' })),
}));

import { beforeEach, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { ScheduleGrid } from './schedule-grid';
import { getCourtAvailability, reserveOperationsCourt } from '@/services/courtService';

vi.mock('@/services/courtService', () => ({
  courtError: () => 'Lỗi kết nối',
  getCourtAvailability: vi.fn(),
  getCourts: vi.fn(async () => ({ data: { content: courts, totalPages: 1 } })),
  getOwnerCourts: vi.fn(),
  reserveOperationsCourt: vi.fn(),
}));
vi.mock('@/services/venueService', () => ({
  getManagementVenues: vi.fn(async () => ({
    data: { content: [{ id: 1, name: 'Cơ sở' }], totalPages: 1 },
  })),
}));
vi.mock('@/services/authz', () => ({ hasPermission: () => true, hasRole: () => false }));
vi.mock('@/components/shared/owner-operations', () => ({
  useOwnerOperations: () => ({ allowed: true }),
}));
vi.mock('./court-configuration-dialog', () => ({ CourtConfigurationDialog: () => null }));
vi.mock('./time-slot-manager', () => ({ TimeSlotManager: () => null }));

const courts = [
  { id: 1, name: 'Sân 1', status: 'AVAILABLE', peakStartTime: '17:00', peakEndTime: '21:00' },
  { id: 2, name: 'Sân 2', status: 'AVAILABLE', peakStartTime: '15:30', peakEndTime: '17:00' },
];
const long = {
  timeSlotId: 90,
  startTime: '15:00:00',
  endTime: '16:30:00',
  price: 240000,
  available: true,
};
const short = [
  { timeSlotId: 30, startTime: '15:00:00', endTime: '15:30:00', price: 50000, available: true },
  { timeSlotId: 31, startTime: '15:30:00', endTime: '16:00:00', price: 60000, available: true },
  { timeSlotId: 32, startTime: '16:00:00', endTime: '16:30:00', price: 60000, available: true },
];

beforeEach(() => {
  vi.clearAllMocks();
  HTMLElement.prototype.scrollTo = vi.fn();
  getCourtAvailability.mockImplementation(async (id) => ({
    data:
      id === 1
        ? [long, ...short.map((slot) => ({ ...slot, price: null, available: false }))]
        : [...short, { ...long, price: null, available: false }],
  }));
  reserveOperationsCourt.mockResolvedValue({ data: { bookingCode: 'SH-test' } });
});

async function openGrid() {
  render(
    <MemoryRouter initialEntries={['/admin/schedule?venueId=1']}>
      <ScheduleGrid />
    </MemoryRouter>,
  );
  fireEvent.change(screen.getByLabelText('Ngày xem lịch'), { target: { value: '2099-11-20' } });
  await screen.findByRole('button', { name: /Sân 1: 15:00–16:30/ });
}

it('renders a 90-minute cell spanning three timeline columns and books its original ID and price once', async () => {
  await openGrid();
  const longButton = screen.getByRole('button', { name: /Sân 1: 15:00–16:30/ });
  expect(longButton.closest('td').colSpan).toBe(3);
  expect(longButton.closest('td').className).not.toContain('venue-hour-evening');
  expect(
    screen.getByRole('button', { name: /Sân 2: 15:30–16:00/ }).closest('td').className,
  ).toContain('venue-hour-evening');
  fireEvent.click(longButton);
  fireEvent.click(screen.getByRole('button', { name: 'Tạo phiếu đặt sân' }));
  const dialog = screen.getByRole('dialog');
  expect(dialog.textContent).toContain('240.000');
  fireEvent.click(within(dialog).getByRole('button', { name: 'Tạo phiếu và giữ sân' }));
  await waitFor(() =>
    expect(reserveOperationsCourt).toHaveBeenCalledWith(
      1,
      expect.objectContaining({
        date: '2099-11-20',
        timeSlotIds: [90],
        expectedTotal: 240000,
      }),
    ),
  );
});

it('dragging across three short cells submits only that court’s contiguous original slots', async () => {
  await openGrid();
  const first = screen.getByRole('button', { name: /Sân 2: 15:00–15:30/ });
  const last = screen.getByRole('button', { name: /Sân 2: 16:00–16:30/ });
  fireEvent(first, new MouseEvent('pointerdown', { button: 0, bubbles: true }));
  fireEvent.pointerOver(last);
  fireEvent.pointerUp(window);
  fireEvent.click(screen.getByRole('button', { name: 'Tạo phiếu đặt sân' }));
  const dialog = screen.getByRole('dialog');
  expect(dialog.textContent).toContain('170.000');
  fireEvent.click(within(dialog).getByRole('button', { name: 'Tạo phiếu và giữ sân' }));
  await waitFor(() =>
    expect(reserveOperationsCourt).toHaveBeenCalledWith(
      2,
      expect.objectContaining({
        timeSlotIds: [30, 31, 32],
        expectedTotal: 170000,
      }),
    ),
  );
});

it('keeps an API failure on its court row and still renders other courts', async () => {
  getCourtAvailability.mockImplementation(async (id) => {
    if (id === 2) throw new Error('offline');
    return { data: [long] };
  });
  await openGrid();
  expect(screen.getByText(/Chưa tải được dữ liệu sân/).closest('td').colSpan).toBe(1);
  expect(screen.queryByText('Chưa có giá')).toBeNull();
  expect(screen.getByRole('button', { name: /Sân 1: 15:00–16:30/ })).toBeTruthy();
});
