import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { buildScheduleColumns, scheduleSlotForColumn, scheduleCellState, timelineFocusIndex, formatScheduleDate } from './schedule-grid-utils.mjs';

const short = { timeSlotId: 10, startTime: '15:00:00', endTime: '15:30:00', available: true, price: 130000 };
const long = { timeSlotId: 11, startTime: '15:00:00', endTime: '16:30:00', available: true, price: 150000 };

test('future configured slot displays empty state, not a price or booking status', () => {
  const column = { id: 10, start: 900, end: 930 };
  const state = scheduleCellState({ status: 'AVAILABLE' }, column, [short], '2026-11-20', Date.parse('2026-11-20T14:00:00+07:00'));
  assert.equal(state.kind, 'empty');
  assert.equal(state.price, undefined);
});

test('past and in-progress labels use Vietnam time and exact start/end boundaries', () => {
  const column = { id: 10, start: 900, end: 930 };
  const state = time => scheduleCellState({ status: 'AVAILABLE' }, column, [short], '2026-11-20', Date.parse(time));
  assert.equal(state('2026-11-20T15:00:00+07:00').kind, 'current');
  assert.equal(state('2026-11-20T15:29:59+07:00').kind, 'current');
  assert.equal(state('2026-11-20T15:30:00+07:00').kind, 'past');
});

test('maintenance and inactive courts are closed even when a slot exists', () => {
  for (const status of ['MAINTENANCE', 'INACTIVE', 'UNAVAILABLE']) {
    assert.equal(scheduleCellState({ status }, { id: 10, start: 900, end: 930 }, [short], '2026-11-20').kind, 'closed');
  }
});

test('missing or unavailable base slots are never labeled empty', () => {
  const column = { id: 10, start: 900, end: 930 };
  for (const slots of [[], undefined, [{ ...short, price: null }]]) {
    assert.equal(scheduleCellState({ status: 'AVAILABLE' }, column, slots, '2026-11-20').kind, 'unknown');
  }
  assert.equal(scheduleCellState({ status: 'AVAILABLE' }, column, [{ ...short, available: false }], '2026-11-20').kind, 'booked');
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

test('columns exclude unrelated catalog slots and entries without valid prices', () => {
  assert.deepEqual(buildScheduleColumns({ 1: { slots: [{ ...long, price: null }] }, 2: { error: 'API failed' } }), []);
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
