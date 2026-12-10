import { inactiveSportError, inactiveSportMessage, requireActiveCourtSport } from '@/services/sport-selection';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import {
  ArrowLeft,
  CalendarDays,
  ClipboardList,
  Clock,
  TicketPercent,
  UserRound,
} from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError, readBookingDraft } from '@/services/bookingService';
import { selectionRanges } from '@/user/components/court-schedule-view.mjs';
import { paymentSessionToken, subscribePaymentSession } from '@/services/payment-session';

export default function UserBookingConfirmPage() {
  const navigate = useNavigate();
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  const [draft, setDraft] = useState(() => {
    const value = readBookingDraft();
    return value ? { ...value, requestId: value.requestId || crypto.randomUUID() } : null;
  });
  const [profile, setProfile] = useState(null);
  const [voucher, setVoucher] = useState(draft?.attempt?.body?.voucherCode || '');
  const [quote, setQuote] = useState(draft?.attempt?.quote || null);
  const [attempt, setAttempt] = useState(draft?.attempt || null);
  const [note, setNote] = useState(draft?.note || draft?.attempt?.body?.note || '');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [quoting, setQuoting] = useState(false);
  const [changed, setChanged] = useState(false);
  const requestInFlight = useRef(false);
  const quoteVersion = useRef(0);
  const owner = useRef(draft?.attempt?.ownerId);
  const base = () => ({
    courtId: draft.courtId,
    bookingDate: draft.bookingDate,
    timeSlotIds: draft.slots.map((slot) => slot.timeSlotId),
    bookingType: 'PRIVATE',
  });
  const persist = (pending, extra = {}) =>
    sessionStorage.setItem(
      'bookingDraft',
      JSON.stringify({ ...draft, note, ...extra, attempt: pending }),
    );

  const loadQuote = async (code = '') => {
    const version = ++quoteVersion.current;
    setQuoting(true);
    setQuote(null);
    setError('');
    try {
      const result = await bookingApi.bookingQuote({
        ...base(),
        ...(code.trim() ? { voucherCode: code.trim() } : {}),
      });
      if (version === quoteVersion.current && token === paymentSessionToken()) {
        setQuote(result);
        setChanged(false);
        if (!result.voucherValid) setError(result.message || 'Voucher không còn áp dụng.');
      }
    } catch (failure) {
      if (version === quoteVersion.current) setError(apiError(failure));
    } finally {
      if (version === quoteVersion.current) setQuoting(false);
    }
  };

  useEffect(() => {
    let active = true;
    setProfile(null);
    if (!draft?.slots?.length) return;
    bookingApi
      .profile()
      .then((data) => {
        if (!active || token !== paymentSessionToken()) return;
        if (owner.current != null && owner.current !== data.id) {
          sessionStorage.removeItem('bookingDraft');
          setAttempt(null);
          setDraft(null);
          return;
        }
        owner.current = data.id;
        setProfile(data);
        if (!draft.attempt) loadQuote();
      })
      .catch((failure) => {
        if (active) setError(apiError(failure));
      });
    return () => {
      active = false;
      quoteVersion.current++;
    };
  }, [token]);

  const createBooking = async () => {
    if (
      requestInFlight.current ||
      !profile ||
      !draft ||
      quoting ||
      (!attempt && !quote?.voucherValid)
    )
      return;
    if (attempt && attempt.ownerId !== profile.id) return;
    const originalToken = token;
    const pending = attempt || {
      ownerId: profile.id,
      quote,
      body: {
        ...base(),
        note,
        requestId: draft.requestId,
        expectedTotal: quote.totalAmount,
        revision: quote.revision,
        ...(quote.voucherCode ? { voucherCode: quote.voucherCode } : {}),
      },
    };

    requestInFlight.current = true;
    setBusy(true);
    setError('');
    try {
      if (!attempt) {
        try {
          await requireActiveCourtSport(draft.courtId);
        } catch (failure) {
          if (originalToken !== paymentSessionToken()) return;
          if (inactiveSportError(failure)) setQuote(null);
          setError(inactiveSportError(failure) ? inactiveSportMessage : apiError(failure));
          return;
        }
        if (originalToken !== paymentSessionToken()) return;
        persist(pending);
        setAttempt(pending);
      }
      const booking = await bookingApi.create(pending.body);
      if (originalToken !== paymentSessionToken()) return;
      sessionStorage.removeItem('bookingDraft');
      navigate('/payment?bookingId=' + booking.id, { replace: true, state: { createQr: true } });
    } catch (failure) {
      if (originalToken !== paymentSessionToken()) return;
      const conflict = failure.response?.data;
      if (conflict?.code === 'QUOTE_CHANGED' && conflict.currentQuote) {
        setAttempt(null);
        persist(null);
        setQuote(conflict.currentQuote);
        setChanged(true);
        setError(
          conflict.currentQuote.voucherValid
            ? 'Báo giá đã thay đổi. Hãy kiểm tra từng khung giờ và xác nhận lại.'
            : conflict.currentQuote.message ||
                'Voucher không còn áp dụng. Bỏ mã hoặc kiểm tra lại.',
        );
      } else if (failure.response && failure.response.status < 500) {

        setAttempt(null);
        persist(null);
        setQuote(null);
        setError(apiError(failure));
      } else
        setError(
          'Chưa xác định yêu cầu đã được lưu hay chưa. Thử lại đúng yêu cầu để lấy đơn đã tạo.',
        );
    } finally {
      requestInFlight.current = false;
      setBusy(false);
    }
  };

  if (!draft?.slots?.length)
    return (
      <BookingPanel title="Xác nhận đặt sân">
        <BookingCard>
          <p>Chọn sân và khung giờ để tiếp tục đặt sân.</p>
          <div className="flex flex-wrap gap-2">
            <Link className={buttonVariants()} to="/venues">
              Chọn sân
            </Link>
            <Link className={buttonVariants({ variant: 'outline' })} to="/my-bookings">
              Xem lịch đặt
            </Link>
          </div>
        </BookingCard>
      </BookingPanel>
    );
  const frozen = busy || Boolean(attempt);
  const selectedSlots = quote?.slots ?? draft.slots;
  const bookingLink =
    '/court-booking/' + draft.courtId + '?date=' + encodeURIComponent(draft.bookingDate);
  return (
    <BookingPanel title="Xác nhận đặt sân">
      {!attempt && (
        <Link
          to={bookingLink}
          className="inline-flex items-center gap-2 text-sm font-semibold text-primary hover:underline"
        >
          <ArrowLeft size={16} /> Chọn lại lịch
        </Link>
      )}
      <BookingError message={error} />
      {attempt && (
        <p role="status" className="rounded-xl border bg-card p-3 text-sm">
          Đang giữ nguyên yêu cầu trước để thử lại an toàn.
        </p>
      )}
      <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,7fr)_minmax(0,5fr)]">
        <div className="min-w-0 space-y-4">
          <BookingCard>
            <h2 className="flex items-center gap-2 font-bold">
              <UserRound size={17} />
              Thông tin người đặt
            </h2>
            <dl className="grid gap-3 text-sm sm:grid-cols-2">
              <div>
                <dt className="text-muted-foreground">Người đặt</dt>
                <dd className="mt-1 break-words font-semibold">
                  {profile?.fullName || profile?.username || 'Đang tải tài khoản...'}
                </dd>
              </div>
              <div>
                <dt className="text-muted-foreground">Số điện thoại</dt>
                <dd className="mt-1 break-words font-semibold">
                  {profile?.phone || 'Chưa cập nhật số điện thoại'}
                </dd>
              </div>
            </dl>
            <div className="space-y-2 border-t pt-4">
              <label htmlFor="booking-note" className="block text-sm font-medium">
                Ghi chú
              </label>
              <textarea
                id="booking-note"
                value={note}
                maxLength={500}
                disabled={frozen}
                placeholder="Ghi chú cho cơ sở (không bắt buộc)"
                onChange={(event) => {
                  setNote(event.target.value);
                  persist(null, { note: event.target.value });
                }}
                className="min-h-20 w-full rounded-xl border border-border bg-background p-3 text-sm"
              />
            </div>
          </BookingCard>
          <BookingCard>
            <h2 className="flex items-center gap-2 font-bold">
              <ClipboardList size={17} />
              Chi tiết đặt sân
            </h2>
            <div className="overflow-x-auto rounded-xl border">
              <table className="w-full min-w-72 text-left text-sm">
                <thead className="bg-muted text-xs text-muted-foreground">
                  <tr>
                    <th className="p-3">Sân</th>
                    <th className="p-3">Khung giờ</th>
                    <th className="p-3 text-right">Đơn giá</th>
                  </tr>
                </thead>
                <tbody>
                  {selectedSlots.map((slot) => (
                    <tr key={slot.timeSlotId} className="border-t">
                      <td className="p-3 font-semibold">{draft.courtName}</td>
                      <td className="whitespace-nowrap p-3 tabular-nums">
                        {slot.startTime?.slice(0, 5)} – {slot.endTime?.slice(0, 5)}
                      </td>
                      <td className="p-3 text-right tabular-nums">
                        {quote ? money(slot.price) : '—'}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </BookingCard>
        </div>
        <aside className="min-w-0 lg:sticky lg:top-24">
          <BookingCard>
            <h2 className="text-lg font-bold">Tóm tắt đặt sân</h2>
            <div className="space-y-1.5 rounded-xl bg-accent p-4 text-sm">
              <p className="font-semibold">{draft.courtName}</p>
              <p className="text-muted-foreground">{draft.venueName}</p>
              <p className="flex flex-wrap items-center gap-2 pt-1">
                <CalendarDays size={15} />
                {draft.bookingDate.split('-').reverse().join('/')} · {selectedSlots.length} khung
                giờ
              </p>
              <p className="flex items-start gap-2 font-bold">
                <Clock size={15} className="mt-0.5 shrink-0" />
                {selectionRanges(selectedSlots)}
              </p>
            </div>
            <div className="space-y-2 border-t pt-4">
              <label htmlFor="voucher" className="flex items-center gap-2 text-sm font-semibold">
                <TicketPercent size={16} />
                Mã giảm giá
              </label>
              <div className="flex flex-wrap gap-2">
                <Input
                  id="voucher"
                  value={voucher}
                  disabled={frozen}
                  maxLength={50}
                  className="h-10 min-w-24 flex-1"
                  placeholder="Nhập mã giảm giá"
                  onChange={(event) => setVoucher(event.target.value)}
                />
                <Button
                  variant="outline"
                  className="h-10"
                  disabled={frozen || quoting || !voucher.trim() || !profile}
                  onClick={() => loadQuote(voucher)}
                >
                  {quoting ? 'Đang kiểm tra...' : 'Áp dụng'}
                </Button>
                {(voucher || quote?.voucherCode) && (
                  <Button
                    variant="ghost"
                    disabled={frozen || quoting}
                    onClick={() => {
                      setVoucher('');
                      loadQuote('');
                    }}
                  >
                    Bỏ mã
                  </Button>
                )}
              </div>
              {quoting && (
                <p role="status" className="text-xs text-muted-foreground">
                  Đang tính tiền sân…
                </p>
              )}
              {quote?.voucherCode && quote.voucherValid && (
                <p role="status" className="text-sm text-success-ink">
                  Đã áp dụng {quote.voucherCode}
                </p>
              )}
            </div>
            {quote && (
              <div className="space-y-2 border-t pt-4 text-sm">
                <p className="flex justify-between">
                  <span>Tạm tính</span>
                  <strong>{money(quote.subtotal)}</strong>
                </p>
                <p className="flex justify-between">
                  <span>Giảm giá</span>
                  <strong>{money(quote.discountAmount)}</strong>
                </p>
                <p className="flex flex-wrap items-baseline justify-between gap-2 rounded-xl bg-accent p-3 font-bold">
                  <span>Tổng dự kiến</span>
                  <strong
                    className="text-lg tabular-nums text-primary"
                    aria-label="Tổng tiền dự kiến"
                  >
                    {money(quote.totalAmount)}
                  </strong>
                </p>
              </div>
            )}
            {!quote && !quoting && (
              <Button
                variant="outline"
                disabled={frozen || !profile}
                onClick={() => loadQuote(voucher)}
              >
                Lấy lại báo giá
              </Button>
            )}
            <Button
              disabled={busy || quoting || !profile || (!attempt && !quote?.voucherValid)}
              className="h-11 w-full rounded-xl font-bold"
              onClick={createBooking}
            >
              {busy
                ? 'Đang đặt sân…'
                : attempt
                  ? 'Thử lại yêu cầu'
                  : changed
                    ? 'Xác nhận báo giá mới'
                    : 'Đặt sân và thanh toán'}
            </Button>
          </BookingCard>
        </aside>
      </div>
    </BookingPanel>
  );
}
