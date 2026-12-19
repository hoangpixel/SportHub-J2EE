import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useState } from 'react';
import { Star } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { reviewApi, reviewError } from '@/services/reviewService';
import { reviewNumber } from './venue-rating';

const pageSize = 5;
const reviewDate = new Intl.DateTimeFormat('vi-VN', { dateStyle: 'medium', timeZone: 'UTC' });

function ReviewDate({ value }) {
  if (!value) return null;

  const date = new Date(value.slice(0, 10) + 'T00:00:00Z');
  return Number.isNaN(date.getTime()) ? null : (
    <time dateTime={value}>{reviewDate.format(date)}</time>
  );
}

export function CourtReviewList({ courtId }) {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    const controller = new AbortController();
    setState({ loading: true });
    Promise.all([
      reviewApi.publicReviews(courtId, page, pageSize, controller.signal),
      reviewApi.rating(courtId, controller.signal),
    ])
      .then(([result, average]) => {
        if (controller.signal.aborted) return;
        if (page > 0 && page >= result.totalPages) {
          setPage(Math.max(0, result.totalPages - 1));
          return;
        }
        setState({ result, average });
      })
      .catch((error) => {
        if (!controller.signal.aborted) setState({ error: reviewError(error) });
      });
    return () => controller.abort();
  }, [courtId, page, revision]);

  if (state.loading)
    return (
      <p role="status" className="text-sm text-muted-foreground">
        Đang tải đánh giá…
      </p>
    );
  if (state.error)
    return (
      <div className="space-y-2">
        <p role="alert" className="text-sm text-destructive">
          {state.error}
        </p>
        <Button onClick={() => setRevision((value) => value + 1)} variant="outline">
          Thử lại
        </Button>
      </div>
    );
  const { result, average } = state;
  return (
    <div className="space-y-4">
      <p className="flex items-center gap-2 rounded-xl bg-muted p-3 text-sm font-semibold">
        <Star
          aria-hidden="true"
          className="size-4 shrink-0 fill-amber-400 text-amber-600 dark:text-amber-400"
        />
        {average == null ? 'Chưa có điểm' : reviewNumber.format(average) + '/5'}{" · "}
        {reviewNumber.format(result.totalElements)} đánh giá công khai
      </p>
      {result.content.length === 0 && (
        <p className="text-sm text-muted-foreground">Sân này chưa có đánh giá công khai.</p>
      )}
      {result.content.map((review) => (
        <article key={review.id} className="space-y-2 rounded-xl border p-4">
          <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-1">
            <strong className="min-w-0 text-sm [overflow-wrap:anywhere]">
              {review.author || review.username || 'Người chơi SportHub'}
            </strong>
            <span className="rounded-full bg-amber-400/15 px-2.5 py-0.5 text-xs font-bold text-amber-800 dark:text-amber-300">
              {review.rating}/5
            </span>
          </div>
          <div className="flex flex-wrap gap-x-2 text-xs text-muted-foreground">
            <ReviewDate value={review.createdAt} />
            {review.updatedAt && <span>Đã chỉnh sửa</span>}
          </div>
          <p className="whitespace-pre-wrap text-sm [overflow-wrap:anywhere]">
            {review.comment?.trim() ? review.comment : 'Không có nhận xét'}
          </p>
        </article>
      ))}
      {result.totalPages > 1 && (
        <nav
          aria-label="Phân trang đánh giá"
          className="flex flex-wrap items-center justify-center gap-3"
        >
          <Button variant="outline" disabled={page === 0} onClick={() => setPage(page - 1)}>
            Trước
          </Button>
          <span className="text-sm tabular-nums">
            {page + 1}/{result.totalPages}
          </span>
          <Button
            variant="outline"
            disabled={page + 1 >= result.totalPages}
            onClick={() => setPage(page + 1)}
          >
            Sau
          </Button>
        </nav>
      )}
    </div>
  );
}

export default function CourtReviews({ courts, loading, error, onRetry }) {
  const [courtId, setCourtId] = useState('');
  const selected = courts.find((court) => String(court.id) === courtId) ?? courts[0];
  return (
    <section aria-labelledby="venue-reviews-title">
      <Card>
        <CardContent className="space-y-4 px-4 sm:px-6">
          <h2 id="venue-reviews-title" className="text-xl font-bold tracking-tight">
            Đánh giá theo sân
          </h2>
          {loading ? (
            <p role="status" className="text-sm text-muted-foreground">
              Đang tải danh sách sân…
            </p>
          ) : error ? (
            <div className="space-y-2">
              <p role="alert" className="text-sm text-destructive">
                {error}
              </p>
              <Button variant="outline" onClick={onRetry}>
                Thử lại
              </Button>
            </div>
          ) : !selected ? (
            <p className="text-sm text-muted-foreground">Chưa có sân để hiển thị đánh giá.</p>
          ) : (
            <>
              {courts.length > 1 ? (
                <label className="block w-full space-y-1 text-sm font-medium sm:max-w-sm">
                  <span>Chọn sân để xem đánh giá</span>
                  <NativeSearchableSelect
                    className="h-10 w-full rounded-md border bg-background px-3"
                    value={String(selected.id)}
                    onChange={(event) => setCourtId(event.target.value)}
                  >
                    {courts.map((court) => (
                      <option key={court.id} value={String(court.id)}>
                        {court.name}
                      </option>
                    ))}
                  </NativeSearchableSelect>
                </label>
              ) : (
                <p className="text-sm font-semibold">{selected.name}</p>
              )}
              <CourtReviewList key={selected.id} courtId={selected.id} />
            </>
          )}
        </CardContent>
      </Card>
    </section>
  );
}
