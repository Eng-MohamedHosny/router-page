/**
 * Arabic (RTL) screenshots of the REAL app, every main surface, light and dark:
 *   node scripts/channel.mjs shots <modern|legacy> -- rtl.shots.ts
 *   -> $ROUTERPAGE_SHOTS_OUT (default: <os tmp>/routerpage-rtl-shots)/<screen>-<mode>-<channel>-ar.png
 * Written OUTSIDE the tracked docs/ui-build/screens on purpose: these are for looking at, not for the repo.
 * Selectors avoid English names (the UI is in Arabic here).
 */
import { test, expect } from '@playwright/test';
import os from 'node:os';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { channelId, until } from '../e2e/harness.ts';
import { launchAppUi, type AppUi } from '../e2e/app-harness.ts';
import { closedPort, portsEnv } from '../e2e/ui-harness.ts';

const OUT = process.env.ROUTERPAGE_SHOTS_OUT || path.join(os.tmpdir(), 'routerpage-rtl-shots');
const PASSWORD = 'S3cret-pw-42';
const ROUTERS: [string, string, string][] = [
  ['Home router', 'white2c', 'admin'],
  ['جهاز الصالة', 'setA3', ''],
  ['Upstairs extender with a long name', 'black3e', 'admin'],
  ['WE modem', 'setA6', ''],
];

let mock: MockRouter;
let ui: AppUi;
const settle = (ms: number) => new Promise((r) => setTimeout(r, ms));

test.beforeAll(async () => {
  mock = await startMockRouter({ password: PASSWORD });
  const dead = { httpsPort: await closedPort(), httpPort: await closedPort() };
  const ports = Object.fromEntries(ROUTERS.map((_, i) => [`127.0.0.${i + 1}`, i === 0 ? mock : dead]));
  ui = await launchAppUi(
    { ROUTERPAGE_TEST_PORTS: portsEnv(ports), ROUTERPAGE_TEST_SCAN: '127.0.0.9', ROUTERPAGE_TEST_STAGE_MS: '1500' },
    { onboardingDone: true, theme: 'sky', mode: 'light', language: 'ar', recentIps: ['192.168.1.250', '192.168.1.1'] },
  );
  for (const [i, [name, icon, user]] of ROUTERS.entries()) {
    const saved = await ui.overlay.evaluate((d) => window.rp.routers.save(d), {
      name, icon, ip: `127.0.0.${i + 1}`, rememberSignIn: !!user, ...(user ? { user, password: PASSWORD } : {}),
    });
    expect(saved.ok).toBe(true);
  }
  await until(() => ui.chrome.locator('html').getAttribute('dir'), (d) => d === 'rtl');
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
});

async function unhover(): Promise<void> {
  await ui.chrome.mouse.move(700, 20);
  if ((await ui.activeTab()).view === 'internal') await ui.page.mouse.move(2, 2);
}
async function shot(name: string, wait = 700): Promise<void> {
  await unhover();
  for (const mode of ['light', 'dark'] as const) {
    await ui.chrome.evaluate((m) => window.rp.settings.set({ mode: m }), mode);
    await until(() => ui.chrome.locator('html').getAttribute('data-mode'), (m) => m === mode);
    await settle(wait);
    await ui.capture(path.join(OUT, `${name}-${mode}-${channelId}-ar.png`));
  }
  await ui.chrome.evaluate(() => window.rp.settings.set({ mode: 'light' }));
}
const goStart = async () => {
  await ui.chrome.evaluate(() => window.rp.nav.home());
  await ui.page.locator('.hero-slot img, .hero-slot canvas').first().waitFor();
  await ui.page.locator('.mini').first().waitFor();
};

test('arabic: start, menus, routers, dialog', async () => {
  await goStart();
  await shot('start', 2000);
  await ui.page.locator('[data-k="start-ip"]').fill('192.168.1.1');
  await shot('start-typed', 200);
  await ui.page.locator('[data-k="start-ip"]').fill('');
  await ui.chrome.locator('.tb-btn[aria-haspopup="menu"]').click();
  await ui.waitOverlay('mainMenu');
  await shot('menu', 400);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
  await ui.chrome.locator('.tb-btn[aria-haspopup="dialog"]').click();
  await ui.waitOverlay('diagnostics');
  await shot('diagnostics', 400);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);

  await ui.chrome.locator('.routers-btn').click();
  await ui.page.locator('.tile').first().waitFor();
  await shot('routers');
  await ui.page.locator('.tile-more').first().click();
  await ui.waitOverlay('routerMenu');
  await shot('routers-menu', 400);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
  await ui.overlay.evaluate(() => window.rp.overlay.open({ kind: 'routerDialog', routerId: null }));
  await ui.waitOverlay('routerDialog');
  await shot('dialog-add', 400);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);

  // more tabs: the strip, its close buttons and "+"
  await ui.chrome.evaluate(() => { window.rp.tabs.newTab(); window.rp.tabs.newTab(); });
  await until(() => ui.tabs(), (t) => t.length === 3);
  await shot('tabs', 400);
});

test('arabic: settings and onboarding', async () => {
  for (const section of ['general', 'appearance', 'security', 'signins', 'routers', 'about'] as const) {
    await ui.chrome.evaluate((s) => window.rp.nav.showPage('settings', 'current', s), section);
    await until(() => ui.activeTab(), (t: any) => t.section === section);
    await shot(`settings-${section}`, 500);
  }
  await ui.chrome.evaluate(() => window.rp.nav.showPage('onboarding'));
  await ui.page.locator('.onb-card').waitFor();
  await shot('onboarding-1', 700);
});

test('arabic: loading, router page, error, find, print preview', async () => {
  await goStart();
  await ui.page.locator('.mini').first().click();
  await until(() => ui.page.locator('.stage.done').count(), (n) => n >= 1, 20_000);
  await ui.capture(path.join(OUT, `loading-light-${channelId}-ar.png`));
  await ui.waitView('router', 30_000);
  await ui.chrome.locator('.banner').waitFor();
  await shot('router-page', 500);
  await ui.key('router', 'F', ['control']);
  await ui.waitOverlay('find');
  await shot('find', 400);
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
  await ui.key('router', 'P', ['control']);
  await ui.waitView('pdf', 30_000);
  await until(
    () => ui.app.evaluate(async () => {
      const wc = (globalThis as any).__rp.manager.all()[0].pdfContents;
      if (!wc) return false;
      return wc.executeJavaScript(`document.querySelectorAll('.pp-page canvas').length > 0`).catch(() => false);
    }),
    (ok) => ok === true,
    25_000,
  );
  await shot('print-preview', 900);

  await goStart();
  await ui.page.locator('.mini').nth(2).click();
  await ui.waitView('error', 30_000);
  await ui.page.locator('.err-card').waitFor();
  await shot('error', 500);
});
