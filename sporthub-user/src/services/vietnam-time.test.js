import { describe, expect, it } from 'vitest';
import {
  formatVietnamTimestamp,
  parseUtcTimestamp,
  parseVietnamWallTime,
  shiftCalendarDate,
  vietnamDateAndMinute,
} from './vietnam-time';

describe('Vietnam time for API timestamps', () => {
  it.each([
    ['2026-12-10T07:01:00Z', '14:01'],
    ['2026-12-10T07:01:00.123456', '14:01'],
    ['2026-12-10T14:01:00+07:00', '14:01'],
    ['2026-12-10T20:30:00Z', '03:30'],
    ['2026-12-10T17:00:00Z', '00:00'],
  ])('renders %s as %s', (input, expected) => {
    expect(formatVietnamTimestamp(input, 'time')).toBe(expected);
  });

  it('advances the displayed date at Vietnamese midnight', () => {
    expect(formatVietnamTimestamp('2026-12-10T20:30:00Z', 'date')).toBe('11/12/2026');
    expect(vietnamDateAndMinute(Date.parse('2026-12-10T20:30:00Z'))).toEqual({
      date: '2026-12-11',
      minute: 210,
    });
  });

  it('keeps calendar dates out of the timestamp parser', () => {
    expect(parseUtcTimestamp('2000-01-01')).toBeNaN();
    expect(parseUtcTimestamp('14:01')).toBeNaN();
    expect(parseVietnamWallTime('2000-01-01')).toBeNaN();
    expect(shiftCalendarDate('2026-12-31', 1)).toBe('2027-01-01');
  });

  it('preserves the instant specified by the endpoint contract', () => {
    expect(parseVietnamWallTime('2026-12-10T14:01')).toBe(
      parseUtcTimestamp('2026-12-10T07:01:00Z'),
    );
    expect(parseVietnamWallTime('2026-12-10T14:01:00+07:00')).toBe(
      parseUtcTimestamp('2026-12-10T07:01:00Z'),
    );
    expect(parseVietnamWallTime('2026-03-08T02:30')).not.toBe(
      parseVietnamWallTime('2026-03-08T03:30'),
    );
    expect(formatVietnamTimestamp('unknown')).toBe('—');
  });
});
