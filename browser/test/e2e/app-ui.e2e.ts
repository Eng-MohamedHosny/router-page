/**
 * The REAL designer pages end to end (default ROUTERPAGE_UI=auto) against mock routers, on whichever channel
 * is selected: onboarding, start page, loading, My routers, error + scan, menus and their anchors, themes,
 * find, toasts, shortcuts from every view, the certificate-changed question and the contract v2.1 additions.
 * Mock routers on loopback only: never a real device.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { appDir, channelId, packagedExe, until } from './harness.ts';
import { launchAppUi, windowRect, type AppUi } from './app-harness.ts';
import { closedPort, portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

const PASSWORD = 'S3cret-pw-42';
const modern = channelId === 'modern';
let mock: MockRouter;
let other: MockRouter;
let ui: AppUi;

test.beforeAll(async () => {
  mock = await startMockRouter({ password: PASSWORD });
  other = await startMockRouter({ host: '127.0.0.2' });
  const dead = { httpsPort: await closedPort(), httpPort: await closedPort() };
  ui = await launchAppUi({
    ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': mock, '127.0.0.2': other, '127.0.0.3': dead }),
    ROUTERPAGE_TEST_SCAN: '127.0.0.1,127.0.0.2,127.0.0.3',
    ROUTERPAGE_TEST_STAGE_MS: '500',
    ROUTERPAGE_LOW_RESOURCE: modern ? '0' : 'auto',
  });
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
  await other?.close();
});

const settings = () => ui.page.evaluate(() => window.rp.settings.get());
const routers = () => ui.page.evaluate(() => window.rp.routers.list());
const toastText = () => ui.overlay.locator('.toast .t');
const toolbar = (name: string) => ui.chrome.getByRole('button', { name, exact: true });
const address = () => ui.chrome.locator('input[data-k="addr"]');
const stored = () => JSON.parse(fs.readFileSync(path.join(ui.userData, 'settings.json'), 'utf8'));
const settle = (ms = 400) => new Promise((r) => setTimeout(r, ms));

async function goRouters(): Promise<void> {
  await ui.chrome.locator('.routers-btn').click();
  await ui.page.getByRole('heading', { name: 'My routers' }).waitFor();
}
async function menuItem(name: RegExp): Promise<void> {
  await toolbar('Menu').click();
  await ui.waitOverlay('mainMenu');
  await ui.overlay.getByRole('menuitem', { name }).click();
}
async function openTile(name: string, options: Parameters<ReturnType<AppUi['page']['locator']>['click']>[0] = {}): Promise<void> {
  await ui.page.getByRole('button', { name: new RegExp(`^Open ${name} at`) }).click(options);
}
async function bannerText(): Promise<string> {
  await ui.chrome.locator('.banner').waitFor({ timeout: 20_000 });
  return (await ui.chrome.locator('.banner').textContent())!;
}
const closeExtraTabs = async () => {
  for (const t of (await ui.tabs()).slice(1)) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
};

test('the app hosts the designer pages from its own bundle', async () => {
  expect(await ui.app.evaluate(() => (globalThis as any).__rp.info.ui)).toBe('new');
  for (const p of [ui.chrome, ui.page, ui.overlay]) {
    expect(p.url()).toContain(packagedExe ? '/resources/app.asar/ui/' : `/dist/${channelId}/ui/`);
  }
  // the bundled font really loads over file:// under the CSP (the idle overlay draws no text yet)
  for (const p of [ui.chrome, ui.page]) {
    await until(() => p.evaluate(() => [...document.fonts].filter((f) => f.status === 'loaded').length), (n) => n > 0);
    expect(await p.evaluate(() => [...document.fonts].filter((f) => f.status === 'error').length)).toBe(0);
  }
  expect(await ui.page.evaluate(() => window.rp.app.info())).toMatchObject({ channel: channelId, webgl3d: modern });
});

test('a view that subscribes late gets the current value of every on*()', async () => {
  for (const [name, view] of [['chrome', ui.chrome], ['page', ui.page], ['overlay', ui.overlay]] as const) {
    const got = await view.evaluate(async () => {
      const seen: Record<string, boolean> = {};
      const rp = window.rp as unknown as Record<string, Record<string, (cb: () => void) => () => void>>;
      const offs: (() => void)[] = [];
      for (const [area, methods] of Object.entries(rp)) {
        for (const [method, fn] of Object.entries(methods)) {
          if (!/^on[A-Z]/.test(method)) continue;
          seen[`${area}.${method}`] = false;
          offs.push(fn(() => (seen[`${area}.${method}`] = true)));
        }
      }
      await new Promise((r) => setTimeout(r, 800));
      offs.forEach((off) => off());
      return seen;
    });
    // on first run the active tab shows the onboarding: no loading progress and no error exist
    for (const [event, replayed] of Object.entries(got)) {
      expect(replayed, `${name} ${event}`).toBe(!['screen.onProgress', 'screen.onError'].includes(event));
    }
  }
});

test('first-run onboarding: scan, save a router with its sign-in inside the page, and it opens', async () => {
  const { page } = ui;
  await page.getByRole('heading', { name: 'Welcome to Router Page' }).waitFor();
  await page.getByRole('button', { name: 'Get started' }).click();
  await page.getByRole('button', { name: 'Got it' }).click();
  await page.getByRole('radio', { name: /127\.0\.0\.1.*Mock Router Login/ }).click();
  await page.getByRole('button', { name: 'Use this router' }).click();
  await page.locator('[data-k="ob-name"]').fill('Home router');
  await page.getByRole('switch', { name: 'Remember sign-in for this router' }).click();
  await page.locator('[data-k="ob-user"]').pressSequentially('admin');
  await page.locator('[data-k="ob-pass"]').pressSequentially(PASSWORD);
  // a double click must not save two routers
  await page.getByRole('button', { name: 'Save and open' }).dblclick();
  await page.getByRole('heading', { name: "You're all set" }).waitFor();
  expect(await routers()).toMatchObject([{ name: 'Home router', ip: '127.0.0.1', creds: true, user: 'admin' }]);
  await until(settings, (s) => s.onboardingDone === true);
  expect(fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8')).not.toContain(PASSWORD);
  // opens by itself after 2.6 s
  await ui.waitView('router');
  expect(await bannerText()).toContain('signed in as admin automatically');
  expect(mock.stats.logins).toBe(1);
  expect(await ui.router<string>('location.pathname')).toBe('/main.html');
});

test('start page: an IP chip fills the field, the four loading stages run, the router page has its banner', async () => {
  const { page } = ui;
  await toolbar('Start page').click();
  await page.getByRole('heading', { name: "Let's open your router" }).waitFor();
  await page.locator('.chip', { hasText: '127.0.0.1' }).click();
  await expect(page.getByRole('textbox', { name: 'Router address' })).toHaveValue('127.0.0.1');
  await page.getByRole('button', { name: 'Open', exact: true }).click();
  await page.getByRole('heading', { name: 'Opening Home router' }).waitFor();
  await expect(page.locator('.stage')).toHaveCount(4);
  await page.locator('.stage.running').first().waitFor();
  await page.locator('.stage.done').first().waitFor();
  expect((await ui.activeTab()).progress).toBeGreaterThan(0);
  // the badge appears once the router's TLS was actually negotiated
  await expect(ui.chrome.locator('.badge')).toHaveText('TLS 1.0');
  expect((await ui.activeTab()).view).toBe('loading');
  await ui.waitView('router');
  expect(await bannerText()).toContain('TLS 1.0');
  await expect(ui.chrome.locator('.badge')).toHaveText('TLS 1.0');
  expect((await ui.bounds()).chrome!.height).toBe(130);
  expect((await ui.views()).join()).toBe('router,chrome');
});

test('My routers: click opens here, Ctrl+click in a new tab, right-click → Edit → save', async () => {
  const { page, overlay } = ui;
  await goRouters();
  await openTile('Home router');
  await ui.waitView('router');
  expect(await ui.tabs()).toHaveLength(1);

  await toolbar('Back').click();
  await page.getByRole('heading', { name: 'My routers' }).waitFor();
  await openTile('Home router', { modifiers: ['Control'] });
  await until(ui.tabs, (t) => t.length === 2);
  await ui.waitView('router');
  await closeExtraTabs();

  await goRouters();
  await page.locator('.tile').first().click({ button: 'right' });
  await ui.waitOverlay('routerMenu');
  await expect(overlay.locator('.menu-head')).toHaveText('Home router · 127.0.0.1');
  await overlay.getByRole('menuitem', { name: /Edit/ }).click();
  await ui.waitOverlay('routerDialog');
  // the canvas blurs what is behind a dialog; the views do it themselves (not in low-resource mode)
  const blur = () => Promise.all([ui.chrome, page].map((p) => p.evaluate(() => getComputedStyle(document.getElementById('root')!).filter)));
  await until(blur, (f) => f.every((x) => x === (modern ? 'blur(6px)' : 'none')));
  await overlay.locator('[data-k="dlg-name"]').fill('Home router 2');
  await overlay.getByRole('button', { name: 'Save changes' }).click();
  await expect(toastText()).toHaveText('Home router 2 saved');
  await page.locator('.tile-name', { hasText: 'Home router 2' }).waitFor();
  await until(blur, (f) => f.every((x) => x === 'none'));
  // the saved password was kept (write-only field left empty)
  expect(await routers()).toMatchObject([{ name: 'Home router 2', creds: true, user: 'admin' }]);
});

test('menus land exactly under their buttons (page anchors are shifted by the chrome height)', async () => {
  const { page, overlay, chrome } = ui;
  await goRouters();
  const top = (await ui.bounds()).page!.y;
  expect(top).toBe(94);
  const menuRect = async (selector: string) => {
    await overlay.locator(selector).waitFor();
    await settle(300); // the 140 ms pop-in
    return windowRect(overlay, selector);
  };
  const close = async () => {
    await overlay.keyboard.press('Escape');
    await ui.waitOverlay(null);
  };
  const near = (a: number, b: number, what: string) => expect(Math.abs(a - b), `${what}: ${a} vs ${b}`).toBeLessThanOrEqual(1);

  // ⋮ and diagnostics, from the chrome view
  for (const [button, menu] of [['Menu', '.menu.main'], ['Connection diagnostics', '.diag']] as const) {
    const b = await windowRect(chrome, `button[aria-label="${button}"]`);
    await toolbar(button).click();
    const m = await menuRect(menu);
    near(m.y, b.y + b.height + 4, `${menu} top`);
    near(m.x + m.width, b.x + b.width, `${menu} right`);
    await expect(toolbar(button)).toHaveAttribute('aria-expanded', 'true'); // overlay.onOpenChange
    await expect(toolbar(button)).toHaveClass(/\bon\b/);
    await close();
    await expect(toolbar(button)).toHaveAttribute('aria-expanded', 'false');
    await expect(toolbar(button)).not.toHaveClass(/\bon\b/);
  }

  // ⋯ on a tile, from the page view
  await page.locator('.tile').first().hover();
  await settle(300); // the tile lifts on hover
  const more = await windowRect(page, '.tile-more', top);
  await page.locator('.tile-more').first().click();
  let m = await menuRect('.menu.router');
  near(m.y, more.y + more.height + 4, '⋯ top');
  // the canvas ends this menu 14px past the button; its box is 282 px wide so every item fits on one line
  near(m.x, Math.max(8, more.x + more.width + 14 - 282), '⋯ left');
  expect(await overlay.locator('.menu.router .mi').evaluateAll((l) => l.map((n) => (n as HTMLElement).offsetHeight))).toEqual(Array(8).fill(34));
  await close();

  // right-click: at the pointer
  const tile = await windowRect(page, '.tile', top);
  await page.locator('.tile').first().click({ button: 'right', position: { x: 60, y: 40 } });
  m = await menuRect('.menu.router');
  near(m.x, Math.max(8, tile.x + 60), 'right-click left');
  expect(Math.abs(m.y - (tile.y + 40))).toBeLessThanOrEqual(5); // the tile may still be lifting
  await close();

  // the keyboard's context-menu key: 20px into the focused tile
  await page.mouse.move(2, 2);
  await settle(300);
  await page.locator('.tile-open').first().focus();
  const button = await windowRect(page, '.tile-open', top);
  await page.keyboard.press('Shift+F10');
  m = await menuRect('.menu.router');
  near(m.x, button.x + 20, 'keyboard left');
  near(m.y, button.y + 20, 'keyboard top');
  await close();
});

test('router menu: its shortcuts work, and every action closes it so the toast shows', async () => {
  const { page, overlay, app } = ui;
  await goRouters();
  const before = await app.evaluate(({ clipboard }) => clipboard.readText());
  const menu = async () => {
    await page.locator('.tile-more').first().click();
    await ui.waitOverlay('routerMenu');
    await overlay.locator('.menu.router').waitFor();
    await until(ui.focused, (f) => f === 'overlay');
  };
  try {
    await menu();
    await overlay.getByRole('menuitem', { name: 'Copy IP address' }).click();
    await expect(toastText()).toHaveText('127.0.0.1 copied');
    expect(await app.evaluate(({ clipboard }) => clipboard.readText())).toBe('127.0.0.1');
    await menu();
    await overlay.getByRole('menuitem', { name: 'Check connection' }).click();
    await expect(toastText()).toHaveText(/Home router 2 answered in \d+ ms/);
  } finally {
    await app.evaluate(({ clipboard }, t) => clipboard.writeText(t), before);
  }

  await menu();
  await overlay.keyboard.press('F2');
  await ui.waitOverlay('routerDialog');
  await overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);

  await menu();
  await overlay.keyboard.press('Enter');
  await ui.waitView('router');

  // Del removes (a throwaway router)
  await goRouters();
  await page.getByRole('button', { name: 'Add router' }).click();
  await ui.waitOverlay('routerDialog');
  await overlay.locator('[data-k="dlg-name"]').fill('Throwaway');
  await overlay.locator('[data-k="dlg-ip"]').fill('127.0.0.3');
  await overlay.getByRole('button', { name: 'Add router' }).click();
  await expect(toastText()).toHaveText('Throwaway added to My routers');
  await expect(page.locator('.tile')).toHaveCount(2);
  await page.locator('.tile-more').nth(1).click();
  await ui.waitOverlay('routerMenu');
  await overlay.locator('.menu.router').waitFor();
  await until(ui.focused, (f) => f === 'overlay');
  await overlay.keyboard.press('Delete');
  await expect(toastText()).toHaveText('Throwaway removed');
  await expect(page.locator('.tile')).toHaveCount(1);
});

test('a toast does not swallow clicks: the page under and around it stays usable', async () => {
  const { page } = ui;
  await toolbar('Start page').click();
  await page.getByRole('heading', { name: "Let's open your router" }).waitFor();
  await page.evaluate(() => window.rp.overlay.toast({ tone: 'ok', text: 'still clickable' }));
  await ui.waitOverlay('toast');
  const size = await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  const toast = (await ui.bounds()).overlay!;
  expect(toast).toEqual({ x: Math.round((size.width - 360) / 2), y: size.height - 116, width: 360, height: 56 });
  const chip = await windowRect(page, '.chip', 94);
  expect(await ui.viewAt(chip.x + chip.width / 2, chip.y + chip.height / 2)).toBe('page');
  expect(await ui.viewAt(toast.x - 4, toast.y + 20)).toBe('page');
  expect(await ui.viewAt(toast.x + 20, toast.y + 20)).toBe('overlay');
  await page.locator('.chip').first().click();
  await expect(page.getByRole('textbox', { name: 'Router address' })).toHaveValue(/^\d+\./);
  expect(await ui.overlayKind()).toBe('toast');
  await ui.waitOverlay(null, 6000); // gone after 2.6 s
});

test('error page: Scan network, then "Use x.x.x.x" updates the router and opens it', async () => {
  const { page, overlay } = ui;
  await goRouters();
  await page.getByRole('button', { name: 'Add router' }).click();
  await ui.waitOverlay('routerDialog');
  await overlay.locator('[data-k="dlg-name"]').fill('Moved router');
  await overlay.locator('[data-k="dlg-ip"]').fill('127.0.0.3');
  await overlay.getByRole('button', { name: 'Add router' }).click();
  await expect(page.locator('.tile')).toHaveCount(2);
  await openTile('Moved router');
  await ui.waitView('error');
  await page.getByRole('heading', { name: "Can't reach Moved router" }).waitFor();
  await expect(ui.chrome.locator('.badge')).toHaveCount(0); // nothing was negotiated with it
  await expect(page.locator('.tip').nth(1)).toContainText('Home-5G');
  await page.getByRole('button', { name: 'Details' }).click();
  await expect(page.locator('.tech')).toContainText('ERR_CONNECTION_REFUSED');
  await page.getByRole('button', { name: 'Scan network' }).click();
  await page.getByRole('button', { name: 'Use 127.0.0.2' }).click();
  await ui.waitView('router');
  await until(routers, (l) => l.some((r) => r.name === 'Moved router' && r.ip === '127.0.0.2'));
  expect(await ui.router<boolean>('!!document.getElementById("txt_Password")')).toBe(true);
});

test('start page: "Find my router" scans and a result opens the device', async () => {
  const { page } = ui;
  await toolbar('Start page').click();
  await page.getByRole('heading', { name: "Let's open your router" }).waitFor();
  await page.getByRole('button', { name: 'Find my router' }).click();
  // the dead address (127.0.0.3) is not listed
  await expect(page.locator('.scan-panel .found-row')).toHaveCount(2);
  await expect(page.locator('.scan-panel .found-row').first()).toContainText('Home router 2');
  await expect(page.locator('.scan-panel .found-row').first()).toContainText('TLS 1.0');
  await expect(page.getByRole('button', { name: 'Scan again' })).toBeVisible();
  // the scan chip is a plain glass chip, the same edge as the other chips
  const border = (sel: string) => page.locator(sel).first().evaluate((el) => getComputedStyle(el).borderTopColor);
  await page.mouse.move(2, 2);
  expect(await border('.chip.find-btn')).toBe(await border('.chip:not(.find-btn)'));
  await page.locator('.scan-panel .found-row').first().click();
  await ui.waitView('router');
});

test('every page screen scrolls when the window is short; the whole icon set is in the dialog', async () => {
  const { page, overlay, app } = ui;
  const resize = (width: number, height: number) =>
    app.evaluate((_e, s) => (globalThis as any).__rp.manager.all()[0].window.setContentSize(s.width, s.height), { width, height });
  const before = await app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  // [the screen's scroll box, how to get there]
  const screens: [string, () => Promise<unknown>][] = [
    ['.start', () => toolbar('Start page').click()],
    ['.onb', () => page.evaluate(() => window.rp.nav.showPage('onboarding'))],
    ['.set-body', () => page.evaluate(() => window.rp.nav.showPage('settings', 'current', 'appearance'))],
    ['.grid', () => goRouters()],
  ];
  try {
    // the page view is only laid out while it is on screen (the test before left a router page up)
    await toolbar('Start page').click();
    await ui.waitView('internal');
    await resize(900, 560);
    await until(() => page.evaluate(() => innerHeight), (h) => h <= 560 - 94);
    for (const [box, go] of screens) {
      await go();
      await page.locator(box).waitFor();
      const r = await page.locator(box).evaluate((n) => {
        n.scrollTop = 1e6;
        return { overflow: n.scrollHeight - n.clientHeight, top: n.scrollTop, sideways: n.scrollWidth - n.clientWidth, bottom: n.getBoundingClientRect().bottom, view: innerHeight };
      });
      expect(r.bottom, box).toBeLessThanOrEqual(r.view);
      expect(r.sideways, box).toBeLessThanOrEqual(0);
      if (r.overflow > 0) expect(Math.abs(r.top - r.overflow), box).toBeLessThanOrEqual(1);
      if (box === '.start' || box === '.onb') expect(r.overflow, box).toBeGreaterThan(0);
    }
    // the hovered tile's 4px lift stays inside the scroll box
    await page.locator('.grid').evaluate((n) => (n.scrollTop = 0));
    await page.locator('.tile').first().hover();
    await settle(300);
    expect(await page.locator('.grid').evaluate((g) => g.querySelector('.tile')!.getBoundingClientRect().top - g.getBoundingClientRect().top)).toBeGreaterThan(0);

    await page.getByRole('button', { name: 'Add router' }).click();
    await ui.waitOverlay('routerDialog');
    await overlay.getByRole('button', { name: 'More icons' }).click();
    await expect(overlay.locator('.icon-grid [role="radio"]')).toHaveCount(22);
    await overlay.getByRole('radio', { name: 'Icon icon1' }).click();
    await overlay.getByRole('button', { name: 'Fewer icons' }).click();
    // the quick row keeps the chosen icon on show
    await expect(overlay.getByRole('radio', { name: 'Icon icon1' })).toHaveAttribute('aria-checked', 'true');
    await overlay.getByRole('button', { name: 'Cancel' }).scrollIntoViewIfNeeded();
    await overlay.getByRole('button', { name: 'Cancel' }).click();
    await ui.waitOverlay(null);
  } finally {
    await resize(before.width, before.height);
  }
});

test('⋮ menu theme swatches change all three views; the dark-mode button too', async () => {
  const all = [ui.chrome, ui.page, ui.overlay];
  const attr = (name: string) => Promise.all(all.map((p) => p.locator('html').getAttribute(name)));
  await toolbar('Menu').click();
  await ui.waitOverlay('mainMenu');
  for (const [swatch, id] of [['Midnight', 'midnight'], ['Violet', 'violet'], ['Graphite', 'sky']] as const) {
    await ui.overlay.getByRole('radio', { name: swatch }).click();
    await until(() => attr('data-theme'), (v) => v.every((t) => t === id));
    await expect(ui.overlay.getByRole('radio', { name: swatch })).toHaveAttribute('aria-checked', 'true');
  }
  await ui.overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
  await ui.page.evaluate(() => window.rp.settings.set({ mode: 'light' }));
  await toolbar('Switch to dark mode').click();
  await until(() => attr('data-mode'), (v) => v.every((m) => m === 'dark'));
  await toolbar('Switch to light mode').click();
  await until(() => attr('data-mode'), (v) => v.every((m) => m === 'light'));
});

test('find bar: tight rect under the chrome, typing is kept, matches are counted, reopening starts empty', async () => {
  const { overlay } = ui;
  await goRouters();
  await openTile('Home router 2');
  await ui.waitView('router');
  await bannerText();
  await menuItem(/Find on page/);
  await ui.waitOverlay('find');
  const size = await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  expect((await ui.bounds()).overlay).toEqual({ x: size.width - 392, y: 130, width: 380, height: 56 });
  expect(await ui.viewAt(200, 400)).toBe('router');
  const input = overlay.locator('.findbar input');
  await input.pressSequentially('MockWiFi', { delay: 30 });
  await expect(overlay.getByTestId('find-count')).toHaveText('1 of 1');
  await expect(input).toHaveValue('MockWiFi');
  await overlay.getByRole('button', { name: 'Next match' }).click();
  await overlay.getByRole('button', { name: 'Close find bar' }).click();
  await ui.waitOverlay(null);
  await ui.key('router', 'F', ['control']);
  await ui.waitOverlay('find');
  await expect(overlay.locator('.findbar input')).toHaveValue('');
  await expect(overlay.getByTestId('find-count')).toHaveText('0 of 0');
  await overlay.locator('.findbar input').press('Escape');
  await ui.waitOverlay(null);
});

test('keyboard shortcuts work from every view, exactly once', async () => {
  await closeExtraTabs();
  await goRouters();
  await openTile('Home router 2');
  await ui.waitView('router');
  const routerTab = (await ui.activeTab()).id as string;
  const routerId = (await routers()).find((r) => r.name === 'Home router 2')!.id;
  // Ctrl+P on a router page opens one print preview tab on both Modern and Legacy.
  const printed = async () => (await ui.tabs()).filter((t) => t.view === 'pdf').length;
  await ui.overlay.evaluate(() => {
    const w = window as unknown as { __toasts: string[] };
    w.__toasts = [];
    window.rp.overlay.onRequest((r) => {
      if (r?.kind === 'toast') w.__toasts.push(r.toast.text);
    });
  });
  const toasts = (text: string) =>
    ui.overlay.evaluate((t) => (window as unknown as { __toasts: string[] }).__toasts.filter((x) => x === t).length, text);

  type From = 'chrome' | 'page' | 'overlay' | 'router';
  const openMenu = async () => {
    await toolbar('Menu').click();
    await ui.waitOverlay('mainMenu');
  };
  /** puts the app where `from` is on screen: the router tab, plus a start tab (page) or the open menu */
  const ready = async (from: From) => {
    await ui.overlay.evaluate(() => window.rp.overlay.close());
    await ui.waitOverlay(null);
    await ui.chrome.evaluate((id) => window.rp.tabs.activate(id), routerTab);
    for (const t of await ui.tabs()) if (t.id !== routerTab) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
    if ((await ui.activeTab()).page) await ui.chrome.evaluate(() => window.rp.nav.back());
    await ui.waitView('router');
    if (from === 'page') {
      await ui.chrome.evaluate(() => window.rp.tabs.newTab());
      await until(ui.views, (v) => v.join() === 'page,chrome');
    }
    if (from === 'overlay') await openMenu();
  };

  for (const from of ['chrome', 'page', 'overlay', 'router'] as const) {
    const onRouterPage = from !== 'page';
    const label = (k: string) => `${k} from ${from}`;
    /** one press, and the number must move by exactly one */
    const once = async (what: string, read: () => Promise<number>, press: () => Promise<void>, step = 1) => {
      const before = await read();
      await press();
      await until(read, (n) => n !== before);
      await settle();
      expect(await read(), label(what)).toBe(before + step);
    };
    const tabCount = async () => (await ui.tabs()).length;

    await ready(from);
    await once('Ctrl+T', tabCount, () => ui.key(from, 'T', ['control']));

    await ready(from);
    if (from === 'router') {
      // close a second router tab, not the one under test
      await ui.page.evaluate((id) => window.rp.nav.openRouter(id, 'newTab'), routerId);
      await ui.waitView('router');
    } else if (from !== 'page') {
      await ui.chrome.evaluate(() => window.rp.tabs.newTab());
      await ui.chrome.evaluate(() => window.rp.tabs.newTab());
      if (from === 'overlay') await openMenu();
    }
    await once('Ctrl+W', tabCount, () => ui.key(from, 'W', ['control']), -1);

    await ready(from);
    await ui.key(from, 'D', ['control']);
    await ui.waitOverlay('routerDialog');
    await ui.overlay.keyboard.press('Escape');
    await ui.waitOverlay(null);

    await ready(from);
    await ui.key(from, 'F', ['control']);
    if (onRouterPage) await ui.waitOverlay('find');
    else {
      await settle();
      expect(await ui.overlayKind(), label('Ctrl+F')).toBeNull();
    }

    await ready(from);
    const read = onRouterPage ? printed : () => toasts('Open a router page to print it');
    await once('Ctrl+P', read, () => ui.key(from, 'P', ['control']));

    await ready(from);
    await once('Ctrl+Shift+Del', () => toasts('Browsing data cleared'), () => ui.key(from, 'Delete', ['control', 'shift']));

    await ready(from);
    await once('Ctrl+=', async () => (await settings()).zoomPercent, () => ui.key(from, '=', ['control']), 10);
    await ui.page.evaluate(() => window.rp.settings.set({ zoomPercent: 100 }));

    await ready(from);
    await ui.key(from, 'L', ['control']);
    await until(ui.focused, (f) => f === 'chrome');
    await until(() => ui.chrome.evaluate(() => document.activeElement?.getAttribute('data-k')), (k) => k === 'addr');
    await address().blur();

    await ready(from);
    const count = await tabCount();
    await ui.key(from, 'O', ['control', 'shift']);
    await until(ui.activeTab, (t: any) => t.page === 'routers');
    expect(await tabCount(), label('Ctrl+Shift+O')).toBe(count);

    await ready(from);
    await ui.key(from, 'F1');
    await until(ui.activeTab, (t: any) => t.page === 'onboarding');
    await ui.page.getByRole('heading', { name: 'Welcome to Router Page' }).waitFor();
  }
  await ready('chrome');
});

test('Help and feedback opens the welcome tour; the address shows the settings section', async () => {
  await closeExtraTabs();
  await menuItem(/Security for old routers/);
  await ui.page.getByRole('switch', { name: 'Ask before using a saved sign-in' }).waitFor();
  await expect(address()).toHaveValue('routerpage://settings/security');
  // saved sign-ins have their own section: the security page does not repeat it
  await expect(ui.page.locator('.set-body .card')).toHaveCount(1);
  const tour = ui.page.getByRole('button', { name: 'Show the welcome tour' });
  await ui.page.getByRole('button', { name: 'General', exact: true }).click();
  await expect(ui.page.locator('.card', { has: ui.page.locator('.about-icon') }).filter({ has: tour })).toHaveCount(1);
  await ui.page.getByRole('button', { name: 'About', exact: true }).click();
  await expect(address()).toHaveValue('routerpage://settings/about');
  await expect(tour).toHaveCount(0);
  const runtime = await ui.app.evaluate(({ app }) => ({
    version: app.getVersion(),
    electron: process.versions.electron,
    chromium: process.versions.chrome,
    installKind: (globalThis as any).__rp.info.installKind as string,
  }));
  const channelLabel = channelId === 'modern' ? '64-bit' : '32-bit';
  await expect(ui.page.locator('.about-head .card-sub')).toHaveText(`${runtime.version} · ${channelLabel} · ${runtime.installKind}`);
  await expect(ui.page.locator('.about-versions')).toContainText(`Electron ${runtime.electron} · Chromium ${runtime.chromium} · ${channelLabel}`);
  await expect(ui.page.locator('.author .author-text > span')).toHaveText('Created by Eng. Mohamed Hosny');
  await until(() => ui.page.locator('.author img').evaluate((el: HTMLImageElement) => el.naturalWidth), (w) => w === 256);
  await expect(ui.page.locator('.author .author-link')).toHaveText(['GitHub', 'LinkedIn']);
  // the Credits card is gone from About (the licences live in the open-source notices)
  await expect(ui.page.locator('.credit')).toHaveCount(0);
  // Chromium 108 must stretch the tile button's rows like Chromium 148 does
  await goRouters();
  const widths = await ui.page.locator('.tile-open').first().evaluate((el) => [el.querySelector('.thumb')!.clientWidth, el.querySelector('.tile-cred')!.clientWidth, el.clientWidth]);
  expect(widths[0]).toBe(widths[2]! - 32);
  expect(widths[1]).toBe(widths[2]! - 32);
  await menuItem(/About Router Page/);
  // Enter on the page's own address is not "open this router"
  await address().press('Enter');
  await settle();
  expect(await ui.activeTab()).toMatchObject({ view: 'internal', page: 'settings', section: 'about' });
  await menuItem(/Help and feedback/);
  await ui.page.getByRole('heading', { name: 'Welcome to Router Page' }).waitFor();
  await goRouters();
  await expect(address()).toHaveValue('routerpage://routers');
});

test('what is being typed in the address field survives pushes from the app', async () => {
  await toolbar('Start page').click();
  await ui.key('page', 'L', ['control']);
  await until(() => ui.chrome.evaluate(() => document.activeElement?.getAttribute('data-k')), (k) => k === 'addr');
  await ui.chrome.keyboard.type('192.168.');
  // two pushes that re-render the chrome while the user is typing
  for (const mode of ['dark', 'light'] as const) {
    await ui.page.evaluate((m) => window.rp.settings.set({ mode: m }), mode);
    await until(() => ui.chrome.locator('html').getAttribute('data-mode'), (m) => m === mode);
  }
  await ui.chrome.keyboard.type('1.1');
  await expect(address()).toHaveValue('192.168.1.1');
  await ui.chrome.keyboard.press('Escape');
});

test('the start-page router picker is a setting; 32-bit and low-resource show the 2D render', async () => {
  const { page } = ui;
  const hero = async () => {
    await toolbar('Start page').click();
    await page.locator('.hero-slot').waitFor();
    return page.locator('.hero-slot');
  };
  expect((await settings()).hero).toBe('glb:rezus');
  const slot = await hero();
  if (modern) await expect(slot.locator('canvas')).toHaveCount(1);
  else {
    await expect(slot.locator('canvas')).toHaveCount(0);
    await expect(slot.locator('img')).toHaveAttribute('src', 'assets/hero/rezus.webp');
    await expect(page.locator('script[src="hero3d.js"]')).toHaveCount(0);
  }

  await menuItem(/^Settings$/);
  await page.getByRole('button', { name: 'Appearance' }).click();
  await page.getByTestId('hero-setA3').click();
  await expect(page.getByTestId('hero-setA3')).toHaveAttribute('aria-checked', 'true');
  await until(async () => stored().hero as string, (h) => h === 'setA3');
  expect(await page.evaluate(() => window.localStorage.getItem('rp.hero'))).toBeNull();
  await expect((await hero()).locator('img')).toHaveAttribute('src', 'assets/routers/setA3.webp');

  // low-resource mode (the 32-bit build) keeps the router art moving: its lights and its float
  await expect(page.locator('html.rp-lowres')).toHaveCount(modern ? 0 : 1);
  await page.emulateMedia({ reducedMotion: 'no-preference' });
  await ui.chrome.evaluate(() => window.rp.settings.set({ hero: 'setA2' }));
  await expect(slot.locator('img')).toHaveAttribute('src', 'assets/routers/setA2.webp');
  const running = (selector: string) =>
    slot.locator(selector).first().evaluate((el) => el.getAnimations().filter((a) => a.playState === 'running').length);
  expect(await running('.rs-led b')).toBeGreaterThan(0);
  expect(await running('.rs-float')).toBeGreaterThan(0);
  expect(await running('.rs-shadow')).toBeGreaterThan(0);
  // the system's "reduce motion" still stops them
  await page.emulateMedia({ reducedMotion: 'reduce' });
  expect(await running('.rs-led b')).toBe(0);
  expect(await running('.rs-float')).toBe(0);
  await page.emulateMedia({ reducedMotion: null });
  // the chrome and the ⋮ menu may set it (appearance); an id outside the catalog is ignored
  await ui.chrome.evaluate(() => window.rp.settings.set({ hero: 'glb:rezus' }));
  await ui.chrome.evaluate(() => window.rp.settings.set({ hero: 'nope' }));
  expect((await settings()).hero).toBe('glb:rezus');
});

test('the router certificate changed: the question appears, and "Trust it and sign in" signs in', async () => {
  const { overlay } = ui;
  const ports = { http: mock.httpPort, https: mock.httpsPort };
  await mock.close();
  mock = await startMockRouter({ password: PASSWORD, ports });
  await goRouters();
  await openTile('Home router 2');
  await ui.waitOverlay('confirmSignIn', 20_000);
  const dialog = overlay.getByRole('alertdialog');
  await expect(dialog).toContainText("Home router 2's certificate changed");
  expect(mock.stats.logins).toBe(0);
  const size = await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  expect((await ui.bounds()).overlay).toEqual({ x: 0, y: 0, width: size.width, height: size.height });
  await overlay.getByRole('button', { name: 'Trust it and sign in' }).click();
  await ui.waitView('router');
  expect(await bannerText()).toContain('signed in as admin automatically');
  expect(mock.stats.logins).toBe(1);
});

test('the dialog does not take the focus back from a field the user already moved to', async () => {
  const { page, overlay } = ui;
  await goRouters();
  // hold back the overlay's next frame: that is where it focuses the first field
  await overlay.evaluate(() => {
    const w = window as unknown as { __frames: FrameRequestCallback[]; __raf: typeof requestAnimationFrame };
    w.__frames = [];
    w.__raf = window.requestAnimationFrame;
    window.requestAnimationFrame = (cb) => w.__frames.push(cb);
  });
  await page.getByRole('button', { name: 'Add router' }).click();
  await ui.waitOverlay('routerDialog');
  await overlay.locator('[data-k="dlg-ip"]').focus();
  await overlay.evaluate(() => {
    const w = window as unknown as { __frames: FrameRequestCallback[]; __raf: typeof requestAnimationFrame };
    window.requestAnimationFrame = w.__raf;
    w.__frames.forEach((cb) => cb(performance.now()));
  });
  await overlay.keyboard.type('192.168.1.9');
  await expect(overlay.locator('[data-k="dlg-ip"]')).toHaveValue('192.168.1.9');
  await expect(overlay.locator('[data-k="dlg-name"]')).toHaveValue('');
  await overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
  // untouched, the first field gets the focus
  await page.getByRole('button', { name: 'Add router' }).click();
  await ui.waitOverlay('routerDialog');
  await until(() => overlay.evaluate(() => document.activeElement?.getAttribute('data-k')), (k) => k === 'dlg-name');
  await overlay.keyboard.press('Escape');
  await ui.waitOverlay(null);
});

test('many routers: tiles keep their size, the grid scrolls, and the position survives pushes', async () => {
  const { page } = ui;
  await goRouters();
  // queried in one go: a re-render replaces the elements
  const height = () => page.evaluate(() => document.querySelector<HTMLElement>('.tile')?.offsetHeight ?? 0);
  const normal = await until(height, (h) => h > 0);
  for (let i = 0; i < 14; i++) {
    await ui.overlay.evaluate((n) => window.rp.routers.save({ name: `Extra ${n}`, ip: `127.0.1.${n + 1}`, icon: 'setB1', rememberSignIn: false }), i);
  }
  await until(() => page.locator('.tile').count(), (n) => n >= 16);
  // the first row no longer shares the add tile's 238px minimum: at most 1px less than before
  await settle();
  expect(Math.abs((await height()) - normal)).toBeLessThanOrEqual(1);
  const top = () => page.locator('.grid').evaluate((el) => el.scrollTop);
  await page.mouse.move(600, 400);
  await page.mouse.wheel(0, 300);
  await until(top, (t) => t > 100);
  await settle();
  const scrolled = await top();
  await page.evaluate(() => window.rp.settings.set({ theme: 'violet' }));
  await until(() => page.locator('html').getAttribute('data-theme'), (t) => t === 'violet');
  await settle();
  expect(await top()).toBe(scrolled);
  await page.evaluate(() => window.rp.settings.set({ theme: 'sky' }));
});

test('zero CSP violations and zero console errors in the three views', async () => {
  expect(ui.problems).toEqual([]);
});

test('Legacy carries no three.js; Modern keeps it only in hero3d.js', async () => {
  const files: string[] = [];
  const walk = (dir: string) => {
    for (const e of fs.readdirSync(dir, { withFileTypes: true })) {
      if (e.isDirectory()) walk(path.join(dir, e.name));
      else if (/\.(js|html)$/.test(e.name)) files.push(path.join(dir, e.name));
    }
  };
  walk(appDir);
  const withThree = files.filter((f) => /WebGLRenderer|GLTFLoader/.test(fs.readFileSync(f, 'utf8'))).map((f) => path.basename(f));
  expect(withThree).toEqual(modern ? ['hero3d.js'] : []);
});
