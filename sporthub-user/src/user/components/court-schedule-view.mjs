import { timeMinutes } from '../../admin/components/schedule/schedule-grid-utils.mjs';

export function scheduleDays(start, count = 7) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(start)) return [];
  return Array.from({ length: count }, (_, index) => {
    const day = new Date(start + 'T12:00:00Z');
    day.setUTCDate(day.getUTCDate() + index);
    const date = day.toISOString().slice(0, 10);
    return { date, label: ['Chủ nhật', 'Thứ hai', 'Thứ ba', 'Thứ tư', 'Thứ năm', 'Thứ sáu', 'Thứ bảy'][day.getUTCDay()], display: date.slice(8) + '/' + date.slice(5, 7) };
  });
}

export const scheduleHour = (minute) => String(Math.floor(minute / 60)).padStart(2, '0') + ':' + String(minute % 60).padStart(2, '0');

export function selectionRanges(slots) {
  const ranges = [];
  for (const slot of [...slots].sort((first, second) => timeMinutes(first.startTime) - timeMinutes(second.startTime))) {
    const start = timeMinutes(slot.startTime);
    const end = timeMinutes(slot.endTime);
    const previous = ranges.at(-1);
    if (previous && previous.end === start) previous.end = end;
    else ranges.push({ start, end });
  }
  return ranges.map(range => scheduleHour(range.start) + '–' + scheduleHour(range.end)).join(', ');
}

export function isCourtPeak(court, slot) {
  const start = timeMinutes(court.peakStartTime);
  const end = timeMinutes(court.peakEndTime);
  const minute = timeMinutes(slot?.startTime);
  if (![start, end, minute].every(Number.isFinite) || start === end) return false;
  return start < end ? minute >= start && minute < end : minute >= start || minute < end;
}
