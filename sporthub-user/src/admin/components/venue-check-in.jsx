import NativeSearchableSelect from '@/components/shared/native-searchable-select';
import { useCallback, useEffect, useState } from 'react';
import { Clock3, MapPin, QrCode, ScanLine, Search } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { bookingAttendance } from '@/services/bookingAttendance';
import { apiError, bookingDateToday } from '@/services/bookingService';
import CheckInCamera from './check-in-camera';
import './venue-check-in.css';

const statusLabels = {
  UPCOMING: 'Chưa đến giờ',
  READY: 'Chờ check-in',
  LATE: 'Chưa đến · Trễ giờ',
  IN_USE: 'Đang sử dụng',
  CHECKED_OUT: 'Đã check-out',
  NOT_CHECKED_IN: 'Đã hết giờ',
  NO_SHOW: 'Khách vắng mặt',
  CLOSED: 'Đã đóng',
};
const actionLabels = {
  CHECK_IN: 'Xác nhận check-in',
  CHECK_OUT: 'Check-out',
  NO_SHOW: 'Xác nhận vắng mặt',
};
const timeLabel = (value) => value?.slice(11, 16);

function AttendanceRow({ session, pending, onUpdate }) {
  return (
    <li className="venue-check-in-row">
      <span className="venue-check-in-time">
        <Clock3 size={15} aria-hidden="true" />
        {timeLabel(session.startsAt)}–{timeLabel(session.endsAt)}
      </span>
      <div className="venue-check-in-guest">
        <p className="font-bold">{session.customerName}</p>
        <p className="text-xs text-muted-foreground">{session.bookingCode}</p>
      </div>
      <div className="venue-check-in-court">
        <p className="flex items-center gap-1.5 text-sm font-semibold">
          <MapPin size={16} className="shrink-0 text-primary" aria-hidden="true" />
          <span>{session.courtName}</span>
        </p>
        {session.checkedInAt && (
          <p className="text-xs text-muted-foreground">
            Đến {timeLabel(session.checkedInAt)}
            {session.checkedOutAt && ` · Rời sân ${timeLabel(session.checkedOutAt)}`}
          </p>
        )}
      </div>
      <div className="venue-check-in-actions">
        <span className="venue-check-in-status" data-status={session.status}>
          {statusLabels[session.status]}
        </span>
        {session.action && (
          <Button
            size="sm"
            variant={session.action === 'CHECK_IN' ? 'default' : 'outline'}
            disabled={pending}
            onClick={() => onUpdate(session)}
          >
            {actionLabels[session.action]}
          </Button>
        )}
      </div>
    </li>
  );
}

export default function VenueCheckIn({ venueId, onAccessRevoked }) {
  const [day, setDay] = useState(bookingDateToday);
  const [keyword, setKeyword] = useState('');
  const [court, setCourt] = useState('');
  const [sessions, setSessions] = useState(null);
  const [camera, setCamera] = useState(false);
  const [scanCode, setScanCode] = useState('');
  const [matches, setMatches] = useState(null);
  const [listError, setListError] = useState('');
  const [scanError, setScanError] = useState('');
  const [actionError, setActionError] = useState('');
  const [feedback, setFeedback] = useState('');
  const [revision, setRevision] = useState(0);
  const [pending, setPending] = useState(false);

  const refresh = () => setRevision((value) => value + 1);
  const handleScan = useCallback((value) => {
    setCamera(false);
    setScanError('');
    setScanCode(value.trim());
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    bookingAttendance
      .list(venueId, day, controller.signal)
      .then((data) => {
        if (controller.signal.aborted) return;
        setSessions(data);
        setListError('');
      })
      .catch((failure) => {
        if (controller.signal.aborted) return;
        if (failure.response?.status === 403) onAccessRevoked();
        else setListError(apiError(failure));
      });
    return () => controller.abort();
  }, [venueId, day, revision, onAccessRevoked]);

  useEffect(() => {
    const timer = setInterval(() => setRevision((value) => value + 1), 30000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => {
    if (!scanCode) return;
    const controller = new AbortController();
    bookingAttendance
      .scan(venueId, scanCode, controller.signal)
      .then((data) => {
        if (!controller.signal.aborted) setMatches(data);
      })
      .catch((failure) => {
        if (controller.signal.aborted) return;
        if (failure.response?.status === 403) onAccessRevoked();
        else setScanError(apiError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setScanCode('');
      });
    return () => controller.abort();
  }, [venueId, scanCode, onAccessRevoked]);

  async function update(session) {
    setPending(true);
    setFeedback('');
    setActionError('');
    try {
      const updated = await bookingAttendance.update(venueId, session);
      const replace = (items) =>
        items?.map((item) => (item.id === updated.id ? updated : item)) ?? null;
      setMatches(replace);
      setSessions(replace);
      setFeedback(`${updated.courtName} · ${statusLabels[updated.status]}`);
    } catch (failure) {
      if (failure.response?.status === 403) onAccessRevoked();
      else setActionError(apiError(failure));
      setMatches(null);
    } finally {
      setPending(false);
      refresh();
    }
  }

  function startCamera() {
    setScanError('');
    setActionError('');
    setFeedback('');
    setMatches(null);
    setCamera(true);
  }

  const courts = new Map(sessions?.map((item) => [item.courtId, item.courtName]));
  const query = keyword.trim().toLocaleLowerCase('vi');
  const visible = sessions?.filter(
    (item) =>
      (!court || String(item.courtId) === court) &&
      (!query ||
        `${item.customerName} ${item.bookingCode}`.toLocaleLowerCase('vi').includes(query)),
  );
  const rows = (items) =>
    items.map((session) => (
      <AttendanceRow key={session.id} session={session} pending={pending} onUpdate={update} />
    ));

  return (
    <section className="venue-detail-panel venue-check-in" aria-labelledby="venue-check-in-title">
      <header className="venue-check-in-heading">
        <span className="venue-check-in-mark">
          <QrCode size={23} aria-hidden="true" />
        </span>
        <h2 id="venue-check-in-title">Check-in đặt sân</h2>
        <Button
          size="lg"
          className="venue-check-in-scan"
          onClick={startCamera}
          disabled={camera || Boolean(scanCode) || pending}
        >
          <ScanLine size={18} aria-hidden="true" />
          Quét QR
        </Button>
      </header>
      <div className="venue-check-in-body">
        {camera && (
          <div className="venue-check-in-camera">
            <CheckInCamera onCode={handleScan} onClose={() => setCamera(false)} />
          </div>
        )}
        {scanCode && (
          <p role="status" className="text-sm text-muted-foreground">
            Đang tra cứu booking…
          </p>
        )}
        {scanError && (
          <p role="alert" className="text-sm text-destructive">
            {scanError}
          </p>
        )}
        {actionError && (
          <p role="alert" className="text-sm text-destructive">
            {actionError}
          </p>
        )}
        {feedback && (
          <p role="status" className="rounded-lg bg-muted px-3 py-2 text-sm font-semibold">
            {feedback}
          </p>
        )}
        {matches && (
          <div className="venue-check-in-matches space-y-3">
            <div className="flex items-center justify-between gap-2">
              <h3 className="font-semibold">Booking từ mã QR</h3>
              <Button size="sm" variant="ghost" onClick={() => setMatches(null)}>
                Đóng
              </Button>
            </div>
            <ul className="space-y-2">{rows(matches)}</ul>
          </div>
        )}
        <div className="venue-check-in-filters">
          <label className="venue-check-in-search">
            Tìm booking
            <div className="relative">
              <Search
                size={17}
                aria-hidden="true"
                className="pointer-events-none absolute top-1/2 left-3 -translate-y-1/2 text-muted-foreground"
              />
              <Input
                type="search"
                value={keyword}
                onChange={(event) => setKeyword(event.target.value)}
                placeholder="Tên khách hoặc mã booking"
              />
            </div>
          </label>
          <label>
            Ngày đặt
            <Input
              type="date"
              value={day}
              onChange={(event) => {
                if (event.target.value && event.target.value !== day) {
                  setSessions(null);
                  setCourt('');
                  setDay(event.target.value);
                }
              }}
            />
          </label>
          <label>
            Sân
            <NativeSearchableSelect value={court} onChange={(event) => setCourt(event.target.value)}>
              <option value="">Tất cả sân</option>
              {Array.from(courts, ([id, name]) => (
                <option key={id} value={id}>
                  {name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
        </div>
        {listError ? (
          <div className="flex flex-wrap items-center gap-3">
            <p role="alert" className="text-sm text-destructive">
              {listError}
            </p>
            <Button size="sm" variant="outline" onClick={refresh}>
              Thử lại
            </Button>
          </div>
        ) : !sessions ? (
          <p role="status" className="text-sm text-muted-foreground">
            Đang tải booking…
          </p>
        ) : !visible.length ? (
          <p className="rounded-xl border border-dashed p-5 text-center text-sm text-muted-foreground">
            Không có booking phù hợp.
          </p>
        ) : (
          <ul className="space-y-2" aria-label="Lịch check-in">
            {rows(visible)}
          </ul>
        )}
      </div>
    </section>
  );
}
