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
const output = resolve(process.env.BOOKING_BROWSER_OUTPUT || '../sporthub-api/target/f01-a01');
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
async function selectOption(page, name, option) {
  await page.getByRole('combobox', { name, exact: true }).click();
  await page.getByRole('option', { name: option }).click();
}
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
const sheet = (page) => page.getByRole('dialog', { name: /^Chi tiết đặt sân/ });
const confirm = (page) => page.getByRole('dialog', { name: /^Xác nhận/ });
const completeButton = (page) =>
  sheet(page).getByRole('button', { name: 'Hoàn tất đặt sân', exact: true });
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
        viewport: options.viewport || { width: 1440, height: 1000 },
        colorScheme: options.theme || 'light',
        reducedMotion: 'reduce',
        timezoneId: 'America/Los_Angeles',
      });
      if (!options.guest)
        await context.addInitScript(
          ({ token, theme }) => {
            localStorage.setItem('accessToken', token);
            localStorage.setItem('theme', theme);
          },
          { token: jwt(options.claims || currentProfile), theme: options.theme || 'light' },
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
        if (['/owner/bookings', '/admin/bookings', '/staff/bookings'].includes(path) && request.method() === 'GET')
          return json(paged(options.rows || [saved]));
        if (['/bookings/71', '/staff/bookings/71'].includes(path)) return json(saved);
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
        if (request.method() === 'GET' && !path.includes('/bookings')) return json([]);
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
          await expect(sheet(page).getByText('18:00–19:00', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('20:00–21:00', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText(/Đã thanh toán/)).toHaveCount(0);
          await expect(sheet(page).getByText('Actual DTO note')).toBeVisible();
        },
      );
    await scenario(
      'Staff never calls Owner/Admin booking or mutation API',
      { profile: profile('STAFF', ['VIEW_OWNER_BOOKINGS']) },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await open(page);
        await expect(completeButton(page)).toBeDisabled();
        await expect(cancelButton(page)).toBeDisabled();
        assert.ok(calls.some((call) => call.path === '/staff/bookings'));
        assert.ok(calls.some((call) => call.path === '/staff/bookings/71'));
        assert.equal(calls.filter((call) => /^\/(owner|admin)\/bookings/.test(call.path) || call.method === 'PUT').length, 0);
      },
    );
    await scenario(
      'stale Admin JWT cannot override current Staff profile',
      { profile: profile('STAFF'), claims: profile('ADMIN') },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('alert')).toContainText('chưa có quyền');
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
      },
    );
    await scenario(
      'Owner missing list permission is denied without API fallback',
      { profile: profile('OWNER', ['MANAGE_BOOKINGS']), claims: profile('OWNER') },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('alert')).toContainText('chưa có quyền');
        assert.equal(calls.filter((call) => call.path.includes('/bookings')).length, 0);
      },
    );
    await scenario(
      'Admin missing MANAGE cannot fall back to Owner endpoint',
      { profile: { ...profile('ADMIN', ['VIEW_OWNER_BOOKINGS']), roles: ['ADMIN', 'OWNER'] }, claims: profile('ADMIN') },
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
        await selectOption(page, 'Trạng thái lượt đặt', /Hết hạn/);
        await expect(page.getByRole('button', { name: /^Xem booking/ })).toHaveCount(1);
        await selectOption(page, 'Trạng thái lượt đặt', /Tất cả trạng thái/);
        await page.getByRole('textbox', { name: 'Tìm phiếu đặt' }).fill('CANCELLED-CODE');
        await expect(page.getByRole('button', { name: /^Xem booking/ })).toHaveCount(1);
        await expect(page.getByText(/1 lượt đặt trong trang đang xem/)).toBeVisible();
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
      await expect(page.getByText('Chưa có lượt đặt')).toBeVisible();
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
    for (const [bookingType, bookingGroupId, label] of [
      ['PRIVATE', null, 'Đặt sân cá nhân'],
      ['OPEN_PLAY', null, 'Open Play'],
      ['PRIVATE', 19, 'Đặt sân cố định'],
    ]) {
      await scenario('detail displays ' + label, { booking: { bookingType, bookingGroupId } },
        async ({ page }) => {
          await page.goto(base + '/admin/bookings/operations');
          await open(page);
          await expect(sheet(page).getByRole('region', { name: 'Thông tin lượt đặt' }).getByText(label, { exact: true })).toBeVisible();
          await expect(completeButton(page)).toBeEnabled();
          if (bookingGroupId) await expect(cancelButton(page)).toBeDisabled();
        },
      );
    }
    for (const status of ['PENDING', 'EXPIRED', 'COMPLETED', 'CANCELLED'])
      await scenario(
        'cannot complete booking in ' + status,
        { booking: { status } },
        async ({ page }) => {
          await page.goto(base + '/admin/bookings/operations');
          await open(page);
          if (status === 'PENDING') {
            await expect(completeButton(page)).toBeDisabled();
          } else {
            await expect(completeButton(page)).toHaveCount(0);
            await expect(cancelButton(page)).toHaveCount(0);
            await expect(verifyButton(page)).toBeEnabled();
          }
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
        await expect(sheet(page).getByText(/Chưa thể hoàn tất đặt sân/)).toBeVisible();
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
        await expect(confirm(page).getByRole('button', { name: 'Đang lưu…' })).toBeDisabled();
        await expect(sheet(page).getByRole('status')).toContainText(
          'Đã cập nhật trạng thái: Hoàn thành',
        );
        assert.equal(calls.filter((call) => call.method === 'PUT').length, 1);
        assert.ok(calls.filter((call) => call.path === '/bookings/71').length >= 2);
        await page.reload();
        await open(page);
        await expect(sheet(page).getByText('Lượt đặt sân đã hoàn thành. Khách hàng có thể viết đánh giá nếu đáp ứng đủ điều kiện.')).toBeVisible();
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
        await expect(confirm(page).getByText(/tạo yêu cầu hoàn tiền theo chính sách/)).toBeVisible();
        await page.screenshot({ animations: 'disabled', path: resolve(output, 'cancel-1440-light.png') });
        await input.fill('   ');
        await expect(save).toBeDisabled();
        await input.fill('r'.repeat(501));
        assert.equal((await input.inputValue()).length, 500);
        await save.click();
        await expect(sheet(page).getByRole('status')).toContainText(
          'Đã cập nhật trạng thái: Đã hủy',
        );
        const put = calls.find((call) => call.method === 'PUT');
        assert.equal(put.path, '/owner/bookings/71/cancel');
        assert.deepEqual(Object.keys(put.body), ['reason']);
        assert.equal(put.body.reason.length, 500);
        await page.reload();
        await open(page);
        await expect(
          sheet(page).getByRole('region', { name: 'Hủy và hoàn tiền' }).getByText('r'.repeat(500)),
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
        await expect(sheet(page).getByText('Đã hủy', { exact: true })).toBeVisible();
        await expect(completeButton(page)).toHaveCount(0);
        await expect(cancelButton(page)).toHaveCount(0);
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
        await expect(sheet(page).getByText('Lượt đặt sân đã hoàn thành. Khách hàng có thể viết đánh giá nếu đáp ứng đủ điều kiện.')).toBeVisible();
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
        await expect(sheet(page).getByRole('alert')).toContainText('Chưa xác nhận được kết quả', {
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
        await page.setViewportSize({ width: 768, height: 1024 });
        await page.goto(base + '/admin/bookings/operations');
        await expect(page.getByRole('table')).toBeVisible();
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({ animations: 'disabled', path: resolve(output, 'list-768-light.png') });
        await page.setViewportSize({ width: 390, height: 844 });
        await expect(
          page.getByRole('button', { name: 'Xem booking ' + fixture.bookingCode }),
        ).toBeVisible();
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({ animations: 'disabled', path: resolve(output, 'booking-mobile-list.png'), fullPage: true });
        await open(page);
        await expect(completeButton(page)).toBeEnabled();
        await page.screenshot({
          animations: 'disabled',
          path: resolve(output, 'booking-mobile-detail.png'),
          fullPage: true,
        });
      },
    );
    for (const [width, theme] of [[1440, 'light'], [1440, 'dark'], [390, 'light'], [390, 'dark']]) {
      let creations = 0;
      let quotes = 0;
      const movesQuote = width === 1440 && theme === 'light';
      const quote = {
        voucherValid: true, subtotal: 110000, discountAmount: 10000,
        totalAmount: 100000, revision: 'qa-revision',
      };
      const updatedQuote = { ...quote, totalAmount: 105000, discountAmount: 5000, revision: 'qa-new-revision' };
      await scenario(
        `booking modals at ${width}px in ${theme}, including idempotent replay`,
        {
          profile: profile('ADMIN', ['MANAGE_BOOKINGS', 'CREATE_BOOKING']),
          viewport: { width, height: width === 390 ? 844 : 1000 },
          theme,
          rows: [
            fixture,
            ...['PENDING', 'EXPIRED', 'COMPLETED', 'CANCELLED'].map((status, index) => ({
              ...fixture,
              id: 72 + index,
              bookingCode: 'SH-QA-' + (72 + index),
              status,
            })),
          ],
          route: async ({ path, request, route, json }) => {
            if (path === '/admin/bookings/create-options') await json([{ id: 42, username: 'qa-customer' }]);
            else if (path === '/courts') await json({ content: [{ id: 31, name: 'Sân bóng QA' }] });
            else if (path === '/courts/31') await json({ sportId: 8 });
            else if (path === '/sports/8') await json({ id: 8, status: 'ACTIVE' });
            else if (path === '/courts/31/availability') {
              await json([
                { timeSlotId: 1, startTime: '18:00', endTime: '19:00', price: 110000, available: true },
                { timeSlotId: 2, startTime: '19:00', endTime: '20:00', price: 110000, available: false },
              ]);
            } else if (path === '/admin/bookings/quote') {
              quotes++;
              await json(quote);
            } else if (path === '/admin/bookings' && request.method() === 'POST') {
              creations++;
              if (movesQuote && creations === 1) await json({ message: 'Giá đã cập nhật', currentQuote: updatedQuote }, 409);
              else if (creations === (movesQuote ? 2 : 1)) await route.abort('failed');
              else await json(fixture);
            } else return false;
            return true;
          },
        },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/bookings/operations');
          const trigger = page.getByRole('button', { name: 'Đặt sân hộ khách' });
          await expect(trigger).toBeVisible();
          await expect(page.getByRole('table')).toBeVisible();
          assert.equal(await page.locator('html').evaluate((el) => el.classList.contains('dark')), theme === 'dark');
          assert.equal(calls.filter((call) => call.path === '/admin/bookings/create-options').length, 0);
          assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
          await page.screenshot({ animations: 'disabled', path: resolve(output, `list-${width}-${theme}.png`) });
          await open(page);
          await expect(completeButton(page)).toBeEnabled();
          await page.screenshot({ animations: 'disabled', path: resolve(output, `details-${width}-${theme}.png`) });
          await sheet(page).getByRole('button', { name: 'Đóng', exact: true }).click();
          await trigger.click();
          const form = page.getByRole('dialog', { name: 'Đặt sân hộ khách' });
          await selectOption(page, 'Khách hàng', /qa-customer/);
          await selectOption(page, 'Sân', 'Sân bóng QA');
          await expect(form.getByRole('button', { name: /19:00–20:00/ })).toBeDisabled();
          const slot = form.getByRole('button', { name: /18:00–19:00/ });
          await slot.click();
          await expect(slot).toHaveAttribute('aria-pressed', 'true');
          await form.getByRole('button', { name: 'Lấy báo giá' }).click();
          await expect(form.getByText('Tổng tiền')).toBeVisible();
          await page.screenshot({ animations: 'disabled', path: resolve(output, `create-${width}-${theme}.png`) });
          await form.getByRole('button', { name: 'Xác nhận đặt sân' }).click();
          if (movesQuote) {
            await expect(form.getByRole('alert')).toContainText('Giá đã cập nhật');
            assert.equal(creations, 1);
            await form.getByRole('button', { name: 'Xác nhận đặt sân' }).click();
          }
          await expect(form.getByText(/Chưa xác nhận được kết quả đặt sân/)).toBeVisible();
          await form.getByRole('button', { name: 'Đóng', exact: true }).click();
          await expect(form).toHaveCount(0);
          await trigger.click();
          await expect(form.getByRole('combobox', { name: 'Khách hàng' })).toBeDisabled();
          await form.getByRole('button', { name: 'Kiểm tra lại lượt đặt' }).click();
          await expect(form.getByRole('status')).toContainText('Đã tạo lượt đặt');
          const writes = calls.filter((call) => call.path === '/admin/bookings' && call.method === 'POST');
          const [firstTry, retry] = writes.slice(-2);
          assert.equal(quotes, 1);
          assert.equal(writes.length, movesQuote ? 3 : 2);
          assert.deepEqual(firstTry, retry);
          assert.deepEqual(retry.params, { customerId: '42' });
          assert.deepEqual(retry.body.timeSlotIds, [1]);
          const acceptedQuote = movesQuote ? updatedQuote : quote;
          assert.equal(retry.body.revision, acceptedQuote.revision);
          assert.equal(retry.body.expectedTotal, acceptedQuote.totalAmount);
          assert.match(retry.body.requestId, /^[\da-f-]{36}$/i);
          if (movesQuote) assert.notEqual(writes[0].body.requestId, retry.body.requestId);
          assert.equal(calls.filter((call) => call.path === '/sports/8').length, movesQuote ? 2 : 1);
        },
      );
    }
    await scenario('bank browser: keyboard search selects BIN and leaves other fields intact', {
      profile: profile('ADMIN'),
      viewport: { width: 390, height: 844 },
      theme: 'dark',
      route: async ({ path, request, json }) => {
        if (path !== '/contracts/receiving-account') return false;
        await json(request.method() === 'GET'
          ? { bank_bin: '999999', account_number: '001234', account_holder: 'QA SPORT' }
          : {});
        return true;
      },
    }, async ({ page, calls }) => {
      await page.goto(base + '/admin/contracts');
      await expect(page.getByText(/QA SPORT.*999999/)).toBeVisible();
      await page.getByRole('button', { name: 'Cấu hình tài khoản nhận' }).click();
      const form = page.getByRole('dialog', { name: 'Cấu hình tài khoản nhận' });
      await expect(form.getByLabel('Mã BIN ngân hàng')).toHaveValue('999999');
      const bank = form.getByRole('combobox', { name: 'Ngân hàng' });
      await bank.focus();
      await page.keyboard.press('Enter');
      const search = page.getByLabel('Tìm ngân hàng', { exact: true });
      await expect(search).toBeFocused();
      await search.fill('970436');
      await expect(page.getByRole('option', { name: /^Vietcombank/ })).toBeVisible();
      const box = await page.getByRole('listbox').boundingBox();
      assert.ok(box.x >= 0 && box.y >= 0 && box.x + box.width <= 390 && box.y + box.height <= 844);
      await page.screenshot({ animations: 'disabled', path: resolve(output, 'bank-select-390-dark.png') });
      await page.keyboard.press('ArrowDown');
      await page.keyboard.press('Enter');
      await expect(form.getByLabel('Mã BIN ngân hàng')).toHaveValue('970436');
      await form.getByRole('button', { name: 'Lưu tài khoản' }).click();
      await expect(page.getByText(/QA SPORT.*Vietcombank/)).toBeVisible();
      assert.deepEqual(calls.find((call) => call.method === 'PUT').body, {
        bankBin: '970436', accountNumber: '001234', accountHolder: 'QA SPORT',
      });
    });
  } finally {
    await browser.close();
  }
});
