import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

function harness(fire) {
  const source = readFileSync(new URL('./price-generator.jsx', import.meta.url), 'utf8');
  assert.doesNotMatch(source, /window\.confirm/);
  const submitStart = source.indexOf('  const submit = async');
  const renderStart = source.indexOf('\n  return (', submitStart);
  assert.ok(submitStart >= 0 && renderStart > submitStart);
  const handler = source.slice(submitStart, renderStart);
  const calls = { api: [], busy: [], saving: [], errors: [], generated: 0 };
  const target = {};
  const context = {
    Swal: { fire },
    document: { body: {} },
    submitting: { current: false },
    disabled: false,
    prerequisite: '',
    form: {
      durationMinutes: '30',
      basePrice: '130000',
      peakPrice: '150000',
      dayOfWeek: '',
      peakStartTime: '17:00',
      peakEndTime: '21:00',
      effectiveFrom: '',
      effectiveTo: '',
    },
    courtId: 9,
    courtError: (error) => error.message,
    setSaving: (value) => calls.saving.push(value),
    onBusyChange: (value) => calls.busy.push(value),
    setError: (value) => calls.errors.push(value),
    generateCourtPrices: async (...args) => calls.api.push(args),
    onGenerated: () => calls.generated++,
  };
  const submit = vm.runInNewContext(handler + '\nsubmit;', context);
  const event = { preventDefault() {}, currentTarget: { closest: () => target } };
  return { submit: () => submit(event), calls, target, context };
}

test('SweetAlert confirmation keeps the warning and applies the existing numeric API payload', async () => {
  let options;
  const setup = harness(async (value) => {
    options = value;
    return { isConfirmed: true };
  });
  await setup.submit();
  assert.equal(options.target, setup.target);
  assert.equal(options.icon, 'warning');
  assert.equal(options.showCancelButton, true);
  assert.equal(options.focusCancel, true);
  assert.equal(options.heightAuto, false);
  assert.match(options.text, /form/);
  assert.equal(options.confirmButtonText, 'Áp dụng bảng giá');
  assert.equal(options.cancelButtonText, 'Hủy');
  assert.equal(options.confirmButtonColor, undefined);
  assert.equal(options.cancelButtonColor, undefined);
  assert.equal(setup.calls.api.length, 1);
  const [courtId, payload] = setup.calls.api[0];
  assert.equal(courtId, 9);
  assert.equal(payload.durationMinutes, 30);
  assert.equal(payload.basePrice, 130000);
  assert.equal(payload.peakPrice, 150000);
  assert.equal(payload.dayOfWeek, null);
  assert.equal(payload.peakStartTime, '17:00:00');
  assert.equal(setup.calls.generated, 1);
  assert.deepEqual(setup.calls.busy, [true, false]);
});

test('cancel and dismissal never call the pricing API and release the pending state', async () => {
  for (const result of [{ isConfirmed: false }, { isDismissed: true }]) {
    const setup = harness(async () => result);
    await setup.submit();
    assert.equal(setup.calls.api.length, 0);
    assert.equal(setup.calls.generated, 0);
    assert.equal(setup.context.submitting.current, false);
    assert.deepEqual(setup.calls.saving, [true, false]);
  }
});

test('repeated submits while the confirmation is open do not open another popup or submit prices', async () => {
  let resolve;
  let popups = 0;
  const setup = harness(() => {
    popups++;
    return new Promise((finish) => {
      resolve = finish;
    });
  });
  const pending = setup.submit();
  await setup.submit();
  assert.equal(popups, 1);
  assert.equal(setup.calls.api.length, 0);
  resolve({ isConfirmed: true });
  await pending;
  assert.equal(setup.calls.api.length, 1);
});

test('validation prevents opening a confirmation and API errors preserve error handling', async () => {
  let popups = 0;
  const setup = harness(async () => {
    popups++;
    return { isConfirmed: true };
  });
  setup.context.prerequisite = 'Unsaved schedule';
  await setup.submit();
  assert.equal(popups, 0);
  assert.equal(setup.calls.api.length, 0);
  setup.context.prerequisite = '';
  setup.context.generateCourtPrices = async () => {
    throw new Error('Pricing API failed');
  };
  await setup.submit();
  assert.equal(setup.calls.errors.at(-1), 'Pricing API failed');
  assert.equal(setup.calls.generated, 0);
  assert.equal(setup.context.submitting.current, false);
  assert.equal(setup.calls.busy.at(-1), false);
});
