/**
 * Window shell: a minimal toolbar view (address bar, go, back, forward, reload, diagnostics
 * readout) above the router view. M2 replaces the toolbar with the real start screen / ar-en UI.
 */
import { BrowserWindow, ipcMain, type WebContents } from 'electron';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import type { Sessions } from './security';
import { confirmOpenExternal } from './security';
import type { DiagnosticsStore, HostDiagnostics } from './diagnostics';
import { decideNavigation, normalizeAddressInput } from './net-policy';
import type { Compat } from './compat';
import { isTrustedSender } from './ipc-guard';

const TOOLBAR_HEIGHT = 92;

export interface NavState {
  url: string;
  title: string;
  loading: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  error?: string;
}

export interface Shell {
  window: BrowserWindow;
  toolbar: WebContents;
  router: WebContents;
  navigate(rawInput: string): string | null;
  /**
   * Resolves once the toolbar has loaded and the router view has loaded about:blank, i.e. when both
   * renderer processes exist (needed for the ui != router process assertion). Rejects on a toolbar load failure.
   */
  ready: Promise<void>;
  /** The toolbar renderer's own report of `process.sandboxed` (undefined until it arrives). */
  sandboxReport(): { sandboxed: boolean; contextIsolated: boolean } | undefined;
}

export function describeDiagnostics(d: HostDiagnostics | undefined, url: string): string {
  if (!url) return '';
  if (!d) return /^https:/i.test(url) ? 'no connection data yet' : 'plain HTTP';
  if (d.error) return `${d.mode}: ${d.error}`;
  if (d.mode === 'tls-mitm') {
    const certs = d.certProblems.length ? d.certProblems.join(', ') : 'ok';
    return `legacy TLS rung ${d.rung} - ${d.protocol} - ${d.cipher} - cert: ${certs}`;
  }
  return d.mode;
}

export function createShell(opts: {
  compat: Compat;
  sessions: Sessions;
  diagnostics: DiagnosticsStore;
  rendererDir: string;
  preloadPath: string;
  testMode: boolean;
  /** Attaches the shim injector to the router view (before its first navigation). Resolves when registered. */
  injectShims: (wc: WebContents) => Promise<void>;
  onSandboxReport?: (r: { sandboxed: boolean; contextIsolated: boolean }) => void;
}): Shell {
  const { sessions, diagnostics, compat } = opts;
  const window = new BrowserWindow({
    width: 1180,
    height: 820,
    minWidth: 640,
    minHeight: 420,
    title: 'Router Page',
    show: false,
    autoHideMenuBar: true,
  });

  const toolbarView = compat.createView({
    session: sessions.ui,
    preload: opts.preloadPath,
    contextIsolation: true,
    sandbox: true,
    nodeIntegration: false,
    spellcheck: false,
  });
  const routerView = compat.createView({
    session: sessions.router,
    contextIsolation: true,
    sandbox: true,
    nodeIntegration: false,
    webSecurity: true,
    spellcheck: false,
  });
  compat.attachView(window, routerView);
  compat.attachView(window, toolbarView);
  window.once('closed', () => {
    compat.destroyView(window, routerView);
    compat.destroyView(window, toolbarView);
  });

  const toolbar = toolbarView.webContents;
  const router = routerView.webContents;

  const layout = () => {
    const { width, height } = window.getContentBounds();
    toolbarView.setBounds({ x: 0, y: 0, width, height: TOOLBAR_HEIGHT });
    routerView.setBounds({ x: 0, y: TOOLBAR_HEIGHT, width, height: Math.max(0, height - TOOLBAR_HEIGHT) });
  };
  window.on('resize', layout);
  layout();

  const toolbarUrl = pathToFileURL(path.join(opts.rendererDir, 'toolbar.html')).href;
  const toolbarLoaded = new Promise<void>((resolve, reject) => {
    toolbar.once('did-finish-load', () => resolve());
    toolbar.once('did-fail-load', (_e, code, desc) => reject(new Error(`toolbar failed to load: ${desc} (${code})`)));
  });
  void toolbar.loadURL(toolbarUrl).catch(() => {
    /* did-fail-load rejects `ready` */
  });
  // The router view has NO preload: its shims are injected over the DevTools protocol. A contents with no
  // renderer yet answers protocol commands only once its first navigation starts, so the injector and the
  // about:blank load run together; `ready` (which gates every later navigation) waits for both.
  const shimsReady = opts.injectShims(router);
  const routerBlank = router.loadURL('about:blank');
  const ready = Promise.all([toolbarLoaded, routerBlank, shimsReady]).then(() => undefined);

  // The toolbar must only ever show our own file; no navigation, no popups.
  toolbar.on('will-navigate', (e) => e.preventDefault());
  toolbar.setWindowOpenHandler(() => ({ action: 'deny' }));

  const history = compat.history(router);
  let lastError: string | undefined;
  const state = (): NavState => ({
    url: router.getURL(),
    title: router.getTitle(),
    loading: router.isLoading(),
    canGoBack: history.canGoBack(),
    canGoForward: history.canGoForward(),
    error: lastError,
  });
  const pushState = () => {
    if (toolbar.isDestroyed()) return;
    toolbar.send('rp:state', state());
    pushDiagnostics();
  };
  const pushDiagnostics = () => {
    if (toolbar.isDestroyed()) return;
    const url = router.getURL();
    toolbar.send('rp:diagnostics', describeDiagnostics(diagnostics.getForUrl(url), url));
  };
  diagnostics.on('update', pushDiagnostics);

  router.on('did-start-loading', () => {
    lastError = undefined;
    pushState();
  });
  router.on('did-stop-loading', pushState);
  router.on('did-navigate', pushState);
  router.on('did-navigate-in-page', pushState);
  router.on('page-title-updated', pushState);
  router.on('did-fail-load', (_e, code, desc, _url, isMainFrame) => {
    if (isMainFrame && code !== -3 /* ERR_ABORTED */) {
      lastError = `${desc} (${code})`;
      pushState();
    }
  });
  toolbar.on('did-finish-load', pushState);

  const navigate = (raw: string): string | null => {
    const url = normalizeAddressInput(raw);
    if (!url) {
      lastError = 'Enter a router address such as 192.168.1.1';
      pushState();
      return null;
    }
    const d = decideNavigation(url, opts.testMode);
    if (d.action !== 'allow') {
      lastError = d.action === 'external' ? 'Public addresses are not opened here' : `Blocked (${d.reason})`;
      pushState();
      if (d.action === 'external') void confirmOpenExternal(window, url);
      return null;
    }
    lastError = undefined;
    void router.loadURL(url).catch(() => {
      /* did-fail-load reports it */
    });
    return url;
  };

  // IPC: accept only from the main frame of our own toolbar view, showing our own file (sender AND
  // senderFrame are checked: see ipc-guard.ts).
  const fromToolbar = (e: { sender: WebContents; senderFrame?: unknown }) =>
    isTrustedSender(e as Parameters<typeof isTrustedSender>[0], { contents: toolbar, mainFrame: toolbar.mainFrame, url: toolbarUrl });
  let sandboxReport: { sandboxed: boolean; contextIsolated: boolean } | undefined;
  ipcMain.on('rp:sandbox-report', (e, r: unknown) => {
    if (!fromToolbar(e) || !r || typeof r !== 'object') return;
    const o = r as Record<string, unknown>;
    sandboxReport = { sandboxed: o.sandboxed === true, contextIsolated: o.contextIsolated === true };
    opts.onSandboxReport?.(sandboxReport);
  });
  ipcMain.on('rp:go', (e, input: unknown) => {
    if (fromToolbar(e) && typeof input === 'string') navigate(input);
  });
  ipcMain.on('rp:back', (e) => {
    if (fromToolbar(e) && history.canGoBack()) history.goBack();
  });
  ipcMain.on('rp:forward', (e) => {
    if (fromToolbar(e) && history.canGoForward()) history.goForward();
  });
  ipcMain.on('rp:reload', (e) => {
    if (fromToolbar(e)) router.reload();
  });

  // F12 / Ctrl+Shift+I toggles DevTools for the router page (needed for the manual M0 inspection).
  router.on('before-input-event', (event, input) => {
    if (input.type !== 'keyDown') return;
    if (input.key === 'F12' || (input.control && input.shift && input.key.toLowerCase() === 'i')) {
      event.preventDefault();
      if (router.isDevToolsOpened()) router.closeDevTools();
      else router.openDevTools({ mode: 'detach' });
    }
  });

  // The window's own webContents never loads anything (all content lives in the two
  // WebContentsViews), so 'ready-to-show' never fires. Show once the toolbar has painted,
  // with a fallback so a toolbar failure can never leave an invisible app.
  const reveal = () => {
    if (window.isDestroyed() || window.isVisible()) return;
    window.show();
    toolbar.focus();
  };
  toolbar.once('did-finish-load', reveal);
  setTimeout(reveal, 3000);
  return { window, toolbar, router, navigate, ready, sandboxReport: () => sandboxReport };
}
