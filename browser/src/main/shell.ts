/**
 * Window shell: a minimal toolbar view (address bar, go, back, forward, reload, diagnostics
 * readout) above the router view. M2 replaces the toolbar with the real start screen / ar-en UI.
 */
import { BrowserWindow, WebContentsView, ipcMain, type WebContents } from 'electron';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import type { Sessions } from './security';
import { confirmOpenExternal } from './security';
import type { DiagnosticsStore, HostDiagnostics } from './diagnostics';
import { decideNavigation, normalizeAddressInput } from './net-policy';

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
  sessions: Sessions;
  diagnostics: DiagnosticsStore;
  rendererDir: string;
  preloadPath: string;
  testMode: boolean;
}): Shell {
  const { sessions, diagnostics } = opts;
  const window = new BrowserWindow({
    width: 1180,
    height: 820,
    minWidth: 640,
    minHeight: 420,
    title: 'Router Page',
    show: false,
    autoHideMenuBar: true,
  });

  const toolbarView = new WebContentsView({
    webPreferences: {
      session: sessions.ui,
      preload: opts.preloadPath,
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
    },
  });
  const routerView = new WebContentsView({
    webPreferences: {
      session: sessions.router,
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      webSecurity: true,
      spellcheck: false,
    },
  });
  window.contentView.addChildView(routerView);
  window.contentView.addChildView(toolbarView);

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
  void toolbar.loadURL(toolbarUrl);

  // The toolbar must only ever show our own file; no navigation, no popups.
  toolbar.on('will-navigate', (e) => e.preventDefault());
  toolbar.setWindowOpenHandler(() => ({ action: 'deny' }));

  let lastError: string | undefined;
  const state = (): NavState => ({
    url: router.getURL(),
    title: router.getTitle(),
    loading: router.isLoading(),
    canGoBack: router.navigationHistory.canGoBack(),
    canGoForward: router.navigationHistory.canGoForward(),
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

  // IPC: accept only from our own toolbar frame.
  const fromToolbar = (e: { sender: WebContents }) => e.sender === toolbar;
  ipcMain.on('rp:go', (e, input: unknown) => {
    if (fromToolbar(e) && typeof input === 'string') navigate(input);
  });
  ipcMain.on('rp:back', (e) => {
    if (fromToolbar(e) && router.navigationHistory.canGoBack()) router.navigationHistory.goBack();
  });
  ipcMain.on('rp:forward', (e) => {
    if (fromToolbar(e) && router.navigationHistory.canGoForward()) router.navigationHistory.goForward();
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
  return { window, toolbar, router, navigate };
}
