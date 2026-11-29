import { useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { ArrowRight, CalendarDays, Check, ChevronRight, Clock, MapPin, Phone, RefreshCw } from 'lucide-react';
import { Button } from '@/components/ui/button';
import { Input } from '@/components/ui/input';
import { courtError, getCourts, getCourtAvailability } from '@/services/courtService';
import { buildScheduleColumns, buildScheduleCells, scheduleCellState, timelineFocusIndex, timeMinutes } from '@/admin/components/schedule/schedule-grid-utils.mjs';
import { scheduleDays, scheduleHour, selectionRanges, isCourtPeak } from './court-schedule-view.mjs';
import './court-schedule-board.css';

export function CourtScheduleBoard({ court, venue, date, today, onDateChange, slots, loading, error, onRefresh, selectedIds, onToggle, onClear, total, onContinue }) {
  const navigate = useNavigate();
  const [courts, setCourts] = useState([court]);
  const [otherRows, setOtherRows] = useState({});
  const [listError, setListError] = useState('');
  const [density, setDensity] = useState(100);
  const [fromNow, setFromNow] = useState(true);
  const [now, setNow] = useState(Date.now());
  const timeline = useRef(null);
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 60000);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => {
    const controller = new AbortController();
    setCourts([court]); setListError('');
    const load = async () => {
      const items = [];
      let page = 0;
      let totalPages = 1;
      do {
        const { data } = await getCourts({ venueId: venue.id, page, size: 100, sortBy: 'name', direction: 'asc' }, controller.signal);
        items.push(...data.content); totalPages = data.totalPages; page++;
      } while (!controller.signal.aborted && page < totalPages);
      if (!controller.signal.aborted) setCourts(items.some(item => item.id === court.id) ? items : [court, ...items]);
    };
    load().catch(failure => { if (!controller.signal.aborted) setListError(courtError(failure)); });
    return () => controller.abort();
  }, [court, venue.id]);
  useEffect(() => {
    const controller = new AbortController();
    setOtherRows({});
    if (date) courts.filter(item => item.id !== court.id).forEach(item => {
      getCourtAvailability(item.id, date, controller.signal)
        .then(({ data }) => { if (!controller.signal.aborted) setOtherRows(previous => ({ ...previous, [item.id]: { slots: data } })); })
        .catch(failure => { if (!controller.signal.aborted) setOtherRows(previous => ({ ...previous, [item.id]: { error: courtError(failure), slots: [] } })); });
    });
    return () => controller.abort();
  }, [courts, court.id, date, slots]);
  const rows = useMemo(() => ({ ...otherRows, [court.id]: { slots, error, loading } }), [otherRows, court.id, slots, error, loading]);
  const minute = timeMinutes(new Date(now).toLocaleTimeString('en-GB', { timeZone: 'Asia/Ho_Chi_Minh', hour12: false }));
  const columns = useMemo(() => buildScheduleColumns(rows), [rows]);
  const shownColumns = date === today && fromNow ? columns.filter(column => column.end > minute) : columns;
  useEffect(() => {
    if (timeline.current && date === today && !fromNow) timeline.current.scrollTo({ left: timelineFocusIndex(columns, minute) * density, behavior: 'auto' });
  }, [columns, date, today, fromNow, density]);
  const days = scheduleDays(today);
  const selected = slots.filter(slot => selectedIds.includes(slot.timeSlotId));
  const duration = selected.reduce((sum, slot) => sum + timeMinutes(slot.endTime) - timeMinutes(slot.startTime), 0);
  const ranges = selectionRanges(selected);

  return <div className="user-court-schedule">
    <nav className="flex flex-wrap items-center gap-2 text-xs text-muted-foreground" aria-label="Đường dẫn">
      <Link to="/venues" className="hover:text-foreground">Sân thể thao</Link><ChevronRight size={12} />
      <Link to={'/venues/' + venue.id} className="hover:text-foreground">{venue.name}</Link><ChevronRight size={12} />
      <span className="font-semibold text-foreground">{court.name}</span>
    </nav>
    <section className="user-court-heading">
      <div className="min-w-0 space-y-1.5">
        <div className="flex flex-wrap items-center gap-2"><span className="user-court-sport">{court.sportName || 'Sân thể thao'}</span>
          {venue.openTime && venue.closeTime && <span className="text-xs font-semibold text-muted-foreground">• Mở cửa: {venue.openTime.slice(0, 5)} – {venue.closeTime.slice(0, 5)}</span>}</div>
        <h1 className="text-2xl font-black tracking-tight">{venue.name}</h1>
        <div className="flex flex-wrap items-center gap-1.5 text-xs text-muted-foreground"><MapPin size={14} /><span>{venue.address}</span>
          {venue.phone && <><span>•</span><Phone size={14} /><a href={'tel:' + venue.phone} className="font-mono">{venue.phone}</a></>}</div>
      </div>
      <div className="user-court-controls"><span className="text-[11px] font-bold uppercase tracking-wider text-muted-foreground">Độ rộng & Điều hướng:</span>
        <div className="flex flex-wrap items-center gap-1.5">
          {date === today && <button type="button" className="user-court-now" aria-pressed={fromNow} onClick={() => setFromNow(value => !value)}><Clock size={12} />{fromNow ? 'Từ giờ này' : 'Cả ngày'}</button>}
          <div className="user-court-density">{[[80, 'Gọn'], [100, 'Chuẩn'], [130, 'Rộng']].map(([width, label]) => <button type="button" key={width} aria-pressed={density === width} onClick={() => setDensity(width)}>{label} ({width}px)</button>)}</div>
          <Button variant="ghost" size="icon" aria-label="Tải lại lịch" onClick={onRefresh}><RefreshCw size={14} /></Button>
        </div>
      </div>
    </section>
    <div className="user-court-days" role="group" aria-label="Chọn ngày xem lịch">{days.map(day => <button type="button" key={day.date} aria-pressed={date === day.date} onClick={() => onDateChange(day.date)}><span>{day.date === today ? 'Hôm nay' : day.label}</span><strong>{day.display}</strong></button>)}
      <label className="user-court-date"><span><CalendarDays size={13} />Chọn ngày khác</span><Input aria-label="Ngày xem lịch" type="date" value={date} min={today} onChange={event => onDateChange(event.target.value)} /></label>
    </div>
    <p className="user-court-notice"><span aria-hidden="true">●</span><span><strong>Lưu ý:</strong> Khách hàng muốn đặt sân cố định vui lòng liên hệ trực tiếp với sân.</span></p>
    {listError && <p role="alert" className="text-sm text-destructive">{listError} <Button variant="outline" onClick={onRefresh}>Thử lại</Button></p>}
    {!date ? <p role="status">Vui lòng chọn ngày.</p> : <section className="user-court-matrix" aria-label="Lịch sân theo ngày">
      <div ref={timeline} className="user-court-timeline" tabIndex={0} role="region" aria-label="Bảng lịch sân, cuộn ngang để xem giờ" aria-busy={loading}>
        <table style={{ width: 160 + shownColumns.length * density }}>
          <colgroup><col style={{ width: 160 }} />{shownColumns.map(column => <col key={column.id} style={{ width: density }} />)}</colgroup>
          <thead><tr><th scope="col">Sân / Giờ</th>{shownColumns.map(column => {
            const current = date === today && column.start <= minute && minute < column.end;
            return <th scope="col" key={column.id}>{current && <span className="user-court-current">● HIỆN TẠI</span>}{scheduleHour(column.start)} – {scheduleHour(column.end)}</th>;
          })}</tr></thead>
          <tbody>{courts.map(item => {
            const row = rows[item.id];
            return <tr key={item.id}><th scope="row"><Link to={'/court-booking/' + item.id} className="font-extrabold">{item.id === court.id && <span className="user-court-focus" />}{item.name}</Link><small>{item.courtType || item.sportName}</small></th>
              {!row || row.loading || row.error ? <td colSpan={Math.max(shownColumns.length, 1)}>{row?.error ? <span role="alert" className="text-destructive">{row.error} <button type="button" onClick={onRefresh}>Thử lại</button></span> : <span role="status">Đang tải khung giờ...</span>}</td>
                : buildScheduleCells(shownColumns, row.slots).map(cell => {
                  const state = scheduleCellState(item, cell, row.slots, date, now);
                  const isSelected = item.id === court.id && cell.slot && selectedIds.includes(cell.slot.timeSlotId);
                  const label = item.name + ', ' + scheduleHour(cell.start) + '–' + scheduleHour(cell.end) + ': ' + state.label;
                  return <td key={cell.id} colSpan={cell.span} className={isCourtPeak(item, cell.slot) ? 'user-court-peak' : ''}>
                    <button type="button" className="user-court-time-cell" data-state={state.kind} aria-pressed={Boolean(isSelected)} disabled={state.kind !== 'empty'} title={label} aria-label={label}
                      onClick={() => item.id === court.id ? onToggle(cell.slot.timeSlotId) : navigate('/court-booking/' + item.id)}>
                      {isSelected ? <Check size={16} /> : state.kind === 'empty' ? '+' : state.kind === 'past' ? '✕' : state.label}
                    </button>
                  </td>;
                })}
            </tr>;
          })}</tbody>
        </table>
      </div>
      {!loading && !error && !shownColumns.length && <p role="status" className="p-8 text-center text-sm text-muted-foreground">{columns.length ? 'Đã hết giờ hoạt động hôm nay. Chọn Cả ngày hoặc ngày khác để xem lịch.' : 'Sân không hoạt động hoặc chưa có lịch và giá cho ngày này.'}</p>}
    </section>}
    <div className="user-court-legend"><span><i />Trống theo lịch</span><span><i className="user-court-peak-swatch" />Cao điểm (đã lưu)</span><span><i className="user-court-selected-swatch" />Đang chọn</span><span>✕ Đã qua giờ</span><span>Đang trong giờ</span><span>Chưa có lịch / Không khả dụng</span></div>
    <p className="text-[11px] text-muted-foreground">Lịch và giá theo cấu hình cơ sở. Chưa bao gồm trạng thái đặt sân hoặc xung đột Booking/Match.</p>
    <div className="user-court-summary">
      <div className="flex min-w-0 items-center gap-3"><div className="user-court-summary-icon"><CalendarDays size={22} /></div><div className="min-w-0 space-y-1">
        <p className="flex flex-wrap items-center gap-2 text-sm font-extrabold">{selected.length ? court.name : 'Vui lòng chọn khung giờ trên bảng'}{selected.length > 0 && <span className="user-court-duration">{duration} phút ({selected.length} ô)</span>}</p>
        <p className="break-words font-mono text-xs text-muted-foreground">{date.split('-').reverse().join('/')} · Ca: <strong className="text-foreground">{ranges || 'Chưa chọn'}</strong></p>
      </div></div>
      <div className="user-court-summary-actions"><div className="text-right"><span className="block text-[10px] font-bold uppercase text-muted-foreground">Tổng thanh toán</span><strong className="font-mono text-xl font-black">{total.toLocaleString('vi-VN')}đ</strong></div>
        {selected.length > 0 && <Button variant="ghost" size="sm" onClick={onClear}>Bỏ chọn</Button>}
        <Button disabled={!selected.length || loading} onClick={onContinue} className="rounded-full px-6 font-bold">Tiếp tục đặt sân<ArrowRight size={16} /></Button>
      </div>
    </div>
  </div>;
}
