import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, within } from '@testing-library/react';
import { Bracket } from './bracket';
import { savedStart } from '@/test/fixtures/tournamentStart';
import { getStructure } from '@/services/tournamentStartService';
import { fixtures, readCompetition } from '@/services/tournamentResultV2Service';
import { getCompetition } from '@/services/tournamentCompetitionService';
vi.mock('@/services/tournamentStartService', () => ({ getStructure: vi.fn() }));
vi.mock('@/services/tournamentCompetitionService', () => ({
  getCompetition: vi.fn().mockResolvedValue({ entries: [] }),
}));
vi.mock('@/services/tournamentResultV2Service', () => ({
  fixtures: vi.fn(),
  readCompetition: vi.fn(),
}));
function response() {
  const saved = savedStart();
  return {
    tournamentId: '7',
    startCommandId: saved.commandId,
    generationFingerprint: saved.generationFingerprint,
    matches: saved.fixtures.map((f, index) => ({
      matchId: f.id,
      homeEntryId: saved.sources[index * 2].entryId,
      awayEntryId: saved.sources[index * 2 + 1].entryId,
      homeScore: index === 0 ? 11 : null,
      awayScore: index === 0 ? 7 : null,
      winnerEntryId: index === 0 ? saved.sources[0].entryId : null,
      matchStatus: index === 0 ? 'COMPLETED' : 'CREATED',
    })),
  };
}
function metadata() {
  const saved = savedStart();
  return saved.fixtures.map((f, index) => ({
    id: f.id,
    team1TournamentTeamId: saved.sources[index * 2].entryId,
    team2TournamentTeamId: saved.sources[index * 2 + 1].entryId,
    team1Name: 'Đội thật ' + saved.sources[index * 2].entryId,
    team2Name: 'Đội thật ' + saved.sources[index * 2 + 1].entryId,
    courtName: 'Sân từ API',
    scheduledStartAt: '2026-12-02T10:00:00',
  }));
}
beforeEach(() => {
  vi.resetAllMocks();
  getCompetition.mockResolvedValue({ entries: [] });
  getStructure.mockResolvedValue(savedStart());
  readCompetition.mockResolvedValue(response());
  fixtures.mockResolvedValue({ content: metadata(), totalElements: 3, totalPages: 1 });
});
afterEach(cleanup);
it('renders persisted teams and completed scores from matching generation evidence', async () => {
  render(<Bracket tournamentId={7} />);
  await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
  const match = within(screen.getByRole('article', { name: 'Đội thật 102 – Đội thật 103' }));
  expect(match.getByText('Đội thật 102')).toBeTruthy();
  expect(match.getByText('11')).toBeTruthy();
  expect(match.getByText('Kết thúc')).toBeTruthy();
  expect(match.getByText(/Sân từ API/)).toBeTruthy();
  expect(readCompetition).toHaveBeenCalledWith(7, '2001');
});
it.each([['5', 'Sân từ lịch công khai'], ['8', 'Sân #5']])(
  'uses the public court name only when the match and court IDs agree (%s)',
  async (publicCourtId, expected) => {
    const content = metadata().map((row) => ({ ...row, courtName: undefined, courtId: 5 }));
    fixtures.mockResolvedValue({ content, totalElements: 3, totalPages: 1 });
    getCompetition.mockResolvedValue({
      entries: [],
      rounds: [{ matches: [{ id: content[0].id, courtId: publicCourtId, courtName: 'Sân từ lịch công khai' }] }],
    });
    render(<Bracket tournamentId={7} />);
    const match = await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
    expect(within(match).getByText(expected, { exact: true })).toBeTruthy();
  },
);
it('rejects scores that belong to a different immutable start generation', async () => {
  readCompetition.mockResolvedValue({ ...response(), generationFingerprint: 'C'.repeat(64) });
  render(<Bracket tournamentId={7} />);
  expect((await screen.findByRole('alert')).textContent).toContain('không đồng nhất');
  expect(screen.queryByRole('article')).toBeNull();
});
it('clears stale score cards when a later authoritative refresh fails', async () => {
  render(<Bracket tournamentId={7} />);
  await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
  readCompetition.mockRejectedValueOnce({ response: { status: 503 } });
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại sơ đồ' }));
  expect((await screen.findByRole('alert')).textContent).toContain('chưa sẵn sàng');
  expect(screen.queryByRole('article')).toBeNull();
});
it('uses an already verified structure without loading it again', async () => {
  render(<Bracket tournamentId={7} structure={savedStart()} />);
  await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
  expect(getStructure).not.toHaveBeenCalled();
});

it('reuses embedded verified results and fetches fresh data on explicit refresh', async () => {
  const saved = savedStart(),
    base = response();
  saved.competition = {
    protocol: 'TOURNAMENT_RESULT_V1',
    tournamentId: '7',
    startCommandId: saved.commandId,
    generationFingerprint: saved.generationFingerprint,
    groups: [],
    matches: base.matches.map((m, i) => ({
      ...m,
      fixture: i + 1,
      round: i + 1,
      group: null,
      bronze: false,
      loserEntryId: i === 0 ? m.awayEntryId : null,
      version: '1',
      lastCommandId: null,
      canRecord: false,
    })),
  };
  render(<Bracket tournamentId={7} structure={saved} />);
  await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
  expect(readCompetition).not.toHaveBeenCalled();
  fireEvent.click(screen.getByRole('button', { name: 'Tải lại sơ đồ' }));
  await screen.findByRole('article', { name: 'Đội thật 102 – Đội thật 103' });
  expect(getStructure).toHaveBeenCalledWith(7);
  expect(readCompetition).toHaveBeenCalledOnce();
});
