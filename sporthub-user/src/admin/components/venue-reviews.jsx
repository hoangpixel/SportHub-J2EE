import { useEffect, useState, useSyncExternalStore } from 'react';
import { Stars, StatusBadge } from '@/components/shared';
import SweetNotice from '@/components/shared/sweet-notice';
import { VenuePagination } from '@/admin/components/venue-ui';
import {
  adminReviewApi,
  managementReviewError,
  mapReviewPage,
  reviewSessionToken,
  reviewTimestamp,
  subscribeReviewSession,
} from '@/services/adminReviewService';

export default function VenueReviews({ venueId, scope }) {
  const token = useSyncExternalStore(subscribeReviewSession, reviewSessionToken);
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [request, setRequest] = useState(null);
  const current =
    request && request.token === token && request.page === page && request.retry === retry
      ? request
      : null;

  useEffect(() => {
    const controller = new AbortController();
    adminReviewApi
      .list(scope, page, token, 10, { venueId, signal: controller.signal })
      .then(mapReviewPage)
      .then((data) => {
        if (!controller.signal.aborted) setRequest({ token, page, retry, data });
      })
      .catch((error) => {
        if (!controller.signal.aborted)
          setRequest({ token, page, retry, error: managementReviewError(error) });
      });
    return () => controller.abort();
  }, [venueId, scope, page, retry, token]);

  return (
    <div className="venue-detail-panel">
      <div className="venue-section-heading">
        <div>
          <h2>Đánh giá gần đây</h2>
          <p>Nội dung đánh giá của người chơi dành cho cơ sở.</p>
        </div>
        {current?.data && (
          <span className="text-sm text-muted-foreground">
            {current.data.totalElements} lượt đánh giá
          </span>
        )}
      </div>
      {!current && (
        <p className="venue-empty" role="status">
          Đang tải đánh giá…
        </p>
      )}
      {current?.error && (
        <SweetNotice>
          {current.error}{' '}
          <button
            type="button"
            className="underline"
            onClick={() => setRetry((value) => value + 1)}
          >
            Thử lại
          </button>
        </SweetNotice>
      )}
      {current?.data &&
        (current.data.rows.length === 0 ? (
          <p className="venue-empty">Cơ sở này chưa có đánh giá.</p>
        ) : (
          <ul className="divide-y divide-border overflow-hidden rounded-xl border border-border bg-card">
            {current.data.rows.map((review) => (
              <li key={review.id} className="space-y-2 p-4">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <div>
                    <p className="font-semibold">{review.username}</p>
                    <p className="text-xs text-muted-foreground">
                      {[review.courtName, reviewTimestamp(review.createdAt)]
                        .filter(Boolean)
                        .join(' · ')}
                    </p>
                  </div>
                  <StatusBadge tone={review.status === 'VISIBLE' ? 'success' : 'neutral'}>
                    {review.status === 'VISIBLE' ? 'Công khai' : 'Đã ẩn'}
                  </StatusBadge>
                </div>
                <Stars value={review.rating} />
                <p className="whitespace-pre-wrap break-words text-sm">
                  {review.comment || 'Không có nhận xét.'}
                </p>
              </li>
            ))}
          </ul>
        ))}
      {current?.data && (
        <div className="mt-4">
          <VenuePagination page={page} totalPages={current.data.totalPages} onChange={setPage} />
        </div>
      )}
    </div>
  );
}
