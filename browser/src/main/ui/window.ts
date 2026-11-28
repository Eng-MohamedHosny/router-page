/**
 * One Router Page window: the chrome view (tab strip + toolbar), ONE page view shared by every tab
 * that shows an internal screen, a router view per router tab, and the overlay view on top. Tabs,
 * screen state, overlay, find and diagnostics are all scoped to this window.
 */
import { app, BrowserWindow, clipboard, dialog, screen, webContents as allWebContents, type Event, type Input, type WebContents, type WebContentsPrintOptions } from 'electron';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import {
  ROLE_API,
  type DiagnosticsInfo,
  type FindResult,
  type InternalPage,
  type OpenError,
  type OpenErrorCode,
  type OpenProgress,
  type OpenTarget,
  type OverlayRequest,
  type PageBanner,
  type ScreenState,
  type SettingsSection,
  type SignInAnswer,
  type TabInfo,
  type Toast,
  type UiRole,
} from '../../shared/contract';
import type { CompatView } from '../compat';
import type { HostDiagnostics } from '../diagnostics';
import { resolveScope } from '../scope-policy';
import { connectWithLadder, LadderError, RUNGS, type UpstreamInfo } from '../tls-ladder';
import { confirmOpenExternal } from '../security';
import type { NavigationDecision } from '../net-policy';
import { tlsLabel } from '../net/format';
import { codeForNetError, codeForProxyReason, runOpen, type LoadResult } from '../open/pipeline';
import { netErrorText } from '../net/net-errors';
import { parseTarget, recentAddress, type Target } from '../open/target';
import { SignInSession, type AuthChallenge, type ConfirmRequest, type SignInOutcome } from '../signin/session';
import { electronLoginPage } from '../signin/electron-page';
import type { RouterRecord } from '../store/router-store';
import { isRtl } from '../../shared/locale';
import { OverlayController, type OverlayHost } from './overlay';
import { mainStrings } from './strings-main';
import { openState, type ReplayState, type Route } from './replay';
import { chromeHeight, overlayBounds, viewBounds, type Rect, type Size } from './layout';
import { watchSideButtons, type SideButton, type SideButtonSource } from './mouse-nav';
import { matchShortcut, type Shortcut } from './shortcuts';
import { buildReport } from './report';
import { formatUpdaterDiagnostics } from '../../shared/updater';
import { styleRouterScrollbars } from './scrollbars';
import {
  defaultPrintOptions,
  isWide,
  paperFor,
  parsePageRanges,
  previewName,
  removePreview,
  renderPdf,
  sanitizePrintOptions,
  toWebContentsPrintOptions,
  updatePreview,
  writePreview,
  type PreviewFile,
  type PrintOptions,
} from './print-preview';
import type { PreviewPayload, PreviewSaveResult, PreviewTheme, PreviewUpdateResult } from '../../shared/print-preview';
import { backgroundFor, isDark } from './theme';
import type { Services } from './services';

export interface OpenRequest {
  input?: string;
  routerId?: string | null;
}

/** What a new window starts with. `bounds` = empty at that place: a torn-off tab is about to move in. */
export type WindowStart = OpenRequest | { page: InternalPage; section?: SettingsSection } | { bounds: Rect };

export interface WindowHost {
  createWindow(open?: WindowStart): void;
  /** is another tab (in any window) showing this router address right now? */
  ipInUse(ip: string, except: object): boolean;
  visibilityChanged(): void;
  closed(win: AppWindow): void;
  clearBrowsingData(): Promise<void>;
  exit(): void;
  registerPreview(wc: WebContents, tab: Tab, fileUrl: string): void;
  unregisterPreview(wc: WebContents): void;
  notifyPreviewSourceClosed(sourceTab: Tab): void;
}

export interface PreviewState extends PreviewFile {
  title: string;
  options: PrintOptions;
  /** the router tab that produced this preview, if still alive on the same open `sourceSeq` */
  sourceTab?: Tab;
  sourceSeq: number;
  rendering: boolean;
}

type Entry = { kind: 'internal'; page: InternalPage; section?: SettingsSection } | { kind: 'router' } | { kind: 'pdf' };

interface PendingLoad {
  fail(code: OpenErrorCode, error: string): void;
  proxyReason(reason: string): void;
  /** the sign-in confirmation is on screen: the load timeout must not run */
  pause(): void;
  resume(): void;
}

/**
 * One tab. It can move to another window with its view, page and sign-in session, so nothing that outlives
 * a call may remember "its" window: callbacks read `owner` when they run.
 */
export interface Tab {
  id: string;
  owner: AppWindow;
  entries: Entry[];
  index: number;
  /** state of the router entry */
  state: 'loading' | 'router' | 'error';
  view?: CompatView;
  viewReady?: Promise<boolean>;
  /** a print preview tab: `view` then shows our PDF.js preview UI for this file, and is never a router view */
  pdf?: PreviewState;
  routerId: string | null;
  name: string;
  url: string;
  /** bumped by every new open / cancel: stale async work compares against it */
  seq: number;
  spec?: OpenRequest;
  session?: SignInSession;
  progress: OpenProgress | null;
  error: OpenError | null;
  banner: PageBanner | null;
  /** the TLS version this open actually negotiated: the badge while loading / on the error screen */
  tls: string | null;
  pending?: PendingLoad;
  activated?: () => void;
}

export type ViewKind = TabInfo['view'];

const NO_FIND: FindResult = { query: '', activeMatch: 0, matches: 0 };
/** the canvas scrim's blur (ui.css .scrim) */
const SCRIM_BLUR_CSS = '#root, .bgfx { filter: blur(6px) }';
export const MAX_TABS = 30;
const WHEEL_REPEAT_MS = 40;
/** pressed inside the preview, these are the viewer's own */
const VIEWER_SHORTCUTS: readonly Shortcut[] = ['print', 'zoomIn', 'zoomOut', 'zoomReset'];
const MAX_ENTRIES = 20;
const LOAD_TIMEOUT_MS = 30_000;
/** a page that is still loading after this is shown anyway */
const SETTLE_TIMEOUT_MS = 8_000;
const STAGE_PROGRESS = { find: 0.1, tls: 0.35, signin: 0.6, page: 0.85 } as const;

let nextTab = 1;

export class AppWindow {
  readonly window: BrowserWindow;
  private readonly chrome: CompatView;
  private readonly pageView: CompatView;
  private readonly overlayView: CompatView;
  private readonly ui: { role: UiRole; view: CompatView }[];
  private tabs: Tab[] = [];
  private activeId = '';
  private attached: CompatView[] = [];
  private overlayShown: OverlayRequest['kind'] | null = null;
  private overlayRequest: OverlayRequest | null = null;
  private blurred: { wc: WebContents; key: Promise<string> }[] = [];
  private focusBefore: WebContents | null = null;
  private findText = '';
  private findResult: FindResult = NO_FIND;
  /** a PDF is being rendered: another Ctrl+P waits for it */
  private rendering = false;
  private diagnosticsTimer: ReturnType<typeof setTimeout> | undefined;
  private disposed = false;
  readonly overlay: OverlayController;
  /** resolves when the three UI documents are loaded */
  readonly ready: Promise<void>;
  sandboxReport: { sandboxed: boolean; contextIsolated: boolean } | undefined;

  constructor(
    readonly id: number,
    private readonly s: Services,
    private readonly host: WindowHost,
    initial?: WindowStart,
  ) {
    const work = screen.getPrimaryDisplay().workAreaSize;
    const previous = BrowserWindow.getFocusedWindow()?.getBounds();
    const place = initial && 'bounds' in initial ? initial.bounds : undefined;
    this.window = new BrowserWindow({
      ...(previous ? { x: previous.x + 28, y: previous.y + 28 } : {}),
      width: Math.min(1280, work.width),
      height: Math.min(800, work.height),
      ...(place ?? {}),
      minWidth: Math.min(820, work.width),
      minHeight: Math.min(560, work.height),
      frame: false,
      show: false,
      title: 'Router Page',
      icon: path.join(__dirname, '..', 'icon.ico'), // dist/<channel>/icon.ico: the taskbar and Alt+Tab
      autoHideMenuBar: true,
      backgroundColor: backgroundFor(s.settings.get()),
    });

    const chrome = this.createUiView('chrome', 'chrome.html', 'ui-chrome.js');
    const page = this.createUiView('page', 'page.html', 'ui-page.js');
    const overlay = this.createUiView('overlay', 'overlay.html', 'ui-overlay.js');
    this.chrome = chrome.view;
    this.pageView = page.view;
    this.overlayView = overlay.view;
    this.ui = [chrome, page, overlay];
    s.compat.setViewBackground(this.overlayView, '#00000000');
    this.applyBackground();
    this.wireZoom(this.pageView.webContents);

    const host_: OverlayHost = {
      send: (request) => {
        this.overlayRequest = request;
        this.emit('overlay.onRequest', request);
        this.emit('overlay.onOpenChange', openState(request));
      },
      show: (kind, focus) => {
        this.overlayShown = kind;
        this.layout();
        this.blurBehind(kind === 'routerDialog' || kind === 'confirmSignIn');
        if (focus && !this.overlayView.webContents.isDestroyed()) this.overlayView.webContents.focus();
      },
      hide: () => {
        this.overlayShown = null;
        this.blurBehind(false);
        this.layout();
      },
      rememberFocus: () => {
        const f = allWebContents.getFocusedWebContents();
        this.focusBefore = f && this.ownViews().some((v) => v.webContents === f) ? f : null;
      },
      restoreFocus: () => this.focusContent(this.focusBefore),
    };
    this.overlay = new OverlayController(host_);
    this.overlay.onClose((kind) => {
      if (kind === 'find') {
        this.findText = '';
        const wc = this.routerContents(this.active());
        wc?.stopFindInPage('clearSelection');
        this.setFindResult(NO_FIND); // the next find bar starts empty
      }
    });

    this.window.on('resize', () => this.layout());
    const maximized = () => {
      this.emit('window.onMaximized', this.window.isMaximized());
      this.layout();
    };
    this.window.on('maximize', maximized);
    this.window.on('unmaximize', maximized);
    this.window.on('enter-full-screen', () => this.layout());
    this.window.on('leave-full-screen', () => this.layout());
    for (const ev of ['show', 'minimize', 'restore'] as const) {
      this.window.on(ev as 'show', () => {
        this.layout();
        this.host.visibilityChanged();
      });
    }
    this.window.on('blur', () => this.cancelTabDrag());
    this.window.once('closed', () => this.dispose());
    watchSideButtons(this.window, (button, source) => this.sideButton(button, source));

    this.ready = Promise.all([chrome.loaded, page.loaded, overlay.loaded]).then(() => undefined);
    const reveal = () => {
      if (this.window.isDestroyed() || this.window.isVisible()) return;
      this.window.show();
      this.focusContent(null);
    };
    chrome.view.webContents.once('did-finish-load', reveal);
    setTimeout(reveal, 3000);

    if (initial && 'page' in initial) this.addTab({ kind: 'internal', page: initial.page, section: initial.section });
    else if (!(initial && 'bounds' in initial)) {
      const first = s.settings.get().onboardingDone ? 'start' : 'onboarding';
      const tab = this.addTab({ kind: 'internal', page: first });
      if (initial) this.open(tab, initial);
    }
  }

  // ---------------------------------------------------------------- views

  private createUiView(role: UiRole, file: string, preload: string) {
    const view = this.s.compat.createView({
      session: this.s.sessions.ui,
      preload: path.join(this.s.preloadDir, preload),
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      spellcheck: false,
    });
    const wc = view.webContents;
    const url = pathToFileURL(path.join(this.s.uiDir, file)).href;
    this.s.registry.register(wc, { role, windowId: this.id, fileUrl: url });
    // our own file only: no navigation, no popups
    wc.on('will-navigate', (e: Event) => e.preventDefault());
    wc.setWindowOpenHandler(() => ({ action: 'deny' }));
    wc.on('before-input-event', (e: Event, input: Input) => this.onKey(e, input, wc));
    const loaded = new Promise<void>((resolve, reject) => {
      wc.once('did-finish-load', () => resolve());
      wc.once('did-fail-load', (_e: Event, code: number, desc: string) => reject(new Error(`${file} failed to load: ${desc} (${code})`)));
    });
    void wc.loadURL(url).catch(() => {
      /* did-fail-load rejects `ready` */
    });
    return { role, view, loaded };
  }

  /**
   * The dialog scrim blurs what is behind it. The overlay is a separate view, so its backdrop-filter cannot
   * reach the others: the app's own views blur themselves. Never a router page (nothing is injected into it:
   * over one, the dialog only dims), and not in low-resource mode, like the rest of the UI.
   */
  private blurBehind(wanted: boolean): void {
    const tab = this.active();
    const kind = tab && this.kindOf(tab);
    const on = wanted && !this.s.tuning.lowResource && kind !== 'router' && kind !== 'pdf';
    if (on === this.blurred.length > 0) return;
    if (on) {
      for (const view of [this.chrome, this.pageView]) {
        const wc = view.webContents;
        if (!wc.isDestroyed()) this.blurred.push({ wc, key: wc.insertCSS(SCRIM_BLUR_CSS) });
      }
      return;
    }
    for (const { wc, key } of this.blurred) {
      void key.then((k) => (wc.isDestroyed() ? undefined : wc.removeInsertedCSS(k))).catch(() => {});
    }
    this.blurred = [];
  }

  private applyBackground(): void {
    const color = backgroundFor(this.s.settings.get());
    this.s.compat.setViewBackground(this.chrome, color);
    this.s.compat.setViewBackground(this.pageView, color);
    for (const t of this.tabs) if (t.pdf && t.view) this.s.compat.setViewBackground(t.view, color);
    if (!this.window.isDestroyed()) this.window.setBackgroundColor(color);
  }

  private lang() {
    return this.s.settings.resolvedLanguage();
  }

  private m() {
    return mainStrings(this.lang());
  }

  private previewTheme(): PreviewTheme {
    const settings = this.s.settings.get();
    return {
      theme: settings.theme,
      mode: isDark(settings) ? 'dark' : 'light',
      lowResource: this.s.tuning.lowResource,
      language: this.lang(),
    };
  }

  private ownViews(): CompatView[] {
    return [...this.ui.map((u) => u.view), ...this.tabs.flatMap((t) => t.view ?? [])];
  }

  get chromeContents(): WebContents {
    return this.chrome.webContents;
  }
  get pageContents(): WebContents {
    return this.pageView.webContents;
  }
  get overlayContents(): WebContents {
    return this.overlayView.webContents;
  }

  /** test hook: the views attached right now, bottom to top */
  attachedViews(): string[] {
    return this.attached.map((v) =>
      v === this.chrome ? 'chrome' : v === this.pageView ? 'page' : v === this.overlayView ? 'overlay'
        : this.tabs.some((t) => t.pdf && t.view === v) ? 'pdf' : 'router',
    );
  }

  /** test hook: the preview view of the active tab */
  get pdfContents(): WebContents | undefined {
    const tab = this.active();
    return tab?.pdf && !tab.view?.webContents.isDestroyed() ? tab.view?.webContents : undefined;
  }

  /** test hook: the temporary PDF file path of the active preview tab */
  get pdfFile(): string | undefined {
    return this.active()?.pdf?.file;
  }

  /** test hook: bounds each attached view was given */
  boundsOf(): Record<string, { x: number; y: number; width: number; height: number }> {
    return { ...this.lastBounds };
  }
  private lastBounds: Record<string, { x: number; y: number; width: number; height: number }> = {};

  private place(name: string, view: CompatView, bounds: { x: number; y: number; width: number; height: number }): void {
    view.setBounds(bounds);
    this.lastBounds[name] = bounds;
  }

  private layout(): void {
    if (this.disposed || this.window.isDestroyed()) return;
    const content = this.window.getContentBounds();
    const size: Size = { width: content.width, height: content.height };
    const tab = this.active();
    const kind = tab ? this.kindOf(tab) : 'internal';
    const routerShown = kind === 'router' && !!tab?.view;
    const pdfShown = kind === 'pdf' && !!tab?.view;
    const bounds = viewBounds(size, chromeHeight(routerShown));

    const desired: CompatView[] = [];
    // while loading, the router view sits (rendering at its real size) under the loading screen
    if (kind === 'loading' && tab?.view) desired.push(tab.view);
    desired.push(routerShown || pdfShown ? tab!.view! : this.pageView);
    desired.push(this.chrome);
    if (this.overlayShown) desired.push(this.overlayView);

    const compat = this.s.compat;
    for (const v of this.attached) if (!desired.includes(v) && !v.webContents.isDestroyed()) compat.detachView(this.window, v);
    const kept = this.attached.filter((v) => desired.includes(v));
    const added = desired.filter((v) => !kept.includes(v));
    for (const v of added) compat.attachView(this.window, v);
    const order = [...kept, ...added];
    if (order.some((v, i) => v !== desired[i])) for (const v of desired) compat.raiseView(this.window, v);
    this.attached = desired;

    // A minimized window reports a 0x0 content area. Keep the old bounds ('restore' lays out again):
    // collapsing the views now could leave them collapsed, because restoring need not emit 'resize'.
    if (this.window.isMinimized() || !size.width || !size.height) return;
    this.lastBounds = {};
    this.place('chrome', this.chrome, bounds.chrome);
    if (desired.includes(this.pageView)) this.place('page', this.pageView, bounds.content);
    if (tab?.view && desired.includes(tab.view)) {
      if (pdfShown) this.place('pdf', tab.view, bounds.content);
      else this.place('router', tab.view, routerShown ? bounds.content : viewBounds(size, chromeHeight(true)).content);
    }
    if (this.overlayShown) this.place('overlay', this.overlayView, overlayBounds(this.overlayShown, size, bounds.chrome.height, isRtl(this.lang())));
  }

  /** Gives the keyboard to `preferred` if it is still on screen, else to the active content view. */
  private focusContent(preferred: WebContents | null): void {
    if (this.disposed || this.window.isDestroyed()) return;
    const onScreen = this.attached.find((v) => v.webContents === preferred);
    const tab = this.active();
    const kind = tab && this.kindOf(tab);
    const target = onScreen ?? (kind === 'router' || kind === 'pdf' ? tab!.view : this.pageView);
    if (target && !target.webContents.isDestroyed()) target.webContents.focus();
  }

  // ---------------------------------------------------------------- pushes

  /** Sends an event to the views whose role may listen to it. */
  emit(event: string, value: unknown): void {
    if (this.disposed) return;
    for (const u of this.ui) {
      if (!ROLE_API[u.role].includes(event)) continue;
      const wc = u.view.webContents;
      if (!wc.isDestroyed()) wc.send(`rp:event:${event}`, value);
    }
  }

  /** This window's half of what a new subscriber is sent (replay.ts). */
  replayState(): Omit<ReplayState, 'settings' | 'routers' | 'statuses' | 'updater'> {
    return {
      tabs: () => this.tabInfos(),
      maximized: () => this.window.isMaximized(),
      route: () => this.route(),
      screen: () => this.screenState(),
      overlay: () => this.overlayRequest,
      find: () => this.findResult,
      diagnostics: () => this.diagnosticsInfo(),
    };
  }

  private route(): Route | null {
    const tab = this.active();
    if (!tab) return null;
    const entry = tab.entries[tab.index]!;
    if (entry.kind === 'internal') return entry.section ? { page: entry.page, section: entry.section } : { page: entry.page };
    if (entry.kind === 'pdf') return null;
    return tab.state === 'router' ? null : { page: tab.state };
  }

  private pushTabs(): void {
    this.emit('tabs.onChange', this.tabInfos());
  }

  /** The active tab's screen changed: route first, then what that screen shows. */
  private pushScreen(): void {
    const route = this.route();
    if (route) this.emit('screen.onRoute', route);
    const state = this.screenState();
    if (state.progress) this.emit('screen.onProgress', state.progress);
    if (state.error) this.emit('screen.onError', state.error);
    this.emit('screen.onBanner', state.banner);
  }

  private refresh(): void {
    // find belongs to the router page: its tight bounds leave the chrome clickable, so Home etc. must close it
    const shown = this.active();
    if (this.overlay.kind === 'find' && (!shown || this.kindOf(shown) !== 'router')) this.overlay.close();
    this.layout();
    this.pushTabs();
    this.pushScreen();
    this.host.visibilityChanged();
  }

  screenState(): ScreenState {
    const tab = this.active();
    const kind = tab ? this.kindOf(tab) : 'internal';
    return {
      tabId: tab?.id ?? '',
      progress: kind === 'loading' ? tab!.progress : null,
      error: kind === 'error' ? tab!.error : null,
      banner: kind === 'router' ? tab!.banner : null,
    };
  }

  tabInfos(): TabInfo[] {
    return this.tabs.map((t) => this.tabInfo(t));
  }

  private tabInfo(t: Tab): TabInfo {
    const entry = t.entries[t.index]!;
    const view = this.kindOf(t);
    const wc = this.routerContents(t);
    const history = view === 'router' && wc ? this.s.compat.history(wc) : undefined;
    const own = view === 'internal' || view === 'pdf'; // one of the app's own tabs: no address, no router
    const address = own ? '' : view === 'router' && wc ? wc.getURL() || t.url : t.url;
    let progress: number | null = null;
    if (view === 'loading') {
      const running = t.progress?.stages.find((x) => x.state === 'running');
      const done = t.progress?.stages.filter((x) => x.state !== 'pending').at(-1);
      progress = STAGE_PROGRESS[(running ?? done)?.id ?? 'find'];
    } else if (view === 'error') progress = 1;
    else if (view === 'router' && wc?.isLoading()) progress = 0.6;
    // a typed address defaults to http://: no "HTTP" badge before anything was actually opened, but once the
    // loading stages negotiated TLS with the router, say so
    const label =
      own
        ? null
        : view === 'router'
          ? this.securityLabel(address)
          : (t.tls ?? (/^http:/i.test(address) ? null : this.securityLabel(address)));
    const m = this.m();
    return {
      id: t.id,
      title: entry.kind === 'internal' ? m.pageTitles[entry.page] : entry.kind === 'pdf' ? m.previewTitle : t.name,
      active: t.id === this.activeId,
      view,
      ...(entry.kind === 'internal' ? { page: entry.page } : {}),
      ...(entry.kind === 'internal' && entry.page === 'settings' ? { section: entry.section ?? 'general' } : {}),
      address,
      badge: own ? { kind: 'local' } : label ? { kind: 'tls', label } : null,
      progress,
      failed: view === 'error',
      canGoBack: t.index > 0 || !!history?.canGoBack(),
      canGoForward: t.index < t.entries.length - 1 || !!history?.canGoForward(),
      routerId: entry.kind === 'router' ? t.routerId : null,
    };
  }

  /** "TLS 1.1" / "HTTP", from what the proxy negotiated for this URL. */
  private securityLabel(url: string): string | null {
    if (/^http:/i.test(url)) return 'HTTP';
    if (!/^https:/i.test(url)) return null;
    return tlsLabel(this.s.diagnostics.getForUrl(url)?.protocol);
  }

  private kindOf(t: Tab): ViewKind {
    const { kind } = t.entries[t.index]!;
    return kind === 'router' ? t.state : kind;
  }

  private active(): Tab | undefined {
    return this.tabs.find((t) => t.id === this.activeId);
  }

  private routerContents(t: Tab | undefined): WebContents | undefined {
    const wc = t?.pdf ? undefined : t?.view?.webContents;
    return wc && !wc.isDestroyed() ? wc : undefined;
  }

  /** test hook / security hooks: the router view of the active tab */
  activeRouterContents(): WebContents | undefined {
    return this.routerContents(this.active());
  }

  /** What the visible tab shows (drives the reachability polling). */
  visiblePage(): InternalPage | null {
    if (this.window.isDestroyed() || this.window.isMinimized()) return null;
    const t = this.active();
    const entry = t?.entries[t.index];
    return entry?.kind === 'internal' ? entry.page : null;
  }

  /** Is a tab other than `except` showing (or opening) this address? */
  showsIp(ip: string, except: object): boolean {
    return this.tabs.some((t) => t !== except && t.entries.some((e) => e.kind === 'router') && parseTarget(t.url)?.host === ip);
  }

  // ---------------------------------------------------------------- tabs

  private addTab(entry: Entry, preset: Pick<Tab, 'view' | 'pdf'> = {}): Tab {
    const tab: Tab = {
      id: `t${nextTab++}`,
      owner: this,
      entries: [entry],
      index: 0,
      state: 'loading',
      routerId: null,
      name: '',
      url: '',
      seq: 0,
      progress: null,
      error: null,
      banner: null,
      tls: null,
      ...preset,
    };
    this.tabs.push(tab);
    this.activate(tab.id);
    return tab;
  }

  newTab(page: InternalPage = 'start', section?: SettingsSection): Tab | undefined {
    if (this.tabs.length >= MAX_TABS) {
      this.toast({ tone: 'bad', text: this.m().tooManyTabs });
      return undefined;
    }
    return this.addTab({ kind: 'internal', page, ...(section ? { section } : {}) });
  }

  activate(id: string): void {
    const tab = this.tabs.find((t) => t.id === id);
    if (!tab) return;
    if (id !== this.activeId) this.overlay?.dismiss();
    this.activeId = id;
    tab.activated?.();
    this.refresh();
    this.focusContent(null);
  }

  closeTab(id: string): void {
    const i = this.tabs.findIndex((t) => t.id === id);
    if (i < 0) return;
    if (this.tabs.length === 1) return this.window.close();
    const [tab] = this.tabs.splice(i, 1);
    if (id === this.activeId) this.overlay.dismiss();
    this.destroyTab(tab!);
    if (id === this.activeId) this.activate(this.tabs[Math.min(i, this.tabs.length - 1)]!.id);
    else this.pushTabs();
  }

  private destroyTab(tab: Tab): void {
    this.cancelOpen(tab);
    this.host.notifyPreviewSourceClosed(tab);
    this.dropView(tab);
  }

  /** Destroys the tab's view; of a print preview, the temporary file goes with it. */
  private dropView(tab: Tab): void {
    if (tab.view) {
      if (tab.pdf) this.host.unregisterPreview(tab.view.webContents);
      this.attached = this.attached.filter((v) => v !== tab.view);
      this.s.compat.destroyView(this.window, tab.view);
      tab.view = undefined;
      tab.viewReady = undefined;
    }
    if (tab.pdf) {
      removePreview(tab.pdf.dir);
      tab.pdf = undefined;
    }
  }

  get tabCount(): number {
    return this.tabs.length;
  }

  /** Reorders the strip (drag and drop within this window). */
  moveTab(id: string, index: number): void {
    const from = this.tabs.findIndex((t) => t.id === id);
    if (from < 0) return;
    const [tab] = this.tabs.splice(from, 1);
    this.tabs.splice(Math.max(0, Math.min(index, this.tabs.length)), 0, tab!);
    this.pushTabs();
  }

  /** May this tab leave the window now? A dialog or the sign-in question over it keeps it here. */
  canRelease(id: string): boolean {
    const kind = this.overlay.kind;
    return this.tabs.some((t) => t.id === id) && !(id === this.activeId && (kind === 'confirmSignIn' || kind === 'routerDialog'));
  }

  /**
   * Takes a tab out of this window without destroying anything. `attached`: its router view is still in
   * this window and has to be moved by the caller (compat.moveView).
   */
  releaseTab(id: string, to: AppWindow): { tab: Tab; attached: boolean } | undefined {
    if (!this.canRelease(id)) return undefined;
    const i = this.tabs.findIndex((t) => t.id === id);
    const tab = this.tabs[i]!;
    const wasActive = id === this.activeId;
    if (wasActive) this.overlay.dismiss(); // menus and the find bar belong to this window
    const wc = this.routerContents(tab);
    wc?.stopFindInPage('clearSelection');
    if (wc && this.focusBefore === wc) this.focusBefore = null;
    const attached = !!tab.view && this.attached.includes(tab.view);
    this.attached = this.attached.filter((v) => v !== tab.view);
    this.tabs.splice(i, 1);
    tab.owner = to;
    if (wasActive) {
      this.activeId = '';
      const next = this.tabs[Math.min(i, this.tabs.length - 1)];
      if (next) this.activate(next.id);
    } else this.pushTabs();
    this.diagnosticsChanged();
    return { tab, attached };
  }

  /** The other half of releaseTab: the tab joins this window and is shown. */
  adoptTab(tab: Tab, index: number, viewAttached: boolean): void {
    tab.owner = this;
    this.tabs.splice(Math.max(0, Math.min(index, this.tabs.length)), 0, tab);
    if (viewAttached && tab.view) this.attached = [...this.attached, tab.view];
    this.activate(tab.id);
    this.applyZoom(this.routerContents(tab));
    this.diagnosticsChanged();
  }

  /** Where a router page sits in this window (a view is moved straight to its place). */
  routerBounds(): Rect {
    const { width, height } = this.window.getContentBounds();
    return viewBounds({ width, height }, chromeHeight(true)).content;
  }

  private cycleTab(step: 1 | -1): void {
    const i = this.tabs.findIndex((t) => t.id === this.activeId);
    this.activate(this.tabs[(i + step + this.tabs.length) % this.tabs.length]!.id);
  }

  private selectTab(index: number): void {
    const tab = this.tabs[index];
    if (tab && tab.id !== this.activeId) this.activate(tab.id);
  }

  private selectLastTab(): void {
    const tab = this.tabs.at(-1);
    if (tab && tab.id !== this.activeId) this.activate(tab.id);
  }

  private shiftTab(step: -1 | 1): void {
    const from = this.tabs.findIndex((t) => t.id === this.activeId);
    const to = from + step;
    if (from < 0 || to < 0 || to >= this.tabs.length) return;
    this.moveTab(this.activeId, to);
  }

  // ---------------------------------------------------------------- navigation

  private pushEntry(tab: Tab, entry: Entry): void {
    tab.entries = [...tab.entries.slice(0, tab.index + 1), entry].slice(-MAX_ENTRIES);
    tab.index = tab.entries.length - 1;
  }

  /** Stops an open in progress; the loading entry goes away with it. */
  private cancelOpen(tab: Tab): void {
    tab.seq++;
    tab.session?.cancel();
    const waiting = tab.activated;
    tab.activated = undefined;
    waiting?.(); // a sign-in question waiting for this tab sees the new seq and gives up
    tab.pending = undefined;
  }

  private abandonLoading(tab: Tab): void {
    if (this.kindOf(tab) !== 'loading') return;
    this.cancelOpen(tab);
    this.routerContents(tab)?.stop();
    tab.entries.splice(tab.index, 1);
    tab.index = Math.max(0, tab.index - 1);
    if (!tab.entries.length) {
      tab.entries = [{ kind: 'internal', page: 'start' }];
      tab.index = 0;
    }
  }

  showPage(page: InternalPage, target: OpenTarget = 'current', section?: SettingsSection): void {
    if (target === 'newWindow') return this.host.createWindow({ page, section });
    this.overlay.dismiss();
    if (target === 'newTab') return void this.newTab(page, section);
    const tab = this.active();
    if (!tab) return;
    this.abandonLoading(tab);
    const entry = tab.entries[tab.index]!;
    const next: Entry = { kind: 'internal', page, ...(section ? { section } : {}) };
    if (entry.kind === 'internal' && entry.page === page) tab.entries[tab.index] = next;
    else this.pushEntry(tab, next);
    this.refresh();
    this.focusContent(null);
  }

  home(): void {
    this.showPage('start');
  }

  back(): void {
    const tab = this.active();
    if (!tab) return;
    const wc = this.routerContents(tab);
    if (this.kindOf(tab) === 'router' && wc) {
      const history = this.s.compat.history(wc);
      if (history.canGoBack()) return history.goBack();
    }
    if (this.kindOf(tab) === 'loading') this.abandonLoading(tab);
    else if (tab.index > 0) tab.index--;
    else return;
    this.refresh();
  }

  forward(): void {
    const tab = this.active();
    if (!tab) return;
    const wc = this.routerContents(tab);
    if (this.kindOf(tab) === 'router' && wc) {
      const history = this.s.compat.history(wc);
      if (history.canGoForward()) return history.goForward();
    }
    if (tab.index >= tab.entries.length - 1) return;
    tab.index++;
    this.refresh();
  }

  reload(): void {
    const tab = this.active();
    if (!tab) return;
    const kind = this.kindOf(tab);
    // a reload never signs in again; only "Try again" on the error screen is a new open action
    if (kind === 'router') this.routerContents(tab)?.reload();
    else if (kind === 'error' && tab.spec) this.open(tab, tab.spec);
  }

  navigate(request: OpenRequest, target: OpenTarget = 'current'): void {
    if (target === 'newWindow') return this.host.createWindow(request);
    this.overlay.dismiss();
    const tab = target === 'newTab' ? this.newTab() : this.active();
    if (tab) this.open(tab, request);
  }

  useFoundIp(routerId: string, ip: string): void {
    if (!this.s.routers.updateIp(routerId, ip)) return this.toast({ tone: 'bad', text: this.m().cannotSaveAddress });
    this.navigate({ routerId });
  }

  // ---------------------------------------------------------------- the open pipeline

  private open(tab: Tab, request: OpenRequest): void {
    this.cancelOpen(tab);
    const seq = tab.seq;
    let record: RouterRecord | undefined;
    if (request.routerId) {
      record = this.s.routers.get(request.routerId);
      if (!record) return this.toast({ tone: 'bad', text: this.m().routerNoLongerSaved });
    }
    const input = (record ? record.ip : (request.input ?? '')).trim();
    if (!input) return;
    const target = parseTarget(input);
    if (!record && target) {
      // a typed address that belongs to exactly one saved router IS that router
      const same = this.s.routers.byIp(target.host);
      if (same.length === 1) record = same[0];
    }

    // a preview tab that is used for a router drops its PDF: that view must never load a router
    if (tab.pdf) this.dropView(tab);
    else this.host.notifyPreviewSourceClosed(tab);

    // the new open replaces an earlier router entry of this tab (one router view per tab)
    const before = tab.entries.slice(0, tab.index + 1).filter((e) => e.kind === 'internal');
    tab.entries = [...before, { kind: 'router' } as Entry].slice(-MAX_ENTRIES);
    tab.index = tab.entries.length - 1;
    tab.spec = record && request.routerId ? { routerId: record.id } : { input };
    tab.routerId = record?.id ?? null;
    tab.name = record?.name ?? target?.host ?? input.slice(0, 60);
    tab.url = target?.url.href ?? input;
    tab.state = 'loading';
    tab.progress = null;
    tab.error = null;
    tab.banner = null;
    tab.tls = null;
    tab.session = undefined;

    this.routerContents(tab)?.stop(); // whatever the view was still loading is not part of this open
    if (!target) return void this.showInvalid(tab, seq, input);

    const router = { id: record?.id ?? null, name: tab.name, ip: record?.ip ?? target.host, icon: record?.icon ?? null };
    const session = record?.secret ? this.createSession(tab, seq, record, target) : undefined;
    tab.session = session;
    this.refresh();
    void this.runPipeline(tab, seq, target, router, record, session);
  }

  private async showInvalid(tab: Tab, seq: number, input: string): Promise<void> {
    const network = await this.s.network();
    if (seq !== tab.seq || tab.owner.disposed) return;
    tab.state = 'error';
    tab.error = {
      tabId: tab.id,
      router: { id: null, name: input.slice(0, 60), ip: input.slice(0, 60), icon: null },
      code: 'invalid-address',
      waitedSeconds: 0,
      network,
      technical: { error: 'That is not a router address', portsTried: [], tlsAttempts: [] },
    };
    tab.owner.refresh();
  }

  private async runPipeline(
    tab: Tab,
    seq: number,
    target: Target,
    router: { id: string | null; name: string; ip: string; icon: string | null },
    record: RouterRecord | undefined,
    session: SignInSession | undefined,
  ): Promise<void> {
    const s = this.s;
    const stale = () => tab.owner.disposed || seq !== tab.seq;
    try {
      // a fresh open of a saved router must be challenged again, so the certificate check runs again
      if (session && !this.host.ipInUse(target.host, tab)) await s.routerSession.clearAuthCache();
      if (stale()) return;
      const ready = await this.ensureRouterView(tab);
      if (!ready || stale()) return;
      tab.owner.layout();
      const result = await runOpen(
        {
          tabId: tab.id,
          target,
          router,
          ...(session ? { signInUser: record!.user } : {}),
          ...(record?.binding ? { binding: record.binding } : {}),
        },
        {
          scope: (host) => resolveScope(host, { testMode: s.testMode, resolver: s.resolver }),
          portsFor: s.portsFor,
          probeTls: async (ip, port, hostname) => {
            const info = await this.probeTls(ip, port, hostname);
            if (!stale()) tab.tls = tlsLabel(info.protocol);
            return info;
          },
          tlsForUrl: (url) => this.securityLabel(url),
          security: () => s.settings.get().security,
          network: s.network,
          load: (url) => this.load(tab, url),
          signIn: () => this.signIn(tab, session),
          settled: () => this.settled(tab),
          progress: (p) => {
            if (stale()) return;
            tab.progress = p;
            const win = tab.owner;
            win.pushTabs();
            if (tab.id === win.activeId && win.kindOf(tab) === 'loading') win.emit('screen.onProgress', p);
          },
          cancelled: stale,
          lang: this.lang(),
          stageFloorMs: s.test.stageFloorMs,
        },
      );
      if (stale() || result.kind === 'cancelled') return;
      if (result.kind === 'error') {
        session?.cancel();
        this.routerContents(tab)?.stop();
        s.log(`open failed: ${result.error.code} ${result.error.technical.error}`);
        tab.state = 'error';
        tab.error = result.error;
        tab.progress = null;
      } else {
        tab.state = 'router';
        tab.url = result.url;
        tab.progress = null;
        tab.banner = {
          tabId: tab.id,
          tls: result.tls,
          signedInAutomatically: !!session?.signedIn,
          user: session?.signedIn ? session.router.user : null,
        };
        const wc = this.routerContents(tab);
        // "back" from the router page goes to the screen it was opened from, not through the login flow
        if (wc) this.clearHistory(wc);
        s.settings.addRecent(recentAddress(target));
      }
      const win = tab.owner;
      if (tab.id === win.activeId) {
        win.refresh();
        if (!win.overlayShown) win.focusContent(null);
      } else win.pushTabs();
    } catch (e) {
      s.log(`open crashed: ${(e as Error).stack ?? e}`);
    }
  }

  private clearHistory(wc: WebContents): void {
    const nh = (wc as unknown as { navigationHistory?: { clear?: () => void } }).navigationHistory;
    if (nh?.clear) nh.clear();
    else (wc as unknown as { clearHistory?: () => void }).clearHistory?.();
  }

  private async probeTls(ip: string, port: number, hostname: string): Promise<UpstreamInfo> {
    const security = this.s.settings.get().security;
    try {
      const r = await connectWithLadder(
        { ip, port, hostname },
        {
          ...(security.allowLegacyTls ? {} : { minVersion: 'TLSv1.2' as const }),
          ...(security.acceptOldCerts ? {} : { requireValidCert: true }),
        },
      );
      r.socket.on('error', () => {});
      r.socket.destroy();
      this.s.diagnostics.recordUpstream(hostname, port, ip, r.info);
      return r.info;
    } catch (e) {
      this.s.diagnostics.recordFailure(hostname, port, ip, (e as Error).message, e instanceof LadderError ? e.attempts : []);
      throw e;
    }
  }

  private ensureRouterView(tab: Tab): Promise<boolean> {
    if (this.routerContents(tab) && tab.viewReady) return tab.viewReady;
    const s = this.s;
    const view = s.compat.createView({
      session: s.sessions.router,
      contextIsolation: true,
      sandbox: true,
      nodeIntegration: false,
      webSecurity: true,
      spellcheck: false,
    });
    tab.view = view;
    const wc = view.webContents;
    // no preload and no IPC: shims arrive over the DevTools protocol (see shim-injector.ts)
    const injector = s.injectShims(wc);
    const blank = wc.loadURL('about:blank');
    this.wireRouterEvents(tab, wc);
    tab.viewReady = Promise.all([blank, injector.ready]).then(
      () => !wc.isDestroyed() && tab.owner.separatedFrom(wc, 'router view'),
      (e) => {
        s.log(`router view failed to start: ${(e as Error).message}`);
        return false;
      },
    );
    return tab.viewReady;
  }

  /**
   * The router renderer must not be this window's UI renderer. A window a tab was just torn off into may
   * not have started its UI renderer yet: what does not exist cannot be shared, and later navigations check.
   */
  private separatedFrom(router: WebContents, where: string): boolean {
    const ui = this.disposed || this.chrome.webContents.isDestroyed() ? 0 : this.chrome.webContents.getOSProcessId();
    return !ui || this.s.checkSeparation(ui, router.getOSProcessId(), where);
  }

  /** Listeners live as long as the view, which may change windows: each one asks `tab.owner`. */
  private wireRouterEvents(tab: Tab, wc: WebContents): void {
    const changed = () => tab.owner.pushTabs();
    const navigated = (url: string) => {
      if (!/^https?:/i.test(url)) return;
      const win = tab.owner;
      if (tab.state === 'router') {
        tab.url = url;
        const label = win.securityLabel(url);
        if (tab.banner && label && tab.banner.tls !== label) {
          tab.banner = { ...tab.banner, tls: label };
          if (tab.id === win.activeId) win.emit('screen.onBanner', win.screenState().banner);
        }
      }
      win.pushTabs();
    };
    wc.on('did-start-loading', changed);
    wc.on('did-stop-loading', changed);
    wc.on('page-title-updated', changed);
    wc.on('did-navigate', (_e: Event, url: string) => {
      this.applyZoom(wc);
      navigated(url);
      if (/^https?:/i.test(url)) tab.owner.separatedFrom(wc, 'after navigation');
    });
    wc.on('dom-ready', () => this.applyZoom(wc));
    this.zoomOnWheel(wc, () => tab.owner);
    styleRouterScrollbars(wc, this.s.log);
    wc.on('did-navigate-in-page', (_e: Event, url: string, isMainFrame: boolean) => {
      if (isMainFrame) navigated(url);
    });
    wc.on('found-in-page', (_e: Event, r: { activeMatchOrdinal: number; matches: number }) => {
      const win = tab.owner;
      if (win.overlay.kind !== 'find' || tab.id !== win.activeId) return;
      win.setFindResult({ query: win.findText, activeMatch: r.activeMatchOrdinal, matches: r.matches });
    });
    wc.on('before-input-event', (e: Event, input: Input) => tab.owner.onKey(e, input, wc));
  }

  /**
   * The app's own screens (the page view) follow the same zoom as router pages; the chrome and overlay views
   * never do. Chromium keys the zoom of a file: URL by the whole URL, so zooming page.html leaves them alone.
   */
  private wireZoom(page: WebContents): void {
    page.on('dom-ready', () => this.applyZoom(page));
    this.zoomOnWheel(page, () => this);
  }

  /**
   * Ctrl + mouse wheel: Electron only reports it, the page does not zoom by itself. One notch is reported
   * twice, so a repeat right away is the same notch.
   */
  private zoomOnWheel(wc: WebContents, owner: () => AppWindow): void {
    let wheelAt = 0;
    wc.on('zoom-changed', (_e: Event, direction: string) => {
      const now = Date.now();
      if (now - wheelAt < WHEEL_REPEAT_MS) return;
      wheelAt = now;
      owner().zoom(direction === 'in' ? 1 : -1, 'input');
    });
  }

  /** One app-wide zoom for router pages and the app's screens. Needs no window: it is only the settings value. */
  private applyZoom(wc: WebContents | undefined): void {
    if (wc && !wc.isDestroyed()) wc.setZoomFactor(this.s.settings.get().zoomPercent / 100);
  }

  private load(tab: Tab, url: string): Promise<LoadResult> {
    const wc = this.routerContents(tab);
    if (!wc) return Promise.resolve({ ok: false, url, error: 'no router view' });
    return new Promise<LoadResult>((resolve) => {
      let reason: string | undefined;
      let timer: ReturnType<typeof setTimeout> | undefined;
      let done = false;
      let committed = false; // a "finished" left over from the previous document must not count
      const finish = (r: LoadResult) => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        tab.pending = undefined;
        if (!wc.isDestroyed()) {
          wc.removeListener('did-navigate', onCommit);
          wc.removeListener('did-finish-load', onFinish);
          wc.removeListener('did-fail-load', onFail);
          wc.removeListener('render-process-gone', onGone);
        }
        resolve(r);
      };
      const fail = (error: string, failedUrl: string, code?: OpenErrorCode) => {
        const d = this.s.diagnostics.getForUrl(failedUrl);
        let detail = d?.error ? `${error} (${d.error})` : error;
        if (d?.error && !this.s.settings.get().security.allowLegacyTls) detail = `Legacy TLS is turned off in Settings. ${detail}`;
        finish({ ok: false, url: failedUrl, error: detail, code: code ?? codeForNetError(error, !!d?.error) });
      };
      const onCommit = () => (committed = true);
      const onFinish = () => {
        if (!committed) return;
        if (reason) return failByProxy(wc.getURL());
        finish({ ok: true, url: wc.getURL() });
      };
      // our proxy's own refusals arrive as small error responses (Chromium may also call those a failed load)
      const failByProxy = (failedUrl: string) => fail(`Router Page proxy: ${reason}`, failedUrl, codeForProxyReason(reason!));
      const onFail = (_e: Event, code: number, desc: string, failedUrl: string, isMainFrame: boolean) => {
        if (!isMainFrame || code === -3 /* ERR_ABORTED: replaced by another navigation */) return;
        if (reason) return failByProxy(failedUrl || url);
        fail(netErrorText(code, desc), failedUrl || url);
      };
      const onGone = () => finish({ ok: false, url, error: 'the page process stopped' });
      const arm = () => {
        clearTimeout(timer);
        timer = setTimeout(() => fail('ERR_TIMED_OUT', url, 'timeout'), LOAD_TIMEOUT_MS);
      };
      tab.pending = {
        fail: (code, error) => fail(error, url, code),
        proxyReason: (r) => (reason = r),
        pause: () => clearTimeout(timer),
        resume: arm,
      };
      wc.on('did-navigate', onCommit);
      wc.on('did-finish-load', onFinish);
      wc.on('did-fail-load', onFail);
      wc.on('render-process-gone', onGone);
      arm();
      void wc.loadURL(url).catch(() => {
        /* did-fail-load reports it */
      });
    });
  }

  private async settled(tab: Tab): Promise<LoadResult> {
    const wc = this.routerContents(tab);
    if (!wc) return { ok: false, url: tab.url, error: 'no router view' };
    const until = Date.now() + SETTLE_TIMEOUT_MS;
    while (!wc.isDestroyed() && wc.isLoading() && Date.now() < until) await new Promise((r) => setTimeout(r, 100));
    return { ok: !wc.isDestroyed(), url: wc.isDestroyed() ? tab.url : wc.getURL() };
  }

  // ---------------------------------------------------------------- sign-in

  private createSession(tab: Tab, seq: number, record: RouterRecord, target: Target): SignInSession {
    const s = this.s;
    return new SignInSession(
      { id: record.id, name: record.name, ip: target.host, user: record.user },
      {
        store: s.routers,
        askBeforeSavedSignIn: () => s.settings.get().security.askBeforeSavedSignIn,
        certSha256: (ip, port) => {
          const d = s.diagnostics.get(ip, port);
          return d && !d.error ? d.certSha256 : undefined;
        },
        network: async () => {
          const n = await s.network();
          return { subnet: n.subnet, gateway: n.gateway };
        },
        mac: s.mac,
        onUnsupported: () => {
          if (seq === tab.seq && !tab.owner.disposed) tab.owner.toast({ tone: 'bad', text: tab.owner.m().signInUnsupported });
        },
        onCaptcha: () => {
          if (seq === tab.seq && !tab.owner.disposed) tab.owner.toast({ tone: 'bad', text: tab.owner.m().signInCaptcha });
        },
        onBusy: () => {
          if (seq === tab.seq && !tab.owner.disposed) tab.owner.toast({ tone: 'bad', text: tab.owner.m().signInBusy });
        },
        models: s.signInModels,
        confirm: (request) => tab.owner.confirmSignIn(tab, seq, request),
        pin:(ip, port, sha) => s.proxy.pin(ip, port, sha),
        onResult: (outcome, why) => tab.owner.signInResult(tab, seq, outcome, why),
        log: s.log,
      },
    );
  }

  private async signIn(tab: Tab, session: SignInSession | undefined): Promise<boolean> {
    if (!session) return true;
    const wc = this.routerContents(tab);
    if (!wc) return true;
    if (!session.attempted) await session.runForm(electronLoginPage(wc));
    // an HTTP 401 answer is still being verified
    if (session.attempted && !session.outcome) await session.done;
    return session.outcome !== 'failed';
  }

  private async confirmSignIn(tab: Tab, seq: number, request: ConfirmRequest): Promise<SignInAnswer> {
    tab.pending?.pause();
    try {
      // the question is shown over ITS tab only: wait until the user is looking at it (in whichever window)
      while (tab.id !== tab.owner.activeId && seq === tab.seq && !tab.owner.disposed) {
        await new Promise<void>((resolve) => (tab.activated = resolve));
      }
      if (seq !== tab.seq || tab.owner.disposed) return 'deny';
      return await tab.owner.overlay.confirm(request);
    } finally {
      tab.pending?.resume();
    }
  }

  private signInResult(tab: Tab, seq: number, outcome: SignInOutcome, why?: string): void {
    if (seq !== tab.seq || this.disposed) return;
    if (outcome === 'success' && tab.banner) {
      tab.banner = { ...tab.banner, signedInAutomatically: true, user: tab.session?.router.user ?? null };
      if (tab.id === this.activeId) this.emit('screen.onBanner', this.screenState().banner);
    } else if (outcome === 'failed') {
      this.toast({ tone: 'bad', text: this.m().signInFailed });
    } else if (outcome === 'uncertain') {
      this.toast({ tone: 'bad', text: this.m().signInUncertain });
    } else if (outcome === 'skipped' && why !== 'no saved sign-in') {
      this.toast({ tone: 'bad', text: this.m().signInNotUsed });
    }
  }

  // ---------------------------------------------------------------- hooks from the router session

  private tabForContents(webContentsId: number | undefined): Tab | undefined {
    if (webContentsId === undefined) return undefined;
    return this.tabs.find((t) => this.routerContents(t)?.id === webContentsId);
  }

  ownsRouterContents(webContentsId: number): boolean {
    return !!this.tabForContents(webContentsId);
  }

  /** HTTP Basic/Digest for a tab opened for a saved router; null = do not answer. */
  answerAuth(webContentsId: number, url: string, challenge: AuthChallenge): Promise<{ username: string; password: string } | null> {
    const tab = this.tabForContents(webContentsId);
    return tab?.session ? tab.session.answerAuth(url, challenge) : Promise.resolve(null);
  }

  onRouterResponse(webContentsId: number, url: string, status: number, resourceType: string, proxyReason: string | undefined): void {
    const tab = this.tabForContents(webContentsId);
    if (!tab) return;
    if (proxyReason && resourceType === 'mainFrame') tab.pending?.proxyReason(proxyReason);
    tab.session?.onResponse(url, status);
  }

  onBlockedNavigation(webContentsId: number | undefined, url: string, decision: NavigationDecision): void {
    const tab = this.tabForContents(webContentsId);
    if (tab && this.kindOf(tab) === 'loading') {
      return tab.pending?.fail(decision.action === 'external' ? 'blocked-public' : 'invalid-address', 'ERR_BLOCKED_BY_CLIENT');
    }
    if (decision.action === 'external') void confirmOpenExternal(this.window, url, this.lang());
  }

  // ---------------------------------------------------------------- overlay

  openOverlay(request: OverlayRequest): void {
    if (request.kind === 'toast' || request.kind === 'confirmSignIn') return;
    if (request.kind === 'find') return this.findOpen();
    if ((request.kind === 'routerMenu' || request.kind === 'routerDialog') && request.routerId && !this.s.routers.get(request.routerId)) return;
    this.overlay.open(request);
  }

  toast(toast: Toast): void {
    this.overlay.toast(toast);
  }

  // ---------------------------------------------------------------- find

  findOpen(): void {
    const tab = this.active();
    if (!tab || this.kindOf(tab) !== 'router') return;
    this.overlay.open({ kind: 'find' });
  }

  findQuery(text: string): void {
    const wc = this.routerContents(this.active());
    if (!wc || this.overlay.kind !== 'find') return;
    this.findText = text;
    if (!text) {
      wc.stopFindInPage('clearSelection');
      this.setFindResult(NO_FIND);
      return;
    }
    wc.findInPage(text, { findNext: true }); // true = a new search session
  }

  findStep(forward: boolean): void {
    const wc = this.routerContents(this.active());
    if (wc && this.findText && this.overlay.kind === 'find') wc.findInPage(this.findText, { forward, findNext: false });
  }

  findClose(): void {
    if (this.overlay.kind === 'find') this.overlay.close();
  }

  private setFindResult(result: FindResult): void {
    this.findResult = result;
    this.emit('find.onResult', result);
  }

  // ---------------------------------------------------------------- diagnostics

  async diagnosticsInfo(): Promise<DiagnosticsInfo> {
    const tab = this.active();
    const info = tab ? this.tabInfo(tab) : undefined;
    const address = info && info.view !== 'internal' && info.view !== 'pdf' ? info.address : null;
    const d: HostDiagnostics | undefined = address ? this.s.diagnostics.getForUrl(address) : undefined;
    const app = this.s.appInfo();
    return {
      tabId: tab?.id ?? '',
      address,
      connection: d
        ? {
            mode: d.mode === 'public-tunnel' ? 'raw-tunnel' : d.mode,
            tlsVersion: tlsLabel(d.protocol),
            cipher: d.cipher ?? null,
            rung: d.rung ?? null,
            certProblems: [...d.certProblems],
            certSubject: d.peerSubject ?? null,
            certValidTo: d.peerValidTo?.replace(/^(\d{4}-\d\d-\d\d)T.*$/, '$1') ?? null,
            handshakeMs: d.handshakeMs ?? null,
          }
        : null,
      network: await this.s.network(),
      app: {
        version: app.version,
        channel: app.channel,
        installKind: app.installKind,
        lowResource: app.lowResource,
        hardwareAcceleration: this.s.tuning.hardwareAcceleration,
      },
    };
  }

  diagnosticsChanged(): void {
    this.syncBannerTls();
    if (this.overlay.kind !== 'diagnostics' || this.diagnosticsTimer) return;
    this.diagnosticsTimer = setTimeout(() => {
      this.diagnosticsTimer = undefined;
      void this.diagnosticsInfo().then((d) => this.emit('diagnostics.onChange', d));
    }, 200);
  }

  private syncBannerTls(): void {
    if (this.disposed) return;
    let changed = false;
    for (const tab of this.tabs) {
      if (tab.state !== 'router' || !tab.banner) continue;
      const label = this.securityLabel(tab.url);
      if (label && tab.banner.tls !== label) {
        tab.banner = { ...tab.banner, tls: label };
        if (tab.id === this.activeId) this.emit('screen.onBanner', this.screenState().banner);
        changed = true;
      }
    }
    if (changed) this.pushTabs();
  }

  async copyReport(): Promise<void> {
    const info = await this.diagnosticsInfo();
    const d = info.address ? this.s.diagnostics.getForUrl(info.address) : undefined;
    clipboard.writeText(
      buildReport(info, {
        electron: process.versions.electron ?? '',
        chromium: process.versions.chrome ?? '',
        os: `${os.type()} ${os.release()} ${process.arch}`,
        updater: formatUpdaterDiagnostics(this.s.updater.getState()),
        attempts: d?.attempts.map((a) => `rung ${a.rung} ${RUNGS[a.rung].label}: ${a.ok ? 'ok' : a.error} (${a.ms} ms)`),
        error: d?.error ?? this.screenState().error?.technical.error,
        note: d?.note,
      }),
    );
  }

  // ---------------------------------------------------------------- browser actions

  /**
   * Zooms router pages and the app's own screens. The menu shows the value itself, so only the keyboard and
   * the wheel say it in a toast.
   */
  zoom(delta: -1 | 0 | 1, source: 'menu' | 'input' = 'menu'): void {
    const current = this.s.settings.get().zoomPercent;
    const { zoomPercent } = this.s.settings.apply({ zoomPercent: delta === 0 ? 100 : current + delta * 10 });
    const open = this.overlay.kind;
    // never queue it behind a dialog or find; the open menu already shows the value
    if (source === 'input' && (open === null || open === 'toast')) this.toast({ tone: 'ok', text: this.m().zoomToast(zoomPercent) });
  }

  fullscreen(): void {
    this.overlay.dismiss(); // the menu would hide the change
    this.window.setFullScreen(!this.window.isFullScreen());
  }

  /** "Print…" / Ctrl+P: a preview of the router page as a PDF, in its own tab (both Modern and Legacy). */
  print(): void {
    const tab = this.active();
    const kind = tab && this.kindOf(tab);
    const m = this.m();
    this.overlay.dismiss(); // first: a toast waits behind an open menu
    if (kind === 'pdf') return this.toast({ tone: 'ok', text: m.printUsePreviewBtn });
    const wc = kind === 'router' ? this.routerContents(tab) : undefined;
    if (!tab || !wc) return this.toast({ tone: 'bad', text: m.printOpenRouterFirst });
    if (this.tabs.length >= MAX_TABS) return this.toast({ tone: 'bad', text: m.tooManyTabs });
    if (this.rendering) return;
    void this.preview(tab, wc);
  }

  /** Renders the page and opens the preview tab. When that cannot be done, the system dialog still can. */
  private async preview(tab: Tab, wc: WebContents): Promise<void> {
    this.rendering = true;
    const seq = tab.seq;
    const gone = () => tab.owner.disposed || seq !== tab.seq || wc.isDestroyed() || !tab.owner.tabs.includes(tab);
    try {
      this.toast({ tone: 'ok', text: this.m().printPreparing });
      const wide = await isWide(wc);
      if (gone()) return;
      const options = defaultPrintOptions(paperFor(app.getLocaleCountryCode()), wide);
      const data = await renderPdf(wc, options, this.s.compat.caps.pdfMarginsInInches);
      if (gone()) return;
      const file = writePreview(app.getPath('temp'), tab.name, data);
      await tab.owner.openPreview({
        ...file,
        title: tab.name || this.m().routerPageFallback,
        options,
        sourceTab: tab,
        sourceSeq: seq,
        rendering: false,
      });
    } catch (e) {
      this.s.log(`print preview failed: ${(e as Error).message}`);
      if (!gone()) tab.owner.printWithDialog(wc);
    } finally {
      this.rendering = false;
    }
  }

  /**
   * A tab showing the PDF rendered onto canvases by our bundled PDF.js viewer. The view runs in the
   * isolated `preview` session (no network, no router cookies, no `window.rp`), with only the narrow
   * `ui-preview.js` preload for fetching the PDF bytes, changing print options, saving, and printing.
   */
  private async openPreview(pdf: PreviewState): Promise<void> {
    if (this.tabs.length >= MAX_TABS) {
      removePreview(pdf.dir);
      return this.toast({ tone: 'bad', text: this.m().tooManyTabs });
    }
    const s = this.s;
    let view: CompatView;
    try {
      view = s.compat.createView({
        session: s.sessions.preview,
        preload: path.join(s.preloadDir, 'ui-preview.js'),
        contextIsolation: true,
        sandbox: true,
        nodeIntegration: false,
        webSecurity: true,
        spellcheck: false,
        plugins: false,
      });
    } catch (e) {
      removePreview(pdf.dir);
      throw e;
    }
    const wc = view.webContents;
    const url = pathToFileURL(path.join(s.uiDir, 'print-preview.html')).href;
    wc.on('will-navigate', (e: Event) => e.preventDefault());
    wc.setWindowOpenHandler(() => ({ action: 'deny' }));
    s.compat.setViewBackground(view, backgroundFor(s.settings.get()));

    const tab = this.addTab({ kind: 'pdf' }, { view, pdf });
    this.host.registerPreview(wc, tab, url);
    // the preview tab is open: clear the "Preparing…" toast if it is still up
    if (this.overlay.kind === 'toast') this.overlay.close();
    wc.on('before-input-event', (e: Event, input: Input) => {
      const shortcut = matchShortcut(input);
      if (!shortcut || !VIEWER_SHORTCUTS.includes(shortcut)) tab.owner.onKey(e, input, wc);
    });
    await wc.loadURL(url).catch((e: Error) => s.log(`print preview did not load: ${e.message}`));
  }

  /** Returns the live router WebContents for a preview tab if the source tab is still on the same page. */
  private livePreviewSource(pdf: PreviewState): WebContents | undefined {
    const src = pdf.sourceTab;
    if (!src || src.owner.disposed || src.seq !== pdf.sourceSeq || !src.owner.tabs.includes(src)) return undefined;
    return src.owner.routerContents(src);
  }

  /** IPC: initial PDF bytes + metadata for a print preview tab. */
  previewGetData(tab: Tab): PreviewPayload {
    const pdf = tab.pdf;
    if (!pdf) throw new Error('preview tab has no PDF');
    const buf = fs.readFileSync(pdf.file);
    return {
      pdfBytes: new Uint8Array(buf.buffer, buf.byteOffset, buf.byteLength),
      title: pdf.title,
      filename: path.basename(pdf.file),
      options: { ...pdf.options },
      theme: this.previewTheme(),
      canRerender: !!this.livePreviewSource(pdf),
    };
  }

  /** IPC: re-renders the preview PDF with updated options from the preview sidebar. */
  async previewUpdateOptions(tab: Tab, rawOptions: unknown): Promise<PreviewUpdateResult> {
    const lang = this.lang();
    const m = mainStrings(lang);
    const pdf = tab.pdf;
    if (!pdf) return { ok: false, error: m.previewNotOpen };
    const next = sanitizePrintOptions(rawOptions, pdf.options);
    const parsed = parsePageRanges(next.pageRanges, undefined, lang);
    if (!parsed.ok) return { ok: false, error: parsed.error };
    const normalized: PrintOptions = { ...next, pageRanges: parsed.normalized };

    const sourceWc = this.livePreviewSource(pdf);
    if (!sourceWc) {
      pdf.sourceTab = undefined;
      return { ok: false, error: m.previewSourceClosed, sourceClosed: true };
    }
    if (pdf.rendering) return { ok: false, error: m.previewAlreadyUpdating };
    pdf.rendering = true;
    try {
      const data = await renderPdf(sourceWc, normalized, this.s.compat.caps.pdfMarginsInInches);
      if (tab.pdf !== pdf) return { ok: false, error: m.previewClosed };
      updatePreview(pdf, data);
      pdf.options = normalized;
      return {
        ok: true,
        pdfBytes: new Uint8Array(data.buffer, data.byteOffset, data.byteLength),
        options: { ...normalized },
      };
    } catch (e) {
      const msg = (e as Error).message || m.previewUpdateFailed;
      this.s.log(`print preview update failed: ${msg}`);
      return { ok: false, error: m.previewUpdateFailed };
    } finally {
      pdf.rendering = false;
    }
  }

  /** IPC: sends the previewed page to the system print dialog with the chosen options. */
  previewPrint(tab: Tab, rawOptions: unknown): void {
    const pdf = tab.pdf;
    if (!pdf) return;
    const opts = sanitizePrintOptions(rawOptions, pdf.options);
    const parsed = parsePageRanges(opts.pageRanges);
    const finalOpts: PrintOptions = { ...opts, pageRanges: parsed.ok ? parsed.normalized : '' };
    const sourceWc = this.livePreviewSource(pdf);
    if (sourceWc) {
      this.printWithDialog(sourceWc, toWebContentsPrintOptions(finalOpts) as unknown as WebContentsPrintOptions);
      return;
    }
    const previewWc = tab.view?.webContents;
    if (previewWc && !previewWc.isDestroyed()) {
      this.printWithDialog(previewWc, {
        silent: false,
        printBackground: true,
        landscape: finalOpts.orientation === 'landscape',
        pageSize: finalOpts.paper,
      });
    }
  }

  /** IPC: saves the generated PDF to a user-chosen file path. */
  async previewSavePdf(tab: Tab): Promise<PreviewSaveResult> {
    const pdf = tab.pdf;
    if (!pdf || this.disposed || this.window.isDestroyed()) return { saved: false, canceled: true };
    const m = this.m();
    const defaultName = path.basename(pdf.file) || previewName(pdf.title);
    const defaultPath = path.join(app.getPath('downloads'), defaultName);
    const r = await dialog.showSaveDialog(this.window, {
      title: m.savePdfTitle,
      defaultPath,
      filters: [{ name: m.savePdfFilter, extensions: ['pdf'] }],
    });
    if (r.canceled || !r.filePath) return { saved: false, canceled: true };
    try {
      fs.copyFileSync(pdf.file, r.filePath);
      this.toast({ tone: 'ok', text: m.savePdfOk(path.basename(r.filePath)) });
      return { saved: true };
    } catch (e) {
      const msg = (e as Error).message;
      this.s.log(`save pdf failed: ${msg}`);
      this.toast({ tone: 'bad', text: m.savePdfFailed });
      return { saved: false, error: msg };
    }
  }

  /**
   * The system print dialog of the router page. It lives outside the window (Windows 11 hosts it in
   * another process; Electron 22 opens it without an owner), so it can end up behind the app: say that it
   * was asked for, and report what happened.
   */
  private printWithDialog(wc: WebContents, options: WebContentsPrintOptions = {}): void {
    const failed = (why: string) => {
      this.s.log(`print failed: ${why}`);
      if (!this.disposed) this.toast({ tone: 'bad', text: this.m().printFailed });
    };
    this.window.focus(); // the dialog takes the foreground from the focused window
    wc.focus();
    const m = this.m();
    this.toast({
      tone: 'ok',
      text: this.s.compat.caps.webContentsView ? m.printOpening : m.printOpeningTaskbar,
    });
    this.s.log('print: asked for the print dialog');
    try {
      wc.print(options, (success: boolean, reason: string) => {
        if (success) this.s.log('print: sent to the printer');
        else if (/cancel/i.test(reason)) this.s.log('print: cancelled');
        else failed(reason || 'no reason given');
      });
    } catch (e) {
      failed((e as Error).message);
    }
  }

  /** "Help and feedback" / F1: the welcome tour. */
  help(): void {
    this.showPage('onboarding');
  }

  /** Ctrl+L from any view: the address field of the chrome view. */
  private focusAddress(): void {
    this.overlay.dismiss();
    const wc = this.chrome.webContents;
    if (wc.isDestroyed()) return;
    wc.focus();
    void wc
      .executeJavaScript(`(() => { const i = document.querySelector('[data-k="addr"]'); if (i) { i.focus(); i.select(); } })()`)
      .catch(() => {});
  }

  clearBrowsingData(): void {
    void this.host.clearBrowsingData().then(
      () => this.toast({ tone: 'ok', text: this.m().browsingDataCleared }),
      () => this.toast({ tone: 'bad', text: this.m().browsingDataClearFailed }),
    );
  }

  /** App-wide settings changed. */
  onSettings(): void {
    this.applyBackground();
    this.applyZoom(this.pageView.webContents);
    const theme = this.previewTheme();
    for (const t of this.tabs) {
      this.applyZoom(this.routerContents(t));
      if (t.pdf && t.view && !t.view.webContents.isDestroyed()) {
        t.view.webContents.send('rp-preview:theme', theme);
      }
    }
    // refresh tab titles (localized internal pages) and RTL-sensitive overlay bounds (find bar)
    this.pushTabs();
    this.layout();
    this.emit('settings.onChange', this.s.settings.get());
  }

  // ---------------------------------------------------------------- mouse

  /**
   * Back / forward of the tab. Over a router page with history of its own Chromium already moves that
   * history, so doing it here too would jump two pages. Everywhere else nothing moves unless we do.
   * Runs inside the window procedure: decide now, act later (navigating can destroy views).
   */
  private sideButton(button: SideButton, source: SideButtonSource): void {
    const kind = this.overlay.kind;
    if (this.disposed || kind === 'confirmSignIn' || kind === 'routerDialog') return;
    const wc = source === 'message' && this.cursorOverRouter() ? this.activeRouterContents() : undefined;
    const history = wc && this.s.compat.history(wc);
    if (history && (button === 'back' ? history.canGoBack() : history.canGoForward())) return;
    setImmediate(() => {
      if (this.disposed) return;
      this.overlay.dismiss();
      this.run(button);
    });
  }

  private cursorOverRouter(): boolean {
    const tab = this.active();
    if (!tab || this.kindOf(tab) !== 'router') return false;
    const cursor = this.s.test.cursor?.() ?? screen.getCursorScreenPoint();
    const content = this.window.getContentBounds();
    const x = cursor.x - content.x;
    const y = cursor.y - content.y;
    const inside = (r: Rect | undefined) => !!r && x >= r.x && x < r.x + r.width && y >= r.y && y < r.y + r.height;
    return inside(this.lastBounds.router) && !(this.overlayShown && inside(this.lastBounds.overlay));
  }

  // ---------------------------------------------------------------- keyboard

  /** A tab held in the strip goes back to its slot (nothing happens when none is held). */
  private cancelTabDrag(): void {
    if (this.disposed) return;
    const wc = this.chrome.webContents;
    if (!wc.isDestroyed()) void wc.executeJavaScript('window.rpCancelTabDrag?.()').catch(() => {});
  }

  private onKey(event: Event, input: Input, from: WebContents): void {
    // dragging a tab shows its page, which takes the keyboard: Esc there must still reach the strip
    if (input.type === 'keyDown' && input.key === 'Escape' && from !== this.chrome.webContents) this.cancelTabDrag();
    const shortcut = matchShortcut(input);
    if (!shortcut) return;
    // a dialog or the sign-in question owns the keyboard
    const kind = this.overlay.kind;
    if (kind === 'confirmSignIn' || kind === 'routerDialog') return;
    if (shortcut === 'devtools') {
      const wc = this.tabs.map((t) => this.routerContents(t)).find((w) => w === from) ?? this.activeRouterContents();
      if (!wc) return;
      event.preventDefault();
      if (wc.isDevToolsOpened()) wc.closeDevTools();
      else wc.openDevTools({ mode: 'detach' });
      return;
    }
    event.preventDefault();
    // never act from inside the input callback: some actions destroy the view that raised it
    setImmediate(() => this.run(shortcut));
  }

  run(shortcut: Shortcut): void {
    if (this.disposed) return;
    switch (shortcut) {
      case 'newTab':
        this.overlay.dismiss();
        return void this.newTab();
      case 'closeTab':
        return this.closeTab(this.activeId);
      case 'nextTab':
        return this.cycleTab(1);
      case 'previousTab':
        return this.cycleTab(-1);
      case 'selectTab1':
        return this.selectTab(0);
      case 'selectTab2':
        return this.selectTab(1);
      case 'selectTab3':
        return this.selectTab(2);
      case 'selectTab4':
        return this.selectTab(3);
      case 'selectTab5':
        return this.selectTab(4);
      case 'selectTab6':
        return this.selectTab(5);
      case 'selectTab7':
        return this.selectTab(6);
      case 'selectTab8':
        return this.selectTab(7);
      case 'selectLastTab':
        return this.selectLastTab();
      case 'moveTabLeft':
        return this.shiftTab(-1);
      case 'moveTabRight':
        return this.shiftTab(1);
      case 'showRouters':
        return this.showPage('routers');
      case 'addRouter':
        return this.openOverlay({ kind: 'routerDialog', routerId: null });
      case 'find':
        return this.findOpen();
      case 'print':
        return this.print();
      case 'clearData':
        this.overlay.dismiss();
        return this.clearBrowsingData();
      case 'help':
        return this.help();
      case 'focusAddress':
        return this.focusAddress();
      case 'reload':
        return this.reload();
      case 'back':
        return this.back();
      case 'forward':
        return this.forward();
      case 'zoomIn':
        return this.zoom(1, 'input');
      case 'zoomOut':
        return this.zoom(-1, 'input');
      case 'zoomReset':
        return this.zoom(0, 'input');
      case 'fullscreen':
        return this.fullscreen();
    }
  }

  // ---------------------------------------------------------------- lifetime

  private dispose(): void {
    if (this.disposed) return;
    this.disposed = true;
    clearTimeout(this.diagnosticsTimer);
    this.overlay.dispose();
    for (const t of this.tabs) this.destroyTab(t);
    this.tabs = [];
    for (const u of this.ui) {
      this.s.registry.unregister(u.view.webContents);
      this.s.compat.destroyView(this.window, u.view);
    }
    this.host.closed(this);
  }
}
