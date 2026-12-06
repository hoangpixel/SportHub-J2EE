import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { summarizeConfiguredPrices } from './price-defaults.mjs';

const date = '2026-11-20';
const court = {
  pricePerHour: 123123123,
  peakPricePerHour: null,
  peakStartTime: '17:00:00',
  peakEndTime: '21:00:00',
};
const row = {
  status: 'ACTIVE',
  dayOfWeek: null,
  price: 130000,
  slotStartTime: '05:00:00',
  slotEndTime: '05:30:00',
};

test('court list uses actual slot prices and duration independently of hourly hints', () => {
  assert.deepEqual(
    summarizeConfiguredPrices(
      [row, { ...row, slotStartTime: '17:00:00', slotEndTime: '17:30:00', price: 150000 }],
      court,
      date,
    ),
    {
      normal: [{ duration: 30, min: 130000, max: 130000 }],
      peak: [{ duration: 30, min: 150000, max: 150000 }],
    },
  );
});

test('multiple day rates become ranges and different slot durations remain separate', () => {
  assert.deepEqual(
    summarizeConfiguredPrices(
      [
        row,
        { ...row, dayOfWeek: 7, price: 170000 },
        { ...row, slotEndTime: '06:00:00', price: 220000 },
      ],
      court,
      date,
    ),
    {
      normal: [
        { duration: 30, min: 130000, max: 170000 },
        { duration: 60, min: 220000, max: 220000 },
      ],
      peak: [],
    },
  );
});

test('empty, expired, future, inactive and malformed prices never fall back to court hints', () => {
  const rows = [
    { ...row, status: 'INACTIVE' },
    { ...row, effectiveTo: '2026-11-19' },
    { ...row, effectiveFrom: '2026-11-21' },
    { ...row, price: null },
    { ...row, price: '' },
    { ...row, price: -1 },
    { ...row, slotEndTime: null },
    { ...row, price: 'invalid' },
  ];
  assert.deepEqual(summarizeConfiguredPrices(rows, court, date), { normal: [], peak: [] });
  assert.deepEqual(summarizeConfiguredPrices([], court, date), { normal: [], peak: [] });
});

test('zero prices, date boundaries and the end of peak time are handled correctly', () => {
  assert.deepEqual(
    summarizeConfiguredPrices(
      [
        {
          ...row,
          slotStartTime: '21:00:00',
          slotEndTime: '21:30:00',
          price: 0,
          effectiveFrom: date,
          effectiveTo: date,
        },
      ],
      court,
      date,
    ),
    { normal: [{ duration: 30, min: 0, max: 0 }], peak: [] },
  );
});

test('venue table reads loaded prices and refreshes them after saving without remounting the dialog', () => {
  const source = readFileSync(new URL('../../pages/venue-detail.jsx', import.meta.url), 'utf8');
  assert.doesNotMatch(source, /venueMoney\(court\.(pricePerHour|peakPricePerHour)\)/);
  assert.match(
    source,
    /<CourtPriceSummary\s+prices=\{pricesByCourt\[court\.id\]\}\s+court=\{court\}\s+kind="normal"\s*\/>/,
  );
  assert.match(
    source,
    /<CourtPriceSummary\s+prices=\{pricesByCourt\[court\.id\]\}\s+court=\{court\}\s+kind="peak"\s*\/>/,
  );
  assert.match(source, /await getCourtPrices\(court\.id, controller\.signal\)/);
  const courtLoad = source.match(/useEffect\(\(\) => \{(?:(?!useEffect\()[\s\S])*?await getCourtPrices\(court\.id, controller\.signal\)[\s\S]*?return \(\) => controller\.abort\(\);\s*\},\s*\[([^\]]+)\]\);/);
  assert.ok(courtLoad, 'The price read is scoped to the court loading effect');
  for (const dependency of ['id', 'page', 'revision', 'courtRevision']) {
    assert.ok(courtLoad[1].split(',').map((item) => item.trim()).includes(dependency), dependency);
  }
  assert.match(
    source,
    /<CourtConfigurationDialog\s+court=\{configuration\}[\s\S]*?onSaved=\{\(\) => setCourtRevision\(\(value\) => value \+ 1\)\}\s*\/>/,
  );
  const configuration = source.match(/<CourtConfigurationDialog\b[\s\S]*?\/>/)[0];
  assert.doesNotMatch(configuration, /\bkey=/);
});
