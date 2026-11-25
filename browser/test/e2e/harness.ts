import { _electron, type ElectronApplication } from '@playwright/test';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

// eslint-disable-next-line @typescript-eslint/no-require-imports
const electronPath = require('electron') as unknown as string;
export const appDir = path.resolve(__dirname, '../..');

export interface Launched {
  app: ElectronApplication;
  userData: string;
  logFile: string;
  /** navigate the router view and wait until loading settles; returns the final URL */
  go(url: string): Promise<string>;
  /** run JS inside the router page (main frame) */
  evalPage<T = unknown>(code: string): Promise<T>;
  /** run JS inside a named frame of the router page */
  evalFrame<T = unknown>(frameName: string, code: string): Promise<T>;
  url(): Promise<string>;
  toolbarText(id: string): Promise<string>;
  close(): Promise<void>;
}

/**
 * Some restricted environments (CI containers, job-object sandboxes such as agent shells) cannot
 * start Chromium's renderer sandbox: every navigation fails with ERR_FAILED. Detect that once and
 * fall back to --no-sandbox for the TESTS only (the shipped app never passes it).
 */
let sandboxMode: 'unknown' | 'sandbox' | 'no-sandbox' = process.env.ROUTERPAGE_E2E_NO_SANDBOX === '1' ? 'no-sandbox' : 'unknown';

async function detectSandbox(): Promise<void> {
  if (sandboxMode !== 'unknown') return;
  const probe = await _electron.launch({ executablePath: electronPath, args: [path.join(appDir, 'test/ci-guard/sandbox-probe')] });
  const ok = await probe
    .evaluate(async ({ BrowserWindow }) => {
      const w = new BrowserWindow({ show: false });
      try {
        await w.loadURL('data:text/html,probe');
        return true;
      } catch {
        return false;
      }
    })
    .catch(() => false);
  await probe.close().catch(() => {});
  sandboxMode = ok ? 'sandbox' : 'no-sandbox';
  if (!ok) console.warn('[e2e] Chromium sandbox unavailable here; running the TESTS with --no-sandbox');
}

export async function launchApp(env: Record<string, string> = {}): Promise<Launched> {
  await detectSandbox();
  const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'routerpage-e2e-'));
  const logFile = path.join(userData, 'app.log');
  const app = await _electron.launch({
    executablePath: electronPath,
    args: [...(sandboxMode === 'no-sandbox' ? ['--no-sandbox'] : []), appDir],
    env: {
      ...(process.env as Record<string, string>),
      ROUTERPAGE_USER_DATA: userData,
      ROUTERPAGE_LOG: process.env.ROUTERPAGE_LOG ?? logFile,
      ...env,
    },
  });

  // the app creates __rp asynchronously after `ready`
  for (let i = 0; i < 100; i++) {
    const ready = await app.evaluate(() => !!(globalThis as any).__rp).catch(() => false);
    if (ready) break;
    await new Promise((r) => setTimeout(r, 200));
  }

  const evalPage = <T,>(code: string) =>
    app.evaluate((_e, c) => (globalThis as any).__rp.router.executeJavaScript(c), code) as Promise<T>;
  const url = () => app.evaluate(() => (globalThis as any).__rp.router.getURL() as string);

  const waitIdle = async () => {
    for (let i = 0; i < 200; i++) {
      const loading = await app.evaluate(() => (globalThis as any).__rp.router.isLoading() as boolean);
      if (!loading) return;
      await new Promise((r) => setTimeout(r, 100));
    }
  };

  return {
    app,
    userData,
    logFile,
    evalPage,
    url,
    async go(target) {
      await app.evaluate(async (_e, u) => {
        await (globalThis as any).__rp.router.loadURL(u).catch(() => {});
      }, target);
      await waitIdle();
      return url();
    },
    evalFrame<T>(frameName: string, code: string) {
      return app.evaluate(
        (_e, a) => {
          const wc = (globalThis as any).__rp.router;
          const frame = wc.mainFrame.framesInSubtree.find((f: any) => f.name === a.frameName);
          if (!frame) throw new Error(`frame ${a.frameName} not found`);
          return frame.executeJavaScript(a.code);
        },
        { frameName, code },
      ) as Promise<T>;
    },
    toolbarText: (id) =>
      app.evaluate(
        (_e, i) => (globalThis as any).__rp.toolbar.executeJavaScript(`document.getElementById(${JSON.stringify(i)}).textContent`),
        id,
      ) as Promise<string>,
    async close() {
      await app.close().catch(() => {});
      fs.rmSync(userData, { recursive: true, force: true });
    },
  };
}

export async function until<T>(fn: () => Promise<T>, ok: (v: T) => boolean, ms = 15000): Promise<T> {
  const t0 = Date.now();
  let last: T;
  for (;;) {
    last = await fn();
    if (ok(last)) return last;
    if (Date.now() - t0 > ms) throw new Error(`timed out waiting; last value: ${JSON.stringify(last)}`);
    await new Promise((r) => setTimeout(r, 150));
  }
}
