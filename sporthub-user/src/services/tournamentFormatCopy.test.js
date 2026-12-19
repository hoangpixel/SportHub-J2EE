import { expect, it } from 'vitest';
import { tournamentFormatCopy } from './tournamentFormatCopy';
const plan = (kind, teamCount, groups, initialMatches) => ({
  kind,
  teamCount,
  groups,
  initialMatches,
});
it('uses verified engine summaries, never the legacy bracket string', () => {
  const value = tournamentFormatCopy({
    format: 'SINGLE_ELIMINATION',
    maxTeams: 3,
    registeredTeams: 3,
    competitionFormat: {
      atCapacity: plan('ROUND_ROBIN', 3, 1, 3),
      withApprovedTeams: plan('ROUND_ROBIN', 3, 1, 3),
    },
  });
  expect(value.configured).toContain('Vòng tròn');
  expect(value.current).toContain('3 trận ban đầu');
  expect(JSON.stringify(value)).not.toContain('SINGLE_ELIMINATION');
});
it('distinguishes configured capacity from actual approved count without claiming started fixtures', () => {
  const value = tournamentFormatCopy({
    maxTeams: 8,
    registeredTeams: 3,
    competitionFormat: {
      atCapacity: plan('GROUPS_THEN_KNOCKOUT', 8, 2, 12),
      withApprovedTeams: plan('ROUND_ROBIN', 3, 1, 3),
    },
  });
  expect(value.configured).toContain('Vòng bảng và loại trực tiếp');
  expect(value.current).toContain('Vòng tròn');
  expect(value.current).toContain('chỉ được chốt khi bắt đầu');
});
it('never guesses defaults for legacy, malformed or unsupported current configurations', () => {
  for (const t of [
    { format: 'SINGLE_ELIMINATION' },
    {
      maxTeams: 3,
      registeredTeams: 3,
      competitionFormat: { atCapacity: plan('ROUND_ROBIN', 8, 2, 12) },
    },
  ])
    expect(tournamentFormatCopy(t).configured).toContain('Chưa có cấu hình');
  expect(
    tournamentFormatCopy({
      maxTeams: 4,
      registeredTeams: 2,
      competitionFormat: { atCapacity: plan('KNOCKOUT', 4, 0, 3), withApprovedTeams: null },
    }).current,
  ).toContain('chưa đủ');
});
