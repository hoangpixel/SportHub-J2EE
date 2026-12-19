import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import Panel from './TournamentRegistrationInventory';
import * as api from '@/services/tournamentRegistrationService';
vi.mock('@/services/tournamentRegistrationService', async (original) => ({
  ...(await original()),
  registrationCapabilities: vi.fn(),
  registrationInventory: vi.fn(),
  approveRegistration: vi.fn(),
}));
afterEach(cleanup);
beforeEach(() => vi.resetAllMocks());
const pending = {
  entryId: '7',
  tournamentId: '4',
  teamId: '2',
  ownerUserId: '9',
  ownerName: 'Real owner',
  teamName: 'Real team',
  status: 'PENDING',
  version: 1,
  capturedAt: '2027-01-01T00:00:00Z',
  members: [{ userId: '8', ratingPointsSnapshot: -300, rankTierSnapshot: 'IRON' }],
};
const page = (row) => ({ content: [row], number: 0, totalElements: 1, totalPages: 1 });
it('blocked real capability does not query missing inventory or show an invented pending team', async () => {
  api.registrationCapabilities.mockResolvedValue({
    submitAvailable: false,
    approveAvailable: false,
    inventoryAvailable: false,
  });
  render(<Panel tournamentId={4} />);
  await screen.findByText(/Chưa có runtime đọc/);
  expect(api.registrationInventory).not.toHaveBeenCalled();
  expect(api.approveRegistration).not.toHaveBeenCalled();
  expect(screen.queryByText('Không có đăng ký trên trang này.')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Duyệt đội' })).toBeNull();
});
it('MOCK future read contract displays frozen roster read-only and refreshes after original receipt', async () => {
  api.registrationCapabilities.mockResolvedValue({
    submitAvailable: true,
    approveAvailable: true,
    inventoryAvailable: true,
  });
  api.registrationInventory
    .mockResolvedValueOnce(page(pending))
    .mockResolvedValue(page({ ...pending, status: 'APPROVED', version: 2 }));
  api.approveRegistration.mockResolvedValue({ newStatus: 'APPROVED' });
  render(<Panel tournamentId={4} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Duyệt đội' }));
  await waitFor(() =>
    expect(api.approveRegistration).toHaveBeenCalledWith(4, '7', {
      commandId: expect.any(String),
      expectedVersion: 1,
    }),
  );
  await screen.findByText(/APPROVED/);
  expect(screen.queryByRole('button', { name: 'Duyệt đội' })).toBeNull();
  expect(screen.queryByRole('checkbox')).toBeNull();
});
it('uncertain approval blocks replay and requires fresh inventory plus explicit acknowledgement', async () => {
  api.registrationCapabilities.mockResolvedValue({
    submitAvailable: true,
    approveAvailable: true,
    inventoryAvailable: true,
  });
  api.registrationInventory.mockResolvedValue(page(pending));
  api.approveRegistration.mockRejectedValue(Error('timeout'));
  render(<Panel tournamentId={4} />);
  fireEvent.click(await screen.findByRole('button', { name: 'Duyệt đội' }));
  await screen.findByText(/Kết quả duyệt chưa rõ/);
  expect(screen.getByRole('button', { name: 'Duyệt đội' }).disabled).toBe(true);
  expect(screen.getByRole('button', { name: 'Tôi đã đối chiếu' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại đăng ký' }));
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Tôi đã đối chiếu' }).disabled).toBe(false),
  );
  expect(api.approveRegistration).toHaveBeenCalledTimes(1);
  fireEvent.click(screen.getByRole('button', { name: 'Tôi đã đối chiếu' }));
  expect(screen.getByRole('button', { name: 'Duyệt đội' }).disabled).toBe(false);
});
it('503 is unavailable and never a fake empty inventory', async () => {
  api.registrationCapabilities.mockRejectedValue({ response: { status: 503 } });
  render(<Panel tournamentId={4} />);
  expect((await screen.findByRole('alert')).textContent).toContain('chưa khả dụng');
  expect(screen.queryByText('Không có đăng ký trên trang này.')).toBeNull();
});
