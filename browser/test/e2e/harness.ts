import { _electron, type ElectronApplication } from '@playwright/test';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { runSandboxProbe } from '../../scripts/lib/sandbox-probe.cjs';
import { appBundleDir, channelId, electronPath } from '../helpers/channel.ts';

/**
 * Which build the tests drive: by default the bundled app of the selected channel
 * (ROUTERPAGE_CHANNEL, dist/<channel>) on that channel's Electron. ROUTERPAGE_PACKAGED_EXE points at
 * a packaged build instead (e.g. release/<channel>/win-unpacked/Router Page.exe).
 */
export const packagedExe = process.env.ROUTERPAGE_PACKAGED_EXE || undefined;
export const appDir = appBundleDir();
export { channelId };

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
 * FAIL; --no-sandbox is used for the TESTS only when ROUTERPAGE_E2E_NO_SANDBOX=1 asks for it (the
 * shipped app never passes it).
 */
let sandboxMode: 'unknown' | 'sandbox' | 'no-sandbox' = process.env.ROUTERPAGE_E2E_NO_SANDBOX === '1' ? 'no-sandbox' : 'unknown';

async function detectSandbox(): Promise<void> {
  if (sandboxMode !== 'unknown') return;
  const r = runSandboxProbe(channelId, electronPath());
  console.log(`[e2e] channel=${channelId} sandbox probe: ${JSON.stringify(r)}`);
  // never silently: a probe that failed (often only a timeout on a busy machine) fails the run.
  // ROUTERPAGE_E2E_NO_SANDBOX=1 opts in explicitly where the sandbox really cannot start.
  if (!r.ok) throw new Error('[e2e] the Chromium sandbox probe failed; set ROUTERPAGE_E2E_NO_SANDBOX=1 only where the sandbox cannot start');
  sandboxMode = 'sandbox';
}

/** True when the tests had to fall back to --no-sandbox (reported in the final summary). */
export const usedNoSandbox = () => sandboxMode === 'no-sandbox';

/** Starts the app with `env` on a given userData folder and waits for the test handle. */
export async function launchElectron(env: Record<string, string>, userData: string): Promise<ElectronApplication> {
  await detectSandbox();
  const logFile = path.join(userData, 'app.log');
  // Occasionally (about 1 start in 20 here) a fresh Electron 42 start hangs before the app's main runs
  // (empty userData, no self-test log). One quick retry instead of burning the whole 90 s hook timeout.
  const start = () =>
    _electron.launch({
      executablePath: packagedExe ?? electronPath(),
      args: [...(sandboxMode === 'no-sandbox' ? ['--no-sandbox'] : []), ...(packagedExe ? [] : [appDir])],
      env: {
        ...(process.env as Record<string, string>),
        ROUTERPAGE_USER_DATA: userData,
        ROUTERPAGE_LOG: process.env.ROUTERPAGE_LOG ?? logFile,
        ...env,
      },
      timeout: 25_000,
    });
  let app: ElectronApplication;
  try {
    app = await start();
  } catch (e) {
    console.warn(`[e2e] Electron start failed (${(e as Error).message.split(String.fromCharCode(10))[0]}); retrying once`);
    app = await start();
  }

  // the app creates __rp asynchronously after `ready`
  for (let i = 0; i < 100; i++) {
    const ready = await app.evaluate(() => !!(globalThis as any).__rp).catch(() => false);
    if (ready) break;
    await new Promise((r) => setTimeout(r, 200));
  }
  return app;
}

export async function launchApp(env: Record<string, string> = {}): Promise<Launched> {
  const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'routerpage-e2e-'));
  const logFile = path.join(userData, 'app.log');
  // these suites drive the minimal toolbar window; ui.e2e.ts launches the new UI (ui-harness.ts)
  const app = await launchElectron({ ROUTERPAGE_UI: 'toolbar', ...env }, userData);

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
