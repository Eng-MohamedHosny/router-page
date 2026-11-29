/**
 * The Arabic (RTL) UI in the real app, on whichever channel is selected: address/IP placeholders read RTL while
 * empty and typed addresses stay LTR, the caption buttons are mirrored, Arabic text is set in the bundled Cairo,
 * the footer items never run into each other, and IP masks inside Arabic text keep their order.
 */
import { test, expect, type Page } from '@playwright/test';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';

test.describe.configure({ mode: 'serial' });

let ui: AppUi;

test.beforeAll(async () => {
  ui = await launchAppUi({}, { onboardingDone: true, language: 'ar', recentIps: ['192.168.1.250'] });
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(1280, 800));
  for (const p of [ui.chrome, ui.page]) await until(() => p.locator('html').getAttribute('dir'), (d) => d === 'rtl');
  await ui.page.locator('[data-k="start-ip"]').waitFor();
});
test.afterAll(async () => {
  await ui?.close();
});

const settle = (ms = 300) => new Promise((r) => setTimeout(r, ms));
const dirOf = (p: Page, sel: string) =>
  p.locator(sel).evaluate((el) => {
    const cs = getComputedStyle(el);
    return { direction: cs.direction, align: cs.textAlign, empty: (el as HTMLInputElement).value === '' };
  });

test('empty address / IP boxes show their Arabic placeholder RTL; a typed address is LTR', async () => {
  for (const [p, sel] of [[ui.chrome, '[data-k="addr"]'], [ui.page, '[data-k="start-ip"]']] as const) {
    const box = p.locator(sel);
    await box.fill('');
    expect(await dirOf(p, sel)).toEqual({ direction: 'rtl', align: 'right', empty: true });
    await box.fill('192.168.1.1');
    expect(await dirOf(p, sel)).toMatchObject({ direction: 'ltr', empty: false });
    await box.fill('');
    await p.keyboard.press('Escape');
  }
  // the example IP sits at the far (left) end of the RTL placeholder, after the Arabic words
  const ph = await ui.page.locator('[data-k="start-ip"]').getAttribute('placeholder');
  expect(ph).toMatch(/192\.168\.1\.1$/);
});

test('RTL caption buttons: close at the outer (left) edge, then maximize / restore, then minimize', async () => {
  // DOM order is minimize, maximize, close; RTL lays them out right to left
  const xs = await ui.chrome.locator('.winbtns .winbtn').evaluateAll((els) =>
    els.map((el) => ({ close: el.classList.contains('close'), x: el.getBoundingClientRect().left })));
  expect(xs).toHaveLength(3);
  expect(xs[2]!.close).toBe(true);
  expect(xs[2]!.x).toBeLessThan(2);
  expect(xs[2]!.x).toBeLessThan(xs[1]!.x);
  expect(xs[1]!.x).toBeLessThan(xs[0]!.x);
  // the app icon is at the right edge (12px strip padding), the tabs between them
  const icon = await ui.chrome.locator('.app-icon-wrap').evaluate((el) => el.getBoundingClientRect().right);
  expect(icon).toBeGreaterThanOrEqual(1280 - 13);
  const tab = await ui.chrome.locator('.tab').first().evaluate((el) => el.getBoundingClientRect());
  expect(tab.right).toBeLessThanOrEqual(icon - 12 + 0.5);
  expect(tab.left).toBeGreaterThan(xs[0]!.x);
});

test('Arabic text is set in the bundled Cairo; Latin stays Plus Jakarta Sans', async () => {
  for (const p of [ui.page, ui.chrome]) {
    const r = await p.evaluate(async () => {
      await document.fonts.ready;
      // the faces the text on screen asked for are loaded by now (font-display: block)
      const cairo = [...document.fonts].filter((f) => f.family.replace(/['"]/g, '') === 'Cairo');
      return {
        family: getComputedStyle(document.body).fontFamily,
        loaded: cairo.filter((f) => f.status === 'loaded').map((f) => f.weight),
        check: document.fonts.check('16px Cairo', 'ع'),
      };
    });
    expect(r.family).toMatch(/^"?Plus Jakarta Sans"?, "?Cairo"?/);
    expect(r.loaded.length).toBeGreaterThan(0);
    expect(r.check).toBe(true);
  }
});

test('the footer items never overlap, even when the window is narrow and the page is zoomed', async () => {
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(820, 600));
  for (const zoom of [100, 175]) {
    await ui.page.evaluate((z) => window.rp.settings.set({ zoomPercent: z }), zoom);
    await settle(500);
    const r = await ui.page.locator('.footer').evaluate((f) => {
      const fb = f.getBoundingClientRect();
      const items = [...f.children].map((c) => {
        const b = c.getBoundingClientRect();
        return { left: b.left, right: b.right, top: b.top, bottom: b.bottom, h: b.height };
      });
      return { top: fb.top, bottom: fb.bottom, items };
    });
    expect(r.items).toHaveLength(5);
    const byX = [...r.items].sort((a, b) => a.left - b.left);
    for (let i = 1; i < byX.length; i++) expect(byX[i]!.left).toBeGreaterThanOrEqual(byX[i - 1]!.right - 0.5);
    // one line each, inside the bar
    for (const it of r.items) {
      expect(it.top).toBeGreaterThanOrEqual(r.top);
      expect(it.bottom).toBeLessThanOrEqual(r.bottom + 0.5);
    }
  }
  await ui.page.evaluate(() => window.rp.settings.set({ zoomPercent: 100 }));
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(1280, 800));
});

test('an IP mask inside Arabic text keeps its order (192.168.x.x, not x.x.192.168)', async () => {
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'current', 'security'));
  await until(() => ui.activeTab(), (t: any) => t.section === 'security');
  const runs = await ui.page.locator('bdi.ltr-run').evaluateAll((els) =>
    els.map((el) => ({ text: el.textContent, dir: el.getAttribute('dir'), bidi: getComputedStyle(el).unicodeBidi })));
  expect(runs.some((r) => r.text === '192.168.x.x')).toBe(true);
  for (const r of runs) expect(r).toMatchObject({ dir: 'ltr', bidi: 'embed' });
  expect(ui.problems).toEqual([]);
});
