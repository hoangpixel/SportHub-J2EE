
export const resultCommand = '00000000-0000-4000-8000-000000000099';
export function resultView() {
  return {
    protocol: 'TOURNAMENT_RESULT_V1',
    tournamentId: '7',
    startCommandId: '00000000-0000-4000-8000-000000000001',
    generationFingerprint: 'B'.repeat(64),
    groups: [
      {
        number: 1,
        name: 'Group A',
        complete: false,
        rows: [1, 2, 3].map((i) => ({
          entryId: String(i),
          played: 0,
          wins: 0,
          draws: 0,
          losses: 0,
          points: 0,
          goalsFor: 0,
          goalsAgainst: 0,
          goalDifference: 0,
          fairPlay: 0,
        })),
      },
    ],
    matches: [1, 2, 3].map((i) => ({
      matchId: String(1000 + i),
      fixture: i,
      round: i,
      group: 1,
      bronze: false,
      homeEntryId: '1',
      awayEntryId: String(i === 1 ? 2 : 3),
      homeScore: null,
      awayScore: null,
      winnerEntryId: null,
      loserEntryId: null,
      matchStatus: i === 1 ? 'IN_PROGRESS' : 'CREATED',
      version: '1',
      lastCommandId: null,
      canRecord: i === 1,
    })),
  };
}
export function scoredView() {
  const v = resultView();
  Object.assign(v.matches[0], {
    homeScore: 2,
    awayScore: 1,
    winnerEntryId: '1',
    loserEntryId: '2',
    matchStatus: 'COMPLETED',
    version: '2',
    lastCommandId: resultCommand,
    canRecord: false,
  });
  return v;
}
