import { useEffect, useState } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { Button } from '@/components/ui/button';
import { bookingDateToday } from '@/services/bookingService';
import { courtError, getCourtById } from '@/services/courtService';
import { getVenue } from '@/services/venueService';
import { CourtScheduleBoard } from '@/user/components/court-schedule-board';

export default function UserCourtBookingPage() {
  const { courtId } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const [result, setResult] = useState(null);
  const [revision, setRevision] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    const load = async () => {
      const { data: court } = await getCourtById(courtId, controller.signal);
      const { data: venue } = await getVenue(court.venueId, controller.signal);
      if (!controller.signal.aborted) setResult({ courtId, court, venue });
    };
    load().catch(failure => {
      if (!controller.signal.aborted) setResult({ courtId, error: courtError(failure) });
    });
    return () => controller.abort();
  }, [courtId, revision]);

  if (result?.courtId !== courtId) return <p role="status" className="mx-auto max-w-6xl px-4 py-8">Đang tải thông tin sân...</p>;
  if (result.error) return <div className="mx-auto max-w-6xl space-y-3 px-4 py-8">
    <p role="alert">{result.error}</p>
    <Button variant="outline" onClick={() => setRevision(value => value + 1)}>Thử lại</Button>
  </div>;

  const date = params.get('date');
  const initialDate = /^\d{4}-\d{2}-\d{2}$/.test(date || '') && date >= bookingDateToday() ? date : undefined;
  return <CourtScheduleBoard key={courtId} court={result.court} venue={result.venue} initialDate={initialDate}
    onContinue={(court, date, slots) => {
      sessionStorage.setItem('bookingDraft', JSON.stringify({
        courtId: court.id, bookingDate: date, slots, courtName: court.name, venueName: result.venue.name,
      }));
      navigate('/booking-confirm');
    }} />;
}
