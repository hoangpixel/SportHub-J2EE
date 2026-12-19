import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
const require = createRequire(import.meta.url),
  modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath),
  { expect } = require(modulePath + '/test');
const base = 'http://127.0.0.1:5173',
  output = resolve('../sporthub-api/target/admin-review-audit');
const profile = (
  role = 'ADMIN',
  permissions = role === 'OWNER' ? ['VIEW_OWNER_DASHBOARD'] : ['MODERATE_REVIEWS'],
) => ({ id: 12, username: 'review-' + role, roles: [role], permissions });
const jwt = (value) =>
  'eyJhbGciOiJIUzI1NiJ9.' +
  Buffer.from(
    JSON.stringify({
      sub: value.username,
      roles: value.roles.map((r) => 'ROLE_' + r),
      permissions: value.permissions,
    }),
  ).toString('base64url') +
  '.test';
const fixture = {
  id: 81,
  bookingId: 91,
  courtId: 21,
  userId: 31,
  username: 'real-reviewer',
  rating: 4,
  comment: 'API-REVIEW-COMMENT',
  status: 'VISIBLE',
  createdAt: '2026-11-10T10:15:00',
  updatedAt: null,
};
const paged = (content, number = 0, totalPages = 1, totalElements = content.length) => ({
  content,
  number,
  totalPages,
  totalElements,
  last: number + 1 >= totalPages,
});
const choose = (page, id = 21) =>
  page.getByRole('button', { name: 'Xem đánh giá sân ' + id, exact: true }).click();
const open = (page, id = 81) =>
  page.getByRole('button', { name: 'Xem đánh giá ' + id, exact: true }).click();
const confirm = (page) =>
  page.getByRole('button', { name: 'Xác nhận đổi trạng thái', exact: true });
const dialog = (page) => page.getByRole('dialog', { name: 'Xác nhận kiểm duyệt', exact: true });
const refresh = (page) => page.getByRole('button', { name: 'Tải lại dữ liệu', exact: true });

test('Admin Review browser fixtures', async (t) => {
  await mkdir(output, { recursive: true });
  const browser = await chromium.launch({ channel: 'msedge', headless: true });
  async function scenario(name, options, run) {
    await t.test(name, async () => {
      const current = options.profile || profile(options.role);
      const context = await browser.newContext({
        viewport: { width: 1440, height: 1000 },
        timezoneId: 'America/Los_Angeles',
      });
      if (!options.guest)
        await context.addInitScript(
          (token) => localStorage.setItem('accessToken', token),
          jwt(options.claims || current),
        );
      const page = await context.newPage(),
        calls = [],
        errors = [];
      let rows = options.rows || [{ ...fixture, ...options.review }];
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
          body: request.postDataJSON(),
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
            calls,
          })
        )
          return;
        if (path === '/users/me') return json(current);
        if (['/owner/reviews', '/admin/reviews'].includes(path)) return json(paged(rows));
        if (request.method() === 'PUT' && path === '/admin/reviews/81/status') {
          rows = rows.map((row) =>
            row.id === 81
              ? { ...row, status: request.postDataJSON().status, updatedAt: '2026-11-10T11:00:00' }
              : row,
          );
          return json(rows[0]);
        }
        if (options.guest || options.role === 'USER') return json([]);
        throw new Error('Unexpected Review request ' + request.method() + ' ' + path);
      });
      try {
        await run({ page, calls });
        assert.deepEqual(errors, []);
      } finally {
        await context.close();
      }
    });
  }
  try {
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        role + ' endpoint/query/DTO/detail and read permissions',
        { role },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/reviews');
          await choose(page);
          await open(page);
          const sheet = page.getByRole('dialog', { name: 'Chi tiết đánh giá #81' });
          await expect(sheet.getByText(fixture.comment)).toBeVisible();
          await expect(sheet.getByText('2026-11-10 10:15:00')).toBeVisible();
          assert.ok(
            calls
              .filter((c) => c.path.endsWith('/reviews'))
              .every(
                (c) =>
                  c.path === '/' + role.toLowerCase() + '/reviews' &&
                  c.params.page === '0' &&
                  c.params.size === '10',
              ),
          );
          await sheet.getByRole('button', { name: 'Close', exact: true }).click();
          await expect(
            page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }),
          ).toHaveCount(role === 'ADMIN' ? 1 : 0);
          await expect(page.getByRole('button', { name: /Phản hồi|Gửi phản hồi/ })).toHaveCount(0);
          await page.screenshot({
            path: resolve(output, 'review-' + role.toLowerCase() + '-desktop.png'),
            fullPage: true,
            animations: 'disabled',
          });
        },
      );
    await scenario(
      'hide/show persists through server readback and browser reload; double click one PUT',
      {},
      async ({ page, calls }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await expect(dialog(page)).toBeVisible();
        await dialog(page).getByRole('button', { name: 'Hủy', exact: true }).click();
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 0);
        for (const [label, status] of [
          ['Ẩn', 'HIDDEN'],
          ['Hiện', 'VISIBLE'],
        ]) {
          await page.getByRole('button', { name: label + ' đánh giá 81', exact: true }).click();
          await confirm(page).evaluate((button) => {
            button.click();
            button.click();
          });
          await expect(page.getByRole('status')).toContainText('Đã xác minh trạng thái ' + status);
          await page.reload();
          await choose(page);
          await expect(page.getByText(new RegExp('· ' + status + '$'))).toBeVisible();
        }
        const puts = calls.filter((c) => c.method === 'PUT');
        assert.equal(puts.length, 2);
        assert.deepEqual(
          puts.map((c) => c.body),
          [{ status: 'HIDDEN' }, { status: 'VISIBLE' }],
        );
        assert.ok(
          calls.filter((c) => c.path === '/admin/reviews' && c.method === 'GET').length >= 5,
        );
      },
    );
    await scenario(
      'search/filter only current page, hidden history and null comment',
      {
        rows: [
          fixture,
          { ...fixture, id: 82, courtId: 22, status: 'HIDDEN', rating: 2, comment: null },
        ],
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await page.getByLabel('Lọc trạng thái đánh giá').selectOption('HIDDEN');
        await choose(page, 22);
        await expect(page.getByText('Không có bình luận.')).toBeVisible();
        await expect(page.getByText('API-REVIEW-COMMENT')).toHaveCount(0);
        await page.getByLabel('Lọc số sao').selectOption('2');
        await page.getByLabel('Tìm đánh giá').fill('91');
        await expect(
          page.getByRole('button', { name: 'Xem đánh giá 82', exact: true }),
        ).toBeVisible();
        await page.getByLabel('Tìm đánh giá').fill('missing');
        await expect(page.getByText('Không có đánh giá phù hợp trong trang này.')).toBeVisible();
      },
    );
    await scenario(
      'pagination uses backend page/size and replaces old court data',
      {
        route: async ({ path, url, json }) => {
          if (path === '/admin/reviews') {
            const n = Number(url.searchParams.get('page'));
            await json(paged([{ ...fixture, id: 81 + n, courtId: 21 + n }], n, 2, 11));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await page.getByRole('button', { name: 'Trang sau' }).click();
        await choose(page, 22);
        await open(page, 82);
        await expect(page.getByRole('dialog', { name: 'Chi tiết đánh giá #82' })).toBeVisible();
        await page.getByRole('button', { name: 'Close', exact: true }).click();
        await expect(page.getByRole('button', { name: 'Trang sau' })).toBeDisabled();
        await page.getByRole('button', { name: 'Trang trước' }).click();
        await choose(page);
        await open(page);
      },
    );
    await scenario(
      'loading and empty are distinct',
      {
        rows: [],
        route: async ({ path }) => {
          if (path.endsWith('/reviews')) await new Promise((done) => setTimeout(done, 400));
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await expect(page.getByRole('status')).toContainText('Đang tải');
        await expect(page.getByText('Chưa có đánh giá trong trang/phạm vi này.')).toBeVisible();
      },
    );
    for (const status of [400, 401, 403, 404, 409, 500, 503])
      await scenario(
        'list HTTP ' + status + ' clears private rows',
        {
          route: async ({ path, json }) => {
            if (path.endsWith('/reviews')) {
              await json({ message: 'SECRET-FOREIGN-REVIEW' }, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + '/admin/reviews');
          await expect(page.getByRole('alert')).toBeVisible();
          await expect(page.getByText('SECRET-FOREIGN-REVIEW')).toHaveCount(0);
          await expect(page.getByRole('button', { name: /^Xem đánh giá/ })).toHaveCount(0);
          if (status === 401)
            await expect(page.getByRole('link', { name: 'Đăng nhập lại' })).toBeVisible();
        },
      );
    for (const status of [400, 401, 403, 404, 409, 500])
      await scenario(
        'mutation HTTP ' + status + ' reads server, never optimistic or retries',
        {
          route: async ({ request, json }) => {
            if (request.method() === 'PUT') {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/reviews');
          await choose(page);
          await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
          await confirm(page).click();
          await expect(page.getByRole('status')).toContainText(
            'Trạng thái đọc lại từ server: VISIBLE',
          );
          assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
          await expect(
            page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }),
          ).toBeVisible();
        },
      );
    await scenario(
      'network list never falls back to mock',
      {
        route: async ({ path, route }) => {
          if (path.endsWith('/reviews')) {
            await route.abort();
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await expect(page.getByRole('alert')).toContainText('Mất kết nối');
      },
    );
    for (const timeout of [false, true])
      await scenario(
        'committed mutation response lost; timeout=' + timeout + ' recovers with GET only',
        {
          route: async ({ request, rows, setRows, route }) => {
            if (request.method() === 'PUT') {
              setRows(rows.map((row) => ({ ...row, status: 'HIDDEN' })));
              if (timeout) await new Promise((done) => setTimeout(done, 21000));
              try {
                await route.abort();
              } catch {}
              return true;
            }
          },
        },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/reviews');
          await choose(page);
          await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
          await confirm(page).click();
          await expect(page.getByRole('status')).toContainText(
            'Trạng thái đọc lại từ server: HIDDEN',
            { timeout: 26000 },
          );
          assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
          await expect(
            page.getByRole('button', { name: 'Hiện đánh giá 81', exact: true }),
          ).toBeVisible();
        },
      );
    let failedRead = false;
    await scenario(
      'readback failure clears rows and requires refresh',
      {
        route: async ({ request, path, json }) => {
          if (request.method() === 'PUT') failedRead = true;
          if (failedRead && path === '/admin/reviews') {
            await json({}, 503);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await confirm(page).click();
        await expect(page.getByRole('status')).toContainText('Chưa xác minh');
        await expect(page.getByRole('alert')).toBeVisible();
        await expect(page.getByText(fixture.comment)).toHaveCount(0);
        failedRead = false;
        await refresh(page).click();
        await expect(page.getByText(fixture.comment)).toBeVisible();
      },
    );
    await scenario(
      'concurrent opposite state is reported as observed, not success',
      {
        route: async ({ request, json }) => {
          if (request.method() === 'PUT') {
            await json({ ...fixture, status: 'HIDDEN' });
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await confirm(page).click();
        await expect(page.getByRole('status')).toContainText(
          'Trạng thái đọc lại từ server: VISIBLE',
        );
        await expect(page.getByText('Đã xác minh trạng thái HIDDEN')).toHaveCount(0);
      },
    );
    for (const role of ['OWNER', 'ADMIN'])
      await scenario(
        role + ' profile missing permission rejected despite stale JWT permission',
        { profile: profile(role, []), claims: profile(role) },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/reviews');
          await expect(page.getByRole('alert')).toContainText('VIEW_OWNER_DASHBOARD');
          assert.equal(calls.filter((c) => c.path.endsWith('/reviews')).length, 0);
        },
      );
    await scenario(
      'Staff not supported even with stale Admin claims',
      { profile: profile('STAFF'), claims: profile('ADMIN') },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/reviews');
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        assert.equal(calls.filter((c) => c.path.endsWith('/reviews')).length, 0);
      },
    );
    for (const guest of [true, false])
      await scenario(
        guest ? 'guest login' : 'User denied admin route',
        { guest, role: 'USER' },
        async ({ page, calls }) => {
          await page.goto(base + '/admin/reviews');
          await expect(page).toHaveURL(base + (guest ? '/login' : '/'));
          assert.equal(calls.filter((c) => c.path.endsWith('/reviews')).length, 0);
        },
      );
    await scenario(
      'same-tab account swap removes previous detail/profile/data',
      {
        role: 'OWNER',
        route: async ({ path, request, json }) => {
          if (request.headers().authorization === 'Bearer ' + jwt(profile('STAFF'))) {
            assert.equal(path, '/users/me');
            await json(profile('STAFF'));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await open(page);
        await page.evaluate(
          (token) => localStorage.setItem('accessToken', token),
          jwt(profile('STAFF')),
        );
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        await expect(page.getByRole('dialog')).toHaveCount(0);
        await expect(page.getByText(fixture.comment)).toHaveCount(0);
        await expect(page.locator('header').getByText('review-OWNER', { exact: true })).toHaveCount(
          0,
        );
        await expect(
          page.locator('header').getByText('review-STAFF', { exact: true }),
        ).toBeVisible();
      },
    );
    await scenario(
      'late previous session list is discarded',
      {
        route: async ({ path, request, json }) => {
          if (
            path === '/users/me' &&
            request.headers().authorization === 'Bearer ' + jwt(profile('STAFF'))
          ) {
            await json(profile('STAFF'));
            return true;
          }
          if (path.endsWith('/reviews')) {
            await new Promise((done) => setTimeout(done, 900));
            await json(paged([fixture]));
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await expect(page.getByRole('status')).toContainText('Đang tải');
        await page.evaluate(
          (token) => {
            localStorage.setItem('accessToken', token);
            window.dispatchEvent(new Event('storage'));
          },
          jwt(profile('STAFF')),
        );
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        await page.waitForTimeout(1100);
        await expect(page.getByRole('button', { name: /^Xem đánh giá/ })).toHaveCount(0);
      },
    );
    let moved = false;
    await scenario(
      'readback finds review moved to another server page',
      {
        route: async ({ path, request, url, json }) => {
          if (request.method() === 'PUT') {
            moved = true;
            await json({ ...fixture, status: 'HIDDEN' });
            return true;
          }
          if (moved && path === '/admin/reviews') {
            const scanning = url.searchParams.get('size') === '100';
            await json(
              paged(
                scanning ? [{ ...fixture, status: 'HIDDEN' }] : [{ ...fixture, id: 99 }],
                0,
                2,
                11,
              ),
            );
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await confirm(page).click();
        await expect(page.getByRole('status')).toContainText('Đã xác minh trạng thái HIDDEN');
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
        assert.ok(calls.some((c) => c.path === '/admin/reviews' && c.params.size === '100'));
      },
    );
    await scenario(
      'late mutation from previous session cannot restore Admin data or notice',
      {
        route: async ({ path, request, json }) => {
          if (
            path === '/users/me' &&
            request.headers().authorization === 'Bearer ' + jwt(profile('STAFF'))
          ) {
            await json(profile('STAFF'));
            return true;
          }
          if (request.method() === 'PUT') {
            await new Promise((done) => setTimeout(done, 900));
            await json({ ...fixture, status: 'HIDDEN' });
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await confirm(page).click();
        await page.evaluate(
          (token) => {
            localStorage.setItem('accessToken', token);
            window.dispatchEvent(new Event('storage'));
          },
          jwt(profile('STAFF')),
        );
        await expect(page.getByRole('status')).toContainText('Staff chưa được hỗ trợ');
        await page.waitForTimeout(1100);
        await expect(page.getByText(fixture.comment)).toHaveCount(0);
        await expect(page.getByText(/Đã xác minh trạng thái/)).toHaveCount(0);
        assert.equal(calls.filter((c) => c.method === 'PUT').length, 1);
      },
    );
    await scenario(
      'Owner A to Owner B uses new bearer and never retains A review',
      {
        role: 'OWNER',
        route: async ({ path, request, json }) => {
          if (
            request.headers().authorization ===
            'Bearer ' + jwt({ ...profile('OWNER'), username: 'review-OWNER-B' })
          ) {
            await json(
              path === '/users/me'
                ? { ...profile('OWNER'), username: 'review-OWNER-B' }
                : paged([]),
            );
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/admin/reviews');
        await choose(page);
        await open(page);
        await page.evaluate(
          (token) => {
            localStorage.setItem('accessToken', token);
            window.dispatchEvent(new Event('storage'));
          },
          jwt({ ...profile('OWNER'), username: 'review-OWNER-B' }),
        );
        await expect(page.getByText('Chưa có đánh giá trong trang/phạm vi này.')).toBeVisible();
        await expect(page.getByText(fixture.comment)).toHaveCount(0);
        await expect(page.getByRole('dialog')).toHaveCount(0);
      },
    );
    for (const invalid of [{ id: '81' }, { rating: 6 }, { status: 'DELETED' }])
      await scenario(
        'malformed DTO fails closed ' + JSON.stringify(invalid),
        { review: invalid },
        async ({ page }) => {
          await page.goto(base + '/admin/reviews');
          await expect(page.getByRole('alert')).toContainText('contract');
          await expect(page.getByRole('button', { name: /^Xem đánh giá/ })).toHaveCount(0);
        },
      );
    await scenario(
      'mobile cards/detail/modal fit viewport with long content',
      { review: { comment: 'x'.repeat(400) } },
      async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(base + '/admin/reviews');
        await choose(page);
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({
          path: resolve(output, 'review-mobile.png'),
          fullPage: true,
          animations: 'disabled',
        });
        await open(page);
        assert.ok(
          await page.getByRole('dialog').evaluate((node) => node.scrollWidth <= innerWidth),
        );
        await page.getByRole('button', { name: 'Close', exact: true }).click();
        await page.getByRole('button', { name: 'Ẩn đánh giá 81', exact: true }).click();
        await expect(dialog(page)).toBeVisible();
        assert.ok(await dialog(page).evaluate((node) => node.scrollWidth <= innerWidth));
      },
    );
  } finally {
    await browser.close();
  }
});
