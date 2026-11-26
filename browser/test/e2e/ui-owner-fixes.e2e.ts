/**
 * The owner's round 4 list, in the real app on whichever channel is selected: a released tab is never left
 * out of its slot and dragging reflows nothing until the drop; onboarding saves a router exactly once; one
 * router per address; the dialogs and menus animate in once. Real pointer input in the views; the cursor
 * main sees is the test's (the real mouse is never touched). Mock routers on loopback only.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';
import { portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

const PASSWORD = 'S3cret-pw-42';
let first: MockRouter;
let second: MockRouter;
let ui: AppUi;

test.beforeAll(async () => {
  first = await startMockRouter();
  second = await startMockRouter({ host: '127.0.0.2', password: PASSWORD });
  ui = await launchAppUi(
    { ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': first, '127.0.0.2': second }), ROUTERPAGE_TEST_SCAN: '127.0.0.1,127.0.0.2' },
    { onboardingDone: true },
  );
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.setContentSize(1280, 800));
  await ui.chrome.emulateMedia({ reducedMotion: 'no-preference' });
});
test.afterAll(async () => {
  await ui?.close();
  await first?.close();
  await second?.close();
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
  // it glides home; a low-resource PC gets it there at once
  const lowResource = await ui.page.evaluate(() => window.rp.app.info().then((i) => i.lowResource));
  const glides = await ui.chrome.evaluate(() => (window as any).__glides as number);
  if (lowResource) expect(glides).toBe(0);
  else expect(glides).toBeGreaterThan(0);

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

// ---------------------------------------------------------------- onboarding, one router per address

const routers = () => ui.page.evaluate(() => window.rp.routers.list());
const mainButton = () => ui.page.locator('.onb-next');
const foundRows = () => ui.page.locator('.found-list .found-row');
const dialog = () => ui.overlay.getByRole('dialog');
const field = (name: string) => ui.overlay.locator(`[data-k="dlg-${name}"]`);

/** The welcome tour, at "Let's find your router" with both mock devices listed. */
async function step3(): Promise<void> {
  await ui.chrome.evaluate(() => window.rp.nav.showPage('start'));
  await until(ui.activeTab, (t: any) => t.page === 'start');
  await ui.chrome.evaluate(() => window.rp.nav.showPage('onboarding'));
  await ui.page.getByRole('button', { name: 'Get started' }).click();
  await ui.page.getByRole('button', { name: 'Got it' }).click();
  await until(() => foundRows().count(), (n) => n === 2);
}

test('welcome step 3: a saved device opens from there; only an unsaved one goes on to be saved, once', async () => {
  await step3();
  await expect(ui.page.locator('.found-list .add-found')).toHaveCount(0);
  await expect(mainButton()).toHaveText('Use this router');

  // the label sits on its own line with "Scan again" at its end, the field under them as wide as the list
  const box = async (s: string) => (await ui.page.locator(s).first().boundingBox())!;
  const [label, rescan, input, row] = [await box('.type-head label'), await box('.type-head .rescan'), await box('#ob-ip'), await box('.found-list .found-row')];
  expect(label.y + label.height).toBeLessThanOrEqual(input.y);
  expect(rescan.y + rescan.height).toBeLessThanOrEqual(input.y);
  expect(Math.round(input.width)).toBe(Math.round(row.width));
  expect(Math.round(rescan.x + rescan.width)).toBe(Math.round(input.x + input.width));

  await foundRows().nth(1).click();
  await ui.page.getByRole('button', { name: 'Use this router' }).click();
  await ui.page.locator('[data-k="ob-name"]').fill('Second router');
  await ui.page.getByRole('switch', { name: 'Remember sign-in for this router' }).click();
  await ui.page.locator('[data-k="ob-user"]').fill('admin');
  await ui.page.locator('[data-k="ob-pass"]').fill(PASSWORD);
  await ui.page.getByRole('button', { name: 'Save and open' }).dblclick();
  await ui.page.getByRole('heading', { name: "You're all set" }).waitFor();
  await ui.waitView('router');
  // exactly one record for the address, carrying the sign-in, and it was used to open it
  expect(await routers()).toMatchObject([{ ip: '127.0.0.2', name: 'Second router', creds: true, user: 'admin' }]);
  const text = fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8');
  const stored = JSON.parse(text).routers.filter((r: any) => r.ip === '127.0.0.2');
  expect(stored).toHaveLength(1);
  expect(stored[0].secret).toEqual(expect.any(String));
  expect(text).not.toContain(PASSWORD);
  await until(async () => second.stats.logins, (n) => n === 1);

  await step3();
  await expect(mainButton()).toHaveText('Use this router');
  await foundRows().nth(1).click();
  await expect(mainButton()).toHaveText('Open Second router');
  await foundRows().nth(0).click();
  await expect(mainButton()).toHaveText('Use this router');
  // a typed address counts the same way, and typing keeps the field
  await ui.page.locator('#ob-ip').pressSequentially('127.0.0.2');
  await expect(mainButton()).toHaveText('Open Second router');
  await expect(ui.page.locator('#ob-ip')).toBeFocused();
  await expect(ui.page.locator('#ob-ip')).toHaveValue('127.0.0.2');

  await ui.page.evaluate(() => window.rp.settings.set({ onboardingDone: false }));
  await mainButton().click();
  await ui.waitView('router');
  expect((await ui.activeTab()).address).toContain('127.0.0.2');
  expect(await routers()).toHaveLength(1);
  expect(await ui.page.evaluate(() => window.rp.settings.get().then((s) => s.onboardingDone))).toBe(true);

  // "Skip" on a saved device has nothing to save either
  await step3();
  await foundRows().nth(1).click();
  await ui.page.getByRole('button', { name: 'Skip' }).click();
  await ui.page.getByRole('heading', { name: "Let's open your router" }).waitFor();
});

test('an address that is already saved is refused with "Edit it instead"', async () => {
  const add = async () => {
    await ui.page.evaluate(() => window.rp.overlay.open({ kind: 'routerDialog', routerId: null }));
    await ui.waitOverlay('routerDialog');
  };
  await add();
  await field('name').fill('Again');
  await field('ip').fill('127.0.0.2');
  await dialog().getByRole('button', { name: 'Add router' }).click();
  await expect(ui.overlay.locator('.dup-note')).toContainText('Already saved as Second router');
  await expect(field('ip')).toHaveClass(/err/);
  expect(await routers()).toHaveLength(1);

  await dialog().getByRole('button', { name: 'Edit it instead' }).click();
  await expect(ui.overlay.locator('.dlg-head h2')).toHaveText('Edit router');
  await expect(field('name')).toHaveValue('Second router');
  await expect(field('ip')).toHaveValue('127.0.0.2');
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);

  // editing a router onto another one's address is refused the same way
  await add();
  await field('name').fill('First router');
  await field('ip').fill('127.0.0.1');
  await dialog().getByRole('button', { name: 'Add router' }).click();
  await until(routers, (l) => l.length === 2);
  const id = (await routers()).find((r) => r.ip === '127.0.0.1')!.id;
  await ui.page.evaluate((i) => window.rp.overlay.open({ kind: 'routerDialog', routerId: i }), id);
  await ui.waitOverlay('routerDialog');
  await field('ip').fill('127.0.0.2');
  await dialog().getByRole('button', { name: 'Save changes' }).click();
  await expect(ui.overlay.locator('.dup-note')).toContainText('Already saved as Second router');
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);
  expect((await routers()).map((r) => r.ip).sort()).toEqual(['127.0.0.1', '127.0.0.2']);
});

// ---------------------------------------------------------------- the entry animation of dialogs and menus

test('a dialog or menu animates in once: re-renders keep it, with the focus and the caret', async () => {
  const pops = () => ui.overlay.evaluate(() => (window as any).__pops as number);
  const reset = () => ui.overlay.evaluate(() => { (window as any).__pops = 0; });
  await ui.overlay.emulateMedia({ reducedMotion: 'no-preference' });
  // low-resource mode (Legacy by default) turns every animation off: keep this one on, to count it
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].overlayContents.insertCSS('.rp-lowres .pop.pop { animation: rp-pop .14s ease-out !important; }'));
  await ui.overlay.evaluate(() => {
    document.addEventListener('animationstart', (e) => { if (e.animationName === 'rp-pop') (window as any).__pops++; }, true);
  });
  const open = async (request: object, kind: string) => {
    await reset();
    // the toolbar opens the menus, the screens open the router dialog (ROLE_API)
    await (kind === 'routerDialog' ? ui.page : ui.chrome).evaluate((r) => window.rp.overlay.open(r as never), request);
    await ui.waitOverlay(kind);
    await until(pops, (n) => n === 1);
  };
  const close = async () => {
    await ui.overlay.evaluate(() => window.rp.overlay.close());
    await ui.waitOverlay(null);
  };

  await open({ kind: 'routerDialog', routerId: null }, 'routerDialog');
  await ui.overlay.evaluate(() => { (window as any).__panel = document.querySelector('.dialog'); });
  await dialog().locator('.dlg-icon[data-k^="icon-"]').nth(2).click();
  await dialog().getByRole('switch').click();
  await field('name').pressSequentially('Kitchen');
  await dialog().getByRole('button', { name: 'More icons' }).click();
  await dialog().getByRole('button', { name: 'Fewer icons' }).click();
  // an empty address: an error, which the next key clears
  await dialog().getByRole('button', { name: 'Add router' }).click();
  await field('ip').pressSequentially('10.0');
  await expect(field('ip')).toBeFocused();
  // a push from the app while the caret is in the middle of a word
  await field('name').click();
  await field('name').evaluate((e) => (e as HTMLInputElement).setSelectionRange(3, 3));
  await ui.page.evaluate(() => window.rp.settings.set({ theme: 'violet' }));
  await until(() => ui.overlay.locator('html').getAttribute('data-theme'), (t) => t === 'violet');
  await ui.overlay.keyboard.type('-');
  await expect(field('name')).toHaveValue('Kit-chen');
  await settle();
  expect(await pops()).toBe(1);
  expect(await ui.overlay.evaluate(() => (window as any).__panel === document.querySelector('.dialog'))).toBe(true);
  await close();

  const anchor = { x: 1200, y: 60, width: 30, height: 30 };
  await open({ kind: 'mainMenu', anchor }, 'mainMenu');
  await ui.overlay.getByRole('button', { name: 'Zoom in' }).click();
  await ui.overlay.getByRole('button', { name: 'Zoom out' }).click();
  await ui.overlay.locator('.theme-opt').first().click();
  await settle();
  expect(await pops()).toBe(1);
  await close();

  // diagnostics renders again when its facts arrive
  await open({ kind: 'diagnostics', anchor }, 'diagnostics');
  await ui.overlay.locator('.diag .kv').first().waitFor();
  await ui.page.evaluate(() => window.rp.settings.set({ theme: 'midnight' }));
  await settle();
  expect(await pops()).toBe(1);
  await close();

  // and the sign-in question
  const id = await ui.app.evaluate(() => {
    const s = (globalThis as any).__rp.services;
    s.settings.apply({ security: { askBeforeSavedSignIn: true } });
    const r = s.routers.list().find((x: any) => x.ip === '127.0.0.1');
    s.routers.save({ id: r.id, name: r.name, ip: r.ip, icon: r.icon, rememberSignIn: true, user: 'admin', password: 'admin' });
    return r.id as string;
  });
  await reset();
  await ui.page.evaluate((i) => window.rp.nav.openRouter(i), id);
  await ui.waitOverlay('confirmSignIn', 20_000);
  await until(pops, (n) => n === 1);
  await ui.page.evaluate(() => window.rp.settings.set({ theme: 'sky' }));
  await settle();
  expect(await pops()).toBe(1);
  await ui.overlay.getByRole('button', { name: 'Not now' }).click();
  await ui.waitOverlay(null);
  expect(ui.problems).toEqual([]);
});
