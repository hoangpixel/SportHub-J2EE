import test from 'node:test';
import assert from 'node:assert/strict';
import { generationError, slotRate, setScheduleDaysActive } from './schedule-utils.mjs';

test('selecting all enables every weekday without changing hours or the saved schedule', () => {
  const schedule = Array.from({ length: 7 }, (_, index) =>
    Object.freeze({
      dayOfWeek: index + 1,
      isActive: index === 2,
      openTime: '05:00',
      closeTime: '23:00',
    }),
  );
  const selected = setScheduleDaysActive(Object.freeze(schedule), true);
  assert.equal(selected.length, 7);
  assert.ok(selected.every((day) => day.isActive));
  selected.forEach((day, index) => {
    assert.deepEqual(day, { ...schedule[index], isActive: true });
    assert.notEqual(day, schedule[index]);
  });
  assert.equal(schedule.filter((day) => day.isActive).length, 1);
});

test('deselecting all disables every weekday and preserves individually edited hours', () => {
  const schedule = Array.from({ length: 7 }, (_, index) => ({
    dayOfWeek: index + 1,
    isActive: true,
    openTime: index === 4 ? '08:00' : '05:00',
    closeTime: '23:00',
  }));
  const cleared = setScheduleDaysActive(schedule, false);
  assert.ok(cleared.every((day) => !day.isActive));
  cleared.forEach((day, index) => assert.deepEqual(day, { ...schedule[index], isActive: false }));
  assert.deepEqual(setScheduleDaysActive(cleared, true), schedule);
  assert.deepEqual(setScheduleDaysActive([], true), []);
});

test('hourly prices scale by duration and preserve missing and zero values', () => {
  assert.equal(slotRate(100000, 30), '50000.00');
  assert.equal(slotRate(150000, 90), '225000.00');
  assert.equal(slotRate(0, 60), '0.00');
  assert.equal(slotRate(null, 60), '');
});

test('generation requires saved active matching days and sufficient duration', () => {
  const schedule = [{ dayOfWeek: 1, isActive: true, openTime: '07:00', closeTime: '08:00' }];
  assert.equal(generationError(schedule, false, '', 30), '');
  assert.equal(generationError(schedule, false, '1', 60), '');
  assert.ok(generationError(schedule, true, '', 30).includes('chưa lưu'));
  assert.ok(generationError(schedule, false, '2', 30).includes('Chưa có lịch'));
  assert.ok(generationError(schedule, false, '', 90).includes('không đủ'));
  assert.ok(generationError(schedule, false, '', 0).includes('số nguyên'));
  assert.ok(generationError([{ ...schedule[0], isActive: false }], false, '', 30));
});
