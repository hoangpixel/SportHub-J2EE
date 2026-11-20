import { beforeEach, it, expect, vi } from 'vitest';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { StaffMatchControl } from './matches';
import { getMatchRoster, startMatch, recordMatchResult } from '@/services/matchService';
vi.mock('@/services/matchService', () => ({ getMatchRoster: vi.fn(), startMatch: vi.fn(), recordMatchResult: vi.fn(), getStaffMatches: vi.fn() }));
const match = { id: 10, status: 'SCHEDULED', team1TournamentTeamId: 1, team2TournamentTeamId: 2, team1Name: 'A', team2Name: 'B' };
beforeEach(() => { vi.resetAllMocks(); startMatch.mockResolvedValue({}); recordMatchResult.mockResolvedValue({}); getMatchRoster.mockImplementation(id => Promise.resolve({ data: id === 1 ? [11, 12] : [21] })); });
it('starts only when staff explicitly clicks', async () => {
  const saved = vi.fn(); render(<StaffMatchControl match={match} onSaved={saved} />);
  expect(startMatch).not.toHaveBeenCalled();
  await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu trận' }));
  await waitFor(() => expect(startMatch).toHaveBeenCalledWith(10)); expect(saved).toHaveBeenCalled();
});
it('submits scores and only selected actual players', async () => {
  const user = userEvent.setup(); render(<StaffMatchControl match={{ ...match, status: 'IN_PROGRESS' }} onSaved={vi.fn()} />);
  await screen.findByText('Người chơi #11');
  await user.type(screen.getByLabelText('Tỷ số đội 1'), '11'); await user.type(screen.getByLabelText('Tỷ số đội 2'), '7');
  await user.click(screen.getByLabelText('Người chơi #11')); await user.click(screen.getByLabelText('Người chơi #21'));
  await user.click(screen.getByRole('button', { name: 'Xác nhận kết quả' }));
  await waitFor(() => expect(recordMatchResult).toHaveBeenCalledWith(10, { team1Score: 11, team2Score: 7, team1PlayerIds: [11], team2PlayerIds: [21] }));
});
it('shows a server conflict and keeps the form available for correction', async () => {
  startMatch.mockRejectedValue({ response: { data: { message: 'Match already started' } } });
  render(<StaffMatchControl match={match} onSaved={vi.fn()} />); await userEvent.click(screen.getByRole('button', { name: 'Bắt đầu trận' }));
  expect((await screen.findByRole('alert')).textContent).toBe('Match already started');
});
