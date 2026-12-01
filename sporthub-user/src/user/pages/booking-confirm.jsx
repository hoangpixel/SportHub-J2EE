import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError, readBookingDraft } from '@/services/bookingService';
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
  const base = () => ({ courtId: draft.courtId, bookingDate: draft.bookingDate,
    timeSlotIds: draft.slots.map(slot => slot.timeSlotId), bookingType: 'PRIVATE' });
  const persist = (pending, extra = {}) => sessionStorage.setItem('bookingDraft',
    JSON.stringify({ ...draft, note, ...extra, attempt: pending }));

  const loadQuote = async (code = '') => {
    const version = ++quoteVersion.current;
    setQuoting(true); setQuote(null); setError('');
    try {
      const result = await bookingApi.bookingQuote({ ...base(), ...(code.trim() ? { voucherCode: code.trim() } : {}) });
      if (version === quoteVersion.current && token === paymentSessionToken()) {
        setQuote(result); setChanged(false);
        if (!result.voucherValid) setError(result.message || 'Voucher không còn áp dụng.');
      }
    } catch (failure) { if (version === quoteVersion.current) setError(apiError(failure)); }
    finally { if (version === quoteVersion.current) setQuoting(false); }
  };

  useEffect(() => {
    let active = true;
    setProfile(null);
    if (!draft?.slots?.length) return;
    bookingApi.profile().then(data => {
      if (!active || token !== paymentSessionToken()) return;
      if (owner.current != null && owner.current !== data.id) {
        sessionStorage.removeItem('bookingDraft'); setAttempt(null); setDraft(null); return;
      }
      owner.current = data.id;
      setProfile(data);
      if (!draft.attempt) loadQuote();
    }).catch(failure => { if (active) setError(apiError(failure)); });
    return () => { active = false; quoteVersion.current++; };
  }, [token]);

  const createBooking = async () => {
    if (requestInFlight.current || !profile || !draft || quoting || (!attempt && !quote?.voucherValid)) return;
    if (attempt && attempt.ownerId !== profile.id) return;
    const originalToken = token;
    const pending = attempt || { ownerId: profile.id, quote, body: { ...base(), note,
      requestId: draft.requestId, expectedTotal: quote.totalAmount, revision: quote.revision,
      ...(quote.voucherCode ? { voucherCode: quote.voucherCode } : {}) } };
    // Save BEFORE sending. A lost response/reload must replay this exact body and identity.
    persist(pending); setAttempt(pending);
    requestInFlight.current = true; setBusy(true); setError('');
    try {
      const booking = await bookingApi.create(pending.body);
      if (originalToken !== paymentSessionToken()) return;
      sessionStorage.removeItem('bookingDraft');
      navigate('/payment?bookingId=' + booking.id, { replace: true });
    } catch (failure) {
      if (originalToken !== paymentSessionToken()) return;
      const conflict = failure.response?.data;
      if (conflict?.code === 'QUOTE_CHANGED' && conflict.currentQuote) {
        setAttempt(null); persist(null);
        setQuote(conflict.currentQuote); setChanged(true);
        setError(conflict.currentQuote.voucherValid
          ? 'Báo giá đã thay đổi. Hãy kiểm tra từng khung giờ và xác nhận lại.'
          : (conflict.currentQuote.message || 'Voucher không còn áp dụng. Bỏ mã hoặc kiểm tra lại.'));
      } else if (failure.response && failure.response.status < 500) {
        // A definite rejected response permits correcting the draft; a network failure remains replay-only.
        setAttempt(null); persist(null); setQuote(null); setError(apiError(failure));
      } else setError('Chưa xác định yêu cầu đã được lưu hay chưa. Thử lại đúng yêu cầu để lấy đơn đã tạo.');
    } finally { requestInFlight.current = false; setBusy(false); }
  };

  if (!draft?.slots?.length) return <BookingPanel title="Xác nhận đặt sân"><p>Chưa có lựa chọn hoặc booking đã được tạo.</p><Link to="/my-bookings">Xem lịch đặt</Link><br /><Link to="/venues">Chọn sân</Link></BookingPanel>;
  const frozen = busy || Boolean(attempt);
  return <BookingPanel title="Xác nhận đặt sân">
    <BookingError message={error} />
    {attempt && <p role="status">Đang giữ nguyên yêu cầu trước để thử lại an toàn.</p>}
    <div className="grid lg:grid-cols-2 gap-6"><BookingCard>
      <h2 className="font-bold">Thông tin người đặt</h2>
      <p>{profile?.fullName || profile?.username || 'Đang tải tài khoản...'}</p><p>{profile?.phone || 'Chưa cập nhật số điện thoại'}</p>
      <label htmlFor="booking-note" className="block text-sm">Ghi chú</label>
      <textarea id="booking-note" value={note} maxLength={500} disabled={frozen}
        onChange={event => { setNote(event.target.value); persist(null, { note: event.target.value }); }}
        className="w-full rounded-xl border border-border bg-background p-3" />
      {!attempt && <Link to={'/court-booking/' + draft.courtId} className="text-primary">Chọn lại lịch</Link>}
    </BookingCard><BookingCard>
      <h2 className="font-bold">{draft.courtName}</h2><p>{draft.venueName} · {draft.bookingDate}</p>
      {quoting && <p role="status">Đang lấy báo giá từ server...</p>}
      {(quote?.slots || []).map(slot => <div key={slot.timeSlotId} className="flex justify-between text-sm">
        <span>{slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}</span><span>{money(slot.price)}</span></div>)}
      <label htmlFor="voucher" className="block font-bold text-sm">Mã ưu đãi (không bắt buộc)</label>
      <div className="flex gap-2"><Input id="voucher" value={voucher} disabled={frozen} placeholder="Nhập mã voucher"
        onChange={event => setVoucher(event.target.value)} />
        <Button variant="outline" disabled={frozen || quoting || !voucher.trim() || !profile}
          onClick={() => loadQuote(voucher)}>{quoting ? 'Đang kiểm tra...' : 'Áp dụng'}</Button>
        {(voucher || quote?.voucherCode) && <Button variant="outline" disabled={frozen || quoting}
          onClick={() => { setVoucher(''); loadQuote(''); }}>Bỏ mã</Button>}
      </div>
      {quote?.voucherCode && quote.voucherValid && <p role="status">Đã áp dụng {quote.voucherCode}</p>}
      {quote && <><p>Tạm tính: {money(quote.subtotal)}</p><p>Giảm giá: {money(quote.discountAmount)}</p>
        <p className="font-bold text-lg">Tổng dự kiến: {money(quote.totalAmount)}</p></>}
      {!quote && !quoting && <Button variant="outline" disabled={frozen || !profile} onClick={() => loadQuote(voucher)}>Lấy lại báo giá</Button>}
      <p className="text-xs text-muted-foreground">Giá từng khung giờ và voucher do server báo. Nhập mã chưa áp dụng sẽ không được giảm.</p>
      <Button disabled={busy || quoting || !profile || (!attempt && !quote?.voucherValid)} className="w-full" onClick={createBooking}>
        {busy ? 'Đang tạo booking...' : attempt ? 'Thử lại yêu cầu' : changed ? 'Xác nhận báo giá mới' : 'Tạo booking và thanh toán'}
      </Button>
    </BookingCard></div>
  </BookingPanel>;
}
