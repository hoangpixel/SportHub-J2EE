import { useEffect, useRef, useState } from 'react';
import { Link, useLocation, useSearchParams } from 'react-router-dom';
import { ArrowLeft, CalendarDays, Clock3, QrCode, RefreshCw, ShieldCheck } from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';
import QRCode from 'qrcode';

export default function UserPaymentPage() {
  const [params] = useSearchParams();
  const { state, key } = useLocation();
  const autoQr = useRef(null);
  const [now, setNow] = useState(Date.now);
  const bookingId = params.get('bookingId');
  const [booking, setBooking] = useState(null);
  const [payment, setPayment] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [enabled, setEnabled] = useState(false);
  const [qrImage, setQrImage] = useState('');
  const requestInFlight = useRef(false);
  const pageVersion = useRef(0);
  useEffect(() => {
    ++pageVersion.current;
    let active = true;
    requestInFlight.current = false; setBusy(false); setEnabled(false);
    setBooking(null); setPayment(null); setError(''); setLoading(true);
    if (!bookingId) { setLoading(false); return; }
    Promise.all([bookingApi.get(bookingId), bookingApi.payment(bookingId), bookingApi.paymentStatus()])
      .then(([data, receipt, provider]) => { if (active) { setBooking(data); setPayment(receipt); setEnabled(provider.enabled); } })
      .catch((failure) => { if (active) setError(apiError(failure)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; ++pageVersion.current; };
  }, [bookingId]);
  useEffect(() => {
    let active = true; setQrImage('');
    if (payment?.qrCode) QRCode.toDataURL(payment.qrCode, { width: 280, margin: 2 })
      .then((url) => { if (active) setQrImage(url); }).catch(() => {});
    return () => { active = false; };
  }, [payment?.qrCode]);
  useEffect(() => {
    if (!bookingId || booking?.status !== 'PENDING') return;
    let active = true, timer;
    const poll = async () => {
      try {
        const [data, receipt] = await Promise.all([bookingApi.get(bookingId), bookingApi.payment(bookingId)]);
        if (active) { setBooking(data); setPayment(receipt); }
      } catch (failure) { if (active) setError(apiError(failure)); }
      finally { if (active) timer = setTimeout(poll, 4000); }
    };
    timer = setTimeout(poll, 4000);
    return () => { active = false; clearTimeout(timer); };
  }, [bookingId, booking?.status]);
  const refresh = async () => {
    const version = pageVersion.current;
    setLoading(true); setError('');
    try { const [data, receipt] = await Promise.all([bookingApi.get(bookingId), bookingApi.payment(bookingId)]); if (version === pageVersion.current) { setBooking(data); setPayment(receipt); } }
    catch (failure) { if (version === pageVersion.current) setError(apiError(failure)); }
    finally { if (version === pageVersion.current) setLoading(false); }
  };
  const deadline = booking?.expiresAt ? Date.parse(booking.expiresAt + '+07:00') : null;
  const remaining = Number.isFinite(deadline) ? Math.max(0, Math.ceil((deadline - now) / 1000)) : null;
  const pending = booking?.status === 'PENDING' && remaining !== 0;
  useEffect(() => {
    if (!pending || deadline == null) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [pending, deadline]);

  const pay = async () => {
    if (requestInFlight.current || !pending || !enabled || String(booking.id) !== bookingId || (deadline != null && Date.now() >= deadline)) return;
    const version = pageVersion.current;
    requestInFlight.current = true; setBusy(true); setError('');
    try {
      const result = await bookingApi.pay(booking.id);
      if (version !== pageVersion.current) return;
      setPayment(result);
      const updated = await bookingApi.get(booking.id);
      if (version === pageVersion.current) setBooking(updated);
    } catch (failure) {
      if (version === pageVersion.current) setError(apiError(failure) + ' Nếu chưa rõ kết quả, bấm cập nhật trạng thái trước khi thử lại.');
    } finally { if (version === pageVersion.current) { requestInFlight.current = false; setBusy(false); } }
  };
  useEffect(() => {
    if (!state?.createQr || loading || !pending || !enabled || payment || String(booking?.id) !== bookingId) return;
    const attempt = key + ':' + bookingId;
    if (autoQr.current === attempt) return;
    autoQr.current = attempt;
    pay();
  }, [state?.createQr, key, bookingId, booking?.id, loading, pending, enabled, payment]);

  const confirmed = booking?.status === 'CONFIRMED' || booking?.status === 'COMPLETED';
  const status = confirmed ? 'Đã xác nhận' : pending ? 'Chờ thanh toán'
    : remaining === 0 || booking?.status === 'EXPIRED' ? 'Đã hết hạn'
      : booking?.status === 'CANCELLED' ? 'Đã hủy' : 'Chưa có thông tin';
  const canShowQr = pending && payment?.checkoutUrl && !payment.reconciliationReason
    && (!payment.status || payment.status === 'PENDING');
  return <BookingPanel title={confirmed ? 'Đặt sân đã xác nhận' : 'Thanh toán đặt sân'}>
    <div className="flex flex-wrap items-center justify-between gap-3">
      <Link to="/my-bookings" className="inline-flex items-center gap-2 text-sm text-muted-foreground hover:text-foreground"><ArrowLeft size={16} /> Lịch đặt của tôi</Link>
      {bookingId && <Button variant="outline" disabled={busy || loading} onClick={refresh}><RefreshCw size={15} /> Cập nhật trạng thái</Button>}
    </div>
    <BookingError message={error} />
    {loading && <p role="status">Đang lấy trạng thái từ server...</p>}
    {!bookingId && <p>Thiếu mã booking. Vào lịch đặt để chọn booking cần thanh toán.</p>}
    {booking && <div className="grid items-start gap-5 lg:grid-cols-[minmax(0,1.1fr)_minmax(0,1fr)]">
      <BookingCard>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="text-lg font-bold">Thông tin đặt sân</h2>
          <span className="rounded-full border bg-muted px-3 py-1 text-xs font-semibold">{status}</span>
        </div>
        {booking.details.map(detail => <div key={detail.courtId + ':' + detail.timeSlotId} className="space-y-1 rounded-xl border bg-muted/30 p-4">
          <h3 className="font-semibold">{detail.courtName}</h3>
          <p className="flex flex-wrap items-center gap-2 text-sm text-muted-foreground"><CalendarDays size={15} />{booking.bookingDate?.split('-').reverse().join('/')}
            <span className="tabular-nums">{detail.startTime.slice(0, 5)} – {detail.endTime.slice(0, 5)}</span></p>
        </div>)}
        <dl className="space-y-3 border-t pt-4 text-sm">
          <div className="flex justify-between gap-4"><dt className="shrink-0 text-muted-foreground">Mã đặt sân</dt><dd className="min-w-0 break-all text-right font-mono">{booking.bookingCode}</dd></div>
          <div className="flex justify-between gap-4"><dt className="text-muted-foreground">Tạm tính</dt><dd>{money(booking.subtotal)}</dd></div>
          <div className="flex justify-between gap-4"><dt className="text-muted-foreground">Voucher</dt><dd>{booking.voucherCode || 'Không sử dụng'}</dd></div>
          <div className="flex justify-between gap-4"><dt className="text-muted-foreground">Giảm giá</dt><dd>{money(booking.discountAmount)}</dd></div>
          <div className="flex justify-between gap-4 border-t pt-3 text-lg font-bold"><dt>Tổng thanh toán</dt><dd>{money(booking.totalAmount)}</dd></div>
        </dl>
      </BookingCard>
      <BookingCard>
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="flex items-center gap-2 text-lg font-bold"><QrCode size={20} /> Thanh toán payOS</h2>
          {pending && remaining != null && <span className="inline-flex items-center gap-1.5 rounded-full bg-amber-100 px-3 py-1 text-sm font-semibold tabular-nums text-amber-900"><Clock3 size={15} /> Giữ chỗ còn {Math.floor(remaining / 60)}:{String(remaining % 60).padStart(2, '0')}</span>}
        </div>
        {payment && <p className="break-words text-xs text-muted-foreground">Mã giao dịch {payment.orderCode} · {payment.status}</p>}
        {payment?.reconciliationReason && <p role="alert" className="rounded-xl border border-destructive/30 p-3 text-sm text-destructive">Giao dịch cần đối soát ({payment.reconciliationReason}). Không chuyển thêm tiền; liên hệ SportHub.</p>}
        {confirmed ? <p role="status" className="flex items-start gap-2 rounded-xl border p-4 text-sm font-semibold"><ShieldCheck size={18} className="shrink-0" />Booking đã được xác nhận từ API. Không cần thanh toán lại.</p>
          : pending ? <>
            {!enabled && <p role="status">payOS chưa được cấu hình. Vui lòng thử lại sau.</p>}
            {canShowQr ? <>
              <div className="mx-auto w-fit max-w-full rounded-2xl border bg-white p-2">{qrImage && <img src={qrImage} alt="VietQR thanh toán payOS" className="max-w-full" width="280" height="280" />}</div>
              <a className={buttonVariants({ className: 'w-full rounded-full' })} href={payment.checkoutUrl} target="_blank" rel="noopener noreferrer">Mở trang thanh toán payOS</a>
            </> : <Button className="w-full rounded-full" disabled={busy || loading || !enabled || Boolean(payment?.reconciliationReason)} onClick={pay}>{busy ? 'Đang tạo link...' : 'Tạo QR payOS'}</Button>}
            <p className="text-xs text-muted-foreground">Kiểm tra người nhận và số tiền trước khi chuyển. Trạng thái sẽ cập nhật khi SportHub nhận xác nhận từ payOS.</p>
          </> : <p className="rounded-xl border p-3 text-sm text-muted-foreground">{status === 'Đã hết hạn' ? 'Đơn đã hết hạn giữ chỗ. Chọn khung giờ mới để đặt sân.' : 'Booking không còn ở trạng thái chờ thanh toán.'}</p>}
      </BookingCard>
    </div>}
    <div className="flex flex-wrap gap-4 text-sm"><Link to="/payment-history" className="text-primary">Lịch sử thanh toán / hoàn tiền</Link><Link to="/venues" className="text-primary">Tìm sân</Link></div>
  </BookingPanel>;
}
