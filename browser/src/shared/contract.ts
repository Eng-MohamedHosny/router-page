/**
 * UI <-> main-process contract (v1). THE single source of truth shared by:
 *   - the UI implementer   (src/renderer/**): builds every screen against `RpBridge`, first with a mock
 *   - the core implementer (src/main/**, src/preload/**): implements `RpBridge` over IPC
 * Changing this file needs the planner's sign-off: both sides depend on it.
 *
 * Rules baked in:
 *   - Renderers never see a password after it is saved (write-only). The main process stores it with
 *     Electron safeStorage (Windows DPAPI).
 *   - Renderers never touch the network or the router session. Everything goes through these calls.
 *   - Every payload is plain JSON (structured-clone safe). No functions, no class instances.
 */

// ------------------------------------------------------------------ app & settings

export type ChannelId = 'modern' | 'legacy';
export type ThemeId = 'sky' | 'midnight' | 'violet';
export type ColorMode = 'light' | 'dark' | 'system';

export interface AppInfo {
  version: string;
  channel: ChannelId;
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
  zoomPercent: number;
  security: SecuritySettings;
  /** last opened IPs, newest first, max 3 (the start page shows the first 2) */
  readonly recentIps: string[];
  onboardingDone: boolean;
}

/** Fields the UI may change. `strictPublic`, `systemDark` and `recentIps` are main-owned. */
export type SettingsPatch = Partial<Pick<Settings, 'theme' | 'mode' | 'zoomPercent' | 'onboardingDone'>> & {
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

export interface TabInfo {
  id: string;
  title: string;
  active: boolean;
  /** what the tab shows right now */
  view: 'internal' | 'loading' | 'router' | 'error';
  /** set when view === 'internal' */
  page?: InternalPage;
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

export type OpenErrorCode = 'timeout' | 'refused' | 'tls-failed' | 'unreachable' | 'blocked-public' | 'invalid-address';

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
  signedInAutomatically: boolean;
  user: string | null;
}

// ------------------------------------------------------------------ menus, dialogs, toasts (overlay layer)

/** Rect in WINDOW coordinates (CSS px) the menu is anchored to. */
export interface AnchorRect { x: number; y: number; width: number; height: number }

export type OverlayRequest =
  | { kind: 'mainMenu'; anchor: AnchorRect }
  | { kind: 'routerMenu'; routerId: string; anchor: AnchorRect }
  | { kind: 'routerDialog'; routerId: string | null; prefill?: Partial<RouterDraft> }
  | { kind: 'diagnostics'; anchor: AnchorRect };

export interface Toast { tone: 'ok' | 'bad'; text: string }

// ------------------------------------------------------------------ the bridge

type Unsubscribe = () => void;

/**
 * Exposed as `window.rp` in every UI view (chrome, page, overlay) via contextBridge.
 * Every call is fire-and-forget or returns a Promise. Events push the full current value, not deltas.
 */
export interface RpBridge {
  app: {
    info(): Promise<AppInfo>;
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
    /** re-check reachability now; results arrive via onStatus */
    check(ids?: string[]): void;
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
    showPage(page: InternalPage, target?: OpenTarget): void;
    /** error page "Use x.x.x.x": updates the saved router's ip and retries */
    useFoundIp(routerId: string, ip: string): void;
  };
  tabs: {
    newTab(): void;
    close(id: string): void;
    activate(id: string): void;
    onChange(cb: (tabs: TabInfo[]) => void): Unsubscribe;
  };
  /** pushes for the content screens of the ACTIVE tab */
  screen: {
    onProgress(cb: (p: OpenProgress) => void): Unsubscribe;
    onError(cb: (e: OpenError) => void): Unsubscribe;
    onBanner(cb: (b: PageBanner | null) => void): Unsubscribe;
  };
  overlay: {
    /** chrome/page views ask main to show a menu/dialog in the overlay layer */
    open(req: OverlayRequest): void;
    /** overlay view: the request it must render (null = hide) */
    onRequest(cb: (req: OverlayRequest | null) => void): Unsubscribe;
    close(): void;
    toast(t: Toast): void;
    onToast(cb: (t: Toast) => void): Unsubscribe;
  };
  browser: {
    zoom(delta: -1 | 0 | 1): void;
    fullscreen(): void;
    find(): void;
    print(): void;
    clearBrowsingData(): void;
    help(): void;
    exit(): void;
  };
  window: {
    minimize(): void;
    toggleMaximize(): void;
    close(): void;
    onMaximized(cb: (maximized: boolean) => void): Unsubscribe;
  };
}

declare global {
  interface Window {
    rp: RpBridge;
  }
}
