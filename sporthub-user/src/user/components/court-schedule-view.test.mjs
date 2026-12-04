import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  scheduleDays,
  scheduleHour,
  selectionRanges,
  isCourtPeak,
  durationStarts,
  playableSelection,
  toggleBookingSlot,
} from './court-schedule-view.mjs';
import {
  buildBookingColumns,
  buildScheduleCells,
  scheduleCellState,
} from '../../admin/components/schedule/schedule-grid-utils.mjs';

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
  assert.equal(
    selectionRanges([
      { startTime: '06:00', endTime: '06:30' },
      { startTime: '05:00', endTime: '05:30' },
      { startTime: '05:30', endTime: '06:00' },
      { startTime: '07:00', endTime: '07:30' },
    ]),
    '05:00–06:30, 07:00–07:30',
  );
  assert.equal(selectionRanges([]), '');
});

test('peak highlighting uses only configured court times, including midnight ranges', () => {
  assert.equal(isCourtPeak({}, { startTime: '18:00:00' }), false);
  const court = { peakStartTime: '17:00:00', peakEndTime: '21:00:00' };
  assert.equal(isCourtPeak(court, { startTime: '17:00:00' }), true);
  assert.equal(isCourtPeak(court, { startTime: '21:00:00' }), false);
  assert.equal(
    isCourtPeak({ peakStartTime: '22:00', peakEndTime: '02:00' }, { startTime: '01:00' }),
    true,
  );
});

test('30 and 90 minute courts share a timeline without catalog placeholders or repeated prices', () => {
  const short = {
    timeSlotId: 1,
    startTime: '15:00',
    endTime: '15:30',
    price: 100000,
    available: true,
  };
  const long = {
    timeSlotId: 2,
    startTime: '15:00',
    endTime: '16:30',
    price: 200000,
    available: true,
  };
  const rows = {
    1: { slots: [short] },
    2: { slots: [long, { ...short, price: null, available: false }] },
  };
  const columns = buildBookingColumns(rows);
  assert.equal(columns.length, 2);
  const cells = buildScheduleCells(columns, rows[2].slots);
  assert.equal(cells.length, 1);
  assert.equal(cells[0].span, 2);
  assert.equal(cells[0].slot, long);
  assert.equal(
    scheduleCellState(
      { status: 'AVAILABLE' },
      cells[0],
      rows[2].slots,
      '2026-11-21',
      Date.parse('2026-11-21T15:45:00+07:00'),
    ).kind,
    'current',
  );
});

test('preset and drag use whole priced slots from one court and stop at an occupied cell', () => {
  const date = '2026-12-03';
  const now = Date.parse(date + 'T05:00:00+07:00');
  const court = { status: 'AVAILABLE' };
  const slots = [
    { timeSlotId: 4, startTime: '06:00:00', endTime: '07:00:00', price: 3000, available: true },
    { timeSlotId: 5, startTime: '07:00:00', endTime: '07:30:00', price: 1500, available: true },
    { timeSlotId: 6, startTime: '07:30:00', endTime: '08:00:00', price: 1500, available: false },
  ];
  const cells = buildScheduleCells(buildBookingColumns({ 1: { slots } }), slots);
  assert.deepEqual(durationStarts(court, cells, 90, date, now).get(0), slots.slice(0, 2));
  assert.equal(durationStarts(court, cells, 120, date, now).size, 0);
  assert.deepEqual(playableSelection(court, cells, 1, 0, date, now), slots.slice(0, 2));
  assert.deepEqual(playableSelection(court, cells, 0, 2, date, now), []);
  assert.deepEqual(toggleBookingSlot([slots[0]], slots[1]), slots.slice(0, 2));
  assert.deepEqual(toggleBookingSlot(slots.slice(0, 2), slots[0]), [slots[1]]);
});
