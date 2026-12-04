import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir } from 'node:fs/promises';
import { resolve } from 'node:path';
const require = createRequire(import.meta.url);
const modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath);
const { expect } = require(modulePath + '/test');
const base = process.env.REFUND_FRONTEND_URL || 'http://127.0.0.1:5173';
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname));
const token =
  'eyJhbGciOiJIUzI1NiJ9.' +
  Buffer.from(JSON.stringify({ sub: 'refund-user', roles: ['ROLE_USER'] })).toString('base64url') +
  '.test';
const booking = {
  id: 81,
  userId: 12,
  status: 'CONFIRMED',
  bookingCode: 'REFUND-A-FIXTURE',
  bookingDate: '2026-11-11',
  details: [
    {
      courtId: 31,
      courtName: 'Refund test court',
      timeSlotId: 1,
      startTime: '18:00:00',
      endTime: '19:00:00',
    },
  ],
  totalAmount: 90000,
};
const quote = {
  bookingId: 81,
  evaluatedAt: '2026-11-11T16:20:00',
  startsAt: '2026-11-11T18:00:00',
  paidAt: '2026-11-11T16:00:00',
  freeCancellationUntil: '2026-11-11T16:20:00',
  policyVersion: 'A-20261110',
  timeZone: 'Asia/Ho_Chi_Minh',
  paidAmount: 90000,
  refundPercentage: 100,
  refundAmount: 90000,
  retainedAmount: 0,
  cancellationEnabled: true,
};
const paged = (rows) => ({ content: rows, last: true, number: 0, totalElements: rows.length });
const preview = (page) => page.getByRole('button', { name: 'Xem mức hoàn và hủy', exact: true });
const confirm = (page) => page.getByRole('button', { name: 'Xác nhận hủy booking', exact: true });

test('Refund Policy A browser fixtures', async (t) => {
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  async function scenario(name, options, run) {
    await t.test(name, async () => {
      const context = await browser.newContext({
        viewport: { width: options.mobile ? 390 : 1365, height: 1000 },
      });
      await context.addInitScript((value) => localStorage.setItem('accessToken', value), token);
      const page = await context.newPage();
      const errors = [];
      const calls = [];
      let quotes = 0,
        saved = false;
      page.on('pageerror', (e) => errors.push(e.message));
      await page.route('**/api/**', async (route) => {
        if (!['localhost', '127.0.0.1'].includes(new URL(route.request().url()).hostname))
          return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });

        const req = route.request(),
          path = new URL(req.url()).pathname.replace('/api', '');
        calls.push({ path, method: req.method(), body: req.postDataJSON() });
        const json = (data, status = 200) =>
          route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(data) });
        if (path === '/users/me')
          return json({ id: 12, username: 'refund-user', roles: [], permissions: [] });
        if (path === '/reviews/my') return json(paged([]));
        if (path === '/bookings/my')
          return json(
            paged([
              {
                ...booking,
                ...options.booking,
                status: saved ? 'CANCELLED' : options.booking?.status || 'CONFIRMED',
              },
            ]),
          );
        if (path.endsWith('/cancellation-quote')) {
          quotes++;
          if (options.quoteError) return json({ message: 'Quote unavailable' }, options.quoteError);
          if (options.preflightNetwork && quotes > 1) return route.abort('failed');
          return json({ ...quote, ...options.quote, ...(quotes > 1 ? options.nextQuote : {}) });
        }
        if (path === '/bookings/81/cancel' && req.method() === 'PUT') {
          if (options.lostResponse) {
            saved = true;
            return route.abort('failed');
          }
          if (options.mutationError)
            return json({ message: 'Server rejected cancellation' }, options.mutationError);
          await new Promise((done) => setTimeout(done, 150));
          saved = true;
          return json({ ...booking, status: 'CANCELLED' });
        }
        throw new Error('Unexpected API request ' + req.method() + ' ' + path);
      });
      try {
        await page.goto(base + '/my-bookings');
        await expect(preview(page)).toBeVisible();
        await run({ page, calls });
        assert.deepEqual(errors, []);
      } finally {
        await context.close();
      }
    });
  }
  try {
    await scenario(
      'paid quote renders server timestamps, free deadline, rate and policy on mobile',
      { mobile: true },
      async ({ page }) => {
        await preview(page).click();
        await expect(confirm(page)).toBeEnabled();
        await expect(page.getByText(/Thanh toán thành công:/)).toContainText('2026-11-11 16:20:00');
        await expect(page.getByText(/Báo giá lúc/)).toContainText('Asia/Ho_Chi_Minh');
        await expect(page.getByText(/Chính sách A-20261110/)).toBeVisible();
        assert.equal(
          await page.evaluate(() => document.documentElement.scrollWidth > innerWidth),
          false,
        );
        const output = resolve('../sporthub-api/target/prompt12');
        await mkdir(output, { recursive: true });
        await page.screenshot({ path: resolve(output, 'refund-quote-mobile.png'), fullPage: true });
      },
    );
    await scenario(
      'latest quote changes amount: first confirm sends no PUT, second confirms new amount',
      { nextQuote: { refundPercentage: 90, refundAmount: 81000, retainedAmount: 9000 } },
      async ({ page, calls }) => {
        await preview(page).click();
        await confirm(page).click();
        await expect(page.getByRole('alert')).toContainText('Mức hoàn đã thay đổi');
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 0);
        await confirm(page).click();
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
        assert.deepEqual(calls.find((c) => c.method === 'PUT').body, {
          expectedRefundAmount: 81000,
        });
        await page.reload();
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
      },
    );
    await scenario(
      'double click sends one PUT with actual after-voucher amount',
      {},
      async ({ page, calls }) => {
        await preview(page).click();
        await expect(confirm(page)).toBeEnabled();
        await confirm(page).evaluate((button) => {
          button.click();
          button.click();
        });
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
        assert.deepEqual(calls.find((c) => c.method === 'PUT').body, {
          expectedRefundAmount: 90000,
        });
      },
    );
    await scenario(
      'server boundary conflict requires a new preview and confirmation',
      { mutationError: 409 },
      async ({ page, calls }) => {
        await preview(page).click();
        await confirm(page).click();
        await expect(page.getByRole('alert')).toContainText('mức hoàn đã thay đổi');
        await expect(confirm(page)).toHaveCount(0);
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
      },
    );
    for (const status of [403, 404, 500])
      await scenario(
        'mutation ' + status + ' reloads GET without blind retry',
        { mutationError: status },
        async ({ page, calls }) => {
          await preview(page).click();
          await confirm(page).click();
          await expect(page.getByRole('alert')).toContainText('tải lại trạng thái');
          await expect(confirm(page)).toHaveCount(0);
          assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
          assert.ok(calls.filter((c) => c.path === '/bookings/my').length >= 2);
        },
      );
    await scenario(
      'lost response after commit reads saved state and never repeats PUT',
      { lostResponse: true },
      async ({ page, calls }) => {
        await preview(page).click();
        await confirm(page).click();
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
        await expect(page.getByRole('alert')).toContainText('Chưa xác định kết quả');
        await page.reload();
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'network loss during latest quote issues no mutation',
      { preflightNetwork: true },
      async ({ page, calls }) => {
        await preview(page).click();
        await confirm(page).click();
        await expect(page.getByRole('alert')).toBeVisible();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 0);
      },
    );
    await scenario(
      'unpaid active hold cancels for zero and shows no paidAt claim',
      {
        booking: { status: 'PENDING' },
        quote: {
          paidAt: null,
          freeCancellationUntil: null,
          paidAmount: 0,
          refundPercentage: 0,
          refundAmount: 0,
          retainedAmount: 0,
        },
      },
      async ({ page, calls }) => {
        await preview(page).click();
        await expect(page.getByText(/Thanh toán thành công:/)).toHaveCount(0);
        await confirm(page).click();
        await expect(page.getByText('Đã hủy', { exact: true })).toBeVisible();
        assert.deepEqual(calls.find((c) => c.method === 'PUT').body, { expectedRefundAmount: 0 });
      },
    );
    await scenario(
      'provider disabled quote cannot submit',
      { quote: { cancellationEnabled: false } },
      async ({ page, calls }) => {
        await preview(page).click();
        await expect(confirm(page)).toBeDisabled();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 0);
      },
    );
    await scenario(
      'expired session on quote follows existing login redirect',
      { quoteError: 401 },
      async ({ page, calls }) => {
        await preview(page).click();
        await expect(page).toHaveURL(/\/login$/);
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 0);
      },
    );
  } finally {
    await browser.close();
  }
});
