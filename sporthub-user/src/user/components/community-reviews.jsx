import { useEffect, useState } from 'react';
import { Card } from '@/components/ui/card';
import { Stars } from '@/components/shared';
import { reviewApi } from '@/services/reviewService';
import { ReviewMarquee } from './ReviewMarquee';

export function CommunityReviews() {
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    const controller = new AbortController();
    reviewApi.latest(controller.signal)
      .then(items => { if (!controller.signal.aborted) setState({ items }); })
      .catch(() => { if (!controller.signal.aborted) setState({ error: true }); });
    return () => controller.abort();
  }, []);

  return <section id="community-reviews" className="mx-auto max-w-7xl px-4 sm:px-6 lg:px-8">
    <div className="mb-5">
      <h2 className="text-2xl font-extrabold tracking-tight sm:text-3xl">Chia sẻ từ người chơi thể thao</h2>
      <p className="mt-1 text-sm text-muted-foreground">Đánh giá gần đây từ những người đã đặt sân trên SportHub.</p>
    </div>
    {state.loading && <p role="status" className="text-sm text-muted-foreground">Đang tải đánh giá…</p>}
    {state.error && <p role="alert" className="text-sm text-muted-foreground">Chưa tải được đánh giá. Vui lòng thử lại sau.</p>}
    {state.items?.length === 0 && <p className="rounded-2xl border bg-card p-6 text-sm text-muted-foreground">Chưa có đánh giá công khai.</p>}
    {state.items?.length > 0 && <ReviewMarquee>
      {state.items.map(review => <Card key={review.id} className="flex min-h-48 w-[min(19rem,80vw)] shrink-0 flex-col justify-between gap-4 rounded-2xl border p-5 shadow-xs sm:w-[23rem]">
        <div className="min-w-0 space-y-3"><Stars value={review.rating} />
          <p className="line-clamp-5 whitespace-pre-wrap break-words text-sm leading-relaxed text-muted-foreground">{review.comment?.trim() || 'Người chơi chưa để lại nhận xét.'}</p>
        </div>
        <div className="flex min-w-0 items-center gap-3 border-t pt-3">
          <span aria-hidden="true" className="grid size-9 shrink-0 place-items-center rounded-full bg-muted font-semibold">{review.author?.charAt(0).toUpperCase() || 'S'}</span>
          <div className="min-w-0 text-xs"><p className="break-words font-bold">{review.author || 'Người chơi SportHub'}</p>
            <p className="break-words text-muted-foreground">{[review.courtName, review.venueName].filter(Boolean).join(' · ')}</p></div>
        </div>
      </Card>)}
    </ReviewMarquee>}
  </section>;
}
