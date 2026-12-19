vi.mock('@/services/authz', () => ({
  hasPermission: () => true,
  getAuthClaims: () => ({ userId: 1 }),
}));
import { beforeEach, expect, it, vi } from 'vitest';
import { render, screen, waitFor, fireEvent } from '@testing-library/react';
import RegistrationWorkflowV2 from './RegistrationWorkflowV2';
import RegistrationNominationV2 from '@/user/components/RegistrationNominationV2';
import * as api from '@/services/seasonRegistrationV2';
vi.mock('@/services/seasonRegistrationV2', () => ({
  capabilities: vi.fn(),
  registrationInventory: vi.fn(),
  seasonList: vi.fn(),
  seasonMutation: vi.fn(),
  reviewRegistration: vi.fn(),
  submitNomination: vi.fn(),
  ownRegistration: vi.fn(),
  approvalPreview: vi.fn(),
  closeTournamentRegistration: vi.fn(),
  workflowUnknown: (e) => !e?.response,
  workflowError: () => 'Runtime chưa được phê duyệt',
}));
beforeEach(() => {
  sessionStorage.clear();
  vi.resetAllMocks();
  api.capabilities.mockResolvedValue({ available: false, protocol: 'SEASON_REGISTRATION_V2' });
});
it('admin unavailable inventory is not a fake empty page', async () => {
  render(<RegistrationWorkflowV2 tournamentId="7" />);
  await screen.findByText('Chức năng đăng ký và duyệt đội hiện chưa khả dụng.');
  await waitFor(() => expect(api.capabilities).toHaveBeenCalledTimes(1));
  expect(api.registrationInventory).not.toHaveBeenCalled();
  expect(api.reviewRegistration).not.toHaveBeenCalled();
  expect(screen.queryByText(/Chưa có đăng ký trong bộ lọc/)).toBeNull();
});
it('user nomination remains disabled until genuine runtime approval', async () => {
  render(<RegistrationNominationV2 tournamentId="7" teamId="4" memberUserIds={['8']} />);
  await screen.findByText('Runtime V2 chưa được duyệt. Chưa thể gửi đăng ký.');
  expect(screen.getByRole('button', { name: 'Gửi đề cử' }).disabled).toBe(true);
  expect(api.submitNomination).not.toHaveBeenCalled();
});

it('MOCK contract: unavailable approval never claims saved roster or repeats write', async () => {
  api.capabilities.mockResolvedValue({ available: true });
  api.registrationInventory.mockResolvedValue({
    tournamentId: '7',
    seasonId: '9',
    pending: '1',
    approved: '0',
    rejected: '0',
    maximum: '3',
    closed: false,
    closeVersion: '1',
    readyForStart: false,
    content: [
      {
        id: '3',
        teamId: '4',
        status: 'PENDING',
        version: '1',
        nominatedUserIds: ['8'],
        nominatedPlayers: [{ userId: '8', fullName: 'Nguyễn Văn An' }],
        teamName: 'Đội Sao Mai',
        frozenPlayers: [],
      },
    ],
    total: '1',
  });
  api.approvalPreview.mockResolvedValue({
    ranked: false,
    seasonId: '9',
    proposedPlayers: [{ userId: '8', generation: '1', ranked: false }],
  });
  api.reviewRegistration.mockRejectedValue({ response: { status: 503 } });
  render(<RegistrationWorkflowV2 tournamentId="7" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem và duyệt' }));
  await screen.findByText(/Nguyễn Văn An/);
  fireEvent.click(screen.getByRole('button', { name: 'Duyệt đội' }));
  await screen.findByRole('alert');
  expect(api.reviewRegistration).toHaveBeenCalledTimes(1);
  expect(api.registrationInventory).toHaveBeenCalledTimes(1);
  expect(screen.queryByText(/Roster đã đóng băng/)).toBeNull();
});
it('MOCK transport: APPROVE requires preview and only renders frozen players returned by reload', async () => {
  api.capabilities.mockResolvedValue({ available: true });
  const entry = {
    id: '3',
    teamId: '4',
    status: 'PENDING',
    version: '1',
    nominatedUserIds: ['8'],
    nominatedPlayers: [{ userId: '8', fullName: 'Nguyễn Văn An' }],
    teamName: 'Đội Sao Mai',
    frozenPlayers: [],
  };
  let saved = false;
  api.registrationInventory.mockImplementation(async () => ({
    seasonId: '9',
    pending: saved ? '0' : '1',
    approved: saved ? '1' : '0',
    maximum: '3',
    rejected: '0',
    closed: false,
    closeVersion: '1',
    content: [
      saved
        ? { ...entry, status: 'APPROVED', version: '2', frozenPlayers: [{ userId: '8' }] }
        : entry,
    ],
    total: '1',
  }));
  api.approvalPreview.mockResolvedValue({
    ranked: false,
    seasonId: '9',
    proposedPlayers: [{ userId: '8', generation: '1', ranked: false }],
  });
  api.reviewRegistration.mockImplementation(async () => {
    saved = true;
    return {};
  });
  render(<RegistrationWorkflowV2 tournamentId="7" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Xem và duyệt' }));
  await screen.findByText(/Nguyễn Văn An/);
  expect(screen.queryByText(/Roster đã đóng băng/)).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Duyệt đội' }));
  await screen.findByText('Đội hình đã chốt');
  expect(api.approvalPreview).toHaveBeenCalledWith('7', entry);
  expect(api.reviewRegistration).toHaveBeenCalledExactlyOnceWith(
    '7',
    entry,
    'APPROVE',
    expect.any(String),
    '',
  );
  expect(api.registrationInventory).toHaveBeenCalledTimes(2);
});
it('MOCK transport: CLOSE uses binding closeVersion and confirms persisted closed state through GET', async () => {
  api.capabilities.mockResolvedValue({ available: true });
  let closed = false;
  api.registrationInventory.mockImplementation(async () => ({
    seasonId: '9',
    pending: '0',
    approved: '1',
    maximum: '3',
    rejected: '0',
    closed,
    closeVersion: closed ? '2' : '1',
    content: [],
    total: '0',
  }));
  api.closeTournamentRegistration.mockImplementation(async () => {
    closed = true;
    return {};
  });
  render(<RegistrationWorkflowV2 tournamentId="7" />);
  fireEvent.click(await screen.findByRole('button', { name: 'Đóng đăng ký mới' }));
  fireEvent.click(screen.getByRole('button', { name: 'Xác nhận' }));
  await screen.findByText(/Đã đóng đăng ký/);
  expect(api.closeTournamentRegistration).toHaveBeenCalledExactlyOnceWith(
    '7',
    '1',
    expect.any(String),
  );
  expect(api.registrationInventory).toHaveBeenCalledTimes(2);
  expect(api.reviewRegistration).not.toHaveBeenCalled();
});
