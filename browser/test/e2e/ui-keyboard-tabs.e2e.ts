/**
 * Keyboard tab navigation and reordering from both a live router page and the app chrome:
 * Ctrl+1..8 (select tab N), Ctrl+9 (last tab), Ctrl+Tab / Ctrl+Shift+Tab (cycle),
 * Ctrl+Shift+PageUp / PageDown (reorder left/right), and unmodified keys left to the router page.
 */
import { test, expect } from '@playwright/test';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';
import { portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

let mock: MockRouter;
let ui: AppUi;

test.beforeAll(async () => {
  mock = await startMockRouter();
  ui = await launchAppUi({ ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': mock }), ROUTERPAGE_TEST_STAGE_MS: '0' }, { onboardingDone: true });
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
});

const url = (file = 'plain.html') => `http://127.0.0.1:${mock.httpPort}/${file}`;
const tabIds = async () => (await ui.tabs()).map((t) => t.id as string);
const activeId = async () => (await ui.activeTab()).id as string;
const settle = (ms = 250) => new Promise((r) => setTimeout(r, ms));

async function openRouter(file = 'plain.html'): Promise<void> {
  await ui.chrome.evaluate((u) => window.rp.nav.open(u), url(file));
  await until(ui.activeTab, (t: any) => t?.view === 'router' && t.address.endsWith(file) && t.progress === null);
}

test('Ctrl+1..8, Ctrl+9, Ctrl+Tab, Ctrl+Shift+Tab, and Ctrl+Shift+PageUp/PageDown work from chrome and router views', async () => {
  // Build 4 tabs: [router(plain), routers, router(target), settings]
  await openRouter('plain.html');
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await until(ui.tabs, (t) => t.length === 2);
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 3);
  await openRouter('target.html');
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'newTab'));
  await until(ui.tabs, (t) => t.length === 4);

  const [t1, t2, t3, t4] = (await tabIds()) as [string, string, string, string];
  expect(await activeId()).toBe(t4);

  // Ctrl+1..4 from chrome
  await ui.key('chrome', '1', ['control']);
  await until(activeId, (id) => id === t1);
  // Ctrl+3 from inside the router page
  await ui.key('router', '3', ['control']);
  await until(activeId, (id) => id === t3);
  // Ctrl+2 from inside the second router page
  await ui.key('router', '2', ['control']);
  await until(activeId, (id) => id === t2);
  // Ctrl+9 selects the last tab (t4) from chrome
  await ui.key('chrome', '9', ['control']);
  await until(activeId, (id) => id === t4);
  // Ctrl+1 back to router tab, then Ctrl+9 from inside the router page
  await ui.key('chrome', '1', ['control']);
  await until(activeId, (id) => id === t1);
  await ui.key('router', '9', ['control']);
  await until(activeId, (id) => id === t4);

  // Ctrl+5..8 do nothing when only 4 tabs exist
  await ui.key('chrome', '5', ['control']);
  await settle();
  expect(await activeId()).toBe(t4);
  await ui.key('chrome', '1', ['control']);
  await until(activeId, (id) => id === t1);
  await ui.key('router', '8', ['control']);
  await settle();
  expect(await activeId()).toBe(t1);

  // Ctrl+Tab / Ctrl+Shift+Tab cycle with wraparound, from both router and chrome
  await ui.key('router', 'Tab', ['control']);
  await until(activeId, (id) => id === t2);
  await ui.key('chrome', 'Tab', ['control']);
  await until(activeId, (id) => id === t3);
  await ui.key('router', 'Tab', ['control', 'shift']);
  await until(activeId, (id) => id === t2);
  await ui.key('chrome', 'Tab', ['control', 'shift']);
  await until(activeId, (id) => id === t1);
  // Wrap backward from first tab -> last tab
  await ui.key('router', 'Tab', ['control', 'shift']);
  await until(activeId, (id) => id === t4);
  // Wrap forward from last tab -> first tab
  await ui.key('chrome', 'Tab', ['control']);
  await until(activeId, (id) => id === t1);

  // Ctrl+Shift+PageUp / PageDown reorder the active tab without wrapping at edges
  // Currently at index 0 (t1, router view): PageUp at left edge is a no-op
  await ui.key('router', 'PageUp', ['control', 'shift']);
  await settle();
  expect(await tabIds()).toEqual([t1, t2, t3, t4]);
  expect(await activeId()).toBe(t1);

  // Move t1 right twice from inside the router view: [t1, t2, t3, t4] -> [t2, t1, t3, t4] -> [t2, t3, t1, t4]
  await ui.key('router', 'PageDown', ['control', 'shift']);
  await until(tabIds, (ids) => ids.join() === [t2, t1, t3, t4].join());
  expect(await activeId()).toBe(t1);
  await ui.key('router', 'PageDown', ['control', 'shift']);
  await until(tabIds, (ids) => ids.join() === [t2, t3, t1, t4].join());

  // Move t1 right once more from chrome -> last slot, then another PageDown stays at right edge
  await ui.key('chrome', 'PageDown', ['control', 'shift']);
  await until(tabIds, (ids) => ids.join() === [t2, t3, t4, t1].join());
  await ui.key('router', 'PageDown', ['control', 'shift']);
  await settle();
  expect(await tabIds()).toEqual([t2, t3, t4, t1]);

  // Move t1 left from inside router view and from chrome
  await ui.key('router', 'PageUp', ['control', 'shift']);
  await until(tabIds, (ids) => ids.join() === [t2, t3, t1, t4].join());
  await ui.key('chrome', 'PageUp', ['control', 'shift']);
  await until(tabIds, (ids) => ids.join() === [t2, t1, t3, t4].join());
  expect(await activeId()).toBe(t1);
});

test('with more than 9 tabs, Ctrl+8 selects tab 8 and Ctrl+9 selects the last tab', async () => {
  while ((await ui.tabs()).length < 10) {
    await ui.chrome.evaluate(() => window.rp.tabs.newTab());
    await settle(60);
  }
  await until(ui.tabs, (t) => t.length === 10);
  const ids = await tabIds();

  await ui.key('chrome', '1', ['control']);
  await until(activeId, (id) => id === ids[0]);
  await ui.key('chrome', '8', ['control']);
  await until(activeId, (id) => id === ids[7]);
  await ui.key('chrome', '9', ['control']);
  await until(activeId, (id) => id === ids[9]);

  // Clean back down to a single router tab for the next test
  for (const id of ids.slice(1)) await ui.chrome.evaluate((x) => window.rp.tabs.close(x), id);
  await until(ui.tabs, (t) => t.length === 1);
});

test('unmodified digits and PageUp/PageDown reach the router page instead of switching tabs', async () => {
  await openRouter('plain.html');
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 2);
  const [routerTab, otherTab] = (await tabIds()) as [string, string];
  await ui.key('chrome', '1', ['control']);
  await until(activeId, (id) => id === routerTab);

  await ui.router(`(() => {
    const input = document.createElement('input');
    input.id = 'probe';
    document.body.appendChild(input);
    window.__keys = [];
    window.addEventListener('keydown', (e) => window.__keys.push(e.key));
    input.focus();
  })()`);

  for (const k of ['1', '9', 'PageDown', 'PageUp']) await ui.key('router', k);
  await ui.key('router', 'PageDown', ['control']); // Ctrl without Shift must not reorder or switch
  await settle();

  expect(await activeId()).toBe(routerTab);
  expect(await tabIds()).toEqual([routerTab, otherTab]);
  const seen = await ui.router<string[]>('window.__keys');
  expect(seen).toEqual(expect.arrayContaining(['1', '9', 'PageDown', 'PageUp']));
  expect(ui.problems).toEqual([]);
});
