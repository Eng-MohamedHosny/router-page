/**
 * UI <-> main-process contract (v2.5; v2 was frozen after debate round 6). THE single source of truth shared by:
 *   - the UI implementer   (src/renderer/**): builds every screen against `RpBridge`, first with a mock
 *   - the core implementer (src/main/**, src/preload/**): implements `RpBridge` over IPC
 * Changing this file needs the planner's sign-off: both sides depend on it.
 *
 * v2.5 (about):
 *   - AppInfo.electron / AppInfo.chromium, shown on Settings > About
 *   - TabInfo.view 'pdf': the "Print preview" tab (browser.print on a router page opens one)
 *
 * v2.4 (generic sign-in):
 *   - confirmSignIn: reasons 'generic-first-use' and 'generic-form-changed', and `path` for them
 *   - RouterDraft.user may be empty with rememberSignIn (password-only routers)
 * v2.3 (tear-off preview):
 *   - chrome: tabs.dragPreview (the dragged tab left / came back to its strip). Main draws a floating card that
 *     follows the cursor and decides what it says; the renderer still never names or learns a window.
 *
 * v2.2 (tab dragging):
 *   - chrome: tabs.move (reorder in its window) and tabs.detach (dropped outside its strip; main decides
 *     where it goes from the cursor, the renderer never names a window)
 *
 * v2.1 (integration):
 *   - the page role may call routers.save (onboarding saves inside the page view)
 *   - Settings.hero: the start-page router, part of the appearance scope
 *   - every on*() subscription replays the current value (see SUBSCRIPTIONS)
 *   - TabInfo.section; overlay.onOpenChange for the chrome; browser.help() opens the onboarding
 *
 * Rules baked in:
 *   - Renderers never see a password after it is saved (write-only). The main process stores it with
 *     Electron safeStorage (Windows DPAPI).
 *   - Renderers never touch the network or the router session. Everything goes through these calls.
 *   - Every payload is plain JSON (structured-clone safe). No functions, no class instances.
 *   - SCOPE: tabs.*, screen.*, overlay.*, find.*, diagnostics.* and window.* are scoped to the BrowserWindow the
 *     calling view lives in (OpenTarget 'newWindow' creates an independent window). settings.* and routers.*
 *     are app-wide and pushed to every window.
 *   - ROLES: each UI view gets only the subset of RpBridge listed in ROLE_API for its role. Main enforces it
 *     (ipc-guard), and the mock enforces it too, so a screen calling a method outside its role fails in the
 *     preview already.
 *   - SUBSCRIPTIONS: every on*() IMMEDIATELY replays the current value to the new subscriber (asynchronously,
 *     right after subscribing), then follows the changes. A view that mounts late never misses the state.
 *       settings.onChange, routers.onChange, routers.onStatus, tabs.onChange, window.onMaximized,
 *       find.onResult, diagnostics.onChange        always have a current value
 *       screen.onBanner, overlay.onRequest, overlay.onOpenChange     the current value may be null
 *       screen.onRoute, screen.onProgress, screen.onError            have a value only while the active tab
 *       shows an internal screen / the loading screen / the error screen; otherwise nothing is replayed
 *     The replay is delivered on the same channel as the pushes, so a view that subscribes twice to one event
 *     sees the first callback run again with the same value: callbacks must be idempotent.
 */

// ------------------------------------------------------------------ app & settings

import type { LanguageSetting, ResolvedLanguage } from './locale';
import type { UpdaterErrorCode, UpdaterState } from './updater';
export type { LanguageSetting, ResolvedLanguage, UpdaterErrorCode, UpdaterState };

export type ChannelId = 'modern' | 'legacy';
export type InstallKind = 'portable' | 'installed';
export type ThemeId = 'sky' | 'midnight' | 'violet';
export type ColorMode = 'light' | 'dark' | 'system';

export interface AppInfo {
  version: string;
  channel: ChannelId;
  /** whether this copy is a portable zip or an NSIS installation (About, Copy report, auto-updater) */
  installKind: InstallKind;
  /** the runtime this build is on (About page) */
  electron: string;
  chromium: string;
  /** false on Legacy (Electron 22 / Win7): the UI shows the 2D hero instead of the 3D model */
  webgl3d: boolean;
  /** true when low-resource mode is on: the UI should drop backdrop blur and continuous animation */
  lowResource: boolean;
  /** third-party credits the About page must show (CC BY models etc.) */
  credits: { title: string; author: string; license: string; url?: string }[];
}

export interface SecuritySettings {
  /** "Allow TLS 1.0 and 1.1": applies to LOCAL addresses only */
  allowLegacyTls: boolean;
  /** "Accept old and self-signed certificates": LOCAL addresses only */
  acceptOldCerts: boolean;
  /** "Keep public websites fully secure": always true, shown locked */
  readonly strictPublic: true;
  /** "Ask before using a saved sign-in" */
  askBeforeSavedSignIn: boolean;
}

export interface Settings {
  theme: ThemeId;
  mode: ColorMode;
  /** what `mode: 'system'` currently resolves to; read-only, from nativeTheme */
  readonly systemDark: boolean;
  language: LanguageSetting;
  /** what `language: 'system'` currently resolves to; read-only, from app.getLocale / preferred system languages */
  readonly systemLanguage: ResolvedLanguage;
  zoomPercent: number;
  security: SecuritySettings;
  /** last opened IPs, newest first, max 3 (the start page shows the first 2) */
  readonly recentIps: string[];
  onboardingDone: boolean;
  /** check for updates automatically in the background (check-only; never downloads without user action) */
  autoCheckUpdates: boolean;
  /**
   * The start-page / onboarding router: an id of the art catalog the UI ships (3D ids such as 'glb:rezus', the
   * default, or a 2D id). Main validates it against that catalog. Legacy and low-resource mode show a 3D id as
   * its 2D render.
   */
  hero: string;
}

/** Fields the UI may change. `strictPublic`, `systemDark`, `systemLanguage` and `recentIps` are main-owned. */
export type SettingsPatch = Partial<Pick<Settings, 'theme' | 'mode' | 'language' | 'zoomPercent' | 'onboardingDone' | 'autoCheckUpdates' | 'hero'>> & {
  security?: Partial<Omit<SecuritySettings, 'strictPublic'>>;
};

// ------------------------------------------------------------------ routers

export interface SavedRouter {
  id: string;
  name: string;
  /** IPv4, private ranges only (validated in main too) */
  ip: string;
  /** catalog id of the icon image, e.g. 'white2c', 'setA3' (files in src/renderer/assets/routers/) */
  icon: string;
  /** a sign-in is saved for this router */
  creds: boolean;
  /** saved username ('' when creds is false). The password is NEVER sent to a renderer. */
  user: string;
  /** present and true when the saved sign-in is used over an unencrypted (plain HTTP) connection */
  unencrypted?: boolean;
}

export interface RouterDraft {
  /** absent = add, present = edit */
  id?: string;
  name: string;
  ip: string;
  icon: string;
  rememberSignIn: boolean;
  user?: string;
  /** write-only. Omit on edit to keep the stored one; '' with rememberSignIn=false forgets it. */
  password?: string;
}

export type ReachStatus = 'online' | 'offline' | 'checking';

export interface RouterStatus {
  id: string;
  status: ReachStatus;
  /** round-trip of the reachability check, when online */
  ms?: number;
}

export type SaveResult =
  | { ok: true; router: SavedRouter }
  | { ok: false; field: 'name' | 'ip' | 'user' | 'password' | 'general'; message: string };

// ------------------------------------------------------------------ network

export interface NetworkInfo {
  /** e.g. "Home-WiFi"; null on Ethernet or unknown */
  wifiName: string | null;
  pcIp: string | null;
  /** e.g. "192.168.1.0/24" */
  subnet: string | null;
  gateway: string | null;
}

export interface FoundRouter {
  ip: string;
  /** best-effort label from the page title / server header, e.g. "Huawei HG531" */
  label: string | null;
  /** highest TLS the device negotiated through our ladder, e.g. "TLS 1.0", or "HTTP" */
  tls: string | null;
  /** a saved router already uses this ip */
  savedId: string | null;
}

// ------------------------------------------------------------------ tabs & navigation

export type InternalPage = 'start' | 'routers' | 'settings' | 'onboarding';
export type SettingsSection = 'general' | 'appearance' | 'security' | 'signins' | 'routers' | 'about';

export interface TabInfo {
  id: string;
  title: string;
  active: boolean;
  /** what the tab shows right now */
  view: 'internal' | 'loading' | 'router' | 'error' | 'pdf';
  /** set when view === 'internal' */
  page?: InternalPage;
  /** set when page === 'settings': the section on screen (the address shows routerpage://settings/<section>) */
  section?: SettingsSection;
  /** address pill text: '' on internal pages (placeholder shows), else the router URL */
  address: string;
  /** address pill badge: LOCAL on internal pages, TLS version on router pages (e.g. "TLS 1.0") */
  badge: { kind: 'local' } | { kind: 'tls'; label: string } | null;
  /** 0..1 for the 2px toolbar bar; null hides it */
  progress: number | null;
  /** the bar turns `bad` */
  failed: boolean;
  canGoBack: boolean;
  canGoForward: boolean;
  /** saved router shown in this tab, if any */
  routerId: string | null;
}

export type OpenTarget = 'current' | 'newTab' | 'newWindow';

/** The four loading stages (HANDOFF §4 Loading). The loading screen renders these. */
export interface OpenProgress {
  tabId: string;
  router: { name: string; ip: string; icon: string | null };
  stages: { id: 'find' | 'tls' | 'signin' | 'page'; label: string; state: 'pending' | 'running' | 'done' | 'failed' }[];
}

export type OpenErrorCode = 'timeout' | 'refused' | 'tls-failed' | 'unreachable' | 'blocked-public' | 'invalid-address' | 'bad-response';

/** What the error screen renders (HANDOFF §4 Error page). */
export interface OpenError {
  tabId: string;
  router: { id: string | null; name: string; ip: string; icon: string | null };
  code: OpenErrorCode;
  waitedSeconds: number;
  network: NetworkInfo;
  /** shown in the Details box */
  technical: { error: string; portsTried: number[]; tlsAttempts: string[] };
}

/** Strip above a router page (HANDOFF §4 Router page). */
export interface PageBanner {
  tabId: string;
  tls: string;
  /** true ONLY after main VERIFIED the saved sign-in succeeded (never optimistic) */
  signedInAutomatically: boolean;
  user: string | null;
}

/** Everything the active tab's content screen needs, so a freshly mounted page never misses a push. */
export interface ScreenState {
  tabId: string;
  progress: OpenProgress | null;
  error: OpenError | null;
  banner: PageBanner | null;
}

/** Connection diagnostics popover (toolbar pulse button). */
export interface DiagnosticsInfo {
  tabId: string;
  address: string | null;
  /** null on internal pages */
  connection: {
    mode: 'tls-mitm' | 'http-forward' | 'raw-tunnel' | 'blocked';
    tlsVersion: string | null;
    cipher: string | null;
    rung: number | null;
    certProblems: string[];
    certSubject: string | null;
    certValidTo: string | null;
    handshakeMs: number | null;
  } | null;
  network: NetworkInfo;
  app: { version: string; channel: ChannelId; installKind: InstallKind; lowResource: boolean; hardwareAcceleration: boolean };
}

export interface FindResult {
  query: string;
  activeMatch: number;
  matches: number;
}

// ------------------------------------------------------------------ menus, dialogs, toasts (overlay layer)

/** Rect in WINDOW coordinates (CSS px) the menu is anchored to. */
export interface AnchorRect { x: number; y: number; width: number; height: number }

/**
 * What the overlay view renders. Main sizes the overlay view per kind, and the UI must lay out inside it:
 *   mainMenu / routerMenu / routerDialog / diagnostics / confirmSignIn -> FULL window (outside click closes)
 *   find  -> a tight rect, top-right just under the chrome: 380 x 56 px, 12px from the right edge
 *   toast -> a tight rect, bottom-centre: 360 x 56 px, its bottom 60px above the window bottom
 * (A full-window view would swallow every click on the page, so toasts and find never use full window.)
 * When idle the overlay view is detached / 0x0.
 */
export type OverlayRequest =
  | { kind: 'mainMenu'; anchor: AnchorRect }
  | { kind: 'routerMenu'; routerId: string; anchor: AnchorRect }
  | { kind: 'routerDialog'; routerId: string | null; prefill?: Partial<RouterDraft> }
  | { kind: 'diagnostics'; anchor: AnchorRect }
  | {
      kind: 'confirmSignIn';
      requestId: string;
      routerId: string;
      name: string;
      ip: string;
      user: string;
      /**
       * 'ask' = askBeforeSavedSignIn is on; 'cert-changed' = the router's certificate differs from the one
       * trusted at save time; 'generic-first-use' = a sign-in form was found on a router without its own
       * model; 'generic-form-changed' = it is not the form that was agreed to before
       */
      reason: 'ask' | 'cert-changed' | 'generic-first-use' | 'generic-form-changed';
      /** generic reasons only: the path of the page that holds the form */
      path?: string;
      /** present and true when the password would travel over an unencrypted (plain HTTP) connection */
      unencrypted?: boolean;
    }
  | { kind: 'find' }
  | { kind: 'toast'; toast: Toast };

export interface Toast { tone: 'ok' | 'bad'; text: string }

export type SignInAnswer = 'allow' | 'allow-and-update' | 'deny';

// ------------------------------------------------------------------ the bridge

type Unsubscribe = () => void;

/**
 * Exposed as `window.rp` in every UI view (chrome, page, overlay) via contextBridge.
 * Every call is fire-and-forget or returns a Promise. Events push the full current value, not deltas.
 */
export type AuthorLink = 'github' | 'linkedin';

export interface RpBridge {
  app: {
    info(): Promise<AppInfo>;
    /** opens one of the author's fixed profile links in the system browser (main holds the URLs) */
    openLink(id: AuthorLink): Promise<void>;
  };
  settings: {
    get(): Promise<Settings>;
    set(patch: SettingsPatch): Promise<Settings>;
    onChange(cb: (s: Settings) => void): Unsubscribe;
  };
  routers: {
    list(): Promise<SavedRouter[]>;
    save(draft: RouterDraft): Promise<SaveResult>;
    remove(id: string): Promise<void>;
    forgetSignIn(id: string): Promise<void>;
    /** re-check reachability now; resolves with the results (also pushed via onStatus). "Check connection" toasts from this. */
    check(ids?: string[]): Promise<RouterStatus[]>;
    onChange(cb: (list: SavedRouter[]) => void): Unsubscribe;
    onStatus(cb: (s: RouterStatus[]) => void): Unsubscribe;
    copyIp(id: string): Promise<void>;
  };
  network: {
    info(): Promise<NetworkInfo>;
    /** probes gateway + common router IPs on the current subnet */
    scan(): Promise<FoundRouter[]>;
  };
  nav: {
    /** typed address / chip IP */
    open(input: string, target?: OpenTarget): void;
    openRouter(id: string, target?: OpenTarget): void;
    back(): void;
    forward(): void;
    reload(): void;
    home(): void;
    showPage(page: InternalPage, target?: OpenTarget, section?: SettingsSection): void;
    /** error page "Use x.x.x.x": updates the saved router's ip and retries */
    useFoundIp(routerId: string, ip: string): void;
  };
  tabs: {
    newTab(): void;
    close(id: string): void;
    activate(id: string): void;
    /** puts the tab at `index` of this window's strip */
    move(id: string, index: number): void;
    /** the tab was dragged out of the strip and dropped: another window's strip, or a new window */
    detach(id: string): void;
    /**
     * While a tab of this window is dragged: its id once the pointer is far enough from the strip to take it
     * out (a preview card follows the cursor), null when it is back or the press is over.
     */
    dragPreview(id: string | null): void;
    onChange(cb: (tabs: TabInfo[]) => void): Unsubscribe;
  };
  /** pushes for the content screens of the ACTIVE tab */
  screen: {
    /** current state of the active tab's screen: call on mount, then follow the pushes */
    getCurrent(): Promise<ScreenState>;
    /** the internal page / settings section the page view should show (pushed on tab switch & showPage) */
    onRoute(cb: (r: { page: InternalPage | 'loading' | 'error'; section?: SettingsSection }) => void): Unsubscribe;
    onProgress(cb: (p: OpenProgress) => void): Unsubscribe;
    onError(cb: (e: OpenError) => void): Unsubscribe;
    onBanner(cb: (b: PageBanner | null) => void): Unsubscribe;
  };
  overlay: {
    /** chrome/page views ask main to show a menu/dialog in the overlay layer */
    open(req: OverlayRequest): void;
    /** overlay view: the request it must render (null = hide) */
    onRequest(cb: (req: OverlayRequest | null) => void): Unsubscribe;
    /** chrome view: what the overlay shows (null = nothing), so ⋮ and diagnostics show their active state */
    onOpenChange(cb: (open: { kind: OverlayRequest['kind'] } | null) => void): Unsubscribe;
    close(): void;
    /** shows a toast (main opens the overlay in toast bounds for 2.6 s) */
    toast(t: Toast): void;
    /** answer a confirmSignIn request */
    respondSignIn(requestId: string, answer: SignInAnswer): void;
  };
  find: {
    /** opens the find bar (overlay kind 'find') for the active router tab */
    open(): void;
    query(text: string): void;
    next(): void;
    prev(): void;
    close(): void;
    onResult(cb: (r: FindResult) => void): Unsubscribe;
  };
  diagnostics: {
    get(): Promise<DiagnosticsInfo>;
    onChange(cb: (d: DiagnosticsInfo) => void): Unsubscribe;
    /** copies a sanitized report (no cookies/passwords; private IPs masked) to the clipboard */
    copyReport(): Promise<void>;
  };
  browser: {
    zoom(delta: -1 | 0 | 1): void;
    fullscreen(): void;
    print(): void;
    clearBrowsingData(): void;
    /** opens the onboarding (the welcome tour) in the current tab, like nav.showPage('onboarding') */
    help(): void;
    exit(): void;
  };
  window: {
    minimize(): void;
    toggleMaximize(): void;
    close(): void;
    onMaximized(cb: (maximized: boolean) => void): Unsubscribe;
  };
  updater: {
    getState(): Promise<UpdaterState>;
    onChange(cb: (state: UpdaterState) => void): Unsubscribe;
    checkNow(): Promise<UpdaterState>;
    download(): Promise<UpdaterState>;
    cancel(): void;
    apply(): Promise<UpdaterState>;
    reveal(): Promise<UpdaterState>;
    openNotes(): Promise<void>;
  };
}

// ------------------------------------------------------------------ roles

export type UiRole = 'chrome' | 'page' | 'overlay';

/**
 * Which `area.method` each view may call. Main rejects everything else (ipc-guard), and the mock throws.
 * Subscriptions (on*) and getters are included where listed.
 */
export const ROLE_API: Record<UiRole, readonly string[]> = {
  chrome: [
    'app.info', 'settings.get', 'settings.set:appearance', 'settings.onChange',
    'tabs.newTab', 'tabs.close', 'tabs.activate', 'tabs.move', 'tabs.detach', 'tabs.dragPreview', 'tabs.onChange',
    'nav.open', 'nav.back', 'nav.forward', 'nav.reload', 'nav.home', 'nav.showPage',
    'screen.getCurrent', 'screen.onBanner',
    'overlay.open:mainMenu', 'overlay.open:diagnostics', 'overlay.onOpenChange',
    'routers.list', 'routers.onChange', 'routers.onStatus',
    'window.minimize', 'window.toggleMaximize', 'window.close', 'window.onMaximized',
    'updater.getState', 'updater.onChange',
  ],
  page: [
    'app.info', 'app.openLink', 'settings.get', 'settings.set', 'settings.onChange',
    'routers.list', 'routers.onChange', 'routers.onStatus', 'routers.save', 'routers.check', 'routers.copyIp', 'routers.forgetSignIn',
    'network.info', 'network.scan',
    'nav.open', 'nav.openRouter', 'nav.showPage', 'nav.useFoundIp', 'nav.reload',
    'tabs.onChange',
    'screen.getCurrent', 'screen.onRoute', 'screen.onProgress', 'screen.onError',
    'overlay.open:routerMenu', 'overlay.open:routerDialog', 'overlay.toast',
    'diagnostics.copyReport',
    'updater.getState', 'updater.onChange', 'updater.checkNow', 'updater.download', 'updater.cancel', 'updater.apply', 'updater.reveal', 'updater.openNotes',
  ],
  overlay: [
    'app.info', 'settings.get', 'settings.set:appearance', 'settings.onChange',
    'routers.list', 'routers.onChange', 'routers.save', 'routers.remove', 'routers.forgetSignIn', 'routers.check', 'routers.copyIp',
    'nav.openRouter', 'nav.showPage', 'tabs.newTab',
    'overlay.onRequest', 'overlay.close', 'overlay.toast', 'overlay.respondSignIn', 'overlay.open:routerDialog',
    'find.query', 'find.next', 'find.prev', 'find.close', 'find.onResult',
    'diagnostics.get', 'diagnostics.onChange', 'diagnostics.copyReport',
    'browser.zoom', 'browser.fullscreen', 'browser.print', 'browser.clearBrowsingData', 'browser.help', 'browser.exit',
    'find.open',
  ],
};
// 'settings.set:appearance' = only theme / mode / zoomPercent / hero; security switches only from the page role
// (the Settings screen). 'overlay.open:<kind>' = only that overlay kind.

declare global {
  interface Window {
    rp: RpBridge;
  }
}
