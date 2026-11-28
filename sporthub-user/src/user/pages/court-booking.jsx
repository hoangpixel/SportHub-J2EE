import SweetNotice from '@/components/shared/sweet-notice';
import { useNavigate, useParams } from 'react-router-dom';
import { useEffect, useState } from 'react';
import { Button } from '@/components/ui/button';
import { courtError, getCourtAvailability, getCourtById } from '@/services/courtService';
import { getVenue } from '@/services/venueService';
import { CourtScheduleBoard } from '@/user/components/court-schedule-board';

function today() {
  const date = new Date();
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`;
}

export default function UserCourtBookingPage() {
  const { courtId } = useParams();
  const navigate = useNavigate();
  const [court, setCourt] = useState(null);
  const [venue, setVenue] = useState(null);
  const [date, setDate] = useState(today);
  const [slots, setSlots] = useState([]);
  const [loading, setLoading] = useState(true);
  const [slotLoading, setSlotLoading] = useState(false);
  const [error, setError] = useState('');
  const [slotError, setSlotError] = useState('');
  const [revision, setRevision] = useState(0);
  const [selectedIds, setSelectedIds] = useState([]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    setCourt(null);
    setVenue(null);
    getCourtById(courtId, controller.signal)
      .then(async ({ data }) => {
        const venueResult = await getVenue(data.venueId, controller.signal);
        if (!controller.signal.aborted) { setCourt(data); setVenue(venueResult.data); }
      })
      .catch((failure) => { if (!controller.signal.aborted) setError(courtError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [courtId, revision]);

  useEffect(() => {
    const controller = new AbortController();
    setSlots([]);
    setSlotError('');
    setSlotLoading(Boolean(date));
    if (date) getCourtAvailability(courtId, date, controller.signal)
      .then(({ data }) => { if (!controller.signal.aborted) setSlots(data); })
      .catch((failure) => { if (!controller.signal.aborted) setSlotError(courtError(failure)); })
      .finally(() => { if (!controller.signal.aborted) setSlotLoading(false); });
    return () => controller.abort();
  }, [courtId, date, revision]);

  useEffect(() => setSelectedIds([]), [courtId, date]);

  const selectedSlots = slots.filter((slot) => selectedIds.includes(slot.timeSlotId));
  const total = selectedSlots.reduce((sum, slot) => sum + Number(slot.price || 0), 0);
  const continueBooking = () => navigate('/booking-confirm', { state: {
    courtId: Number(courtId), date, total, selectedSlots,
    court: { id: court.id, name: court.name, imageUrl: court.imageUrl },
    venue: { id: venue.id, name: venue.name, address: venue.address },
  } });

  if (loading) return <p role="status" className="mx-auto max-w-6xl px-4 py-8">Đang tải thông tin sân...</p>;
  if (error) return <SweetNotice><SweetNotice>{error}</SweetNotice><Button onClick={() => setRevision(value => value + 1)}>Thử lại</Button></SweetNotice>;
  return court && venue ? <CourtScheduleBoard court={court} venue={venue} date={date} today={today()} onDateChange={setDate}
    slots={slots} loading={slotLoading} error={slotError} onRefresh={() => setRevision(value => value + 1)}
    selectedIds={selectedIds} onToggle={id => setSelectedIds(ids => ids.includes(id) ? ids.filter(value => value !== id) : [...ids, id])}
    onClear={() => setSelectedIds([])} total={total} onContinue={continueBooking} /> : null;
}
