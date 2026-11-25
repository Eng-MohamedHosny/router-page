import { app, BrowserWindow } from 'electron';
import fs from 'node:fs';
import path from 'node:path';
import { readConfig } from './config';
import { resolveUserDataDir } from './paths';
import { CertAuthority } from './ca';
import { createProxyState } from './proxy/state';
import { startProxy } from './proxy/server';
import { DiagnosticsStore } from './diagnostics';
import { createSessions, confirmOpenExternal } from './security';
import { createShell } from './shell';
import { createPinnedResolver } from './scope-policy';

const config = readConfig();

// Debug logging to a file (Electron GUI processes on Windows don't print to a piped stdout).
const logFile = process.env.ROUTERPAGE_LOG;
function log(message: string): void {
  if (!logFile) return;
  try {
    fs.appendFileSync(logFile, `${new Date().toISOString()} ${message}\n`);
  } catch {
    /* logging must never crash the app */
  }
}

// Portable userData (plan section 11 #6). Unpackaged dev runs keep Electron's default unless asked.
if (config.userDataOverride) {
  app.setPath('userData', config.userDataOverride);
} else if (app.isPackaged || process.env.ROUTERPAGE_PORTABLE === '1') {
  app.setPath(
    'userData',
    resolveUserDataDir({ exeDir: path.dirname(app.getPath('exe')), appDataDir: app.getPath('appData') }),
  );
}

// Renderers are sandboxed by default (and every view sets sandbox:true explicitly). NOTE: do not call
// app.enableSandbox() here: combined with the --no-sandbox switch the test harness needs in
// restricted environments it crashes the main process.

async function main(): Promise<void> {
  await app.whenReady();

  const ca = await CertAuthority.create(); // ephemeral, in memory only
  const state = createProxyState(ca, config.testMode);
  const diagnostics = new DiagnosticsStore();
  // One pinned resolver shared by the proxy and the webRequest policy (no rebinding gap between them).
  const resolver = createPinnedResolver();
  const proxy = await startProxy(state, { diagnostics, log, resolver });
  log(`proxy listening on 127.0.0.1:${proxy.port} testMode=${config.testMode}`);

  let shellWindow: BrowserWindow | undefined;
  const allowPublicScriptHosts = new Set<string>();
  const sessions = await createSessions({
    config,
    state,
    log,
    allowPublicScriptHosts,
    resolver,
    onBlockedNavigation: (url, decision) => {
      if (decision.action === 'external') void confirmOpenExternal(shellWindow, url);
    },
  });

  const shell = createShell({
    sessions,
    diagnostics,
    rendererDir: path.join(__dirname, '..', 'renderer'),
    preloadPath: path.join(__dirname, '..', 'preload', 'toolbar.js'),
    testMode: config.testMode,
  });
  shellWindow = shell.window;
  shell.router.on('did-fail-load', (_e, code, desc, url, isMain) => {
    if (isMain) log(`did-fail-load ${code} ${desc} ${url}`);
  });

  if (config.testHooks) {
    // Test-only handle for Playwright (never exposes the proxy secret).
    (globalThis as Record<string, unknown>).__rp = {
      router: shell.router,
      toolbar: shell.toolbar,
      navigate: shell.navigate,
      diagnostics,
      proxyPort: proxy.port,
      state: { publicTunnelHosts: state.publicTunnelHosts },
    };
  }

  const initial = process.argv.slice(1).find((a) => /^https?:\/\//i.test(a));
  if (initial) shell.navigate(initial);

  app.on('window-all-closed', () => app.quit());
  app.on('before-quit', () => void proxy.close());
}

main().catch((e) => {
  log(`fatal: ${(e as Error).stack ?? e}`);
  app.exit(1);
});
