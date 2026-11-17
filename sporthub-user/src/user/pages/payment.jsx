import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';

export default function UserPaymentPage() {
  const [params] = useSearchParams();
  const bookingId = params.get('bookingId');
  const [booking, setBooking] = useState(null);
  const [payment, setPayment] = useState(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const requestInFlight = useRef(false);
  useEffect(() => {
    let active = true;
    setBooking(null); setPayment(null); setError(''); setLoading(true);
    if (!bookingId) { setLoading(false); return; }
    bookingApi.get(bookingId).then((data) => { if (active) setBooking(data); })
      .catch((failure) => { if (active) setError(apiError(failure)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [bookingId]);
  const refresh = async () => {
    setLoading(true); setError('');
    try { setBooking(await bookingApi.get(bookingId)); }
    catch (failure) { setError(apiError(failure)); }
    finally { setLoading(false); }
  };
  const pay = async () => {
    if (requestInFlight.current || booking?.status !== 'PENDING') return;
    requestInFlight.current = true; setBusy(true); setError('');
    try {
      const result = await bookingApi.pay(booking.id);
      setPayment(result);
      setBooking(await bookingApi.get(booking.id));
    } catch (failure) {
      setError(apiError(failure) + ' Nếu chưa rõ kết quả, bấm cập nhật trạng thái trước khi thử lại.');
    } finally { requestInFlight.current = false; setBusy(false); }
  };
  const confirmed = booking?.status === 'CONFIRMED' || booking?.status === 'COMPLETED';
  return <BookingPanel title={confirmed ? 'Đặt sân đã xác nhận' : 'Thanh toán booking'}>
    <p className="text-sm text-muted-foreground">Demo thanh toán/hoàn tiền MOCK, không chuyển tiền ngân hàng thật.</p>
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
      {payment && <p role="status">Payment ID: {payment.id} · {payment.status} · {payment.transactionCode}</p>}
      {confirmed ? <p role="status" className="text-primary font-bold">Booking đã được xác nhận từ API. Không cần thanh toán lại.</p>
        : booking.status === 'PENDING' ? <>
          <p className="rounded-xl bg-muted p-3 text-sm">Thanh toán mô phỏng BANK_TRANSFER, không chuyển tiền thật. Chỉ hoạt động khi backend bật mock.</p>
          <Button disabled={busy || loading} onClick={pay}>{busy ? 'Đang xử lý...' : 'Thanh toán mock'}</Button>
        </> : <p>Booking không còn ở trạng thái chờ thanh toán.</p>}
    </BookingCard>}
    {bookingId && <Button variant="outline" disabled={busy || loading} onClick={refresh}>Cập nhật trạng thái</Button>}
    <div className="flex flex-wrap gap-4"><Link to="/my-bookings" className="text-primary">Lịch đặt của tôi</Link><Link to="/payment-history" className="text-primary">Lịch sử thanh toán / hoàn tiền</Link><Link to="/venues" className="text-primary">Tìm sân</Link></div>
  </BookingPanel>;
}
