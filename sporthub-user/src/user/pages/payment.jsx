import './booking-checkout.css';
import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import {
  ArrowLeft,
  CalendarDays,
  CircleCheck,
  Clock3,
  MapPin,
  QrCode,
  ReceiptText,
  RefreshCw,
} from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogTitle,
} from '@/components/ui/dialog';
import { BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';
import { recurringApi } from '@/services/recurringBookingService';
import { selectionRanges } from '@/user/components/court-schedule-view.mjs';
import QRCode from 'qrcode';

const receiptLabels = {
  PENDING: 'Chờ thanh toán',
  COMPLETED: 'Đã thanh toán',
  FAILED: 'Thanh toán thất bại',
  PARTIALLY_REFUNDED: 'Đã hoàn một phần',
  REFUNDED: 'Đã hoàn tiền',
};

const paymentReviewMessages = {
  AMOUNT_MISMATCH: 'Số tiền nhận được khác với số tiền của đơn.',
  LATE_OR_CANCELLED: 'Khoản tiền được ghi nhận khi đơn đã hết hạn hoặc đã hủy.',
  EXTRA_TRANSFER: 'Đơn có khoản chuyển thêm cần được kiểm tra.',
  REFUND_REQUIRED: 'Yêu cầu hoàn tiền đang chờ xử lý.',
};

function BookingSchedule({ booking }) {
  const courts = booking.details.reduce((groups, detail) => {
    const key = detail.courtId ?? detail.courtName;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(detail);
    return groups;
  }, new Map());
  const date = booking.bookingDate?.split('-').reverse().join('/');
  return (
    <BookingCard>
      <h2 className="flex items-center gap-2 text-lg font-bold">
        <CalendarDays size={18} className="text-primary" aria-hidden="true" />
        Thông tin đặt sân
      </h2>
      <dl className="space-y-3">
        <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 text-sm">
          <dt className="text-muted-foreground">Ngày chơi</dt>
          <dd className="font-semibold tabular-nums">{date || '—'}</dd>
        </div>
        {[...courts.entries()].map(([id, slots]) => (
          <div key={id} className="space-y-1.5 rounded-xl border bg-background p-4">
            <dt className="flex items-start gap-2 font-bold [overflow-wrap:anywhere]">
              <MapPin size={16} className="mt-0.5 shrink-0 text-primary" aria-hidden="true" />
              {slots[0].courtName}
            </dt>
            <dd className="flex items-start gap-2 text-sm font-semibold tabular-nums text-primary">
              <Clock3 size={16} className="mt-0.5 shrink-0" aria-hidden="true" />
              {selectionRanges(slots)}
            </dd>
          </div>
        ))}
        <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 border-t pt-3 text-sm">
          <dt className="text-muted-foreground">Mã đặt sân</dt>
          <dd className="break-all font-mono font-semibold">{booking.bookingCode}</dd>
        </div>
      </dl>
    </BookingCard>
  );
}

function GroupSchedule({ booking }) {
  return (
    <BookingCard>
      <h2 className="flex items-center gap-2 text-lg font-bold">
        <CalendarDays size={18} className="text-primary" />
        {booking.courtName} · {booking.sessions.length} buổi
      </h2>
      <ul className="max-h-80 divide-y overflow-auto">
        {booking.sessions.map((session) => (
          <li key={session.id} className="flex flex-wrap justify-between gap-2 py-2 text-sm">
            <span>
              {session.bookingDate.split('-').reverse().join('/')}{" · "}
              {selectionRanges(session.details)}
            </span>
            <strong>{money(session.totalAmount)}</strong>
          </li>
        ))}
      </ul>
      {['CONFIRMED', 'COMPLETED'].includes(booking.status) && (
        <p className="text-sm text-muted-foreground">
          Liên hệ chủ sân để thỏa thuận nếu cần đổi hoặc hủy lịch.
        </p>
      )}
    </BookingCard>
  );
}

const asGroupBooking = ({ group, sessions }) => ({ ...group, sessions });
const getGroupBooking = (id) => recurringApi.detail(id).then(asGroupBooking);

function BookingBill({ booking, payment, pending }) {
  return (
    <BookingCard>
      <h2 className="flex items-center gap-2 text-lg font-bold">
        <ReceiptText size={18} className="text-primary" aria-hidden="true" />
        Thông tin thanh toán
      </h2>
      <dl className="space-y-2.5 text-sm">
        <div className="flex justify-between gap-3">
          <dt className="text-muted-foreground">Tiền sân</dt>
          <dd className="tabular-nums">{money(booking.subtotal)}</dd>
        </div>
        <div className="flex justify-between gap-3">
          <dt className="text-muted-foreground">Voucher đã áp dụng</dt>
          <dd className="break-all text-right">{booking.voucherCode || 'Không áp dụng'}</dd>
        </div>
        {Number(booking.discountAmount) > 0 && (
          <div className="flex justify-between gap-3">
            <dt className="text-muted-foreground">Giảm giá</dt>
            <dd className="tabular-nums">−{money(booking.discountAmount)}</dd>
          </div>
        )}
        <div className="flex flex-wrap items-baseline justify-between gap-2 rounded-xl bg-accent p-3 font-bold">
          <dt>{pending ? 'Cần thanh toán' : 'Tổng tiền đặt sân'}</dt>
          <dd className="text-lg tabular-nums text-primary">{money(booking.totalAmount)}</dd>
        </div>
      </dl>
      {payment && (payment.status || payment.orderCode != null) && (
        <section aria-labelledby="payos-transaction-title" className="rounded-lg border px-3">
          <h3 id="payos-transaction-title" className="py-2.5 text-sm font-semibold">
            Chi tiết giao dịch
          </h3>
          <dl className="space-y-1.5 border-t py-3 text-sm">
            {payment.status && (
              <div className="flex flex-wrap justify-between gap-x-3">
                <dt className="text-muted-foreground">Trạng thái</dt>
                <dd>{receiptLabels[payment.status] || 'Chưa xác định'}</dd>
              </div>
            )}
            {payment.orderCode != null && (
              <div className="flex flex-wrap justify-between gap-x-3">
                <dt className="text-muted-foreground">Mã giao dịch</dt>
                <dd className="break-all font-mono">{payment.orderCode}</dd>
              </div>
            )}
          </dl>
        </section>
      )}
    </BookingCard>
  );
}

export default function UserPaymentPage() {
  const [params] = useSearchParams();
  const { state, key } = useLocation();
  const autoQr = useRef(null);
  const [now, setNow] = useState(Date.now);
  const isGroup = params.has('bookingGroupId');
  const bookingId = params.get(isGroup ? 'bookingGroupId' : 'bookingId');
  const getBooking = isGroup ? getGroupBooking : bookingApi.get;
  const getPayment = isGroup ? recurringApi.payment : bookingApi.payment;
  const bookingsUrl = isGroup ? '/my-bookings?tab=recurring' : '/my-bookings';
  const [booking, setBooking] = useState(null);
  const [payment, setPayment] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [enabled, setEnabled] = useState(false);
  const [qrImage, setQrImage] = useState('');
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelNeedsRefresh, setCancelNeedsRefresh] = useState(false);
  const cancellationInFlight = cancelOpen && busy;
  const requestInFlight = useRef(false);
  const pageVersion = useRef(0);
  useEffect(() => {
    ++pageVersion.current;
    let active = true;
    requestInFlight.current = false;
    setBusy(false);
    setEnabled(false);
    setBooking(null);
    setPayment(null);
    setError('');
    setLoading(true);
    setCancelOpen(false);
    setCancelNeedsRefresh(false);
    if (!bookingId) {
      setLoading(false);
      return;
    }
    Promise.all([getBooking(bookingId), getPayment(bookingId), bookingApi.paymentStatus()])
      .then(([data, receipt, provider]) => {
        if (active) {
          setBooking(data);
          setPayment(receipt);
          setEnabled(provider.enabled);
        }
      })
      .catch((failure) => {
        if (active) setError(apiError(failure));
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
      ++pageVersion.current;
    };
  }, [bookingId, getBooking, getPayment]);
  useEffect(() => {
    let active = true;
    setQrImage('');
    if (payment?.qrCode)
      QRCode.toDataURL(payment.qrCode, { width: 280, margin: 2 })
        .then((url) => {
          if (active) setQrImage(url);
        })
        .catch(() => {});
    return () => {
      active = false;
    };
  }, [payment?.qrCode]);
  useEffect(() => {
    if (!bookingId || booking?.status !== 'PENDING' || cancellationInFlight || cancelNeedsRefresh)
      return;
    let active = true,
      timer;
    const poll = async () => {
      try {
        const [data, receipt] = await Promise.all([getBooking(bookingId), getPayment(bookingId)]);
        if (active) {
          setBooking(data);
          setPayment(receipt);
        }
      } catch (failure) {
        if (active) setError(apiError(failure));
      } finally {
        if (active) timer = setTimeout(poll, 4000);
      }
    };
    timer = setTimeout(poll, 4000);
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [
    bookingId,
    booking?.status,
    cancellationInFlight,
    cancelNeedsRefresh,
    getBooking,
    getPayment,
  ]);
  const refresh = async () => {
    const version = pageVersion.current;
    setLoading(true);
    setError('');
    try {
      const [data, receipt] = await Promise.all([getBooking(bookingId), getPayment(bookingId)]);
      if (version === pageVersion.current) {
        setBooking(data);
        setPayment(receipt);
        setCancelNeedsRefresh(false);
      }
    } catch (failure) {
      if (version === pageVersion.current) setError(apiError(failure));
    } finally {
      if (version === pageVersion.current) setLoading(false);
    }
  };
  const deadline = booking?.expiresAt ? Date.parse(booking.expiresAt + '+07:00') : null;
  const remaining = Number.isFinite(deadline)
    ? Math.max(0, Math.ceil((deadline - now) / 1000))
    : null;
  const pending = booking?.status === 'PENDING' && remaining !== 0;
  const firstSlotTime = booking?.details?.reduce(
    (first, slot) => (!first || slot.startTime < first ? slot.startTime : first), null,
  );
  const firstSlot = booking?.bookingDate && firstSlotTime
    ? Date.parse(booking.bookingDate + 'T' + firstSlotTime + '+07:00') : null;
  const playStarted = Number.isFinite(firstSlot) && now >= firstSlot;
  const canCancel =
    pending &&
    !playStarted &&
    !cancelNeedsRefresh &&
    !payment?.reconciliationReason &&
    (!payment || payment.status === 'PENDING');
  useEffect(() => {
    if (!pending || deadline == null) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [pending, deadline]);

  const pay = async () => {
    if (
      requestInFlight.current ||
      !pending ||
      cancelOpen ||
      cancelNeedsRefresh ||
      !enabled ||
      String(booking.id) !== bookingId ||
      (deadline != null && Date.now() >= deadline)
    )
      return;
    const version = pageVersion.current;
    requestInFlight.current = true;
    setBusy(true);
    setError('');
    try {
      const result = await (isGroup ? recurringApi.pay(booking.id) : bookingApi.pay(booking.id));
      if (version !== pageVersion.current) return;
      setPayment(result);
      const updated = await getBooking(booking.id);
      if (version === pageVersion.current) setBooking(updated);
    } catch (failure) {
      if (version === pageVersion.current)
        setError(
          apiError(failure) + ' Nếu chưa rõ kết quả, bấm cập nhật trạng thái trước khi thử lại.',
        );
    } finally {
      if (version === pageVersion.current) {
        requestInFlight.current = false;
        setBusy(false);
      }
    }
  };
  useEffect(() => {
    if (
      isGroup ||
      !state?.createQr ||
      loading ||
      !pending ||
      cancelOpen ||
      cancelNeedsRefresh ||
      !enabled ||
      payment ||
      String(booking?.id) !== bookingId
    )
      return;
    const attempt = key + ':' + bookingId;
    if (autoQr.current === attempt) return;
    autoQr.current = attempt;
    pay();
  }, [
    isGroup,
    state?.createQr,
    key,
    bookingId,
    booking?.id,
    loading,
    pending,
    cancelOpen,
    cancelNeedsRefresh,
    enabled,
    payment,
  ]);

  const cancelPayment = async () => {
    if (requestInFlight.current || loading || !cancelOpen || !canCancel) return;
    const version = pageVersion.current;
    const id = booking.id;
    requestInFlight.current = true;
    setBusy(true);
    setError('');
    try {
      if (!isGroup) {
        const quote = await bookingApi.cancellationQuote(id);
        if (version !== pageVersion.current) return;
        if (
          !quote.cancellationEnabled ||
          quote.paidAmount == null ||
          Number(quote.paidAmount) !== 0
        ) {
          setCancelNeedsRefresh(true);
          setError('Đơn đã thay đổi trạng thái nên chưa thể hủy. Hãy cập nhật trạng thái.');
          return;
        }
      }

      const updated = await (isGroup
        ? recurringApi.cancel(id).then(asGroupBooking)
        : bookingApi.cancel(id));
      if (version !== pageVersion.current) return;
      setBooking(updated);
      setPayment(null);
    } catch (failure) {
      if (version === pageVersion.current) {
        setCancelNeedsRefresh(true);
        setError(apiError(failure) + ' Hãy cập nhật trạng thái trước khi thử lại.');
      }
    } finally {
      if (version === pageVersion.current) {
        setCancelOpen(false);
        requestInFlight.current = false;
        setBusy(false);
      }
    }
  };

  const confirmed = booking?.status === 'CONFIRMED' || booking?.status === 'COMPLETED';
  const status = confirmed
    ? 'Đã xác nhận'
    : pending
      ? 'Chờ thanh toán'
      : booking?.status === 'CANCELLED'
        ? 'Đã hủy'
        : booking?.status === 'EXPIRED' || (booking?.status === 'PENDING' && remaining === 0)
          ? 'Đã hết hạn'
          : 'Chưa có thông tin';
  const canShowQr =
    pending &&
    payment?.checkoutUrl &&
    !payment.reconciliationReason &&
    (!payment.status || payment.status === 'PENDING');
  const courtId = booking?.courtId ?? booking?.details?.[0]?.courtId;
  const chooseTimeUrl =
    courtId == null
      ? '/venues'
      : '/court-booking/' +
        encodeURIComponent(courtId) +
        (booking.bookingDate ? '?date=' + encodeURIComponent(booking.bookingDate) : '');
  const title = confirmed
    ? booking.status === 'COMPLETED'
      ? 'Đã hoàn tất lượt đặt sân'
      : 'Đặt sân đã xác nhận'
    : pending || !booking
      ? 'Thanh toán đặt sân'
      : 'Chi tiết đặt sân';
  return (
    <div className="booking-checkout payment-checkout mx-auto w-full max-w-6xl space-y-4 px-4 py-4 sm:px-6 lg:px-8">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <Link
          to={bookingsUrl}
          className="inline-flex items-center gap-2 text-sm font-medium text-primary hover:underline"
        >
          <ArrowLeft size={16} aria-hidden="true" /> Lịch đặt của tôi
        </Link>
        <div className="flex flex-wrap items-center gap-2">

          {bookingId && (
            <Button variant="outline" className="h-9" disabled={busy || loading} onClick={refresh}>
              <RefreshCw size={15} aria-hidden="true" /> Cập nhật trạng thái
            </Button>
          )}
        </div>
      </div>
      <header
        className={
          confirmed
            ? 'flex flex-wrap items-center justify-between gap-4 rounded-3xl border bg-brand-forest p-5 text-white sm:p-7'
            : 'flex flex-wrap items-center justify-between gap-3 rounded-2xl border bg-card p-5'
        }
      >
        <div className="flex min-w-0 items-start gap-3">
          {confirmed && (
            <span className="grid size-11 shrink-0 place-items-center rounded-xl bg-brand-lime text-brand-forest">
              <CircleCheck size={24} aria-hidden="true" />
            </span>
          )}
          <div className="min-w-0 space-y-1">
            <h1 className="text-2xl font-extrabold tracking-tight sm:text-3xl">
              {isGroup && pending ? 'Thanh toán đặt sân cố định' : title}
            </h1>
            {confirmed && (
              <p role="status" className="text-sm text-white/80">
                Lịch của bạn đã được xác nhận. Bạn không cần thanh toán lại.
              </p>
            )}
          </div>
        </div>
        {booking && !confirmed && (
          <span
            className={
              pending
                ? 'rounded-full bg-amber-100 px-3 py-1 text-xs font-semibold text-amber-900'
                : 'rounded-full bg-muted px-3 py-1 text-xs font-semibold'
            }
          >
            {status}
          </span>
        )}
        {confirmed && (
          <Link
            className={buttonVariants({ className: 'h-10 w-full px-4 font-bold sm:w-auto' })}
            to={bookingsUrl}
          >
            Xem sân đã đặt
          </Link>
        )}
      </header>
      <BookingError message={error} />
      {loading && (
        <p role="status" className="text-sm text-muted-foreground">
          Đang cập nhật thông tin đặt sân…
        </p>
      )}
      {!bookingId && (
        <BookingCard>
          <p>Chọn một lượt đặt để xem chi tiết và thanh toán.</p>
          <Link className={buttonVariants()} to="/my-bookings">
            Mở lịch đặt của tôi
          </Link>
        </BookingCard>
      )}
      {payment?.reconciliationReason && (
        <p
          role="alert"
          className="rounded-xl border border-destructive/30 bg-destructive/5 p-3 text-sm text-destructive"
        >
          {paymentReviewMessages[payment.reconciliationReason] ||
            'Giao dịch cần được kiểm tra. Vui lòng liên hệ SportHub.'}{" Không chuyển thêm tiền."}
        </p>
      )}
      {booking && (
        <div className="grid min-w-0 items-start gap-4 lg:grid-cols-[minmax(0,1.15fr)_minmax(0,1fr)]">
          <div
            className={
              pending ? 'min-w-0 space-y-4 lg:col-start-1 lg:row-start-1' : 'min-w-0 space-y-4'
            }
          >
            {isGroup ? <GroupSchedule booking={booking} /> : <BookingSchedule booking={booking} />}
            {pending && <BookingBill booking={booking} payment={payment} pending={pending} />}
            {!confirmed && !pending && (
              <BookingCard>
                <p className="text-sm text-muted-foreground">
                  {status === 'Đã hết hạn'
                    ? 'Đơn đã hết hạn giữ chỗ. Bạn có thể chọn khung giờ mới.'
                    : 'Lượt đặt này không chờ thanh toán.'}
                </p>
                <Link className={buttonVariants()} to={isGroup ? bookingsUrl : chooseTimeUrl}>
                  {isGroup ? 'Xem lịch đặt cố định' : 'Chọn lại giờ sân'}
                </Link>
              </BookingCard>
            )}
          </div>
          <div
            className={
              pending
                ? 'row-start-1 min-w-0 space-y-4 lg:col-start-2 lg:sticky lg:top-24'
                : 'min-w-0'
            }
          >
            {pending && (
              <BookingCard>
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h2 className="flex items-center gap-2 text-lg font-bold">
                    <QrCode size={20} className="text-primary" aria-hidden="true" />
                    Thanh toán payOS
                  </h2>
                  {remaining != null && (
                    <span className="inline-flex items-center gap-1.5 rounded-full bg-amber-100 px-3 py-1 text-xs font-semibold tabular-nums text-amber-900">
                      <Clock3 size={14} aria-hidden="true" />
                      Giữ chỗ còn {Math.floor(remaining / 60)}:
                      {String(remaining % 60).padStart(2, '0')}
                    </span>
                  )}
                </div>
                <p className="text-sm text-muted-foreground">
                  {"Số tiền cần thanh toán "}
                  <strong className="ml-1 text-lg tabular-nums text-foreground">
                    {money(booking.totalAmount)}
                  </strong>
                </p>
                {playStarted && !isGroup && (
                  <p className="text-sm">
                    Khung giờ đã bắt đầu. Bạn vẫn có thể thanh toán trong thời gian giữ chỗ còn lại.
                    Giá và giờ kết thúc giữ nguyên. Đơn này không hỗ trợ tự hủy sau khi thanh toán.
                  </p>
                )}
                {!playStarted && booking.freeCancellationUsed && (
                  <p className="text-sm">Bạn đã hủy miễn phí khung giờ trùng trước đó. Đơn này áp dụng tỷ lệ hoàn sau hạn miễn phí nếu hủy.</p>
                )}
                {!enabled && (
                  <p role="status" className="text-sm text-muted-foreground">
                    payOS hiện chưa khả dụng. Vui lòng thử lại sau.
                  </p>
                )}
                {cancelNeedsRefresh ? (
                  <p role="status" className="text-sm text-muted-foreground">
                    Cập nhật trạng thái để xem đơn còn giữ chỗ hay đã hủy.
                  </p>
                ) : canShowQr ? (
                  <>
                    {qrImage && (
                      <div className="mx-auto w-fit max-w-full rounded-2xl border bg-white p-3">
                        <img
                          src={qrImage}
                          alt="VietQR thanh toán payOS"
                          className="h-auto max-w-full"
                          width="240"
                          height="240"
                        />
                      </div>
                    )}
                    <a
                      className={buttonVariants({ className: 'h-11 w-full font-bold' })}
                      href={payment.checkoutUrl}
                      target="_blank"
                      rel="noopener noreferrer"
                    >
                      Mở trang thanh toán payOS
                    </a>
                    <p className="text-xs text-muted-foreground">
                      {qrImage ? 'Quét QR hoặc mở trang payOS.' : 'Mở trang payOS để thanh toán.'}{" Kiểm tra người nhận và số tiền trước khi chuyển."}
                    </p>
                  </>
                ) : (
                  <Button
                    className="h-11 w-full font-bold"
                    disabled={busy || loading || !enabled || Boolean(payment?.reconciliationReason)}
                    onClick={pay}
                  >
                    {busy ? 'Đang chuẩn bị thanh toán…' : 'Tạo QR payOS'}
                  </Button>
                )}
                {canCancel && (
                  <div className="border-t pt-3">
                    <Button variant="outline" className="h-10 w-full" disabled={busy || loading}
                      onClick={() => setCancelOpen(true)}>Hủy thanh toán</Button>
                  </div>
                )}
              </BookingCard>
            )}
            {!pending && <BookingBill booking={booking} payment={payment} pending={pending} />}
          </div>
        </div>
      )}
      <Dialog
        open={cancelOpen && pending}
        onOpenChange={(open) => {
          if (!busy) setCancelOpen(open);
        }}
      >
        <DialogContent showCloseButton={!busy}>
          <DialogTitle>Hủy thanh toán cho đơn này?</DialogTitle>
          <DialogDescription>
            Chỉ xác nhận nếu bạn chưa chuyển tiền. Hủy đơn sẽ trả lại giờ đang giữ. Sau khi hủy,
            đừng chuyển tiền vào mã QR cũ.
          </DialogDescription>
          <DialogFooter>
            <Button variant="outline" disabled={busy} onClick={() => setCancelOpen(false)}>
              Tiếp tục giữ chỗ
            </Button>
            <Button
              variant="destructive"
              disabled={busy || loading || !canCancel}
              onClick={cancelPayment}
            >
              {busy ? 'Đang hủy…' : 'Xác nhận hủy'}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
      <nav className="flex flex-wrap gap-x-4 gap-y-2 text-sm" aria-label="Điều hướng đặt sân">
        <Link to="/payment-history" className="font-medium text-primary hover:underline">
          Lịch sử thanh toán / hoàn tiền
        </Link>
        <Link to="/venues" className="font-medium text-primary hover:underline">
          Tìm sân
        </Link>
      </nav>
    </div>
  );
}
