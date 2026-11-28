export const timeMinutes = (value) => typeof value === 'string'
  ? Number(value.slice(0, 2)) * 60 + Number(value.slice(3, 5)) : NaN;

const hasPrice = (slot) => slot.price != null && slot.price !== ''
  && Number.isFinite(Number(slot.price)) && Number(slot.price) >= 0;

export function buildScheduleColumns(rows) {
  const columns = new Map();
  for (const row of Object.values(rows)) {
    for (const slot of row.slots || []) {
      const id = slot.timeSlotId;
      const start = timeMinutes(slot.startTime);
      const end = timeMinutes(slot.endTime);
      if (!hasPrice(slot) || !Number.isInteger(id) || id <= 0 || !Number.isFinite(start) || !(end > start)) continue;
      columns.set(id, { id, start, end });
    }
  }
  return [...columns.values()].sort((first, second) => first.start - second.start || first.end - second.end || first.id - second.id);
}

export function scheduleSlotForColumn(slots, column) {
  return slots?.find(slot => hasPrice(slot) && slot.timeSlotId === column.id
    && timeMinutes(slot.startTime) === column.start && timeMinutes(slot.endTime) === column.end);
}

export function buildBookingColumns(rows) {
  const boundaries = new Set(buildScheduleColumns(rows).flatMap(({ start, end }) => [start, end]));
  const ordered = [...boundaries].sort((first, second) => first - second);
  return ordered.slice(0, -1).map((start, index) => ({ id: start, start, end: ordered[index + 1] }));
}

export function buildScheduleCells(columns, slots) {
  const cells = [];
  for (const column of columns) {
    const slot = (slots || []).filter(entry => hasPrice(entry)
      && timeMinutes(entry.startTime) <= column.start && timeMinutes(entry.endTime) >= column.end)
      .sort((first, second) => (timeMinutes(first.endTime) - timeMinutes(first.startTime))
        - (timeMinutes(second.endTime) - timeMinutes(second.startTime))
        || first.timeSlotId - second.timeSlotId)[0];
    const previous = cells.at(-1);
    if (previous && previous.slot === slot && previous.end === column.start) {
      previous.end = column.end;
      previous.span++;
    } else {
      cells.push({ ...column, slot, span: 1 });
    }
  }
  return cells;
}

export function scheduleCellState(court, column, slots, date, now = Date.now()) {
  if (court.status === 'MAINTENANCE') return { kind: 'closed', label: 'B\u1ea3o tr\u00ec' };
  if (court.status !== 'AVAILABLE') return { kind: 'closed', label: 'T\u1ea1m ng\u01b0ng' };
  const slot = column.slot ?? scheduleSlotForColumn(slots, column);
  if (!slot || slot.price == null) return { kind: 'unknown', label: 'Ch\u01b0a c\u00f3 l\u1ecbch' };
  const midnight = Date.parse(date + 'T00:00:00+07:00');
  if (!Number.isFinite(midnight)) return { kind: 'unknown', label: 'Ch\u01b0a c\u00f3 d\u1eef li\u1ec7u' };
  if (slot.available === false) return { kind: 'booked', label: 'Đã đặt' };
  if (slot.available !== true) return { kind: 'unknown', label: 'Chưa có dữ liệu' };
  if (midnight + timeMinutes(slot.endTime) * 60000 <= now) return { kind: 'past', label: '\u0110\u00e3 qua gi\u1edd' };
  if (midnight + timeMinutes(slot.startTime) * 60000 <= now) return { kind: 'current', label: '\u0110ang trong gi\u1edd' };
  return { kind: 'empty', label: 'Tr\u1ed1ng theo l\u1ecbch c\u1ea5u h\u00ecnh' };
}

export function timelineFocusIndex(columns, minute) {
  const current = columns.findIndex((column) => column.start <= minute && minute < column.end);
  if (current >= 0) return current;
  const next = columns.findIndex((column) => column.start > minute);
  return next >= 0 ? next : Math.max(0, columns.length - 1);
}

export function formatScheduleDate(date) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) return '';
  const [year, month, day] = date.split('-');
  const weekday = new Date(date + 'T00:00:00Z').getUTCDay();
  return ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'][weekday] + ', ' + day + '/' + month + '/' + year;
}
