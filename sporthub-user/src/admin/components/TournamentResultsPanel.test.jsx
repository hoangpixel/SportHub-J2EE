import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, fireEvent, waitFor, cleanup } from '@testing-library/react';
import Panel from './TournamentResultsPanel';
import * as api from '@/services/tournamentResultsService';
import { resultView, scoredView, resultCommand } from '@/test/fixtures/tournamentResults';
vi.mock('@/services/tournamentResultsService', () => ({
  capabilities: vi.fn(),
  readResults: vi.fn(),
  recordResult: vi.fn(),
  resultError: vi.fn(() => 'Outcome unknown. Do not resend.'),
  uncertain: vi.fn(() => true),
}));
beforeEach(() => {
  vi.resetAllMocks();
  sessionStorage.clear();
  api.capabilities.mockResolvedValue({ writable: false });
  api.readResults.mockRejectedValue({ response: { status: 503 } });
  api.resultError.mockReturnValue('Storage unavailable. Do not resend.');
  api.uncertain.mockReturnValue(true);
});
afterEach(() => {
  cleanup();
  sessionStorage.clear();
  vi.restoreAllMocks();
});
it('default is read-only and cannot invent a result or send a mutation', async () => {
  render(<Panel tournamentId="7" />);
  await waitFor(() => expect(api.readResults).toHaveBeenCalledTimes(1));
  expect(screen.getByRole('button', { name: 'Nh\u1eadp t\u1ef7 s\u1ed1' }).disabled).toBe(true);
  expect(screen.queryByRole('table')).toBeNull();
  expect(api.recordResult).not.toHaveBeenCalled();
});
it('MOCK persisted response: real match IDs, group rows and result survive refresh', async () => {
  api.readResults.mockResolvedValue(scoredView());
  const view = render(<Panel tournamentId="7" />);
  await screen.findByText('2 : 1');
  expect(screen.getByText('#1001 / 1')).toBeTruthy();
  expect(screen.getByText(/Incomplete/)).toBeTruthy();
  view.unmount();
  render(<Panel tournamentId="7" />);
  await screen.findByText('2 : 1');
  expect(api.recordResult).not.toHaveBeenCalled();
});
async function open() {
  api.capabilities.mockResolvedValue({ writable: true });
  api.readResults.mockResolvedValue(resultView());
  render(<Panel tournamentId="7" />);
  await waitFor(() =>
    expect(screen.getAllByRole('button', { name: 'Nh\u1eadp t\u1ef7 s\u1ed1' })[0].disabled).toBe(
      false,
    ),
  );
  fireEvent.click(screen.getAllByRole('button', { name: 'Nh\u1eadp t\u1ef7 s\u1ed1' })[0]);
  fireEvent.change(screen.getByLabelText('Home score'), { target: { value: '2' } });
  fireEvent.change(screen.getByLabelText('Away score'), { target: { value: '1' } });
  vi.spyOn(crypto, 'randomUUID').mockReturnValue(resultCommand);
}
it('MOCK commit contract: POST then authoritative GET; no optimistic score', async () => {
  await open();
  api.recordResult.mockResolvedValue({ commandId: resultCommand });
  api.readResults.mockResolvedValue(scoredView());
  fireEvent.click(screen.getByRole('button', { name: 'L\u01b0u k\u1ebft qu\u1ea3' }));
  await screen.findByText('2 : 1');
  expect(api.recordResult).toHaveBeenCalledTimes(1);
  expect(api.readResults).toHaveBeenCalledTimes(2);
  expect(sessionStorage.length).toBe(0);
});
it('unknown outcome locks double submit and survives remount without replay', async () => {
  await open();
  api.recordResult.mockRejectedValue(Error('timeout'));
  fireEvent.click(screen.getByRole('button', { name: 'L\u01b0u k\u1ebft qu\u1ea3' }));
  await screen.findByRole('alert');
  expect(screen.getByRole('button', { name: 'L\u01b0u k\u1ebft qu\u1ea3' }).disabled).toBe(true);
  fireEvent.click(screen.getByRole('button', { name: 'L\u01b0u k\u1ebft qu\u1ea3' }));
  expect(api.recordResult).toHaveBeenCalledTimes(1);
  cleanup();
  render(<Panel tournamentId="7" />);
  await waitFor(() => expect(api.readResults).toHaveBeenCalledTimes(2));
  expect(
    screen.getAllByRole('button', { name: 'Nh\u1eadp t\u1ef7 s\u1ed1' }).every((b) => b.disabled),
  ).toBe(true);
  expect(api.recordResult).toHaveBeenCalledTimes(1);
});
