vi.mock('@/services/tournamentCompetitionService', () => ({
  getCompetition: vi.fn().mockRejectedValue({ response: { status: 503 } }),
  competitionError: () => 'READ_UNAVAILABLE',
}));
import { afterEach, expect, it, vi } from 'vitest';
import { cleanup, render, screen, fireEvent, act } from '@testing-library/react';
import { Bracket } from '@/admin/components/tournaments/bracket';
import TournamentResultsView, {
  championOf,
  CompetitionPresentation,
} from './TournamentResultsView';
import { ChampionCelebration } from './ChampionCelebration';
afterEach(() => {
  cleanup();
  vi.useRealTimers();
  sessionStorage.clear();
});
const final = {
  id: '9007199254740999',
  isFinal: true,
  status: 'COMPLETED',
  homeEntryId: '101',
  awayEntryId: '102',
  winnerEntryId: '102',
  team1Id: '901',
  team2Id: '902',
  team1Name: 'Đội A',
  team2Name: 'Đội B',
  team1Score: 1,
  team2Score: 2,
};
it('uses final and entry evidence, not score or localized round name, for champion', () => {
  const rounds = [{ name: 'Final identity', matches: [final] }];
  expect(
    championOf({ status: 'COMPLETED', championshipStatus: 'CONFIRMED' }, rounds),
  ).toMatchObject({ finalId: final.id, teamId: '902', name: 'Đội B' });
  for (const change of [
    { isFinal: false },
    { winnerEntryId: '999' },
    { status: 'IN_PROGRESS' },
    { isThirdPlace: true },
  ])
    expect(
      championOf({ status: 'COMPLETED', championshipStatus: 'CONFIRMED' }, [
        { matches: [{ ...final, ...change }] },
      ]),
    ).toBeNull();
  expect(championOf({ status: 'CANCELLED' }, rounds)).toBeNull();
});
it('four-team bracket uses real linkage, preserves IDs and disconnects observers', () => {
  const disconnect = vi.fn();
  vi.stubGlobal(
    'ResizeObserver',
    class {
      observe() {}
      disconnect() {
        disconnect();
      }
    },
  );
  const { unmount } = render(
    <Bracket
      bracketRounds={[
        {
          id: 's',
          roundNumber: 1,
          name: 'Bán kết',
          matches: [
            { id: 's1', nextMatchId: final.id, nextMatchSlot: 'TEAM1' },
            { id: 's2', nextMatchId: final.id, nextMatchSlot: 'TEAM2' },
          ],
        },
        {
          id: 'f',
          roundNumber: 2,
          name: 'Chung kết',
          matches: [final, { id: 'third', isThirdPlace: true }],
        },
      ]}
    />,
  );
  expect(document.querySelector(`[data-bracket-match="${final.id}"]`)).toBeTruthy();
  expect(screen.getByText('Tranh hạng ba')).toBeTruthy();
  unmount();
  expect(disconnect).toHaveBeenCalled();
  vi.unstubAllGlobals();
});
it('unavailable user results never query protected admin reads or fabricate brackets', async () => {
  render(<TournamentResultsView tournament={{ id: '1', status: 'ONGOING', maxTeams: 4 }} />);
  expect((await screen.findByRole('alert')).textContent).toContain('READ_UNAVAILABLE');
  expect(screen.queryByRole('region', { name: 'Sơ đồ nhánh đấu' })).toBeNull();
});
it('round robin remains a group view without knockout projection', () => {
  render(
    <CompetitionPresentation
      tournament={{ status: 'ONGOING' }}
      rounds={[
        { id: 'g', kind: 'GROUP', name: 'Vòng tròn', matches: [{ ...final, isFinal: false }] },
      ]}
    />,
  );
  expect(screen.getByRole('heading', { name: 'Vòng tròn' })).toBeTruthy();
  expect(screen.queryByText('Sơ đồ nhánh đấu loại trực tiếp')).toBeNull();
  expect(screen.queryByText('Ăn mừng')).toBeNull();
});
it('celebration dismisses, replays and is once per viewer/final/winner with reduced motion', () => {
  vi.useFakeTimers();
  vi.stubGlobal(
    'matchMedia',
    vi.fn(() => ({ matches: true })),
  );
  window.matchMedia = vi.fn(() => ({ matches: true }));
  const props = {
    viewerKey: 'actor1',
    tournamentId: '1',
    finalId: final.id,
    teamId: '902',
    name: 'Đội B',
  };
  const mounted = render(<ChampionCelebration {...props} />);
  expect(screen.getByText('Đội B')).toBeTruthy();
  act(() => vi.advanceTimersByTime(3600));
  expect(screen.queryByText('Đội B')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Xem lại màn ăn mừng' }));
  expect(screen.getByText('Đội B')).toBeTruthy();
  fireEvent.keyDown(window, { key: 'Escape' });
  expect(screen.queryByText('Đội B')).toBeNull();
  mounted.unmount();
  render(<ChampionCelebration {...props} />);
  expect(screen.queryByText('Đội B')).toBeNull();
  vi.unstubAllGlobals();
});
