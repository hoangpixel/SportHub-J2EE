import SweetNotice from '@/components/shared/sweet-notice';
import CrudFormDialog from '@/components/shared/crud-form-dialog';
import { useRef, useState } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Card, CardContent } from '@/components/ui/card';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import { reserveCourt } from '@/services/courtService';

export default function UserBookingConfirmPage() {
  const { state } = useLocation();
  const navigate = useNavigate();
  const requestId = useRef(crypto.randomUUID());
  const [note, setNote] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState('');
  const [receipt, setReceipt] = useState(null);

  if (!state?.courtId || !state?.date || !state?.selectedSlots?.length) {
    return <main className="mx-auto max-w-xl space-y-4 px-4 py-16 text-center">
      <h1 className="text-2xl font-bold">Chưa có khung giờ được chọn</h1>
      <p>Chọn sân và thời gian trước khi xác nhận.</p>
      <Button onClick={() => navigate('/venues')}>Tìm sân</Button>
    </main>;
  }

  const submit = async (event) => {
    event.preventDefault();
    setSubmitting(true);
    setError('');
    try {
      const { data } = await reserveCourt(state.courtId, {
        date: state.date,
        timeSlotIds: state.selectedSlots.map((slot) => slot.timeSlotId),
        note: note.trim() || null,
        requestId: requestId.current,
        expectedTotal: state.total,
      });
      setReceipt(data);
    } catch (failure) {
      setError(failure.response?.data?.message || 'Không thể xác nhận đặt sân. Vui lòng thử lại.');
    } finally {
      setSubmitting(false);
    }
  };

  return <main className="mx-auto max-w-3xl space-y-6 px-4 py-10">
    <Link to={`/court-booking/${state.courtId}`} className="text-sm underline">Quay lại chọn giờ</Link>
    <header><p className="text-xs font-semibold uppercase tracking-wider text-muted-foreground">Xác nhận đặt sân</p><h1 className="mt-2 text-3xl font-bold">{receipt ? 'Đã ghi nhận yêu cầu' : 'Kiểm tra thông tin đặt sân'}</h1></header>
    <Card><CardContent className="space-y-5 p-6">
      <div className="flex items-center gap-4"><img src={state.court.imageUrl || '/placeholder.svg'} alt="" className="size-16 rounded-lg object-cover" /><div><h2 className="font-semibold">{state.court.name}</h2><p className="text-sm text-muted-foreground">{state.venue.name} · {state.venue.address}</p></div></div>
      <p>Ngày: <strong>{state.date}</strong></p>
      <ul className="divide-y">{state.selectedSlots.map((slot) => <li key={slot.timeSlotId} className="flex justify-between py-2 text-sm"><span>{slot.startTime.slice(0, 5)}–{slot.endTime.slice(0, 5)}</span><span>{Number(slot.price).toLocaleString('vi-VN')} đ</span></li>)}</ul>
      <p className="text-right text-lg font-bold">Tổng: {Number(state.total).toLocaleString('vi-VN')} đ</p>
      {!receipt ? <CrudFormDialog title="Xác nhận đặt sân" busy={submitting} error={error} className="space-y-4" onSubmit={submit}><div className="space-y-2"><Label htmlFor="booking-note">Ghi chú (không bắt buộc)</Label><Input id="booking-note" maxLength={500} value={note} onChange={(event) => setNote(event.target.value)} /></div>{error && <SweetNotice>{error}</SweetNotice>}<Button type="submit" disabled={submitting}>{submitting ? 'Đang xác nhận…' : 'Xác nhận đặt sân'}</Button></CrudFormDialog> : <div role="status" className="space-y-3 rounded-lg bg-muted p-4"><p>Mã đặt sân: <strong>{receipt.bookingCode}</strong></p><p>Trạng thái: {receipt.status} · Tổng tiền {Number(receipt.totalAmount).toLocaleString('vi-VN')} đ</p><Button onClick={() => navigate('/my-bookings')}>Xem lịch đặt</Button></div>}
    </CardContent></Card>
  </main>;
}
