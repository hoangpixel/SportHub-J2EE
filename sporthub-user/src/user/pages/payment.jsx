import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';
import QRCode from 'qrcode';

export default function UserPaymentPage() {
  const [params] = useSearchParams();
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
  const pay = async () => {
    if (requestInFlight.current || booking?.status !== 'PENDING') return;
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
  const confirmed = booking?.status === 'CONFIRMED' || booking?.status === 'COMPLETED';
  return <BookingPanel title={confirmed ? 'Đặt sân đã xác nhận' : 'Thanh toán booking'}>
    <p className="text-sm text-muted-foreground">Thanh toán qua payOS. Chỉ chuyển đúng số tiền khi link còn hiệu lực. Kết quả được xác nhận từ ngân hàng qua Backend.</p>
    <BookingError message={error} />
    {loading && <p role="status">Đang lấy trạng thái từ server...</p>}
    {!bookingId && <p>Thiếu mã booking. Vào lịch đặt để chọn booking cần thanh toán.</p>}
    {booking && <BookingCard>
      <h2 className="font-bold break-all">{booking.bookingCode}</h2>
      <p>Booking ID: {booking.id} · Ngày chơi: {booking.bookingDate}</p>
      {booking.details.map((detail) => <p key={detail.timeSlotId}>{detail.courtName} · {detail.startTime.slice(0, 5)} – {detail.endTime.slice(0, 5)}</p>)}
      <p>Tạm tính: {money(booking.subtotal)}</p><p>Voucher: {booking.voucherCode || 'Không sử dụng'} · Giảm: {money(booking.discountAmount)}</p>
      <p className="text-xl font-bold text-primary">Thanh toán: {money(booking.totalAmount)}</p>
      <p>Trạng thái booking: <strong>{booking.status}</strong></p>
      {booking.expiresAt && <p className="text-sm">Hạn giữ chỗ (giờ Việt Nam): {booking.expiresAt.replace('T', ' ')}</p>}
      {payment && <p role="status">Payment ID: {payment.id} · {payment.status} · Mã đơn: {payment.orderCode}</p>}
      {payment?.reconciliationReason && <p role="alert">Giao dịch cần đối soát ({payment.reconciliationReason}). Không chuyển thêm tiền; liên hệ SportHub.</p>}
      {confirmed ? <p role="status" className="text-primary font-bold">Booking đã được xác nhận từ API. Không cần thanh toán lại.</p>
        : booking.status === 'PENDING' ? <>
          {!enabled && <p role="status">payOS chưa được cấu hình. Vui lòng thử lại sau.</p>}
          {payment?.checkoutUrl && !payment.reconciliationReason ? <>
            {qrImage && <img src={qrImage} alt="VietQR thanh toán payOS" className="mx-auto max-w-full" width="280" height="280" />}
            <a className="text-primary underline" href={payment.checkoutUrl} target="_blank" rel="noopener noreferrer">Mở trang thanh toán payOS</a>
          </> : <Button disabled={busy || loading || !enabled || Boolean(payment?.reconciliationReason)} onClick={pay}>{busy ? 'Đang tạo link...' : 'Tạo QR payOS'}</Button>}
        </> : <p>Booking không còn ở trạng thái chờ thanh toán.</p>}
    </BookingCard>}
    {bookingId && <Button variant="outline" disabled={busy || loading} onClick={refresh}>Cập nhật trạng thái</Button>}
    <div className="flex flex-wrap gap-4"><Link to="/my-bookings" className="text-primary">Lịch đặt của tôi</Link><Link to="/payment-history" className="text-primary">Lịch sử thanh toán / hoàn tiền</Link><Link to="/venues" className="text-primary">Tìm sân</Link></div>
  </BookingPanel>;
}
