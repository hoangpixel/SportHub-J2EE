import { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError } from '@/services/bookingService';
import { reviewApi, reviewedBookingIds, reviewError } from '@/services/reviewService';

const serverTime = (value) => value ? value.replace('T', ' ').slice(0, 19) + ' (Asia/Ho_Chi_Minh)' : '—';

export default function UserMyBookingsPage() {
  const [page, setPage] = useState(0);
  const [revision, setRevision] = useState(0);
  const [result, setResult] = useState(null);
  const [error, setError] = useState('');
  const [cancelError, setCancelError] = useState('');
  const [loading, setLoading] = useState(true);
  const [quote, setQuote] = useState(null);
  const [busy, setBusy] = useState(false);
  const requestInFlight = useRef(false);
  const [reviewState, setReviewState] = useState({ loading: true });
  const [reviewRevision, setReviewRevision] = useState(0);
  useEffect(() => {
    let active = true;
    setReviewState({ loading: true });
    Promise.all([reviewApi.profile(), reviewedBookingIds()])
      .then(([profile, ids]) => { if (active) setReviewState({ profile, ids }); })
      .catch((failure) => { if (active) setReviewState({ error: reviewError(failure) }); });
    return () => { active = false; };
  }, [revision, reviewRevision]);
  useEffect(() => {
    let active = true;
    setLoading(true); setError(''); setQuote(null);
    bookingApi.mine(page).then((data) => { if (active) setResult(data); })
      .catch((failure) => { if (active) setError(apiError(failure)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [page, revision]);
  const previewCancel = async (id) => {
    if (requestInFlight.current) return;
    requestInFlight.current = true; setBusy(true); setQuote(null); setError(''); setCancelError('');
    try { setQuote(await bookingApi.cancellationQuote(id)); }
    catch (failure) { setError(apiError(failure)); }
    finally { requestInFlight.current = false; setBusy(false); }
  };
  const cancel = async () => {
    if (requestInFlight.current || !quote?.cancellationEnabled) return;
    requestInFlight.current = true; setBusy(true); setCancelError('');
    try {
      const latest = await bookingApi.cancellationQuote(quote.bookingId);
      setQuote(latest);
      if (String(latest.refundAmount) !== String(quote.refundAmount) || !latest.cancellationEnabled) {
        setCancelError('Mức hoàn đã thay đổi. Vui lòng đọc báo giá mới và xác nhận lại.');
        return;
      }
      await bookingApi.cancel(quote.bookingId, latest.refundAmount);
      setQuote(null); setRevision((value) => value + 1);
    }
    catch (failure) {
      setQuote(null);
      if (failure.response?.status === 409) {
        setCancelError('Điều kiện hoặc mức hoàn đã thay đổi. Hãy tải lại và xem báo giá mới trước khi xác nhận.');
      } else {
        setCancelError(apiError(failure) + ' Chưa xác định kết quả hủy; hãy tải lại trạng thái trước khi thử tiếp.');
      }
      // No automatic mutation retry. Reload is GET-only and a new quote requires explicit confirmation.
      setRevision((value) => value + 1);
    }
    finally { requestInFlight.current = false; setBusy(false); }
  };
  return <BookingPanel title="Lịch đặt của tôi">
    <Link to="/venues" className="text-primary">Tìm sân và đặt lịch</Link>
    <Link to="/payment-history" className="text-primary">Lịch sử thanh toán / hoàn tiền</Link>
    <BookingError message={error} />
    <BookingError message={cancelError} />
    {reviewState.loading && <p role="status">Đang kiểm tra trạng thái đánh giá...</p>}
    {reviewState.error && <div><BookingError message={reviewState.error} /><Button variant="outline" onClick={() => setReviewRevision((value) => value + 1)}>Tải lại trạng thái đánh giá</Button></div>}
    {loading ? <p role="status">Đang tải booking...</p> : result?.content.map((booking) => <BookingCard key={booking.id}>
      <h2 className="font-bold break-all">{booking.bookingCode}</h2>
      <p>{booking.bookingDate} · <strong>{booking.status}</strong></p>
      {booking.details.map((detail) => <p key={detail.timeSlotId}>{detail.courtName} · {detail.startTime.slice(0, 5)} – {detail.endTime.slice(0, 5)}</p>)}
      <p>Tổng tiền: {money(booking.totalAmount)} · Voucher: {booking.voucherCode || 'Không sử dụng'}</p>
      {booking.cancellationReason && <p>Lý do hủy: {booking.cancellationReason}</p>}
      <div className="flex flex-wrap gap-3">
        <Button asChild variant="outline"><Link to={'/payment?bookingId=' + booking.id}>Chi tiết / thanh toán</Link></Button>
        {['PENDING', 'CONFIRMED'].includes(booking.status) && <Button variant="outline" disabled={busy} onClick={() => previewCancel(booking.id)}>Xem mức hoàn và hủy</Button>}
        {booking.status === 'COMPLETED' && reviewState.ids && String(booking.userId) === String(reviewState.profile.id) && (
          reviewState.ids.has(String(booking.id)) ? <span className="text-sm text-muted-foreground">Đã đánh giá</span> :
            [...new Map(booking.details.map((detail) => [detail.courtId, detail])).values()].map((detail) => <Button key={detail.courtId} asChild><Link to={'/review-court/write?bookingId=' + booking.id + '&courtId=' + detail.courtId}>Đánh giá {detail.courtName}</Link></Button>)
        )}
      </div>
    </BookingCard>)}
    {!loading && result?.content.length === 0 && <p>Chưa có booking.</p>}
    {quote && <BookingCard>
      <h2 className="font-bold">Hủy toàn bộ booking #{quote.bookingId}</h2>
      <p>Đã trả: {money(quote.paidAmount)} · Tỷ lệ hoàn: {quote.refundPercentage}%</p>
      <p>Hoàn dự kiến: {money(quote.refundAmount)} · Giữ lại: {money(quote.retainedAmount)}</p>
      <p className="text-sm">Báo giá lúc {serverTime(quote.evaluatedAt)} · Bắt đầu slot đầu: {serverTime(quote.startsAt)}</p>
      {quote.paidAt && <p className="text-sm">Thanh toán thành công: {serverTime(quote.paidAt)}. Miễn phí hủy đến hết {serverTime(quote.freeCancellationUntil)}, chỉ khi còn trước giờ chơi.</p>}
      <p className="text-sm">Chính sách {quote.policyVersion}: miễn phí 20/15/5 phút theo thời điểm thanh toán; sau đó áp mức hoàn và đệm A. Tỷ lệ và số tiền ở trên do server tính. Nếu mức hoàn thay đổi, bạn phải xác nhận lại. Hoàn tiền hiện là mô phỏng.</p>
      <div className="flex gap-3"><Button disabled={busy || !quote.cancellationEnabled} onClick={cancel}>Xác nhận hủy booking</Button>
        <Button variant="outline" disabled={busy} onClick={() => setQuote(null)}>Giữ booking</Button></div>
    </BookingCard>}
    <div className="flex gap-3"><Button variant="outline" disabled={loading || busy || page === 0} onClick={() => setPage((value) => value - 1)}>Trang trước</Button>
      <span>Trang {page + 1}</span><Button variant="outline" disabled={loading || busy || !result || result.last} onClick={() => setPage((value) => value + 1)}>Trang sau</Button>
      <Button variant="outline" disabled={loading || busy} onClick={() => setRevision((value) => value + 1)}>Tải lại</Button></div>
  </BookingPanel>;
}
