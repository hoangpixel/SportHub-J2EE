import { validateResults } from '@/services/tournamentResultsService';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { getStructure } from '@/services/tournamentStartService';
import { fixtures, readCompetition } from '@/services/tournamentResultV2Service';
import { cn } from '@/services/utils';

const statuses = {
  CREATED: 'Chưa xếp lịch',
  SCHEDULED: 'Đã xếp lịch',
  IN_PROGRESS: 'Đang thi đấu',
  COMPLETED: 'Kết thúc',
  CANCELLED: 'Đã hủy',
};
const clock = new Intl.DateTimeFormat('vi-VN', {
  dateStyle: 'short',
  timeStyle: 'short',
  timeZone: 'Asia/Ho_Chi_Minh',
});
function scheduled(value) {
  if (!value) return 'Chưa có lịch';
  const date = new Date(/(?:Z|[+-][0-9]{2}:[0-9]{2})$/.test(value) ? value : value + 'Z');
  return Number.isFinite(date.getTime()) ? clock.format(date) : 'Chưa có lịch';
}
async function matchMetadata(tournamentId) {
  const first = await fixtures(tournamentId);
  if (first.totalElements > 128) throw Error('INVALID_V2_RESPONSE');
  const rows = [...first.content];
  for (let page = 1; page < first.totalPages; page++)
    rows.push(...(await fixtures(tournamentId, page)).content);
  return new Map(rows.map((row) => [row.id, row]));
}
export function VerifiedManagementBracket({ tournamentId, structure }) {
  const [data, setData] = useState(null),
    [error, setError] = useState(''),
    [loading, setLoading] = useState(false),
    [revision, setRevision] = useState(0);
  useEffect(() => {
    let active = true;
    setData(null);
    setError('');
    setLoading(true);
    (async () => {
      const saved = revision === 0 && structure ? structure : await getStructure(tournamentId);
      const [competition, metadata] = await Promise.all([
        saved.competition
          ? Promise.resolve(validateResults(saved.competition))
          : readCompetition(tournamentId, saved.fixtures[0].id),
        matchMetadata(tournamentId),
      ]);
      if (
        competition.tournamentId !== String(tournamentId) ||
        competition.startCommandId !== saved.commandId ||
        competition.generationFingerprint !== saved.generationFingerprint
      )
        throw Error('INVALID_V2_RESPONSE');
      if (active) setData({ saved, competition, metadata });
    })()
      .catch((failure) => {
        if (active)
          setError(
            failure?.response?.status === 404
              ? 'Giải chưa có sơ đồ thi đấu.'
              : failure?.message === 'INVALID_V2_RESPONSE'
                ? 'Dữ liệu sơ đồ không đồng nhất. Hãy tải lại.'
                : {
                    401: 'Vui lòng đăng nhập lại.',
                    403: 'Bạn chưa có quyền xem sơ đồ và kết quả giải này.',
                    409: 'Dữ liệu sơ đồ hoặc kết quả đã thay đổi. Hãy tải lại.',
                    503: 'Máy chủ chưa sẵn sàng đọc sơ đồ.',
                  }[failure?.response?.status] || 'Không tải được sơ đồ. Vui lòng thử lại.',
          );
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [tournamentId, structure, revision]);
  const rounds = data
    ? [...new Set(data.saved.fixtures.map((row) => row.round))].sort((a, b) => a - b)
    : [];
  return (
    <section aria-label="Sơ đồ thi đấu" className="min-w-0 space-y-3">
      <div className="flex items-center justify-between gap-3">
        <h3 className="font-semibold">Sơ đồ thi đấu</h3>
        <Button
          variant="outline"
          disabled={loading}
          onClick={() => setRevision((value) => value + 1)}
        >
          Tải lại sơ đồ
        </Button>
      </div>
      {loading && <p role="status">Đang tải sơ đồ thi đấu…</p>}
      {error && <p role="alert">{error}</p>}
      {data && (
        <div className="overflow-x-auto pb-2">
          <div className="flex min-w-max items-stretch gap-5">
            {rounds.map((round) => (
              <section key={round} className="flex w-72 flex-col gap-3">
                <h4 className="text-sm font-semibold">Vòng {round}</h4>
                <div className="flex flex-1 flex-col justify-around gap-4">
                  {data.saved.fixtures
                    .filter((f) => f.round === round)
                    .map((f) => {
                      const match = data.competition.matches.find((m) => m.matchId === f.id);
                      const meta = data.metadata.get(f.id);
                      return (
                        <article
                          key={f.id}
                          aria-label={
                            (meta?.team1Name || 'Chờ đội') + ' – ' + (meta?.team2Name || 'Chờ đội')
                          }
                          className="overflow-hidden rounded-lg border bg-card text-sm"
                        >
                          <div className="flex items-center justify-between gap-2 border-b bg-muted/40 px-3 py-2 text-xs">
                            <span>
                              {f.thirdPlace
                                ? 'Tranh hạng ba'
                                : f.group
                                  ? data.saved.groups.find((g) => g.number === f.group)?.name
                                  : meta?.roundName || 'Loại trực tiếp'}
                            </span>
                            <span>{statuses[match.matchStatus] || match.matchStatus}</span>
                          </div>
                          {[0, 1].map((side) => {
                            const entry = side === 0 ? match.homeEntryId : match.awayEntryId;
                            const known =
                              side === 0
                                ? meta?.team1TournamentTeamId
                                : meta?.team2TournamentTeamId;
                            const name =
                              entry && known === entry
                                ? side === 0
                                  ? meta.team1Name
                                  : meta.team2Name
                                : null;
                            const source = data.saved.sources.find(
                              (s) =>
                                s.fixture === f.number &&
                                s.slot === (side === 0 ? 'TEAM1' : 'TEAM2'),
                            );
                            const previous = data.saved.fixtures.find(
                              (item) => item.number === source?.sourceFixture,
                            );
                            const previousMeta = previous ? data.metadata.get(previous.id) : null;
                            const previousName =
                              previousMeta?.team1Name && previousMeta?.team2Name
                                ? previousMeta.team1Name + ' – ' + previousMeta.team2Name
                                : 'cặp đấu trước';
                            const pending =
                              source?.kind === 'Winner'
                                ? 'Đội thắng ' + previousName
                                : source?.kind === 'Loser'
                                  ? 'Đội thua ' + previousName
                                  : 'Chờ đội vượt qua vòng bảng';
                            return (
                              <div
                                key={side}
                                className={cn(
                                  'flex items-center justify-between gap-3 px-3 py-3',
                                  side === 1 && 'border-t',
                                  entry &&
                                    match.winnerEntryId === entry &&
                                    'bg-emerald-500/10 font-semibold',
                                )}
                              >
                                <span>{name || (entry ? 'Chưa cập nhật tên đội' : pending)}</span>
                                <span className="font-mono">
                                  {(side === 0 ? match.homeScore : match.awayScore) ?? '—'}
                                </span>
                              </div>
                            );
                          })}
                          <p className="border-t px-3 py-2 text-xs text-muted-foreground">
                            {meta?.courtName || 'Chưa có sân'} · {scheduled(meta?.scheduledStartAt)}
                          </p>
                        </article>
                      );
                    })}
                </div>
              </section>
            ))}
          </div>
        </div>
      )}
    </section>
  );
}
