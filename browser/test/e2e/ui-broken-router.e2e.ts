/**
 * Routers that frame their answers wrongly (field report: ZTE H168N, ERR_CONTENT_LENGTH_MISMATCH):
 * a short page still opens, an unusable one falls back to https, and when nothing works the error screen
 * says the router answered. Fake servers on loopback only: never a real device.
 */
import { test, expect } from '@playwright/test';
import net from 'node:net';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';
import { closedPort, portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

const page200 = (extra: string, body: string) => `HTTP/1.1 200 OK\r\nContent-Type: text/html\r\n${extra}\r\n\r\n${body}`;
/** declares far more than it sends, then closes */
const SHORT = page200('Content-Length: 5000', '<title>ZTE</title><h1 id="model">H168N sign-in</h1>');
/** a 200 with none of its body: Chromium itself reports this one (ERR_EMPTY_RESPONSE) */
const NO_BODY = page200('Content-Length: 5000', '');

const servers: net.Server[] = [];
let noBodyPort = 0;
let mock: MockRouter;
let ui: AppUi;

async function fakeRouter(host: string, answer: string): Promise<number> {
  const server = net.createServer((socket) => {
    socket.on('error', () => {});
    socket.once('data', () => socket.end(answer));
  });
  servers.push(server);
  await new Promise<void>((resolve) => server.listen(0, host, resolve));
  return (server.address() as net.AddressInfo).port;
}

test.beforeAll(async () => {
  mock = await startMockRouter({ host: '127.0.0.8' });
  const http = {
    '127.0.0.5': await fakeRouter('127.0.0.5', SHORT),
    '127.0.0.6': await fakeRouter('127.0.0.6', ''), // closes without answering (our proxy reports it)
    '127.0.0.7': await fakeRouter('127.0.0.7', NO_BODY),
    '127.0.0.8': await fakeRouter('127.0.0.8', ''),
  };
  noBodyPort = http['127.0.0.7'];
  const noHttps = await closedPort();
  ui = await launchAppUi(
    {
      ROUTERPAGE_TEST_PORTS: portsEnv({
        '127.0.0.5': { httpPort: http['127.0.0.5'], httpsPort: noHttps },
        '127.0.0.6': { httpPort: http['127.0.0.6'], httpsPort: noHttps },
        '127.0.0.7': { httpPort: http['127.0.0.7'], httpsPort: noHttps },
        '127.0.0.8': { httpPort: http['127.0.0.8'], httpsPort: mock.httpsPort },
      }),
    },
    { onboardingDone: true },
  );
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
  for (const s of servers) s.close();
});

const open = (address: string) => ui.chrome.evaluate((a) => window.rp.nav.open(a), address);
const current = () => ui.page.evaluate(() => window.rp.screen.getCurrent());

test('a page shorter than its Content-Length still opens', async () => {
  await open('127.0.0.5');
  await ui.waitView('router');
  expect(await ui.router<string>('document.getElementById("model").textContent')).toBe('H168N sign-in');
});

test('an unusable answer: the error screen says the router answered, with its own steps', async () => {
  for (const [address, technical] of [
    ['127.0.0.6', 'bad-upstream-response'],
    ['127.0.0.7', 'ERR_EMPTY_RESPONSE (-324)'],
  ] as const) {
    await open(address);
    await ui.waitView('error');
    const s = await until(current, (v) => v.error?.router.ip === address);
    expect(s.error, address).toMatchObject({ code: 'bad-response' });
    expect(s.error!.technical.error, address).toContain(technical);
    await ui.page.getByRole('heading', { name: `${address} answered, but its page arrived broken` }).waitFor();
    await expect(ui.page.locator('.tip')).toHaveCount(3);
    await expect(ui.page.locator('.tips')).not.toContainText('switched on');
    await expect(ui.page.getByRole('button', { name: 'Scan network' })).toHaveCount(0);
    await expect(ui.page.getByRole('button', { name: 'Open https' })).toBeVisible();
    await expect(ui.page.getByRole('button', { name: 'Try again' })).toBeVisible();
  }
  await ui.page.getByRole('button', { name: 'Details' }).click();
  await expect(ui.page.locator('.tech')).toContainText('answered, but the response was broken');
  if (process.env.ROUTERPAGE_SHOT_DIR) await ui.capture(path.join(process.env.ROUTERPAGE_SHOT_DIR, 'error-broken.png'));

  // the report finds the connection by the typed URL: name the fake router's port (a real one is on 80)
  await open(`127.0.0.7:${noBodyPort}`);
  await until(current, (v) => !!v.error?.technical.portsTried.includes(noBodyPort));
  await ui.waitView('error');
  const before = await ui.app.evaluate(({ clipboard }) => clipboard.readText());
  await ui.page.getByRole('button', { name: 'Copy report' }).click();
  const report = await until(() => ui.app.evaluate(({ clipboard }) => clipboard.readText()), (t) => t.startsWith('Router Page diagnostics'));
  await ui.app.evaluate(({ clipboard }, t) => clipboard.writeText(t), before);
  expect(report).toContain('ERR_EMPTY_RESPONSE (-324)');
  expect(report).toContain('note: short body: expected 5000 got 0');
});

test('a broken http answer falls back to the https side', async () => {
  await open('127.0.0.8');
  const tab = await ui.waitView('router');
  expect(tab.address).toContain(`https://127.0.0.8:${mock.httpsPort}/`);
  expect(tab.badge).toEqual({ kind: 'tls', label: 'TLS 1.0' });
});
