export const timeMinutes = (value) =>
  typeof value === 'string' ? Number(value.slice(0, 2)) * 60 + Number(value.slice(3, 5)) : NaN;

const hasPrice = (slot) =>
  slot.price != null &&
  slot.price !== '' &&
  Number.isFinite(Number(slot.price)) &&
  Number(slot.price) >= 0;

export function buildScheduleColumns(rows) {
  const columns = new Map();
  for (const row of Object.values(rows)) {
    for (const slot of row.slots || []) {
      const id = slot.timeSlotId;
      const start = timeMinutes(slot.startTime);
      const end = timeMinutes(slot.endTime);
      if (!Number.isInteger(id) || id <= 0 || !Number.isFinite(start) || !(end > start)) continue;
      columns.set(id, { id, start, end });
    }
  }
  return [...columns.values()].sort(
    (first, second) => first.start - second.start || first.end - second.end || first.id - second.id,
  );
}

export function scheduleSlotForColumn(slots, column) {
  return slots?.find(
    (slot) =>
      hasPrice(slot) &&
      slot.timeSlotId === column.id &&
      timeMinutes(slot.startTime) === column.start &&
      timeMinutes(slot.endTime) === column.end,
  );
}

export function buildBookingColumns(rows) {
  const boundaries = new Set(buildScheduleColumns(rows).flatMap(({ start, end }) => [start, end]));
  const ordered = [...boundaries].sort((first, second) => first - second);
  return ordered
    .slice(0, -1)
    .map((start, index) => ({ id: start, start, end: ordered[index + 1] }));
}

export function buildScheduleCells(columns, slots) {
  const cells = [];
  const ordered = (slots || [])
    .filter(
      (slot) =>
        Number.isInteger(slot.timeSlotId) &&
        timeMinutes(slot.endTime) > timeMinutes(slot.startTime),
    )
    .sort(
      (a, b) =>
        Number(hasPrice(b)) - Number(hasPrice(a)) ||
        timeMinutes(a.startTime) - timeMinutes(b.startTime) ||
        timeMinutes(a.endTime) - timeMinutes(b.endTime),
    );
  for (let index = 0; index < columns.length; ) {
    const column = columns[index];
    const slot = ordered.find(
      (entry) =>
        timeMinutes(entry.startTime) === column.start ||
        (index === 0 &&
          timeMinutes(entry.startTime) < column.start &&
          timeMinutes(entry.endTime) > column.start),
    );
    const endIndex = slot
      ? columns.findIndex((entry) => entry.end === timeMinutes(slot.endTime))
      : -1;
    const span = endIndex >= index ? endIndex - index + 1 : 1;
    cells.push({ ...column, end: columns[index + span - 1].end, slot, span });
    index += span;
  }
  return cells;
}

export function contiguousSelection(cells, first, last, court, date, now) {
  const selected = cells.slice(Math.min(first, last), Math.max(first, last) + 1);
  if (
    !selected.length ||
    selected.some(
      (cell, index) =>
        scheduleCellState(court, cell, [], date, now).kind !== 'empty' ||
        (index > 0 && selected[index - 1].end !== cell.start),
    )
  )
    return [];
  return selected.map((cell) => cell.slot);
}

export function bookingSelection(slots) {
  const unique = [...new Map(slots.map((slot) => [slot.timeSlotId, slot])).values()].sort(
    (a, b) => timeMinutes(a.startTime) - timeMinutes(b.startTime),
  );
  if (
    !unique.length ||
    unique.some(
      (slot, index) =>
        !hasPrice(slot) ||
        slot.available !== true ||
        (index > 0 && unique[index - 1].endTime !== slot.startTime),
    )
  ) {
    throw new Error('Chọn các ca còn trống và liền nhau.');
  }
  return {
    slots: unique,
    timeSlotIds: unique.map((slot) => slot.timeSlotId),
    total: unique.reduce((sum, slot) => sum + Math.round(Number(slot.price) * 100), 0) / 100,
  };
}

export function scheduleSlotIsPeak(court, slot) {
  const start = timeMinutes(slot?.startTime);
  return (
    start >= timeMinutes(court.peakStartTime || '17:00') &&
    start < timeMinutes(court.peakEndTime || '21:00')
  );
}

export function scheduleCellState(court, column, slots, date, now = Date.now()) {
  if (court.status === 'MAINTENANCE') return { kind: 'closed', label: 'B\u1ea3o tr\u00ec' };
  if (court.status !== 'AVAILABLE') return { kind: 'closed', label: 'T\u1ea1m ng\u01b0ng' };
  const slot = Object.hasOwn(column, 'slot') ? column.slot : scheduleSlotForColumn(slots, column);
  if (!slot) return { kind: 'gap', label: 'Ngoài ca của sân' };
  if (!hasPrice(slot)) return { kind: 'unpriced', label: 'Chưa có giá' };
  const midnight = Date.parse(date + 'T00:00:00+07:00');
  if (!Number.isFinite(midnight))
    return { kind: 'unknown', label: 'Ch\u01b0a c\u00f3 d\u1eef li\u1ec7u' };
  if (typeof slot.available !== 'boolean') return { kind: 'unknown', label: 'Chưa có dữ liệu' };
  if (midnight + timeMinutes(slot.endTime) * 60000 <= now)
    return { kind: 'past', label: '\u0110\u00e3 qua gi\u1edd' };
  if (midnight + timeMinutes(slot.startTime) * 60000 <= now)
    return { kind: 'current', label: slot.available ? 'Đang trong giờ' : 'Đang sử dụng' };
  if (slot.available === false) return { kind: 'booked', label: 'Đã đặt' };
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
  return (
    ['CN', 'T2', 'T3', 'T4', 'T5', 'T6', 'T7'][weekday] + ', ' + day + '/' + month + '/' + year
  );
}
