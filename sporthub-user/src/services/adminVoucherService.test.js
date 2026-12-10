import { expect, it, vi } from 'vitest';
import { voucherBody, voucherForm, voucherMatches, voucherAdminApi } from './adminVoucherService';
vi.mock('axios', () => ({
  default: { create: () => ({ get: vi.fn(), post: vi.fn(), put: vi.fn() }) },
}));
vi.mock('@/config/axiosClient', () => ({ default: { defaults: { baseURL: '/api' } } }));
it('keeps the edit revision and nullable/unlimited terms while mapping a response to form data', () => {
  const value = {
    id: 7,
    code: 'SAVE',
    revision: 'a'.repeat(64),
    name: null,
    description: null,
    discountType: 'FIXED',
    discountValue: 10,
    minOrderAmount: 0,
    maxDiscountAmount: null,
    usageLimit: null,
    perUserLimit: 1,
    startAt: '2030-01-01T10:00:00',
    endAt: '2030-02-01T10:00:00',
  };
  const form = voucherForm(value),
    body = voucherBody(form);
  expect(form.expectedRevision).toBe(value.revision);
  expect(body.usageLimit).toBeNull();
  expect(body.maxDiscountAmount).toBeNull();
  expect(voucherMatches(value, body)).toBe(true);
  expect(voucherMatches(value, { ...body, discountValue: 20 })).toBe(false);
  expect(() => voucherForm({ ...value, revision: null })).toThrow();
});

it('distinguishes voucher wall times during a browser DST transition', () => {
  const saved = { startAt: '2026-03-08T02:30:00' };
  expect(voucherMatches(saved, { startAt: '2026-03-08T02:30' })).toBe(true);
  expect(voucherMatches(saved, { startAt: '2026-03-08T03:30' })).toBe(false);
});
