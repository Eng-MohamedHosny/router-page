/**
 * Zoom on the app's own screens, the floating preview of a torn-out tab, "Add router" on scan results and
 * the themed scrollbars,
 * in the real app on whichever channel is selected. Mock routers on loopback only; the drag is real pointer
 * input in the chrome view and the cursor main sees is the test's (the real mouse is never touched).
 */
import { test, expect } from '@playwright/test';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { until } from './harness.ts';
import { launchAppUi, windowRect, type AppUi } from './app-harness.ts';
import { portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

let saved: MockRouter;
let fresh: MockRouter;
let ui: AppUi;

test.beforeAll(async () => {
  saved = await startMockRouter();
  fresh = await startMockRouter({ host: '127.0.0.2' });
  ui = await launchAppUi(
    { ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': saved, '127.0.0.2': fresh }), ROUTERPAGE_TEST_SCAN: '127.0.0.1,127.0.0.2' },
    { onboardingDone: true },
  );
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(1280, 800));
  await ui.page.evaluate(() => window.rp.routers.save({ name: 'Home router', icon: 'white2c', ip: '127.0.0.1', rememberSignIn: false }));
});
test.afterAll(async () => {
  await ui?.close();
  await saved?.close();
  await fresh?.close();
});

const settle = (ms = 400) => new Promise((r) => setTimeout(r, ms));
const windowCount = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all().filter((w: any) => !w.window.isDestroyed()).length as number);

/** What each view of window `i` really renders at, in percent of the screen's own scale. */
const scales = (i = 0) =>
  ui.app.evaluate(async (_e, n) => {
    const w = (globalThis as any).__rp.manager.all()[n];
    const out: Record<string, number> = {};
    for (const name of ['chrome', 'page', 'overlay']) out[name] = await w[`${name}Contents`].executeJavaScript('devicePixelRatio');
    return out as { chrome: number; page: number; overlay: number };
  }, i);

async function expectZoom(percent: number, win = 0): Promise<void> {
  // the chrome view is never zoomed: it IS the screen's scale
  const s = await until(() => scales(win), (v) => Math.round((v.page / v.chrome) * 100) === percent);
  expect(s.overlay).toBe(s.chrome);
  expect(await ui.page.evaluate(() => window.rp.settings.get().then((x) => x.zoomPercent))).toBe(percent);
}

const setZoom = async (zoomPercent: number) => {
  await ui.page.evaluate((z) => window.rp.settings.set({ zoomPercent: z }), zoomPercent);
  await expectZoom(zoomPercent);
};

/** anything on the screen that would need a sideways scroll, or the footer lying over content */
const layoutProblems = () =>
  ui.page.evaluate(() => {
    const out: string[] = [];
    for (const e of document.querySelectorAll<HTMLElement>('#root > *, .settings, .grid, .hero-card, .onb-card, .err-card, .set-body')) {
      if (e.scrollWidth > e.clientWidth + 1) out.push(`${e.className}: ${e.scrollWidth} > ${e.clientWidth}`);
    }
    const footer = document.querySelector<HTMLElement>('.footer');
    const screen = document.querySelector<HTMLElement>('.start, .onb');
    if (footer && footer.offsetParent && screen && screen.getBoundingClientRect().bottom > footer.getBoundingClientRect().top + 1) out.push('footer overlaps');
    return out;
  });

// ---------------------------------------------------------------- zoom on the app's own screens

test('zoom: keyboard, Ctrl+wheel and the menu zoom the app screens; the toolbar and menus stay at 100%', async () => {
  await expectZoom(100);
  await ui.key('page', '=', ['control']);
  await expectZoom(110);
  await ui.key('chrome', '=', ['control']);
  await expectZoom(120);
  await ui.app.evaluate(() => {
    const wc = (globalThis as any).__rp.manager.all()[0].pageContents;
    wc.sendInputEvent({ type: 'mouseWheel', x: 200, y: 200, deltaX: 0, deltaY: 120, wheelTicksY: 1, modifiers: ['control'], canScroll: true });
  });
  await expectZoom(130);

  await ui.chrome.getByRole('button', { name: 'Menu', exact: true }).click();
  await ui.waitOverlay('mainMenu');
  await ui.overlay.locator('.zoom-grp span').getByText('130%').waitFor();
  await ui.overlay.getByRole('button', { name: 'Zoom out' }).click();
  await expectZoom(120);
  await ui.overlay.locator('.zoom-grp span').getByText('120%').waitFor();
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);

  await ui.key('page', '0', ['control']);
  await expectZoom(100);
});

test('zoom 150% and 200%: every screen reflows and scrolls; nothing needs a sideways scroll or is covered', async () => {
  for (const zoom of [150, 200]) {
    await setZoom(zoom);
    for (const page of ['start', 'routers', 'onboarding'] as const) {
      await ui.chrome.evaluate((p) => window.rp.nav.showPage(p), page);
      await settle();
      expect(await layoutProblems(), `${page} at ${zoom}%`).toEqual([]);
    }
    for (const section of ['general', 'appearance', 'security', 'about'] as const) {
      await ui.chrome.evaluate((s) => window.rp.nav.showPage('settings', 'current', s), section);
      await settle(200);
      expect(await layoutProblems(), `settings ${section} at ${zoom}%`).toEqual([]);
    }
  }
  expect(ui.problems).toEqual([]);
});

test('zoom: a menu opened from a zoomed screen lands at its button, and a new window starts zoomed', async () => {
  await setZoom(150);
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers'));
  await ui.page.locator('.tile-more').first().waitFor();
  await settle();
  const button = await windowRect(ui.page, '.tile-more');
  await ui.page.locator('.tile-more').first().click();
  await ui.waitOverlay('routerMenu');
  // under the button, ending 14px past it (overlay.ts), both in window pixels. Waited for: the overlay view
  // is resized after the request arrives, and the menu pops in
  const top = 94 + (button.y + button.height) * 1.5 + 4;
  const right = (button.x + button.width) * 1.5 + 14;
  await until(
    () => windowRect(ui.overlay, '.menu.router'),
    (menu) => Math.abs(menu.y - top) < 8 && Math.abs(menu.x + menu.width - right) < 8,
  );
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);

  await ui.chrome.evaluate(() => window.rp.nav.showPage('start', 'newWindow'));
  await until(windowCount, (n) => n === 2);
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[1].ready);
  await expectZoom(150, 1);
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[1].window.close());
  await until(windowCount, (n) => n === 1);
  await setZoom(100);
});

// ---------------------------------------------------------------- the preview of a torn-out tab

const preview = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.dragPreview.state());
const setCursor = (p: { x: number; y: number }) => ui.app.evaluate((_e, c) => (globalThis as any).__rp.setCursor(c), p);
const focusedWindow = () => ui.app.evaluate(({ BrowserWindow }) => BrowserWindow.getFocusedWindow()?.id ?? null);
const card = () =>
  ui.app.evaluate(async () => {
    const wc = (globalThis as any).__rp.manager.dragPreview.window.webContents;
    return wc.executeJavaScript(
      `({ title: document.querySelector('.dragcard .title').textContent, label: document.querySelector('.dragcard .label').textContent, theme: document.documentElement.dataset.theme, bridge: typeof window.rp, node: typeof window.require })`,
    ) as Promise<{ title: string; label: string; theme: string; bridge: string; node: string }>;
  });

test('tear-off preview: appears while the tab is outside, never takes the focus, follows the cursor, and goes after the drop', async () => {
  await ui.chrome.evaluate(() => window.rp.nav.showPage('start'));
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await until(ui.tabs, (t) => t.length === 2);
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 2);
  const bounds = await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  expect(await preview()).toMatchObject({ exists: false });

  const tab = (await ui.chrome.locator('.tab').nth(1).boundingBox())!;
  const from = { x: tab.x + 60, y: tab.y + tab.height / 2 };
  const outside = { x: bounds.x + 500, y: bounds.y + 320 };
  await setCursor(outside);
  const focused = await focusedWindow();
  await ui.chrome.mouse.move(from.x, from.y);
  await ui.chrome.mouse.down();
  await ui.chrome.mouse.move(from.x + 12, from.y, { steps: 3 });
  // still inside the strip: no card
  expect(await preview()).toMatchObject({ exists: false });
  await ui.chrome.mouse.move(from.x + 30, 260, { steps: 6 });

  const shown = await until(preview, (p) => p.visible);
  expect(shown).toMatchObject({ focusable: false, focused: false, action: 'newWindow', title: 'My routers' });
  expect(await focusedWindow()).toBe(focused);
  // its own document, with the theme, and nothing to talk to the app with
  expect(await card()).toEqual({ title: 'My routers', label: 'Move to new window', theme: 'sky', bridge: 'undefined', node: 'undefined' });
  // it hangs beside the cursor and follows it
  await setCursor({ x: outside.x + 100, y: outside.y + 40 });
  await until(preview, (p) => p.bounds!.x === shown.bounds!.x + 100 && p.bounds!.y === shown.bounds!.y + 40);
  expect(await windowCount()).toBe(1);

  // back over its own strip: gone, and the tabs reorder again
  await setCursor({ x: bounds.x + 120, y: bounds.y + 20 });
  await ui.chrome.mouse.move(from.x - 150, from.y, { steps: 6 });
  await until(preview, (p) => !p.visible);
  await expect(ui.chrome.locator('.tab.detaching')).toHaveCount(0);

  // out again, then dropped
  await setCursor(outside);
  await ui.chrome.mouse.move(from.x, 260, { steps: 6 });
  await until(preview, (p) => p.visible);
  expect(await focusedWindow()).toBe(focused);
  await ui.chrome.mouse.up();
  await until(windowCount, (n) => n === 2);
  await until(preview, (p) => !p.visible);
  await until(preview, (p) => !p.exists, 5000);
});

test('tear-off preview: another window’s strip says so; the only tab moves its window', async () => {
  // the second window (from the drop above) holds one tab; drag it over the first window's strip
  await ui.app.evaluate(async () => {
    const [first, second] = (globalThis as any).__rp.manager.all();
    await second.ready;
    first.window.setPosition(40, 20);
    second.window.setPosition(40, 360);
  });
  const first = await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  const start = async (cursor: { x: number; y: number }) => {
    await setCursor(cursor);
    await ui.app.evaluate(() => {
      const w = (globalThis as any).__rp.manager.all()[1];
      (globalThis as any).__rp.manager.previewDrag(w, w.tabInfos()[0].id);
    });
  };
  await start({ x: first.x + 600, y: first.y + 20 });
  await until(preview, (p) => p.visible && p.action === 'thisWindow');
  expect((await card()).label).toBe('Move to this window');
  // anywhere else, the only tab takes its window along
  await setCursor({ x: first.x + 600, y: first.y + 200 });
  await until(preview, (p) => p.action === 'move');
  await until(card, (c) => c.label === 'Move window here');

  // closing the dragged window takes the card with it
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[1].window.close());
  await until(windowCount, (n) => n === 1);
  expect(await preview()).toMatchObject({ exists: false });
});

test('tear-off preview: Escape and a plain reorder leave nothing behind; a view cannot show it for another window’s tab', async () => {
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'newTab'));
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 2);
  const tab = (await ui.chrome.locator('.tab').nth(1).boundingBox())!;
  await setCursor({ x: 600, y: 500 });
  await ui.chrome.mouse.move(tab.x + 60, tab.y + 10);
  await ui.chrome.mouse.down();
  await ui.chrome.mouse.move(tab.x + 60, 260, { steps: 6 });
  await until(preview, (p) => p.visible);
  await ui.chrome.keyboard.press('Escape');
  await until(preview, (p) => !p.visible);
  await ui.chrome.mouse.up();
  expect(await windowCount()).toBe(1);

  await ui.chrome.evaluate(() => window.rp.tabs.dragPreview('t9999'));
  await settle();
  expect((await preview()).visible).toBe(false);
  await until(preview, (p) => !p.exists, 5000);
});

// ---------------------------------------------------------------- scan results

const dialogFields = () =>
  ui.overlay.evaluate(() => ({
    name: document.querySelector<HTMLInputElement>('[data-k="dlg-name"]')?.value,
    ip: document.querySelector<HTMLInputElement>('[data-k="dlg-ip"]')?.value,
    title: document.querySelector('.dlg-head h2')?.textContent,
  }));

test('scan results: only unsaved devices get "Add router", which opens the dialog filled in; welcome step 3 has none', async () => {
  for (const t of (await ui.tabs()).slice(1)) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
  await ui.chrome.evaluate(() => window.rp.nav.showPage('start'));
  await ui.page.getByRole('button', { name: 'Find my router' }).click();
  const rows = ui.page.locator('.scan-panel .found-row');
  await until(() => rows.count(), (n) => n === 2);
  await expect(rows.nth(0).locator('.nm')).toHaveText('Home router');
  const label = (await rows.nth(1).locator('.nm').textContent())!;
  expect(label.length).toBeGreaterThan(0);
  await expect(ui.page.getByRole('button', { name: 'Add router 127.0.0.1' })).toHaveCount(0);

  await ui.page.getByRole('button', { name: 'Add router 127.0.0.2' }).click();
  await ui.waitOverlay('routerDialog');
  expect(await dialogFields()).toEqual({ name: label, ip: '127.0.0.2', title: 'Add a router' });
  // the button did not open the device, as a click on its row would
  expect((await ui.activeTab()).view).toBe('internal');
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);

  // the same glass button as "Scan again", at rest: the click left the mouse on it, so leave and let the hover fade end
  await ui.page.mouse.move(1, 1);
  await until(() => ui.page.locator('.scan-panel .add-found, .chip.find-btn').evaluateAll((els) => els.reduce((n, e) => n + e.getAnimations().length, 0)), (n) => n === 0);
  const look = (selector: string) =>
    ui.page.locator(selector).evaluate((e) => {
      const s = getComputedStyle(e);
      return [s.height, s.borderRadius, s.backgroundColor, s.borderColor, s.color, s.fontSize, s.fontWeight, s.paddingLeft];
    });
  expect(await look('.scan-panel .add-found')).toEqual(await look('.chip.find-btn'));

  await ui.page.getByRole('button', { name: 'Add router 127.0.0.2' }).click();
  await ui.waitOverlay('routerDialog');
  await ui.overlay.getByRole('dialog').getByRole('button', { name: 'Add router' }).click();
  // saved now: it shows the saved name and the button is gone
  await expect(ui.page.getByRole('button', { name: 'Add router 127.0.0.2' })).toHaveCount(0);
  await expect(rows.nth(1).locator('.nm')).toHaveText(label);

  await ui.chrome.evaluate(() => window.rp.nav.showPage('onboarding'));
  for (let step = 1; step < 3; step++) await ui.page.locator('.onb-nav .btn-primary').click();
  await until(() => ui.page.locator('.found-list .found-row').count(), (n) => n === 2);
  await expect(ui.page.locator('.found-list .found-row').nth(0).locator('.nm')).toHaveText('Home router');
  await expect(ui.page.locator('.found-list .add-found')).toHaveCount(0);
  expect(await ui.page.evaluate(() => window.rp.routers.list().then((l) => l.map((r) => r.ip)))).toEqual(['127.0.0.1', '127.0.0.2']);
  expect(ui.problems).toEqual([]);
});

// ---------------------------------------------------------------- scrollbars

test('scrollbars: a 12px themed lane on the app screens and on router pages, frames included, touching nothing else', async () => {
  for (const t of (await ui.tabs()).slice(1)) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'current', 'appearance'));
  await ui.page.locator('.set-body .hero-grid').first().waitFor();
  expect(await ui.page.evaluate(() => { const e = document.querySelector<HTMLElement>('.set-body')!; return e.offsetWidth - e.clientWidth; })).toBe(12);

  await ui.chrome.evaluate((u) => window.rp.nav.open(u), `http://127.0.0.1:${saved.httpPort}/plain.html`);
  await until(ui.activeTab, (t: any) => t.view === 'router' && t.progress === null);
  const styles = await ui.router<number>('document.querySelectorAll("style, link").length');
  await ui.router(`(() => {
    const tall = '<div style="height:3000px">x</div>';
    document.body.insertAdjacentHTML('beforeend', '<div id="box" style="overflow:auto;height:60px;width:200px">' + tall + '</div>' + tall);
    const frame = document.createElement('iframe');
    frame.id = 'framed';
    frame.style.cssText = 'width:300px;height:120px';
    // a frame like a router's own: a same-origin document
    frame.src = 'target.html';
    document.body.prepend(frame);
    return new Promise((done) => frame.addEventListener('load', () => { frame.contentDocument.body.insertAdjacentHTML('beforeend', tall); done(1); }, { once: true }));
  })()`);
  const lanes = () =>
    ui.router<{ page: number; box: number; frame: number }>(`(() => {
      const box = document.getElementById('box');
      const frame = document.getElementById('framed');
      const doc = frame.contentDocument.documentElement;
      return { page: innerWidth - document.documentElement.clientWidth, box: box.offsetWidth - box.clientWidth, frame: frame.contentWindow.innerWidth - doc.clientWidth };
    })()`);
  await until(lanes, (l) => l.page === 12 && l.box === 12 && l.frame === 12);
  // no element was added for it, the shims are still there, and the page still has no bridge
  expect(await ui.router('[document.querySelectorAll("style, link").length, document.documentElement.getAttribute("data-rp-shim"), typeof window.rp]')).toEqual([styles, '1', 'undefined']);
  // a new document gets it again
  await ui.chrome.evaluate(() => window.rp.nav.reload());
  await until(
    () => ui.router<number>(`(document.body.insertAdjacentHTML('beforeend', '<div style="height:3000px"></div>'), innerWidth - document.documentElement.clientWidth)`).catch(() => 0),
    (lane) => lane === 12,
  );
  expect(ui.problems).toEqual([]);
});
