import { sortSportOptions } from '@/services/sport-options';
import { MatchHistorySummary } from './match-history-summary';
import { seasonService } from '@/services/seasonService';
import { MatchHistoryTable } from './match-history-table';
import SearchableSelect from '@/components/shared/searchable-select';
import { Link } from 'react-router-dom';
import { SportPicker } from '@/components/shared/sport-picker';
import { SeasonPicker } from '@/components/shared/season-picker';
import { useSeasonRead, ReadState } from '@/components/shared/season-ui';
import { getPublicSports } from '@/services/parity-adapters';
import { Swords, ArrowUpRight } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { useEffect, useState } from 'react';
import { Button, buttonVariants } from '@/components/ui/button';
import { Badge } from '@/components/ui/badge';
import { RankBadge } from '@/components/shared/rank-emblem';
import { EloValue } from '@/components/shared/rank-tier';
import { personalHistory, historyError, recordedTime } from '@/services/rank-history-contract';

const results = { WIN: 'Thắng', LOSS: 'Thua', DRAW: 'Hòa' };
const recordedDelta = (match) =>
  match.ranked === false
    ? 'Không tính Elo'
    : match.ranked === true && Number.isInteger(match.ratingChange)
      ? `${match.ratingChange > 0 ? '+' : ''}${match.ratingChange}`
      : 'Chưa có dữ liệu';
export default function PersonalMatchHistory() {
  const [page, setPage] = useState(0),
    [result, setResult] = useState(''),
    [revision, setRevision] = useState(0);
  const [sport, setSport] = useState(''),
    [season, setSeason] = useState(null);
  const performance = useSeasonRead(
    () => (season ? seasonService.own(sport, season.id) : null),
    [sport, season?.id],
  );
  const sports = useSeasonRead(() => getPublicSports().then((r) => r.data));
  const key = `${page}:${result}:${revision}:${sport}:${season?.id}`;
  const [state, setState] = useState({ key: null, data: null, error: null });
  useEffect(() => {
    let active = true;
    personalHistory(page, result, {
      ...(sport ? { sportId: Number(sport) } : {}),
      ...(season ? { seasonId: season.id } : {}),
    }).then(
      (data) => {
        if (active) setState({ key, data, error: null });
      },
      (error) => {
        if (active) setState({ key, data: null, error });
      },
    );
    return () => {
      active = false;
    };
  }, [page, result, revision, sport, season?.id]);
  const current = state.key === key;
  const data = current ? state.data : null;
  const error = current ? state.error : null;
  return (
    <Card className="rounded-2xl border-border shadow-sm" aria-label="Bản ghi trận đấu cá nhân">
      <CardContent className="space-y-5 p-5 sm:p-6">
        <header className="flex flex-wrap items-start justify-between gap-3">
          <h2 className="flex items-start gap-2 text-xl font-bold">
            <Swords aria-hidden="true" className="mt-0.5 size-5 shrink-0 text-primary" />
            Lịch sử thi đấu của tôi
          </h2>
          <Link
            className="inline-flex items-center gap-1 text-sm font-medium text-primary underline underline-offset-4"
            to="/profile/season-history"
          >
            Lịch sử theo mùa
            <ArrowUpRight aria-hidden="true" className="size-4" />
          </Link>
        </header>
        <ReadState loading={sports.loading} error={sports.error} retry={sports.retry} />
        <div
          className="grid items-start gap-4 xl:grid-cols-3"
          role="group"
          aria-label="Bộ lọc lịch sử thi đấu"
        >
          <SportPicker
            showHint={false}
            includeAll
            sports={sortSportOptions(sports.data)}
            value={sports.data?.find((s) => String(s.id) === sport)}
            onChange={(s) => {
              setSport(s ? String(s.id) : '');
              setSeason(null);
              setPage(0);
            }}
          />
          <SeasonPicker
            sportId={sport || null}
            value={season}
            onChange={(s) => {
              setSeason(s);
              setPage(0);
            }}
            placeholder="Tất cả mùa"
            resetLabel="Tất cả mùa"
            hint={false}
          />
          <SearchableSelect
            label="Lọc kết quả"
            value={result}
            onChange={(value) => {
              setResult(value);
              setPage(0);
            }}
            options={[
              { value: '', label: 'Tất cả' },
              ...Object.entries(results).map(([value, label]) => ({ value, label })),
            ]}
          />
        </div>
        {!sport && (
          <p className="text-xs text-muted-foreground">Chọn môn thể thao để lọc theo mùa.</p>
        )}

        {season && (
          <>
            <ReadState
              loading={performance.loading}
              error={performance.error}
              retry={performance.retry}
            />
            {performance.data && <MatchHistorySummary entry={performance.data} />}
          </>
        )}
        {!current && (
          <p role="status" className="py-8">
            Đang tải lịch sử…
          </p>
        )}
        {error && (
          <div role="alert" className="rounded-xl border border-destructive/40 p-4">
            <p>{historyError(error)}</p>
            <Button variant="outline" onClick={() => setRevision((n) => n + 1)}>
              Thử lại
            </Button>
          </div>
        )}
        {data && (
          <>
            <p role="status" className="text-sm text-muted-foreground">
              {data.totalElements} trận đấu
            </p>
            {!data.content.length && (
              <div className="rounded-xl border border-dashed bg-muted/10 px-5 py-10 text-center">
                <div className="mx-auto mb-4 flex size-14 items-center justify-center rounded-full bg-primary/10">
                  <Swords aria-hidden="true" className="size-7 text-primary" />
                </div>
                <h3 className="font-semibold">
                  {sport || season || result
                    ? 'Không có trận đấu phù hợp bộ lọc.'
                    : 'Bạn chưa có lịch sử thi đấu.'}
                </h3>
                <p className="mx-auto mt-2 max-w-sm text-sm text-muted-foreground">
                  {sport || season || result
                    ? 'Thử chọn môn, mùa giải hoặc kết quả khác để xem các trận đấu.'
                    : 'Tham gia giải đấu để lưu lại kết quả và theo dõi hành trình thi đấu của bạn.'}
                </p>
                <Link className={buttonVariants({ className: 'mt-5' })} to="/tournaments">
                  Khám phá giải đấu
                </Link>
              </div>
            )}
            {data.content.length > 0 && <MatchHistoryTable items={data.content} />}
            {data.content.some((m) => m.ranked == null) && (
              <p className="text-xs text-muted-foreground">Chưa có dữ liệu thay đổi Elo.</p>
            )}
            {data.content.length > 0 && data.totalPages > 1 && (
              <nav
                aria-label="Phân trang lịch sử trận đấu"
                className="flex flex-wrap items-center justify-between gap-3"
              >
                <span className="text-sm">
                  Trang {page + 1} / {Math.max(1, data.totalPages)}
                </span>
                <div className="flex gap-2">
                  <Button
                    variant="outline"
                    disabled={page === 0}
                    onClick={() => setPage((n) => n - 1)}
                  >
                    Trước
                  </Button>
                  <Button
                    variant="outline"
                    disabled={page + 1 >= data.totalPages}
                    onClick={() => setPage((n) => n + 1)}
                  >
                    Sau
                  </Button>
                </div>
              </nav>
            )}
          </>
        )}
      </CardContent>
    </Card>
  );
}
