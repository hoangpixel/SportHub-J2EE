export const VIETNAM_TIME_ZONE = 'Asia/Ho_Chi_Minh';

const date = { day: '2-digit', month: '2-digit', year: 'numeric' };
const time = { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' };
const formats = {
  date,
  time,
  timeSeconds: { ...time, second: '2-digit' },
  dateTime: { ...date, ...time },
  dateTimeSeconds: { ...date, ...time, second: '2-digit' },
};
const formatters = Object.fromEntries(
  Object.entries(formats).map(([key, options]) => [
    key,
    new Intl.DateTimeFormat('vi-VN', { ...options, timeZone: VIETNAM_TIME_ZONE }),
  ]),
);
const calendarClock = new Intl.DateTimeFormat('en-GB', {
  ...date,
  ...time,
  timeZone: VIETNAM_TIME_ZONE,
});
const dateTimePattern =
  /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(Z|[+-]\d{2}:\d{2})?$/i;

function parseTimestamp(value, defaultOffset) {
  const parts = typeof value === 'string' && value.match(dateTimePattern);
  if (!parts) return NaN;
  return Date.parse(parts[1] ? value : value + defaultOffset);
}

// Use only for instants or for an endpoint whose bare timestamps are UTC.
export function parseUtcTimestamp(value) {
  return parseTimestamp(value, 'Z');
}

// Use for Vietnamese wall times carried by a LocalDateTime API contract.
export function parseVietnamWallTime(value) {
  return parseTimestamp(value, '+07:00');
}

export function formatVietnamTimestamp(value, style = 'dateTime', fallback = '—') {
  const at = parseUtcTimestamp(value);
  return Number.isFinite(at) ? formatters[style].format(at) : fallback;
}

export function vietnamDateAndMinute(now = Date.now()) {
  const fields = Object.fromEntries(calendarClock.formatToParts(now).map(({ type, value }) => [type, value]));
  return {
    date: `${fields.year}-${fields.month}-${fields.day}`,
    minute: Number(fields.hour) * 60 + Number(fields.minute),
  };
}

export function shiftCalendarDate(value, days) {
  const date = new Date(value + 'T00:00:00Z');
  date.setUTCDate(date.getUTCDate() + days);
  return date.toISOString().slice(0, 10);
}
