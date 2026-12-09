import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir } from 'node:fs/promises';
import { resolve } from 'node:path';
const require = createRequire(import.meta.url),
  path = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(path),
  { expect } = require(path + '/test');
const base = process.env.FINAL_MVP_FRONTEND_URL || 'http://127.0.0.1:5173',
  out = resolve('../sporthub-api/target/final-mvp');
const profile = (role = 'ADMIN') => ({
  id: 1,
  username: 'fixture-' + role,
  roles: [role],
  permissions:
    role === 'ADMIN'
      ? ['MANAGE_VOUCHERS', 'VIEW_ADMIN_DASHBOARD']
      : role === 'OWNER'
        ? ['VIEW_OWNER_DASHBOARD']
        : role === 'USER'
          ? ['VIEW_VOUCHERS']
          : [],
});
const jwt = (p) =>
  'eyJhbGciOiJIUzI1NiJ9.' +
  Buffer.from(
    JSON.stringify({
      sub: p.username,
      roles: p.roles.map((r) => 'ROLE_' + r),
      permissions: p.permissions,
    }),
  ).toString('base64url') +
  '.test';
const voucher = {
  id: 41,
  code: 'API_REAL_41',
  name: 'API voucher',
  description: 'Fixture contract',
  discountType: 'FIXED',
  discountValue: 10000,
  minOrderAmount: 100000,
  maxDiscountAmount: null,
  startAt: '2026-11-01T00:00:00',
  endAt: '2026-12-01T00:00:00',
  usageLimit: 20,
  perUserLimit: 1,
  status: 'ACTIVE',
};
const payment = {
  id: 51,
  bookingId: 61,
  paymentMethod: 'BANK_TRANSFER',
  transactionCode: 'MOCK-51',
  amount: 100000,
  status: 'PARTIALLY_REFUNDED',
  paidAt: '2026-11-10T08:00:00',
  mock: true,
  refundedAmount: 70000,
  netAmount: 30000,
  refundedAt: '2026-11-10T09:00:00',
  refundTransactionCode: 'MOCK-REFUND-51',
};
const paged = (content, number = 0, totalPages = 1, totalElements = content.length) => ({
  content,
  number,
  totalPages,
  totalElements,
  last: number + 1 >= totalPages,
});
const usage = {
  usages: paged([
    {
      id: 1,
      voucherId: 41,
      bookingId: 61,
      userId: 1,
      username: 'API-USER',
      discountAmount: 10000,
      usedAt: '2026-11-10T08:00:00',
      bookingStatus: 'CANCELLED',
      state: 'CONSUMED',
    },
  ]),
  reserved: 0,
  consumed: 1,
  released: 2,
  inconsistent: 0,
  quotaOccupied: 1,
  asOf: '2026-11-10T10:00:00',
};
const summary = {
  bookingCount: 13,
  completedBookingCount: 4,
  reviewCount: 2,
  averageRating: 4.5,
  revenue: 30000,
  grossRevenue: 100000,
  refundedAmount: 70000,
  monthlyRevenue: [
    {
      year: 2026,
      month: 11,
      revenue: 30000,
      grossRevenue: 100000,
      refundedAmount: 70000,
      paymentCount: 1,
    },
  ],
};
test('Final MVP browser fixtures', async (t) => {
  await mkdir(out, { recursive: true });
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  async function scenario(name, opts, run) {
    await t.test(name, async () => {
      const p = opts.profile || profile(opts.role),
        ctx = await browser.newContext({
          viewport: { width: 1440, height: 1000 },
          timezoneId: 'America/Los_Angeles',
        });
      await ctx.addInitScript((token) => localStorage.setItem('accessToken', token), jwt(p));
      const page = await ctx.newPage(),
        calls = [],
        errors = [];
      let rows = [{ ...voucher }];
      page.on('pageerror', (e) => errors.push(e.message));
      await page.route('**/api/**', async (route) => {
        if (!['localhost', '127.0.0.1'].includes(new URL(route.request().url()).hostname))
          return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });
        const req = route.request(),
          url = new URL(req.url()),
          path = url.pathname.replace('/api', '');
        calls.push({
          path,
          method: req.method(),
          params: Object.fromEntries(url.searchParams),
          body: req.postDataJSON(),
          auth: req.headers().authorization,
        });
        const json = (v, status = 200) =>
          route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(v) });
        if (
          await opts.route?.({
            route,
            req,
            url,
            path,
            json,
            rows,
            setRows: (v) => {
              rows = v;
            },
            calls,
          })
        )
          return;
        if (path === '/users/me') return json(p);
        if (path === '/admin/vouchers' && req.method() === 'GET') return json(paged(rows));
        if (path === '/admin/vouchers' && req.method() === 'POST') {
          const v = { ...req.postDataJSON(), id: 42, status: 'ACTIVE' };
          rows.unshift(v);
          return json(v, 201);
        }
        if (path === '/admin/vouchers/41/status') {
          assert.equal(req.postData(), null);
          rows = rows.map((v) => ({ ...v, status: url.searchParams.get('status') }));
          return json(rows[0]);
        }
        if (path === '/admin/vouchers/41/usages') return json(usage);
        if (path === '/payments/my') return json(paged([payment]));
        if (path.endsWith('/dashboard/top-courts'))
          return json([
            {
              courtId: 1,
              courtName: 'API TOP COURT',
              venueId: 2,
              venueName: 'API TOP VENUE',
              completedBookingCount: 4,
            },
          ]);
        if (path.endsWith('/dashboard')) return json(summary);
        throw new Error('Unexpected API ' + req.method() + ' ' + path);
      });
      try {
        await run({ page, calls, ctx });
        assert.deepEqual(errors, []);
      } finally {
        await ctx.close();
      }
    });
  }
  const goto = (page) => page.goto(base + '/admin/vouchers');
  const toggle = async (page) => {
    await page.getByRole('button', { name: 'Tắt API_REAL_41', exact: true }).click();
    await page.getByRole('button', { name: 'Xác nhận lưu voucher', exact: true }).evaluate((b) => {
      b.click();
      b.click();
    });
  };
  try {
    await scenario(
      'Voucher real mapping, status query, doubleclick, readback and reload',
      {},
      async ({ page, calls }) => {
        await goto(page);
        await expect(page.getByText('API_REAL_41', { exact: true })).toBeVisible();
        await toggle(page);
        await expect(page.getByRole('status')).toContainText('Đã xác minh dữ liệu được lưu');
        await page.reload();
        await expect(
          page.getByRole('button', { name: 'Bật API_REAL_41', exact: true }),
        ).toBeVisible();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
        assert.deepEqual(calls.find((c) => c.method === 'PUT').params, { status: 'INACTIVE' });
        await page.screenshot({ path: resolve(out, 'voucher-desktop.png'), fullPage: true });
      },
    );
    for (const type of ['FIXED', 'PERCENTAGE'])
      await scenario('Create ' + type + ' contract and reload', {}, async ({ page, calls }) => {
        await goto(page);
        await page.getByRole('button', { name: 'Tạo voucher', exact: true }).click();
        for (const [label, value] of Object.entries({
          'Mã voucher': ' new_code ',
          'Tên voucher': 'Tên thật',
          'Mô tả': 'Mô tả thật',
          'Giá trị giảm': type === 'FIXED' ? '12345.67' : '20',
          'Đơn tối thiểu': '100000',
          'Trần giảm': '25000',
          'Quota toàn hệ thống': '5',
          'Quota mỗi user': '2',
          'Bắt đầu': '2026-11-01T00:00',
          'Kết thúc': '2026-12-01T00:00',
        }))
          await page.getByLabel(label, { exact: true }).fill(value);
        await page.getByLabel('Loại giảm', { exact: true }).selectOption(type);
        await page.getByRole('button', { name: 'Kiểm tra và tạo' }).click();
        await page
          .getByRole('button', { name: 'Xác nhận lưu voucher', exact: true })
          .evaluate((b) => {
            b.click();
            b.click();
          });
        await expect(page.getByRole('status')).toContainText('NEW_CODE');
        const posts = calls.filter((c) => c.method === 'POST');
        assert.equal(posts.length, 1);
        assert.equal(posts[0].body.code, 'NEW_CODE');
        assert.equal(posts[0].body.discountType, type);
        assert.equal(posts[0].body.perUserLimit, 2);
        assert.equal(posts[0].body.discountValue, type === 'FIXED' ? '12345.67' : '20');
        await page.reload();
        await expect(page.getByText('NEW_CODE', { exact: true })).toBeVisible();
      });
    await scenario(
      'Voucher form rejects percentage >100, invalid quota and date',
      {},
      async ({ page, calls }) => {
        await goto(page);
        await page.getByRole('button', { name: 'Tạo voucher', exact: true }).click();
        for (const [label, value] of Object.entries({
          'Mã voucher': 'BAD_PERCENT',
          'Giá trị giảm': '101',
          'Bắt đầu': '2026-11-01T00:00',
          'Kết thúc': '2026-12-01T00:00',
        }))
          await page.getByLabel(label, { exact: true }).fill(value);
        await page.getByLabel('Loại giảm', { exact: true }).selectOption('PERCENTAGE');
        await page.getByRole('button', { name: 'Kiểm tra và tạo' }).click();
        await expect(page.getByRole('alert')).toContainText('tối đa 100');
        await page.getByLabel('Giá trị giảm', { exact: true }).fill('20');
        await page.getByLabel('Quota mỗi user', { exact: true }).fill('0');
        await page.getByRole('button', { name: 'Kiểm tra và tạo' }).click();
        await expect(page.getByRole('alert')).toContainText('nguyên dương');
        await page.getByLabel('Quota mỗi user', { exact: true }).fill('1');
        await page.getByLabel('Kết thúc', { exact: true }).fill('2026-10-01T00:00');
        await page.getByRole('button', { name: 'Kiểm tra và tạo' }).click();
        await expect(page.getByRole('alert')).toContainText('bắt đầu');
        assert.equal(calls.filter((c) => c.method === 'POST').length, 0);
      },
    );
    await scenario('Usage semantics and mobile no horizontal overflow', {}, async ({ page }) => {
      await page.setViewportSize({ width: 390, height: 844 });
      await goto(page);
      await page.getByRole('button', { name: 'Usage API_REAL_41', exact: true }).click();
      const sheet = page.getByRole('dialog');
      await expect(sheet.getByText('API-USER · User #1')).toBeVisible();
      await expect(sheet.getByText('Đã tiêu thụ · CONSUMED')).toBeVisible();
      await expect(sheet.getByText('Quota đang chiếm')).toBeVisible();
      await page.screenshot({ path: resolve(out, 'voucher-mobile-usage.png'), fullPage: true });
      assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
    });
    await scenario('Voucher page-only search/filter and empty', {}, async ({ page }) => {
      await goto(page);
      await page.getByLabel('Tìm voucher').fill('missing');
      await expect(page.getByText('Không có voucher trong trang/bộ lọc này.')).toBeVisible();
      await page.getByLabel('Tìm voucher').fill('');
      await page.getByLabel('Lọc trạng thái voucher').selectOption('INACTIVE');
      await expect(page.getByText('Không có voucher trong trang/bộ lọc này.')).toBeVisible();
    });
    await scenario(
      'Voucher pagination exact query',
      {
        route: async ({ path, url, json }) => {
          if (path === '/admin/vouchers') {
            const n = Number(url.searchParams.get('page'));
            await json(paged([{ ...voucher, id: 41 + n, code: 'API_PAGE_' + n }], n, 2, 11));
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await goto(page);
        await page.getByRole('button', { name: 'Trang sau', exact: true }).click();
        await expect(page.getByText('API_PAGE_1', { exact: true })).toBeVisible();
        assert.ok(calls.some((c) => c.params.page === '1' && c.params.size === '10'));
      },
    );
    for (const status of [400, 401, 403, 404, 409, 500, 503])
      await scenario(
        'Voucher list error ' + status,
        {
          route: async ({ path, json }) => {
            if (path === '/admin/vouchers') {
              await json({ message: 'SECRET-DATA' }, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await goto(page);
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByText('SECRET-DATA')).toHaveCount(0);
          await expect(page.getByText('API_REAL_41', { exact: true })).toHaveCount(0);
        },
      );
    for (const status of [400, 401, 403, 404, 409, 500])
      await scenario(
        'Voucher rejected status ' + status + ' GET readback no retry',
        {
          route: async ({ req, json }) => {
            if (req.method() === 'PUT') {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page, calls }) => {
          await goto(page);
          await toggle(page);
          await expect(page.getByRole('status')).toContainText(
            'Đọc lại từ server: API_REAL_41 · ACTIVE',
          );
          assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
        },
      );
    await scenario(
      'Voucher saved response lost uses GET recovery',
      {
        route: async ({ req, route, rows, setRows }) => {
          if (req.method() === 'PUT') {
            setRows(rows.map((r) => ({ ...r, status: 'INACTIVE' })));
            await route.abort();
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await goto(page);
        await toggle(page);
        await expect(page.getByRole('status')).toContainText('INACTIVE');
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'Voucher timeout and readback outage locks retry until GET verified',
      {
        route: async ({ req, path, route, calls }) => {
          if (req.method() === 'PUT') {
            await new Promise((r) => setTimeout(r, 20500));
            await route.abort();
            return true;
          }
          if (path === '/admin/vouchers' && calls.some((c) => c.method === 'PUT')) {
            await route.abort();
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await goto(page);
        await toggle(page);
        await expect(page.getByRole('status')).toContainText('Chưa rõ kết quả', { timeout: 26000 });
        await expect(page.getByRole('button', { name: 'Tạo voucher', exact: true })).toBeDisabled();
        await page.getByRole('button', { name: 'Kiểm tra lại kết quả' }).click();
        await expect(page.getByRole('status')).toContainText('Chưa rõ kết quả');
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'Voucher current profile revoked overrides old JWT permission',
      {
        route: async ({ path, json }) => {
          if (path === '/users/me') {
            await json(profile('USER'));
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await goto(page);
        await expect(page.getByRole('alert')).toContainText('MANAGE_VOUCHERS');
        assert.equal(calls.filter((c) => c.path === '/admin/vouchers').length, 0);
      },
    );
    for (const role of ['OWNER', 'STAFF', 'USER'])
      await scenario('Voucher route denies ' + role, { role }, async ({ page, calls }) => {
        await goto(page);
        await expect(page).not.toHaveURL(/\/admin\/vouchers/);
        assert.equal(calls.filter((c) => c.path === '/admin/vouchers').length, 0);
      });
    for (const status of [401, 403, 500])
      await scenario(
        'User payment history error ' + status,
        {
          role: 'USER',
          route: async ({ path, json }) => {
            if (path === '/payments/my') {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + '/payment-history');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByText('MOCK-51', { exact: true })).toHaveCount(0);
        },
      );
    await scenario(
      'User payment history refund mapping, page and reload',
      {
        role: 'USER',
        route: async ({ path, url, json }) => {
          if (path === '/payments/my') {
            const n = Number(url.searchParams.get('page'));
            await json(paged([{ ...payment, id: 51 + n }], n, 2, 11));
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/payment-history');
        const transaction = page.getByRole('listitem', { name: 'Giao dịch #51' });
        for (const amount of ['100.000đ', '70.000đ', '30.000đ']) {
          await expect(transaction.getByText(amount, { exact: true })).toBeVisible();
        }
        await expect(transaction.getByText('Mô phỏng', { exact: true })).toBeVisible();
        await expect(transaction.getByText('PARTIALLY_REFUNDED', { exact: true })).toHaveCount(0);
        const summary = page.getByRole('region', { name: 'Tổng quan trang 1' });
        await expect(summary.getByText('0đ', { exact: true })).toHaveCount(3);
        await page.getByRole('button', { name: 'Đã thanh toán', exact: true }).click();
        await expect(transaction).toHaveCount(0);
        await page.getByRole('button', { name: 'Đã hoàn tiền', exact: true }).click();
        await expect(transaction).toBeVisible();
        await page.getByRole('button', { name: 'Trang sau', exact: true }).click();
        await expect(page.getByRole('listitem', { name: 'Giao dịch #52' })).toBeVisible();
        await expect(page.getByRole('region', { name: 'Tổng quan trang 2' })).toBeVisible();
        await page.reload();
        assert.ok(calls.some((c) => c.path === '/payments/my' && c.params.page === '1'));
        assert.ok(calls.every((c) => !c.path.startsWith('/admin/payments')));
      },
    );
    await scenario(
      'Payment history loading then empty',
      {
        role: 'USER',
        route: async ({ path, json }) => {
          if (path === '/payments/my') {
            await new Promise((r) => setTimeout(r, 500));
            await json(paged([]));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/payment-history');
        await expect(page.getByRole('status')).toContainText('Đang tải');
        await expect(page.getByText('Chưa có giao dịch thanh toán.')).toBeVisible();
      },
    );
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        'Dashboard ' + role + ' exact scope/chart/top/reload',
        { role },
        async ({ page, calls }) => {
          await page.goto(base + '/admin');
          await expect(page.getByText('API TOP COURT', { exact: true })).toBeVisible();
          await expect(page.getByLabel('Biểu đồ doanh thu')).toBeVisible();
          await expect(page.getByText('Doanh thu ròng', { exact: true })).toBeVisible();
          assert.ok(
            calls
              .filter((c) => c.path.includes('/dashboard'))
              .every((c) => c.path.startsWith('/' + role.toLowerCase() + '/')),
          );
          await page.reload();
          await expect(page.getByText('API TOP COURT', { exact: true })).toBeVisible();
          await page.screenshot({
            path: resolve(out, 'dashboard-' + role + '.png'),
            fullPage: true,
          });
        },
      );
    await scenario(
      'Staff Dashboard no Admin fallback',
      { role: 'STAFF' },
      async ({ page, calls }) => {
        await page.goto(base + '/admin');
        await expect(page.getByRole('alert')).toContainText('Staff');
        assert.equal(calls.filter((c) => c.path.includes('/dashboard')).length, 0);
      },
    );
    for (const status of [401, 403, 500])
      await scenario(
        'Dashboard error ' + status,
        {
          route: async ({ path, json }) => {
            if (path.endsWith('/dashboard')) {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + '/admin');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByText('API TOP COURT', { exact: true })).toHaveCount(0);
        },
      );
    for (const route of ['/admin/vouchers', '/admin', '/payment-history'])
      await scenario('Session swap clears previous data ' + route, {}, async ({ page, calls }) => {
        await page.goto(base + route);
        await expect(
          page.getByRole('button', {
            name:
              route === '/admin' ? 'Tải lại tổng quan' : 'Tải lại dữ liệu',
            exact: true,
          }),
        ).toBeEnabled();
        await page.route('**/api/**', (r) =>
          r.fulfill({ status: 403, contentType: 'application/json', body: '{}' }),
        );
        await page.evaluate(
          (token) => {
            localStorage.setItem('accessToken', token);
            dispatchEvent(new Event('storage'));
          },
          jwt({ ...profile(), username: 'other-account' }),
        );
        await expect(page.getByRole('alert')).toBeVisible();
        await expect(page.getByText('API_REAL_41', { exact: true })).toHaveCount(0);
        await expect(page.getByText('API TOP COURT', { exact: true })).toHaveCount(0);
        await expect(page.getByText('MOCK-51', { exact: true })).toHaveCount(0);
        assert.ok(calls.length > 0);
      });
  } finally {
    await browser.close();
  }
});
