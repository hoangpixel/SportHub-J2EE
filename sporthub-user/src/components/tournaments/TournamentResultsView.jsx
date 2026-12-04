import { Trophy } from 'lucide-react';
import { Bracket } from '@/admin/components/tournaments/bracket';
import { ChampionCelebration } from './ChampionCelebration';
import { useSeasonRead } from '@/components/shared/season-ui';
import { Button } from '@/components/ui/button';
import { getCompetition, competitionError } from '@/services/tournamentCompetitionService';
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
export function CompetitionPresentation({ tournament, rounds, viewerKey, entries = [] }) {
  const champion = championOf(tournament, rounds);
  const knockout = rounds.filter((r) => r.kind === 'KNOCKOUT'),
    groups = rounds.filter((r) => r.kind === 'GROUP');
  return (
    <section className="min-w-0 space-y-6" aria-label="Lịch và kết quả thi đấu">
      {champion && (
        <ChampionCelebration
          key={`${viewerKey}:${tournament.id}:${champion.finalId}:${champion.teamId}`}
          viewerKey={viewerKey}
          tournamentId={tournament.id}
          {...champion}
        />
      )}
      {tournament.status === 'CANCELLED' && <p role="status">Giải đấu đã hủy.</p>}
      {tournament.championshipStatus === 'AWAITING_OFFICIAL_COMPLETION' && (
        <p role="status">Các kết quả đã lưu đầy đủ; giải đang chờ xác nhận hoàn tất chính thức.</p>
      )}
      {!!entries.length && (
        <section className="rounded-3xl border bg-card p-5">
          <h3 className="mb-4 font-semibold">Đội chính thức</h3>
          <ul className="grid gap-3 sm:grid-cols-2">
            {entries.map((e) => (
              <li key={e.entryId} className="flex min-w-0 items-center gap-3 rounded-xl border p-3">
                <TeamLogo team={{ name: e.name, logoUrl: e.logoUrl }} />
                <span className="truncate font-medium" title={e.name}>
                  {e.name}
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}
      {!!knockout.length && (
        <div className="overflow-hidden rounded-3xl border bg-card">
          <h3 className="border-b p-5 font-semibold">Sơ đồ nhánh đấu loại trực tiếp</h3>
          <Bracket bracketRounds={knockout} />
        </div>
      )}
      {groups.map((r) => (
        <section key={r.id} className="rounded-2xl border bg-card p-5">
          <h3 className="font-semibold">{r.name}</h3>
          {r.matches.map((m) => (
            <div key={m.id} className="border-t py-3 text-sm">
              <p>
                {m.team1Name || 'Chờ xác định'} – {m.team2Name || 'Chờ xác định'}
              </p>
              <p>
                {m.status === 'COMPLETED'
                  ? `${m.team1Score ?? '—'} : ${m.team2Score ?? '—'}`
                  : 'Chưa có kết quả'}
              </p>
            </div>
          ))}
        </section>
      ))}
      {!!rounds.length && (
        <section className="rounded-3xl border bg-card p-5">
          <h3 className="mb-4 font-semibold">Lịch và kết quả thi đấu</h3>
          <div className="divide-y">
            {rounds.flatMap((r) =>
              r.matches.map((m) => (
                <article key={m.id} className="grid gap-2 py-3 text-sm sm:grid-cols-3">
                  <span className="text-muted-foreground">
                    {r.name}
                    {m.isThirdPlace ? ' · Tranh hạng ba' : ''}
                  </span>
                  <span className="break-words font-medium">
                    {m.team1Name || 'Chờ xác định'} – {m.team2Name || 'Chờ xác định'}
                    {m.status === 'COMPLETED' ? ` · ${m.team1Score} : ${m.team2Score}` : ''}
                  </span>
                  <span className="text-muted-foreground">
                    {m.scheduledStartAt
                      ? new Date(m.scheduledStartAt).toLocaleString('vi-VN')
                      : 'Chưa xếp lịch'}
                    {m.courtName ? ' · ' + m.courtName : ''}
                  </span>
                </article>
              )),
            )}
          </div>
        </section>
      )}
      {!rounds.length && <p role="status">Chưa có lịch thi đấu.</p>}
    </section>
  );
}
export default function TournamentResultsView({ tournament }) {

  const tournamentId =
    typeof tournament.id === 'number' && Number.isSafeInteger(tournament.id) && tournament.id > 0
      ? String(tournament.id)
      : tournament.id;
  const read = useSeasonRead(() => getCompetition(tournamentId), [tournamentId]);
  const viewer = String(getAuthClaims().userId ?? 'authenticated');
  return (
    <section className="min-w-0 space-y-5" aria-label="Dữ liệu lịch và kết quả">
      <header className="flex flex-wrap items-center justify-between gap-3">
        <h2 className="flex items-center gap-2 font-semibold">
          <Trophy className="size-5 text-primary" />
          Vòng đấu, lịch &amp; kết quả
        </h2>
        <Button variant="outline" disabled={read.loading} onClick={read.retry}>
          Tải lại kết quả
        </Button>
      </header>
      {read.loading && <p role="status">Đang tải lịch và kết quả…</p>}
      {read.error && (
        <div role="alert" className="rounded-3xl border bg-card p-6 text-center">
          <p>{competitionError(read.error)}</p>
          <Button className="mt-3" variant="outline" onClick={read.retry}>
            Thử tải lại
          </Button>
        </div>
      )}
      {read.data && (
        <CompetitionPresentation
          tournament={read.data.tournament}
          rounds={read.data.rounds}
          entries={read.data.entries}
          viewerKey={viewer}
        />
      )}
    </section>
  );
}
