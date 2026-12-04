import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  buildScheduleColumns,
  buildBookingColumns,
  buildScheduleCells,
  contiguousSelection,
  bookingSelection,
  scheduleSlotIsPeak,
  scheduleSlotForColumn,
  scheduleCellState,
  timelineFocusIndex,
  formatScheduleDate,
} from './schedule-grid-utils.mjs';

const short = {
  timeSlotId: 10,
  startTime: '15:00:00',
  endTime: '15:30:00',
  available: true,
  price: 130000,
};
const long = {
  timeSlotId: 11,
  startTime: '15:00:00',
  endTime: '16:30:00',
  available: true,
  price: 150000,
};

test('future configured slot displays empty state, not a price or booking status', () => {
  const column = { id: 10, start: 900, end: 930 };
  const state = scheduleCellState(
    { status: 'AVAILABLE' },
    column,
    [short],
    '2026-11-20',
    Date.parse('2026-11-20T14:00:00+07:00'),
  );
  assert.equal(state.kind, 'empty');
  assert.equal(state.price, undefined);
});

test('past and in-progress labels use Vietnam time and exact start/end boundaries', () => {
  const column = { id: 10, start: 900, end: 930 };
  const state = (time) =>
    scheduleCellState({ status: 'AVAILABLE' }, column, [short], '2026-11-20', Date.parse(time));
  assert.equal(state('2026-11-20T15:00:00+07:00').kind, 'current');
  assert.equal(state('2026-11-20T15:29:59+07:00').kind, 'current');
  assert.equal(state('2026-11-20T15:30:00+07:00').kind, 'past');
});

test('maintenance and inactive courts are closed even when a slot exists', () => {
  for (const status of ['MAINTENANCE', 'INACTIVE', 'UNAVAILABLE']) {
    assert.equal(
      scheduleCellState({ status }, { id: 10, start: 900, end: 930 }, [short], '2026-11-20').kind,
      'closed',
    );
  }
});

test('missing or unavailable base slots are never labeled empty', () => {
  const column = { id: 10, start: 900, end: 930 };
  for (const slots of [[], undefined]) {
    assert.equal(
      scheduleCellState({ status: 'AVAILABLE' }, column, slots, '2026-11-20').kind,
      'gap',
    );
  }
  assert.equal(
    scheduleCellState(
      { status: 'AVAILABLE' },
      column,
      [{ ...short, available: false }],
      '2026-11-20',
      0,
    ).kind,
    'booked',
  );
  assert.equal(scheduleCellState({ status: 'AVAILABLE' }, column, [short], '').kind, 'unknown');
});

test('schedule JSX no longer renders currency, slot price or duration in cells or tooltips', () => {
  const source = readFileSync(new URL('./schedule-grid.jsx', import.meta.url), 'utf8');
  assert.doesNotMatch(source, /venueMoney|slot\.price|configured\.price/);
  assert.match(source, /state\.kind === 'empty'/);
  assert.match(source, /data-state=\{state.kind\}/);
});

test('columns keep actual configured slot IDs and durations, including overlapping intervals', () => {
  const rows = { 1: { slots: [short] }, 2: { slots: [long, short] } };
  const columns = buildScheduleColumns(rows);
  assert.deepEqual(columns, [
    { id: 10, start: 900, end: 930 },
    { id: 11, start: 900, end: 990 },
  ]);
  assert.equal(scheduleSlotForColumn(rows[1].slots, columns[0]), short);
  assert.equal(scheduleSlotForColumn(rows[1].slots, columns[1]), undefined);
  assert.equal(scheduleSlotForColumn([long], columns[0]), undefined);
  assert.equal(scheduleSlotForColumn(rows[2].slots, columns[1]), long);
});

test('columns retain unpriced slots so missing configuration can be shown', () => {
  assert.deepEqual(
    buildScheduleColumns({ 1: { slots: [{ ...long, price: null }] }, 2: { error: 'API failed' } }),
    [{ id: 11, start: 900, end: 990 }],
  );
  assert.deepEqual(buildScheduleColumns({}), []);
});

test('timeline focus uses current, next or last configured slot', () => {
  const columns = buildScheduleColumns({ 1: { slots: [short, long] } });
  assert.equal(timelineFocusIndex(columns, 905), 0);
  assert.equal(timelineFocusIndex(columns, 950), 1);
  assert.equal(timelineFocusIndex(columns, 800), 0);
  assert.equal(timelineFocusIndex(columns, 1200), 1);
  assert.equal(timelineFocusIndex([], 1200), 0);
});

test('date display matches NET weekday and Vietnamese date formatting', () => {
  assert.equal(formatScheduleDate('2026-11-20'), 'T6, 20/11/2026');
  assert.equal(formatScheduleDate('2026-11-22'), 'CN, 22/11/2026');
  assert.equal(formatScheduleDate(''), '');
});

test('90-minute and three 30-minute courts share one timeline and preserve original booking slots', () => {
  const shortSlots = [0, 1, 2].map((index) => ({
    timeSlotId: 20 + index,
    startTime: ['15:00:00', '15:30:00', '16:00:00'][index],
    endTime: ['15:30:00', '16:00:00', '16:30:00'][index],
    available: true,
    price: 50000,
  }));
  const columns = buildBookingColumns({ 1: { slots: [long] }, 2: { slots: shortSlots } });
  assert.deepEqual(
    columns.map(({ start, end }) => [start, end]),
    [
      [900, 930],
      [930, 960],
      [960, 990],
    ],
  );
  const longCells = buildScheduleCells(columns, [long]);
  const shortCells = buildScheduleCells(columns, shortSlots);
  assert.equal(longCells.length, 1);
  assert.equal(longCells[0].span, 3);
  assert.equal(longCells[0].slot, long);
  assert.deepEqual(
    shortCells.map((cell) => cell.span),
    [1, 1, 1],
  );
  const court = { status: 'AVAILABLE' };
  const now = Date.parse('2026-11-20T14:00:00+07:00');
  const selectedLong = contiguousSelection(longCells, 0, 0, court, '2026-11-20', now);
  assert.deepEqual(bookingSelection(selectedLong), {
    slots: [long],
    timeSlotIds: [11],
    total: 150000,
  });
  const selectedShort = contiguousSelection(shortCells, 2, 0, court, '2026-11-20', now);
  assert.deepEqual(bookingSelection(selectedShort).timeSlotIds, [20, 21, 22]);
  assert.equal(bookingSelection(selectedShort).total, 150000);
  const clipped = buildScheduleCells(columns.slice(1), [
    long,
    ...shortSlots.map((slot) => ({ ...slot, price: null })),
  ]);
  assert.equal(clipped[0].slot, long);
  assert.equal(clipped[0].span, 2);
  assert.equal(timelineFocusIndex(columns, 950), 1);
});

test('row gaps, missing prices and occupied slots are independent of other courts', () => {
  const columns = buildBookingColumns({ 1: { slots: [long] }, 2: { slots: [short] } });
  const gap = buildScheduleCells(columns, [short]).at(-1);
  const court = { status: 'AVAILABLE' };
  assert.equal(scheduleCellState(court, gap, [short], '2026-11-20').kind, 'gap');
  const unpriced = buildScheduleCells(columns, [{ ...long, price: null }])[0];
  assert.equal(scheduleCellState(court, unpriced, [], '2026-11-20').kind, 'unpriced');
  const occupied = buildScheduleCells(columns, [{ ...long, available: false }]);
  assert.deepEqual(contiguousSelection(occupied, 0, 0, court, '2026-11-20', 0), []);
  assert.equal(scheduleCellState(court, occupied[0], [], '2026-11-20', 0).kind, 'booked');
});

test('peak and temporal states follow the original court slot boundaries', () => {
  const column = { slot: long };
  const court = { status: 'AVAILABLE', peakStartTime: '15:30', peakEndTime: '17:00' };
  assert.equal(scheduleSlotIsPeak(court, long), false);
  assert.equal(scheduleSlotIsPeak({ ...court, peakStartTime: '15:00' }, long), true);
  const current = Date.parse('2026-11-20T16:00:00+07:00');
  assert.equal(scheduleCellState(court, column, [], '2026-11-20', current).kind, 'current');
  assert.equal(
    scheduleCellState(court, { slot: { ...long, available: false } }, [], '2026-11-20', current)
      .label,
    'Đang sử dụng',
  );
  assert.equal(
    scheduleCellState(court, column, [], '2026-11-20', current + 30 * 60000).kind,
    'past',
  );
});
