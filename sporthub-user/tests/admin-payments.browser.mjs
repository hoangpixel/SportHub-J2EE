import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const require = createRequire(import.meta.url);
const modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath);
const { expect } = require(modulePath + '/test');
const base = process.env.PAYMENT_FRONTEND_URL || 'http://127.0.0.1:5173';
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname));
const output = resolve(process.env.PAYMENT_BROWSER_ARTIFACTS || '../sporthub-api/target/f01-a01-payment');
const profile = (role = 'OWNER', permissions = ['VIEW_PAYMENTS']) => ({
  id: 12,
  username: 'payment-' + role,
  roles: [role],
  permissions,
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
const fixture = {
  id: 81,
  bookingId: 91,
  paymentMethod: 'BANK_TRANSFER',
  transactionCode: 'MOCK-TEST-PAYMENT',
  amount: 200000,
  refundedAmount: 0,
  netAmount: 200000,
  status: 'COMPLETED',
  paidAt: '2026-11-10T10:15:00',
  mock: true,
  refundedAt: null,
  refundTransactionCode: null,
};
const paged = (content, number = 0, totalPages = 1, totalElements = content.length) => ({
  content,
  number,
  totalPages,
  totalElements,
  last: number + 1 >= totalPages,
});
const sheet = (page) => page.getByRole('dialog', { name: /^Chi tiết thanh toán/ });
const reload = (page) => page.getByRole('button', { name: 'Tải lại dữ liệu', exact: true });
const open = (page, id = fixture.id) =>
  page.getByRole('button', { name: 'Xem thanh toán ' + id, exact: true }).click();
const summary = (page) => page.getByRole('region', { name: 'Tổng tiền trang hiện tại' });

test('Admin Payment browser fixtures', async (t) => {
  await mkdir(output, { recursive: true });
  const browser = await chromium.launch({
    channel: process.env.PAYMENT_BROWSER_CHANNEL || 'msedge',
    headless: true,
  });
  async function scenario(name, options, run) {
    await t.test(name, async () => {
      const current = options.profile || profile(options.role);
      const context = await browser.newContext({
        viewport: options.mobile ? { width: 390, height: 844 } : { width: 1440, height: 960 },
        timezoneId: 'America/Los_Angeles',
      });
      if (!options.guest)
        await context.addInitScript(
          (token) => localStorage.setItem('accessToken', token),
          jwt(options.claims || current),
        );
      const page = await context.newPage();
      const calls = [],
        errors = [],
        unexpected = [];
      let rows = options.rows || [{ ...fixture, ...options.payment }];
      page.on('pageerror', (error) => errors.push(error.message));
      await page.route('**/api/**', async (route) => {
        if (!['localhost', '127.0.0.1'].includes(new URL(route.request().url()).hostname))
          return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });

        const request = route.request(),
          url = new URL(request.url()),
          path = url.pathname.replace('/api', '');
        calls.push({
          method: request.method(),
          path,
          params: Object.fromEntries(url.searchParams),
          auth: request.headers().authorization,
        });
        const json = (value, status = 200) =>
          route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(value) });
        if (
          await options.route?.({
            path,
            url,
            route,
            request,
            json,
            rows,
            setRows: (value) => {
              rows = value;
            },
          })
        )
          return;
        if (path === '/users/me') return json(current);
        if (path === '/owner/entitlement') return json({ allowed: true, validUntil: '2099-01-01T00:00:00Z' });
        if (path === '/staff/support/conversations') return json(paged([]));
        if (['/owner/payments', '/admin/payments'].includes(path)) return json(paged(rows));
        unexpected.push(request.method() + ' ' + path);
        return json({ message: 'Unexpected request' }, 501);
      });
      try {
        await run({ page, calls });
        assert.deepEqual(errors, []);
        assert.deepEqual(unexpected, []);
        assert.deepEqual(
          calls.filter(({ method }) => method !== 'GET').map(({ method, path }) => `${method} ${path}`),
          options.mutations ?? [],
        );
      } finally {
        await context.close();
      }
    });
  }
  try {
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        role + ' endpoint/query/real DTO detail',
        { role },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/payments');
          await open(page);
          await expect(sheet(page).getByText('MOCK-TEST-PAYMENT', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('2026-11-10 10:15:00', { exact: true })).toBeVisible();
          await expect(sheet(page).getByText('Lượt đặt sân #91')).toBeVisible();
          await expect(sheet(page).getByText('Mô phỏng', { exact: true })).toBeVisible();
          assert.ok(
            calls
              .filter((call) => call.path.endsWith('/payments'))
              .every(
                (call) =>
                  call.path === '/' + role.toLowerCase() + '/payments' &&
                  call.params.page === '0' &&
                  call.params.size === '10',
              ),
          );
          await expect(page.getByRole('switch')).toHaveCount(0);
          await expect(
            page.getByRole('button', {
              name: /Xuất đối soát|Xác nhận thanh toán|Hoàn tiền thủ công/,
            }),
          ).toHaveCount(0);
          if (role === 'OWNER')
            await page.screenshot({
              path: resolve(output, 'payment-desktop-detail.png'),
              fullPage: true,
            });
        },
      );
    for (const mobile of [false, true]) await scenario(
      'refund details and transfer form are separate on ' + (mobile ? 'mobile' : 'desktop'),
      {
        mobile,
        profile: profile('ADMIN', ['VIEW_PAYMENTS', 'REFUND_PAYMENT']),
        mutations: ['PUT /admin/bookings/91/refund/begin-transfer'],
        route: async ({ path, json }) => {
          if (path === '/admin/payments' || path === '/admin/payments/refund-queue') {
            await json(paged([{ ...fixture, mock: false, refundRequestedAmount: 180000 }]));
            return true;
          }
          if (path === '/admin/bookings/91/refund' || path === '/admin/bookings/91/refund/begin-transfer') {
            const started = path.endsWith('/begin-transfer');
            await json({
              bookingId: 91, status: started ? 'RECONCILING' : 'PROCESSING', handledByMe: true, amount: 180000,
              requestedAt: '2026-12-07T16:46:00', dueAt: '2026-12-10T16:46:00',
              bankName: 'Ngân hàng thử nghiệm', accountHolder: started ? 'Khách thử nghiệm' : null,
              accountLastFour: '2345', accountNumber: started ? '00012345' : null,
              transferStartedAt: started ? '2026-12-07T17:00:00' : null, customerNote: 'Thay đổi lịch chơi',
            });
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/payments');
        await page.getByRole('tab', { name: 'Hàng chờ hoàn tiền' }).click();
        await expect(page.getByText('Yêu cầu hoàn tiền', { exact: true })).toBeVisible();
        await open(page);
        const detail = sheet(page);
        await expect(detail.getByRole('tab', { name: 'Hoàn tiền' })).toHaveAttribute('aria-selected', 'true');
        await expect(detail.getByText('00012345')).toHaveCount(0);
        await detail.getByRole('button', { name: 'Yêu cầu sửa thông tin' }).click();
        await expect(detail.getByLabel('Thông tin ngân hàng cần sửa')).toBeVisible();
        await detail.getByRole('button', { name: 'Quay lại yêu cầu' }).click();
        await detail.getByRole('button', { name: 'Bắt đầu chuyển khoản' }).click();
        await detail.getByRole('button', { name: 'Xác nhận bắt đầu' }).click();
        await expect(detail.getByText('00012345')).toBeVisible();
        await detail.getByRole('button', { name: 'Đối soát giao dịch' }).click();
        await expect(detail.getByLabel('Mã giao dịch ngân hàng', { exact: true })).toBeVisible();
        await expect(detail.getByLabel(/Chứng từ hoàn tiền/)).toHaveAttribute('required', '');
        await expect(detail.getByLabel('Thông tin ngân hàng cần sửa')).toHaveCount(0);
        await expect(page.getByRole('dialog')).toHaveCount(1);
        assert.equal(await detail.evaluate((element) => element.scrollWidth > element.clientWidth), false);
        await page.screenshot({ path: resolve(output, `refund-${mobile ? 'mobile' : 'desktop'}.png`) });
        await detail.getByRole('button', { name: 'Quay lại yêu cầu' }).click();
        await expect(detail.getByRole('button', { name: 'Yêu cầu sửa thông tin' })).toHaveCount(0);
        await expect(detail.getByRole('button', { name: 'Trả về hàng chờ' })).toHaveCount(0);
        assert.ok(calls.some(({ path }) => path === '/admin/payments/refund-queue'));
      },
    );
    await scenario(
      'completed/full/partial refund show exact gross/refund/net without double counting',
      {
        rows: [
          fixture,
          {
            ...fixture,
            id: 82,
            status: 'REFUNDED',
            refundedAmount: 200000,
            netAmount: 0,
            refundTransactionCode: 'MOCK-REFUND-FULL',
            refundedAt: '2026-11-10T11:00:00',
          },
          {
            ...fixture,
            id: 83,
            status: 'PARTIALLY_REFUNDED',
            paidAt: null,
            refundedAmount: 140000,
            netAmount: 60000,
            refundTransactionCode: 'MOCK-REFUND-PART',
            refundedAt: '2026-11-10T12:00:00',
          },
        ],
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        for (const value of ['600.000đ', '340.000đ', '260.000đ'])
          await expect(summary(page).getByText(value, { exact: true })).toBeVisible();
        const partialRow = page.getByRole('row').filter({
          has: page.getByRole('button', { name: 'Xem thanh toán 83', exact: true }),
        });
        await expect(partialRow.getByText('60.000đ', { exact: true })).toBeVisible();
        await open(page, 83);
        await expect(sheet(page).getByText('Đã hoàn một phần', { exact: true })).toBeVisible();
        await expect(sheet(page).getByText('60.000đ', { exact: true })).toBeVisible();
        await expect(sheet(page).getByText('MOCK-REFUND-PART', { exact: true })).toBeVisible();
        await sheet(page).getByRole('button', { name: 'Close', exact: true }).click();
        await open(page, 82);
        await expect(sheet(page).getByText('Đã hoàn toàn phần', { exact: true })).toBeVisible();
        await expect(sheet(page).getByText('0đ', { exact: true })).toBeVisible();
      },
    );
    await scenario(
      'pending/failed are displayed but excluded from received-money summary',
      {
        rows: [
          fixture,
          ...['PENDING', 'FAILED'].map((status, index) => ({ ...fixture, id: 82 + index, status })),
        ],
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('cell').getByText('Thất bại', { exact: true })).toBeVisible();
        await expect(summary(page).getByText('200.000đ', { exact: true })).toHaveCount(2);
        await expect(summary(page).getByText('1', { exact: true })).toBeVisible();
      },
    );
    await scenario(
      'filter/search use only current page including refund reference',
      {
        rows: [
          fixture,
          {
            ...fixture,
            id: 82,
            status: 'REFUNDED',
            refundedAmount: 200000,
            netAmount: 0,
            refundTransactionCode: 'FIND-REFUND',
          },
        ],
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await page.getByLabel('Lọc trạng thái thanh toán').click();
        await page.getByRole('option', { name: 'Đã hoàn toàn phần' }).click();
        await expect(page.getByRole('button', { name: /^Xem thanh toán/ })).toHaveCount(1);
        await page.getByLabel('Tìm giao dịch').fill('FIND-REFUND');
        await expect(page.getByRole('button', { name: 'Xem thanh toán 82' })).toBeVisible();
        await page.getByLabel('Tìm giao dịch').fill('missing');
        await expect(page.getByText('Không có giao dịch phù hợp trong trang này.')).toBeVisible();
        await expect(
          page.getByText('Tìm kiếm, bộ lọc và số liệu theo trang hiện tại.'),
        ).toBeVisible();
      },
    );
    await scenario(
      'pagination replaces page totals and does not accumulate previous page',
      {
        route: async ({ path, url, json }) => {
          if (path === '/owner/payments') {
            const number = Number(url.searchParams.get('page'));
            await json(
              paged(
                [
                  {
                    ...fixture,
                    id: 81 + number,
                    amount: number ? 100000 : 200000,
                    netAmount: number ? 100000 : 200000,
                  },
                ],
                number,
                2,
                11,
              ),
            );
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await page.getByRole('button', { name: 'Trang sau' }).click();
        await expect(page.getByRole('button', { name: 'Xem thanh toán 82' })).toBeVisible();
        await expect(summary(page).getByText('100.000đ', { exact: true })).toHaveCount(2);
        await expect(page.getByRole('button', { name: 'Trang sau' })).toBeDisabled();
        await page.getByRole('button', { name: 'Trang trước' }).click();
        await expect(page.getByRole('button', { name: 'Xem thanh toán 81' })).toBeVisible();
      },
    );
    await scenario(
      'loading and empty are distinct',
      {
        rows: [],
        route: async ({ path }) => {
          if (path.endsWith('/payments')) await new Promise((done) => setTimeout(done, 500));
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('status')).toContainText('Đang tải thanh toán');
        await expect(page.getByText('Chưa có giao dịch trong phạm vi này.')).toBeVisible();
      },
    );
    for (const status of [400, 401, 403, 404, 409, 500, 503])
      await scenario(
        'HTTP ' + status + ' has error and no private payload',
        {
          route: async ({ path, json }) => {
            if (path.endsWith('/payments')) {
              await json({ message: 'SECRET-FOREIGN-TRANSACTION' }, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + '/admin/payments');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByText('SECRET-FOREIGN-TRANSACTION')).toHaveCount(0);
          await expect(page.getByRole('button', { name: /^Xem thanh toán/ })).toHaveCount(0);
          if (status === 401)
            await expect(page.getByRole('link', { name: 'Đăng nhập lại' })).toBeVisible();
        },
      );
    await scenario(
      'network error never falls back to mock',
      {
        route: async ({ path, route }) => {
          if (path.endsWith('/payments')) {
            await route.abort('failed');
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('alert')).toContainText('Mất kết nối API');
        await expect(page.getByRole('button', { name: /^Xem thanh toán/ })).toHaveCount(0);
      },
    );
    await scenario(
      'real Axios 20s timeout is displayed and never auto-retried',
      {
        route: async ({ path, route }) => {
          if (path.endsWith('/payments')) {
            await new Promise((done) => setTimeout(done, 21000));
            try {
              await route.abort('timedout');
            } catch {}
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('alert')).toContainText('quá thời gian chờ', {
          timeout: 25000,
        });
        assert.equal(calls.filter((call) => call.path.endsWith('/payments')).length, 1);
      },
    );
    let reloads = 0;
    await scenario(
      'reload clears old detail and errors do not retain old rows',
      {
        route: async ({ path, json }) => {
          if (path.endsWith('/payments') && ++reloads > 1) {
            await json({}, 403);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await open(page);
        await sheet(page).getByRole('button', { name: 'Close', exact: true }).click();
        await reload(page).click();
        await expect(page.getByRole('alert')).toContainText('Không có quyền');
        await expect(page.getByText('MOCK-TEST-PAYMENT')).toHaveCount(0);
        await expect(sheet(page)).toHaveCount(0);
      },
    );
    let reads = 0;
    await scenario(
      'refresh/reload displays newly saved refund from server',
      {
        route: async ({ path, json }) => {
          if (path.endsWith('/payments')) {
            reads++;
            await json(
              paged([
                {
                  ...fixture,
                  ...(reads > 1
                    ? { status: 'REFUNDED', refundedAmount: 200000, netAmount: 0 }
                    : {}),
                },
              ]),
            );
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await open(page);
        await expect(sheet(page).getByText('Đã thanh toán', { exact: true })).toBeVisible();
        await page.reload();
        await open(page);
        await expect(sheet(page).getByText('Đã hoàn toàn phần', { exact: true })).toBeVisible();
      },
    );
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        role + ' current profile missing VIEW_PAYMENTS is denied',
        { profile: profile(role, []), claims: profile(role) },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/payments');
          await expect(page.getByRole('alert')).toContainText('VIEW_PAYMENTS');
          assert.equal(calls.filter((call) => call.path.endsWith('/payments')).length, 0);
        },
      );
    for (const stale of [false, true])
      await scenario(
        'Staff unsupported; stale Admin claims=' + stale,
        { profile: profile('STAFF'), ...(stale ? { claims: profile('ADMIN') } : {}) },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/payments');
          if (stale) {
            await expect(page.getByRole('status').filter({ hasText: 'Staff chưa được hỗ trợ' })).toBeVisible();
          } else {
            await expect(page).toHaveURL(base + '/');
          }
          assert.equal(calls.filter((call) => call.path.endsWith('/payments')).length, 0);
        },
      );
    await scenario(
      'User with payment permission still cannot enter admin route',
      { role: 'USER' },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/payments');
        await expect(page).toHaveURL(base + '/');
        assert.equal(calls.filter((call) => call.path.endsWith('/payments')).length, 0);
      },
    );
    await scenario('Guest must log in', { guest: true }, async ({ page, calls }) => {
      await page.goto(base + '/admin/payments');
      await expect(page).toHaveURL(base + '/login');
      assert.equal(calls.length, 0);
    });
    await scenario(
      'same-tab session swap removes previous rows and detail',
      {
        route: async ({ path, request, json }) => {
          if (request.headers().authorization === 'Bearer ' + jwt(profile('STAFF'))) {
            assert.equal(path, '/users/me');
            await json(profile('STAFF'));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await open(page);
        await page.evaluate(
          (token) => localStorage.setItem('accessToken', token),
          jwt(profile('STAFF')),
        );
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        await expect(sheet(page)).toHaveCount(0);
        await expect(page.getByText('MOCK-TEST-PAYMENT')).toHaveCount(0);
        await expect(
          page.locator('header').getByText('payment-STAFF', { exact: true }),
        ).toBeVisible();
        await expect(
          page.locator('header').getByText('payment-OWNER', { exact: true }),
        ).toHaveCount(0);
      },
    );
    await scenario(
      'late old-session response cannot restore previous Owner data',
      {
        route: async ({ path, request, json }) => {
          if (
            path === '/users/me' &&
            request.headers().authorization === 'Bearer ' + jwt(profile('STAFF'))
          ) {
            await json(profile('STAFF'));
            return true;
          }
          if (path.endsWith('/payments')) {
            await new Promise((done) => setTimeout(done, 800));
            await json(paged([fixture]));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('status')).toContainText('Đang tải');
        await page.evaluate(
          (token) => {
            localStorage.setItem('accessToken', token);
            window.dispatchEvent(new Event('storage'));
          },
          jwt(profile('STAFF')),
        );
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        await page.waitForTimeout(900);
        await expect(page.getByText('MOCK-TEST-PAYMENT')).toHaveCount(0);
      },
    );
    for (const invalid of [{ amount: null }, { netAmount: 1 }, { id: '81' }])
      await scenario(
        'malformed DTO fails closed ' + JSON.stringify(invalid),
        { payment: invalid },
        async ({ page }) => {
          await page.goto(base + '/admin/payments');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByRole('button', { name: /^Xem thanh toán/ })).toHaveCount(0);
        },
      );
    await scenario(
      'mobile list/detail fit viewport even with long refund code',
      { payment: { transactionCode: 'MOCK-' + 'x'.repeat(95) } },
      async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(base + '/admin/payments');
        await expect(page.getByRole('button', { name: 'Xem thanh toán 81' })).toBeVisible();
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({ path: resolve(output, 'payment-mobile-list.png'), fullPage: true });
        await open(page);
        await expect(sheet(page)).toBeVisible();
        assert.ok(await sheet(page).evaluate((node) => node.scrollWidth <= innerWidth));
        await page.screenshot({
          path: resolve(output, 'payment-mobile-detail.png'),
          fullPage: true,
        });
      },
    );
  } finally {
    await browser.close();
  }
});
