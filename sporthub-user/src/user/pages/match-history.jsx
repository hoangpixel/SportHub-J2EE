import { useEffect, useState } from 'react';
import {
  Trophy,
  CalendarDays,
  Swords,
  TrendingUp,
  TrendingDown,
  Minus,
  ChevronLeft,
  ChevronRight,
  Loader2,
} from 'lucide-react';
import { cn } from '@/services/utils';
import { getMyMatchHistory } from '@/services/matchHistoryService';
import { ProfileSidebar } from './profile';

function getResultConfig(result) {
  if (result === 'WIN') {
    return {
      text: 'Thắng',
      className: 'bg-emerald-500/10 text-emerald-600 dark:text-emerald-400',
    };
  }

  if (result === 'LOSS') {
    return {
      text: 'Thua',
      className: 'bg-red-500/10 text-red-600 dark:text-red-400',
    };
  }

  return {
    text: 'Hòa',
    className: 'bg-amber-500/10 text-amber-600 dark:text-amber-400',
  };
}

function RatingChange({ value }) {
  if (value > 0) {
    return (
      <span className="flex items-center gap-1 font-bold text-emerald-600 dark:text-emerald-400">
        <TrendingUp className="size-4" />
        +{value}
      </span>
    );
  }

  if (value < 0) {
    return (
      <span className="flex items-center gap-1 font-bold text-red-600 dark:text-red-400">
        <TrendingDown className="size-4" />
        {value}
      </span>
    );
  }

  return (
    <span className="flex items-center gap-1 font-bold text-muted-foreground">
      <Minus className="size-4" />
      0
    </span>
  );
}

export default function MatchHistoryPage() {
  const [matches, setMatches] = useState([]);
  const [page, setPage] = useState(0);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [resultFilter, setResultFilter] = useState('');

  const pageSize = 10;

  useEffect(() => {
    const loadMatchHistory = async () => {
      try {
        setLoading(true);
        setError('');

        const response = await getMyMatchHistory(page, pageSize, { result: resultFilter || undefined });

        setMatches(response.data.content || []);
        setTotalPages(response.data.totalPages || 0);
        setTotalElements(response.data.totalElements || 0);
      } catch (error) {
        console.error('Lỗi khi tải lịch sử thi đấu:', error);

        setError(
          error.response?.data?.message ||
          'Không thể tải lịch sử thi đấu. Vui lòng thử lại.'
        );
      } finally {
        setLoading(false);
      }
    };

    loadMatchHistory();
  }, [page, resultFilter]);

return (
  <div className="py-8">
    <div className="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8">
      <div className="flex flex-col gap-8 md:flex-row">

        <ProfileSidebar activeTab="match-history" />

        <div className="min-w-0 flex-1">
          <div className="mb-6">
            <div className="flex items-center gap-2">
              <Trophy className="size-6 text-primary" />

              <h1 className="text-2xl font-extrabold tracking-tight">
                Lịch sử thi đấu
              </h1>
            </div>

            <p className="mt-1 text-sm text-muted-foreground">
              Theo dõi kết quả trận đấu và thay đổi xếp hạng của bạn.
            </p>

        {!loading && !error && (
          <p className="mt-2 text-xs text-muted-foreground">
            Tổng cộng {totalElements} trận đấu
          </p>
        )}
      </div>

      <label>Kết quả <select aria-label="Lọc kết quả" value={resultFilter} onChange={e => { setResultFilter(e.target.value); setPage(0); }} className="border rounded p-2 mb-4 bg-background"><option value="">Tất cả</option><option value="WIN">Thắng</option><option value="LOSS">Thua</option></select></label>
      {loading ? (
        <div className="flex min-h-64 items-center justify-center gap-2 text-muted-foreground">
          <Loader2 className="size-6 animate-spin text-primary" />
          <span className="text-sm font-medium">
            Đang tải lịch sử thi đấu...
          </span>
        </div>
      ) : error ? (
        <div className="rounded-2xl border border-destructive/20 bg-destructive/5 p-8 text-center">
          <p className="text-sm font-semibold text-destructive">
            {error}
          </p>
        </div>
      ) : matches.length === 0 ? (
        <div className="rounded-2xl border border-dashed border-border bg-card p-10 text-center">
          <Swords className="mx-auto mb-3 size-10 text-muted-foreground" />

          <h2 className="font-bold">
            Chưa có lịch sử thi đấu
          </h2>

          <p className="mt-1 text-sm text-muted-foreground">
            Các trận đấu đã hoàn thành sẽ xuất hiện tại đây.
          </p>
        </div>
      ) : (
        <div className="space-y-4">
          {matches.map((match) => {
            const result = getResultConfig(match.result);

            return (
              <div
                key={match.matchId}
                className="rounded-2xl border border-border bg-card p-5 shadow-sm transition hover:shadow-md"
              >
                <div className="flex flex-col justify-between gap-4 md:flex-row md:items-center">
                  <div className="min-w-0">
                    <div className="mb-2 flex flex-wrap items-center gap-2">
                      <span
                        className={cn(
                          'rounded-full px-2.5 py-1 text-[11px] font-bold',
                          result.className
                        )}
                      >
                        {result.text}
                      </span>

                      <span className="text-xs font-semibold text-primary">
                        {match.sportName || 'Thể thao'}
                      </span>
                    </div>

                    <h2 className="truncate text-base font-bold">
                      {match.tournamentName || 'Trận đấu'}
                    </h2>

                    <p className="mt-1 text-xs text-muted-foreground">
                      {match.roundName || 'Không xác định vòng đấu'}
                    </p>
                  </div>

                  <div className="text-left md:text-right">
                    <p className="text-xs text-muted-foreground">
                      Đối thủ
                    </p>

                    <p className="font-bold">
                      {match.opponentName || 'Chưa xác định'}
                    </p>
                  </div>
                </div>

                <div className="my-5 grid gap-4 border-y border-border py-4 sm:grid-cols-3">
                  <div>
                    <p className="text-xs text-muted-foreground">
                      Tỷ số
                    </p>

                    <p className="mt-1 text-xl font-extrabold">
                      {match.score || '--'}
                    </p>
                  </div>

                  <div>
                    <p className="text-xs text-muted-foreground">
                      Rating
                    </p>

                    <div className="mt-1 flex items-center gap-2">
                      <span className="font-semibold">
                        {match.ratingBefore ?? '--'}
                      </span>

                      <span className="text-muted-foreground">
                        →
                      </span>

                      <span className="font-bold">
                        {match.ratingAfter ?? '--'}
                      </span>
                    </div>
                  </div>

                  <div>
                    <p className="text-xs text-muted-foreground">
                      Thay đổi
                    </p>

                    <div className="mt-1">
                      <RatingChange value={match.ratingChange || 0} />
                    </div>
                  </div>
                </div>

                <div className="flex flex-col justify-between gap-2 text-xs text-muted-foreground sm:flex-row sm:items-center">
                  <div>
                    Hạng:

                    <span className="ml-1 font-semibold text-foreground">
                      {match.rankTierBefore || '--'}
                    </span>

                    <span className="mx-1">
                      →
                    </span>

                    <span className="font-semibold text-foreground">
                      {match.rankTierAfter || '--'}
                    </span>
                  </div>

                  <div className="flex items-center gap-1">
                    <CalendarDays className="size-3.5" />

                    {match.playedAt
                      ? new Date(match.playedAt).toLocaleString('vi-VN')
                      : 'Không xác định'}
                  </div>
                </div>
              </div>
            );
          })}

          {totalPages > 1 && (
            <div className="flex items-center justify-center gap-3 pt-3">
              <button
                type="button"
                disabled={page === 0}
                onClick={() => setPage((p) => Math.max(p - 1, 0))}
                className="flex size-9 items-center justify-center rounded-lg border border-border bg-card transition hover:bg-muted disabled:cursor-not-allowed disabled:opacity-40"
              >
                <ChevronLeft className="size-4" />
              </button>

              <span className="text-xs font-semibold text-muted-foreground">
                Trang {page + 1} / {totalPages}
              </span>

              <button
                type="button"
                disabled={page >= totalPages - 1}
                onClick={() => setPage((p) => p + 1)}
                className="flex size-9 items-center justify-center rounded-lg border border-border bg-card transition hover:bg-muted disabled:cursor-not-allowed disabled:opacity-40"
              >
                <ChevronRight className="size-4" />
              </button>
            </div>
          )}
        </div>
      )}
    </div>
    </div>
    </div>
    </div>
  );
}
