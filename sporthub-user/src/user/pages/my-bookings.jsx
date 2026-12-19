import { useEffect, useId, useRef, useState } from 'react';
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router-dom';
import {
  ArrowUpRight,
  CalendarDays,
  CheckCircle2,
  Clock3,
  MapPin,
  Plus,
  ReceiptText,
  Repeat2,
  Search,
  Ticket,
  Users,
} from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import { BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';
import { bookingRefundApi, refundLabels } from '@/services/bookingRefundService';
import { CustomerRefund, emptyBank, RefundBankFields } from '@/user/components/booking-refund-form';
import { reviewApi, reviewsByBooking, reviewError } from '@/services/reviewService';
import { displayOpenPlayTime, openPlayApi } from '@/services/open-play';
import OpenPlayPublishDialog from '@/user/components/open-play-publish-dialog';
import BookingCheckInQr from '@/user/components/booking-check-in-qr';
import { selectionRanges } from '@/user/components/court-schedule-view.mjs';
import { RecurringHistory } from '@/user/components/recurring-history';
import { BookingHistoryPagination } from '@/components/shared/booking-history-pagination';
import './my-bookings.css';

const statuses = {
  PENDING: 'Chờ thanh toán',
  CONFIRMED: 'Đã xác nhận',
  PAID: 'Đã thanh toán',
  COMPLETED: 'Hoàn tất',
  CANCELLED: 'Đã hủy',
  EXPIRED: 'Hết hạn',
};
const statusKey = (status) => (status === 'CANCELED' ? 'CANCELLED' : status);

const bookingTime = (value) =>
  value ? value.slice(11, 16) + ' ngày ' + value.slice(0, 10).split('-').reverse().join('/') : '—';

export default function UserMyBookingsPage() {
  const navigate = useNavigate();
  const [params] = useSearchParams();
  const { state } = useLocation();
  const recurring = params.get('tab') === 'recurring';
  const showRequests = params.get('view') === 'requests';
  const [page, setPage] = useState(0);
  const [tab, setTab] = useState('');
  const [search, setSearch] = useState('');
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [cancelError, setCancelError] = useState('');
  const [loading, setLoading] = useState(true);
  const [quote, setQuote] = useState(null);
  const [bank, setBank] = useState(emptyBank);
  const [reason, setReason] = useState('');
  const [refund, setRefund] = useState(null);
  const [cancelNotice, setCancelNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const requestInFlight = useRef(false);
  const cancelTrigger = useRef(null);
  const refundTrigger = useRef(null);
  const cancelFormId = useId();
  const [reviewState, setReviewState] = useState({ loading: true });
  const [reviewRevision, setReviewRevision] = useState(0);
  const [openPlayBookings, setOpenPlayBookings] = useState(new Map());
  const [openPlayError, setOpenPlayError] = useState('');
  const [publishBooking, setPublishBooking] = useState(null);
  useEffect(() => {
    if (recurring) return;
    const request = new AbortController();
    setOpenPlayBookings(new Map());
    setOpenPlayError('');
    openPlayApi
      .myBookings(request.signal)
      .then((rows) => {
        if (!request.signal.aborted)
          setOpenPlayBookings(new Map(rows.map((row) => [String(row.id), row])));
      })
      .catch(() => {
        if (!request.signal.aborted) setOpenPlayError('Không tải được thông tin Open Play.');
      });
    return () => request.abort();
  }, [revision, recurring]);
  useEffect(() => {
    let active = true;
    setReviewState({ loading: true });
    Promise.all([reviewApi.profile(), reviewsByBooking()])
      .then(([profile, reviews]) => {
        if (active) setReviewState({ profile, reviews });
      })
      .catch((failure) => {
        if (active) setReviewState({ error: reviewError(failure) });
      });
    return () => {
      active = false;
    };
  }, [revision, reviewRevision]);
  useEffect(() => {
    if (recurring) return;
    let active = true;
    setLoading(true);
    setError('');
    setQuote(null);
    bookingApi
      .mine(page, { singleOnly: true })
      .then((data) => {
        if (active) setResult(data);
      })
      .catch((failure) => {
        if (active) setError(apiError(failure));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [page, revision, recurring]);
  const previewCancel = async (id) => {
    if (requestInFlight.current) return;
    requestInFlight.current = true;
    setBusy(true);
    setQuote(null);
    setBank(emptyBank);
    setReason('');
    setCancelNotice('');
    setCancelError('');
    try {
      setQuote(await bookingApi.cancellationQuote(id));
    } catch (failure) {
      setCancelError(apiError(failure));
    } finally {
      requestInFlight.current = false;
      setBusy(false);
    }
  };
  const showRefund = async (id) => {
    if (requestInFlight.current) return;
    requestInFlight.current = true;
    setBusy(true);
    setRefund(null);
    setCancelError('');
    try {
      setRefund(await bookingRefundApi.get(id));
    } catch (failure) {
      setCancelError(apiError(failure));
    } finally {
      requestInFlight.current = false;
      setBusy(false);
    }
  };
  const cancel = async () => {
    if (requestInFlight.current || !quote?.cancellationEnabled) return;
    const cancellationReason = reason.trim();
    if (quote.bankDetailsRequired && !cancellationReason) {
      setCancelError('Vui lòng nhập lý do hủy.');
      return;
    }
    requestInFlight.current = true;
    setBusy(true);
    setCancelError('');
    try {
      const latest = await bookingApi.cancellationQuote(quote.bookingId);
      setQuote(latest);
      if (
        String(latest.refundAmount) !== String(quote.refundAmount) ||
        latest.bankDetailsRequired !== quote.bankDetailsRequired ||
        latest.policyVersion !== quote.policyVersion ||
        !latest.cancellationEnabled
      ) {
        setCancelError('Mức hoàn đã thay đổi. Vui lòng đọc báo giá mới và xác nhận lại.');
        return;
      }
      if (latest.bankDetailsRequired) {
        await bookingApi.cancel(quote.bookingId, latest.refundAmount, {
          policyVersion: latest.policyVersion, bankDetails: bank, reason: cancellationReason,
        });
      } else {
        await bookingApi.cancel(quote.bookingId, latest.refundAmount);
      }
      setCancelNotice(latest.bankDetailsRequired
        ? 'Hủy đặt sân thành công · Chờ hoàn tiền'
        : 'Hủy đặt sân thành công');
      setQuote(null);
      setBank(emptyBank);
      setReason('');
      setRevision((value) => value + 1);
    } catch (failure) {
      if (failure.response?.status === 409) {
        setCancelError(
          'Điều kiện hoặc mức hoàn đã thay đổi. Hãy tải lại và xem báo giá mới trước khi xác nhận.',
        );
        try {
          setQuote(await bookingApi.cancellationQuote(quote.bookingId));
        } catch {
          setQuote(null);
          setRevision((value) => value + 1);
        }
      } else if (failure.response?.status === 400) {
        setCancelError(apiError(failure));
      } else {
        setCancelError(
          apiError(failure) +
            ' Chưa xác định kết quả hủy; hãy tải lại trạng thái trước khi thử tiếp.',
        );
        setQuote(null);
        setRevision((value) => value + 1);
      }
    } finally {
      requestInFlight.current = false;
      setBusy(false);
    }
  };
  const dismissCancellation = () => {
    if (requestInFlight.current) return;
    setQuote(null);
    setBank(emptyBank);
    setReason('');
    setCancelError('');
  };
  const withinFreeWindow = Boolean(quote?.freeCancellationUntil &&
    quote.evaluatedAt <= quote.freeCancellationUntil);
  const bookings = (result?.content ?? []).filter((booking) => !booking.bookingGroupId);
  const query = search.trim().toLocaleLowerCase('vi');
  const visible = bookings.filter((booking) => {
    const openPlay = openPlayBookings.get(String(booking.id));
    return (
      (!tab || statusKey(booking.status) === tab) &&
      [
        booking.bookingCode,
        ...booking.details.map((slot) => slot.courtName),
        openPlay?.courtName,
        openPlay?.venueName,
        openPlay?.sportName,
      ]
        .join(' ')
        .toLocaleLowerCase('vi')
        .includes(query)
    );
  });
  const confirmed = bookings.filter((booking) =>
    ['CONFIRMED', 'PAID'].includes(booking.status),
  ).length;
  const eligible = bookings.filter((booking) => {
    const openPlay = openPlayBookings.get(String(booking.id));
    return openPlay?.openPlayEligible && !openPlay.openPlayId;
  }).length;
  return (
    <div className="mb-page">
      <header className="mb-heading">
        <div>
          <span className="mb-eyebrow">SPORTHUB / LỊCH CỦA BẠN</span>
          <h1>
            Lịch đặt của tôi<span>.</span>
          </h1>
          <p>Giữ lịch chơi trong tầm tay. Sẵn sàng cho buổi hẹn trên sân.</p>
        </div>
        <div className="flex flex-wrap items-center gap-3">
          <Link
            to="/payment-history"
            className="text-xs font-semibold text-primary hover:underline"
          >
            Lịch sử thanh toán / hoàn tiền
          </Link>
          <Link className="mb-book-link" to="/venues">
            <Plus size={16} aria-hidden="true" />
            Đặt sân mới
          </Link>
        </div>
      </header>
      <nav aria-label="Loại lịch đặt" className="mb-tabs">
        <Link
          className={buttonVariants({ variant: recurring ? 'ghost' : 'default' })}
          to="/my-bookings"
          aria-current={!recurring ? 'page' : undefined}
        >
          <CalendarDays size={16} aria-hidden="true" /> Lượt đặt lẻ
        </Link>
        <Link
          className={buttonVariants({ variant: recurring ? 'default' : 'ghost' })}
          to="/my-bookings?tab=recurring"
          aria-current={recurring ? 'page' : undefined}
        >
          <Repeat2 size={16} aria-hidden="true" /> Lịch đặt cố định
        </Link>
      </nav>
      {recurring ? (
        <RecurringHistory
          showRequests={showRequests}
          submittedId={state?.recurringSubmitted}
          reviewed={reviewState.reviews}
        />
      ) : (
        <>
          <div className="mb-stats">
            <div>
              <span className="mb-stat-icon">
                <Ticket size={20} />
              </span>
              <span>
                Tổng lượt đặt
                <strong>
                  {result?.totalElements ?? (result?.last && page === 0 ? bookings.length : '—')}
                </strong>
              </span>
            </div>
            <div>
              <span className="mb-stat-icon">
                <CheckCircle2 size={20} />
              </span>
              <span>
                Đã xác nhận / thanh toán trên trang<strong>{result ? confirmed : '—'}</strong>
              </span>
            </div>
            <div>
              <span className="mb-stat-icon mb-stat-lime">
                <Users size={20} />
              </span>
              <span>
                Có thể mở kèo trên trang<strong>{openPlayError || !result ? '—' : eligible}</strong>
              </span>
            </div>
          </div>
          <section className="mb-filter" aria-label="Bộ lọc lịch đặt">
            <label className="mb-search">
              <span>Tìm lịch đặt</span>
              <div>
                <Search size={17} aria-hidden="true" />
                <input
                  aria-label="Tìm mã đặt sân"
                  placeholder="Mã đặt sân, tên sân hoặc cơ sở…"
                  value={search}
                  onChange={(event) => setSearch(event.target.value)}
                />
              </div>
            </label>
            <label className="mb-status-filter">
              <span>Trạng thái</span>
              <select value={tab} onChange={(event) => setTab(event.target.value)}>
                <option value="">Tất cả trạng thái</option>
                {Object.entries(statuses).map(([id, label]) => (
                  <option key={id} value={id}>
                    {label}
                  </option>
                ))}
              </select>
            </label>
          </section>
          <div className="mb-results">
            <h2>Lịch đã đặt</h2>
            <span>
              {loading ? 'Đang tải dữ liệu…' : `${visible.length} lượt phù hợp trên trang`}
            </span>
          </div>
          <BookingError message={error} />
          {!quote && <BookingError message={cancelError} />}
          {cancelNotice && <p role="status" className="text-sm font-medium">{cancelNotice}</p>}
          <BookingError message={openPlayError} />
          {reviewState.loading && (
            <p role="status" className="mb-3 text-xs text-muted-foreground">
              Đang kiểm tra trạng thái đánh giá...
            </p>
          )}
          {reviewState.error && (
            <div className="mb-3 space-y-2">
              <BookingError message={reviewState.error} />
              <Button variant="outline" onClick={() => setReviewRevision((value) => value + 1)}>
                Tải lại trạng thái đánh giá
              </Button>
            </div>
          )}
          {loading ? (
            <p role="status" className="mb-empty">
              Đang tải lịch đặt…
            </p>
          ) : (
            !visible.length &&
            !error && (
              <div className="mb-empty">
                <CalendarDays size={32} />
                <h3>Chưa có lịch đặt phù hợp</h3>
                <p>Thử thay đổi bộ lọc hoặc chọn một sân cho buổi chơi tiếp theo.</p>
                {(search || tab) && (
                  <Button
                    variant="outline"
                    onClick={() => {
                      setSearch('');
                      setTab('');
                    }}
                  >
                    Xóa bộ lọc
                  </Button>
                )}
              </div>
            )
          )}
          {!loading && !error && (
            <ul className="mb-list">
              {visible.map((booking) => {
                const openPlay = openPlayBookings.get(String(booking.id));
                const review = reviewState.reviews?.get(String(booking.id));
                const reviewLink = '/review-court?bookingId=' + booking.id;
                const details = booking.details;
                const courts = [
                  ...new Map(details.map((detail) => [detail.courtId, detail])).values(),
                ];
                const date = booking.bookingDate || openPlay?.startAt?.slice(0, 10);
                const status = statusKey(booking.status);
                const courtName =
                  courts
                    .map((detail) => detail.courtName)
                    .filter(Boolean)
                    .join(', ') ||
                  openPlay?.courtName ||
                  'Lượt đặt sân';
                const ranges = courts.length === 1 ? selectionRanges(details) : '';
                const schedule = ranges || (openPlay?.startAt && displayOpenPlayTime(openPlay));
                return (
                  <li key={booking.id} className="mb-booking-card">
                    <div className="mb-date" aria-hidden="true">
                      <span>THÁNG {date?.slice(5, 7) || '—'}</span>
                      <strong>{date?.slice(8, 10) || '—'}</strong>
                      <small>{date?.slice(0, 4)}</small>
                    </div>
                    <div className="mb-booking-content">
                      <div className="mb-card-top">
                        {openPlay?.sportName && (
                          <span className="mb-sport">{openPlay.sportName}</span>
                        )}
                        <span className={'mb-status mb-status-' + status}>
                          <span />
                          {statuses[status] || booking.status}
                        </span>
                      </div>
                      <h3>{courtName}</h3>
                      {openPlay?.venueName && (
                        <p className="mb-venue">
                          <MapPin size={14} />
                          {openPlay.venueName}
                        </p>
                      )}
                      {schedule && (
                        <p className="mb-time">
                          <Clock3 size={14} />
                          {schedule} <small>(giờ Việt Nam)</small>
                        </p>
                      )}
                      <p className="mb-code">
                        <Ticket size={12} />
                        <span>
                          Mã đặt sân: <span>{booking.bookingCode}</span>
                        </span>
                      </p>
                      {booking.voucherCode && (
                        <p className="mb-code">Mã giảm giá: {booking.voucherCode}</p>
                      )}
                      {booking.cancellationReason && (
                        <p className="mb-code">Lý do hủy: {booking.cancellationReason}</p>
                      )}
                    </div>
                    <div className="mb-booking-action">
                      <div className="mb-price">
                        <span>Tổng tiền đặt sân</span>
                        <strong>
                          {Number(booking.totalAmount).toLocaleString('vi-VN')} <small>VND</small>
                        </strong>
                      </div>
                      <Link className="mb-view-play" to={'/payment?bookingId=' + booking.id}>
                        Chi tiết / thanh toán
                        <ArrowUpRight size={14} aria-hidden="true" />
                      </Link>
                      {openPlay?.openPlayId ? (
                        <Link className="mb-view-play" to={'/open-play/' + openPlay.openPlayId}>
                          <Users size={15} />
                          Xem kèo
                        </Link>
                      ) : openPlay?.openPlayEligible ? (
                        <Button
                          className="mb-create-play"
                          onClick={() => setPublishBooking(openPlay)}
                        >
                          <Users size={15} />
                          Tìm thêm người
                        </Button>
                      ) : (
                        openPlay?.openPlayReason && (
                          <p className="mb-reason">{openPlay.openPlayReason}</p>
                        )
                      )}
                      {status === 'CONFIRMED' && <BookingCheckInQr bookingId={booking.id} />}
                      {booking.refundStatus && (
                        <Button variant="outline" disabled={busy} onClick={(event) => {
                          refundTrigger.current = event.currentTarget;
                          showRefund(booking.id);
                        }}>
                          {refundLabels[refund?.bookingId === booking.id ? refund.status : booking.refundStatus]}
                        </Button>
                      )}
                      {booking.customerCancellationAvailable !== false &&
                        (status === 'PENDING' || (status === 'CONFIRMED' && booking.bookingType !== 'OPEN_PLAY')) && (
                        <Button
                          variant="outline"
                          disabled={busy}
                          onClick={(event) => {
                            cancelTrigger.current = event.currentTarget;
                            previewCancel(booking.id);
                          }}
                        >
                          Xem mức hoàn và hủy
                        </Button>
                      )}
                      {status === 'COMPLETED' &&
                        reviewState.reviews &&
                        String(booking.userId) === String(reviewState.profile.id) &&
                        (review ? (
                          <div className="flex flex-wrap gap-2">
                            <Link
                              className={buttonVariants({ variant: 'outline', size: 'sm' })}
                              to={reviewLink}
                            >
                              Xem đánh giá
                            </Link>
                            <Link
                              className={buttonVariants({ variant: 'outline', size: 'sm' })}
                              to={reviewLink + '&edit=1'}
                            >
                              Sửa đánh giá
                            </Link>
                          </div>
                        ) : (
                          courts.map((detail) => (
                            <Link
                              key={detail.courtId}
                              className={buttonVariants({
                                className: 'h-auto min-h-8 whitespace-normal text-center',
                              })}
                              to={
                                '/review-court/write?bookingId=' +
                                booking.id +
                                '&courtId=' +
                                detail.courtId
                              }
                            >
                              Viết đánh giá{courts.length > 1 ? ' · ' + detail.courtName : ''}
                            </Link>
                          ))
                        ))}
                    </div>
                  </li>
                );
              })}
            </ul>
          )}
          {publishBooking && (
            <OpenPlayPublishDialog
              key={publishBooking.id}
              booking={publishBooking}
              onDismiss={() => setPublishBooking(null)}
              onPublished={(session) => {
                setPublishBooking(null);
                setRevision((value) => value + 1);
                navigate('/open-play/' + session.id);
              }}
            />
          )}
          <Dialog open={Boolean(refund)} onOpenChange={(open) => {
            if (!open) setRefund(null);
          }}>
            {refund && (
              <DialogContent className="gap-5 p-5 sm:max-w-lg" finalFocus={refundTrigger}>
                <DialogHeader className="flex-row items-start gap-3 pr-7">
                  <span className="grid size-10 shrink-0 place-items-center rounded-xl bg-primary/10 text-primary">
                    <ReceiptText aria-hidden="true" className="size-5" />
                  </span>
                  <div className="min-w-0 space-y-1">
                    <DialogTitle className="text-lg leading-snug font-semibold">Hoàn tiền lượt đặt #{refund.bookingId}</DialogTitle>
                    <DialogDescription>Thời gian hiển thị theo giờ Việt Nam.</DialogDescription>
                  </div>
                </DialogHeader>
                <CustomerRefund refund={refund} onUpdate={(updated) => {
                  setRefund((current) => current?.bookingId === updated.bookingId ? updated : current);
                  setResult((current) => current && ({
                    ...current,
                    content: current.content.map((booking) =>
                      booking.id === updated.bookingId ? { ...booking, refundStatus: updated.status } : booking),
                  }));
                }} />
              </DialogContent>
            )}
          </Dialog>
          <Dialog
            open={Boolean(quote)}
            onOpenChange={(open) => {
              if (!open) dismissCancellation();
            }}
          >
            {quote && (
              <DialogContent
                className="sm:max-w-lg"
                showCloseButton={!busy}
                finalFocus={cancelTrigger}
                aria-busy={busy}
              >
                <DialogHeader className="pr-6">
                  <DialogTitle>Hủy lượt đặt sân #{quote.bookingId}</DialogTitle>
                  <DialogDescription>
                    Thao tác này sẽ hủy toàn bộ lượt đặt.
                  </DialogDescription>
                </DialogHeader>
                <form
                  id={cancelFormId}
                  className="space-y-3"
                  onSubmit={(event) => {
                    event.preventDefault();
                    cancel();
                  }}
                >
                  <BookingError message={cancelError} />
                  {quote.paidAt ? (
                    <>
                      <dl className="space-y-2 rounded-lg border p-3">
                        <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                          <dt className="font-medium">Dự kiến được hoàn</dt>
                          <dd className="text-lg font-semibold tabular-nums">
                            {money(quote.refundAmount)} <span className="text-sm">({quote.refundPercentage}%)</span>
                          </dd>
                        </div>
                        <div className="flex justify-between gap-3">
                          <dt>Đã thanh toán</dt>
                          <dd className="tabular-nums">{money(quote.paidAmount)}</dd>
                        </div>
                        <div className="flex justify-between gap-3">
                          <dt>Phí hủy</dt>
                          <dd className="tabular-nums">{money(quote.retainedAmount)}</dd>
                        </div>
                      </dl>
                      {withinFreeWindow && (
                        <p className="text-sm">
                          {quote.freeCancellationUntil < quote.startsAt
                            ? `Hủy miễn phí đến ${bookingTime(quote.freeCancellationUntil)}.`
                            : 'Hủy miễn phí trước giờ chơi.'}
                        </p>
                      )}
                      {!quote.freeCancellationUntil && (
                        <p className="text-sm">Bạn đã dùng lượt hủy miễn phí cho khung giờ này.</p>
                      )}
                    </>
                  ) : (
                    <p>Bạn chưa thanh toán nên không có khoản hoàn tiền.</p>
                  )}
                  <p className="text-sm">Giờ chơi bắt đầu lúc {bookingTime(quote.startsAt)}.</p>
                  {quote.bankDetailsRequired && (
                    <>
                      <p className="text-sm">Tiền hoàn sẽ được chuyển vào tài khoản bạn điền bên dưới.</p>
                      <RefundBankFields bank={bank} onChange={setBank} disabled={busy} />
                      <label className="block text-sm">
                        Lý do hủy (bắt buộc)
                        <textarea
                          className="mt-1 w-full rounded-md border bg-background p-2 text-base sm:text-sm"
                          maxLength={500}
                          required
                          disabled={busy}
                          value={reason}
                          onChange={(event) => setReason(event.target.value)}
                        />
                      </label>
                    </>
                  )}
                </form>
                <DialogFooter>
                  <Button
                    type="button"
                    variant="outline"
                    disabled={busy}
                    onClick={dismissCancellation}
                  >
                    Giữ đặt sân
                  </Button>
                  <Button
                    form={cancelFormId}
                    type="submit"
                    variant="destructive"
                    disabled={busy || !quote.cancellationEnabled}
                  >
                    {busy ? 'Đang xử lý…' : 'Xác nhận hủy'}
                  </Button>
                </DialogFooter>
              </DialogContent>
            )}
          </Dialog>
          <div className="mt-4">
            <BookingHistoryPagination
              page={page}
              result={result}
              disabled={loading || busy}
              onPageChange={setPage}
              onRefresh={() => setRevision((value) => value + 1)}
            />
          </div>
        </>
      )}
    </div>
  );
}
