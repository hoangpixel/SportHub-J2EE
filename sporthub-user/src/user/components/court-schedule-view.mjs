import {
  scheduleCellState,
  timeMinutes,
} from '../../admin/components/schedule/schedule-grid-utils.mjs';

export function scheduleDays(start, count = 7) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(start)) return [];
  return Array.from({ length: count }, (_, index) => {
    const day = new Date(start + 'T12:00:00Z');
    day.setUTCDate(day.getUTCDate() + index);
    const date = day.toISOString().slice(0, 10);
    return {
      date,
      label: ['Chủ nhật', 'Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy'][
        day.getUTCDay()
      ],
      display: date.slice(8) + '/' + date.slice(5, 7),
    };
  });
}

export const scheduleHour = (minute) =>
  String(Math.floor(minute / 60)).padStart(2, '0') + ':' + String(minute % 60).padStart(2, '0');

export function selectionRanges(slots) {
  const ranges = [];
  for (const slot of [...slots].sort(
    (first, second) => timeMinutes(first.startTime) - timeMinutes(second.startTime),
  )) {
    const start = timeMinutes(slot.startTime);
    const end = timeMinutes(slot.endTime);
    const previous = ranges.at(-1);
    if (previous && previous.end === start) previous.end = end;
    else ranges.push({ start, end });
  }
  return ranges
    .map((range) => scheduleHour(range.start) + '–' + scheduleHour(range.end))
    .join(', ');
}

export function isCourtPeak(court, slot) {
  const start = timeMinutes(court.peakStartTime);
  const end = timeMinutes(court.peakEndTime);
  const minute = timeMinutes(slot?.startTime);
  if (![start, end, minute].every(Number.isFinite) || start === end) return false;
  return start < end ? minute >= start && minute < end : minute >= start || minute < end;
}

export function playableSelection(court, cells, first, last, date, now) {
  if (first < 0 || last < 0 || first >= cells.length || last >= cells.length) return [];
  const range = cells.slice(Math.min(first, last), Math.max(first, last) + 1);
  if (
    range.length > 24 ||
    range.some(
      (cell, index) =>
        scheduleCellState(court, cell, [], date, now).kind !== 'empty' ||
        (index > 0 &&
          timeMinutes(range[index - 1].slot?.endTime) !== timeMinutes(cell.slot?.startTime)),
    )
  )
    return [];
  return range.map((cell) => cell.slot);
}

export function durationStarts(court, cells, duration, date, now) {
  const starts = new Map();
  cells.forEach((cell, first) => {
    if (scheduleCellState(court, cell, [], date, now).kind !== 'empty') return;
    const end = timeMinutes(cell.slot.startTime) + duration;
    const last = cells.findIndex(
      (entry, index) => index >= first && timeMinutes(entry.slot?.endTime) === end,
    );
    const slots = playableSelection(court, cells, first, last, date, now);
    if (slots.length) starts.set(first, slots);
  });
  return starts;
}

export function toggleBookingSlot(selected, slot) {
  const existing = selected.findIndex((value) => value.timeSlotId === slot.timeSlotId);
  if (existing !== -1) {
    return existing === 0 || existing === selected.length - 1
      ? selected.filter((value) => value.timeSlotId !== slot.timeSlotId)
      : selected.slice(0, existing);
  }
  if (selected.length >= 24) return [slot];
  if (timeMinutes(slot.endTime) === timeMinutes(selected[0]?.startTime)) return [slot, ...selected];
  if (timeMinutes(slot.startTime) === timeMinutes(selected.at(-1)?.endTime))
    return [...selected, slot];
  return [slot];
}
