import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { CalendarDays, Repeat2 } from 'lucide-react';
import { Button, buttonVariants } from '@/components/ui/button';
import { bookingDateToday } from '@/services/bookingService';
import { courtError, getCourtById } from '@/services/courtService';
import { inactiveSportError, inactiveSportMessage, requireActiveSport } from '@/services/sport-selection';
import { getVenue } from '@/services/venueService';
import {
  CourtBookingBreadcrumbs,
  CourtScheduleBoard,
} from '@/user/components/court-schedule-board';

import { RecurringBookingForm } from '@/user/components/recurring-booking-form';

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
      await requireActiveSport(court.sportId, controller.signal);
      const { data: venue } = await getVenue(court.venueId, controller.signal);
      if (!controller.signal.aborted) setResult({ courtId, court, venue });
    };
    load().catch((failure) => {
      if (!controller.signal.aborted)
        setResult({ courtId, error: inactiveSportError(failure) ? inactiveSportMessage : courtError(failure) });
    });
    return () => controller.abort();
  }, [courtId, revision]);

  if (result?.courtId !== courtId)
    return (
      <p role="status" className="mx-auto max-w-6xl px-4 py-8">
        Đang tải thông tin sân...
      </p>
    );
  if (result.error)
    return (
      <div className="mx-auto max-w-6xl space-y-3 px-4 py-8">
        <p role="alert">{result.error}</p>
        <Button variant="outline" onClick={() => setRevision((value) => value + 1)}>
          Thử lại
        </Button>
      </div>
    );

  const date = params.get('date');
  const initialDate =
    /^\d{4}-\d{2}-\d{2}$/.test(date || '') && date >= bookingDateToday() ? date : undefined;
  const recurring = result.court.recurringEnabled && params.get('mode') === 'recurring';
  const modeLink = (mode) => {
    const query = new URLSearchParams(params);
    if (mode === 'recurring') query.set('mode', mode);
    else query.delete('mode');
    return { search: query.toString() };
  };
  return (
    <div className="court-booking-layout">
      {result.court.recurringEnabled && (
        <nav aria-label="Hình thức đặt sân" className="flex flex-wrap gap-2">
          <Link
            className={buttonVariants({ variant: recurring ? 'outline' : 'default' })}
            to={modeLink('single')}
            aria-current={!recurring ? 'page' : undefined}
          >
            <CalendarDays size={16} aria-hidden="true" /> Đặt sân lẻ
          </Link>
          <Link
            className={buttonVariants({ variant: recurring ? 'default' : 'outline' })}
            to={modeLink('recurring')}
            aria-current={recurring ? 'page' : undefined}
          >
            <Repeat2 size={16} aria-hidden="true" /> Đặt sân cố định
          </Link>
        </nav>
      )}
      {recurring ? (
        <>
          <CourtBookingBreadcrumbs court={result.court} venue={result.venue} />
          <RecurringBookingForm
            key={courtId}
            court={result.court}
            venue={result.venue}
            initialDate={initialDate}
          />
        </>
      ) : (
        <CourtScheduleBoard
          key={courtId}
          court={result.court}
          venue={result.venue}
          initialDate={initialDate}
          onContinue={(court, date, slots) => {
            sessionStorage.setItem(
              'bookingDraft',
              JSON.stringify({
                courtId: court.id,
                bookingDate: date,
                slots,
                courtName: court.name,
                venueName: result.venue.name,
              }),
            );
            navigate('/booking-confirm');
          }}
        />
      )}
    </div>
  );
}
