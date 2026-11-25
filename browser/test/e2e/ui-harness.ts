/**
 * Drives the three-view UI with the placeholder pages (test/fixtures/ui). Calls go through the real
 * preload bridge (`window.rp` in each view), so IPC, ipc-guard and validation are all in the path.
 */
import type { ElectronApplication } from '@playwright/test';
import fs from 'node:fs';
import net from 'node:net';
import os from 'node:os';
import path from 'node:path';
import type { MockRouter } from '../mock-router/index.ts';
import { launchElectron, until } from './harness.ts';

export const FIXTURES = path.resolve('test', 'fixtures', 'ui');
export type Role = 'chrome' | 'page' | 'overlay';

/** A port nothing listens on. */
export async function closedPort(host = '127.0.0.1'): Promise<number> {
  const server = net.createServer();
  await new Promise<void>((resolve) => server.listen(0, host, resolve));
  const port = (server.address() as net.AddressInfo).port;
  await new Promise((resolve) => server.close(resolve));
  return port;
}

export const portsEnv = (map: Record<string, MockRouter | { httpsPort: number; httpPort: number }>) =>
  Object.entries(map)
    .map(([ip, m]) => `${ip}=https:${m.httpsPort},http:${m.httpPort}`)
    .join(';');

export interface UiHarness {
  app: ElectronApplication;
  userData: string;
  logFile: string;
  /** run JS in a UI view of window `win` (0 = first) */
  run<T = unknown>(role: Role, code: string, win?: number): Promise<T>;
  /** run JS in the router view of the active tab */
  router<T = unknown>(code: string, win?: number): Promise<T>;
  /** the last value pushed to `role` for an event, e.g. 'tabs.onChange' */
  last<T = any>(role: Role, event: string, win?: number): Promise<T>;
  all<T = any>(role: Role, event: string, win?: number): Promise<T[]>;
  clearEvents(role: Role, win?: number): Promise<void>;
  views(win?: number): Promise<string[]>;
  bounds(win?: number): Promise<Record<string, { x: number; y: number; width: number; height: number }>>;
  size(win?: number): Promise<{ width: number; height: number }>;
  windows(): Promise<number>;
  /** wait until the active tab's view is `view` */
  waitView(view: 'internal' | 'loading' | 'router' | 'error', win?: number, ms?: number): Promise<any>;
  activeTab(win?: number): Promise<any>;
  close(): Promise<void>;
}

export async function launchUi(env: Record<string, string> = {}, userData?: string): Promise<UiHarness> {
  const dir = userData ?? fs.mkdtempSync(path.join(os.tmpdir(), 'routerpage-ui-'));
  const app = await launchElectron(
    { ROUTERPAGE_UI: 'new', ROUTERPAGE_UI_DIR: FIXTURES, ROUTERPAGE_TEST_MODE: '1', ...env },
    dir,
  );

  const run = <T,>(role: Role, code: string, win = 0) =>
    app.evaluate(
      (_e, a) => {
        const w = (globalThis as any).__rp.manager.all()[a.win];
        const wc = a.role === 'chrome' ? w.chromeContents : a.role === 'page' ? w.pageContents : w.overlayContents;
        return wc.executeJavaScript(a.code);
      },
      { role, code, win },
    ) as Promise<T>;

  const harness: UiHarness = {
    app,
    userData: dir,
    logFile: path.join(dir, 'app.log'),
    run,
    router: <T,>(code: string, win = 0) =>
      app.evaluate((_e, a) => (globalThis as any).__rp.manager.all()[a.win].activeRouterContents().executeJavaScript(a.code), {
        code,
        win,
      }) as Promise<T>,
    last: (role, event, win = 0) => run(role, `window.__last[${JSON.stringify(event)}]`, win),
    all: (role, event, win = 0) => run(role, `window.__events[${JSON.stringify(event)}] || []`, win),
    clearEvents: async (role, win = 0) => void (await run(role, `window.__events = {}, window.__last = {}, 0`, win)),
    views: (win = 0) => app.evaluate((_e, i) => (globalThis as any).__rp.manager.all()[i].attachedViews() as string[], win),
    bounds: (win = 0) => app.evaluate((_e, i) => (globalThis as any).__rp.manager.all()[i].boundsOf(), win),
    size: (win = 0) =>
      app.evaluate((_e, i) => {
        const b = (globalThis as any).__rp.manager.all()[i].window.getContentBounds();
        return { width: b.width as number, height: b.height as number };
      }, win),
    windows: () => app.evaluate(() => (globalThis as any).__rp.manager.all().length as number),
    activeTab: (win = 0) =>
      app.evaluate((_e, i) => (globalThis as any).__rp.manager.all()[i].tabInfos().find((t: any) => t.active), win),
    waitView: (view, win = 0, ms = 30_000) =>
      until(
        () => harness.activeTab(win),
        (t: any) => t?.view === view,
        ms,
      ),
    async close() {
      await app.close().catch(() => {});
      if (!userData) fs.rmSync(dir, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
    },
  };

  // the three placeholder documents are loaded and subscribed
  await until(
    () => run<boolean>('page', '!!window.__events').catch(() => false),
    Boolean,
    20_000,
  );
  await until(
    () => run<boolean>('chrome', '!!(window.__last && window.__last["tabs.onChange"])').catch(() => false),
    Boolean,
    20_000,
  );
  return harness;
}
