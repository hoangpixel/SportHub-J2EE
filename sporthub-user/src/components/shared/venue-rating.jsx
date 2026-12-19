import { Star } from 'lucide-react';

export const reviewNumber = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });

export default function VenueRating({ averageRating, reviewCount }) {
  return (
    <p className="flex items-center gap-1.5 text-sm font-semibold text-foreground">
      <Star
        aria-hidden="true"
        className="size-4 shrink-0 fill-amber-400 text-amber-600 dark:text-amber-400"
      />
      {Number.isFinite(averageRating) && reviewCount > 0 ? (
        <span>
          {reviewNumber.format(averageRating)} · {reviewNumber.format(reviewCount)} đánh giá
        </span>
      ) : (
        <span className="font-normal text-muted-foreground">Chưa có đánh giá</span>
      )}
    </p>
  );
}
