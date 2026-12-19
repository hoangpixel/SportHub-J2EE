import NativeSearchableSelect from '@/components/shared/native-searchable-select';
﻿import { useEffect, useMemo, useRef, useState, useSyncExternalStore } from 'react';
import { Link } from 'react-router-dom';
import {
  ArrowRight,
  CalendarDays,
  Check,
  ChevronDown,
  ChevronRight,
  Clock,
  MapPin,
  Phone,
  RefreshCw,
  SlidersHorizontal,
} from 'lucide-react';
import { Button } from '@/components/ui/button';
import { bookingApi, money } from '@/services/bookingService';
import { paymentSessionToken, subscribePaymentSession } from '@/services/payment-session';
import {
  courtError,
  getCourts,
  getCourtAvailability,
  getCourtSchedule,
} from '@/services/courtService';
import {
  buildBookingColumns,
  buildScheduleCells,
  scheduleCellState,
  timelineFocusIndex,
  timeMinutes,
} from '@/admin/components/schedule/schedule-grid-utils.mjs';
import {
  durationStarts,
  isCourtPeak,
  playableSelection,
  scheduleDays,
  scheduleHour,
  selectionRanges,
  toggleBookingSlot,
} from './court-schedule-view.mjs';
import './court-schedule-board.css';

const timeZone = 'Asia/Ho_Chi_Minh';
const dateFormatter = new Intl.DateTimeFormat('en-CA', {
  timeZone,
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
});
const timeFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone,
  hour: '2-digit',
  minute: '2-digit',
  hourCycle: 'h23',
});
const widths = [
  [80, 'Gọn'],
  [100, 'Chuẩn'],
  [130, 'Rộng'],
];
const durations = [60, 90, 120];

function displayHours(schedule, date) {
  const weekday = new Date(date + 'T00:00:00Z').getUTCDay() || 7;
  const entry = schedule?.find((item) => item.dayOfWeek === weekday);
  return entry?.isActive && entry.openTime && entry.closeTime
    ? entry.openTime.slice(0, 5) + ' – ' + entry.closeTime.slice(0, 5)
    : 'Chưa có lịch';
}

export function CourtBookingBreadcrumbs({ court, venue }) {
  return (
    <nav
      className="court-booking-breadcrumbs flex flex-wrap items-center gap-2 text-xs text-muted-foreground"
      aria-label="Đường dẫn"
    >
      <Link to="/venues">Sân thể thao</Link>
      <ChevronRight size={12} aria-hidden="true" />
      <Link to={'/venues/' + venue.id}>{venue.name}</Link>
      <ChevronRight size={12} aria-hidden="true" />
      <span className="font-semibold text-foreground">{court.name}</span>
    </nav>
  );
}

export function CourtScheduleBoard({ court, venue, initialDate, onContinue }) {
  const [now, setNow] = useState(Date.now);
  const today = dateFormatter.format(now);
  const [date, setDate] = useState(() => initialDate || today);
  const [focusedId, setFocusedId] = useState(court.id);
  const [duration, setDuration] = useState(0);
  const [density, setDensity] = useState(100);
  const [fromNow, setFromNow] = useState(false);
  const [revision, setRevision] = useState(0);
  const [catalog, setCatalog] = useState(null);
  const [result, setResult] = useState(null);
  const [selection, setSelection] = useState(null);
  const [preview, setPreview] = useState(null);
  const timeline = useRef(null);
  const drag = useRef(null);
  const token = useSyncExternalStore(subscribePaymentSession, paymentSessionToken);
  const [recent, setRecent] = useState(null);

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 30_000);
    return () => clearInterval(timer);
  }, []);

  useEffect(() => {
    if (!token) return;
    let active = true;
    bookingApi
      .mine()
      .then((page) => {
        if (active) setRecent({ token, bookings: page.content ?? [] });
      })
      .catch(() => {
        if (active) setRecent(null);
      });
    return () => {
      active = false;
    };
  }, [token, revision]);

  useEffect(() => {
    const controller = new AbortController();
    const load = async () => {
      const courts = new Map();
      let page = 0;
      let totalPages;
      do {
        const { data } = await getCourts(
          { activeSportOnly: true, venueId: venue.id, page, size: 100, sortBy: 'name', direction: 'asc' },
          controller.signal,
        );
        data.content.forEach((item) => courts.set(item.id, item));
        totalPages = data.totalPages;
        page++;
      } while (!controller.signal.aborted && page < totalPages);
      if (!courts.has(court.id)) courts.set(court.id, court);
      if (!controller.signal.aborted) setCatalog({ revision, courts: [...courts.values()] });
    };
    load().catch((failure) => {
      if (!controller.signal.aborted)
        setCatalog({ revision, courts: [], error: courtError(failure) });
    });
    return () => controller.abort();
  }, [court, venue.id, revision]);

  useEffect(() => {
    if (!catalog || catalog.error || catalog.revision !== revision) return;
    const controller = new AbortController();
    Promise.all(
      catalog.courts.map(async (item) => {
        const [availability, schedule] = await Promise.allSettled([
          getCourtAvailability(item.id, date, controller.signal),
          getCourtSchedule(item.id, controller.signal),
        ]);
        return [
          item.id,
          {
            slots:
              availability.status === 'fulfilled' && Array.isArray(availability.value.data)
                ? availability.value.data
                : [],
            error: availability.status === 'rejected' ? courtError(availability.reason) : '',
            schedule: schedule.status === 'fulfilled' ? schedule.value.data : [],
          },
        ];
      }),
    ).then((entries) => {
      if (!controller.signal.aborted)
        setResult({ date, catalog, rows: Object.fromEntries(entries) });
    });
    return () => controller.abort();
  }, [catalog, date, revision]);

  const ready =
    result?.date === date && result.catalog === catalog && catalog.revision === revision;
  const catalogError = catalog?.revision === revision ? catalog.error : '';
  const rows = ready ? result.rows : null;
  const courts = ready ? catalog.courts : [];
  const activeCourt = courts.find((item) => item.id === focusedId) || court;
  const columns = useMemo(() => buildBookingColumns(rows || {}), [rows]);
  const minute = timeMinutes(timeFormatter.format(now));
  const shown =
    date === today && fromNow ? columns.filter((column) => column.end > minute) : columns;
  const cellsFor = (item) => buildScheduleCells(shown, rows[item.id]?.slots);
  const activeCells = ready ? cellsFor(activeCourt) : [];
  const options = new Map(
    durations.map((value) => [value, durationStarts(activeCourt, activeCells, value, date, now)]),
  );
  const starts = options.get(duration);
  const durationsToShow = /football|bóng đá/i.test(activeCourt.sportName || '')
    ? [90, 60, 120]
    : durations;
  const selected = selection?.result === result && ready ? selection : null;
  const selectedCourt = courts.find((item) => item.id === selected?.courtId);
  const slots = selected?.slots || [];
  const playable = Boolean(
    selectedCourt &&
      slots.length &&
      slots.every(
        (slot) => scheduleCellState(selectedCourt, { slot }, [], date, now).kind === 'empty',
      ),
  );
  const total = playable
    ? slots.reduce((sum, slot) => sum + Math.round(Number(slot.price) * 100), 0) / 100
    : 0;
  const totalMinutes = playable
    ? slots.reduce((sum, slot) => sum + timeMinutes(slot.endTime) - timeMinutes(slot.startTime), 0)
    : 0;
  const pending =
    token &&
    recent?.token === token &&
    recent.bookings.find(
      (booking) =>
        booking.status === 'PENDING' &&
        booking.expiresAt &&
        Date.parse(booking.expiresAt + '+07:00') > now,
    );

  function scrollToNow(behavior = 'smooth') {
    timeline.current?.scrollTo({ left: timelineFocusIndex(columns, minute) * density, behavior });
  }

  useEffect(() => {
    if (!ready || !timeline.current) return;
    const left =
      date === today && !fromNow
        ? timelineFocusIndex(columns, timeMinutes(timeFormatter.format(Date.now()))) * density
        : 0;
    timeline.current.scrollTo?.({ left, behavior: 'auto' });
  }, [ready, date, today, fromNow, columns, density]);

  function clear() {
    drag.current = null;
    setPreview(null);
    setSelection(null);
  }

  function pick(item, index) {
    const cells = cellsFor(item);
    const slot = cells[index]?.slot;
    if (!slot || scheduleCellState(item, cells[index], [], date, now).kind !== 'empty') return;
    const plan = duration ? durationStarts(item, cells, duration, date, now).get(index) : null;
    if (duration && !plan) return;
    const previous = playable && selectedCourt.id === item.id ? slots : [];
    const next = duration
      ? previous[0]?.timeSlotId === slot.timeSlotId
        ? []
        : plan
      : toggleBookingSlot(previous, slot);
    setFocusedId(item.id);
    setSelection(next.length ? { result, courtId: item.id, slots: next } : null);
  }

  function pointerStart(event, item, index) {
    if (!event.isPrimary || event.button !== 0) return;
    event.currentTarget.setPointerCapture(event.pointerId);
    drag.current = {
      result,
      courtId: item.id,
      pointer: event.pointerId,
      first: index,
      last: index,
    };
  }

  function pointerMove(event, item) {
    const gesture = drag.current;
    if (!gesture || gesture.pointer !== event.pointerId || gesture.result !== result || duration)
      return;
    const button = document
      .elementFromPoint(event.clientX, event.clientY)
      ?.closest('[data-booking-cell]');
    const index =
      button?.dataset.courtId === String(item.id) ? Number(button.dataset.bookingCell) : -1;
    if (index === gesture.last) return;
    gesture.last = index;
    setPreview({
      courtId: item.id,
      slots: playableSelection(item, cellsFor(item), gesture.first, index, date, now),
    });
  }

  function pointerEnd(event, item) {
    const gesture = drag.current;
    if (!gesture || gesture.pointer !== event.pointerId) return;
    drag.current = null;
    setPreview(null);
    if (
      event.type === 'pointercancel' ||
      event.type === 'lostpointercapture' ||
      gesture.result !== result
    )
      return;
    if (gesture.first === gesture.last || duration) {
      pick(item, gesture.first);
      return;
    }
    const next = playableSelection(item, cellsFor(item), gesture.first, gesture.last, date, now);
    if (next.length) {
      setFocusedId(item.id);
      setSelection({ result, courtId: item.id, slots: next });
    }
  }

  function chooseCourt(id) {
    clear();
    setFocusedId(id);
    setDuration(0);
  }

  const displayDate = date.split('-').reverse().join('/');
  return (
    <div className="court-booking-page user-court-schedule">
      <CourtBookingBreadcrumbs court={activeCourt} venue={venue} />
      <header className="court-booking-header court-booking-hero">
        <div className="min-w-0 space-y-3">
          <span className="user-court-sport">{activeCourt.sportName || 'Sân thể thao'}</span>
          <h1 className="court-booking-venue-title text-3xl font-black tracking-tight sm:text-4xl">
            {venue.name}
          </h1>
          <p className="court-booking-venue-address flex items-start gap-2 text-sm">
            <MapPin size={16} className="mt-0.5 shrink-0" />
            {venue.address}
          </p>
        </div>
        <div className="court-booking-hours">
          <Clock size={18} aria-hidden="true" />
          <div>
            <span>Giờ mở cửa của {activeCourt.name}</span>
            <strong>{displayHours(rows?.[activeCourt.id]?.schedule, date)}</strong>
          </div>
        </div>
      </header>
      <section className="court-booking-options" aria-labelledby="court-booking-date">
        <div className="flex flex-wrap items-baseline justify-between gap-2">
          <h2 id="court-booking-date" className="flex items-center gap-2 text-lg font-bold">
            <CalendarDays size={18} className="text-primary" />
            Chọn ngày
          </h2>
          <time dateTime={date} className="text-sm font-semibold text-primary">
            {displayDate}
          </time>
        </div>
        <div className="user-court-days" role="group" aria-label="Chọn ngày xem lịch">
          {scheduleDays(today).map((day) => (
            <button
              type="button"
              key={day.date}
              aria-pressed={date === day.date}
              onClick={() => {
                clear();
                setDuration(0);
                setDate(day.date);
              }}
            >
              <span>{day.date === today ? 'Hôm nay' : day.label}</span>
              <strong>{day.display}</strong>
            </button>
          ))}
        </div>
        <div className="court-booking-controls">
          <label className="space-y-2 text-sm font-semibold">
            <span className="block">Sân ưu tiên</span>
            <NativeSearchableSelect
              className="court-booking-select"
              value={activeCourt.id}
              disabled={!ready}
              onChange={(event) => {
                const selected = courts.find((item) => String(item.id) === event.target.value);
                if (selected) chooseCourt(selected.id);
              }}
            >
              {(ready ? courts : [court]).map((item) => (
                <option key={item.id} value={item.id}>
                  {item.name}
                </option>
              ))}
            </NativeSearchableSelect>
          </label>
          <div className="min-w-0 space-y-2">
            <p className="text-sm font-semibold">Thời lượng</p>
            <div className="flex flex-wrap gap-2" role="group" aria-label="Thời lượng">
              {[0, ...durationsToShow].map((value) => (
                <button
                  type="button"
                  key={value}
                  className="booking-duration-option"
                  aria-pressed={duration === value}
                  disabled={value > 0 && !options.get(value)?.size}
                  onClick={() => {
                    clear();
                    setDuration(value);
                  }}
                >
                  {value ? value + ' phút' : 'Tự chọn'}
                </button>
              ))}
            </div>
          </div>
        </div>
        {!!starts?.size && (
          <div className="space-y-2">
            <p className="text-sm font-semibold">Giờ bắt đầu còn trống · {activeCourt.name}</p>
            <div className="booking-start-options" role="group" aria-label="Giờ bắt đầu hợp lệ">
              {[...starts].map(([index, plan]) => (
                <button
                  type="button"
                  className="booking-start-suggestion"
                  key={index}
                  aria-pressed={playable && slots[0]?.timeSlotId === plan[0].timeSlotId}
                  onClick={() => pick(activeCourt, index)}
                >
                  {plan[0].startTime.slice(0, 5)}
                </button>
              ))}
            </div>
          </div>
        )}
      </section>
      <section
        className="user-court-matrix"
        aria-labelledby="court-booking-grid"
        aria-busy={!ready && !catalogError}
      >
        <div className="court-booking-grid-heading">
          <div className="court-booking-grid-title">
            <span className="court-booking-grid-icon" aria-hidden="true">
              <CalendarDays size={20} />
            </span>
            <div>
              <div className="court-booking-grid-title-line">
                <h2 id="court-booking-grid">Lịch sân</h2>
                <time dateTime={date}>{displayDate}</time>
              </div>
              <p>
                {duration
                  ? 'Chọn giờ bắt đầu trên lịch.'
                  : 'Bấm hoặc kéo để chọn các khung giờ liền nhau.'}
              </p>
            </div>
          </div>
          <div className="court-booking-grid-actions">
            {date === today && (
              <>
                <Button
                  type="button"
                  variant="outline"
                  className="h-10"
                  onClick={() => {
                    if (fromNow) {
                      clear();
                      setFromNow(false);
                    } else scrollToNow();
                  }}
                >
                  <Clock aria-hidden="true" /> Bây giờ ({timeFormatter.format(now)})
                </Button>
                <button
                  type="button"
                  className="booking-duration-option"
                  aria-pressed={fromNow}
                  onClick={() => {
                    clear();
                    setFromNow((value) => !value);
                  }}
                >
                  Chỉ giờ sắp tới
                </button>
              </>
            )}
            <Button
              type="button"
              variant="outline"
              className="h-10 w-10"
              size="icon"
              aria-label="Tải lại lịch"
              onClick={() => {
                clear();
                setRevision((value) => value + 1);
              }}
            >
              <RefreshCw size={16} />
            </Button>
          </div>
        </div>
        <div className="court-booking-grid-tools">
          <div className="user-court-legend">
            <span>
              <i />
              Còn trống
            </span>
            <span>
              <i className="user-court-peak-swatch" />
              Cao điểm
            </span>
            <span>
              <i className="user-court-selected-swatch" />
              Đang chọn
            </span>
            <span>
              <i className="user-court-blocked-swatch" />
              Đã đặt hoặc qua giờ
            </span>
          </div>
          <details className="court-booking-display">
            <summary>
              <SlidersHorizontal size={14} aria-hidden="true" />{" Độ rộng lịch "}
              <ChevronDown size={13} aria-hidden="true" />
            </summary>
            <div className="court-booking-width-options" role="group" aria-label="Độ rộng lịch">
              {widths.map(([width, label]) => (
                <button
                  type="button"
                  key={width}
                  className="booking-duration-option"
                  aria-pressed={density === width}
                  onClick={() => setDensity(width)}
                >
                  {label}
                </button>
              ))}
            </div>
          </details>
        </div>
        {catalogError && (
          <p role="alert" className="p-5 text-sm text-destructive">
            {catalogError}
          </p>
        )}
        {!ready && !catalogError && (
          <p role="status" className="p-12 text-center text-sm text-muted-foreground">
            Đang tra cứu tình trạng các sân…
          </p>
        )}
        {ready && (
          <div
            ref={timeline}
            className="user-court-timeline"
            role="region"
            tabIndex={0}
            aria-label="Bảng lịch sân, cuộn ngang để xem giờ"
          >
            <table
              style={{
                width:
                  'calc(var(--court-name-width) + ' + Math.max(shown.length, 1) * density + 'px)',
              }}
            >
              <colgroup>
                <col />
                {shown.map((column) => (
                  <col key={column.id} style={{ width: density }} />
                ))}
                {!shown.length && <col style={{ width: density }} />}
              </colgroup>
              <thead>
                <tr>
                  <th scope="col">Sân / Giờ</th>
                  {shown.map((column) => {
                    const current = date === today && column.start <= minute && minute < column.end;
                    return (
                      <th scope="col" key={column.id} data-current={current || undefined}>
                        {current && <span className="user-court-current">● Hiện tại</span>}
                        <span>
                          {scheduleHour(column.start)} – {scheduleHour(column.end)}
                        </span>
                      </th>
                    );
                  })}
                  {!shown.length && <th scope="col">Khung giờ</th>}
                </tr>
              </thead>
              <tbody>
                {courts.map((item) => {
                  const row = rows[item.id];
                  const cells = cellsFor(item);
                  const plans = duration ? durationStarts(item, cells, duration, date, now) : null;
                  return (
                    <tr key={item.id}>
                      <th scope="row">
                        <button
                          type="button"
                          aria-pressed={activeCourt.id === item.id}
                          className="font-extrabold"
                          onClick={() => chooseCourt(item.id)}
                        >
                          {activeCourt.id === item.id && <span className="user-court-focus" />}
                          {item.name}
                        </button>
                        <small>{item.courtType || item.sportName}</small>
                        <small>Giờ chơi: {displayHours(row.schedule, date)}</small>
                      </th>
                      {row.error || !cells.length ? (
                        <td colSpan={Math.max(shown.length, 1)}>
                          <span role={row.error ? 'alert' : 'status'}>
                            {row.error || 'Chưa có khung giờ mở bán.'}
                          </span>
                        </td>
                      ) : (
                        cells.map((cell, index) => {
                          const state = scheduleCellState(item, cell, [], date, now);
                          const slot = cell.slot;
                          const picked =
                            playable &&
                            selectedCourt.id === item.id &&
                            slots.some((value) => value.timeSlotId === slot?.timeSlotId);
                          const dragging =
                            preview?.courtId === item.id &&
                            preview.slots.some((value) => value.timeSlotId === slot?.timeSlotId);
                          const allowed = state.kind === 'empty';
                          const start = plans?.has(index);
                          const label =
                            item.name +
                            ' · ' +
                            scheduleHour(cell.start) +
                            ' – ' +
                            scheduleHour(cell.end) +
                            ' · ' +
                            (allowed ? 'Còn trống · ' + money(slot.price) : state.label);
                          return (
                            <td key={cell.id} colSpan={cell.span}>
                              <button
                                type="button"
                                className={
                                  'booking-timeline-cell' +
                                  (start ? ' booking-timeline-cell--start-option' : '')
                                }
                                data-state={
                                  picked
                                    ? 'selected'
                                    : dragging
                                      ? 'preview'
                                      : allowed
                                        ? 'available'
                                        : 'unavailable'
                                }
                                data-slot-status={state.kind}
                                data-peak={isCourtPeak(item, slot) || undefined}
                                data-court-id={item.id}
                                data-booking-cell={index}
                                aria-pressed={picked}
                                aria-label={label}
                                title={label}
                                disabled={!allowed || Boolean(plans && !start && !picked)}
                                onClick={(event) => {
                                  if (event.detail === 0) pick(item, index);
                                }}
                                onPointerDown={(event) => pointerStart(event, item, index)}
                                onPointerMove={(event) => pointerMove(event, item)}
                                onPointerUp={(event) => pointerEnd(event, item)}
                                onPointerCancel={(event) => pointerEnd(event, item)}
                                onLostPointerCapture={(event) => pointerEnd(event, item)}
                              >
                                {picked && <Check size={14} aria-hidden="true" />}
                                {allowed ? money(slot.price) : state.label}
                              </button>
                            </td>
                          );
                        })
                      )}
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </section>
      {venue.phone && (
        <p className="user-court-notice">
          <Phone size={16} aria-hidden="true" />
          <span>
            Đặt sân cố định? Gọi cơ sở <a href={'tel:' + venue.phone}>{venue.phone}</a>.
          </span>
        </p>
      )}
      <section className="user-court-summary" aria-label="Thanh đặt sân">
        <div className="flex min-w-0 items-center gap-3">
          <div className="user-court-summary-icon">
            <CalendarDays size={20} />
          </div>
          <div className="min-w-0" aria-live="polite">
            <p className="flex flex-wrap items-center gap-2 text-sm font-extrabold">
              {pending
                ? 'Đơn đang chờ thanh toán'
                : playable
                  ? selectedCourt.name
                  : 'Vui lòng chọn khung giờ trên bảng'}
              {pending ? (
                <span className="booking-pending-badge">Chờ thanh toán</span>
              ) : (
                playable && (
                  <span className="user-court-duration">
                    {totalMinutes} phút ({slots.length} khung giờ)
                  </span>
                )
              )}
            </p>
            <p className="text-xs text-muted-foreground">
              {pending
                ? pending.bookingCode
                : displayDate + ' · ' + (playable ? selectionRanges(slots) : 'Chưa chọn khung giờ')}
            </p>
          </div>
        </div>
        <div className="user-court-summary-actions">
          <div className="user-court-total">
            <span className="block text-[10px] font-bold uppercase text-muted-foreground">
              {pending ? 'Cần thanh toán' : 'Tạm tính'}
            </span>
            <strong className="font-mono text-lg font-black">
              {pending || playable ? money(pending ? pending.totalAmount : total) : '—'}
            </strong>
          </div>
          {pending ? (
            <Link className="booking-continue-link" to={'/payment?bookingId=' + pending.id}>
              Tiếp tục thanh toán <ArrowRight size={16} />
            </Link>
          ) : (
            <>
              {playable && (
                <Button type="button" variant="ghost" size="sm" onClick={clear}>
                  Bỏ chọn
                </Button>
              )}
              <Button
                type="button"
                disabled={!playable}
                className="booking-next-button h-11 rounded-xl px-5 font-bold"
                onClick={() => onContinue(selectedCourt, date, slots)}
              >
                Tiếp tục đặt sân <ArrowRight size={16} />
              </Button>
            </>
          )}
        </div>
      </section>
    </div>
  );
}
