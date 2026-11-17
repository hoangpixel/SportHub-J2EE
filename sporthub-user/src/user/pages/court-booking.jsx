import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { BookingPanel, BookingCard, BookingError } from '@/user/components/booking-ui';
import { bookingApi, money, apiError, bookingDateToday } from '@/services/bookingService';

export default function UserCourtBookingPage() {
  const { courtId } = useParams();
  const navigate = useNavigate();
  const [court, setCourt] = useState(null);
  const [date, setDate] = useState(bookingDateToday);
  const [slots, setSlots] = useState([]);
  const [selected, setSelected] = useState([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  useEffect(() => {
    let active = true;
    setCourt(null);
    setSlots([]);
    setSelected([]);
    setLoading(true);
    setError('');
    Promise.all([bookingApi.court(courtId), bookingApi.availability(courtId, date)])
      .then(([detail, available]) => { if (active) { setCourt(detail); setSlots(available); } })
      .catch((failure) => { if (active) setError(apiError(failure)); })
      .finally(() => { if (active) setLoading(false); });
    return () => { active = false; };
  }, [courtId, date]);
  const chosen = slots.filter((slot) => selected.includes(slot.timeSlotId) && slot.available);
  const total = chosen.reduce((sum, slot) => sum + Number(slot.price), 0);
  const continueBooking = () => {
    if (!chosen.length || loading || !court) return;
    sessionStorage.setItem('bookingDraft', JSON.stringify({ courtId: court.id, courtName: court.name,
      venueName: court.venueName, bookingDate: date, slots: chosen }));
    navigate('/booking-confirm');
  };
  return <BookingPanel title={court?.name || 'Đặt sân'}>
    <Link to="/venues" className="text-primary text-sm">← Tìm sân</Link>
    <Link to={'/review-court?courtId=' + courtId} className="text-primary text-sm block">Xem đánh giá sân</Link>
    <BookingError message={error} />
    <div className="grid gap-6 lg:grid-cols-2">
      <BookingCard>
        {court?.imageUrl && <img src={court.imageUrl} alt={court.name} className="w-full aspect-video object-cover rounded-xl" />}
        <h2 className="text-lg font-bold">{court?.venueName}</h2><p>{court?.description}</p>
        <p className="text-sm text-muted-foreground">Dữ liệu lịch trống và giá được lấy từ API. Hệ thống kiểm tra lại khi tạo booking.</p>
      </BookingCard>
      <BookingCard>
        <label htmlFor="booking-date" className="text-sm font-bold">Ngày chơi</label>
        <Input id="booking-date" type="date" min={bookingDateToday()} value={date}
          onChange={(event) => { if (event.target.value) { setSlots([]); setSelected([]); setDate(event.target.value); } }} />
        {loading ? <p role="status">Đang tải lịch trống...</p> : <div className="grid grid-cols-2 sm:grid-cols-3 gap-2">
          {slots.map((slot) => <button key={slot.timeSlotId} disabled={!slot.available}
            aria-pressed={selected.includes(slot.timeSlotId)}
            onClick={() => setSelected((previous) => previous.includes(slot.timeSlotId)
              ? previous.filter((value) => value !== slot.timeSlotId) : [...previous, slot.timeSlotId])}
            className={'rounded-xl border p-3 text-sm disabled:opacity-40 disabled:cursor-not-allowed ' +
              (selected.includes(slot.timeSlotId) ? 'bg-primary text-primary-foreground border-primary' : 'bg-card border-border')}>
            <span className="block font-bold">{slot.startTime.slice(0, 5)} – {slot.endTime.slice(0, 5)}</span>
            <span className="block">{money(slot.price)}</span><span>{slot.available ? 'Còn trống' : 'Không khả dụng'}</span>
          </button>)}
        </div>}
        {!loading && !error && !slots.length && <p>Không có lịch cho ngày này.</p>}
        <div className="border-t border-border pt-4 flex justify-between font-bold"><span>{chosen.length} khung giờ</span><span>{money(total)}</span></div>
        <Button disabled={loading || !chosen.length} onClick={continueBooking} className="w-full">Tiếp tục</Button>
      </BookingCard>
    </div>
  </BookingPanel>;
}
