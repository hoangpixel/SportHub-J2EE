import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import Guests from './OpenPlayDirectGuests';
import { openPlayManagement as api } from '@/services/open-play-management';
vi.mock('@/services/open-play-management', () => ({
  openPlayManagement: { guests: vi.fn(), addGuest: vi.fn(), removeGuest: vi.fn() },
}));
const session = { id: 9, canJoin: true, canLeave: true, remainingSlots: 1 };
const guest = {
  id: 1,
  commandId: 'saved',
  name: 'Nguyễn Văn An',
  phone: '0901234567',
  notes: 'Liên hệ tại sân',
  addedByName: 'Nhân viên',
  addedAt: '2099-01-01T10:00:00',
  removedAt: null,
};
let rows, onUpdated;
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  rows = [];
  onUpdated = vi.fn().mockResolvedValue();
  api.guests.mockImplementation(async () => rows);
  api.addGuest.mockImplementation(async (id, input) => {
    rows = [{ ...guest, commandId: input.commandId }];
    return rows[0];
  });
  api.removeGuest.mockImplementation(async () => {
    rows = [
      {
        ...guest,
        removedAt: '2099-01-01T11:00:00',
        removedByName: 'Nhân viên',
        removalReason: 'Khách đổi lịch',
      },
    ];
    return rows[0];
  });
});
afterEach(() => {
  cleanup();
  sessionStorage.clear();
});
async function openForm() {
  render(<Guests session={session} onUpdated={onUpdated} />);
  const button = await screen.findByRole('button', { name: 'Thêm khách trực tiếp' });
  await waitFor(() => expect(button.disabled).toBe(false));
  fireEvent.click(button);
}
function fill() {
  fireEvent.change(screen.getByLabelText('Họ tên khách'), { target: { value: guest.name } });
  fireEvent.change(screen.getByLabelText('Số điện thoại'), { target: { value: guest.phone } });
  fireEvent.click(screen.getByRole('checkbox'));
}
it('requires existing-group confirmation, submits once and displays contact and audit', async () => {
  await openForm();
  expect(screen.getByRole('button', { name: 'Xác nhận thêm khách' }).disabled).toBe(true);
  fill();
  const button = screen.getByRole('button', { name: 'Xác nhận thêm khách' });
  fireEvent.click(button);
  fireEvent.click(button);
  await screen.findByText('Đã thêm khách trực tiếp.');
  expect(api.addGuest).toHaveBeenCalledExactlyOnceWith(
    9,
    expect.objectContaining({
      commandId: expect.any(String),
      name: guest.name,
      phone: guest.phone,
      notes: null,
    }),
  );
  expect(screen.getByRole('link', { name: guest.phone }).getAttribute('href')).toBe(
    'tel:' + guest.phone,
  );
  expect(screen.getByText(/Thêm bởi Nhân viên/)).toBeTruthy();
  expect(onUpdated).toHaveBeenCalledTimes(1);
  expect(sessionStorage.length).toBe(0);
});
it('full or closed session blocks adding guests', async () => {
  render(
    <Guests session={{ ...session, canJoin: false, remainingSlots: 0 }} onUpdated={onUpdated} />,
  );
  await screen.findByText('Chưa có khách trực tiếp.');
  expect(screen.getByRole('button', { name: 'Thêm khách trực tiếp' }).disabled).toBe(true);
  expect(screen.getByText('Kèo đã đủ người. Không thể thêm khách.')).toBeTruthy();
});
it('removal requires reason and retains contact in history', async () => {
  rows = [guest];
  render(<Guests session={session} onUpdated={onUpdated} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Gỡ khách ' + guest.name }));
  const button = screen.getByRole('button', { name: 'Xác nhận gỡ khách' });
  expect(button.disabled).toBe(true);
  fireEvent.change(screen.getByLabelText('Lý do gỡ khách'), {
    target: { value: 'Khách đổi lịch' },
  });
  fireEvent.click(button);
  await screen.findByText('Đã gỡ khách và giải phóng một suất.');
  expect(api.removeGuest).toHaveBeenCalledExactlyOnceWith(9, 1, 'Khách đổi lịch');
  expect(screen.getByText('Khách đổi lịch')).toBeTruthy();
  expect(screen.getByText(/Lịch sử khách đã gỡ/)).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Gỡ khách ' + guest.name })).toBeNull();
});
it('unknown result persists marker and read-only reconciliation never replays POST', async () => {
  api.addGuest.mockRejectedValue(Error('timeout'));
  await openForm();
  fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận thêm khách' }));
  await screen.findByText(/Đang chờ đối chiếu thao tác trước/);
  expect(sessionStorage.length).toBe(1);
  fireEvent.click(screen.getByRole('button', { name: 'Cập nhật danh sách khách' }));
  await waitFor(() => expect(api.guests).toHaveBeenCalledTimes(2));
  expect(api.addGuest).toHaveBeenCalledTimes(1);
  expect(screen.getByRole('button', { name: 'Xác nhận thêm khách' }).disabled).toBe(true);
});
it('server validation or scope errors appear beside the form', async () => {
  api.addGuest.mockRejectedValue({
    response: { status: 409, data: { message: 'Kèo đã đủ người.' } },
  });
  await openForm();
  fill();
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận thêm khách' }));
  await screen.findByText('Kèo đã đủ người.');
  expect(sessionStorage.length).toBe(0);
  expect(screen.queryByText('Đã thêm khách trực tiếp.')).toBeNull();
});
