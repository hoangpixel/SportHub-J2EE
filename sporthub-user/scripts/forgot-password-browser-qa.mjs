

import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { createServer } from 'vite';

const root = fileURLToPath(new URL('..', import.meta.url));
const output = path.resolve(
  root,
  '../.audit-local/email-browser-qa-' + new Date().toISOString().replace(/[:.]/g, '-'),
);
await fs.mkdir(output, { recursive: false });
const report = {
  kind: 'REAL_HEADLESS_EDGE_WITH_MOCK_API_ONLY',
  runnerPid: process.pid,
  startedAtUtc: new Date().toISOString(),
  output,
  checks: [],
  screenshots: [],
  apiRequests: [],
  blockedRequests: [],
  pageErrors: [],
};
report.contrast = [];
let server, browser, cdp;
const pause = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
class Cdp {
  constructor(socket) {
    this.socket = socket;
    this.next = 0;
    this.pending = new Map();
    this.listeners = new Map();
    socket.addEventListener('message', (event) => {
      const data = JSON.parse(event.data);
      if (data.id) {
        const p = this.pending.get(data.id);
        if (!p) return;
        this.pending.delete(data.id);
        clearTimeout(p.timer);
        data.error ? p.reject(Error(JSON.stringify(data.error))) : p.resolve(data.result);
      } else
        for (const listener of this.listeners.get(data.method) || [])
          Promise.resolve(listener(data.params)).catch((error) => {
            report.pageErrors.push({ source: 'qa-transport', message: error.message });
          });
    });
  }
  on(name, fn) {
    this.listeners.set(name, [...(this.listeners.get(name) || []), fn]);
  }
  call(method, params = {}) {
    return new Promise((resolve, reject) => {
      const id = ++this.next;
      const timer = setTimeout(() => {
        this.pending.delete(id);
        reject(Error('CDP timeout: ' + method));
      }, 20000);
      this.pending.set(id, { resolve, reject, timer });
      this.socket.send(JSON.stringify({ id, method, params }));
    });
  }
}
async function evaluate(expression) {
  const r = await cdp.call('Runtime.evaluate', {
    expression,
    returnByValue: true,
    awaitPromise: true,
  });
  if (r.exceptionDetails)
    throw Error(r.exceptionDetails.text + ': ' + r.exceptionDetails.exception?.description);
  return r.result.value;
}
async function wait(expression, label) {
  const until = Date.now() + 15000;
  while (Date.now() < until) {
    if (await evaluate(expression)) return;
    await pause(60);
  }
  throw Error('UI wait failed: ' + label);
}
const field = (label) =>
  `Array.from(document.querySelectorAll('label')).find(e=>e.textContent.trim()===${JSON.stringify(label)})?.querySelector('input')`;
const button = (name) =>
  `Array.from(document.querySelectorAll('button')).find(e=>e.textContent.trim()===${JSON.stringify(name)})`;
async function click(expression) {
  const point = await evaluate(
    `(()=>{const e=${expression};if(!e||e.disabled)throw Error('Missing/disabled click target');e.scrollIntoView({block:'center'});const r=e.getBoundingClientRect();return{x:r.x+r.width/2,y:r.y+r.height/2}})()`,
  );
  await cdp.call('Input.dispatchMouseEvent', {
    type: 'mousePressed',
    ...point,
    button: 'left',
    clickCount: 1,
  });
  await cdp.call('Input.dispatchMouseEvent', {
    type: 'mouseReleased',
    ...point,
    button: 'left',
    clickCount: 1,
  });
}
async function key(key, code = key, modifiers = 0) {
  const virtual = { Tab: 9, Enter: 13, Backspace: 8, a: 65 }[key];
  await cdp.call('Input.dispatchKeyEvent', {
    type: 'keyDown',
    key,
    code,
    modifiers,
    windowsVirtualKeyCode: virtual,
    ...(key === 'Enter' ? { text: '\r', unmodifiedText: '\r' } : {}),
  });
  await cdp.call('Input.dispatchKeyEvent', {
    type: 'keyUp',
    key,
    code,
    modifiers,
    windowsVirtualKeyCode: virtual,
  });
}
async function fill(label, value) {
  await evaluate(`(()=>{const e=${field(label)};e.focus();e.select();})()`);
  await cdp.call('Input.insertText', { text: value });
}
async function check(name, work) {
  try {
    await work();
    report.checks.push({ name, status: 'PASS' });
    console.log('PASS ' + name);
  } catch (error) {
    report.checks.push({ name, status: 'FAIL', message: error.message });
    throw error;
  }
}
async function screenshot(name) {
  const file = name + '.png';
  const image = await cdp.call('Page.captureScreenshot', {
    format: 'png',
    captureBeyondViewport: false,
  });
  await fs.writeFile(path.join(output, file), Buffer.from(image.data, 'base64'));
  report.screenshots.push(file);
}
async function layout() {
  return evaluate(
    `(()=>{const r=document.querySelector('main section').getBoundingClientRect();return{viewport:innerWidth,documentWidth:document.documentElement.scrollWidth,left:r.left,right:r.right}})()`,
  );
}
async function focused(label) {
  return evaluate(`document.activeElement===${field(label)}`);
}
async function errorContrast(name) {
  const colors = await evaluate(
    `(()=>{const e=document.querySelector('[role=alert]'),card=document.querySelector('main section');const c=document.createElement('canvas');c.width=c.height=1;const ctx=c.getContext('2d');const rgb=color=>{ctx.clearRect(0,0,1,1);ctx.fillStyle=color;ctx.fillRect(0,0,1,1);return Array.from(ctx.getImageData(0,0,1,1).data).slice(0,3)};return{foreground:rgb(getComputedStyle(e).color),background:rgb(getComputedStyle(card).backgroundColor)}})()`,
  );
  const luminance = (rgb) =>
    rgb
      .map((c) => c / 255)
      .map((c) => (c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4))
      .reduce((n, c, i) => n + c * [0.2126, 0.7152, 0.0722][i], 0);
  const a = luminance(colors.foreground),
    b = luminance(colors.background),
    ratio = (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
  report.contrast.push({ name, ...colors, ratio });
  assert.ok(ratio >= 4.5, 'Error text contrast ' + ratio.toFixed(2) + ' < 4.5');
}
let mock = {};
function resetMock() {
  mock = { requests: 0, nonce: '', hold: null, paused: null, nextFailure: null };
}
async function respond(event) {
  const url = new URL(event.request.url);
  if (url.origin !== origin) {
    report.blockedRequests.push({ origin: url.origin, path: url.pathname });
    return cdp.call('Fetch.failRequest', {
      requestId: event.requestId,
      errorReason: 'BlockedByClient',
    });
  }
  if (!url.pathname.startsWith('/api/'))
    return cdp.call('Fetch.continueRequest', { requestId: event.requestId });
  assert.equal(event.request.method, 'POST', 'Only mock reset POSTs permitted');
  const action = url.pathname.replace('/api/auth/password-reset/', '');
  assert.ok(['request', 'verify', 'reset'].includes(action), 'Unexpected API: ' + url.pathname);

  if (!event.qaLogged) {
    report.apiRequests.push({ action, atUtc: new Date().toISOString() });
    event.qaLogged = true;
  }
  if (mock.hold === action) {
    mock.paused = event;
    return;
  }
  if (mock.nextFailure?.action === action) {
    const failure = mock.nextFailure;
    mock.nextFailure = null;
    if (failure.network)
      return cdp.call('Fetch.failRequest', {
        requestId: event.requestId,
        errorReason: 'ConnectionFailed',
      });
    return fulfill(event, failure.status, { message: 'synthetic-provider-detail-must-not-render' });
  }
  const body = JSON.parse(event.request.postData || '{}');
  if (action === 'request') {
    mock.requests++;
    mock.nonce = `00000000-0000-0000-0000-${String(mock.requests).padStart(12, '0')}`;
    return fulfill(event, 202, {
      message: 'Generic response',
      expiresInSeconds: 300,
      resendAfterSeconds: 60,
      challengeId: mock.nonce,
    });
  }
  if (action === 'verify') {
    if (body.otp !== '246810' || body.challengeId !== mock.nonce)
      return fulfill(event, 400, { message: 'synthetic-provider-detail-must-not-render' });
    return fulfill(event, 200, { resetToken: 'A'.repeat(43), expiresInSeconds: 300 });
  }
  return fulfill(event, 200, {
    message: 'Mock reset complete; no account/password exists or changes.',
  });
}
function fulfill(event, status, body) {
  return cdp.call('Fetch.fulfillRequest', {
    requestId: event.requestId,
    responseCode: status,
    responseHeaders: [
      { name: 'Content-Type', value: 'application/json' },
      { name: 'Cache-Control', value: 'no-store' },
    ],
    body: Buffer.from(JSON.stringify(body)).toString('base64'),
  });
}
let origin;
async function openReset() {
  resetMock();
  await cdp.call('Page.navigate', { url: origin + '/__qa/password-reset' });
  await wait(`!!document.querySelector('a.auth-forgot-link')`, 'login entry');
  await click(`document.querySelector('a.auth-forgot-link')`);
  await wait(`!!${field('Email đã đăng ký')}`, 'email form');
}
async function requestOtp() {
  await fill('Email đã đăng ký', 'browser-fixture@example.invalid');
  await click(button('Gửi mã xác thực'));
  await wait(`!!${field('Mã xác thực 6 chữ số')}`, 'OTP form');
}
async function verifyOtp() {
  await fill('Mã xác thực 6 chữ số', '246810');
  await click(button('Xác thực mã'));
  await wait(`!!${field('Mật khẩu mới')}`, 'password form');
}
async function advance(ms) {
  await evaluate(`window.__qaAdvance(${ms})`);
  await pause(1100);
}

try {
  const edge = 'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe';
  await fs.access(edge);
  server = await createServer({
    root,
    envDir: false,
    define: {
      'import.meta.env.VITE_API_BASE_URL': JSON.stringify('/api'),
      'import.meta.env.VITE_GOOGLE_CLIENT_ID': JSON.stringify(''),
    },
    server: { host: '127.0.0.1', port: 0, hmr: false },
    plugins: [
      {
        name: 'local-forgot-password-qa-only',
        configureServer(vite) {
          vite.middlewares.use(async (req, res, next) => {
            if (req.url?.split('?')[0] !== '/__qa/password-reset') return next();
            const html = await vite.transformIndexHtml(
              '/__qa/password-reset',
              '<!doctype html><html lang="vi"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>SportHub Mock Password Reset QA</title></head><body><div id="root"></div><script type="module" src="/scripts/forgot-password-browser-qa-entry.jsx"></script></body></html>',
            );
            res.setHeader('Content-Type', 'text/html; charset=utf-8');
            res.end(html);
          });
        },
      },
    ],
  });
  await server.listen();
  origin = `http://127.0.0.1:${server.httpServer.address().port}`;
  report.localOrigin = origin;
  browser = spawn(
    edge,
    [
      '--headless=new',
      '--disable-gpu',
      '--no-first-run',
      '--no-default-browser-check',
      '--disable-background-networking',
      '--disable-component-update',
      '--disable-sync',
      '--remote-debugging-port=0',
      '--user-data-dir=' + path.join(output, 'edge-profile'),
      'about:blank',
    ],
    { windowsHide: true, stdio: 'ignore' },
  );
  report.browserPid = browser.pid;
  const portFile = path.join(output, 'edge-profile', 'DevToolsActivePort');
  let port;
  for (let i = 0; i < 200; i++) {
    try {
      port = Number((await fs.readFile(portFile, 'utf8')).split('\n')[0]);
      break;
    } catch {
      await pause(100);
    }
  }
  assert.ok(port, 'Isolated Edge did not start remote debugging');
  const page = await (
    await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, { method: 'PUT' })
  ).json();
  const socket = new WebSocket(page.webSocketDebuggerUrl);
  await new Promise((resolve, reject) => {
    socket.addEventListener('open', resolve, { once: true });
    socket.addEventListener('error', reject, { once: true });
  });
  cdp = new Cdp(socket);
  report.browserVersion = await cdp.call('Browser.getVersion');
  await cdp.call('Page.enable');
  await cdp.call('Runtime.enable');
  await cdp.call('Accessibility.enable');
  cdp.on('Runtime.exceptionThrown', (p) =>
    report.pageErrors.push({
      source: 'page',
      message: p.exceptionDetails.exception?.description || p.exceptionDetails.text,
    }),
  );
  cdp.on('Fetch.requestPaused', respond);
  await cdp.call('Fetch.enable', { patterns: [{ urlPattern: '*', requestStage: 'Request' }] });
  await cdp.call('Page.addScriptToEvaluateOnNewDocument', {
    source: `(()=>{const actualNow=Date.now.bind(Date);let offset=0;Date.now=()=>actualNow()+offset;window.__qaAdvance=ms=>{offset+=ms;};})()`,
  });
  for (const [device, width, height, mobile] of [
    ['desktop', 1440, 1000, false],
    ['mobile', 390, 844, true],
  ]) {
    await cdp.call('Emulation.setDeviceMetricsOverride', {
      width,
      height,
      deviceScaleFactor: 1,
      mobile,
    });
    await cdp.call('Emulation.setTouchEmulationEnabled', { enabled: mobile });
    await openReset();
    await check(device + ': initial focus / layout / labels', async () => {
      assert.ok(await focused('Email đã đăng ký'));
      const r = await layout();
      assert.ok(
        r.documentWidth <= r.viewport && r.left >= 0 && r.right <= r.viewport,
        JSON.stringify(r),
      );
      const ax = await cdp.call('Accessibility.getFullAXTree');
      assert.ok(
        ax.nodes.some((n) => n.role?.value === 'textbox' && n.name?.value === 'Email đã đăng ký'),
      );
      await screenshot(device + '-email');
    });
    await check(device + ': native invalid-email validation', async () => {
      const before = report.apiRequests.length;
      await fill('Email đã đăng ký', 'invalid-address');
      await click(button('Gửi mã xác thực'));
      assert.equal(await evaluate(`${field('Email đã đăng ký')}.validity.typeMismatch`), true);
      assert.equal(report.apiRequests.length, before);
    });
    mock.hold = 'request';
    await fill('Email đã đăng ký', 'browser-fixture@example.invalid');
    await click(button('Gửi mã xác thực'));
    await wait(`document.querySelector('section[aria-busy="true"]')!==null`, 'loading');
    await check(device + ': loading prevents duplicates', async () => {
      assert.equal(await evaluate(`${button('Gửi mã xác thực')}.disabled`), true);
      assert.equal(await evaluate(`${field('Email đã đăng ký')}.disabled`), true);
      await screenshot(device + '-loading');
    });
    await wait('true', 'hold inspection');
    assert.ok(mock.paused);
    const held = mock.paused;
    mock.hold = null;
    await respond(held);
    await wait(`!!${field('Mã xác thực 6 chữ số')}`, 'OTP');
    await check(device + ': generic request / cooldown / OTP focus', async () => {
      assert.ok(await focused('Mã xác thực 6 chữ số'));
      assert.match(
        await evaluate(`document.querySelector('[role=status]').textContent`),
        /Nếu địa chỉ đủ điều kiện/,
      );
      assert.equal(
        await evaluate(
          `Array.from(document.querySelectorAll('button')).find(e=>e.textContent.includes('Gửi lại sau')).disabled`,
        ),
        true,
      );
      await screenshot(device + '-otp');
    });
    await fill('Mã xác thực 6 chữ số', '000000');
    await click(button('Xác thực mã'));
    await wait(`!!document.querySelector('[role=alert]')`, 'wrong OTP');
    await check(device + ': wrong OTP / alert focus / safe error', async () => {
      assert.equal(
        await evaluate(`document.activeElement===document.querySelector('[role=alert]')`),
        true,
      );
      assert.equal(
        await evaluate(`document.body.textContent.includes('synthetic-provider-detail')`),
        false,
      );
      await screenshot(device + '-wrong-otp');
    });
    await check(device + ': error text contrast', () => errorContrast(device));
    await advance(60000);
    await click(button('Gửi lại mã'));
    await wait('true', 'resend');
    await wait(
      `!!Array.from(document.querySelectorAll('button')).find(e=>e.textContent.includes('Gửi lại sau'))`,
      'new cooldown',
    );
    await check(device + ': resend clears code / focuses OTP', async () => {
      assert.equal(await evaluate(`${field('Mã xác thực 6 chữ số')}.value`), '');
      assert.equal(mock.requests, 2);
      assert.ok(await focused('Mã xác thực 6 chữ số'), 'OTP must regain focus after resend');
    });
    await verifyOtp();
    await check(device + ': verify focuses password', async () => {
      assert.ok(await focused('Mật khẩu mới'));
      await screenshot(device + '-password');
    });
    await fill('Mật khẩu mới', 'Synthetic-QA-password');
    await fill('Xác nhận mật khẩu mới', 'Different-QA-password');
    await click(button('Đặt lại mật khẩu'));
    await wait(
      `document.querySelector('[role=alert]')?.textContent.includes('không khớp')`,
      'mismatch',
    );
    await check(device + ': password mismatch stays local', async () => {
      assert.equal(
        report.apiRequests.filter((r) => r.action === 'reset').length,
        device === 'desktop' ? 0 : 2,
      );
    });
    await fill('Xác nhận mật khẩu mới', 'Synthetic-QA-password');
    mock.nextFailure = { action: 'reset', network: true };
    await click(button('Đặt lại mật khẩu'));
    await wait(
      `document.querySelector('[role=alert]')?.textContent.includes('kiểm tra mạng')`,
      'network error',
    );
    await check(device + ': network failure retains input / retry', async () => {
      assert.equal(await evaluate(`${field('Mật khẩu mới')}.value.length>0`), true);
      await screenshot(device + '-network-error');
    });
    await click(button('Đặt lại mật khẩu'));
    await wait(
      `document.querySelector('h1')?.textContent==='Mật khẩu đã được cập nhật'`,
      'success',
    );
    await check(device + ': success / no automatic login / keyboard return', async () => {
      assert.equal(await evaluate(`document.activeElement===document.querySelector('h1')`), true);
      assert.equal(await evaluate(`localStorage.length+sessionStorage.length`), 0);
      await screenshot(device + '-success');
      await key('Tab');
      await key('Enter');
      await wait(`!!document.querySelector('a.auth-forgot-link')`, 'back to login');
    });
    await openReset();
    await requestOtp();
    await fill('Mã xác thực 6 chữ số', '246810');
    await advance(300000);
    await check(device + ': OTP expiry blocks verify', async () => {
      assert.equal(await evaluate(`${button('Xác thực mã')}.disabled`), true);
      assert.equal(await evaluate(`${field('Mã xác thực 6 chữ số')}.value`), '');
      assert.match(await evaluate(`document.body.textContent`), /Mã đã hết hạn/);
      await screenshot(device + '-otp-expired');
    });
    await openReset();
    await requestOtp();
    await verifyOtp();
    await fill('Mật khẩu mới', 'Synthetic-QA-password');
    await fill('Xác nhận mật khẩu mới', 'Synthetic-QA-password');
    await advance(300000);
    await check(device + ': grant expiry clears password / blocks reset', async () => {
      assert.equal(await evaluate(`${button('Đặt lại mật khẩu')}.disabled`), true);
      assert.equal(await evaluate(`${field('Mật khẩu mới')}.value`), '');
      await screenshot(device + '-grant-expired');
    });
    await openReset();
    mock.nextFailure = { action: 'request', status: 503 };
    await fill('Email đã đăng ký', 'browser-fixture@example.invalid');
    await click(button('Gửi mã xác thực'));
    await wait(
      `document.querySelector('[role=alert]')?.textContent.includes('chưa sẵn sàng')`,
      '503',
    );
    await check(device + ': service unavailable permits retry', async () => {
      assert.equal(await evaluate(`${button('Gửi mã xác thực')}.disabled`), false);
    });
    await click(button('Gửi mã xác thực'));
    await wait(`!!${field('Mã xác thực 6 chữ số')}`, 'retry OTP');
    mock.nextFailure = { action: 'verify', status: 429 };
    await fill('Mã xác thực 6 chữ số', '246810');
    await click(button('Xác thực mã'));
    await wait(`document.querySelector('[role=alert]')?.textContent.includes('quá nhiều')`, '429');
    await check(device + ': rate limit is safe / layout holds on errors', async () => {
      assert.equal(
        await evaluate(`document.body.textContent.includes('synthetic-provider-detail')`),
        false,
      );
      const r = await layout();
      assert.ok(r.documentWidth <= r.viewport);
    });
  }
  await cdp.call('Emulation.setDeviceMetricsOverride', {
    width: 320,
    height: 740,
    deviceScaleFactor: 1,
    mobile: true,
  });
  await openReset();
  await requestOtp();
  await check('narrow mobile 320px / dark style / keyboard', async () => {
    await evaluate(`document.documentElement.classList.add('dark')`);
    const r = await layout();
    assert.ok(r.documentWidth <= 320 && r.right <= 320);
    await screenshot('mobile-320-dark');
    const ax = await cdp.call('Accessibility.getFullAXTree');
    assert.ok(
      ax.nodes.some((n) => n.role?.value === 'textbox' && n.name?.value === 'Mã xác thực 6 chữ số'),
    );
  });
  await fill('Mã xác thực 6 chữ số', '000000');
  await click(button('Xác thực mã'));
  await wait(`!!document.querySelector('[role=alert]')`, 'dark alert');
  await check('dark narrow mobile: error contrast / alert focus', async () => {
    await errorContrast('dark-320');
    assert.equal(
      await evaluate(`document.activeElement===document.querySelector('[role=alert]')`),
      true,
    );
    await screenshot('mobile-320-dark-error');
  });
  assert.equal(report.blockedRequests.length, 0, 'Unexpected external request attempted');
  assert.equal(report.pageErrors.length, 0, 'Browser runtime/transport errors');
  report.status = 'PASS';
} catch (error) {
  report.status = 'FAIL';
  report.error = error.stack;
  console.error(error.stack);
  process.exitCode = 1;
  try {
    if (cdp) {
      report.failureUi = await evaluate(
        `({heading:document.querySelector('h1')?.textContent,activeTag:document.activeElement?.tagName,activeText:document.activeElement?.textContent?.slice(0,120)})`,
      );
      await screenshot('failure');
    }
  } catch {}
} finally {
  report.finishedAtUtc = new Date().toISOString();
  await fs.writeFile(path.join(output, 'report.json'), JSON.stringify(report, null, 2) + '\n', {
    flag: 'wx',
  });
  try {
    if (cdp) await cdp.call('Browser.close');
  } catch {
  } finally {
    cdp?.socket.close();
    if (browser && !browser.killed) browser.kill();
  }
  await server?.close();
  console.log(
    JSON.stringify(
      {
        status: report.status,
        passed: report.checks.filter((c) => c.status === 'PASS').length,
        failed: report.checks.filter((c) => c.status === 'FAIL').length,
        output,
      },
      null,
      2,
    ),
  );
}
