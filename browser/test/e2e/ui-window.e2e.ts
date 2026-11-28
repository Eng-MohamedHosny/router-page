/**
 * Window behaviour of the real UI on whichever channel is selected: zoom, print, the mouse side buttons,
 * the logo button, and the tab strip (hover, reorder, tear-off and merge with a live router view).
 * Mock router on loopback only. Drags are real pointer input in the chrome view; where a tab is dropped
 * is told to main through the test cursor (the real mouse is never touched).
 */
import { test, expect, type Page } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { until } from './harness.ts';
import { launchAppUi, type AppUi } from './app-harness.ts';
import { portsEnv } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });

let mock: MockRouter;
let ui: AppUi;

test.beforeAll(async () => {
  mock = await startMockRouter();
  ui = await launchAppUi({ ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': mock }), ROUTERPAGE_TEST_STAGE_MS: '250' }, { onboardingDone: true });
  await ui.overlay.evaluate(() => {
    const w = window as unknown as { __toasts: string[] };
    w.__toasts = [];
    window.rp.overlay.onRequest((r) => {
      if (r?.kind === 'toast') w.__toasts.push(r.toast.text);
    });
  });
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
});

const settle = (ms = 400) => new Promise((r) => setTimeout(r, ms));
const url = (file = 'plain.html') => `http://127.0.0.1:${mock.httpPort}/${file}`;
const toasts = () => ui.overlay.evaluate(() => (window as unknown as { __toasts: string[] }).__toasts.slice());
const clearToasts = () => ui.overlay.evaluate(() => void ((window as unknown as { __toasts: string[] }).__toasts.length = 0));
const log = () => fs.readFileSync(path.join(ui.userData, 'app.log'), 'utf8');
const zoomSetting = () => ui.page.evaluate(() => window.rp.settings.get().then((s) => s.zoomPercent));

/** What the router page of window `i` really renders at. */
const zoomOf = (i = 0) =>
  ui.app.evaluate(async (_e, n) => {
    const wc = (globalThis as any).__rp.manager.all()[n].activeRouterContents();
    return { factor: Math.round(wc.getZoomFactor() * 100), ratio: Math.round((await wc.executeJavaScript('devicePixelRatio')) * 100) };
  }, i);

async function openRouter(file = 'plain.html'): Promise<void> {
  await ui.chrome.evaluate((u) => window.rp.nav.open(u), url(file));
  await until(ui.activeTab, (t: any) => t?.view === 'router' && t.address.endsWith(file) && t.progress === null);
}

async function onlyTab(): Promise<void> {
  const tabs = await ui.tabs();
  for (const t of tabs.slice(1)) await ui.chrome.evaluate((id) => window.rp.tabs.close(id), t.id);
  await until(ui.tabs, (t) => t.length === 1);
}

async function menu(): Promise<void> {
  await ui.chrome.getByRole('button', { name: 'Menu', exact: true }).click();
  await ui.waitOverlay('mainMenu');
}

// ---------------------------------------------------------------- zoom and print

test('zoom: menu, keyboard and Ctrl+wheel change the router page; the menu shows the real value', async () => {
  await openRouter();
  const base = (await zoomOf()).ratio; // the screen's own scale
  const expectZoom = async (percent: number) => {
    await until(zoomOf, (z) => z.factor === percent);
    expect((await zoomOf()).ratio).toBe(Math.round((base * percent) / 100));
    expect(await zoomSetting()).toBe(percent);
  };

  await menu();
  await ui.overlay.getByRole('button', { name: 'Zoom in' }).click();
  await ui.overlay.getByRole('button', { name: 'Zoom in' }).click();
  await expectZoom(120);
  await ui.overlay.locator('.zoom-grp span').getByText('120%').waitFor();
  await ui.overlay.getByRole('button', { name: 'Zoom out' }).click();
  await expectZoom(110);
  await ui.overlay.evaluate(() => window.rp.overlay.close());
  await ui.waitOverlay(null);

  await ui.key('router', '=', ['control']);
  await expectZoom(120);
  await ui.key('chrome', '-', ['control']);
  await expectZoom(110);
  await ui.key('router', '0', ['control']);
  await expectZoom(100);

  await clearToasts();
  await ui.app.evaluate(() => {
    const wc = (globalThis as any).__rp.manager.all()[0].activeRouterContents();
    wc.sendInputEvent({ type: 'mouseWheel', x: 200, y: 200, deltaX: 0, deltaY: 120, wheelTicksY: 1, modifiers: ['control'], canScroll: true });
  });
  await expectZoom(110);
  await until(toasts, (t) => t.includes('Zoom 110%'));

  // it stays across a reload, and applies to a page opened afterwards
  await ui.chrome.evaluate(() => window.rp.nav.reload());
  await settle(800);
  await expectZoom(110);
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await openRouter('target.html');
  await expectZoom(110);
  await ui.key('router', '0', ['control']);
  await expectZoom(100);
  await onlyTab();
});

test('on a screen that is not a router page zoom shows the value and print says why it cannot', async () => {
  await ui.chrome.evaluate(() => window.rp.nav.home());
  await until(ui.activeTab, (t: any) => t.view === 'internal');
  await clearToasts();
  await ui.key('chrome', '=', ['control']);
  await until(toasts, (t) => t.includes('Zoom 110%'));
  await ui.key('chrome', '0', ['control']);
  await until(toasts, (t) => t.includes('Zoom 100%'));
  await ui.key('chrome', 'P', ['control']);
  await until(toasts, (t) => t.includes('Open a router page to print it'));
});

/** The preview tab's view: where it is, what it may reach, and what PDF.js rendered onto canvases. */
const preview = () =>
  ui.app.evaluate(async (_e) => {
    const g = globalThis as any;
    const w = g.__rp.manager.all()[0];
    const wc = w.pdfContents;
    if (!wc) return null;
    const sessions = g.__rp.services.sessions;
    const dom = (await wc
      .executeJavaScript(`(() => {
        const canvases = [...document.querySelectorAll('.pp-page canvas')];
        let painted = false;
        for (const c of canvases) {
          if (c.width > 0 && c.height > 0) {
            const data = c.getContext('2d')?.getImageData(0, 0, Math.min(c.width, 400), Math.min(c.height, 400)).data;
            if (data) {
              for (let i = 0; i < data.length; i += 4) {
                if (data[i + 3] > 0 && (data[i] < 250 || data[i + 1] < 250 || data[i + 2] < 250)) { painted = true; break; }
              }
            }
          }
        }
        return {
          globals: [typeof window.rp, typeof require, typeof process].join(),
          hasBridge: typeof window.rpPreview === 'object',
          canvases: canvases.length,
          firstSize: canvases[0] ? [canvases[0].width, canvases[0].height] : null,
          painted,
          pageCount: document.querySelector('[data-testid="page-count"]')?.textContent ?? '',
        };
      })()`)
      .catch(() => null)) as {
      globals: string;
      hasBridge: boolean;
      canvases: number;
      firstSize: [number, number] | null;
      painted: boolean;
      pageCount: string;
    } | null;
    return {
      url: wc.getURL() as string,
      file: w.pdfFile as string | undefined,
      ownSession: wc.session === sessions.preview,
      routerSession: wc.session === sessions.router,
      isRouter: !!w.activeRouterContents(),
      dom,
    };
  });

/** A key press delivered to the preview view. */
const keyInPreview = (keyCode: string) =>
  ui.app.evaluate((_e, k) => {
    const wc = (globalThis as any).__rp.manager.all()[0].pdfContents;
    wc.focus();
    wc.sendInputEvent({ type: 'keyDown', keyCode: k, modifiers: ['control'] });
    if (!wc.isDestroyed()) wc.sendInputEvent({ type: 'keyUp', keyCode: k, modifiers: ['control'] });
  }, keyCode);

async function openPreview(): Promise<string> {
  await until(ui.activeTab, (t: any) => t.view === 'pdf');
  const shown = await until(preview, (p) => !!p?.dom?.painted && p.dom.canvases > 0 && !!p.file, 25_000);
  expect(shown).toMatchObject({
    ownSession: true,
    routerSession: false,
    isRouter: false,
    dom: { globals: 'undefined,undefined,undefined', hasBridge: true, painted: true },
  });
  expect(shown!.url).toMatch(/\/ui\/print-preview\.html$/);
  expect(shown!.file).toMatch(/routerpage-print-\d+-.*\.pdf$/);
  // verify strict CSP meta tag is present on the preview document
  const csp = await ui.app.evaluate(() =>
    (globalThis as any).__rp.manager.all()[0].pdfContents.executeJavaScript(
      `document.querySelector('meta[http-equiv="Content-Security-Policy"]')?.getAttribute('content') ?? ''`,
    ),
  );
  expect(csp).toContain("default-src 'none'");
  expect(csp).toContain("connect-src 'none'");
  return shown!.file!;
}

test('print: menu and Ctrl+P open a preview tab with rendered PDF canvases; options, print and cleanup work on both channels', async () => {
  await onlyTab();
  await openRouter();
  const router = (await ui.activeTab()).id as string;

  await menu();
  await ui.overlay.getByRole('menuitem', { name: /Print/ }).click();
  const file = await openPreview();
  expect(await ui.activeTab()).toMatchObject({ view: 'pdf', title: 'Print preview', badge: { kind: 'local' }, routerId: null });
  await expect(ui.chrome.getByRole('textbox', { name: 'Router IP or address' })).toHaveValue('routerpage://print-preview');
  expect(await ui.views()).toEqual(['pdf', 'chrome']);
  const pdf = fs.readFileSync(file, 'latin1');
  expect(pdf.startsWith('%PDF-')).toBe(true);
  // a short page in a wide window is wider than it is tall: landscape paper
  const box = /\/MediaBox\s*\[\s*0\s+0\s+([\d.]+)\s+([\d.]+)\s*\]/.exec(pdf)!;
  expect(Number(box[1])).toBeGreaterThan(Number(box[2]));
  expect(path.basename(file)).toMatch(/^127\.0\.0\.1 \d{4}-\d\d-\d\d\.pdf$/);

  // changing orientation to Portrait re-renders the PDF and updates the canvas
  await ui.app.evaluate(() =>
    (globalThis as any).__rp.manager.all()[0].pdfContents.executeJavaScript(`document.querySelector('[data-opt="orientation-portrait"]').click()`),
  );
  await until(async () => {
    const raw = fs.readFileSync(file, 'latin1');
    const m = /\/MediaBox\s*\[\s*0\s+0\s+([\d.]+)\s+([\d.]+)\s*\]/.exec(raw);
    return !!m && Number(m[2]) > Number(m[1]);
  }, (ok) => ok, 20_000);
  await until(preview, (p) => !!p?.dom?.painted && !!p.dom.firstSize && p.dom.firstSize[1] > p.dom.firstSize[0], 20_000);

  // clicking Print sends the chosen options to the source router WebContents
  await ui.app.evaluate(() => {
    const g = globalThis as any;
    const w = g.__rp.manager.all()[0];
    const srcTab = w.tabs.find((t: any) => !t.pdf && t.view);
    g.__previewPrints = [];
    srcTab.view.webContents.print = (options: unknown, done: (ok: boolean, why: string) => void) => {
      g.__previewPrints.push(options);
      done(true, '');
    };
  });
  await ui.app.evaluate(() =>
    (globalThis as any).__rp.manager.all()[0].pdfContents.executeJavaScript(`document.querySelector('[data-testid="print-btn"]').click()`),
  );
  await until(() => ui.app.evaluate(() => (globalThis as any).__previewPrints.length as number), (n) => n === 1);
  const sentOpts = await ui.app.evaluate(() => (globalThis as any).__previewPrints[0]);
  expect(sentOpts).toMatchObject({
    silent: false,
    landscape: false,
    printBackground: true,
    scaleFactor: 100,
    margins: { marginType: 'default' },
  });

  // nothing in the preview can take it anywhere else
  await ui.app.evaluate((_e, u) => (globalThis as any).__rp.manager.all()[0].pdfContents.executeJavaScript(`location.href = ${JSON.stringify(u)}`), url('target.html'));
  await settle(800);
  expect((await preview())!.url).toContain('print-preview.html');

  // from the toolbar or the menu, "print" points at the viewer's own button
  await clearToasts();
  await ui.key('chrome', 'P', ['control']);
  await until(toasts, (t) => t.includes('Use the print button at the top of the preview'));
  expect((await ui.tabs()).filter((t) => t.view === 'pdf')).toHaveLength(1);

  // the app's shortcuts work from inside the preview
  await keyInPreview('W');
  await until(ui.tabs, (t) => t.length === 1);
  expect((await ui.activeTab()).id).toBe(router);
  await until(async () => fs.existsSync(path.dirname(file)), (there) => !there);

  // Ctrl+P on the router page does the same; a preview tab that opens a router drops its file
  await ui.key('router', 'P', ['control']);
  const second = await openPreview();
  await openRouter('target.html');
  await until(async () => fs.existsSync(path.dirname(second)), (there) => !there);
  expect((await ui.activeTab()).view).toBe('router');
  await onlyTab();
});

test('print: fallback to the system dialog when the PDF cannot be made; its failure is shown and logged', async () => {
  await onlyTab();
  await openRouter();
  // the real dialog is a system window that would block the test: record the call instead
  const routerId = await ui.app.evaluate(() => {
    const g = globalThis as any;
    const wc = g.__rp.manager.all()[0].activeRouterContents();
    g.__prints = [];
    wc.printToPDF = () => Promise.reject(new Error('no printer service'));
    wc.print = (options: unknown, done: (ok: boolean, why: string) => void) => g.__prints.push({ id: wc.id, options, done });
    return wc.id as number;
  });
  const prints = () => ui.app.evaluate(() => (globalThis as any).__prints.map((p: any) => ({ id: p.id, done: typeof p.done })));
  const answer = (ok: boolean, why: string) =>
    ui.app.evaluate((_e, a) => (globalThis as any).__prints.at(-1).done(a.ok, a.why), { ok, why });

  await clearToasts();
  await menu();
  await ui.overlay.getByRole('menuitem', { name: /Print/ }).click();
  await until(prints, (p) => p.length === 1);
  await ui.key('router', 'P', ['control']);
  await until(prints, (p) => p.length === 2);
  expect(await prints()).toEqual([
    { id: routerId, done: 'function' },
    { id: routerId, done: 'function' },
  ]);
  await until(toasts, (t) => t.some((x) => /print window/i.test(x)));
  expect((await ui.tabs()).filter((t) => t.view === 'pdf')).toHaveLength(0);
  expect(log()).toContain('print preview failed: no printer service');

  await clearToasts();
  await answer(false, 'Print job canceled');
  await until(async () => log(), (l) => l.includes('print: cancelled'));
  expect(await toasts()).not.toContain('Printing failed — check the printer');
  await answer(false, 'Invalid printer settings');
  await until(toasts, (t) => t.includes('Printing failed — check the printer'));
  await until(async () => log(), (l) => l.includes('print failed: Invalid printer settings'));
});

// ---------------------------------------------------------------- mouse side buttons, logo

test('mouse side buttons go back and forward, one step each, over the router page, toolbar and app screens', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.nav.home());
  await openRouter();
  const load = async (file: string) => {
    await ui.app.evaluate((_e, u) => (globalThis as any).__rp.manager.all()[0].activeRouterContents().loadURL(u), url(file));
    await until(ui.activeTab, (t: any) => t.address.endsWith(file) && t.progress === null);
  };
  await load('target.html');
  await load('plain.html?2');
  const win = await ui.app.evaluate(({ screen }) => {
    const w = (globalThis as any).__rp.manager.all()[0].window;
    return { hwnd: w.getNativeWindowHandle().readUInt32LE(0) as number, bounds: w.getContentBounds(), scale: screen.getPrimaryDisplay().scaleFactor };
  });
  /** a side-button click at a window coordinate: the real window messages, a pretend cursor */
  const click = async (button: 'back' | 'forward', x: number, y: number) => {
    await setCursor({ x: win.bounds.x + x, y: win.bounds.y + y });
    execFileSync('powershell', [
      '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', path.resolve('test', 'helpers', 'post-xbutton.ps1'),
      '-Hwnd', String(win.hwnd), '-Button', button, '-X', String(Math.round(x * win.scale)), '-Y', String(Math.round(y * win.scale)),
    ]);
  };
  /** the tab must end up there and STAY there: a click never moves two steps */
  const lands = async (view: 'router' | 'internal', file = '') => {
    const there = (t: any) => t.view === view && (view !== 'router' || t.address.endsWith(file));
    await until(ui.activeTab, there);
    await settle(700);
    expect(there(await ui.activeTab()), `${view} ${file}`).toBe(true);
  };

  await click('back', 300, 400); // over the router page, which has its own history
  await lands('router', 'target.html');
  await click('forward', 300, 400);
  await lands('router', 'plain.html?2');
  await click('back', 300, 70); // over the toolbar
  await lands('router', 'target.html');
  await click('back', 300, 400);
  await lands('router', 'plain.html');
  await click('back', 300, 400); // the page has nothing older: back to the screen it was opened from
  await lands('internal');
  await click('forward', 300, 400); // over the app's own screen
  await lands('router', 'plain.html');
  // the draggable tab strip and keyboard browser keys report an app command instead
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].window.emit('app-command', {}, 'browser-forward'));
  await lands('router', 'target.html');
});

test('the logo is a button that goes to the start page in the same tab', async () => {
  const home = ui.chrome.getByRole('button', { name: 'Home (start page)' });
  expect(await home.getAttribute('title')).toBe('Home (start page)');
  expect(await home.evaluate((e) => getComputedStyle(e).borderTopWidth)).toBe('1px');
  const before = await ui.tabs();
  await home.click();
  await until(ui.activeTab, (t: any) => t.page === 'start');
  expect(await ui.tabs()).toHaveLength(before.length);
});

// ---------------------------------------------------------------- the tab strip

const titles = async () => (await ui.tabs()).map((t) => t.id as string);
const tabEl = (page: Page, id: string) => page.locator(`.tab[data-tab="${id}"]`);
async function centre(page: Page, id: string): Promise<{ x: number; y: number }> {
  // a push can replace the strip between finding the tab and measuring it: ask again
  const b = (await until(() => tabEl(page, id).boundingBox(), Boolean))!;
  return { x: b.x + Math.min(60, b.width / 2), y: b.y + b.height / 2 };
}
async function drag(page: Page, id: string, to: { x: number; y: number }, during?: () => Promise<void>): Promise<void> {
  const from = await centre(page, id);
  await page.mouse.move(from.x, from.y);
  await page.mouse.down();
  await page.mouse.move(from.x + 12, from.y, { steps: 3 });
  await page.mouse.move(to.x, to.y, { steps: 8 });
  await during?.();
  await page.mouse.up();
}

test('tab strip: hover tints an inactive tab, a click activates, dragging reorders, Escape cancels', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.nav.showPage('start'));
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await ui.chrome.evaluate(() => window.rp.nav.showPage('settings', 'newTab'));
  await until(ui.tabs, (t) => t.length === 3);
  const [a, b, c] = (await titles()) as [string, string, string];
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 3);

  const background = (id: string) => tabEl(ui.chrome, id).evaluate((e) => getComputedStyle(e).backgroundColor);
  await ui.chrome.mouse.move(600, 80);
  expect(await background(a)).toBe('rgba(0, 0, 0, 0)');
  const over = await centre(ui.chrome, a);
  await ui.chrome.mouse.move(over.x, over.y);
  await until(() => background(a), (v) => v !== 'rgba(0, 0, 0, 0)');

  await ui.chrome.mouse.down();
  await ui.chrome.mouse.up();
  await until(ui.activeTab, (t: any) => t.id === a);

  // first tab to the end; the "+" button stays after the last tab
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 3);
  const far = await centre(ui.chrome, c);
  await drag(ui.chrome, a, { x: far.x + 150, y: far.y }, async () => {
    // placeholder: the neighbours have moved aside while the pointer is still down
    expect(await tabEl(ui.chrome, b).evaluate((e) => (e as HTMLElement).style.transform)).toContain('translate(-230px');
  });
  await until(titles, (t) => t.join() === [b, c, a].join());
  await until(() => ui.chrome.locator('.tab').evaluateAll((els) => els.map((e) => e.getAttribute('data-tab'))), (t) => t.join() === [b, c, a].join());
  expect((await ui.activeTab()).id).toBe(a);
  const last = (await tabEl(ui.chrome, a).boundingBox())!;
  const plus = (await ui.chrome.locator('.tab-new').boundingBox())!;
  expect(Math.round(plus.x - (last.x + last.width))).toBe(4);

  // back to the front (after the dropped tab has glided into its slot)
  await until(() => ui.chrome.locator('.tab').evaluateAll((els) => els.every((e) => !(e as HTMLElement).style.transform || (e as HTMLElement).style.transform === 'none')), (ok) => ok);
  await settle();
  const first = await centre(ui.chrome, b);
  await drag(ui.chrome, a, { x: first.x - 80, y: first.y });
  await until(titles, (t) => t.join() === [a, b, c].join());

  await drag(ui.chrome, a, { x: far.x + 150, y: far.y }, () => ui.chrome.keyboard.press('Escape'));
  await settle();
  expect(await titles()).toEqual([a, b, c]);
  expect(await ui.app.evaluate(() => (globalThis as any).__rp.manager.all().length)).toBe(1);
});

test('many tabs shrink: "+" and the window buttons stay inside the window', async () => {
  for (let i = 0; i < 22; i++) await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 25);
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 25);
  const width = await ui.chrome.evaluate(() => innerWidth);
  const closeButton = (await ui.chrome.getByRole('button', { name: 'Close window' }).boundingBox())!;
  const plus = (await ui.chrome.locator('.tab-new').boundingBox())!;
  expect(Math.round(closeButton.x + closeButton.width)).toBe(width);
  expect(plus.x + plus.width).toBeLessThanOrEqual(closeButton.x - 2 * 46);
  await onlyTab();
});

// ---------------------------------------------------------------- tear-off and merge

interface Win {
  id: number;
  tabs: { id: string; view: string; active: boolean; address: string }[];
  bounds: { x: number; y: number; width: number; height: number };
  views: string[];
}
const windows = () =>
  ui.app.evaluate(() =>
    (globalThis as any).__rp.manager
      .all()
      .filter((w: any) => !w.window.isDestroyed()) // one that is closing right now is gone
      .map((w: any) => ({ id: w.id, tabs: w.tabInfos(), bounds: w.window.getContentBounds(), views: w.attachedViews() })),
  ) as Promise<Win[]>;
const setCursor = (p: { x: number; y: number }) => ui.app.evaluate((_e, c) => (globalThis as any).__rp.setCursor(c), p);

/** The Playwright page of one view of the window with this id. */
async function viewPage(windowId: number, name: 'chrome' | 'overlay'): Promise<Page> {
  await ui.app.evaluate(async () => {
    for (const w of (globalThis as any).__rp.manager.all()) {
      await w.ready;
      for (const wc of [w.chromeContents, w.overlayContents]) await wc.executeJavaScript(`window.__win = ${w.id}`);
    }
  });
  for (const p of ui.app.windows().filter((x) => x.url().endsWith(`/ui/${name}.html`))) {
    if ((await p.evaluate(() => (window as unknown as { __win?: number }).__win).catch(() => undefined)) === windowId) return p;
  }
  throw new Error(`no ${name} view for window ${windowId}`);
}

/** The router view of a tab's window: identity, and proof the same document is still there. */
const routerState = (windowId: number) =>
  ui.app.evaluate(async (_e, id) => {
    const w = (globalThis as any).__rp.manager.all().find((x: any) => x.id === id);
    const wc = w.activeRouterContents();
    return {
      contents: wc.id as number,
      process: wc.getOSProcessId() as number,
      marker: (await wc.executeJavaScript('window.__marker || null')) as string | null,
      shim: (await wc.executeJavaScript('window.__rpShimProbe === true && document.documentElement.getAttribute("data-rp-shim") === "1"')) as boolean,
      zoom: Math.round(wc.getZoomFactor() * 100),
    };
  }, windowId);

async function findIn(windowId: number): Promise<number> {
  await ui.app.evaluate((_e, id) => (globalThis as any).__rp.manager.all().find((x: any) => x.id === id).run('find'), windowId);
  const overlay = await viewPage(windowId, 'overlay');
  await until(() => overlay.evaluate(() => !!document.querySelector('.findbar')), Boolean);
  const result = await overlay.evaluate(
    () =>
      new Promise<number>((resolve) => {
        window.rp.find.onResult((r) => r.matches && resolve(r.matches));
        window.rp.find.query('Mock');
      }),
  );
  await overlay.evaluate(() => window.rp.find.close());
  return result;
}

/** The mock page has no text of its own to find: add some, and mark the document. */
const mark = (windowId: number) =>
  ui.app.evaluate(async (_e, id) => {
    const w = (globalThis as any).__rp.manager.all().find((x: any) => x.id === id);
    await w.activeRouterContents().executeJavaScript(`window.__marker = 'same-document'; document.body.insertAdjacentText('beforeend', ' Mock router page'); 0`);
  }, windowId);

test('tear-off: the tab gets its own window with the SAME live router view; zoom, find and shims keep working; it merges back', async () => {
  await onlyTab();
  await openRouter();
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await until(ui.tabs, (t) => t.length === 2);
  const [routerTab, otherTab] = (await titles()) as [string, string];
  await ui.chrome.evaluate((id) => window.rp.tabs.activate(id), routerTab);
  await ui.waitView('router');
  await ui.key('router', '=', ['control']);
  const [first] = (await windows()) as [Win];
  await mark(first.id);
  const before = await routerState(first.id);
  expect(before).toMatchObject({ marker: 'same-document', shim: true, zoom: 110 });
  const logins = mock.stats.logins;

  // drop it below the strip, away from any strip
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 2);
  const drop = { x: first.bounds.x + 400, y: first.bounds.y + 300 };
  await setCursor(drop);
  const start = await centre(ui.chrome, routerTab);
  await ui.chrome.evaluate((id) => window.rp.tabs.activate(id), otherTab);
  await until(ui.activeTab, (t: any) => t.id === otherTab);
  await drag(ui.chrome, routerTab, { x: start.x + 60, y: 260 }, async () => {
    expect(await tabEl(ui.chrome, routerTab).getAttribute('class')).toContain('detaching');
    // dragging activates the tab: the toolbar below the frozen strip follows
    await until(() => ui.chrome.locator('input[data-k="addr"]').inputValue(), (v) => v.includes('plain.html'));
    await ui.chrome.locator('.banner').waitFor();
  });
  const two = await until(windows, (w) => w.length === 2 && w[1]!.tabs.length === 1 && w[1]!.views.includes('router'));
  const [source, torn] = two as [Win, Win];
  expect(source.tabs.map((t) => t.id)).toEqual([otherTab]);
  expect(source.views).not.toContain('router');
  expect(torn.tabs[0]).toMatchObject({ id: routerTab, view: 'router', active: true });
  expect(torn.views).toEqual(['router', 'chrome']);
  expect(torn.bounds.x).toBeLessThanOrEqual(drop.x);
  expect(torn.bounds.y).toBeLessThanOrEqual(drop.y);

  // the same webContents and document, not a reload and not a new sign-in
  await until(() => routerState(torn.id), (s) => s.zoom === 110);
  expect(await routerState(torn.id)).toEqual(before);
  expect(mock.stats.logins).toBe(logins);
  expect(await findIn(torn.id)).toBeGreaterThan(0);
  const tornChrome = await viewPage(torn.id, 'chrome');
  await until(() => tornChrome.locator('.tab').count(), (n) => n === 1);

  // zoom from the new window; the shims are injected again on its next document
  await ui.app.evaluate((_e, id) => (globalThis as any).__rp.manager.all().find((x: any) => x.id === id).run('zoomIn'), torn.id);
  await until(() => routerState(torn.id), (s) => s.zoom === 120);
  await tornChrome.evaluate(() => window.rp.nav.reload());
  await until(() => routerState(torn.id).catch(() => null), (s) => !!s && s.marker === null && s.shim);
  await mark(torn.id);

  // merge: drag the only tab of the torn-off window onto the first window's strip
  await ui.app.evaluate((_e, id) => (globalThis as any).__rp.manager.all().find((x: any) => x.id === id).window.setPosition(40, 330), torn.id);
  await ui.app.evaluate((_e, id) => (globalThis as any).__rp.manager.all().find((x: any) => x.id === id).window.setPosition(40, 20), source.id);
  const target = (await windows()).find((w) => w.id === source.id)!;
  await setCursor({ x: target.bounds.x + 600, y: target.bounds.y + 20 });
  const grab = await centre(tornChrome, routerTab);
  await drag(tornChrome, routerTab, { x: grab.x + 40, y: 240 }).catch(() => {}); // the window closes under the pointer
  const one = await until(windows, (w) => w.length === 1 && w[0]!.tabs.length === 2);
  expect(one[0]!.id).toBe(source.id);
  expect(one[0]!.tabs.map((t) => t.id)).toEqual([otherTab, routerTab]);
  await until(async () => (await windows())[0]!.views.join(), (v) => v === 'router,chrome');
  const after = await routerState(source.id);
  expect(after).toEqual({ ...before, marker: 'same-document', zoom: 120 });
  expect(await findIn(source.id)).toBeGreaterThan(0);
  await ui.key('router', '0', ['control']);
  await until(() => routerState(source.id), (s) => s.zoom === 100);
  expect(ui.problems).toEqual([]);
});

test('the only tab dragged out moves its window; closing the last tab of a torn-off window closes it', async () => {
  await onlyTab();
  const [only] = (await windows()) as [Win];
  const tab = only.tabs[0]!.id;
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 1);
  await setCursor({ x: 500, y: 420 });
  const at = await centre(ui.chrome, tab);
  await drag(ui.chrome, tab, { x: at.x + 40, y: 220 });
  const moved = await until(windows, (w) => w[0]!.bounds.x !== only.bounds.x || w[0]!.bounds.y !== only.bounds.y);
  expect(moved).toHaveLength(1);
  expect(moved[0]!.id).toBe(only.id);
  expect(moved[0]!.tabs.map((t) => t.id)).toEqual([tab]);

  // a role may only move its own window's tabs
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 2);
  await setCursor({ x: 700, y: 500 });
  await ui.chrome.evaluate((id) => window.rp.tabs.detach(id), tab);
  const two = await until(windows, (w) => w.length === 2 && w[1]!.tabs.length === 1);
  const torn = two[1]!;
  await ui.chrome.evaluate((id) => window.rp.tabs.detach(id), tab); // not this window's tab any more
  await ui.chrome.evaluate((id) => window.rp.tabs.move(id, 0), tab);
  await settle();
  expect(await windows()).toHaveLength(2);
  const tornChrome = await viewPage(torn.id, 'chrome');
  await tornChrome.evaluate((id) => window.rp.tabs.close(id), tab).catch(() => {});
  await until(windows, (w) => w.length === 1);
});

test('at the window limit a tear-off is refused with a message and the tab stays', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 2);
  await ui.app.evaluate(() => {
    const manager = (globalThis as any).__rp.manager;
    while (manager.all().length < 8) manager.createWindow();
  });
  await until(windows, (w) => w.length === 8);
  await clearToasts();
  await setCursor({ x: 700, y: 500 });
  const tabs = await titles();
  await ui.chrome.evaluate((id) => window.rp.tabs.detach(id), tabs[1]!);
  await until(toasts, (t) => t.includes('Too many windows are open'));
  expect(await titles()).toEqual(tabs);
  expect(await windows()).toHaveLength(8);
  await ui.app.evaluate(() => {
    for (const w of (globalThis as any).__rp.manager.all().slice(1)) w.window.close();
  });
  await until(windows, (w) => w.length === 1);
});

test('a tab torn off while it is still opening finishes in its new window', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.nav.home());
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 2);
  await setCursor({ x: 700, y: 500 });
  const logins = mock.stats.logins;
  const id = (await ui.activeTab()).id as string;
  await ui.app.evaluate((_e, u) => {
    const w = (globalThis as any).__rp.manager.all()[0];
    w.navigate({ input: u });
  }, url('target.html'));
  await ui.chrome.evaluate((tab) => window.rp.tabs.detach(tab), id);
  const two = await until(windows, (w) => w.length === 2 && w[1]!.tabs[0]?.view === 'router' && w[1]!.views.join() === 'router,chrome', 30_000);
  expect(two[1]!.tabs[0]).toMatchObject({ id, active: true });
  expect(two[1]!.tabs[0]!.address).toContain('target.html');
  expect(two[0]!.tabs.map((t) => t.id)).not.toContain(id);
  expect(mock.stats.logins).toBe(logins);
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[1].window.close());
  await until(windows, (w) => w.length === 1);
});

test('dragging with real window messages: the strip keeps the pointer over the router view', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.nav.home());
  await openRouter();
  await ui.chrome.evaluate(() => window.rp.nav.showPage('routers', 'newTab'));
  await until(ui.tabs, (t) => t.length === 2);
  const [routerTab, otherTab] = (await titles()) as [string, string];
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 2);
  const win = await ui.app.evaluate(({ screen }) => {
    const w = (globalThis as any).__rp.manager.all()[0].window;
    w.focus();
    return { hwnd: w.getNativeWindowHandle().readUInt32LE(0) as number, bounds: w.getContentBounds(), scale: screen.getPrimaryDisplay().scaleFactor };
  });
  const post = (from: { x: number; y: number }, to: { x: number; y: number }) =>
    execFileSync('powershell', [
      '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', path.resolve('test', 'helpers', 'post-drag.ps1'), '-Hwnd', String(win.hwnd),
      '-X', String(Math.round(from.x * win.scale)), '-Y', String(Math.round(from.y * win.scale)),
      '-ToX', String(Math.round(to.x * win.scale)), '-ToY', String(Math.round(to.y * win.scale)),
    ]);

  // reorder: the router tab (which takes the keyboard to its page once activated) to the second place
  await post(await centre(ui.chrome, routerTab), { x: 400, y: 20 });
  await until(titles, (t) => t.join() === [otherTab, routerTab].join());

  // and out, over the page area: a new window with the router view
  await until(() => ui.chrome.locator('.tab').count(), (n) => n === 2);
  await setCursor({ x: win.bounds.x + 600, y: win.bounds.y + 330 });
  await post(await centre(ui.chrome, routerTab), { x: 600, y: 330 });
  const two = await until(windows, (w) => w.length === 2 && w[1]!.views.includes('router'));
  expect(two[1]!.tabs.map((t) => t.id)).toEqual([routerTab]);
  expect(two[0]!.tabs.map((t) => t.id)).toEqual([otherTab]);
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[1].window.close());
  await until(windows, (w) => w.length === 1);
});

test('a sign-in question follows its tab to the new window; while it is on screen the tab stays put', async () => {
  await onlyTab();
  await ui.chrome.evaluate(() => window.rp.nav.home());
  const id = await ui.app.evaluate(() => {
    const s = (globalThis as any).__rp.services;
    s.settings.apply({ security: { askBeforeSavedSignIn: true } });
    return s.routers.save({ name: 'Asked router', ip: '127.0.0.1', icon: 'white2c', rememberSignIn: true, user: 'admin', password: 'admin' }).router.id as string;
  });
  const [only] = (await windows()) as [Win];
  const background = only.tabs[0]!.id;
  // opened in a second tab, and left in the background before the question comes
  await ui.chrome.evaluate(() => window.rp.tabs.newTab());
  await until(ui.tabs, (t) => t.length === 2);
  const asked = (await ui.activeTab()).id as string;
  await ui.page.evaluate((router) => window.rp.nav.openRouter(router), id);
  await ui.chrome.evaluate((tab) => window.rp.tabs.activate(tab), background);
  await settle(2500);
  expect(await ui.overlayKind()).toBeNull();
  const logins = mock.stats.logins;

  await setCursor({ x: only.bounds.x + 600, y: only.bounds.y + 500 });
  await ui.chrome.evaluate((tab) => window.rp.tabs.detach(tab), asked);
  const two = await until(windows, (w) => w.length === 2 && w[1]!.views.includes('overlay'), 20_000);
  const torn = two[1]!;
  expect(two[0]!.views).not.toContain('overlay');
  const overlay = await viewPage(torn.id, 'overlay');
  await until(() => overlay.evaluate(() => document.querySelector('#root')!.textContent), (t) => !!t?.includes('Asked router'));

  // the question holds the tab in its window
  const tornChrome = await viewPage(torn.id, 'chrome');
  await tornChrome.evaluate((tab) => window.rp.tabs.detach(tab), asked);
  await settle();
  expect((await windows())[1]!.tabs.map((t) => t.id)).toEqual([asked]);

  await overlay.getByRole('button', { name: 'Sign in', exact: true }).click();
  await until(windows, (w) => w[1]?.tabs[0]?.view === 'router', 30_000);
  await until(async () => mock.stats.logins, (n) => n === logins + 1);
  await tornChrome.locator('.banner').getByText(/signed in as admin/).waitFor();
  await ui.app.evaluate((_e, router) => {
    const g = globalThis as any;
    g.__rp.manager.all()[1].window.close();
    g.__rp.services.routers.remove(router);
    g.__rp.services.settings.apply({ security: { askBeforeSavedSignIn: false } });
  }, id);
  await until(windows, (w) => w.length === 1);
});
