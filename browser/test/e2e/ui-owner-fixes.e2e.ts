/**
 * The owner's round 4 list, in the real app on whichever channel is selected: a released tab is never left
 * out of its slot, and dragging reflows nothing until the drop. Real pointer input in the chrome view; the
 * cursor main sees is the test's (the real mouse is never touched).
 */
import { test, expect } from '@playwright/test';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';

test.describe.configure({ mode: 'serial' });

let ui: AppUi;

test.beforeAll(async () => {
  ui = await launchAppUi({}, { onboardingDone: true });
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(1280, 800));
  await ui.chrome.emulateMedia({ reducedMotion: 'no-preference' });
});
test.afterAll(async () => {
  await ui?.close();
});

const settle = (ms = 400) => new Promise((r) => setTimeout(r, ms));
const windowCount = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all().filter((w: any) => !w.window.isDestroyed()).length as number);

// ---------------------------------------------------------------- tab drag

/** Where every tab and the "+" button are drawn, in order, with whatever offset is still on them. */
const strip = () =>
  ui.chrome.evaluate(() =>
    [...document.querySelectorAll<HTMLElement>('.tab, .tab-new')].map((e) => ({
      id: e.getAttribute('data-tab') ?? '+',
      x: Math.round(e.getBoundingClientRect().left),
      offset: e.style.transform,
    })),
  );
const xs = (s: { x: number }[]) => s.map((e) => e.x);
const ids = (s: { id: string }[]) => s.map((e) => e.id).filter((id) => id !== '+');
const activeIndex = async () => (await ui.tabs()).findIndex((t) => t.active);

/** After any release: the same slots as before, nothing offset, in the order main has. */
async function expectAtRest(slots: number[]): Promise<void> {
  await settle();
  const now = await strip();
  expect(xs(now)).toEqual(slots);
  expect(now.map((e) => e.offset).filter(Boolean)).toEqual([]);
  expect(ids(now)).toEqual((await ui.tabs()).map((t) => t.id));
}

/** Presses tab number `n` and moves the pointer by (dx, dy), leaving the button down. */
async function hold(n: number, dx: number, dy = 0): Promise<void> {
  const box = (await ui.chrome.locator('.tab').nth(n).boundingBox())!;
  const from = { x: box.x + 60, y: box.y + box.height / 2 };
  await ui.chrome.mouse.move(from.x, from.y);
  await ui.chrome.mouse.down();
  await ui.chrome.mouse.move(from.x + dx, from.y + dy, { steps: 8 });
}

test('a tab released while it overlaps its neighbour goes back to its slot, or takes the new one', async () => {
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'newTab'));
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 3);
  await settle();
  const rest = await strip();
  const [a, b, c] = ids(rest) as [string, string, string];

  await ui.chrome.evaluate(() => {
    const original = Element.prototype.animate;
    (window as any).__glides = 0;
    Element.prototype.animate = function (this: Element, ...args: any[]) {
      (window as any).__glides++;
      return original.apply(this, args as any);
    };
  });
  // the active tab: main has nothing to say during this drag, so the strip has to put itself back
  await hold(2, -80);
  expect((await strip())[2]!.x).toBe(rest[2]!.x - 80);
  await ui.chrome.mouse.up();
  await expectAtRest(xs(rest));
  expect(ids(await strip())).toEqual([a, b, c]);
  expect(await ui.chrome.evaluate(() => (window as any).__glides)).toBeGreaterThan(0);

  // past the middle of its neighbour: the new place
  await hold(2, -140);
  await ui.chrome.mouse.up();
  await until(ui.tabs, (t) => t.map((x) => x.id).join() === [a, c, b].join());
  await expectAtRest(xs(rest));

  // an inactive tab, released half way
  await hold(0, 70);
  await ui.chrome.mouse.up();
  await expectAtRest(xs(rest));
  expect(ids(await strip())).toEqual([a, c, b]);
});

test('a drag that is cancelled or refused leaves no tab out of its slot', async () => {
  const rest = await strip();
  const order = ids(rest);
  const cancelled = async (which: 'active' | 'inactive', cancel: () => Promise<unknown>) => {
    const active = await activeIndex();
    const n = which === 'active' ? active : active === 0 ? 1 : 0;
    await hold(n, n === 2 ? -170 : 170); // past a neighbour's middle: a drop would move it
    expect(xs(await strip())).not.toEqual(xs(rest));
    await cancel();
    // the strip is back while the button is still down
    await expectAtRest(xs(rest));
    await ui.chrome.mouse.up();
    await expectAtRest(xs(rest));
    expect(ids(await strip())).toEqual(order);
  };

  // Esc in the toolbar, and Esc where the keyboard really is after the drag showed another tab: its page
  await cancelled('active', () => ui.chrome.keyboard.press('Escape'));
  await cancelled('inactive', () => ui.key('page', 'Escape'));
  // the window loses the focus
  await cancelled('active', () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.emit('blur')));
  // the pointer capture is taken away
  await cancelled('active', async () => {
    await ui.chrome.evaluate(() => document.querySelector('.tab.dragging')!.releasePointerCapture(1));
    await ui.chrome.mouse.move(400, 21);
  });

  // main refuses the drop: a dialog over the active tab keeps it in this window
  const held = await activeIndex();
  await ui.page.evaluate(() => window.rp.overlay.open({ kind: 'routerDialog', routerId: null }));
  await ui.waitOverlay('routerDialog');
  await ui.app.evaluate(() => (globalThis as any).__rp.setCursor({ x: 600, y: 600 }));
  await hold(held, 0, 300);
  await ui.chrome.mouse.up();
  await expectAtRest(xs(rest));
  expect(await windowCount()).toBe(1);
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);
});

test('a tab held outside its strip keeps its slot: nothing reflows until the drop', async () => {
  const bounds = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.getContentBounds());
  const start = await bounds();
  await ui.app.evaluate((_e, p) => (globalThis as any).__rp.setCursor(p), { x: start.x + 500, y: start.y + 400 });
  const check = async (n: number) => {
    const rest = await strip();
    for (const [dx, dy] of [[0, 300], [170, 300], [-40, 200]] as const) {
      await hold(n, dx, dy);
      await settle(250);
      expect(xs(await strip())).toEqual(xs(rest));
      await expect(ui.chrome.locator('.tab.detaching')).toHaveCount(1);
      await ui.chrome.keyboard.press('Escape');
      await ui.chrome.mouse.up();
      await expectAtRest(xs(rest));
    }
  };
  await check(0);

  // the only tab: "+" stays right after it, and the drop moves the window
  for (const t of (await ui.tabs()).slice(1)) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 1);
  await settle();
  const rest = await strip();
  await check(0);
  await hold(0, 120, 300);
  await settle(250);
  expect(xs(await strip())).toEqual(xs(rest));
  await ui.chrome.mouse.up();
  await expectAtRest(xs(rest));
  expect(await windowCount()).toBe(1);
  await until(bounds, (b) => b.x !== start.x || b.y !== start.y);
  expect(ui.problems).toEqual([]);
});
