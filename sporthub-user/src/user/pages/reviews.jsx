import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import { Star } from 'lucide-react';
import { Card, CardContent } from '@/components/ui/card';
import { Button } from '@/components/ui/button';
import { Textarea } from '@/components/ui/textarea';
import { cn } from '@/services/utils';
import {
  positiveId,
  requireReviewBooking,
  reviewApi,
  reviewedBookingIds,
  reviewsByBooking,
  reviewError,
} from '@/services/reviewService';

function Message({ error }) {
  return error ? (
    <p role="alert" className="text-sm text-destructive break-words">
      {error}
    </p>
  ) : null;
}

function Stars({ rating }) {
  return (
    <div className="flex gap-0.5" aria-label={rating + '/5 sao'}>
      {[1, 2, 3, 4, 5].map((star) => (
        <Star
          key={star}
          className={cn(
            'size-3.5',
            star <= rating ? 'fill-warning text-warning' : 'text-muted-foreground',
          )}
        />
      ))}
    </div>
  );
}

function ReviewItem({ review, own = false, startEditing = false, onEdited }) {
  const [editing, setEditing] = useState(startEditing),
    [busy, setBusy] = useState(false),
    [error, setError] = useState('');
  const [rating, setRating] = useState(review.rating),
    [comment, setComment] = useState(review.comment || '');
  const save = async (event) => {
    event.preventDefault();
    if (busy) return;
    setBusy(true);
    setError('');
    try {
      await reviewApi.edit(review.id, {
        rating: Number(rating),
        comment,
        expectedUpdatedAt: review.updatedAt || null,
      });
      setEditing(false);
      onEdited?.();
    } catch (failure) {
      setError(reviewError(failure) + ' Tải lại lịch sử để xác minh kết quả trước khi gửi lại.');
    } finally {
      setBusy(false);
    }
  };
  return (
    <article className="p-4 rounded-xl border border-border/80 space-y-2 min-w-0">
      <div className="flex flex-wrap justify-between gap-2 text-xs">
        <strong>{review.author || review.username}</strong>
        <time>{review.createdAt?.replace('T', ' ').slice(0, 16)}</time>
      </div>
      <Stars rating={review.rating} />
      <p className="text-xs text-muted-foreground whitespace-pre-wrap break-words">
        {review.comment || 'Không có nhận xét.'}
      </p>
      {own && (
        <p className="text-xs text-muted-foreground">
          Booking #{review.bookingId} · {review.status === 'HIDDEN' ? 'Đã ẩn' : 'Đang hiển thị'}{" · "}
          <Link className="text-primary" to={'/review-court?courtId=' + review.courtId}>
            Xem sân #{review.courtId}
          </Link>
        </p>
      )}
      {own && (
        <Button variant="outline" onClick={() => setEditing(!editing)} disabled={busy}>
          Sửa đánh giá
        </Button>
      )}
      {editing && (
        <form onSubmit={save} className="space-y-2">
          <label>
            Số sao
            <NativeSearchableSelect
              aria-label="Số sao chỉnh sửa"
              value={rating}
              onChange={(e) => setRating(e.target.value)}
            >
              {[1, 2, 3, 4, 5].map((n) => (
                <option key={n}>{n}</option>
              ))}
            </NativeSearchableSelect>
          </label>
          <Textarea
            aria-label="Nhận xét chỉnh sửa"
            maxLength={2000}
            value={comment}
            onChange={(e) => setComment(e.target.value)}
          />
          <Message error={error} />
          <Button disabled={busy || Boolean(error)}>Lưu đánh giá</Button>
        </form>
      )}
    </article>
  );
}

function Pagination({ page, result, onPage }) {
  return (
    <div className="flex flex-wrap items-center gap-3 text-xs">
      <Button variant="outline" disabled={page === 0} onClick={() => onPage(page - 1)}>
        Trang trước
      </Button>
      <span>
        Trang {page + 1}/{Math.max(result?.totalPages || 0, 1)}
      </span>
      <Button
        variant="outline"
        disabled={!result || result.last || page + 1 >= result.totalPages}
        onClick={() => onPage(page + 1)}
      >
        Trang sau
      </Button>
    </div>
  );
}

function PublicReviews({ courtId, revision }) {
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    Promise.all([
      reviewApi.court(courtId),
      reviewApi.publicReviews(courtId, page),
      reviewApi.rating(courtId),
    ])
      .then(async ([court, result, average]) => {
        const venueRating = court.venueId ? await reviewApi.venueRating(court.venueId) : null;
        if (active) setState({ court, result, average, venueRating });
      })
      .catch((error) => {
        if (active) setState({ error: reviewError(error) });
      });
    return () => {
      active = false;
    };
  }, [courtId, page, revision, retry]);
  return (
    <section aria-label="Đánh giá công khai" className="space-y-4">
      {state.loading ? (
        <p role="status">Đang tải đánh giá công khai...</p>
      ) : state.error ? (
        <>
          <Message error={state.error} />
          <Button variant="outline" onClick={() => setRetry(retry + 1)}>
            Tải lại đánh giá
          </Button>
        </>
      ) : (
        <>
          <h3 className="font-bold">{state.court.name}</h3>
          {state.venueRating && (
            <p className="text-sm">
              {"Cơ sở: "}
              {state.venueRating.averageRating == null
                ? 'Chưa có điểm'
                : Number(state.venueRating.averageRating).toFixed(1) + '/5'}{" · "}{state.venueRating.reviewCount} đánh giá
            </p>
          )}
          <div className="flex items-center gap-6 p-4 rounded-xl bg-muted">
            <span className="text-4xl font-black" data-testid="average-rating">
              {typeof state.average === 'number' ? state.average.toFixed(1) : '—'}
            </span>
            <div>
              <Stars rating={Number(state.average) || 0} />
              <p className="text-xs mt-1">{state.result.totalElements} đánh giá hiển thị</p>
            </div>
          </div>
          {state.result.content.length === 0 ? (
            <p>Chưa có đánh giá cho sân này.</p>
          ) : (
            state.result.content.map((review) => <ReviewItem key={review.id} review={review} />)
          )}
          <Pagination page={page} result={state.result} onPage={setPage} />
        </>
      )}
    </section>
  );
}

function CourtPicker({ onSelect }) {
  const [keyword, setKeyword] = useState('');
  const [query, setQuery] = useState('');
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    reviewApi
      .courts({ keyword: query, page, size: 10 })
      .then((result) => {
        if (active) setState({ result });
      })
      .catch((error) => {
        if (active) setState({ error: reviewError(error) });
      });
    return () => {
      active = false;
    };
  }, [query, page, retry]);
  return (
    <section className="space-y-3" aria-label="Chọn sân xem đánh giá">
      <form
        className="flex flex-wrap gap-2"
        onSubmit={(event) => {
          event.preventDefault();
          setPage(0);
          setQuery(keyword.trim());
          setRetry(retry + 1);
        }}
      >
        <input
          aria-label="Tìm sân"
          value={keyword}
          onChange={(event) => setKeyword(event.target.value)}
          className="border rounded-lg p-2 min-w-0 flex-1 bg-background"
          placeholder="Tìm tên sân"
        />
        <Button variant="outline">Tìm sân</Button>
      </form>
      {state.loading ? (
        <p role="status">Đang tải sân...</p>
      ) : state.error ? (
        <>
          <Message error={state.error} />
          <Button variant="outline" onClick={() => setRetry(retry + 1)}>
            Tải lại danh sách sân
          </Button>
        </>
      ) : (
        <>
          {state.result.content.length === 0 && <p>Không tìm thấy sân.</p>}
          <div className="flex flex-wrap gap-2">
            {state.result.content.map((court) => (
              <Button key={court.id} variant="outline" onClick={() => onSelect(court.id)}>
                {court.name}
              </Button>
            ))}
          </div>
          <Pagination page={page} result={state.result} onPage={setPage} />
        </>
      )}
    </section>
  );
}

function ReviewHistory({ revision, bookingId, startEditing }) {
  const [page, setPage] = useState(0);
  const [retry, setRetry] = useState(0);
  const [state, setState] = useState({ loading: true });
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    const request = bookingId
      ? reviewsByBooking().then((reviews) => {
          const review = reviews.get(String(bookingId));
          return { content: review ? [review] : [] };
        })
      : reviewApi.mine(page);
    request
      .then((result) => {
        if (active) setState({ result });
      })
      .catch((error) => {
        if (active)
          setState({ error: reviewError(error), unauthorized: error.response?.status === 401 });
      });
    return () => {
      active = false;
    };
  }, [page, revision, retry, bookingId]);
  return (
    <section aria-label="Lịch sử đánh giá" className="space-y-4">
      <h3 className="font-bold">Đánh giá của tôi</h3>
      {state.loading ? (
        <p role="status">Đang tải lịch sử đánh giá...</p>
      ) : state.error ? (
        <>
          <Message error={state.error} />
          {state.unauthorized ? (
            <Link to="/login" className="text-primary">
              Đăng nhập lại
            </Link>
          ) : (
            <Button variant="outline" onClick={() => setRetry(retry + 1)}>
              Tải lại lịch sử
            </Button>
          )}
        </>
      ) : (
        <>
          {state.result.content.length === 0 ? (
            <p>
              {bookingId ? 'Chưa có đánh giá cho lượt đặt sân này.' : 'Bạn chưa có đánh giá nào.'}
            </p>
          ) : (
            state.result.content.map((review) => (
              <ReviewItem
                key={review.id + ':' + retry}
                review={review}
                own
                startEditing={startEditing && retry === 0}
                onEdited={() => setRetry((value) => value + 1)}
              />
            ))
          )}
          {bookingId ? (
            <Link className="text-sm text-primary" to="/my-bookings">
              Về lịch đặt của tôi
            </Link>
          ) : (
            <Pagination page={page} result={state.result} onPage={setPage} />
          )}
        </>
      )}
    </section>
  );
}

function ReviewForm({ bookingId, courtId, onCreated }) {
  const location = useLocation();
  const [retry, setRetry] = useState(0);
  const [state, setState] = useState({ loading: true });
  const [rating, setRating] = useState(5);
  const [comment, setComment] = useState('');
  const [busy, setBusy] = useState(false);
  const [sent, setSent] = useState(false);
  const [uncertain, setUncertain] = useState(false);
  const [error, setError] = useState('');
  const [needsLogin, setNeedsLogin] = useState(false);
  const inFlight = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
    };
  }, []);
  useEffect(() => {
    let active = true;
    setState({ loading: true });
    if (!bookingId || !courtId) {
      setState({
        error: 'Đường dẫn đánh giá không hợp lệ. Hãy chọn booking trong Lịch đặt của tôi.',
      });
      return;
    }
    Promise.all([reviewApi.profile(), reviewApi.booking(bookingId), reviewedBookingIds()])
      .then(([profile, booking, ids]) => {
        const eligible = requireReviewBooking(booking, profile, courtId, ids);
        if (active) {
          setState({ booking: eligible });
          setUncertain(false);
        }
      })
      .catch((failure) => {
        if (active)
          setState({ error: reviewError(failure), unauthorized: failure.response?.status === 401 });
      });
    return () => {
      active = false;
    };
  }, [bookingId, courtId, retry]);
  const submit = async (event) => {
    event.preventDefault();
    if (inFlight.current || busy || sent || uncertain || !state.booking) return;
    if (!Number.isInteger(rating) || rating < 1 || rating > 5 || comment.length > 2000) {
      setError('Chọn từ 1 đến 5 sao, nhận xét tối đa 2.000 ký tự.');
      return;
    }
    inFlight.current = true;
    setBusy(true);
    setError('');
    try {
      await reviewApi.create({ bookingId, courtId, rating, comment });
      if (mounted.current) {
        setSent(true);
        onCreated();
      }
    } catch (failure) {
      if (mounted.current) {
        setError(reviewError(failure));
        setNeedsLogin(failure.response?.status === 401);

        if (
          !failure.response ||
          failure.response.status >= 500 ||
          [401, 403, 404, 409].includes(failure.response.status)
        )
          setUncertain(true);
      }
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(false);
    }
  };
  return (
    <section className="space-y-4" aria-label="Viết đánh giá">
      <h3 className="font-bold text-base">Đánh giá đơn đặt sân</h3>
      {state.loading ? (
        <p role="status">Đang kiểm tra điều kiện đánh giá...</p>
      ) : state.error ? (
        <>
          <Message error={state.error} />
          {state.unauthorized ? (
            <Link to="/login" state={{ from: location }} className="text-primary">
              Đăng nhập lại
            </Link>
          ) : (
            <Button variant="outline" onClick={() => setRetry(retry + 1)}>
              Kiểm tra lại điều kiện
            </Button>
          )}
        </>
      ) : (
        <>
          <div className="p-3 rounded-xl bg-muted space-y-1 text-sm">
            <strong>{state.booking.bookingCode}</strong>
            <p>{state.booking.bookingDate}</p>
            {state.booking.details
              .filter((detail) => String(detail.courtId) === String(courtId))
              .map((detail) => (
                <p key={detail.timeSlotId}>
                  {detail.courtName} · {detail.startTime.slice(0, 5)} – {detail.endTime.slice(0, 5)}
                </p>
              ))}
            <span className="inline-block rounded-full bg-emerald-500/10 px-2.5 py-0.5 text-xs font-bold text-emerald-600">
              ✓ Hoàn tất
            </span>
          </div>
          {sent ? (
            <p role="status" className="text-emerald-600">
              Đã gửi đánh giá thành công. Cảm ơn bạn!
            </p>
          ) : (
            <form onSubmit={submit} className="space-y-4">
              <fieldset disabled={busy || uncertain} className="space-y-4">
                <legend className="text-xs font-bold mb-2">Đánh giá của bạn</legend>
                <div className="flex gap-2" role="group" aria-label="Chọn số sao">
                  {[1, 2, 3, 4, 5].map((star) => (
                    <button
                      key={star}
                      type="button"
                      aria-label={star + ' sao'}
                      aria-pressed={rating === star}
                      onClick={() => setRating(star)}
                      className="p-1 cursor-pointer transition-transform hover:scale-125"
                    >
                      <Star
                        className={cn(
                          'size-7',
                          star <= rating ? 'fill-warning text-warning' : 'text-muted-foreground',
                        )}
                      />
                    </button>
                  ))}
                </div>
                <label className="text-xs font-bold block" htmlFor="review-comment">
                  Chia sẻ trải nghiệm (không bắt buộc)
                </label>
                <Textarea
                  id="review-comment"
                  rows={4}
                  maxLength={2000}
                  value={comment}
                  onChange={(event) => setComment(event.target.value)}
                  className="bg-background text-xs"
                  placeholder="Sân sạch, mặt cỏ tốt..."
                />
                <p className="text-xs text-muted-foreground text-right">{comment.length}/2000</p>
              </fieldset>
              <Message error={error} />
              {needsLogin && (
                <Link className="text-primary text-sm" to="/login" state={{ from: location }}>
                  Đăng nhập lại
                </Link>
              )}
              {uncertain && (
                <>
                  <p className="text-xs">
                    Chưa thể xác nhận kết quả gửi. Kiểm tra trạng thái trước khi thử lại.
                  </p>
                  <Button
                    type="button"
                    variant="outline"
                    onClick={() => {
                      setError('');
                      setRetry(retry + 1);
                    }}
                  >
                    Tải lại trạng thái
                  </Button>
                </>
              )}
              <Button
                type="submit"
                disabled={busy || uncertain}
                className="w-full font-bold h-10 text-sm shadow-md"
              >
                {busy ? 'Đang gửi đánh giá...' : 'Gửi đánh giá'}
              </Button>
            </form>
          )}
        </>
      )}
      <p className="text-xs text-muted-foreground">Một đánh giá cho mỗi booking đã hoàn tất.</p>
      <Link to="/my-bookings" className="text-primary text-sm">
        Về lịch đặt của tôi
      </Link>
    </section>
  );
}

export default function UserReviewPage({ writeMode = false }) {
  const [params, setParams] = useSearchParams();
  const courtId = positiveId(params.get('courtId'));
  const bookingId = positiveId(params.get('bookingId'));
  const reviewBookingId = writeMode ? null : bookingId;
  const startEditing = params.get('edit') === '1';
  const token = localStorage.getItem('accessToken');
  const [revision, setRevision] = useState(0);
  return (
    <div className="py-8">
      <div className="mx-auto max-w-6xl px-4 sm:px-6 lg:px-8 space-y-6">
        <div>
          <span className="text-[11px] font-bold text-muted-foreground uppercase tracking-widest block">
            ĐÁNH GIÁ SÂN
          </span>
          <h1 className="text-2xl font-black text-foreground">Trải nghiệm của bạn có ý nghĩa</h1>
          <p className="text-xs text-muted-foreground mt-0.5">
            Chia sẻ cảm nhận để giúp cộng đồng người chơi và nâng cao chất lượng dịch vụ.
          </p>
        </div>
        <div className="grid grid-cols-1 lg:grid-cols-12 gap-8">
          <div className="lg:col-span-6 space-y-6 min-w-0">
            <Card className="rounded-2xl border-border shadow-sm">
              <CardContent className="p-6 space-y-4">
                {reviewBookingId ? (
                  <p className="text-sm">Đánh giá lượt đặt sân của bạn</p>
                ) : writeMode ? (
                  <ReviewForm
                    key={bookingId + ':' + courtId + ':' + token}
                    bookingId={bookingId}
                    courtId={courtId}
                    onCreated={() => setRevision((value) => value + 1)}
                  />
                ) : (
                  <>
                    <h3 className="font-bold">Chọn sân xem đánh giá</h3>
                    <CourtPicker onSelect={(id) => setParams({ courtId: String(id) })} />
                    <p className="text-sm">
                      {"Để viết đánh giá, chọn booking đã hoàn tất trong "}
                      <Link to="/my-bookings" className="text-primary">
                        Lịch đặt của tôi
                      </Link>
                      .
                    </p>
                  </>
                )}
              </CardContent>
            </Card>
            {token ? (
              <Card className="rounded-2xl border-border shadow-sm">
                <CardContent className="p-6">
                  <ReviewHistory
                    key={[token, revision, reviewBookingId, startEditing].join(':')}
                    revision={revision}
                    bookingId={reviewBookingId}
                    startEditing={startEditing}
                  />
                </CardContent>
              </Card>
            ) : (
              <p className="text-sm">
                <Link className="text-primary" to="/login">
                  Đăng nhập
                </Link>{" để xem lịch sử đánh giá của bạn."}
              </p>
            )}
          </div>
          <div className="lg:col-span-6 min-w-0">
            <Card className="rounded-2xl border-border shadow-sm">
              <CardContent className="p-6 space-y-6">
                <h2 className="font-bold text-base">Đánh giá từ người chơi</h2>
                {courtId ? (
                  <PublicReviews
                    key={courtId + ':' + revision}
                    courtId={courtId}
                    revision={revision}
                  />
                ) : (
                  <p>
                    {params.has('courtId')
                      ? 'Mã sân không hợp lệ. Hãy chọn sân từ danh sách.'
                      : 'Chọn một sân để xem đánh giá và điểm trung bình.'}
                  </p>
                )}
              </CardContent>
            </Card>
          </div>
        </div>
      </div>
    </div>
  );
}
