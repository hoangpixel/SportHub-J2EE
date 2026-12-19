import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import {
  configuredGeneratorPrices,
  courtEditorRates,
  initialGeneratorForm,
} from './price-defaults.mjs';

const date = '2026-11-20';
const court = {
  pricePerHour: 123123123,
  peakPricePerHour: null,
  peakStartTime: '17:00:00',
  peakEndTime: '21:00:00',
};
const prices = [
  {
    status: 'ACTIVE',
    dayOfWeek: null,
    slotStartTime: '05:00:00',
    slotEndTime: '05:30:00',
    price: 130000,
  },
  {
    status: 'ACTIVE',
    dayOfWeek: null,
    slotStartTime: '17:00:00',
    slotEndTime: '17:30:00',
    price: 150000,
  },
];

test('court editor uses saved rates per 30 minutes and leaves mixed rates blank', () => {
  const hourlySlot = { ...prices[0], slotEndTime: '06:00:00', price: 260000 };
  const futureSlot = { ...prices[0], price: 200000, effectiveFrom: '2026-12-01' };
  assert.deepEqual(courtEditorRates(court, [...prices, hourlySlot, futureSlot], date), {
    normal: '130000',
    peak: '150000',
  });
  assert.deepEqual(
    courtEditorRates(court, [...prices, { ...hourlySlot, dayOfWeek: 7, price: 300000 }], date),
    { normal: '', peak: '150000' },
  );
});

test('reopening uses saved 30-minute normal and peak prices, not the unrelated hourly hints or sport duration', () => {
  const form = initialGeneratorForm(court, 90, prices, date);
  assert.equal(form.durationMinutes, '30');
  assert.equal(form.basePrice, '130000');
  assert.equal(form.peakPrice, '150000');
  assert.equal(form.dayOfWeek, '');
  assert.equal(form.peakStartTime, '17:00');
  assert.equal(form.peakEndTime, '21:00');
});

test('no price is fabricated when no saved prices or matching duration/day exist', () => {
  const form = initialGeneratorForm(court, 90, [], date);
  assert.equal(form.durationMinutes, '90');
  assert.equal(form.basePrice, '');
  assert.equal(form.peakPrice, '');
  for (const [duration, day] of [
    [90, ''],
    [30, '1'],
  ]) {
    assert.deepEqual(configuredGeneratorPrices(prices, duration, day, '17:00', '21:00', date), {
      basePrice: '',
      peakPrice: '',
    });
  }
});

test('day groups, effective dates and status are respected without mixing unrelated rows', () => {
  const rows = [
    { ...prices[0], price: 900, status: 'INACTIVE' },
    { ...prices[0], price: 800, effectiveTo: '2026-11-19' },
    { ...prices[0], price: 700, effectiveFrom: '2026-11-21' },
    ...prices,
    { ...prices[0], dayOfWeek: 7, price: 200000 },
  ];
  assert.equal(initialGeneratorForm(court, 90, rows, date).basePrice, '130000');
  assert.equal(
    configuredGeneratorPrices(rows, 30, '7', '17:00', '21:00', date).basePrice,
    '200000',
  );
  assert.equal(initialGeneratorForm(court, 90, [rows.at(-1)], date).dayOfWeek, '7');
});

test('mixed or invalid rates stay blank; zero and decimal values are preserved', () => {
  const mixed = [
    ...prices,
    { ...prices[0], slotStartTime: '06:00:00', slotEndTime: '06:30:00', price: 140000 },
  ];
  assert.deepEqual(configuredGeneratorPrices(mixed, 30, '', '17:00', '21:00', date), {
    basePrice: '',
    peakPrice: '150000',
  });
  for (const value of [null, '', 'invalid', -1]) {
    assert.equal(
      initialGeneratorForm(court, 90, [{ ...prices[0], price: value }], date).basePrice,
      '',
    );
  }
  for (const value of [0, 123.45]) {
    assert.equal(
      initialGeneratorForm(court, 90, [{ ...prices[0], price: value }], date).basePrice,
      String(value),
    );
  }
});

test('peak classification follows the backend start-time rule including boundaries', () => {
  const rows = [
    { ...prices[0], slotStartTime: '16:30:00', slotEndTime: '17:00:00' },
    prices[1],
    { ...prices[0], slotStartTime: '21:00:00', slotEndTime: '21:30:00' },
  ];
  assert.deepEqual(configuredGeneratorPrices(rows, 30, '', '17:00', '21:00', date), {
    basePrice: '130000',
    peakPrice: '150000',
  });
});

test('changing duration reloads saved prices until the user explicitly edits prices', () => {
  const source = readFileSync(new URL('./price-generator.jsx', import.meta.url), 'utf8');
  const handler = source.slice(
    source.indexOf('  const change ='),
    source.indexOf('  const prerequisite ='),
  );
  let form = initialGeneratorForm(court, 90, prices, date);
  const editedPrices = { current: false };
  const change = vm.runInNewContext(handler + '\nchange;', {
    editedPrices,
    configuredGeneratorPrices: (...args) => configuredGeneratorPrices(...args, date),
    savedPrices: prices,
    setForm: (update) => {
      form = update(form);
    },
    setError() {},
  });
  change({ target: { name: 'durationMinutes', value: '90' } });
  assert.equal(form.basePrice, '');
  change({ target: { name: 'durationMinutes', value: '30' } });
  assert.equal(form.basePrice, '130000');
  change({ target: { name: 'basePrice', value: '180000' } });
  change({ target: { name: 'durationMinutes', value: '90' } });
  assert.equal(form.basePrice, '180000');
});
