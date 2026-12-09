import { useContext, useEffect, useState } from 'react';
import { TournamentDetailReads } from '@/services/tournamentDetailReads';
import { Button } from '@/components/ui/button';
import { CompetitionPresentation } from '@/components/tournaments/TournamentResultsView';
import { structureSourceLabels } from '@/components/tournaments/competition-display';
import { getCompetition } from '@/services/tournamentCompetitionService';
import { validateResults } from '@/services/tournamentResultsService';
import { getStructure } from '@/services/tournamentStartService';
import { fixtures, readCompetition } from '@/services/tournamentResultV2Service';

function presentation(saved, competition, metadata, publicView) {
  const matchResults = new Map(competition.matches.map((m) => [m.matchId, m]));
  const nextMatches = new Map(saved.sources.filter((s) => s.kind === 'Winner').map((s) => [s.sourceFixture, s]));
  const fixtureIds = new Map(saved.fixtures.map((f) => [f.number, f.id]));
  const savedEntryIds = new Set(saved.entrants.map(({ entryId }) => entryId));
  const entries = new Map((publicView?.entries ?? []).filter((entry) => savedEntryIds.has(entry.entryId))
    .map((entry) => [entry.entryId, entry]));
  const publicMatches = new Map((publicView?.rounds ?? []).flatMap((round) =>
    round.matches.map((match) => [match.id, match]),
  ));
  const knockoutFixtures = saved.fixtures.filter((f) => f.group == null && !f.thirdPlace);
  const terminal = knockoutFixtures.filter((f) => !nextMatches.has(f.number));
  const final = terminal.length === 1 ? terminal[0] : null;
  const matches = saved.fixtures.map((f) => {
    const result = matchResults.get(f.id);
    if (!result || (result.fixture != null && result.fixture !== f.number)) {
      throw Error('INVALID_V2_RESPONSE');
    }
    const meta = metadata.get(f.id);
    const publicMatch = publicMatches.get(f.id);
    const courtName = meta?.courtName || (meta?.courtId != null
      ? (String(meta.courtId) === publicMatch?.courtId && publicMatch.courtName) || 'Sân #' + meta.courtId
      : null);
    const authenticName = (side) => {
      const entryId = side === 1 ? result.homeEntryId : result.awayEntryId;
      const publicEntry = entries.get(entryId);
      const name = entryId && meta?.[`team${side}TournamentTeamId`] === entryId
        ? meta[`team${side}Name`] || publicEntry?.name : publicEntry?.name;
      if (name) entries.set(entryId, { entryId, name, logoUrl: publicEntry?.logoUrl ?? null });
      return name;
    };
    const next = nextMatches.get(f.number);
    return {
      id: f.id, group: f.group, roundNumber: f.round, matchNumber: f.matchNumber,
      isFinal: f.id === final?.id, isThirdPlace: f.thirdPlace,
      status: result.matchStatus, homeEntryId: result.homeEntryId, awayEntryId: result.awayEntryId,
      winnerEntryId: result.winnerEntryId, team1Name: authenticName(1), team2Name: authenticName(2),
      team1Score: result.homeScore, team2Score: result.awayScore,
      team1LogoUrl: entries.get(result.homeEntryId)?.logoUrl, team2LogoUrl: entries.get(result.awayEntryId)?.logoUrl,
      courtName, scheduledStartAt: meta?.scheduledStartAt,
      nextMatchId: fixtureIds.get(next?.fixture), nextMatchSlot: next?.slot,
    };
  });
  const knockout = saved.rounds.map((r) => ({
    id: r.id, roundNumber: r.number, kind: 'KNOCKOUT',
    matches: matches.filter((m) => m.group == null && m.roundNumber === r.number),
  })).filter((r) => r.matches.length);
  const labels = structureSourceLabels(saved, knockout);
  const groups = saved.groups.map((g) => ({
    id: 'group:' + g.number, kind: 'GROUP', name: g.name, entryIds: g.entries,
    matches: matches.filter((m) => m.group === g.number),
  }));
  const standings = Object.fromEntries((competition.groups ?? []).map((g) => [
    'group:' + g.number,
    g.rows.map((row, index) => ({ ...row, rank: g.complete ? index + 1 : null })),
  ]));
  return {
    tournament: { id: saved.tournamentId },
    entries: saved.entrants.map(({ entryId }) => entries.get(entryId) ?? {
      entryId, name: 'Chưa cập nhật tên đội', logoUrl: null,
    }),
    standings,
    rounds: [...groups, ...knockout.map((r) => ({
      ...r, matches: r.matches.map((m) => ({ ...m, ...labels.get(m.id) })),
    }))],
  };
}

async function matchMetadata(tournamentId, signal) {
  const first = await fixtures(tournamentId, 0, signal);
  if (first.totalElements > 128) throw Error('INVALID_V2_RESPONSE');
  const rows = [...first.content];
  for (let page = 1; page < first.totalPages; page++)
    rows.push(...(await fixtures(tournamentId, page, signal)).content);
  return new Map(rows.map((row) => [row.id, row]));
}
export function VerifiedManagementBracket({ tournamentId, structure }) {
  const reads = useContext(TournamentDetailReads);
  const [data, setData] = useState(null),
    [error, setError] = useState(''),
    [loading, setLoading] = useState(false),
    [revision, setRevision] = useState(0);
  useEffect(() => {
    let active = true;
    const controller = new AbortController();
    const { signal } = controller;
    setData(null);
    setError('');
    setLoading(true);
    (async () => {
      await Promise.resolve();
      if (!active) return;
      const saved = revision === 0 && structure ? structure : await (reads
        ? reads.read('structure', (requestSignal) => getStructure(tournamentId, requestSignal), revision > 0)
        : getStructure(tournamentId));
      if (!active) return;
      const [competition, metadata, publicView] = await Promise.all([
        saved.competition
          ? Promise.resolve(validateResults(saved.competition))
          : readCompetition(tournamentId, saved.fixtures[0].id),
        matchMetadata(tournamentId, signal),
        (reads
          ? reads.read('competition', (requestSignal) => getCompetition(String(tournamentId), requestSignal), revision > 0)
          : getCompetition(String(tournamentId), signal)).catch(() => null),
      ]);
      if (
        competition.tournamentId !== String(tournamentId) ||
        competition.startCommandId !== saved.commandId ||
        competition.generationFingerprint !== saved.generationFingerprint
      )
        throw Error('INVALID_V2_RESPONSE');
      if (active) setData(presentation(saved, competition, metadata, publicView));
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
      controller.abort();
    };
  }, [tournamentId, structure, revision]);
  return (
    <section aria-label="Sơ đồ thi đấu" className="min-w-0 space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h3 className="font-semibold">Sơ đồ thi đấu</h3>
        <Button variant="outline" disabled={loading} onClick={() => setRevision((value) => value + 1)}>
          Tải lại sơ đồ
        </Button>
      </div>
      {loading && <p role="status">Đang tải sơ đồ thi đấu…</p>}
      {error && <p role="alert">{error}</p>}
      {data && <CompetitionPresentation {...data} />}
    </section>
  );
}
