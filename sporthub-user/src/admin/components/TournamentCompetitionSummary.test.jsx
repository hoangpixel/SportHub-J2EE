import { beforeEach, afterEach, it, expect, vi } from 'vitest';
import { render, screen, cleanup } from '@testing-library/react';
import Summary from './TournamentCompetitionSummary';
import * as api from '@/services/tournamentResultV2Service';
vi.mock('@/services/tournamentResultV2Service', () => ({
  fixtures: vi.fn(),
  readCompetition: vi.fn(),
  errorMessage: () => 'Không tải được kết quả',
  record: vi.fn(),
  attest: vi.fn(),
}));
beforeEach(() => {
  vi.clearAllMocks();
});
afterEach(cleanup);
it('reads saved competition scores without mounting any mutation form', async () => {
  api.fixtures.mockResolvedValue({ content: [{ id: '900' }] });
  api.readCompetition.mockResolvedValue({
    groups: [],
    matches: [
      {
        matchId: '900',
        homeEntryId: '10',
        awayEntryId: '20',
        homeScore: 2,
        awayScore: 1,
        matchStatus: 'COMPLETED',
      },
    ],
  });
  render(<Summary tournamentId={7} />);
  await screen.findByText('2 : 1');
  expect(api.readCompetition).toHaveBeenCalledWith(7, '900');
  expect(screen.queryByRole('spinbutton')).toBeNull();
  expect(screen.queryByRole('checkbox')).toBeNull();
  expect(screen.queryByRole('button', { name: 'Lưu kết quả trận đấu' })).toBeNull();
  expect(api.record).not.toHaveBeenCalled();
  expect(api.attest).not.toHaveBeenCalled();
});
it('keeps an ungenerated tournament readable without calling competition results', async () => {
  api.fixtures.mockResolvedValue({ content: [] });
  render(<Summary tournamentId={7} />);
  await screen.findByText(/Chưa có trận đấu/);
  expect(api.readCompetition).not.toHaveBeenCalled();
});
