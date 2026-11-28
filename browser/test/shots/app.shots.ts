/**
 * Screenshots of the REAL app (every view captured and composited into the window image), for comparison
 * with the designer's preview shots:  npm run shots:modern / shots:legacy
 *   -> docs/ui-build/screens/app/<screen>-<theme>-<mode>-<channel>.png
 * The saved routers mirror the preview's mock data but sit on loopback addresses, and the status check is
 * faked, so nothing on the local network is ever contacted.
 */
import { test, expect } from '@playwright/test';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { channelId, until } from '../e2e/harness.ts';
import { launchAppUi, type AppUi } from '../e2e/app-harness.ts';
import { closedPort, portsEnv } from '../e2e/ui-harness.ts';

const OUT = path.resolve('..', 'docs', 'ui-build', 'screens', 'app');
const PASSWORD = 'S3cret-pw-42';

/** [name, icon, user ('' = no saved sign-in), online] in the preview's order */
const ROUTERS: [string, string, string, boolean][] = [
  ['Home router', 'white2c', 'admin', true],
  ['Living room AP', 'setA3', '', true],
  ['Upstairs extender', 'black3c', 'admin', false],
  ['WE modem', 'setA6', '', true],
  ['Office router', 'graphite3', 'support', true],
  ['Garage AP', 'setB1', '', true],
  ['Old modem', 'slate2', '', false],
];

let mock: MockRouter;
let ui: AppUi;
const settle = (ms: number) => new Promise((r) => setTimeout(r, ms));

test.beforeAll(async () => {
  mock = await startMockRouter({ password: PASSWORD });
  const dead = { httpsPort: await closedPort(), httpPort: await closedPort() };
  const ports = Object.fromEntries(ROUTERS.map((_, i) => [`127.0.0.${i + 1}`, i === 0 ? mock : dead]));
  ui = await launchAppUi(
    { ROUTERPAGE_TEST_PORTS: portsEnv(ports), ROUTERPAGE_TEST_SCAN: '127.0.0.9', ROUTERPAGE_TEST_STAGE_MS: '2500' },
    { onboardingDone: true, theme: 'sky', mode: 'light', recentIps: ['192.168.1.250', '192.168.1.1'] },
  );
  await ui.app.evaluate(
    (_e, online) => {
      const m = (globalThis as any).__rp.manager;
      m.check = async () => {
        const list = (globalThis as any).__rp.services.routers.list().map((r: any, i: number) => ({ id: r.id, status: online[i] ? 'online' : 'offline', ms: 3 }));
        for (const r of list) m.statuses.set(r.id, r);
        for (const w of m.all()) w.emit('routers.onStatus', list);
        return list;
      };
    },
    ROUTERS.map((r) => r[3]),
  );
  for (const [i, [name, icon, user]] of ROUTERS.entries()) {
    const saved = await ui.overlay.evaluate((d) => window.rp.routers.save(d), {
      name,
      icon,
      ip: `127.0.0.${i + 1}`,
      rememberSignIn: !!user,
      ...(user ? { user: i === 0 ? 'admin' : user, password: PASSWORD } : {}),
    });
    expect(saved.ok).toBe(true);
  }
  await ui.page.evaluate(() => window.rp.routers.check());
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
});

/** the pointer rests where the last click left it: park it on empty space so nothing shows a hover state */
async function unhover(): Promise<void> {
  await ui.chrome.mouse.move(900, 20);
  if ((await ui.activeTab()).view === 'internal') await ui.page.mouse.move(2, 2);
}
/** captures the current screen in sky light and sky dark, then returns to light */
async function shot(name: string, wait = 900): Promise<void> {
  await unhover();
  for (const mode of ['light', 'dark'] as const) {
    await ui.chrome.evaluate((m) => window.rp.settings.set({ mode: m }), mode);
    await until(() => ui.chrome.locator('html').getAttribute('data-mode'), (m) => m === mode);
    await settle(wait);
    await ui.capture(path.join(OUT, `${name}-sky-${mode}-${channelId}.png`));
  }
  await ui.chrome.evaluate(() => window.rp.settings.set({ mode: 'light' }));
}
const heroReady = async () => {
  await ui.page.locator('.hero-slot img, .hero-slot canvas').first().waitFor();
  if (channelId === 'modern') await ui.page.locator('.hero-slot canvas').waitFor();
};
const goStart = async () => {
  await ui.chrome.getByRole('button', { name: 'Start page', exact: true }).click();
  await heroReady();
  await ui.page.locator('.mini').first().waitFor();
};
const goRouters = async () => {
  await ui.chrome.locator('.routers-btn').click();
  await ui.page.locator('.tile').first().waitFor();
};
const open = async (name: string) => {
  await goRouters();
  await ui.page.getByRole('button', { name: new RegExp(`^Open ${name} at`) }).click();
  await ui.page.mouse.move(2, 2);
};

test('start, routers and the menus', async () => {
  await goStart();
  await ui.page.mouse.move(2, 2);
  await shot('start', 2500); // the 3D model parses and the art settles
  await ui.chrome.getByRole('button', { name: 'Menu', exact: true }).click();
  await ui.waitOverlay('mainMenu');
  await shot('menu', 500);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);

  await goRouters();
  await shot('routers');
  // right-click at the point the preview's scenario uses (window 236,252; the page view starts at y=94)
  await ui.page.mouse.click(236, 252 - 94, { button: 'right' });
  await ui.waitOverlay('routerMenu');
  await shot('routers-menu', 500);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
});

test('loading and the router page', async () => {
  // the loading screen is captured once per mode, at the same stage (2 done, signing in)
  for (const mode of ['light', 'dark'] as const) {
    await ui.page.evaluate((m) => window.rp.settings.set({ mode: m }), mode);
    await open('Home router');
    await unhover();
    await until(() => ui.page.locator('.stage.done').count(), (n) => n === 2, 20_000);
    await settle(700);
    await ui.capture(path.join(OUT, `loading-sky-${mode}-${channelId}.png`));
    await ui.waitView('router', 30_000);
    await ui.chrome.locator('.banner').waitFor();
    await settle(700);
    await ui.capture(path.join(OUT, `router-page-sky-${mode}-${channelId}.png`));
    await ui.chrome.evaluate(() => window.rp.nav.home());
  }
  await ui.page.evaluate(() => window.rp.settings.set({ mode: 'light' }));
});

test('the error page', async () => {
  await open('Upstairs extender');
  await ui.waitView('error', 30_000);
  await ui.page.locator('.err-card').waitFor();
  await shot('error');
});

test('print preview', async () => {
  await open('Home router');
  await ui.waitView('router', 30_000);
  await ui.key('router', 'P', ['control']);
  await ui.waitView('pdf', 30_000);
  await until(
    () =>
      ui.app.evaluate(async () => {
        const wc = (globalThis as any).__rp.manager.all()[0].pdfContents;
        if (!wc) return false;
        return wc.executeJavaScript(`document.querySelectorAll('.pp-page canvas').length > 0`).catch(() => false);
      }),
    (ok) => ok === true,
    25_000,
  );
  await shot('print-preview', 900);
});
