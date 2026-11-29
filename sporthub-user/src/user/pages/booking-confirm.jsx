import { useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError, readBookingDraft } from '@/services/bookingService';

export default function UserBookingConfirmPage() {
  const navigate = useNavigate();
  const [draft] = useState(readBookingDraft);
  const [profile, setProfile] = useState(null);
  const [voucher, setVoucher] = useState('');
  const [quote, setQuote] = useState(null);
  const [note, setNote] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const requestInFlight = useRef(false);
  const voucherVersion = useRef(0);
  const [quoting, setQuoting] = useState(false);
  useEffect(() => {
    let active = true;
    bookingApi.profile().then((data) => { if (active) setProfile(data); })
      .catch((failure) => { if (active) setError(apiError(failure)); });
    return () => { active = false; };
  }, []);
  const subtotal = draft?.slots?.reduce((sum, slot) => sum + Number(slot.price), 0) || 0;
  const applyVoucher = async () => {
    const version = ++voucherVersion.current;
    setQuote(null); setError(''); setQuoting(true);
    try {
      const result = await bookingApi.quote(voucher.trim(), subtotal);
      if (version === voucherVersion.current) setQuote(result);
    } catch (failure) { if (version === voucherVersion.current) setError(apiError(failure)); }
    finally { if (version === voucherVersion.current) setQuoting(false); }
  };
  const createBooking = async () => {
    if (requestInFlight.current || !profile || !draft || quoting) return;
    requestInFlight.current = true; setBusy(true); setError('');
    try {
      const booking = await bookingApi.create({ courtId: draft.courtId, bookingDate: draft.bookingDate,
        timeSlotIds: draft.slots.map((slot) => slot.timeSlotId), bookingType: 'PRIVATE', note,
        ...(quote ? { voucherCode: quote.code } : {}) });
      sessionStorage.removeItem('bookingDraft');
      navigate('/payment?bookingId=' + booking.id, { replace: true });
    } catch (failure) { setError(apiError(failure)); }
    finally { requestInFlight.current = false; setBusy(false); }
  };
  if (!draft?.slots?.length) return <BookingPanel title="Xác nhận đặt sân"><p>Chưa có lựa chọn hoặc booking đã được tạo.</p><Link to="/my-bookings">Xem lịch đặt</Link><br /><Link to="/venues">Chọn sân</Link></BookingPanel>;
  return <BookingPanel title="Xác nhận đặt sân">
    <BookingError message={error} />
    <div className="grid lg:grid-cols-2 gap-6"><BookingCard>
      <h2 className="font-bold">Thông tin người đặt</h2>
      <p>{profile?.fullName || profile?.username || 'Đang tải tài khoản...'}</p><p>{profile?.phone || 'Chưa cập nhật số điện thoại'}</p>
      <label htmlFor="booking-note" className="block text-sm">Ghi chú</label>
      <textarea id="booking-note" value={note} maxLength={500} disabled={busy} onChange={(event) => setNote(event.target.value)}
        className="w-full rounded-xl border border-border bg-background p-3" />
      <Link to={'/court-booking/' + draft.courtId} className="text-primary">Chọn lại lịch</Link>
    </BookingCard><BookingCard>
      <h2 className="font-bold">{draft.courtName}</h2><p>{draft.venueName} · {draft.bookingDate}</p>
      {draft.slots.map((slot) => <div key={slot.timeSlotId} className="flex justify-between text-sm">
        <span>{slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}</span><span>{money(slot.price)}</span></div>)}
      <label htmlFor="voucher" className="block font-bold text-sm">Mã ưu đãi (không bắt buộc)</label>
      <div className="flex gap-2"><Input id="voucher" value={voucher} disabled={busy} placeholder="Nhập mã voucher"
        onChange={(event) => { voucherVersion.current += 1; setQuoting(false); setVoucher(event.target.value); setQuote(null); }} />
        <Button variant="outline" disabled={busy || quoting || !voucher.trim()} onClick={applyVoucher}>{quoting ? 'Đang kiểm tra...' : 'Áp dụng'}</Button></div>
      {quote && <p role="status" className="text-primary">Đã áp dụng {quote.code}</p>}
      <p>Tạm tính: {money(subtotal)}</p><p>Giảm giá: {money(quote?.discountAmount)}</p>
      <p className="font-bold text-lg">Tổng dự kiến: {money(quote?.totalAmount ?? subtotal)}</p>
      <p className="text-xs text-muted-foreground">Giá và voucher được server kiểm tra lại khi tạo booking. Nhập mã chưa áp dụng sẽ không được giảm.</p>
      <Button disabled={busy || quoting || !profile} className="w-full" onClick={createBooking}>{busy ? 'Đang tạo booking...' : 'Tạo booking và thanh toán'}</Button>
    </BookingCard></div>
  </BookingPanel>;
}
