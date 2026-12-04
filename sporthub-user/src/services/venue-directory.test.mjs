import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fetchActiveSports, venueSummary } from './venue-directory.mjs';

test('sports use every API page, real IDs and only ACTIVE records', async () => {
  const calls = [];
  const signal = new AbortController().signal;
  const sports = await fetchActiveSports(async (params, requestSignal) => {
    assert.equal(requestSignal, signal);
    calls.push(params);
    return {
      data: {
        totalPages: 2,
        content:
          params.page === 0
            ? [{ id: 91, name: 'Sport from API', iconUrl: '/uploads/sport.png', status: 'ACTIVE' }]
            : [
                { id: 92, status: 'INACTIVE' },
                { id: 93, status: 'ACTIVE' },
              ],
      },
    };
  }, signal);
  assert.deepEqual(
    calls.map((params) => params.page),
    [0, 1],
  );
  assert.ok(calls.every((params) => params.size === 100));
  assert.deepEqual(
    sports.map((sport) => sport.id),
    [91, 93],
  );
  assert.equal(sports[0].iconUrl, '/uploads/sport.png');
  assert.equal(sports[0].code, undefined);
});

test('empty sports stay empty; API failures never become sample data', async () => {
  assert.deepEqual(
    await fetchActiveSports(async () => ({ data: { content: [], totalPages: 0 } })),
    [],
  );
  const failure = new Error('API offline');
  await assert.rejects(
    fetchActiveSports(async () => {
      throw failure;
    }),
    (error) => error === failure,
  );
  await assert.rejects(fetchActiveSports(async () => ({ data: [] })));
});

test('sport loading honors cancellation before any API request', async () => {
  const controller = new AbortController();
  controller.abort();
  let calls = 0;
  await assert.rejects(
    fetchActiveSports(async () => {
      calls++;
    }, controller.signal),
    { name: 'AbortError' },
  );
  assert.equal(calls, 0);
});

test('summaries count actual active venues and known cities, not booking availability', () => {
  assert.deepEqual(venueSummary([]), { active: 0, cities: 0 });
  assert.deepEqual(
    venueSummary([
      { id: 1, status: 'ACTIVE', city: 'City A' },
      { id: 2, status: 'ACTIVE', city: ' City A ' },
      { id: 3, status: 'ACTIVE', city: null },
      { id: 4, status: 'INACTIVE', city: 'City B' },
    ]),
    { active: 3, cities: 1 },
  );
});

function directoryHarness(load) {
  const states = [];
  let cleanup;
  const source = readFileSync(new URL('./use-venue-directory.js', import.meta.url), 'utf8')
    .replace(/^import .*;\r?\n/gm, '')
    .replace(/export function /g, 'function ');
  const useDirectory = vm.runInNewContext(source + '\nuseDirectory;', {
    AbortController,
    useState: (initial) => {
      const index = states.length;
      states.push(initial);
      return [
        initial,
        (value) => {
          states[index] = typeof value === 'function' ? value(states[index]) : value;
        },
      ];
    },
    useEffect: (callback) => {
      cleanup = callback();
    },
    venueError: (error) => error.message,
  });
  const resource = useDirectory(load);
  return { resource, states, cleanup: () => cleanup() };
}

test('resource reports real successes, failures, empty states and retry revisions', async () => {
  const data = [{ id: 738 }];
  const success = directoryHarness(async () => data);
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(success.states[0].data, data);
  assert.equal(success.states[0].loading, false);
  const failed = directoryHarness(async () => {
    throw new Error('API offline');
  });
  await new Promise((resolve) => setImmediate(resolve));
  assert.equal(failed.states[0].error, 'API offline');
  assert.equal(failed.states[0].data.length, 0);
  assert.equal(failed.states[0].loading, false);
  failed.resource.retry();
  assert.equal(failed.states[1], 1);
});

test('unmounted resources abort and ignore late successes and errors', async () => {
  for (const rejectLate of [false, true]) {
    let finish;
    let signal;
    const harness = directoryHarness((requestSignal) => {
      signal = requestSignal;
      return new Promise((resolve, reject) => {
        finish = rejectLate ? reject : resolve;
      });
    });
    const initial = harness.states[0];
    harness.cleanup();
    assert.equal(signal.aborted, true);
    finish(rejectLate ? new Error('late error') : [{ id: 738 }]);
    await new Promise((resolve) => setImmediate(resolve));
    assert.equal(harness.states[0], initial);
  }
});

test('home and dashboard never import venue/court/sport fixtures or fabricate venue prices/counts', () => {
  for (const page of ['../user/pages/home.jsx', '../admin/pages/dashboard.jsx']) {
    const source = readFileSync(new URL(page, import.meta.url), 'utf8');
    const imports = [
      ...source.matchAll(/import\s*\{([^}]+)\}\s*from\s*['"]@\/services\/mock-data['"]/g),
    ];
    for (const match of imports)
      assert.doesNotMatch(match[1], /\b(venues|courts|sports|timeSlots)\b/);
    assert.doesNotMatch(source, /venue\.rating|venue\.courtCount|80\.000|350\+|120\+|95\+/);
    assert.match(source, /useVenueDirectory/);
    assert.match(source, /DirectoryStatus/);
  }
});
