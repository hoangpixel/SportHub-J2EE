import { recordedTime } from '@/services/rank-history-contract';
import { useState } from 'react';
import { Link } from 'react-router-dom';
import { ReadState, SeasonPager, useSeasonRead } from '@/components/shared/season-ui';
import { RankBadge, RankEmblem } from '@/components/shared/rank-emblem';
import { getRankAsset } from '@/services/rank-assets';
import PrivateTextPreview from '@/components/shared/private-text-preview';
import { Badge } from '@/components/ui/badge';
import { seasonService } from '@/services/seasonService';
import SearchableSelect from '@/components/shared/searchable-select';
import {
  Swords,
  Trophy,
  X,
  Minus,
  Flag,
  CircleHelp,
  Users,
  ShieldAlert,
  CalendarDays,
  Layers3,
  Clock3,
  Ellipsis,
} from 'lucide-react';

const results = { WIN: 'Thắng', LOSS: 'Thua', DRAW: 'Hòa', FORFEIT: 'Xử lý bỏ cuộc' };
export function MatchResultBadge({ result }) {
  const styles = {
    WIN: 'border-emerald-200/80 bg-emerald-50 text-emerald-800 dark:border-emerald-800 dark:bg-emerald-950/50 dark:text-emerald-200',
    LOSS: 'border-rose-200/80 bg-rose-50 text-rose-800 dark:border-rose-800 dark:bg-rose-950/50 dark:text-rose-200',
    DRAW: 'border-amber-200/80 bg-amber-50 text-amber-900 dark:border-amber-800 dark:bg-amber-950/50 dark:text-amber-200',
    FORFEIT:
      'border-slate-200 bg-slate-50 text-slate-700 dark:border-slate-700 dark:bg-slate-900 dark:text-slate-200',
  };
  const Icon = { WIN: Trophy, LOSS: X, DRAW: Minus, FORFEIT: Flag }[result] ?? CircleHelp;
  return (
    <Badge
      variant="outline"
      className={`h-auto min-h-7 gap-1.5 rounded-md border px-2 py-1 text-xs font-semibold ${styles[result] ?? 'border-border bg-muted text-muted-foreground'}`}
    >
      <span className="grid size-4 shrink-0 place-items-center rounded-sm bg-current/10">
        <Icon className="size-3" aria-hidden="true" />
      </span>
      {results[result] ?? 'Chưa xác minh'}
    </Badge>
  );
}
export function MatchPlayedTime({ value }) {
  const full = recordedTime(value);
  const match = typeof value === 'string' && value.match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}:\d{2})/);
  const compact = match ? `${match[3]}/${match[2]}/${match[1]} · ${match[4]}` : full;
  return (
    <time dateTime={value} className="block tabular-nums">
      <PrivateTextPreview value={full} displayValue={compact} label="Thời gian thi đấu" />
    </time>
  );
}
const ratingVerified = (m) =>
  m.ranked === true && [m.ratingBefore, m.ratingAfter, m.ratingChange].every(Number.isInteger);
const deltaText = (m) =>
  !ratingVerified(m) || m.ratingChange == null
    ? '—'
    : m.ratingChange > 0
      ? `+${m.ratingChange}`
      : m.ratingChange;
const deltaColor = (m) =>
  !ratingVerified(m)
    ? 'text-muted-foreground'
    : m.ratingChange > 0
      ? 'text-primary'
      : m.ratingChange < 0
        ? 'text-destructive'
        : 'text-foreground';
function TieBreak({ match: m }) {
  return m.wonTieBreak != null ? (
    <p className="mt-2 text-xs leading-relaxed text-muted-foreground">
      {m.wonTieBreak ? 'Thắng' : 'Thua'} tie-break · Elo tính hòa
    </p>
  ) : null;
}
export function HistoryText({
  value,
  label,
  centered = false,
  emphasis = false,
  displayValue,
  multiline = false,
}) {
  return (
    <div
      className={`min-w-0 ${centered ? '[&_button]:text-center' : '[&_button]:text-left'} ${emphasis ? '[&_button]:text-sm [&_button]:font-semibold [&_button]:text-foreground' : '[&_button]:text-xs'}`}
    >
      <PrivateTextPreview
        value={value}
        displayValue={displayValue}
        multiline={multiline}
        label={label}
      />
    </div>
  );
}
function HistoricalTier({ match: m, column = false }) {
  if (!ratingVerified(m) || !m.rankTierAfter)
    return (
      <span className="text-xs text-muted-foreground">
        {ratingVerified(m) ? 'Chưa có bậc' : 'Chưa xác minh Elo'}
      </span>
    );
  return column ? (
    <div className="flex min-w-0 flex-col items-center gap-2">
      <RankEmblem tier={m.rankTierAfter} size="lg" />
      <div className="w-full min-w-0">
        <HistoryText
          value={getRankAsset(m.rankTierAfter).label}
          label="Bậc sau trận"
          centered
          emphasis
        />
      </div>
    </div>
  ) : (
    <RankBadge tier={m.rankTierAfter} size="lg" />
  );
}
export function MatchEloMovement({ match: m, centered = false }) {
  return (
    <div className="min-w-0 space-y-2">
      {m.ranked === false && <p className="text-xs text-muted-foreground">Không tính Elo</p>}
      <p
        className={`flex flex-wrap items-baseline gap-x-1.5 text-base font-semibold tabular-nums ${centered ? 'justify-center' : ''}`}
      >
        <span>
          <span className="sr-only">Elo trước: </span>
          {m.ranked !== false && Number.isInteger(m.ratingBefore) ? m.ratingBefore : '—'}
        </span>
        <span aria-hidden="true" className="text-muted-foreground">
          →
        </span>
        <span>
          <span className="sr-only">Elo sau: </span>
          {m.ranked !== false && Number.isInteger(m.ratingAfter) ? m.ratingAfter : '—'}
        </span>
      </p>
      <p className={`text-sm font-bold tabular-nums ${deltaColor(m)}`}>
        <span className="sr-only">Thay đổi Elo: </span>
        {deltaText(m)}
      </p>
    </div>
  );
}
function HistoryMore({ value, label, icon, content, centered }) {
  return (
    <div className={'mt-auto flex pt-2 ' + (centered ? 'justify-center' : 'justify-start')}>
      <PrivateTextPreview
        value={value}
        label={label}
        icon={icon}
        content={content}
        displayValue={<Ellipsis className="size-4" aria-hidden="true" />}
        triggerClassName="inline-flex h-7 w-11 shrink-0 cursor-pointer items-center justify-center rounded-full border border-emerald-200 bg-emerald-50/70 text-emerald-700 shadow-xs transition-colors hover:border-emerald-400 hover:bg-emerald-100 aria-expanded:border-emerald-500 aria-expanded:bg-emerald-100 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring dark:border-emerald-800 dark:bg-emerald-950/30 dark:text-emerald-300 dark:hover:bg-emerald-900/50"
      />
    </div>
  );
}
const shortText = (value) => (value.length > 26 ? value.slice(0, 25).trimEnd() + '…' : value);
function MatchDetails({ match: m, sport }) {
  const parts =
    typeof m.playedAt === 'string' && m.playedAt.match(/^(\d{4})-(\d{2})-(\d{2})T(\d{2}:\d{2})/);
  const date = parts ? `${parts[3]}/${parts[2]}/${parts[1]}` : 'Chưa cập nhật';
  const time = parts ? parts[4] : 'Chưa cập nhật';
  const round = (m.roundName || 'Chưa cập nhật vòng').replace(/^Round\s+(\d+)/i, 'Vòng $1');
  return (
    <div className="max-h-[min(32rem,65dvh)] space-y-4 overflow-y-auto p-4 sm:p-5">
      <section className="relative overflow-hidden rounded-xl border border-emerald-200 bg-gradient-to-br from-emerald-50 to-teal-50/40 p-4 dark:border-emerald-800 dark:from-emerald-950/40 dark:to-teal-950/20">
        <Trophy
          className="pointer-events-none absolute -bottom-2 -right-2 size-20 rotate-12 text-emerald-600/10"
          aria-hidden="true"
        />
        <p className="relative mb-1.5 text-[10px] font-bold uppercase tracking-widest text-emerald-700 dark:text-emerald-300">
          Giải đấu
        </p>
        <p className="relative break-words text-base font-extrabold leading-snug text-foreground">
          {m.tournamentName || 'Chưa cập nhật tên giải'}
        </p>
        <div className="relative mt-3 flex flex-wrap gap-1.5">
          <span className="rounded-md border border-emerald-200 bg-background/80 px-2 py-1 text-xs font-semibold text-emerald-800 dark:border-emerald-800 dark:text-emerald-200">
            {sport}
          </span>
          <span className="rounded-md border bg-background/80 px-2 py-1 text-xs font-semibold">
            {round}
          </span>
        </div>
      </section>
      <section className="rounded-xl border bg-muted/25 px-3.5 py-3">
        <p className="mb-1.5 flex items-center gap-1.5 text-[11px] font-semibold uppercase tracking-wide text-muted-foreground">
          <Swords className="size-3.5" aria-hidden="true" />
          Cặp đấu
        </p>
        <p className="break-words text-sm font-bold leading-relaxed">
          {m.matchName ||
            (m.ownTeamName && m.opponentName
              ? `${m.ownTeamName} – ${m.opponentName}`
              : 'Chưa cập nhật tên trận')}
        </p>
      </section>
      <section className="flex items-start gap-2.5 px-1">
        <span className="mt-0.5 flex size-7 shrink-0 items-center justify-center rounded-lg bg-muted">
          <Layers3 className="size-4 text-muted-foreground" aria-hidden="true" />
        </span>
        <div className="min-w-0">
          <p className="text-[11px] font-semibold text-muted-foreground">Mùa giải</p>
          <p className="mt-0.5 break-words text-sm font-semibold leading-relaxed">
            {m.seasonName || 'Chưa cập nhật tên mùa'}
          </p>
        </div>
      </section>
      <dl className="grid grid-cols-2 gap-2 border-t pt-3">
        {[
          [CalendarDays, 'Ngày thi đấu', date],
          [Clock3, 'Giờ thi đấu', time],
        ].map(([Icon, label, value]) => (
          <div key={label} className="min-w-0 rounded-xl bg-muted/40 px-3 py-2.5">
            <dt className="mb-1.5 flex items-center gap-1.5 text-[11px] text-muted-foreground">
              <Icon className="size-3.5 shrink-0" aria-hidden="true" />
              {label}
            </dt>
            <dd className="text-sm font-bold tabular-nums">{value}</dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
function MatchIdentity({ match: m, sports, centered = false }) {
  const sport =
    m.sportName || sports.find((s) => Number(s.id) === Number(m.sportId))?.name || 'Chưa rõ môn';
  const details = [
    m.tournamentName || 'Chưa có tên giải',
    sport,
    m.seasonName || 'Chưa cập nhật tên mùa',
    m.matchName ||
      (m.ownTeamName && m.opponentName
        ? `${m.ownTeamName} – ${m.opponentName}`
        : 'Chưa cập nhật tên trận'),
    (m.roundName || 'Chưa rõ vòng').replace(/^Round\s+(\d+)/i, 'Vòng $1'),
    recordedTime(m.playedAt),
  ]
    .filter(Boolean)
    .join('\n');
  return (
    <div className="flex min-h-[100px] min-w-0 flex-col gap-1.5">
      <h3 className="min-w-0">
        <HistoryText
          value={m.tournamentName || 'Chưa có tên giải'}
          displayValue={shortText(m.tournamentName || 'Chưa có tên giải')}
          label="Giải đấu"
          centered={centered}
          emphasis
        />
      </h3>
      <div className={centered ? '[&_button]:text-center' : ''}>
        <MatchPlayedTime value={m.playedAt} />
      </div>
      {m.matchDetailUrl && /^\/matches\/\d+$/.test(m.matchDetailUrl) && (
        <Link to={m.matchDetailUrl} className="inline-block text-xs text-primary underline">
          Xem chi tiết
        </Link>
      )}
      <HistoryMore
        value={details}
        label="Chi tiết trận đấu"
        icon={Swords}
        content={<MatchDetails match={m} sport={sport} />}
        centered={centered}
      />
    </div>
  );
}
function TeamDetails({ match: m }) {
  return (
    <div className="max-h-[min(32rem,65dvh)] space-y-4 overflow-y-auto p-4 sm:p-5">
      <div className="grid gap-2.5">
        {[
          [
            'Đội của bạn',
            m.ownTeamName,
            'border-emerald-200 bg-emerald-50/70 dark:border-emerald-800 dark:bg-emerald-950/30',
          ],
          ['Đối thủ', m.opponentName, 'border-border bg-muted/30'],
        ].map(([label, name, tone]) => (
          <section key={label} className={'rounded-xl border px-3.5 py-3 ' + tone}>
            <p className="mb-1 text-[11px] font-semibold uppercase tracking-wider text-muted-foreground">
              {label}
            </p>
            <p className="break-words text-sm font-bold leading-relaxed text-foreground">
              {name || 'Chưa cập nhật'}
            </p>
          </section>
        ))}
      </div>
      <div className="space-y-3">
        {[
          ['Người chơi phía chủ nhà', m.homePlayers],
          ['Người chơi phía khách', m.awayPlayers],
        ].map(([label, players]) => (
          <section key={label}>
            <h4 className="mb-2 flex items-center gap-1.5 text-xs font-semibold text-muted-foreground">
              <Users className="size-3.5" aria-hidden="true" />
              {label}
            </h4>
            <div className="flex flex-wrap gap-1.5">
              {players ? (
                players.split(',').map((name, index) => (
                  <span
                    key={index}
                    className="max-w-full break-words rounded-lg border bg-background px-2.5 py-1.5 text-xs font-semibold text-foreground shadow-xs"
                  >
                    {name.trim()}
                  </span>
                ))
              ) : (
                <span className="text-xs text-muted-foreground">Chưa cập nhật</span>
              )}
            </div>
          </section>
        ))}
      </div>
      {m.evidenceStatus === 'LEGACY_PARTICIPANT' && (
        <div className="flex items-start gap-2 rounded-xl border border-amber-200 bg-amber-50/70 p-3 text-xs leading-relaxed text-amber-900 dark:border-amber-800 dark:bg-amber-950/30 dark:text-amber-200">
          <ShieldAlert className="mt-0.5 size-4 shrink-0" aria-hidden="true" />
          <div>
            <p className="font-bold">Chưa xác minh biên nhận</p>
            <p className="mt-0.5">Lịch sử người tham gia; chưa xác minh biên nhận kết quả.</p>
          </div>
        </div>
      )}
    </div>
  );
}
function MatchTeams({ match: m, centered = false }) {
  const details = [
    `Đội của bạn: ${m.ownTeamName || 'Chưa cập nhật'}`,
    `Đối thủ: ${m.opponentName || 'Chưa xác định'}`,
    `Người chơi phía chủ nhà: ${m.homePlayers || 'Chưa cập nhật'}`,
    `Người chơi phía khách: ${m.awayPlayers || 'Chưa cập nhật'}`,
    m.evidenceStatus === 'LEGACY_PARTICIPANT'
      ? 'Lịch sử người tham gia; chưa xác minh biên nhận kết quả.'
      : null,
  ]
    .filter(Boolean)
    .join('\n');
  return (
    <div className="flex min-h-[100px] min-w-0 flex-col gap-1.5">
      <HistoryText
        value={m.ownTeamName || 'Đội chưa cập nhật'}
        displayValue={shortText(m.ownTeamName || 'Đội chưa cập nhật')}
        label="Đội của bạn"
        centered={centered}
        emphasis
      />
      <HistoryText
        value={m.opponentName || 'Chưa xác định'}
        displayValue={'vs ' + shortText(m.opponentName || 'Chưa xác định')}
        label="Đối thủ"
        centered={centered}
      />
      <HistoryMore
        value={details}
        label="Chi tiết hai đội"
        icon={Users}
        content={<TeamDetails match={m} />}
        centered={centered}
      />
    </div>
  );
}
const matchScore = (m) => m.score ?? '—';
export function MatchHistoryTable({ items = [], sports = [] }) {
  if (!items.length)
    return (
      <div role="status" className="rounded-xl border border-dashed bg-card px-5 py-10 text-center">
        <Swords className="mx-auto mb-4 size-10 text-primary" aria-hidden="true" />
        <p className="font-semibold">Không có trận đã hoàn tất phù hợp bộ lọc.</p>
        <p className="mt-2 text-sm text-muted-foreground">
          Thử chọn môn, mùa giải hoặc kết quả khác để xem các trận đấu.
        </p>
      </div>
    );
  return (
    <>
      <p className="text-xs text-muted-foreground">
        Thời gian theo múi giờ địa phương ({Intl.DateTimeFormat().resolvedOptions().timeZone}).
      </p>
      <div className="grid gap-4 lg:grid-cols-2 xl:hidden">
        {items.map((m) => (
          <article
            key={m.matchId}
            aria-label={`Trận #${m.matchId}`}
            className="min-w-0 space-y-4 rounded-2xl border bg-card p-4 sm:p-5"
          >
            <header className="flex items-start justify-between gap-3">
              <MatchIdentity match={m} sports={sports} />
              <MatchResultBadge result={m.result} />
            </header>
            <div className="rounded-xl bg-muted/30 p-3">
              <MatchTeams match={m} />
              <p className="mt-3 text-2xl font-bold tabular-nums">
                <span className="sr-only">Tỷ số: </span>
                {matchScore(m)}
              </p>
              <TieBreak match={m} />
            </div>
            <div className="border-t pt-3">
              <p className="mb-2 text-xs text-muted-foreground">Biến động Elo</p>
              <MatchEloMovement match={m} />
              <div className="mt-2">
                <HistoricalTier match={m} />
              </div>
            </div>
          </article>
        ))}
      </div>
      <div className="hidden rounded-xl border xl:block">
        <table className="account-history-table w-full table-fixed text-center text-sm">
          <caption className="sr-only">Kết quả và Elo từ biên nhận lịch sử từng trận</caption>
          <colgroup>
            {[23, 21, 13, 9, 20, 14].map((width, i) => (
              <col key={i} style={{ width: `${width}%` }} />
            ))}
          </colgroup>
          <thead className="bg-muted/40">
            <tr>
              {['Trận đấu', 'Hai đội', 'Kết quả', 'Tỷ số', 'Biến động Elo', 'Rank'].map((label) => (
                <th scope="col" key={label} className="p-3 font-semibold">
                  {label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {items.map((m) => (
              <tr key={m.matchId} className="border-t hover:bg-muted/30">
                <td className="p-3">
                  <MatchIdentity match={m} sports={sports} centered />
                </td>
                <td className="p-3">
                  <MatchTeams match={m} centered />
                </td>
                <td className="p-3">
                  <MatchResultBadge result={m.result} />
                  <TieBreak match={m} />
                </td>
                <td className="p-3 font-semibold tabular-nums [overflow-wrap:anywhere]">
                  {matchScore(m)}
                </td>
                <td className="p-3">
                  <MatchEloMovement match={m} centered />
                </td>
                <td className="p-3">
                  <HistoricalTier match={m} column />
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </>
  );
}
