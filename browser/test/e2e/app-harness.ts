/**
 * Drives the app with its REAL pages (ROUTERPAGE_UI unset = auto, dist/<channel>/ui). The three views are
 * Playwright pages, so clicks and typing are real input events inside each view; window geometry (which
 * view is on top at a point, where a menu lands) is read from the main process.
 */
import type { ElectronApplication, Page } from '@playwright/test';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { launchElectron, until } from './harness.ts';

/** Fixed PC network: the screens show it, and the real Wi-Fi name must not end up in screenshots. */
export const NETWORK = { wifiName: 'Home-5G', pcIp: '192.168.1.24', subnet: '192.168.1.0/24', gateway: '192.168.1.1' };

export interface Box {
  x: number;
  y: number;
  width: number;
  height: number;
}

export interface AppUi {
  app: ElectronApplication;
  userData: string;
  chrome: Page;
  page: Page;
  overlay: Page;
  /** console errors, uncaught exceptions and CSP violations of the three views */
  problems: string[];
  tabs(): Promise<any[]>;
  activeTab(): Promise<any>;
  waitView(view: 'internal' | 'loading' | 'router' | 'error' | 'pdf', ms?: number): Promise<any>;
  views(): Promise<string[]>;
  bounds(): Promise<Record<string, Box>>;
  /** the top-most attached view at a window coordinate */
  viewAt(x: number, y: number): Promise<string | undefined>;
  /** what the overlay view shows right now (null = detached) */
  overlayKind(): Promise<string | null>;
  waitOverlay(kind: string | null, ms?: number): Promise<void>;
  /** run JS in the router view of the active tab */
  router<T = unknown>(code: string): Promise<T>;
  /** a key press delivered to a view the way the keyboard would (main's before-input-event sees it) */
  key(from: 'chrome' | 'page' | 'overlay' | 'router', keyCode: string, modifiers?: ('control' | 'shift' | 'alt')[]): Promise<void>;
  focused(): Promise<'chrome' | 'page' | 'overlay' | 'router' | 'none'>;
  /** the whole window (every attached view, composited bottom to top) as a PNG */
  capture(file: string): Promise<void>;
  close(): Promise<void>;
}

export async function launchAppUi(env: Record<string, string> = {}, settings?: object): Promise<AppUi> {
  const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'routerpage-app-'));
  if (settings) fs.writeFileSync(path.join(userData, 'settings.json'), JSON.stringify({ version: 1, ...settings }));
  const app = await launchElectron({ ROUTERPAGE_UI: '', ROUTERPAGE_UI_DIR: '', ROUTERPAGE_TEST_MODE: '1', ...env }, userData);
  await app.evaluate((_e, network) => (globalThis as any).__rp.setNetwork(network), NETWORK);

  const find = (name: string) => app.windows().find((p) => p.url().endsWith(`/ui/${name}.html`));
  await until(async () => ['chrome', 'page', 'overlay'].filter((n) => !!find(n)).length, (n) => n === 3, 20_000);
  const chrome = find('chrome')!;
  const page = find('page')!;
  const overlay = find('overlay')!;

  // reload every view with listeners in place: errors during start-up are seen too, and it exercises the
  // "a view that mounts late gets the current state" rule
  const problems: string[] = [];
  for (const [name, p] of [['chrome', chrome], ['page', page], ['overlay', overlay]] as const) {
    p.on('console', (m) => {
      if (m.type() === 'error') problems.push(`${name} console: ${m.text()}`);
    });
    p.on('pageerror', (e) => problems.push(`${name} error: ${e.message}`));
    await p.addInitScript(() => {
      document.addEventListener('securitypolicyviolation', (e) => console.error(`CSP ${e.violatedDirective} ${e.blockedURI}`));
    });
    await p.reload();
  }
  await chrome.getByRole('tablist').waitFor();
  await until(() => page.evaluate(() => document.querySelector('#root')!.childElementCount), (n) => n > 0);

  const tabs = () => app.evaluate(() => (globalThis as any).__rp.manager.all()[0].tabInfos() as any[]);
  const activeTab = async () => (await tabs()).find((t) => t.active);
  const views = () => app.evaluate(() => (globalThis as any).__rp.manager.all()[0].attachedViews() as string[]);
  const bounds = () => app.evaluate(() => (globalThis as any).__rp.manager.all()[0].boundsOf() as Record<string, Box>);
  const overlayKind = () => app.evaluate(() => (globalThis as any).__rp.manager.all()[0].overlay.kind as string | null);

  const ui: AppUi = {
    app,
    userData,
    chrome,
    page,
    overlay,
    problems,
    tabs,
    activeTab,
    views,
    bounds,
    overlayKind,
    waitView: (view, ms = 30_000) => until(activeTab, (t: any) => t?.view === view, ms),
    async viewAt(x, y) {
      const [order, b] = [await views(), await bounds()];
      return [...order].reverse().find((v) => {
        const r = b[v];
        return !!r && x >= r.x && x < r.x + r.width && y >= r.y && y < r.y + r.height;
      });
    },
    async waitOverlay(kind, ms = 10_000) {
      await until(overlayKind, (k) => k === kind, ms);
      if (kind) await until(() => overlay.evaluate(() => document.querySelector('#root')!.childElementCount), (n) => n > 0, ms);
    },
    router: <T,>(code: string) =>
      app.evaluate((_e, c) => (globalThis as any).__rp.manager.all()[0].activeRouterContents().executeJavaScript(c), code) as Promise<T>,
    key: (from, keyCode, modifiers = []) =>
      app.evaluate(
        (_e, a) => {
          const w = (globalThis as any).__rp.manager.all()[0];
          const wc = a.from === 'router' ? w.activeRouterContents() : w[`${a.from}Contents`];
          wc.focus();
          wc.sendInputEvent({ type: 'keyDown', keyCode: a.keyCode, modifiers: a.modifiers });
          wc.sendInputEvent({ type: 'keyUp', keyCode: a.keyCode, modifiers: a.modifiers });
        },
        { from, keyCode, modifiers },
      ),
    focused: () =>
      app.evaluate(({ webContents }) => {
        const w = (globalThis as any).__rp.manager.all()[0];
        const f = webContents.getFocusedWebContents();
        if (!f) return 'none';
        return f === w.chromeContents ? 'chrome' : f === w.pageContents ? 'page' : f === w.overlayContents ? 'overlay' : 'router';
      }),
    async capture(file) {
      const png = await app.evaluate(async ({ nativeImage }) => {
        const w = (globalThis as any).__rp.manager.all()[0];
        const { width, height } = w.window.getContentBounds();
        const out = Buffer.alloc(width * height * 4, 255);
        const bounds = w.boundsOf();
        for (const name of w.attachedViews() as string[]) {
          const wc = name === 'router' ? w.activeRouterContents() : w[`${name}Contents`];
          const b = bounds[name];
          if (!wc || !b) continue;
          let image = await wc.capturePage();
          const size = image.getSize();
          if (size.width !== b.width || size.height !== b.height) image = image.resize({ width: b.width, height: b.height });
          const src: Buffer = image.toBitmap(); // premultiplied BGRA
          for (let y = 0; y < b.height && b.y + y < height; y++) {
            for (let x = 0; x < b.width && b.x + x < width; x++) {
              const s = (y * b.width + x) * 4;
              const d = ((b.y + y) * width + b.x + x) * 4;
              const keep = 255 - src[s + 3]!;
              for (let c = 0; c < 3; c++) out[d + c] = Math.min(255, src[s + c]! + Math.round((out[d + c]! * keep) / 255));
            }
          }
        }
        return nativeImage.createFromBitmap(out, { width, height }).toPNG().toString('base64') as string;
      });
      fs.mkdirSync(path.dirname(file), { recursive: true });
      fs.writeFileSync(file, Buffer.from(png, 'base64'));
    },
    async close() {
      await app.close().catch(() => {});
      fs.rmSync(userData, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
    },
  };
  return ui;
}

/** The element's rectangle in WINDOW coordinates (`viewTop` = where its view starts). */
export async function windowRect(page: Page, selector: string, viewTop = 0): Promise<Box> {
  const r = await page.locator(selector).first().evaluate((el) => {
    const b = el.getBoundingClientRect();
    return { x: b.x, y: b.y, width: b.width, height: b.height };
  });
  return { ...r, y: r.y + viewTop };
}
