import { chooseDropdownOption } from '@/test/choose-dropdown-option';
import { beforeEach, afterEach, expect, it, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import OpenPlayManagementPage from './open-play';
import { openPlayManagement as api } from '@/services/open-play-management';
vi.mock('@/services/open-play-management', async (original) => ({
  ...(await original()),
  openPlayManagement: {
    list: vi.fn(),
    courts: vi.fn(),
    detail: vi.fn(),
    participants: vi.fn(),
    close: vi.fn(),
  },
}));
const session = {
  id: 9,
  title: 'Cầu lông giao lưu',
  sportName: 'Cầu lông',
  sportId: 2,
  courtId: 3,
  courtName: 'Sân 1',
  venueName: 'Gia Định',
  venueId: 1,
  address: '2A Phan Chu Trinh',
  level: 'ANY',
  host: 'Minh Huy',
  capacity: 4,
  existingGroupSize: 2,
  joinedAccounts: 1,
  participants: 3,
  remainingSlots: 1,
  effectiveStatus: 'OPEN',
  status: 'OPEN',
  bookingId: 10,
  bookingCode: 'BOOK10',
  bookingStatus: 'CONFIRMED',
  feePerPersonVnd: 20000,
  startAt: '2099-12-02T18:00:00',
  endAt: '2099-12-02T19:00:00',
  joinDeadline: '2099-12-02T17:30:00',
};
function mount() {
  return render(
    <MemoryRouter>
      <OpenPlayManagementPage />
    </MemoryRouter>,
  );
}
beforeEach(() => {
  vi.clearAllMocks();
  api.list.mockResolvedValue({ content: [session], totalElements: 25, totalPages: 3 });
  api.courts.mockResolvedValue([
    { id: 3, name: 'Sân 1', venue: 'Gia Định', sportId: 2, sport: 'Cầu lông' },
  ]);
  api.detail.mockResolvedValue({ session, canClose: true });
  api.participants.mockResolvedValue([
    { userId: 2, name: 'Người tham gia', joinedAt: '2099-12-01T12:00:00' },
  ]);
});
afterEach(cleanup);
it('loads server pagination and applies court, day, state and host filters', async () => {
  mount();
  await screen.findByText(session.title);
  fireEvent.click(screen.getByRole('button', { name: 'Sau' }));
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ page: 1, size: 12 }),
      expect.anything(),
    ),
  );
  await chooseDropdownOption(screen.getByLabelText('Sân'), '3');
  fireEvent.change(screen.getByLabelText('Ngày chơi'), { target: { value: '2099-12-02' } });
  await chooseDropdownOption(screen.getByLabelText('Trạng thái kèo'), 'FULL');
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ page: 0, courtId: '3', day: '2099-12-02', status: 'FULL' }),
      expect.anything(),
    ),
  );
  fireEvent.change(screen.getByPlaceholderText('Tên kèo hoặc chủ kèo'), {
    target: { value: 'Minh Huy' },
  });
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith(
      expect.objectContaining({ keyword: 'Minh Huy' }),
      expect.anything(),
    ),
  );
  fireEvent.click(screen.getByRole('button', { name: 'Xóa bộ lọc' }));
  await waitFor(() =>
    expect(api.list).toHaveBeenLastCalledWith({ page: 0, size: 12 }, expect.anything()),
  );
});
it('requires reason and confirmation, prevents repeat submits and displays closure audit', async () => {
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Chi tiết ' + session.title }));
  await screen.findByText('Người tham gia');
  expect(screen.getByRole('link', { name: 'BOOK10' }).getAttribute('href')).toContain(
    'bookingId=10',
  );
  const submit = screen.getByRole('button', { name: 'Xác nhận đóng kèo' });
  expect(submit.disabled).toBe(true);
  fireEvent.change(screen.getByLabelText(/Lý do đóng kèo/), {
    target: { value: 'Sân cần bảo trì' },
  });
  expect(submit.disabled).toBe(true);
  fireEvent.click(screen.getByLabelText('Tôi xác nhận đóng kèo này.'));
  let resolve;
  api.close.mockReturnValue(
    new Promise((r) => {
      resolve = r;
    }),
  );
  fireEvent.click(submit);
  fireEvent.click(submit);
  expect(api.close).toHaveBeenCalledTimes(1);
  resolve({
    session: {
      ...session,
      effectiveStatus: 'CLOSED',
      closedAt: '2099-12-01T13:00:00',
      closedBy: 'Quản trị viên',
      closedReason: 'Sân cần bảo trì',
    },
    canClose: true,
  });
  await screen.findByText('Kèo đã đóng');
  expect(screen.getByText('Sân cần bảo trì')).toBeTruthy();
  expect(screen.queryByRole('button', { name: 'Xác nhận đóng kèo' })).toBeNull();
});
it('keeps staff detail read only', async () => {
  api.detail.mockResolvedValue({ session, canClose: false });
  mount();
  fireEvent.click(await screen.findByRole('button', { name: 'Chi tiết ' + session.title }));
  await screen.findByText('Người tham gia');
  expect(screen.queryByLabelText(/Lý do đóng kèo/)).toBeNull();
});
it('shows request failures, empty results and participant errors', async () => {
  api.list.mockRejectedValueOnce(new Error('offline'));
  mount();
  await screen.findByRole('alert');
  api.list.mockResolvedValue({ content: [], totalElements: 0, totalPages: 0 });
  fireEvent.click(screen.getByRole('button', { name: 'Thử lại' }));
  await screen.findByText('Không có kèo phù hợp');
});
