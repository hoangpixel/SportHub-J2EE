import { useContext, useId } from 'react';
import { TournamentDetailReads } from '@/services/tournamentDetailReads';
import { CalendarDays, GitBranch, RefreshCw, Users } from 'lucide-react';
import { CompetitionBracket, MatchCard } from './CompetitionBracket';
import { groupMatches, groupTitle, knockoutDisplay, orderedMatches, structureSourceLabels } from './competition-display';
import { ChampionCelebration } from './ChampionCelebration';
import { useSeasonRead } from '@/components/shared/season-ui';
import { Button } from '@/components/ui/button';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { getCompetition, getGroupStandings, competitionError } from '@/services/tournamentCompetitionService';
import { getStructure } from '@/services/tournamentStartService';
import { getAuthClaims } from '@/services/authz';
import TeamLogo from '@/components/teams/TeamLogo';

export function championOf(tournament, rounds) {
  if (
    tournament.status !== 'COMPLETED' ||
    tournament.championshipStatus !== 'CONFIRMED' ||
    !Array.isArray(rounds)
  )
    return null;
  const finals = rounds
    .flatMap((r) => r.matches ?? [])
    .filter((m) => m.isFinal === true && !m.isThirdPlace);
  if (finals.length !== 1) return null;
  const m = finals[0],
    id = (v) =>
      typeof v === 'string' && /^[1-9][0-9]*$/.test(v) && BigInt(v) <= 9223372036854775807n;
  if (
    m.status !== 'COMPLETED' ||
    ![m.id, m.homeEntryId, m.awayEntryId, m.winnerEntryId, m.team1Id, m.team2Id].every(id) ||
    m.homeEntryId === m.awayEntryId ||
    m.team1Id === m.team2Id
  )
    return null;
  const side = m.winnerEntryId === m.homeEntryId ? 1 : m.winnerEntryId === m.awayEntryId ? 2 : null;
  if (!side || !m[`team${side}Name`] || typeof m[`team${side}Id`] !== 'string') return null;
  return {
    finalId: m.id,
    teamId: m[`team${side}Id`],
    name: m[`team${side}Name`],
    logoUrl: m[`team${side}LogoUrl`],
  };
}

function TeamGrid({ teams }) {
  return (
    <ul className="grid gap-2 min-[360px]:grid-cols-2 lg:grid-cols-4">
      {teams.map((team) => (
        <li key={team.entryId} className="flex min-w-0 items-center gap-2.5 rounded-xl border bg-card px-3 py-2">
          <CompactTeamLogo team={team} />
          <span className="min-w-0 break-words text-sm font-medium">{team.name}</span>
        </li>
      ))}
    </ul>
  );
}

function CompactTeamLogo({ team }) {
  return (
    <div className="size-8 shrink-0 [&_button]:size-full [&_img]:size-8 [&_img]:rounded-lg [&_div]:size-8 [&_div]:rounded-lg [&_div]:text-xs">
      <TeamLogo team={team} />
    </div>
  );
}

function MatchList({ title, matches }) {
  return (
    <section className="space-y-2">
      <h4 className="text-sm font-semibold">{title}</h4>
      <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
        {orderedMatches(matches).map((match) => <MatchCard key={match.id} match={match} />)}
      </div>
    </section>
  );
}

const tableColumns = [
  ['rank', 'Hạng'], ['team', 'Đội'], ['played', 'Đã đấu'], ['wins', 'Thắng'],
  ['draws', 'Hòa'], ['losses', 'Thua'], ['goalDifference', 'Hiệu số'], ['points', 'Điểm'],
];

function GroupStandings({ rows, entries }) {
  return (
    <div className="rounded-xl border" role="region" aria-label="Bảng xếp hạng">
      <table className="block w-full text-sm sm:table">
        <thead className="sr-only bg-muted/60 sm:not-sr-only sm:table-header-group">
          <tr>
            {tableColumns.map(([key, name]) => (
              <th key={key} scope="col" className={key === 'team' ? 'px-3 py-2 text-left' : 'px-2 py-2 text-center'}>{name}</th>
            ))}
          </tr>
        </thead>
        <tbody className="block sm:table-row-group">
          {rows.map((row) => (
            <tr key={row.entryId} className="grid grid-cols-4 items-center border-t first:border-t-0 sm:table-row sm:first:border-t">
              {tableColumns.map(([key, label]) => key === 'team' ? (
                <th key={key} scope="row" className="col-span-3 min-w-0 break-words px-3 py-2 text-left font-medium">{entries.get(row.entryId)?.name || 'Chưa cập nhật tên đội'}</th>
              ) : (
                <td key={key} className="min-w-0 px-1 py-2 text-center tabular-nums sm:px-2">
                  <span aria-hidden="true" className="block text-xs text-muted-foreground sm:hidden">{label}</span>
                  {row[key] ?? '—'}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function GroupView({ group, entries, standings }) {
  const teams = (group.entryIds ?? []).map((id) => entries.get(id)).filter(Boolean);
  const played = group.matches.some((match) => match.status === 'COMPLETED');
  return (
    <section className="min-w-0 space-y-4 rounded-xl border bg-card p-3 sm:p-4">
      <h3 className="font-semibold">{groupTitle(group.name)}</h3>
      {!!teams.length && <TeamGrid teams={teams} />}
      {!played ? <p className="text-sm text-muted-foreground">Bảng này chưa có kết quả để xếp hạng.</p>
        : standings?.length ? <GroupStandings rows={standings} entries={entries} />
        : <p className="text-sm text-muted-foreground">Chưa tải được bảng xếp hạng của bảng này.</p>}
      {groupMatches([group]).map(([number, matches]) => (
        <MatchList key={number} title={'Lượt trận ' + number} matches={matches} />
      ))}
    </section>
  );
}

export function CompetitionPresentation({ tournament, rounds, viewerKey, entries = [], standings = {} }) {
  const id = useId();
  const champion = championOf(tournament, rounds);
  const knockout = rounds.filter((r) => r.kind === 'KNOCKOUT');
  const groups = rounds.filter((r) => r.kind === 'GROUP');
  const entryMap = new Map(entries.map((entry) => [entry.entryId, entry]));
  const elimination = knockoutDisplay(knockout);

  return (
    <section className="min-w-0 space-y-4" aria-label="Lịch và kết quả thi đấu">
      {champion && viewerKey && (
        <ChampionCelebration key={`${viewerKey}:${tournament.id}:${champion.finalId}:${champion.teamId}`}
          viewerKey={viewerKey} tournamentId={tournament.id} {...champion} />
      )}
      {tournament.status === 'CANCELLED' && <p role="status">Giải đấu đã hủy.</p>}
      {tournament.championshipStatus === 'AWAITING_OFFICIAL_COMPLETION' && (
        <p role="status">Các kết quả đã lưu đầy đủ; giải đang chờ xác nhận hoàn tất chính thức.</p>
      )}
      {!!entries.length && (
        <section className="min-w-0 space-y-3 rounded-xl border bg-card p-3 sm:p-4">
          <h3 className="flex items-center gap-2 text-sm font-semibold">
            <Users className="size-4 text-muted-foreground" aria-hidden="true" /> Đội chính thức
            <span className="text-muted-foreground">({entries.length})</span>
          </h3>
          <TeamGrid teams={entries} />
        </section>
      )}
      {!rounds.length ? <p role="status">Chưa có lịch thi đấu.</p> : (
        <Tabs key={`${!!groups.length}:${!!knockout.length}`} defaultValue={groups.length ? 'groups' : 'bracket'} className="min-w-0 gap-3">
          <TabsList aria-label="Nội dung thi đấu" className="h-auto! max-w-full flex-wrap justify-start">
            {!!groups.length && <TabsTrigger className="px-2 py-1.5" value="groups">Vòng bảng</TabsTrigger>}
            {!!knockout.length && <TabsTrigger className="px-2 py-1.5" value="bracket"><GitBranch aria-hidden="true" /> Nhánh đấu</TabsTrigger>}
            <TabsTrigger className="px-2 py-1.5" value="schedule"><CalendarDays aria-hidden="true" /> Lịch &amp; kết quả</TabsTrigger>
          </TabsList>
          {!!groups.length && (
            <TabsContent value="groups" className="min-w-0">
              {groups.length === 1 ? (
                <GroupView group={groups[0]} entries={entryMap} standings={standings[groups[0].id]} />
              ) : (
                <Tabs defaultValue={groups[0].id} className="min-w-0 gap-3">
                  <TabsList aria-label="Chọn bảng" className="h-auto! max-w-full flex-wrap justify-start">
                    {groups.map((group) => (
                      <TabsTrigger className="px-2 py-1.5" key={group.id} value={group.id}>{groupTitle(group.name)}</TabsTrigger>
                    ))}
                  </TabsList>
                  {groups.map((group) => (
                    <TabsContent key={group.id} value={group.id} className="min-w-0">
                      <GroupView group={group} entries={entryMap} standings={standings[group.id]} />
                    </TabsContent>
                  ))}
                </Tabs>
              )}
            </TabsContent>
          )}
          {!!knockout.length && (
            <TabsContent value="bracket" className="min-w-0 overflow-hidden rounded-xl border bg-card">
              <h3 className="border-b px-4 py-3 font-semibold">
                {groups.length ? 'Sơ đồ từ vòng bảng đến chung kết' : 'Sơ đồ nhánh đấu loại trực tiếp'}
              </h3>
              <CompetitionBracket bracketRounds={knockout} groupRounds={groups} entries={entryMap} standings={standings} />
            </TabsContent>
          )}
          <TabsContent value="schedule" className="min-w-0 space-y-4" aria-labelledby={id}>
            <h3 id={id} className="sr-only">Lịch và kết quả thi đấu</h3>
            {groupMatches(groups).map(([number, matches]) => (
              <MatchList key={'group-' + number} title={'Vòng bảng · Lượt trận ' + number} matches={matches} />
            ))}
            {knockout.map((round) => {
              const matches = elimination.filter((m) => m.atRound === round.roundNumber && !m.isThirdPlace);
              return !!matches.length && <MatchList key={round.id}
                title={matches[0].depth == null ? 'Loại trực tiếp · Vòng ' + round.roundNumber : matches[0].stage}
                matches={matches} />;
            })}
            {elimination.some((match) => match.isThirdPlace) && (
              <MatchList title="Tranh hạng ba" matches={elimination.filter((match) => match.isThirdPlace)} />
            )}
          </TabsContent>
        </Tabs>
      )}
    </section>
  );
}

export default function TournamentResultsView({ tournament, title, showStructureSources = false, fallback }) {
  const reads = useContext(TournamentDetailReads);
  const tournamentId = Number.isSafeInteger(tournament.id) ? String(tournament.id) : tournament.id;
  const read = useSeasonRead(async () => {
    const view = await (reads
      ? reads.read('competition', (signal) => getCompetition(tournamentId, signal))
      : getCompetition(tournamentId));
    const groups = view.rounds.filter((r) => r.kind === 'GROUP');
    const standings = {};
    const [rows, structure] = await Promise.all([
      groups.some((g) => g.matches.some((m) => m.status === 'COMPLETED'))
        ? (reads ? getGroupStandings(tournamentId, reads.signal()) : getGroupStandings(tournamentId)).catch(() => []) : [],
      showStructureSources && view.rounds.some((r) => r.kind === 'KNOCKOUT')
        ? (reads
          ? reads.read('structure', (signal) => getStructure(tournamentId, signal))
          : getStructure(tournamentId)).catch(() => null) : null,
    ]);
    for (const group of groups) {
      const allowed = new Set(group.entryIds);
      standings[group.id] = rows.filter((row) => row.group === group.name && allowed.has(String(row.teamId)))
        .map((row) => ({ ...row, entryId: String(row.teamId) })).sort((a, b) => a.rank - b.rank);
    }
    if (structure) {
      const labels = structureSourceLabels(structure, view.rounds.filter((r) => r.kind === 'KNOCKOUT'));
      return { ...view, standings, rounds: view.rounds.map((r) => ({
        ...r, matches: r.matches.map((m) => ({ ...m, ...labels.get(m.id) })),
      })) };
    }
    return { ...view, standings };
  }, [tournamentId, showStructureSources, reads]);
  const retry = () => {
    reads?.invalidateCompetition();
    read.retry();
  };
  const viewer = String(getAuthClaims().userId ?? 'authenticated');
  return (
    <section className="min-w-0 space-y-4" aria-label="Dữ liệu lịch và kết quả">
      <div className="flex flex-wrap items-center justify-between gap-2">
        {title && <h2 className="text-xl font-bold sm:text-2xl">{title}</h2>}
        <Button className="ml-auto" variant="outline" disabled={read.loading} onClick={retry}><RefreshCw /> Tải lại kết quả</Button>
      </div>
      {read.loading && <p role="status">Đang tải lịch và kết quả…</p>}
      {read.error && (
        <>
          <div role="alert" className="rounded-xl border bg-card p-4 text-center">
            <p>{competitionError(read.error)}</p>
            <Button className="mt-3" variant="outline" onClick={retry}>Thử tải lại</Button>
          </div>
          {fallback}
        </>
      )}
      {read.data && <CompetitionPresentation {...read.data} viewerKey={viewer} />}
    </section>
  );
}
