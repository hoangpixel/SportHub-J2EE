import { sortSportOptions } from '@/services/sport-options';
import { rankTierLabel } from '@/services/rank-appearance';
import { EloValue } from '@/components/shared/rank-tier';
import { ProfileRankView } from './profile-rank-view';
import { SeasonPicker } from '@/components/shared/season-picker';
import { SportPicker } from '@/components/shared/sport-picker';
import { RankEmblem, RankPreview } from '@/components/shared/rank-emblem';
import PlayerPreview from '@/components/shared/player-preview';
import { useSportSeason } from '@/components/shared/use-sport-season';
import { seasonService } from '@/services/seasonService';
import { useSeasonRead, ReadState, DataNotice } from '@/components/shared/season-ui';
import { useEffect, useState, useId } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowDownRight,
  ArrowRight,
  ArrowUpRight,
  ChevronLeft,
  ChevronRight,
  CircleAlert,
  Medal,
  RefreshCw,
  Shield,
  Trophy,
  Users,
} from 'lucide-react';
import { getSports } from '@/services/sportService';
import { getMyRank, getLeaderboard } from '@/services/rankService';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';
import { Badge, badgeVariants } from '@/components/ui/badge';
import { Button, buttonVariants } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Skeleton } from '@/components/ui/skeleton';
import { cn } from '@/services/utils';

const tierStyles = {
  IRON: 'border-zinc-200 bg-zinc-100 text-zinc-700 dark:border-zinc-700 dark:bg-zinc-800 dark:text-zinc-200',
  BRONZE:
    'border-orange-200 bg-orange-50 text-orange-800 dark:border-orange-900 dark:bg-orange-950 dark:text-orange-200',
  SILVER:
    'border-slate-200 bg-slate-100 text-slate-700 dark:border-slate-700 dark:bg-slate-800 dark:text-slate-200',
  GOLD: 'border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-900 dark:bg-amber-950 dark:text-amber-200',
  PLATINUM:
    'border-teal-200 bg-teal-50 text-teal-800 dark:border-teal-900 dark:bg-teal-950 dark:text-teal-200',
  EMERALD:
    'border-emerald-200 bg-emerald-50 text-emerald-800 dark:border-emerald-900 dark:bg-emerald-950 dark:text-emerald-200',
  DIAMOND:
    'border-sky-200 bg-sky-50 text-sky-800 dark:border-sky-900 dark:bg-sky-950 dark:text-sky-200',
  MASTER:
    'border-violet-200 bg-violet-50 text-violet-800 dark:border-violet-900 dark:bg-violet-950 dark:text-violet-200',
  GRANDMASTER:
    'border-rose-200 bg-rose-50 text-rose-800 dark:border-rose-900 dark:bg-rose-950 dark:text-rose-200',
  CHALLENGER:
    'border-amber-200 bg-amber-50 text-amber-800 dark:border-amber-900 dark:bg-amber-950 dark:text-amber-200',
};
const medalStyles = [
  'text-amber-600 dark:text-amber-400',
  'text-slate-500 dark:text-slate-300',
  'text-orange-700 dark:text-orange-400',
];
const numberFormat = new Intl.NumberFormat('vi-VN');
const formatNumber = (value) =>
  typeof value === 'number' && Number.isFinite(value) ? numberFormat.format(value) : '—';

function TierBadge({ tier, className }) {
  return (
    <RankPreview
      tier={tier}
      className={cn(
        badgeVariants({ variant: 'outline' }),
        'h-auto min-h-6 max-w-full px-2 py-0.5 text-[11px] font-semibold tracking-wide',
        tierStyles[tier],
        className,
      )}
    >
      <RankEmblem tier={tier} size="sm" decorative enablePreview={false} />
      <span className="truncate">{tier ? rankTierLabel(tier) : 'Chưa có hạng'}</span>
    </RankPreview>
  );
}

function RankSummary({ rank, full }) {
  const titleId = useId();
  const stats = [
    { label: 'Thắng', value: rank.wins, icon: ArrowUpRight },
    { label: 'Thua', value: rank.losses, icon: ArrowDownRight },
    ...(full && typeof rank.rankedMatches === 'number'
      ? [{ label: 'Trận ranked', value: rank.rankedMatches, icon: Trophy }]
      : []),
  ];
  return (
    <Card role="region" aria-labelledby={titleId} className="shadow-sm">
      <CardContent
        className={cn(
          'space-y-5',
          full &&
            'lg:grid lg:grid-cols-[minmax(0,1fr)_minmax(0,1.4fr)] lg:items-center lg:gap-8 lg:space-y-0',
        )}
      >
        <div className="min-w-0 space-y-4">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <h3 id={titleId} className="text-sm font-semibold">
              Thành tích của bạn
            </h3>
            {!full && <TierBadge tier={rank.rankTier} />}
          </div>
          <div className="flex items-center gap-4">
            <RankEmblem tier={rank.rankTier} size="hero" />
            <div className="min-w-0">
              {full && (
                <p className="mb-1 text-sm font-semibold">
                  {rank.rankTier ? rankTierLabel(rank.rankTier) : 'Chưa có hạng'}
                </p>
              )}
              <p
                className={cn(
                  'break-all font-bold tracking-tight tabular-nums',
                  full ? 'text-4xl' : 'text-3xl',
                )}
              >
                {formatNumber(rank.ratingPoints)}
              </p>
              <p className="mt-1 text-xs text-muted-foreground">
                {full ? 'Rating Points · Rank hiện tại, thống kê tích lũy' : 'Rating Points'}
              </p>
            </div>
          </div>
        </div>
        <dl
          className={cn(
            'grid gap-3',
            stats.length === 3 ? 'grid-cols-2 sm:grid-cols-3' : 'grid-cols-2',
          )}
        >
          {stats.map(({ label, value, icon: Icon }, i) => (
            <div
              key={label}
              className={cn(
                'min-w-0 rounded-xl border border-border bg-muted/30 p-3 sm:p-4',
                stats.length === 3 && i === 2 && 'col-span-2 sm:col-span-1',
              )}
            >
              <dt className="flex items-center gap-1.5 text-xs text-muted-foreground">
                <Icon aria-hidden="true" className="size-3.5 shrink-0" />
                {label}
              </dt>
              <dd className="mt-2 break-all text-2xl font-semibold tabular-nums">
                {formatNumber(value)}
              </dd>
            </div>
          ))}
        </dl>
      </CardContent>
    </Card>
  );
}

function LoadingRank({ full }) {
  return (
    <div role="status" aria-live="polite" className="space-y-5">
      <span className="sr-only">Đang tải xếp hạng...</span>
      <div aria-hidden="true" className="rounded-xl border border-border bg-card p-5 space-y-4">
        <Skeleton className="h-4 w-36 motion-reduce:animate-none" />
        <Skeleton className="h-10 w-28 motion-reduce:animate-none" />
        <div className="grid grid-cols-2 gap-3">
          <Skeleton className="h-20 motion-reduce:animate-none" />
          <Skeleton className="h-20 motion-reduce:animate-none" />
        </div>
      </div>
      {full && (
        <div
          aria-hidden="true"
          className="rounded-xl border border-border bg-card px-5 divide-y divide-border"
        >
          {Array.from({ length: 4 }, (_, i) => (
            <div key={i} className="flex items-center gap-3 py-5">
              <Skeleton className="size-9 shrink-0 rounded-full motion-reduce:animate-none" />
              <Skeleton className="h-4 w-1/3 motion-reduce:animate-none" />
              <Skeleton className="ml-auto h-5 w-12 motion-reduce:animate-none" />
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

function StateCard({ error = false, title, children, onRetry }) {
  const Icon = error ? CircleAlert : Trophy;
  return (
    <div
      role={error ? 'alert' : 'status'}
      className="rounded-xl border border-border bg-card px-5 py-10 text-center"
    >
      <div className="mx-auto mb-4 flex size-11 items-center justify-center rounded-full bg-muted">
        <Icon aria-hidden="true" className="size-5 text-muted-foreground" />
      </div>
      <p className="break-words text-sm font-semibold">{title}</p>
      <p className="mx-auto mt-2 max-w-md text-sm leading-relaxed text-muted-foreground">
        {children}
      </p>
      {onRetry && (
        <Button type="button" variant="outline" size="lg" className="mt-5" onClick={onRetry}>
          <RefreshCw aria-hidden="true" />
          Thử lại
        </Button>
      )}
    </div>
  );
}

function Leaderboard({
  rows,
  rank,
  page,
  pages,
  pageSize,
  total,
  sportName,
  onPageChange,
  historical = false,
  seasonal = false,
}) {
  return (
    <div className="min-w-0 overflow-x-auto rounded-xl border border-border bg-card shadow-sm">
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-border px-4 py-5 sm:px-6">
        <div>
          <h2 className="font-semibold">Bảng xếp hạng</h2>
          <p className="mt-1 text-xs text-muted-foreground">
            {historical
              ? 'Thứ hạng và Elo cuối mùa đã chốt.'
              : seasonal
                ? 'Elo hiện tại của người tham gia; số trận, thắng, thua và hòa chỉ tính trong mùa đã chọn.'
                : 'Rank hiện tại và thống kê tích lũy của môn đang chọn.'}
          </p>
        </div>
        {typeof total === 'number' && (
          <Badge variant="secondary" className="h-7 gap-1.5">
            <Users aria-hidden="true" />
            {formatNumber(total)} người chơi
          </Badge>
        )}
      </div>
      {!rows.length ? (
        <StateCard title="Chưa có người chơi được xếp hạng">
          Bảng xếp hạng của môn này sẽ hiển thị khi có dữ liệu rank.
        </StateCard>
      ) : (
        <table className="w-full min-w-[950px] table-fixed text-center text-sm [&_th]:text-center [&_th]:align-middle [&_td]:text-center [&_td]:align-middle">
          <caption className="sr-only">Xếp hạng người chơi môn {sportName}</caption>
          <colgroup>
            {['6%', '30%', '13%', '19%', '8%', '8%', '8%', '8%'].map((width, i) => (
              <col key={i} style={{ width }} />
            ))}
          </colgroup>
          <thead className="border-b bg-muted/30 text-sm text-muted-foreground">
            <tr>
              {[
                'Hạng',
                'Người chơi',
                historical ? 'Elo cuối mùa' : 'Elo hiện tại',
                'Bậc',
                'Trận',
                'Thắng',
                'Thua',
                'Hòa',
              ].map((label) => (
                <th scope="col" className="p-3 whitespace-nowrap" key={label}>
                  {label}
                </th>
              ))}
            </tr>
          </thead>
          <tbody className="divide-y divide-border/70">
            {rows.map((row, i) => {
              const position = seasonal ? row.position : page * pageSize + i + 1;
              const current =
                rank?.userId != null &&
                row.userId != null &&
                String(rank.userId) === String(row.userId);
              return (
                <tr
                  key={row.userId}
                  aria-current={current ? 'true' : undefined}
                  className={cn(
                    'transition-colors',
                    current
                      ? 'bg-primary/10 hover:bg-primary/15 dark:bg-primary/15 dark:hover:bg-primary/20'
                      : 'hover:bg-muted/40',
                  )}
                >
                  <td
                    className={cn(
                      'py-4 text-center',
                      current && '[box-shadow:inset_4px_0_0_var(--primary)]',
                    )}
                  >
                    <span className="inline-flex flex-col items-center gap-0.5 font-semibold tabular-nums">
                      {position <= 3 && (
                        <Medal
                          aria-hidden="true"
                          className={cn('size-4', medalStyles[position - 1])}
                        />
                      )}
                      {position}
                    </span>
                  </td>
                  <td className="min-w-0 px-3 py-4">
                    <div className="flex min-w-0 items-center justify-center gap-2.5 sm:gap-3">
                      <div className="w-full max-w-full min-w-0">
                        <PlayerPreview player={row} current={current} />
                        <div className="mt-1 sm:hidden">
                          <TierBadge tier={row.rankTier} />
                        </div>
                      </div>
                    </div>
                  </td>
                  <td className="p-3">
                    <EloValue value={row.ratingPoints} tier={row.rankTier} />
                  </td>
                  <td className="hidden p-3 sm:table-cell">
                    <TierBadge tier={row.rankTier} />
                  </td>
                  {['rankedMatches', 'wins', 'losses', 'draws'].map((key) => (
                    <td key={key} className="p-3 tabular-nums">
                      {formatNumber(row[key])}
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
      {pages > 1 && (
        <nav
          aria-label="Phân trang bảng xếp hạng"
          className="flex flex-wrap items-center justify-between gap-3 border-t border-border px-4 py-4 sm:px-6"
        >
          <span aria-live="polite" className="text-xs text-muted-foreground">
            Trang <span className="font-medium text-foreground">{page + 1}</span> / {pages}
          </span>
          <div className="flex gap-2">
            <Button
              type="button"
              variant="outline"
              size="lg"
              disabled={page === 0}
              onClick={() => onPageChange(page - 1)}
            >
              <ChevronLeft aria-hidden="true" />
              Trước
            </Button>
            <Button
              type="button"
              variant="outline"
              size="lg"
              disabled={page + 1 >= pages}
              onClick={() => onPageChange(page + 1)}
            >
              Sau
              <ChevronRight aria-hidden="true" />
            </Button>
          </div>
        </nav>
      )}
    </div>
  );
}

export default function RankPanel({ variant = 'compact' }) {
  const full = variant === 'full';
  const sportLabelId = useId();
  const [sports, setSports] = useState([]),
    [sportId, setSportId] = useState('');
  const [page, setPage] = useState(0),
    [result, setResult] = useState(null);
  const [sportsError, setSportsError] = useState(''),
    [error, setError] = useState('');
  const [sportsLoading, setSportsLoading] = useState(true),
    [loading, setLoading] = useState(false);
  const [sportsRetry, setSportsRetry] = useState(0),
    [rankRetry, setRankRetry] = useState(0);
  const seasons = useSportSeason(full ? sportId : null);
  const selected = seasons.selected;
  const seasonal = useSeasonRead(
    () =>
      full && selected
        ? seasonService.leaderboard(sportId, selected.id, { page: page + 1, size: 20 })
        : null,
    [full, sportId, selected?.id, page, rankRetry],
  );
  useEffect(() => {
    let active = true;
    setSportsLoading(true);
    setSportsError('');
    getSports('', 0, 100)
      .then(({ data }) => {
        if (!active) return;
        const items = data.content || data;
        if (!Array.isArray(items)) throw new Error('Invalid sport response');
        setSports(items);
        setSportId(String(items[0]?.id || ''));
        setPage(0);
      })
      .catch(() => {
        if (active) setSportsError('Không thể tải môn thể thao.');
      })
      .finally(() => {
        if (active) setSportsLoading(false);
      });
    return () => {
      active = false;
    };
  }, [sportsRetry]);
  useEffect(() => {
    if (!sportId) return;
    let active = true;
    setLoading(true);
    setError('');
    Promise.all([
      getMyRank(sportId).catch((e) => {
        if (e?.response?.status === 404) return { data: null };
        throw e;
      }),
      full && !selected ? getLeaderboard(sportId, page) : Promise.resolve(null),
    ])
      .then(([mine, board]) => {
        if (!active) return;
        setResult({
          sportId,
          page,
          rank: mine.data,
          rows: board?.data.content || [],
          pages: board?.data.totalPages || 0,
          pageSize: board?.data.size || 20,
          total: board?.data.totalElements,
        });
      })
      .catch((e) => {
        if (active) setError(e.response?.data?.message || 'Không thể tải xếp hạng.');
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [sportId, page, full, rankRetry, selected?.id]);
  const sportName = sports.find((s) => String(s.id) === sportId)?.name;
  const ready = result?.sportId === sportId && result?.page === page;
  const busy = sportsLoading || Boolean(sportId && !error && (loading || !ready));
  if (variant === 'profile' || variant === 'team')
    return (
      <div className="min-w-0">
        <ProfileRankView
          variant={variant}
          ranks={ready && result.rank ? [result.rank] : []}
          sports={sports}
          loading={busy}
          error={sportsError || error ? { response: { status: 503 } } : null}
          retry={() => (sportsError ? setSportsRetry((n) => n + 1) : setRankRetry((n) => n + 1))}
          selectedSportId={sportId}
          onSportChange={(value) => {
            setSportId(value);
            setPage(0);
          }}
        />
        <Link className="mt-3 inline-block text-xs font-medium text-primary underline" to="/ranks">
          Xem bảng xếp hạng
        </Link>
      </div>
    );
  return (
    <section
      aria-label="Xếp hạng theo môn"
      className={cn(
        'min-w-0 space-y-5',
        !full && 'rounded-xl border border-border bg-card p-4 sm:p-5',
      )}
    >
      <div
        className={cn(
          'flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between',
          full && 'rounded-xl border border-border bg-card p-4 sm:p-5',
        )}
      >
        {!full && (
          <div className="min-w-0">
            <h2 className="font-semibold">Xếp hạng theo môn</h2>
            <p className="mt-1 text-xs leading-relaxed text-muted-foreground">
              Theo dõi thành tích của bạn ở từng môn.
            </p>
          </div>
        )}
        <div className={cn('min-w-0 w-full space-y-1.5', full ? 'sm:w-1/2' : 'sm:w-64')}>
          {!full && (
            <label id={sportLabelId} className="text-xs font-medium text-muted-foreground">
              Môn thể thao
            </label>
          )}
          {full ? (
            <SportPicker
              label="Môn thể thao"
              showHint={false}
              sports={sortSportOptions(sports)}
              value={sports.find((s) => String(s.id) === sportId)}
              loading={sportsLoading}
              onChange={(sport) => {
                setSportId(String(sport.id));
                setPage(0);
              }}
            />
          ) : (
            <>
              {'        '}
              <Select
                value={sportId}
                onValueChange={(value) => {
                  setSportId(value);
                  setPage(0);
                }}
                disabled={sportsLoading || !sports.length}
              >
                <SelectTrigger
                  aria-labelledby={sportLabelId}
                  aria-busy={sportsLoading}
                  className="h-9 bg-background hover:bg-muted/50 focus-visible:ring-2 focus-visible:ring-primary/20"
                >
                  <Trophy aria-hidden="true" className="size-4 text-muted-foreground" />
                  <SelectValue
                    placeholder={sportsLoading ? 'Đang tải môn thể thao...' : 'Chọn môn thể thao'}
                  >
                    {sportName}
                  </SelectValue>
                </SelectTrigger>
                <SelectContent className="max-h-[min(16rem,var(--available-height))] w-(--anchor-width) overflow-x-hidden overscroll-contain scroll-smooth motion-reduce:scroll-auto">
                  {sortSportOptions(sports).map((s) => (
                    <SelectItem
                      key={s.id}
                      value={String(s.id)}
                      label={s.name}
                      className="min-h-9 [&>span]:whitespace-normal [&>span]:break-words"
                    >
                      {s.name}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </>
          )}
        </div>
        {full && (
          <div className="min-w-0 w-full sm:w-1/2">
            <SeasonPicker
              sportId={sportId}
              value={selected ?? null}
              onChange={(s) => {
                seasons.choose(s);
                setPage(0);
              }}
              hint={false}
              placeholder={seasons.loading ? 'Đang tải mùa…' : 'Chọn mùa giải'}
            />
          </div>
        )}
      </div>
      {sportsError || error ? (
        <StateCard
          error
          title={sportsError || error}
          onRetry={() => (sportsError ? setSportsRetry((n) => n + 1) : setRankRetry((n) => n + 1))}
        >
          Vui lòng thử lại để tải dữ liệu mới nhất.
        </StateCard>
      ) : busy ? (
        <LoadingRank full={full} />
      ) : !sports.length ? (
        <StateCard title="Chưa có môn thể thao">
          Danh sách xếp hạng sẽ xuất hiện khi có môn thể thao.
        </StateCard>
      ) : (
        ready && (
          <>
            {result.rank ? (
              <RankSummary rank={result.rank} full={full} />
            ) : (
              <StateCard title="Chưa có thông tin xếp hạng cá nhân">
                Hãy thử lại sau để cập nhật thành tích của bạn.
              </StateCard>
            )}
            {full && (
              <>
                <ReadState loading={seasons.loading} error={seasons.error} retry={seasons.retry} />
                {!seasons.loading &&
                  !seasons.error &&
                  (selected ? (
                    <>
                      <ReadState
                        loading={seasonal.loading}
                        error={seasonal.error}
                        retry={seasonal.retry}
                      />
                      {seasonal.data && (
                        <>
                          <DataNotice status={seasonal.data.dataStatus} />
                          <Leaderboard
                            rows={seasonal.data.items}
                            rank={result.rank}
                            page={page}
                            pages={Math.ceil(seasonal.data.total / 20)}
                            pageSize={20}
                            total={seasonal.data.total}
                            sportName={sportName}
                            historical={selected.status === 'CLOSED'}
                            seasonal
                            onPageChange={setPage}
                          />
                        </>
                      )}
                    </>
                  ) : (
                    <>
                      <p role="status" className="text-sm text-muted-foreground">
                        Chưa có mùa giải cho môn thể thao này.
                      </p>
                      <Leaderboard {...result} sportName={sportName} onPageChange={setPage} />
                    </>
                  ))}
              </>
            )}
          </>
        )
      )}
      {!full && (
        <Link
          to="/ranks"
          className={cn(buttonVariants({ variant: 'outline', size: 'lg' }), 'w-full gap-2')}
        >
          Xem bảng xếp hạng
          <ArrowRight aria-hidden="true" />
        </Link>
      )}
    </section>
  );
}
