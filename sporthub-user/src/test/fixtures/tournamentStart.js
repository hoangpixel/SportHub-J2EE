
export function savedStart(commandId = '00000000-0000-4000-8000-000000000001') {
  const pairs = [
    ['102', '103'],
    ['101', '103'],
    ['101', '102'],
  ];
  return {
    protocol: 'TOURNAMENT_START_V2',
    commandId,
    tournamentId: '7',
    version: '2',
    fingerprint: 'A'.repeat(64),
    generationFingerprint: 'B'.repeat(64),
    startedAt: '2026-11-29T10:00:00.123456Z',
    options: {
      fourTeams: 'Knockout',
      twelveTeams: 'ThreeGroups',
      hasFinal: false,
      hasThirdPlace: false,
      tieBreaker: 'H2hFirst',
    },
    entrants: ['101', '102', '103'].map((entryId, i) => ({
      entryId,
      seed: 0,
      drawLot: i + 1,
      rosterFingerprint: 'C'.repeat(64),
      materializationCommandId: '00000000-0000-4000-8000-00000000000' + (i + 2),
    })),
    groups: [{ number: 1, name: 'Group A', entries: ['101', '102', '103'] }],
    rounds: pairs.map((p, i) => ({ id: String(1001 + i), number: i + 1 })),
    fixtures: pairs.map((p, i) => ({
      id: String(2001 + i),
      number: i + 1,
      round: i + 1,
      matchNumber: 1,
      group: 1,
      thirdPlace: false,
    })),
    qualifiers: [],
    sources: pairs.flatMap((pair, i) =>
      pair.map((entryId, j) => ({
        fixture: i + 1,
        slot: j === 0 ? 'TEAM1' : 'TEAM2',
        kind: 'Entrant',
        entryId,
        sourceFixture: null,
        qualifier: null,
      })),
    ),
  };
}
