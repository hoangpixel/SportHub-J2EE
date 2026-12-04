import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const require = createRequire(import.meta.url);
const modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath);
const { expect } = require(modulePath + '/test');
const base = process.env.BOOKING_FRONTEND_URL || 'http://127.0.0.1:5173';
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname));
const output = resolve('../sporthub-api/target/f01-a01');
const profile = (role = 'OWNER', permissions) => ({
  id: 12,
  username: 'booking-operator',
  roles: [role],
  permissions:
    permissions ||
    (role === 'OWNER' ? ['VIEW_OWNER_BOOKINGS', 'MANAGE_BOOKINGS'] : ['MANAGE_BOOKINGS']),
});
const jwt = (value) =>
  'eyJhbGciOiJIUzI1NiJ9.' +
  Buffer.from(
    JSON.stringify({
      sub: value.username,
      roles: value.roles.map((role) => 'ROLE_' + role),
      permissions: value.permissions,
    }),
  ).toString('base64url') +
  '.test';
const date = (offset) => new Date(Date.now() + offset * 86400000).toISOString().slice(0, 10);
const fixture = {
  id: 71,
  bookingCode: 'TEST-OWNER-BOOKING',
  userId: 42,
  bookingDate: date(-2),
  bookingType: 'PRIVATE',
  status: 'CONFIRMED',
  subtotal: 200000,
  discountAmount: 50000,
  totalAmount: 150000,
  voucherCode: 'TEST50',
  createdAt: date(-3) + 'T12:00:00',
  details: [
    {
      courtId: 31,
      courtName: 'Test court',
      timeSlotId: 1,
      startTime: '18:00:00',
      endTime: '19:00:00',
      unitPrice: 100000,
    },
    {
      courtId: 31,
      courtName: 'Test court',
      timeSlotId: 2,
      startTime: '20:00:00',
      endTime: '21:00:00',
      unitPrice: 100000,
    },
  ],
  note: 'Actual DTO note',
};
const paged = (content, number = 0, totalPages = 1) => ({
  content,
  number,
  last: number + 1 >= totalPages,
  totalPages,
  totalElements: content.length,
});
const sheet = (page) => page.getByRole('dialog', { name: /^Chi tiết booking/ });
const confirm = (page) => page.getByRole('dialog', { name: /^Xác nhận/ });
const completeButton = (page) =>
  sheet(page).getByRole('button', { name: 'Hoàn tất booking', exact: true });
const cancelButton = (page) =>
  sheet(page).getByRole('button', { name: 'Hủy phía sân', exact: true });
const verifyButton = (page) =>
  sheet(page).getByRole('button', { name: 'Kiểm tra lại trạng thái', exact: true });
async function open(page, code = fixture.bookingCode) {
  await page.getByRole('button', { name: 'Xem booking ' + code, exact: true }).click();
  await expect(sheet(page).getByRole('status')).toHaveCount(0);
}

test('Booking Management browser fixtures', async (t) => {
  const browser = await chromium.launch({
    channel: process.env.BOOKING_BROWSER_CHANNEL || 'msedge',
    headless: true,
  });
  await mkdir(output, { recursive: true });
  async function scenario(name, options, run) {
    await t.test(name, async () => {
      const currentProfile = options.profile || profile(options.role);
      const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 },
        timezoneId: 'America/Los_Angeles',
      });
      if (!options.guest)
        await context.addInitScript(
          (token) => localStorage.setItem('accessToken', token),
          jwt(options.claims || currentProfile),
        );
      const page = await context.newPage();
      const calls = [];
      const errors = [];
      let saved = { ...fixture, ...options.booking };
      page.on('pageerror', (error) => errors.push(error.message));
      await page.route('**/api/**', async (route) => {
        if (!['localhost', '127.0.0.1'].includes(new URL(route.request().url()).hostname))
          return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });

        const request = route.request();
        const url = new URL(request.url());
        const path = url.pathname.replace('/api', '');
        calls.push({
          method: request.method(),
          path,
          params: Object.fromEntries(url.searchParams),
          body: request.postDataJSON(),
        });
        const json = (value, status = 200) =>
          route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(value) });
        const handled = await options.route?.({
          route,
          request,
          path,
          url,
          json,
          saved,
          setSaved: (value) => {
            saved = value;
          },
        });
        if (handled === true) return;
        if (path === '/users/me') return json(currentProfile);
        if (['/owner/bookings', '/admin/bookings'].includes(path))
          return json(paged(options.rows || [saved]));
        if (path === '/bookings/71') return json(saved);
        if (path === '/bookings/71/complete') {
          saved = { ...saved, status: 'COMPLETED' };
          return json(saved);
        }
        if (path === '/owner/bookings/71/cancel') {
          saved = {
            ...saved,
            status: 'CANCELLED',
            cancellationSource: 'COURT',
            cancellationReason: request.postDataJSON().reason.trim(),
            cancelledBy: 12,
            cancelledAt: date(0) + 'T12:00:00',
          };
          return json(saved);
        }
        throw new Error('Unexpected request ' + request.method() + ' ' + path);
      });
      try {
        await run({ page, calls });
        assert.deepEqual(errors, [], 'No render errors');
      } finally {
        await context.close();
      }
    });
  }
  try {
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        role + ' uses correct endpoint, page/size and real fields',
        { role },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/bookings/operations');
          await expect(
            page.getByRole('button', { name: 'Xem booking ' + fixture.bookingCode }),
          ).toBeVisible();
          const listCalls = calls.filter((call) =>
            ['/owner/bookings', '/admin/bookings'].includes(call.path),
          );
          assert.ok(listCalls.length > 0);
          assert.ok(
            listCalls.every(
              (call) =>
                call.path === '/' + role.toLowerCase() + '/bookings' &&
                call.params.page === '0' &&
                call.params.size === '10',
            ),
          );
          await open(page);
          await expect(sheet(page).getByText('150.000đ', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('200.000đ', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('50.000đ', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('Slot #1', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('Slot #2', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText(/chưa có trạng thái payment/)).toBeVisible();
          await expect(sheet(page).getByText('Actual DTO note')).toBeVisible();
        },
      );
    await scenario(
      'Staff never calls Owner/Admin booking or mutation API',
      { role: 'STAFF' },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
        await expect(page.getByRole('table')).toHaveCount(0);
      },
    );
    await scenario(
      'stale Admin JWT cannot override current Staff profile',
      { profile: profile('STAFF'), claims: profile('ADMIN') },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
      },
    );
    await scenario(
      'Owner missing list permission is denied without API fallback',
      { profile: profile('OWNER', ['MANAGE_BOOKINGS']) },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('alert')).toContainText('chưa có vai trò');
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
      },
    );
    await scenario(
      'Admin missing MANAGE cannot fall back to Owner endpoint',
      { profile: { ...profile('ADMIN', ['VIEW_OWNER_BOOKINGS']), roles: ['ADMIN', 'OWNER'] } },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('alert')).toBeVisible();
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
      },
    );
    await scenario(
      'read-only Owner can list/detail but not mutate',
      { profile: profile('OWNER', ['VIEW_OWNER_BOOKINGS']) },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await expect(completeButton(page)).toBeDisabled();
        await expect(cancelButton(page)).toBeDisabled();
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 0);
      },
    );
    await scenario('User route access denied', { role: 'USER' }, async ({ page, calls }) => {
      await page.goto(base + '/admin/bookings/operations');
      await expect(page).toHaveURL(base + '/');
      assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
    });
    await scenario('guest must log in', { guest: true }, async ({ page, calls }) => {
      await page.goto(base + '/admin/bookings/operations');
      await expect(page).toHaveURL(base + '/login');
      assert.equal(calls.length, 0);
    });
    await scenario(
      'status mapping includes EXPIRED; search/filter limited to current page',
      {
        rows: Object.keys({ PENDING: 1, EXPIRED: 1, CONFIRMED: 1, COMPLETED: 1, CANCELLED: 1 }).map(
          (status, index) => ({
            ...fixture,
            id: 71 + index,
            bookingCode: status + '-CODE',
            status,
          }),
        ),
      },
      async ({ page }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('button', { name: 'Xem booking EXPIRED-CODE' })).toBeVisible();
        await page.getByRole('tab', { name: /Hết hạn/ }).click();
        await expect(page.getByRole('button', { name: /^Xem booking/ })).toHaveCount(1);
        await page.getByRole('tab', { name: /Tất cả/ }).click();
        await page.getByRole('textbox', { name: 'Tìm phiếu đặt' }).fill('CANCELLED-CODE');
        await expect(page.getByRole('button', { name: /^Xem booking/ })).toHaveCount(1);
        await expect(page.getByText(/chỉ áp dụng cho trang hiện tại/)).toBeVisible();
        await expect(
          page.getByRole('button', { name: /Check-in|Tạo phiếu|Xác nhận phiếu|Xuất Excel/ }),
        ).toHaveCount(0);
      },
    );
    await scenario(
      'server pagination fetches next page without fake global filtering',
      {
        route: async ({ path, url, json }) => {
          if (path === '/owner/bookings') {
            const number = Number(url.searchParams.get('page'));
            await json(paged([{ ...fixture, bookingCode: 'PAGE-' + number }], number, 2));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/bookings/operations');
        await page.getByRole('button', { name: 'Trang sau' }).click();
        await expect(page.getByRole('button', { name: 'Xem booking PAGE-1' })).toBeVisible();
        await expect(page.getByRole('button', { name: 'Trang sau' })).toBeDisabled();
        await page.getByRole('button', { name: 'Trang trước' }).click();
        await expect(page.getByRole('button', { name: 'Xem booking PAGE-0' })).toBeVisible();
      },
    );
    await scenario('empty list is distinct from API error', { rows: [] }, async ({ page }) => {
      await page.goto(base + '/admin/bookings/operations');
      await expect(page.getByText('Chưa có booking trong trang/phạm vi này.')).toBeVisible();
      await expect(page.getByRole('alert')).toHaveCount(0);
    });
    for (const status of [401, 403, 404, 503])
      await scenario(
        'list HTTP ' + status + ' shows no fake data',
        {
          route: async ({ path, json }) => {
            if (path === '/owner/bookings') {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + '/admin/bookings/operations');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByRole('button', { name: /^Xem booking/ })).toHaveCount(0);
          if (status === 401)
            await expect(page.getByRole('link', { name: 'Đăng nhập lại' })).toBeVisible();
        },
      );
    await scenario(
      'detail 403 never displays payload or allows mutations',
      {
        route: async ({ path, json }) => {
          if (path === '/bookings/71') {
            await json({ bookingCode: 'FOREIGN-PRIVATE' }, 403);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/bookings/operations');
        await page.getByRole('button', { name: 'Xem booking ' + fixture.bookingCode }).click();
        await expect(sheet(page).getByRole('alert')).toBeVisible();
        await expect(sheet(page).getByText('FOREIGN-PRIVATE')).toHaveCount(0);
        await expect(completeButton(page)).toHaveCount(0);
      },
    );
    for (const status of ['PENDING', 'EXPIRED', 'COMPLETED', 'CANCELLED'])
      await scenario(
        'cannot complete booking in ' + status,
        { booking: { status } },
        async ({ page }) => {
          await page.goto(base + '/admin/bookings/operations');
          await open(page);
          await expect(completeButton(page)).toBeDisabled();
        },
      );
    await scenario(
      'cannot complete before final noncontiguous slot end; UTC+07 independent of browser zone',
      { booking: { bookingDate: date(2) } },
      async ({ page }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await expect(completeButton(page)).toBeDisabled();
        await expect(cancelButton(page)).toBeEnabled();
      },
    );
    await scenario(
      'complete confirmation does not mutate until confirmed; double click sends one PUT; reload persists',
      {
        route: async ({ path }) => {
          if (path.endsWith('/complete')) await new Promise((done) => setTimeout(done, 400));
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await completeButton(page).click();
        await expect(confirm(page)).toBeVisible();
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 0);
        await confirm(page).getByRole('button', { name: 'Quay lại' }).click();
        await completeButton(page).click();
        await confirm(page)
          .getByRole('button', { name: 'Xác nhận lưu' })
          .evaluate((button) => {
            button.click();
            button.click();
          });
        await expect(confirm(page).getByRole('button', { name: 'Đang lưu...' })).toBeDisabled();
        await expect(sheet(page).getByRole('status')).toContainText(
          'đã lưu trên server: COMPLETED',
        );
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 1);
        assert.ok(calls.filter((call) => call.path === '/bookings/71').length >= 2);
        await page.reload();
        await open(page);
        await expect(sheet(page).getByText('Hoàn thành · COMPLETED')).toBeVisible();
      },
    );
    await scenario(
      'cancel reason required/max500, correct body, audit reread and reload',
      { booking: { bookingDate: date(2) } },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await cancelButton(page).click();
        const input = confirm(page).getByRole('textbox', { name: 'Lý do hủy (bắt buộc)' });
        const save = confirm(page).getByRole('button', { name: 'Xác nhận lưu' });
        await expect(save).toBeDisabled();
        await input.fill('   ');
        await expect(save).toBeDisabled();
        await input.fill('r'.repeat(501));
        assert.equal((await input.inputValue()).length, 500);
        await save.click();
        await expect(sheet(page).getByRole('status')).toContainText(
          'đã lưu trên server: CANCELLED',
        );
        const put = calls.find((call) => call.method === 'PUT');
        assert.equal(put.path, '/owner/bookings/71/cancel');
        assert.deepEqual(Object.keys(put.body), ['reason']);
        assert.equal(put.body.reason.length, 500);
        await page.reload();
        await open(page);
        await expect(
          sheet(page).getByRole('region', { name: 'Thông tin hủy' }).getByText('r'.repeat(500)),
        ).toBeVisible();
      },
    );
    for (const status of [400, 401, 403, 404, 409])
      await scenario(
        'mutation HTTP ' + status + ' locks retry until server recheck',
        {
          route: async ({ path, json }) => {
            if (path.endsWith('/complete')) {
              await json(
                { message: 'Cannot complete', errors: { payment: 'Completed payment required' } },
                status,
              );
              return true;
            }
          },
        },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/bookings/operations');
          await open(page);
          await completeButton(page).click();
          await confirm(page).getByRole('button', { name: 'Xác nhận lưu' }).click();
          await expect(sheet(page).getByRole('alert')).toBeVisible();
          if (await completeButton(page).count()) await expect(completeButton(page)).toBeDisabled();
          await verifyButton(page).click();
          await expect(completeButton(page)).toBeEnabled();
          assert.equal(calls.filter((call) => call.method === 'PUT').length, 1);
        },
      );
    await scenario(
      'unpaid or concurrently changed booking is not completed on 409',
      {
        route: async ({ path, json, saved, setSaved }) => {
          if (path.endsWith('/complete')) {
            setSaved({ ...saved, status: 'CANCELLED' });
            await json({}, 409);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await completeButton(page).click();
        await confirm(page).getByRole('button', { name: 'Xác nhận lưu' }).click();
        await expect(sheet(page).getByRole('alert')).toBeVisible();
        await verifyButton(page).click();
        await expect(sheet(page).getByText('Đã hủy · CANCELLED')).toBeVisible();
        await expect(completeButton(page)).toBeDisabled();
      },
    );
    await scenario(
      'lost mutation response after commit requires fresh GET, never blind retry',
      {
        route: async ({ path, route, saved, setSaved }) => {
          if (path.endsWith('/complete')) {
            setSaved({ ...saved, status: 'COMPLETED' });
            await route.abort('failed');
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await completeButton(page).click();
        await confirm(page).getByRole('button', { name: 'Xác nhận lưu' }).click();
        await expect(sheet(page).getByRole('alert')).toContainText('Mất kết nối');
        await expect(completeButton(page)).toBeDisabled();
        await verifyButton(page).click();
        await expect(sheet(page).getByText('Hoàn thành · COMPLETED')).toBeVisible();
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'actual axios timeout does not repeat mutation',
      {
        route: async ({ path, route }) => {
          if (path.endsWith('/complete')) {
            await new Promise((done) => setTimeout(done, 21000));
            try {
              await route.abort('timedout');
            } catch {}
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await completeButton(page).click();
        await confirm(page).getByRole('button', { name: 'Xác nhận lưu' }).click();
        await expect(sheet(page).getByRole('alert')).toContainText('quá thời gian chờ', {
          timeout: 25000,
        });
        await expect(completeButton(page)).toBeDisabled();
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'mobile renders without document overflow; detail stays usable',
      {},
      async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(base + '/admin/bookings/operations');
        await expect(
          page.getByRole('button', { name: 'Xem booking ' + fixture.bookingCode }),
        ).toBeVisible();
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({ path: resolve(output, 'booking-mobile-list.png'), fullPage: true });
        await open(page);
        await expect(completeButton(page)).toBeEnabled();
        await page.screenshot({
          path: resolve(output, 'booking-mobile-detail.png'),
          fullPage: true,
        });
      },
    );
  } finally {
    await browser.close();
  }
});
