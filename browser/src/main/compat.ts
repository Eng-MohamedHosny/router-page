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
import type { BrowserWindow, Rectangle, WebContents, WebPreferences } from 'electron';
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
  /**
   * Print preview is available on every channel via our bundled PDF.js preview renderer (works even
   * with `disable-site-isolation-trials` on Legacy and Modern low-resource mode, where Chromium's
   * built-in PDF plugin stays blank).
   */
  pdfPreview: boolean;
  /**
   * Electron 24+ `webContents.printToPDF` takes `{ top, bottom, left, right }` in inches;
   * Electron 22 takes `{ marginType: 'default' | 'none' | 'custom', ... }`.
   */
  pdfMarginsInInches: boolean;
}

export function detectCapabilities(electron: ElectronLike, versions: { electron?: string } = process.versions): Capabilities {
  return {
    // Electron 22 already EXPORTS BaseWindow/WebContentsView (experimental, no win.contentView), so the class
    // alone proves nothing: WebContentsView is only usable from 30 on.
    webContentsView: electronMajor(versions) >= 30 && typeof electron.WebContentsView === 'function',
    willFrameNavigate: electronMajor(versions) >= 25,
    pdfPreview: true,
    pdfMarginsInInches: electronMajor(versions) >= 24,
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

export interface Compat {
  readonly caps: Capabilities;
  /** Short human readable description of the code paths in use (self-test log). */
  describe(): string;
  createView(webPreferences: WebPreferences): CompatView;
  /** Adds the view on top of the ones already attached. */
  attachView(win: BrowserWindow, view: CompatView): void;
  /** Removes the view from the window without closing its webContents (it can be attached again). */
  detachView(win: BrowserWindow, view: CompatView): void;
  /** Moves an attached view to the top of the z-order. */
  raiseView(win: BrowserWindow, view: CompatView): void;
  /**
   * Moves a view, with its live webContents, from one window to another and gives it `bounds` there; the
   * caller restores the z-order (its own layout). false = the target or the view went away on the way.
   */
  moveView(from: BrowserWindow, to: BrowserWindow, view: CompatView, bounds: Rectangle): Promise<boolean>;
  /** Background of the view itself; '#00000000' makes it see-through (the overlay). */
  setViewBackground(view: CompatView, color: string): void;
  /** Detaches the view and closes its webContents (neither class does that when the window closes). */
  destroyView(win: BrowserWindow, view: CompatView): void;
  history(wc: WebContents): NavigationHistory;
  /** will-navigate + will-redirect (+ will-frame-navigate where it exists) with a uniform (event, url, kind) callback. */
  onNavigationAttempt(wc: WebContents, handler: NavigationHandler): void;
}

export function createCompat(electron: ElectronLike, versions: { electron?: string } = process.versions): Compat {
  const caps = detectCapabilities(electron, versions);
  const ViewClass = caps.webContentsView ? electron.WebContentsView : electron.BrowserView;
  if (!ViewClass) throw new Error('Neither WebContentsView nor BrowserView is available in this Electron build');

  const compat: Compat = {
    caps,
    describe() {
      return [
        caps.webContentsView ? 'WebContentsView' : 'BrowserView',
        caps.willFrameNavigate ? 'will-frame-navigate' : 'will-navigate+webRequest(subFrame)',
        caps.pdfPreview ? 'print preview' : 'print dialog',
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

    detachView(win, view) {
      if (win.isDestroyed()) return;
      if (view.kind === 'WebContentsView') {
        (win as unknown as { contentView: { removeChildView(v: unknown): void } }).contentView.removeChildView(view.native);
      } else {
        (win as unknown as { removeBrowserView(v: unknown): void }).removeBrowserView(view.native);
      }
    },

    raiseView(win, view) {
      if (view.kind === 'WebContentsView') {
        // re-adding an attached child moves it to the top
        (win as unknown as { contentView: { addChildView(v: unknown): void } }).contentView.addChildView(view.native);
      } else {
        (win as unknown as { setTopBrowserView(v: unknown): void }).setTopBrowserView(view.native);
      }
    },

    async moveView(from, to, view, bounds) {
      compat.detachView(from, view);
      // a BrowserView must be fully released by its old window before another one may take it
      if (view.kind === 'BrowserView') await new Promise<void>((resolve) => setImmediate(resolve));
      if (to.isDestroyed() || view.webContents.isDestroyed()) return false;
      compat.attachView(to, view);
      view.setBounds(bounds);
      return true;
    },

    setViewBackground(view, color) {
      (view.native as unknown as { setBackgroundColor(c: string): void }).setBackgroundColor(color);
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
  };
  return compat;
}
