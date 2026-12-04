import SweetNotice from '@/components/shared/sweet-notice';
import { useOwnerOperations } from '@/components/shared/owner-operations';
import { useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { CalendarDays, ChevronLeft, ChevronRight, Clock, RefreshCw } from 'lucide-react';
import { Button } from '@/components/ui/button';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
} from '@/components/ui/dialog';
import {
  courtError,
  getCourtAvailability,
  getCourts,
  getOwnerCourts,
} from '@/services/courtService';
import { getManagementVenues } from '@/services/venueService';
import { hasPermission, hasRole } from '@/services/authz';
import { VenuePagination, VenueStatus } from '@/admin/components/venue-ui';
import { CourtConfigurationDialog } from './court-configuration-dialog';
import { ScheduleBookingDialog } from './schedule-booking-dialog';
import { TimeSlotManager } from './time-slot-manager';
import {
  buildBookingColumns,
  buildScheduleCells,
  contiguousSelection,
  scheduleCellState,
  scheduleSlotIsPeak,
  timelineFocusIndex,
  formatScheduleDate,
} from './schedule-grid-utils.mjs';

const dateText = (value = new Date()) =>
  `${value.getFullYear()}-${String(value.getMonth() + 1).padStart(2, '0')}-${String(value.getDate()).padStart(2, '0')}`;
const minutes = (value) => Number(value.slice(0, 2)) * 60 + Number(value.slice(3, 5));
const hourText = (value) =>
  `${String(Math.floor(value / 60)).padStart(2, '0')}:${String(value % 60).padStart(2, '0')}`;

export function ScheduleGrid() {
  const { allowed } = useOwnerOperations();
  const [params, setParams] = useSearchParams();
  const [venues, setVenues] = useState([]);
  const venueId = params.get('venueId') || '';
  const [result, setResult] = useState({ content: [], totalPages: 0 });
  const [page, setPage] = useState(0);
  const [date, setDate] = useState(dateText);
  const [rows, setRows] = useState({});
  const [loading, setLoading] = useState(true);
  const [loadingRows, setLoadingRows] = useState(false);
  const [error, setError] = useState('');
  const [venueError, setVenueError] = useState('');
  const [revision, setRevision] = useState(0);
  const [density, setDensity] = useState(100);
  const [configuration, setConfiguration] = useState(null);
  const [booking, setBooking] = useState(null);
  const [selection, setSelection] = useState(null);
  const drag = useRef(null);
  const dragMoved = useRef(false);
  const [managerOpen, setManagerOpen] = useState(false);
  const [now, setNow] = useState(new Date());
  const tableRef = useRef(null);
  const timelineScope = useRef('');
  const canManage = hasPermission('MANAGE_OWN_COURTS');
  const canBook = allowed && hasPermission('MANAGE_BOOKINGS');
  const canManageSlots = allowed && canManage && hasRole(['ROLE_OWNER', 'ROLE_ADMIN']);

  useEffect(() => {
    const timer = setInterval(() => setNow(new Date()), 60000);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    setVenueError('');
    const load = async () => {
      const items = [];
      let next = 0;
      let totalPages = 1;
      do {
        const { data } = await getManagementVenues(
          { page: next, size: 100, sortBy: 'name', direction: 'asc' },
          controller.signal,
        );
        items.push(...data.content);
        totalPages = data.totalPages;
        next++;
      } while (!controller.signal.aborted && next < totalPages);
      if (!controller.signal.aborted) setVenues(items);
    };
    load().catch((failure) => {
      if (!controller.signal.aborted) setVenueError(courtError(failure));
    });
    return () => controller.abort();
  }, [revision]);
  useEffect(() => {
    if (!venueId && venues.length) {
      setParams(
        (current) => {
          const next = new URLSearchParams(current);
          next.set('venueId', String(venues[0].id));
          return next;
        },
        { replace: true },
      );
    }
  }, [venueId, venues, setParams]);
  useEffect(() => {
    setPage(0);
    setConfiguration(null);
    setBooking(null);
  }, [venueId]);
  useEffect(() => {
    if (!venueId) {
      setLoading(false);
      return;
    }
    const controller = new AbortController();
    setLoading(true);
    setError('');
    setResult({ content: [], totalPages: 0 });
    const load = hasRole(['ROLE_OWNER']) && !hasRole(['ROLE_ADMIN']) ? getOwnerCourts : getCourts;
    load({ page, size: 50, venueId, sortBy: 'name', direction: 'asc' }, controller.signal)
      .then(({ data }) => {
        if (!controller.signal.aborted) setResult(data);
      })
      .catch((failure) => {
        if (!controller.signal.aborted) setError(courtError(failure));
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false);
      });
    return () => controller.abort();
  }, [venueId, page, canManage, revision]);
  useEffect(() => {
    const controller = new AbortController();
    setRows({});
    if (!date || !result.content.length) {
      setLoadingRows(false);
      return () => controller.abort();
    }
    setLoadingRows(true);
    Promise.all(
      result.content.map(async (court) => {
        try {
          const { data } = await getCourtAvailability(court.id, date, controller.signal);
          return [court.id, { slots: data }];
        } catch (failure) {
          return [court.id, { error: courtError(failure), slots: [] }];
        }
      }),
    ).then((entries) => {
      if (!controller.signal.aborted) {
        setRows(Object.fromEntries(entries));
        setLoadingRows(false);
      }
    });
    return () => controller.abort();
  }, [result, date, revision]);

  const columns = useMemo(() => buildBookingColumns(rows), [rows]);
  const cellsByCourt = useMemo(
    () =>
      Object.fromEntries(
        result.content.map((court) => [
          court.id,
          buildScheduleCells(columns, rows[court.id]?.slots),
        ]),
      ),
    [result, columns, rows],
  );
  useEffect(() => {
    setSelection(null);
    drag.current = null;
  }, [venueId, date, page, rows, canBook]);
  useEffect(() => {
    const finish = () => {
      drag.current = null;
    };
    window.addEventListener('pointerup', finish);
    window.addEventListener('pointercancel', finish);
    return () => {
      window.removeEventListener('pointerup', finish);
      window.removeEventListener('pointercancel', finish);
    };
  }, []);
  const selectRange = (court, first, last) => {
    const slots = contiguousSelection(cellsByCourt[court.id], first, last, court, date, Date.now());
    if (slots.length) setSelection({ court, date, slots });
  };
  const currentMinute = now.getHours() * 60 + now.getMinutes();
  const focusIndex = date === dateText(now) ? timelineFocusIndex(columns, currentMinute) : 0;
  useEffect(() => {
    const timeline = tableRef.current;
    if (!timeline || loading || loadingRows || !columns.length) return;
    const scope = [
      venueId,
      date,
      density,
      ...columns.map((column) => `${column.start}-${column.end}`),
    ].join('|');
    const left = focusIndex * density;
    const visibleWidth = Math.max(density, timeline.clientWidth - 160);
    if (
      timelineScope.current !== scope ||
      (date === dateText(now) &&
        (left < timeline.scrollLeft || left + density > timeline.scrollLeft + visibleWidth))
    ) {
      timeline.scrollTo({ left, behavior: 'auto' });
    }
    timelineScope.current = scope;
  }, [venueId, date, density, columns, focusIndex, loading, loadingRows, now]);
  const changeDate = (offset) => {
    const selected = new Date(`${date || dateText()}T12:00:00`);
    selected.setDate(selected.getDate() + offset);
    setDate(dateText(selected));
  };
  const jumpNow = () => {
    setDate(dateText());
    setNow(new Date());
    tableRef.current?.scrollTo({
      left:
        timelineFocusIndex(columns, new Date().getHours() * 60 + new Date().getMinutes()) * density,
      behavior: 'smooth',
    });
  };
  const refresh = () => setRevision((value) => value + 1);
  return (
    <div className="venue-schedule-board">
      <div className="venue-schedule-toolbar">
        <Select
          value={venueId}
          onValueChange={(value) => {
            const next = new URLSearchParams(params);
            next.set('venueId', value);
            setParams(next);
            setPage(0);
          }}
        >
          <SelectTrigger aria-label="Chọn cơ sở xem lịch">
            <SelectValue>
              {venues.find((venue) => String(venue.id) === venueId)?.name ||
                (venueId ? `Cơ sở #${venueId}` : 'Chọn cơ sở thể thao')}
            </SelectValue>
          </SelectTrigger>
          <SelectContent>
            {venues.map((venue) => (
              <SelectItem key={venue.id} value={String(venue.id)}>
                {venue.name}
              </SelectItem>
            ))}
          </SelectContent>
        </Select>
        <div className="venue-date-navigation">
          <button
            className="venue-icon-button"
            aria-label="Ngày trước"
            onClick={() => changeDate(-1)}
          >
            <ChevronLeft />
          </button>
          <label className="venue-schedule-date">
            <span>{formatScheduleDate(date) || 'Chọn ngày'}</span>
            <CalendarDays size={14} />
            <input
              type="date"
              required
              aria-label="Ngày xem lịch"
              value={date}
              onChange={(event) => setDate(event.target.value)}
            />
          </label>
          <button className="venue-icon-button" aria-label="Ngày sau" onClick={() => changeDate(1)}>
            <ChevronRight />
          </button>
        </div>
        <Button variant="outline" onClick={() => setDate(dateText())}>
          Hôm nay
        </Button>
        {date === dateText(now) && (
          <Button variant="outline" className="venue-jump-now" onClick={jumpNow}>
            <span className="venue-now-dot" />
            Bây giờ ({hourText(currentMinute)})
          </Button>
        )}
        {canManageSlots && (
          <Button variant="outline" onClick={() => setManagerOpen(true)}>
            <Clock size={14} />
            Quản lý khung giờ
          </Button>
        )}
        <div className="venue-density">
          <span>Độ rộng ô:</span>
          {[
            [80, 'Gọn'],
            [100, 'Chuẩn'],
            [130, 'Rộng'],
          ].map(([width, label]) => (
            <button key={width} aria-pressed={density === width} onClick={() => setDensity(width)}>
              {label} ({width}px)
            </button>
          ))}
        </div>

        <div className="venue-schedule-legend">
          <span>
            <i className="legend-empty" />
            Trống theo lịch
          </span>
          <span>
            <i className="legend-past" />
            Đã qua giờ
          </span>
          <span>
            <i className="legend-current" />
            Đang trong giờ
          </span>
          <span>
            <i className="legend-peak" />
            Cao điểm theo sân
          </span>
        </div>
      </div>
      {(venueError || error) && (
        <SweetNotice>
          {venueError || error}{' '}
          <button className="underline" onClick={refresh}>
            Thử lại
          </button>
        </SweetNotice>
      )}
      {!date && <p className="venue-error">Chọn ngày để xem lịch và giá.</p>}
      {loading ? (
        <p className="venue-empty" role="status">
          Đang tải danh sách sân...
        </p>
      ) : !error && !result.content.length ? (
        <p className="venue-empty">Không có sân trong phạm vi quyền của tài khoản tại cơ sở này.</p>
      ) : (
        !error && (
          <div className="venue-schedule-wrap" ref={tableRef} aria-busy={loadingRows}>
            {loadingRows && (
              <p className="px-4 pb-2 text-xs text-muted-foreground" role="status">
                Đang tải lịch và giá...
              </p>
            )}
            <table
              className="venue-schedule-table"
              style={{ width: 160 + columns.length * density }}
            >
              <colgroup>
                <col style={{ width: 160 }} />
                {columns.map((column) => (
                  <col key={column.id} style={{ width: density }} />
                ))}
              </colgroup>
              <thead>
                <tr>
                  <th scope="col">Sân / Giờ</th>
                  {columns.map((column) => {
                    const isNow =
                      date === dateText(now) &&
                      currentMinute >= column.start &&
                      currentMinute < column.end;
                    return (
                      <th key={column.id} scope="col" className={isNow ? 'venue-hour-now' : ''}>
                        {isNow && <span className="venue-current-badge">● HIỆN TẠI</span>}
                        {hourText(column.start)} – {hourText(column.end)}
                      </th>
                    );
                  })}
                </tr>
              </thead>
              <tbody>
                {result.content.map((court) => (
                  <tr key={court.id}>
                    <th scope="row">
                      <button
                        type="button"
                        className="text-left"
                        disabled={!canManage}
                        title={canManage ? 'Cấu hình lịch và bảng giá' : court.name}
                        onClick={() => setConfiguration(court)}
                      >
                        <b>{court.name}</b>
                        <small>{court.courtType || court.sportName}</small>
                      </button>
                      {court.status !== 'AVAILABLE' && (
                        <div className="mt-1">
                          <VenueStatus status={court.status} />
                        </div>
                      )}
                    </th>
                    {rows[court.id]?.error ? (
                      <td colSpan={Math.max(columns.length, 1)}>
                        <span role="status">Chưa tải được dữ liệu sân. {rows[court.id].error}</span>
                      </td>
                    ) : (
                      (cellsByCourt[court.id] || []).map((column, cellIndex) => {
                        const configured = column.slot;
                        const state = scheduleCellState(
                          court,
                          column,
                          rows[court.id]?.slots,
                          date,
                          now.getTime(),
                        );
                        const label =
                          court.name +
                          ': ' +
                          hourText(configured ? minutes(configured.startTime) : column.start) +
                          '–' +
                          hourText(configured ? minutes(configured.endTime) : column.end) +
                          ', ' +
                          state.label;
                        return (
                          <td
                            key={column.id}
                            colSpan={column.span}
                            data-time-slot-id={configured?.timeSlotId}
                            className={
                              configured && scheduleSlotIsPeak(court, configured)
                                ? 'venue-hour-evening'
                                : ''
                            }
                          >
                            {loadingRows ? (
                              <span role="status">·</span>
                            ) : state.kind === 'empty' ? (
                              <button
                                type="button"
                                className="venue-schedule-unpriced h-full w-full select-none"
                                disabled={!canBook || !date}
                                title={label}
                                aria-label={label}
                                aria-pressed={
                                  selection?.court.id === court.id &&
                                  selection.slots.some(
                                    (slot) => slot.timeSlotId === configured.timeSlotId,
                                  )
                                }
                                onPointerDown={(event) => {
                                  dragMoved.current = false;
                                  if (event.button !== 0 || event.pointerType === 'touch') return;
                                  event.preventDefault();
                                  drag.current = { courtId: court.id, first: cellIndex };
                                  selectRange(court, cellIndex, cellIndex);
                                }}
                                onPointerEnter={() => {
                                  if (drag.current?.courtId === court.id) {
                                    dragMoved.current = drag.current.first !== cellIndex;
                                    selectRange(court, drag.current.first, cellIndex);
                                  }
                                }}
                                onClick={(event) => {
                                  if (event.detail === 0 || !dragMoved.current)
                                    selectRange(court, cellIndex, cellIndex);
                                }}
                              >
                                +
                              </button>
                            ) : (
                              <span
                                className="venue-schedule-state"
                                data-state={state.kind}
                                title={label}
                                aria-label={label}
                              >
                                {state.label}
                              </span>
                            )}
                          </td>
                        );
                      })
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
            {!columns.length && !loadingRows && (
              <p className="venue-empty">
                Chưa có khung giờ đã cấu hình cho ngày này. Chọn tên sân để cấu hình lịch và giá.
              </p>
            )}
          </div>
        )
      )}
      {selection && (
        <div className="flex flex-wrap items-center gap-3 rounded-lg border bg-card p-3 text-sm">
          <span>
            {selection.court.name} · {selection.slots[0].startTime.slice(0, 5)}–
            {selection.slots.at(-1).endTime.slice(0, 5)} · {selection.slots.length} ca
          </span>
          <Button onClick={() => setBooking(selection)} disabled={!canBook}>
            Tạo phiếu đặt sân
          </Button>
          <Button variant="outline" onClick={() => setSelection(null)}>
            Bỏ chọn
          </Button>
        </div>
      )}
      <p className="venue-schedule-note">
        Bấm ô dấu + hoặc kéo qua các ca liền nhau trên cùng sân, rồi chọn Tạo phiếu đặt sân. Bấm tên
        sân để cấu hình lịch và giá. Vùng cam là giờ cao điểm.
      </p>
      <VenuePagination
        page={page}
        totalPages={result.totalPages}
        loading={loading}
        onChange={setPage}
      />
      {configuration && (
        <CourtConfigurationDialog
          court={configuration}
          onClose={() => setConfiguration(null)}
          onSaved={refresh}
        />
      )}
      {booking && (
        <ScheduleBookingDialog
          {...booking}
          venueName={venues.find((venue) => String(venue.id) === venueId)?.name}
          onClose={() => setBooking(null)}
          onBooked={refresh}
        />
      )}
      {managerOpen && allowed && (
        <Dialog
          open
          onOpenChange={(open) => {
            if (!open) setManagerOpen(false);
          }}
        >
          <DialogContent className="venue-dialog venue-dialog-wide">
            <DialogHeader>
              <DialogTitle>Quản lý khung giờ</DialogTitle>
              <DialogDescription>
                Danh mục dùng chung cho toàn hệ thống. Không tự kích hoạt lại khung giờ đã ngừng.
              </DialogDescription>
            </DialogHeader>
            <div className="venue-dialog-scroll">
              <TimeSlotManager expanded onChanged={refresh} />
            </div>
          </DialogContent>
        </Dialog>
      )}
    </div>
  );
}
