import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { readFile, mkdir } from 'node:fs/promises';
import { resolve } from 'node:path';

const require = createRequire(import.meta.url);
const modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath);
const { expect } = require(modulePath + '/test');
const session = JSON.parse(
  await readFile(resolve('../sporthub-api/target/j2ee-browser-fixture.json'), 'utf8'),
);
const mysql = process.env.J2EE_BROWSER_DATABASE === 'mysql';
if (mysql)
  assert.match(
    session.database,
    /^jdbc:mysql:\/\/(localhost|127[.]0[.]0[.]1):[0-9]+\/sporthub_j2ee_test_[a-z0-9_]+[?]/,
  );
else assert.equal(session.database, 'jdbc:h2:mem:j2ee_browser');
assert.equal(session.api, 'http://127.0.0.1:18086/api');
const fixture = session.fixture;
const frontend = 'http://127.0.0.1:5173';

test('P1.1 price reconfirmation and lost-response reload recover one pending booking', async () => {
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  const context = await browser.newContext({ viewport: { width: 1365, height: 1000 } });
  await context.addInitScript(
    (token) => localStorage.setItem('accessToken', token),
    fixture.bookerToken,
  );
  const page = await context.newPage();
  const bodies = [];
  let loseNextResponse = false,
    savedId;
  await page.route(session.api + '/bookings', async (route) => {
    bodies.push(route.request().postDataJSON());
    if (!loseNextResponse) return route.continue();
    loseNextResponse = false;
    const response = await route.fetch();
    assert.equal(response.status(), 201);
    savedId = (await response.json()).id;
    await route.abort('failed');
  });
  const updatePrice = async (price) => {
    const response = await fetch(session.api + '/owner/courts/' + fixture.courtId + '/prices', {
      method: 'PUT',
      headers: {
        Authorization: 'Bearer ' + fixture.adminToken,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify([{ timeSlotId: fixture.slotId, price }]),
    });
    assert.equal(response.status, 200);
  };
  try {
    await page.goto(frontend + '/court-booking/' + fixture.courtId);
    await page.getByLabel('Ngày xem lịch', { exact: true }).fill(fixture.date);
    const court = await (await fetch(session.api + '/courts/' + fixture.courtId)).json();
    const slot = page.locator(
      'button.user-court-time-cell[aria-label^=' + JSON.stringify(court.name + ', 18:00') + ']',
    );
    await expect(slot).toBeEnabled();
    await slot.click();
    await page.getByRole('button', { name: /Tiếp tục/ }).click();
    const create = page.getByRole('button', { name: 'Tạo booking và thanh toán', exact: true });
    await expect(create).toBeEnabled();
    await updatePrice(120000);
    await create.click();
    const confirm = page.getByRole('button', { name: 'Xác nhận báo giá mới', exact: true });
    await expect(confirm).toBeVisible();
    assert.equal(bodies.length, 1);
    loseNextResponse = true;
    await confirm.click();
    await expect(page.getByRole('button', { name: 'Thử lại yêu cầu', exact: true })).toBeVisible();
    await page.reload();
    await page.getByRole('button', { name: 'Thử lại yêu cầu', exact: true }).click();
    await expect(page).toHaveURL(new RegExp('payment\\?bookingId=' + savedId));
    assert.equal(bodies.length, 3);
    assert.equal(bodies[0].requestId, bodies[1].requestId);
    assert.notEqual(bodies[0].revision, bodies[1].revision);
    assert.deepEqual(bodies[1], bodies[2]);
    const get = await fetch(session.api + '/bookings/' + savedId, {
      headers: { Authorization: 'Bearer ' + fixture.bookerToken },
    });
    const booking = await get.json();
    assert.equal(booking.status, 'PENDING');
    assert.equal(Number(booking.totalAmount), 120000);
    await page.reload();
    await expect(page.getByRole('button', { name: 'Thanh toán mock', exact: true })).toBeVisible();
    assert.equal(bodies.length, 3);
    await page.setViewportSize({ width: 390, height: 844 });
    assert.equal(
      await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
      false,
    );
    const cancel = await fetch(session.api + '/bookings/' + savedId + '/cancel', {
      method: 'PUT',
      headers: {
        Authorization: 'Bearer ' + fixture.bookerToken,
        'Content-Type': 'application/json',
      },
      body: '{}',
    });
    assert.equal(cancel.status, 200);
  } finally {
    await updatePrice(100000);
    await browser.close();
  }
});

test(
  'J2EE React to real HTTP and isolated ' +
    (mysql ? 'MySQL' : 'H2') +
    ' booking payment refund workflow',
  async () => {
    const browser = await chromium.launch({ channel: 'msedge', headless: true });
    const context = await browser.newContext({ viewport: { width: 1365, height: 1000 } });
    await context.addInitScript(
      (token) => localStorage.setItem('accessToken', token),
      fixture.bookerToken,
    );
    const page = await context.newPage();
    await page.routeWebSocket('ws://localhost:8080/**', (socket) => socket.close());
    const errors = [];
    const writes = [];
    page.on('pageerror', (error) => errors.push(error.message));
    page.on('request', (request) => {
      if (request.url().startsWith(session.api) && request.method() !== 'GET')
        writes.push(request.method() + ' ' + new URL(request.url()).pathname);
    });
    try {
      const code = 'J2EE_' + Date.now();
      const voucherResponse = await fetch(session.api + '/admin/vouchers', {
        method: 'POST',
        headers: {
          Authorization: 'Bearer ' + fixture.adminToken,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          code,
          discountType: 'FIXED',
          discountValue: 10000,
          minOrderAmount: 100000,
          startAt: '2026-01-01T00:00:00',
          endAt: '2030-12-31T23:59:59',
          usageLimit: 2,
          perUserLimit: 1,
        }),
      });
      assert.equal(voucherResponse.status, 201);
      await page.goto(frontend + '/court-booking/' + fixture.courtId);
      await page.getByLabel('Ngày xem lịch', { exact: true }).fill(fixture.date);
      const court = await (await fetch(session.api + '/courts/' + fixture.courtId)).json();
      const slot = page.locator(
        'button.user-court-time-cell[aria-label^=' + JSON.stringify(court.name + ', 18:00') + ']',
      );
      await expect(slot).toBeEnabled();
      await slot.click();
      await page.getByRole('button', { name: /Tiếp tục/ }).click();
      await expect(page).toHaveURL(/booking-confirm/);
      await page.locator('#voucher').fill(code);
      await page.getByRole('button', { name: 'Áp dụng', exact: true }).click();
      await expect(page.getByText('Đã áp dụng ' + code, { exact: true })).toBeVisible();
      await page.getByRole('button', { name: 'Tạo booking và thanh toán', exact: true }).click();
      await expect(page).toHaveURL(/payment\?bookingId=\d+/);
      const id = new URL(page.url()).searchParams.get('bookingId');
      await page.getByRole('button', { name: 'Thanh toán mock', exact: true }).click();
      await expect(
        page.getByText('Booking đã được xác nhận từ API.', { exact: false }),
      ).toBeVisible();
      await page.reload();
      await expect(page.getByRole('button', { name: 'Thanh toán mock', exact: true })).toHaveCount(
        0,
      );
      const get = async (path) => {
        const response = await fetch(session.api + path, {
          headers: { Authorization: 'Bearer ' + fixture.bookerToken },
        });
        assert.equal(response.status, 200);
        return response.json();
      };
      const booking = await get('/bookings/' + id);
      assert.equal(booking.status, 'CONFIRMED');
      assert.equal(Number(booking.totalAmount), 90000);
      assert.equal(
        (await get('/payments/my')).content.filter((payment) => String(payment.bookingId) === id)
          .length,
        1,
      );
      await page.goto(frontend + '/my-bookings');
      await page.getByRole('button', { name: 'Xem mức hoàn và hủy', exact: true }).click();
      await expect(page.getByRole('heading', { name: 'Hủy toàn bộ booking #' + id })).toBeVisible();
      await page.getByRole('button', { name: /Xác nhận hủy/ }).click();
      await expect(page.getByRole('heading', { name: 'Hủy toàn bộ booking #' + id })).toHaveCount(
        0,
      );
      assert.equal((await get('/bookings/' + id)).status, 'CANCELLED');
      assert.equal((await get('/payments/my')).content[0].status, 'REFUNDED');
      await page.goto(frontend + '/payment-history');
      await expect(page.getByText(/REFUNDED/).first()).toBeVisible();
      assert.equal(writes.filter((value) => value === 'POST /api/bookings').length, 1);
      assert.equal(writes.filter((value) => value === 'POST /api/payments').length, 1);
      await mkdir(resolve('../sporthub-api/target/j2ee-browser'), { recursive: true });
      await page.screenshot({
        path: resolve('../sporthub-api/target/j2ee-browser/payment-history-desktop.png'),
        fullPage: true,
      });
      await page.setViewportSize({ width: 390, height: 844 });
      await page.screenshot({
        path: resolve('../sporthub-api/target/j2ee-browser/payment-history-mobile.png'),
        fullPage: true,
      });
      assert.equal(
        await page.evaluate(() => document.documentElement.scrollWidth > window.innerWidth),
        false,
      );
      await page.goto(
        frontend +
          '/review-court/write?bookingId=' +
          session.reviewBookingId +
          '&courtId=' +
          fixture.courtId,
      );
      const form = page.getByRole('region', { name: 'Viết đánh giá', exact: true });
      await form.getByRole('button', { name: '4 sao', exact: true }).click();
      await page
        .locator('#review-comment')
        .fill('J2EE real browser review on isolated ' + (mysql ? 'MySQL' : 'H2'));
      await form.getByRole('button', { name: 'Gửi đánh giá', exact: true }).click();
      await expect(
        page.getByText('Đã gửi đánh giá thành công. Cảm ơn bạn!', { exact: true }),
      ).toBeVisible();
      assert.equal(Number(await get('/courts/' + fixture.courtId + '/rating')), 4);
      assert.equal((await get('/reviews/my')).totalElements, 1);
      assert.equal(writes.filter((value) => value === 'POST /api/reviews').length, 1);
      assert.deepEqual(errors, []);
    } finally {
      await context.close();
      await browser.close();
    }
  },
);
