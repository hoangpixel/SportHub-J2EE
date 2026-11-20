import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { scheduleDays, scheduleHour, selectionRanges, isCourtPeak } from './court-schedule-view.mjs';
import { buildScheduleColumns, buildScheduleCells, scheduleCellState } from '../../admin/components/schedule/schedule-grid-utils.mjs';

test('seven day navigation crosses month and year boundaries without timezone drift', () => {
  const days = scheduleDays('2026-12-29');
  assert.equal(days.length, 7);
  assert.equal(days[0].date, '2026-12-29');
  assert.equal(days[6].date, '2027-01-04');
  assert.equal(days[6].display, '04/01');
  assert.deepEqual(scheduleDays(''), []);
  assert.equal(scheduleHour(930), '15:30');
});

test('selection summary merges consecutive times but never hides gaps', () => {
  assert.equal(selectionRanges([
    { startTime: '06:00', endTime: '06:30' },
    { startTime: '05:00', endTime: '05:30' },
    { startTime: '05:30', endTime: '06:00' },
    { startTime: '07:00', endTime: '07:30' },
  ]), '05:00–06:30, 07:00–07:30');
  assert.equal(selectionRanges([]), '');
});

test('peak highlighting uses only configured court times, including midnight ranges', () => {
  assert.equal(isCourtPeak({}, { startTime: '18:00:00' }), false);
  const court = { peakStartTime: '17:00:00', peakEndTime: '21:00:00' };
  assert.equal(isCourtPeak(court, { startTime: '17:00:00' }), true);
  assert.equal(isCourtPeak(court, { startTime: '21:00:00' }), false);
  assert.equal(isCourtPeak({ peakStartTime: '22:00', peakEndTime: '02:00' }, { startTime: '01:00' }), true);
});

test('30 and 90 minute courts share a timeline without catalog placeholders or repeated prices', () => {
  const short = { timeSlotId: 1, startTime: '15:00', endTime: '15:30', price: 100000, available: true };
  const long = { timeSlotId: 2, startTime: '15:00', endTime: '16:30', price: 200000, available: true };
  const rows = { 1: { slots: [short] }, 2: { slots: [long, { ...short, price: null, available: false }] } };
  const columns = buildScheduleColumns(rows);
  assert.equal(columns.length, 2);
  const cells = buildScheduleCells(columns, rows[2].slots);
  assert.equal(cells.length, 1);
  assert.equal(cells[0].span, 2);
  assert.equal(cells[0].slot, long);
  assert.equal(scheduleCellState({ status: 'AVAILABLE' }, cells[0], rows[2].slots, '2026-11-21', Date.parse('2026-11-21T15:45:00+07:00')).kind, 'current');
});

test('page preserves booking handoff, real API reads, errors and selection identifiers', () => {
  const page = readFileSync(new URL('../pages/court-booking.jsx', import.meta.url), 'utf8');
  const board = readFileSync(new URL('./court-schedule-board.jsx', import.meta.url), 'utf8');
  assert.match(page, /getCourtAvailability\(courtId, date, controller.signal\)/);
  assert.match(page, /navigate\('\/booking-confirm', \{ state:/);
  assert.match(page, /courtId: Number\(courtId\), date, total, selectedSlots/);
  assert.match(board, /getCourts\(/);
  assert.match(board, /getCourtAvailability\(item.id, date, controller.signal\)/);
  assert.match(board, /onToggle\(cell.slot.timeSlotId\)/);
  assert.match(board, /colSpan=\{cell.span\}/);
  assert.doesNotMatch(board, /mock-data|reserveCourt|axiosClient.post/);
  assert.match(board, /row\.error/);
  assert.doesNotMatch(board, /cell\.slot\.price|Number\(.*price/);
});
