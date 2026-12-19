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
import { bracketPaths, qualificationRoutes } from './bracket-connectors';
import { confirmedGroupPlaces, groupMatches, structureSourceLabels } from './competition-display';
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
it('labels only verified standings entries that actually occupy a knockout slot', () => {
  const complete = { name: 'Group A', entryIds: ['101', '103'], matches: [{ status: 'COMPLETED' }] };
  const entries = new Map([
    ['101', { name: 'Lions FC' }],
    ['102', { name: 'Tigers FC' }],
    ['103', { name: 'Wolves FC' }],
  ]);
  const rows = [{ entryId: '103', rank: 2 }, { entryId: '102', rank: 1 }, { entryId: '101', rank: 1 }];
  expect(confirmedGroupPlaces(complete, rows, [final], entries)).toEqual([
    { placement: 1, label: 'Nhất bảng A', teamName: 'Lions FC' },
  ]);
  expect(confirmedGroupPlaces(complete, undefined, [final], entries)).toEqual([]);
  expect(confirmedGroupPlaces({ ...complete, matches: [{ status: 'SCHEDULED' }] }, rows, [final], entries))
    .toEqual([]);
});
it('connects group fixtures to a shared ranking rail and routes only a verified group place to its recorded slot', () => {
  const firstGroup = { id: 'group:1', matches: [{ id: 'm1' }, { id: 'm2' }] };
  const secondGroup = { id: 'group:2', matches: [{ id: 'm3' }] };
  const groups = [firstGroup, secondGroup];
  const knockout = [{ ...final, team2Qualifier: { groupId: 'group:1', placement: 2 } }];
  const routes = qualificationRoutes(knockout, groups);
  expect(routes).toEqual([
    { groupId: 'group:1', placement: 2, matchId: final.id, slot: 'team2', side: undefined },
  ]);
  const anchors = new Map([
    ['group-match:m1', { left: 0, right: 200, y: 90 }],
    ['group-match:m2', { left: 0, right: 200, y: 210 }],
    ['rank:group:1', { left: 220, right: 320, y: 150 }],
    ['rank:group:1:2', { left: 220, right: 320, y: 165 }],
    ['group-match:m3', { left: 820, right: 1020, y: 110 }],
    ['rank:group:2', { left: 700, right: 800, y: 110 }],
    [`match:${final.id}`, { left: 400, right: 620, bottom: 210, y: 150 }],
    [`slot:${final.id}:team2`, { left: 400, right: 620, y: 145 }],
  ]);
  const paths = bracketPaths({ anchors, routes, groups, matches: knockout });
  expect(paths.find((path) => path.key === 'group:group:1').d)
    .toBe('M 210 90 V 210 M 210 150 H 220 M 200 90 H 210 M 200 210 H 210');
  expect(paths.filter((path) => path.kind === 'qualifier').map(({ key, d }) => [key, d]))
    .toEqual([[`qualifier:${final.id}:team2`, 'M 320 165 H 328 V 218 H 395 V 145 H 400']]);
  expect(paths.map(({ kind }) => kind)).toEqual(['group', 'group', 'qualifier']);
  anchors.set(`slot:${final.id}:team2`, { left: 340, right: 540, y: 145 });
  const adjacent = bracketPaths({ anchors, routes, groups, matches: knockout });
  expect(adjacent.find((path) => path.kind === 'qualifier').d).toBe('M 320 165 H 332 V 145 H 340');

  const opposite = [{ ...knockout[0], side: 'TEAM2' }];
  const crossRoutes = qualificationRoutes(opposite, groups);
  expect(crossRoutes).toEqual([{ ...routes[0], side: 'TEAM2' }]);
  const visible = bracketPaths({ anchors, groups, matches: opposite, routes: crossRoutes });
  expect(visible.map(({ kind }) => kind)).toEqual(['group', 'group']);
});

it('shows the round alongside a reused group match number', () => {
  const rounds = groupMatches([{ matches: [
    { id: 'm1', roundNumber: 1, matchNumber: 2 },
    { id: 'm2', roundNumber: 2, matchNumber: 2 },
  ] }]);
  expect(rounds.map(([, [match]]) => match.label)).toEqual(['Lượt 1 · Trận 2', 'Lượt 2 · Trận 2']);
});

it('retains the group and placement from the structure source for the exact destination slot', () => {
  const labels = structureSourceLabels({
    fixtures: [{ number: 20, id: final.id }],
    groups: [{ number: 4, name: 'Group D' }],
    qualifiers: [{ number: 6, kind: 'GROUP_PLACE', group: 4, placement: 2 }],
    sources: [{ fixture: 20, kind: 'Qualification', slot: 'TEAM2', qualifier: 6 }],
  }, [{ roundNumber: 90, matches: [final] }]);
  expect(labels.get(final.id)).toEqual({
    team2Source: 'Nhì bảng D',
    team2Qualifier: { groupId: 'group:4', placement: 2, label: 'Nhì bảng D' },
  });
});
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
  const finalCard = document.querySelector(`[data-bracket-match="${final.id}"]`);
  expect(finalCard.parentElement.nextElementSibling.querySelector('[aria-label="Tranh hạng ba"]')).toBeTruthy();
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
it.each([8, 16])('labels a %i-team knockout by verified links across arbitrary round numbers', (teams) => {
  const counts = Array.from({ length: Math.log2(teams) }, (_, round) => teams / 2 ** (round + 1));
  const rounds = counts.map((count, stage) => ({
    id: 'stage-' + stage,
    roundNumber: 10 + stage * 3,
    name: 'Round ' + (stage + 1),
    matches: Array.from({ length: count }, (_, i) => ({
      id: stage + ':' + i,
      matchNumber: i + 1,
      status: 'CREATED',
      isFinal: count === 1,
      nextMatchId: count === 1 ? null : stage + 1 + ':' + Math.floor(i / 2),
      nextMatchSlot: count === 1 ? null : i % 2 ? 'TEAM2' : 'TEAM1',
    })).reverse(),
  })).reverse();
  render(<Bracket bracketRounds={rounds} />);
  expect(document.querySelectorAll('[data-bracket-match]')).toHaveLength(teams - 1);
  expect(!!screen.queryByText('Vòng 1/8 · Trận 8', { exact: true })).toBe(teams === 16);
  expect(screen.getByText('Tứ kết 4', { exact: true })).toBeTruthy();
  expect(screen.getByText('Bán kết 2', { exact: true })).toBeTruthy();
  expect(screen.getByText('Chung kết', { exact: true })).toBeTruthy();
  expect(screen.getByRole('article', { name: 'Thắng bán kết 1 – Thắng bán kết 2' })).toBeTruthy();
  expect(screen.queryByRole('region', { name: 'Tranh hạng ba' })).toBeNull();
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
it('displays the standings supplied by the server after a group match is complete', () => {
  render(
    <CompetitionPresentation
      tournament={{ status: 'ONGOING' }}
      entries={[{ entryId: '101', name: 'Đội A', logoUrl: null }]}
      rounds={[{ id: 'group:1', kind: 'GROUP', name: 'Group A', entryIds: ['101'],
        matches: [{ ...final, isFinal: false, roundNumber: 7, matchNumber: 1 }] }]}
      standings={{ 'group:1': [{ entryId: '101', rank: 2, played: 1, wins: 1, draws: 0,
        losses: 0, goalDifference: 4, points: 3 }] }}
    />,
  );
  expect(screen.getByRole('table')).toBeTruthy();
  expect(screen.getByRole('rowheader', { name: 'Đội A' })).toBeTruthy();
  expect(screen.getAllByRole('cell').map((cell) => cell.textContent)).toContain('Điểm3');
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
