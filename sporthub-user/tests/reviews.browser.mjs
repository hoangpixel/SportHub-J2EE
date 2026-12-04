
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { mkdir, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';

const require = createRequire(import.meta.url);
const modulePath = process.env.PLAYWRIGHT_MODULE || 'playwright';
const { chromium } = require(modulePath);
const { expect } = require(modulePath + '/test');
const base = process.env.REVIEW_FRONTEND_URL || 'http://127.0.0.1:5173';
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname));
const output = resolve('../sporthub-api/target/r01-r02');
const token =
  'eyJhbGciOiJIUzI1NiJ9.' +
  Buffer.from(JSON.stringify({ sub: 'review-user', roles: ['ROLE_USER'] })).toString('base64url') +
  '.test';
const booking = {
  id: 71,
  userId: 12,
  status: 'COMPLETED',
  bookingCode: 'TEST-PRIVATE-BOOKING',
  bookingDate: '2026-11-01',
  details: [
    {
      courtId: 31,
      courtName: 'Test court',
      timeSlotId: 1,
      startTime: '18:00:00',
      endTime: '19:00:00',
    },
  ],
  totalAmount: 100000,
};
const review = {
  id: 21,
  userId: 12,
  username: 'review-user',
  bookingId: 71,
  courtId: 31,
  rating: 4,
  comment: 'API review text',
  createdAt: '2026-11-01T20:00:00',
  status: 'VISIBLE',
};
const paged = (content = [], number = 0, totalPages = 1) => ({
  content,
  number,
  last: number + 1 >= totalPages,
  totalPages,
  totalElements: content.length,
});
const writeUrl = '/review-court/write?bookingId=71&courtId=31';
const form = (page) => page.getByRole('region', { name: 'Viết đánh giá', exact: true });
const publicPanel = (page) => page.getByRole('region', { name: 'Đánh giá công khai' });
const history = (page) => page.getByRole('region', { name: 'Lịch sử đánh giá' });
const submit = (page) => form(page).getByRole('button', { name: 'Gửi đánh giá', exact: true });

test('Review browser regression with isolated API fixtures', async (t) => {
  const browser = await chromium.launch({
    channel: process.env.REVIEW_BROWSER_CHANNEL || 'msedge',
    headless: true,
  });
  await mkdir(output, { recursive: true });
  async function scenario(name, options, run) {
    await t.test(name, async () => {
      const context = await browser.newContext({ viewport: { width: 1365, height: 1000 } });
      if (options.auth !== false)
        await context.addInitScript((value) => localStorage.setItem('accessToken', value), token);
      const page = await context.newPage();
      const errors = [];
      const calls = [];
      let created = null;
      page.on('pageerror', (error) => errors.push(error.message));
      await page.route('**/api/**', async (route) => {
        if (!['localhost', '127.0.0.1'].includes(new URL(route.request().url()).hostname))
          return route.fulfill({ status: 200, contentType: 'application/json', body: '[]' });

        const request = route.request();
        const url = new URL(request.url());
        const path = url.pathname.replace('/api', '');
        calls.push({
          path,
          method: request.method(),
          headers: request.headers(),
          body: request.postDataJSON(),
        });
        const json = (body, status = 200) =>
          route.fulfill({ status, contentType: 'application/json', body: JSON.stringify(body) });
        const custom = await options.route?.({
          route,
          request,
          path,
          url,
          json,
          getCreated: () => created,
        });
        if (custom === true) return;
        if (path === '/users/me')
          return json({ id: 12, username: 'review-user', roles: [], permissions: [] });
        if (path === '/bookings/71') return json({ ...booking, ...options.booking });
        if (path === '/bookings/my')
          return json(paged(options.bookings || [{ ...booking, ...options.booking }]));
        if (path === '/reviews/my') return json(paged(created ? [created] : options.own || []));
        if (path === '/courts') return json(paged([{ id: 31, name: 'Test court' }]));
        if (/^\/courts\/\d+$/.test(path))
          return json({ id: Number(path.split('/')[2]), name: 'Test court' });
        if (/^\/courts\/\d+\/reviews$/.test(path))
          return json(paged(created ? [created] : options.public || []));
        if (/^\/courts\/\d+\/rating$/.test(path))
          return json(created?.rating ?? options.average ?? null);
        if (path === '/reviews' && request.method() === 'POST') {
          created = { ...review, ...request.postDataJSON() };
          return json(created, 201);
        }
        throw new Error('Unexpected API request: ' + request.method() + ' ' + path);
      });
      try {
        await run({ page, calls });
        assert.deepEqual(errors, [], 'No browser render exceptions');
      } finally {
        await context.close();
      }
    });
  }
  try {
    await scenario(
      'public route renders without authentication and sends no bearer',
      { auth: false, public: [review], average: 4 },
      async ({ page, calls }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(publicPanel(page).getByText('API review text')).toBeVisible();
        await expect(page.getByTestId('average-rating')).toHaveText('4.0');
        assert.equal(
          calls.some((call) => call.path === '/reviews/my'),
          false,
        );
        assert.ok(calls.every((call) => !call.headers.authorization));
        await page.screenshot({
          path: resolve(output, 'review-public-desktop.png'),
          fullPage: true,
        });
      },
    );
    await scenario(
      'public empty state and court discovery use API data',
      { auth: false },
      async ({ page }) => {
        await page.goto(base + '/review-court');
        await page.getByRole('button', { name: 'Test court', exact: true }).click();
        await expect(publicPanel(page).getByText('Chưa có đánh giá cho sân này.')).toBeVisible();
        await expect(page.getByTestId('average-rating')).toHaveText('—');
        assert.ok(page.url().endsWith('?courtId=31'));
      },
    );
    await scenario(
      'public loading and retry distinguish errors from empty',
      {
        auth: false,
        route: async ({ path, route, json }) => {
          if (path === '/courts/31/reviews') {
            await new Promise((done) => setTimeout(done, 350));
            await json({ message: 'Unavailable' }, 503);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(publicPanel(page).getByRole('status')).toBeVisible();
        await expect(publicPanel(page).getByRole('alert')).toBeVisible();
        await expect(publicPanel(page).getByText('Chưa có đánh giá cho sân này.')).toHaveCount(0);
        await expect(
          publicPanel(page).getByRole('button', { name: 'Tải lại đánh giá' }),
        ).toBeEnabled();
      },
    );
    await scenario(
      'expired authentication does not lock public reviews',
      {
        public: [review],
        average: 4,
        route: async ({ path, json }) => {
          if (path === '/users/me' || path === '/reviews/my') {
            await json({}, 401);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(publicPanel(page).getByText('API review text')).toBeVisible();
        await expect(history(page).getByRole('alert')).toContainText('đăng nhập');
        assert.ok(page.url().includes('/review-court'));
      },
    );
    await scenario(
      'write route requires login and preserves destination',
      { auth: false },
      async ({ page }) => {
        await page.goto(base + writeUrl);
        await expect(page).toHaveURL(/\/login$/);
        await expect(page.locator('#review-comment')).toHaveCount(0);
      },
    );
    await scenario(
      'completed own booking opens from My Bookings with correct IDs and reloads safely',
      {},
      async ({ page }) => {
        await page.goto(base + '/my-bookings');
        await page.getByRole('link', { name: 'Viết đánh giá', exact: true }).click();
        assert.ok(page.url().endsWith(writeUrl));
        await expect(submit(page)).toBeEnabled();
        await page.reload();
        await expect(submit(page)).toBeEnabled();
        await expect(form(page).getByText('TEST-PRIVATE-BOOKING')).toBeVisible();
      },
    );
    for (const status of ['PENDING', 'CONFIRMED'])
      await scenario(
        status + ' cannot open review form or show write link',
        { booking: { status } },
        async ({ page }) => {
          await page.goto(base + '/my-bookings');
          await expect(page.getByText('TEST-PRIVATE-BOOKING')).toBeVisible();
          await expect(page.getByRole('link', { name: 'Viết đánh giá', exact: true })).toHaveCount(
            0,
          );
          await page.goto(base + writeUrl);
          await expect(form(page).getByRole('alert')).toContainText('COMPLETED');
          await expect(submit(page)).toHaveCount(0);
        },
      );
    await scenario(
      'foreign booking returned to owner/admin is never displayed in form',
      { booking: { userId: 99 } },
      async ({ page }) => {
        await page.goto(base + writeUrl);
        await expect(form(page).getByRole('alert')).toContainText('chính mình');
        await expect(form(page).getByText('TEST-PRIVATE-BOOKING')).toHaveCount(0);
        await expect(submit(page)).toHaveCount(0);
      },
    );
    await scenario('court outside booking is rejected on direct URL', {}, async ({ page }) => {
      await page.goto(base + '/review-court/write?bookingId=71&courtId=32');
      await expect(form(page).getByRole('alert')).toContainText('Sân không thuộc');
      await expect(submit(page)).toHaveCount(0);
    });
    await scenario('invalid or missing URL IDs fail closed', {}, async ({ page, calls }) => {
      for (const query of [
        '',
        '?bookingId=-1&courtId=31',
        '?bookingId=71&courtId=abc',
        '?bookingId=9007199254740992&courtId=31',
      ]) {
        await page.goto(base + '/review-court/write' + query);
        await expect(form(page).getByRole('alert')).toContainText('không hợp lệ');
        await expect(submit(page)).toHaveCount(0);
      }
      assert.equal(calls.filter((call) => call.path.startsWith('/bookings/')).length, 0);
    });
    await scenario(
      'hidden review on a later history page blocks duplicates',
      {
        route: async ({ path, url, json }) => {
          if (path === '/reviews/my' && url.searchParams.get('size') === '100') {
            const page = Number(url.searchParams.get('page'));
            await json(paged(page === 1 ? [{ ...review, status: 'HIDDEN' }] : [], page, 2));
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + writeUrl);
        await expect(form(page).getByRole('alert')).toContainText('đã được đánh giá');
        await expect(submit(page)).toHaveCount(0);
        assert.equal(calls.filter((call) => call.path === '/reviews').length, 0);
        await page.goto(base + '/my-bookings');
        const view = page.getByRole('link', { name: 'Xem đánh giá', exact: true });
        const edit = page.getByRole('link', { name: 'Sửa đánh giá', exact: true });
        await expect(view).toHaveAttribute('href', '/review-court?bookingId=71');
        await expect(edit).toHaveAttribute('href', '/review-court?bookingId=71&edit=1');
        await edit.click();
        await expect(history(page).getByText('Đã ẩn', { exact: false })).toBeVisible();
        await expect(history(page).getByRole('combobox', { name: 'Số sao chỉnh sửa' })).toHaveValue(
          '4',
        );
        await expect(page.getByRole('link', { name: 'Viết đánh giá', exact: true })).toHaveCount(0);
      },
    );
    await scenario(
      'eligibility history failure never becomes permission to write',
      {
        route: async ({ path, json }) => {
          if (path === '/reviews/my') {
            await json({}, 503);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + writeUrl);
        await expect(form(page).getByRole('alert')).toBeVisible();
        await expect(submit(page)).toHaveCount(0);
        await page.goto(base + '/my-bookings');
        await expect(
          page.getByRole('button', { name: 'Tải lại trạng thái đánh giá' }),
        ).toBeVisible();
        await expect(page.getByRole('link', { name: 'Viết đánh giá', exact: true })).toHaveCount(0);
      },
    );
    await scenario(
      'rating 1-5, 2000 char limit, single POST under double click, refresh lists and duplicate guard',
      {
        route: async ({ path }) => {
          if (path === '/reviews') await new Promise((done) => setTimeout(done, 350));
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + writeUrl);
        await expect(submit(page)).toBeEnabled();
        for (let rating = 1; rating <= 5; rating++) {
          await form(page)
            .getByRole('button', { name: rating + ' sao', exact: true })
            .click();
          await expect(
            form(page).getByRole('button', { name: rating + ' sao', exact: true }),
          ).toHaveAttribute('aria-pressed', 'true');
        }
        await page.locator('#review-comment').fill('x'.repeat(2001));
        assert.equal((await page.locator('#review-comment').inputValue()).length, 2000);
        await form(page).getByRole('button', { name: '4 sao', exact: true }).click();
        await submit(page).evaluate((button) => {
          button.click();
          button.click();
        });
        await expect(
          form(page).getByRole('button', { name: 'Đang gửi đánh giá...' }),
        ).toBeDisabled();
        await expect(form(page).getByRole('status')).toContainText('thành công');
        const posts = calls.filter((call) => call.path === '/reviews');
        assert.equal(posts.length, 1);
        assert.deepEqual(Object.keys(posts[0].body).sort(), [
          'bookingId',
          'comment',
          'courtId',
          'rating',
        ]);
        assert.equal(posts[0].body.bookingId, 71);
        assert.equal(posts[0].body.courtId, 31);
        assert.equal(posts[0].body.rating, 4);
        assert.equal(posts[0].body.comment.length, 2000);
        await expect(page.getByTestId('average-rating')).toHaveText('4.0');
        await expect(history(page).locator('article')).toHaveCount(1);
        await page.reload();
        await expect(form(page).getByRole('alert')).toContainText('đã được đánh giá');
      },
    );
    await scenario('blank comment is allowed by backend contract', {}, async ({ page, calls }) => {
      await page.goto(base + writeUrl);
      await submit(page).click();
      await expect(form(page).getByRole('status')).toContainText('thành công');
      assert.equal(calls.find((call) => call.path === '/reviews').body.comment, '');
    });
    for (const status of [400, 401, 403, 404, 409])
      await scenario(
        'POST ' + status + ' has actionable error and safe submit state',
        {
          route: async ({ path, json }) => {
            if (path === '/reviews') {
              await json(
                { message: 'Validation failed', errors: { comment: 'Comment rejected' } },
                status,
              );
              return true;
            }
          },
        },
        async ({ page, calls }) => {
          await page.goto(base + writeUrl);
          await submit(page).click();
          await expect(form(page).getByRole('alert')).toBeVisible();
          if (status === 400) {
            await expect(form(page).getByRole('alert')).toContainText('Comment rejected');
            await expect(submit(page)).toBeEnabled();
          } else {
            await expect(submit(page)).toBeDisabled();
            await expect(
              form(page).getByRole('button', { name: 'Tải lại trạng thái' }),
            ).toBeVisible();
          }
          assert.equal(calls.filter((call) => call.path === '/reviews').length, 1);
        },
      );
    await scenario(
      'lost POST response locks retry until a fresh eligibility check',
      {
        route: async ({ path, route }) => {
          if (path === '/reviews') {
            await route.abort('failed');
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + writeUrl);
        await submit(page).click();
        await expect(form(page).getByRole('alert')).toContainText('kết nối');
        await expect(submit(page)).toBeDisabled();
        assert.equal(calls.filter((call) => call.path === '/reviews').length, 1);
        await form(page).getByRole('button', { name: 'Tải lại trạng thái' }).click();
        await expect(submit(page)).toBeEnabled();
      },
    );
    await scenario(
      'lost response after server commit is detected instead of reposting',
      {
        route: async ({ path, route, json }) => {
          if (path === '/reviews') {
            await route.abort('failed');
            return true;
          }
          if (path === '/reviews/my' && optionsCommitted) {
            await json(paged([review]));
            return true;
          }
        },
      },
      async ({ page, calls }) => {
        optionsCommitted = false;
        await page.goto(base + writeUrl);
        await submit(page).click();
        await expect(submit(page)).toBeDisabled();
        optionsCommitted = true;
        await form(page).getByRole('button', { name: 'Tải lại trạng thái' }).click();
        await expect(form(page).getByRole('alert')).toContainText('đã được đánh giá');
        assert.equal(calls.filter((call) => call.path === '/reviews').length, 1);
      },
    );
    await scenario(
      'own hidden history is separate from public visible list',
      { own: [{ ...review, status: 'HIDDEN' }] },
      async ({ page }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(history(page).getByText('API review text')).toBeVisible();
        await expect(history(page).getByText(/Đã ẩn/)).toBeVisible();
        await expect(publicPanel(page).locator('article')).toHaveCount(0);
      },
    );
    await scenario(
      'public and own history paginate independently with API pages',
      {
        route: async ({ path, url, json }) => {
          if (path === '/reviews/my' || path === '/courts/31/reviews') {
            const page = Number(url.searchParams.get('page'));
            await json(
              paged(
                [
                  {
                    ...review,
                    comment: (path === '/reviews/my' ? 'Own' : 'Public') + ' page ' + page,
                  },
                ],
                page,
                2,
              ),
            );
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(history(page).getByText('Own page 0')).toBeVisible();
        await history(page).getByRole('button', { name: 'Trang sau' }).click();
        await expect(history(page).getByText('Own page 1')).toBeVisible();
        await expect(publicPanel(page).getByText('Public page 0')).toBeVisible();
        await publicPanel(page).getByRole('button', { name: 'Trang sau' }).click();
        await expect(publicPanel(page).getByText('Public page 1')).toBeVisible();
      },
    );
    for (const status of [401, 403, 404])
      await scenario(
        'GET booking ' + status + ' exposes no private booking details',
        {
          route: async ({ path, json }) => {
            if (path === '/bookings/71') {
              await json({}, status);
              return true;
            }
          },
        },
        async ({ page }) => {
          await page.goto(base + writeUrl);
          await expect(form(page).getByRole('alert')).toBeVisible();
          await expect(form(page).getByText('TEST-PRIVATE-BOOKING')).toHaveCount(0);
          await expect(submit(page)).toHaveCount(0);
          if (status === 401)
            await expect(form(page).getByRole('link', { name: 'Đăng nhập lại' })).toBeVisible();
        },
      );
    await scenario(
      'nonexistent public court displays 404 without redirect',
      {
        auth: false,
        route: async ({ path, json }) => {
          if (path.startsWith('/courts/31')) {
            await json({}, 404);
            return true;
          }
        },
      },
      async ({ page }) => {
        await page.goto(base + '/review-court?courtId=31');
        await expect(publicPanel(page).getByRole('alert')).toContainText('Không tìm thấy');
        await expect(page).toHaveURL(/review-court/);
      },
    );
    await scenario(
      'leaving while POST is pending cannot update another page',
      {
        route: async ({ path }) => {
          if (path === '/reviews') await new Promise((done) => setTimeout(done, 350));
        },
      },
      async ({ page, calls }) => {
        await page.goto(base + writeUrl);
        await submit(page).click();
        await form(page).getByRole('link', { name: 'Về lịch đặt của tôi' }).click();
        await expect(page).toHaveURL(/my-bookings/);
        await expect(page.getByText('TEST-PRIVATE-BOOKING')).toBeVisible();
        assert.equal(calls.filter((call) => call.path === '/reviews').length, 1);
        await expect(page.getByText('Đã gửi đánh giá thành công. Cảm ơn bạn!')).toHaveCount(0);
      },
    );
    await scenario(
      'mobile layout stays inside viewport',
      { public: [{ ...review, comment: 'long'.repeat(500) }], average: 4 },
      async ({ page }) => {
        await page.setViewportSize({ width: 390, height: 844 });
        await page.goto(base + '/review-court?courtId=31');
        await expect(publicPanel(page).locator('article')).toHaveCount(1);
        assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
        await page.screenshot({
          path: resolve(output, 'review-public-mobile.png'),
          fullPage: true,
        });
      },
    );
  } finally {
    await browser.close();
  }
});

let optionsCommitted = false;
