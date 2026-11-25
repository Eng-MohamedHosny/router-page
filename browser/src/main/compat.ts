/**
 * Electron 22 <-> 42 compatibility adapter (docs/platform-plan.md section 2).
 *
 * EVERY API difference between the two channels lives here, so the rest of the app has no version
 * checks. Differences are detected by feature where possible; the version facts (WebContentsView
 * usable from 30, `will-frame-navigate` from 25: neither can be probed reliably) are derived once
 * in `detectCapabilities`.
 *
 * The module has no runtime `electron` import: callers pass the electron namespace in, so the whole
 * adapter is unit-testable with plain fakes.
 */
import type { BrowserWindow, Rectangle, Session, WebContents, WebPreferences } from 'electron';
import { electronMajor } from './channel';

interface NativeView {
  webContents: WebContents;
  setBounds(bounds: Rectangle): void;
}
type ViewCtor = new (options: { webPreferences: WebPreferences }) => NativeView;

/** The slice of the `electron` namespace the adapter needs. */
export interface ElectronLike {
  WebContentsView?: ViewCtor;
  BrowserView?: ViewCtor;
}

export interface Capabilities {
  /** WebContentsView + win.contentView (Electron 30+). Otherwise BrowserView + win.addBrowserView. */
  webContentsView: boolean;
  /** `will-frame-navigate` (Electron 25+). Otherwise will-navigate + webRequest subFrame checks. */
  willFrameNavigate: boolean;
}

export function detectCapabilities(electron: ElectronLike, versions: { electron?: string } = process.versions): Capabilities {
  return {
    // Electron 22 already EXPORTS BaseWindow/WebContentsView (experimental, no win.contentView), so the class
    // alone proves nothing: WebContentsView is only usable from 30 on.
    webContentsView: electronMajor(versions) >= 30 && typeof electron.WebContentsView === 'function',
    willFrameNavigate: electronMajor(versions) >= 25,
  };
}

/** A child view of a window, whichever class backs it. */
export interface CompatView {
  readonly kind: 'WebContentsView' | 'BrowserView';
  readonly webContents: WebContents;
  setBounds(bounds: Rectangle): void;
  /** @internal the underlying Electron object */
  readonly native: NativeView;
}

export interface NavigationHistory {
  canGoBack(): boolean;
  canGoForward(): boolean;
  goBack(): void;
  goForward(): void;
}

export type NavigationKind = 'navigate' | 'redirect' | 'frame-navigate';
export interface Preventable {
  preventDefault(): void;
}
export type NavigationHandler = (event: Preventable, url: string, kind: NavigationKind) => void;

/**
 * will-navigate / will-redirect: Electron 22 passes the URL as the 2nd argument and the event has no
 * `url`; Electron 42 puts it on the event (the positional argument is deprecated). Read both.
 */
export function navigationUrl(event: { url?: string }, urlArg?: string): string {
  return urlArg ?? event.url ?? '';
}

export interface RouterPreloadPlan {
  mode: 'session-script' | 'web-preferences';
  /** Merge into the router view's (and its popups') webPreferences. */
  webPreferences: WebPreferences;
}

export interface Compat {
  readonly caps: Capabilities;
  /** Short human readable description of the code paths in use (self-test log). */
  describe(): string;
  createView(webPreferences: WebPreferences): CompatView;
  /** Adds the view on top of the ones already attached. */
  attachView(win: BrowserWindow, view: CompatView): void;
  /** Detaches the view and closes its webContents (neither class does that when the window closes). */
  destroyView(win: BrowserWindow, view: CompatView): void;
  history(wc: WebContents): NavigationHistory;
  /** will-navigate + will-redirect (+ will-frame-navigate where it exists) with a uniform (event, url, kind) callback. */
  onNavigationAttempt(wc: WebContents, handler: NavigationHandler): void;
  /**
   * Subframe preload strategy for the ROUTER session only. Electron 35+: a session-level frame
   * preload (+ nodeIntegrationInSubFrames so it also runs in sub-frames). Older: `preload` +
   * `nodeIntegrationInSubFrames` in webPreferences. Either way the preload imports nothing from `electron`, so router frames get
   * zero IPC; see src/preload/router-shims.ts.
   */
  installRouterPreload(session: Session, preloadPath: string): RouterPreloadPlan;
}

export function createCompat(electron: ElectronLike, versions: { electron?: string } = process.versions): Compat {
  const caps = detectCapabilities(electron, versions);
  const ViewClass = caps.webContentsView ? electron.WebContentsView : electron.BrowserView;
  if (!ViewClass) throw new Error('Neither WebContentsView nor BrowserView is available in this Electron build');

  return {
    caps,
    describe() {
      return [
        caps.webContentsView ? 'WebContentsView' : 'BrowserView',
        caps.willFrameNavigate ? 'will-frame-navigate' : 'will-navigate+webRequest(subFrame)',
      ].join(', ');
    },

    createView(webPreferences) {
      const native = new ViewClass({ webPreferences });
      return {
        kind: caps.webContentsView ? 'WebContentsView' : 'BrowserView',
        webContents: native.webContents,
        setBounds: (b) => native.setBounds(b),
        native,
      };
    },

    attachView(win, view) {
      if (view.kind === 'WebContentsView') {
        (win as unknown as { contentView: { addChildView(v: unknown): void } }).contentView.addChildView(view.native);
      } else {
        (win as unknown as { addBrowserView(v: unknown): void }).addBrowserView(view.native);
      }
    },

    destroyView(win, view) {
      try {
        if (!win.isDestroyed()) {
          if (view.kind === 'WebContentsView') {
            (win as unknown as { contentView: { removeChildView(v: unknown): void } }).contentView.removeChildView(view.native);
          } else {
            (win as unknown as { removeBrowserView(v: unknown): void }).removeBrowserView(view.native);
          }
        }
      } catch {
        /* already detached */
      }
      const wc = view.webContents as WebContents & { destroy?: () => void };
      if (wc.isDestroyed()) return;
      try {
        wc.close();
      } catch {
        /* fall through to destroy */
      }
      if (!wc.isDestroyed()) wc.destroy?.();
    },

    history(wc) {
      const nh = (wc as unknown as { navigationHistory?: NavigationHistory }).navigationHistory;
      if (nh) {
        return {
          canGoBack: () => nh.canGoBack(),
          canGoForward: () => nh.canGoForward(),
          goBack: () => nh.goBack(),
          goForward: () => nh.goForward(),
        };
      }
      return {
        canGoBack: () => wc.canGoBack(),
        canGoForward: () => wc.canGoForward(),
        goBack: () => wc.goBack(),
        goForward: () => wc.goForward(),
      };
    },

    onNavigationAttempt(wc, handler) {
      const on = wc.on.bind(wc) as unknown as (ev: string, cb: (e: { url?: string } & Preventable, url?: string) => void) => void;
      on('will-navigate', (e, url) => handler(e, navigationUrl(e, url), 'navigate'));
      on('will-redirect', (e, url) => handler(e, navigationUrl(e, url), 'redirect'));
      if (caps.willFrameNavigate) on('will-frame-navigate', (e, url) => handler(e, navigationUrl(e, url), 'frame-navigate'));
    },

    installRouterPreload(session, preloadPath) {
      const s = session as Session & { registerPreloadScript?: (r: { type: 'frame'; filePath: string }) => string };
      if (typeof s.registerPreloadScript === 'function') {
        s.registerPreloadScript({ type: 'frame', filePath: preloadPath });
        // Measured on Electron 42: a session-level frame preload still skips sub-frames unless the view also
        // sets nodeIntegrationInSubFrames. With sandbox:true and nodeIntegration:false this only lets the
        // (import-free) preload run there; no Node.js and no IPC reach the page.
        return { mode: 'session-script', webPreferences: { nodeIntegrationInSubFrames: true } };
      }
      return { mode: 'web-preferences', webPreferences: { preload: preloadPath, nodeIntegrationInSubFrames: true } };
    },
  };
}
