// In-memory stand-in for the main process (preview only). One Hub lives in the preview host page and is
// shared by the three view iframes (chrome, page, overlay), the way main is shared by the real views.
// It enforces ROLE_API exactly like ipc-guard, so a screen calling outside its role fails in the preview.
import {
  ROLE_API,
  type AppInfo, type ChannelId, type DiagnosticsInfo, type FindResult, type FoundRouter, type InternalPage, type NetworkInfo,
  type OpenError, type OpenProgress, type OpenTarget, type OverlayRequest, type PageBanner, type RouterDraft, type RouterStatus,
  type SaveResult, type SavedRouter, type ScreenState, type Settings, type SettingsPatch, type SettingsSection, type TabInfo,
  type Toast, type UiRole, type SignInAnswer, type UpdaterState,
} from '../../../shared/contract';


type View = 'internal' | 'loading' | 'router' | 'error';
interface Snap { view: View; page: InternalPage; section?: SettingsSection; router: Target | null }
interface Target { id: string | null; name: string; ip: string; icon: string | null }
interface Tab extends Snap {
  id: string;
  progress: OpenProgress | null;
  error: OpenError | null;
  banner: PageBanner | null;
  back: Snap[];
  fwd: Snap[];
  run: number;
}
export interface Layout { chromeH: number; showRouter: boolean; routerIp: string | null; overlay: OverlayRequest | null }

const NETWORK: NetworkInfo = { wifiName: 'Home-5G', pcIp: '192.168.1.24', subnet: '192.168.1.0/24', gateway: '192.168.1.1' };
const UP_IPS = new Set(['192.168.1.1', '192.168.1.250', '192.168.1.2', '192.168.1.254', '192.168.0.1', '10.0.0.1', '192.168.1.4', '192.168.1.5', '192.168.1.6']);
const MODELS: Record<string, string> = { '192.168.1.250': 'TLS 1.0', '192.168.1.1': 'TLS 1.2', '192.168.1.2': 'TLS 1.1', '192.168.1.5': 'TLS 1.0' };
const isIPv4 = (s: string) => /^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$/.test(s);
const isPrivate = (ip: string) => /^(10\.|192\.168\.|172\.(1[6-9]|2\d|3[01])\.|169\.254\.)/.test(ip);
const clone = <T>(v: T): T => (v === undefined ? v : JSON.parse(JSON.stringify(v)));

export class Hub {
  channel: ChannelId;
  lowResource: boolean;
  frozen = false;
  maximized = false;
  settings: Settings = {
    theme: 'sky', mode: 'light', systemDark: false, language: 'system', systemLanguage: 'en', zoomPercent: 100,
    security: { allowLegacyTls: true, acceptOldCerts: true, strictPublic: true, askBeforeSavedSignIn: false },
    recentIps: ['192.168.1.250', '192.168.1.1'], onboardingDone: true, autoCheckUpdates: true, hero: 'glb:rezus',
  };
  updaterState: UpdaterState = { status: 'disabled', reason: 'unconfigured' };
  routers: (SavedRouter & { up: boolean })[] = [
    { id: 'r1', name: 'Home router', ip: '192.168.1.250', icon: 'white2c', creds: true, user: 'admin', up: true },
    { id: 'r2', name: 'Living room AP', ip: '192.168.1.2', icon: 'setA3', creds: false, user: '', up: true },
    { id: 'r3', name: 'Upstairs extender', ip: '192.168.1.3', icon: 'black3e', creds: true, user: 'admin', up: false },
    { id: 'r4', name: 'WE modem', ip: '192.168.1.1', icon: 'setA6', creds: false, user: '', up: true },
    { id: 'r5', name: 'Office router', ip: '192.168.1.5', icon: 'graphite3', creds: true, user: 'support', up: true },
    { id: 'r6', name: 'Garage AP', ip: '192.168.1.6', icon: 'setB1', creds: false, user: '', up: true },
    { id: 'r7', name: 'Old modem', ip: '192.168.0.9', icon: 'slate2', creds: false, user: '', up: false },
  ];
  status = new Map<string, RouterStatus>();
  tabs: Tab[] = [];
  active = '';
  overlayReq: OverlayRequest | null = null;
  find: FindResult = { query: '', activeMatch: 0, matches: 0 };
  private seq = 1;
  private subs = new Map<string, Set<(v: unknown) => void>>();
  private layoutCbs = new Set<(l: Layout) => void>();
  private timers: number[] = [];
  private toastTimer = 0;
  private pendingSignIn: { id: string; resolve: (a: SignInAnswer) => void } | null = null;

  constructor(o: { channel: ChannelId; lowResource: boolean }) {
    this.channel = o.channel;
    this.lowResource = o.lowResource;
    for (const r of this.routers) this.status.set(r.id, { id: r.id, status: r.up ? 'online' : 'offline', ms: r.up ? 3 : undefined });
    const t = this.newTabState();
    this.tabs.push(t);
    this.active = t.id;
  }

  // ------------------------------------------------------------------ plumbing
  on(ev: string, cb: (v: unknown) => void): () => void {
    let s = this.subs.get(ev);
    if (!s) this.subs.set(ev, (s = new Set()));
    s.add(cb);
    return () => s!.delete(cb);
  }
  private emit(ev: string, v: unknown): void {
    for (const cb of [...(this.subs.get(ev) ?? [])]) {
      try { cb(clone(v)); } catch (e) {
        // a reloaded view's callbacks throw "freed script"; anything else is a real bug in a view: report it
        if (/freed script|dead object/i.test(String(e))) this.subs.get(ev)!.delete(cb);
        else console.error(`[rp-mock] a view's ${ev} callback threw:`, e);
      }
    }
  }
  onLayout(cb: (l: Layout) => void): void { this.layoutCbs.add(cb); cb(this.layout()); }
  layout(): Layout {
    const t = this.tab();
    return { chromeH: t.view === 'router' ? 130 : 94, showRouter: t.view === 'router', routerIp: t.router?.ip ?? null, overlay: this.overlayReq };
  }
  private relayout(): void { const l = this.layout(); this.layoutCbs.forEach((cb) => cb(l)); }
  private later(fn: () => void, ms: number): void { if (!this.frozen) this.timers.push(window.setTimeout(fn, ms)); }

  /** Role check, same rules as main's ipc-guard. */
  allowed(role: UiRole, path: string, args: unknown[]): boolean {
    const list = ROLE_API[role];
    if (list.includes(path)) return true;
    if (path === 'settings.set' && list.includes('settings.set:appearance')) {
      const patch = (args[0] ?? {}) as Record<string, unknown>;
      return Object.keys(patch).every((k) => ['theme', 'mode', 'zoomPercent', 'hero'].includes(k));
    }
    if (path === 'overlay.open') return list.includes(`overlay.open:${(args[0] as OverlayRequest)?.kind}`);
    return false;
  }

  // ------------------------------------------------------------------ state helpers
  private newTabState(): Tab {
    return { id: 't' + this.seq++, view: 'internal', page: 'start', router: null, progress: null, error: null, banner: null, back: [], fwd: [], run: 0 };
  }
  tab(): Tab { return this.tabs.find((t) => t.id === this.active) ?? this.tabs[0]; }
  private snap(t: Tab): Snap { return { view: t.view, page: t.page, section: t.section, router: t.router }; }
  private titleOf(t: Tab): string {
    if (t.view === 'internal') return t.page === 'start' ? 'New router tab' : t.page === 'routers' ? 'My routers' : t.page === 'settings' ? 'Settings' : 'Welcome to Router Page';
    return t.router?.name ?? 'Router';
  }
  tabInfos(): TabInfo[] {
    return this.tabs.map((t) => ({
      id: t.id, title: this.titleOf(t), active: t.id === this.active, view: t.view,
      page: t.view === 'internal' ? t.page : undefined,
      section: t.view === 'internal' && t.page === 'settings' ? (t.section ?? 'general') : undefined,
      address: t.view === 'internal' ? '' : t.view === 'router' ? `http://${t.router!.ip}/html/status.html` : `http://${t.router!.ip}/`,
      badge: t.view === 'internal' ? { kind: 'local' } : { kind: 'tls', label: MODELS[t.router!.ip] ?? 'TLS 1.0' },
      progress: t.view === 'loading' ? 0.12 + 0.22 * (t.progress?.stages.filter((s) => s.state === 'done').length ?? 0) : t.view === 'error' ? 1 : null,
      failed: t.view === 'error',
      canGoBack: t.back.length > 0, canGoForward: t.fwd.length > 0,
      routerId: t.router?.id ?? null,
    }));
  }
  screenState(t = this.tab()): ScreenState { return { tabId: t.id, progress: t.progress, error: t.error, banner: t.banner }; }
  private route(t = this.tab()): { page: InternalPage | 'loading' | 'error'; section?: SettingsSection } {
    if (t.view === 'loading') return { page: 'loading' };
    if (t.view === 'error') return { page: 'error' };
    return { page: t.page, section: t.page === 'settings' ? (t.section ?? 'general') : undefined };
  }
  /** push everything that changed for the active tab */
  private pushTab(t = this.tab()): void {
    this.emit('tabs', this.tabInfos());
    if (t.id !== this.active) return;
    if (t.view !== 'router') this.emit('route', this.route(t));
    if (t.view === 'loading' && t.progress) this.emit('progress', t.progress);
    if (t.view === 'error' && t.error) this.emit('error', t.error);
    this.emit('banner', t.banner);
    this.emit('diag', this.diagnostics());
    this.relayout();
  }
  private goto(t: Tab, next: Partial<Snap>, push = true): void {
    if (push) { t.back.push(this.snap(t)); t.fwd = []; }
    t.run++;
    Object.assign(t, { progress: null, error: null, banner: null }, next);
  }
  private targetFor(id: string): Target | null {
    const r = this.routers.find((x) => x.id === id);
    return r ? { id: r.id, name: r.name, ip: r.ip, icon: r.icon } : null;
  }
  private tabFor(target: OpenTarget | undefined): Tab {
    if (target === 'newTab' || target === 'newWindow') {
      const t = this.newTabState();
      this.tabs.push(t);
      if (target === 'newWindow') this.toast({ tone: 'ok', text: 'Opened in a new window' });
      return t;
    }
    return this.tab();
  }

  // ------------------------------------------------------------------ opening a router
  private startOpen(t: Tab, target: Target): void {
    this.goto(t, { view: 'loading', router: target });
    const run = t.run;
    const saved = target.id ? this.routers.find((r) => r.id === target.id) : null;
    const creds = !!saved?.creds;
    const up = saved ? saved.up : UP_IPS.has(target.ip);
    t.progress = {
      tabId: t.id,
      router: { name: target.name, ip: target.ip, icon: target.icon },
      stages: [
        { id: 'find', label: `Finding ${target.ip} on your network`, state: 'running' },
        { id: 'tls', label: "Agreeing on the router's old security (TLS 1.0)", state: 'pending' },
        { id: 'signin', label: creds ? `Signing in as ${saved!.user || 'admin'}` : 'Loading the sign-in page', state: 'pending' },
        { id: 'page', label: 'Opening the page', state: 'pending' },
      ],
    };
    this.pushTab(t);
    if (!up) { this.later(() => { if (t.run === run) this.fail(t, target, 'timeout'); }, 2600); return; }
    const step = (i: number) => {
      if (t.run !== run || !t.progress) return;
      t.progress.stages[i].state = 'done';
      const next = t.progress.stages[i + 1];
      if (next) {
        next.state = 'running';
        this.pushTab(t);
        if (next.id === 'signin' && creds && this.settings.security.askBeforeSavedSignIn) {
          this.askSignIn(saved!).then((a) => {
            if (t.run !== run) return;
            (t as Tab & { signedIn?: boolean }).signedIn = a !== 'deny';
            if (a === 'deny') next.label = 'Loading the sign-in page';
            this.later(() => step(i + 1), 700);
          });
          return;
        }
        this.later(() => step(i + 1), 750);
      } else {
        this.later(() => {
          if (t.run !== run) return;
          const auto = creds && (t as Tab & { signedIn?: boolean }).signedIn !== false;
          Object.assign(t, { view: 'router', progress: null, banner: { tabId: t.id, tls: MODELS[target.ip] ?? 'TLS 1.0', signedInAutomatically: auto, user: auto ? saved!.user || 'admin' : null } });
          this.settings = { ...this.settings, recentIps: [target.ip, ...this.settings.recentIps.filter((x) => x !== target.ip)].slice(0, 3) };
          this.emit('settings', this.settings);
          this.pushTab(t);
        }, 650);
      }
    };
    this.later(() => step(0), 650);
  }
  private fail(t: Tab, target: Target, code: OpenError['code']): void {
    if (t.progress) t.progress.stages.forEach((s) => { if (s.state === 'running') s.state = 'failed'; });
    Object.assign(t, {
      view: 'error',
      error: { tabId: t.id, router: { id: target.id, name: target.name, ip: target.ip, icon: target.icon }, code, waitedSeconds: 5, network: NETWORK,
        technical: { error: code === 'timeout' ? 'ERR_CONNECTION_TIMED_OUT' : code === 'bad-response' ? 'ERR_CONTENT_LENGTH_MISMATCH (-354)' : code === 'blocked-public' ? 'ERR_BLOCKED_PUBLIC_ADDRESS' : 'ERR_INVALID_ADDRESS', portsTried: [80, 443], tlsAttempts: ['TLS 1.3', 'TLS 1.2', 'TLS 1.1', 'TLS 1.0'] } },
    });
    this.pushTab(t);
  }
  private askSignIn(r: SavedRouter): Promise<SignInAnswer> {
    return new Promise((resolve) => {
      const id = 'sq' + this.seq++;
      this.pendingSignIn = { id, resolve };
      this.setOverlay({ kind: 'confirmSignIn', requestId: id, routerId: r.id, name: r.name, ip: r.ip, user: r.user || 'admin', reason: 'ask' });
    });
  }

  // ------------------------------------------------------------------ overlay
  private setOverlay(req: OverlayRequest | null): void {
    this.overlayReq = req;
    this.emit('overlay', req);
    this.emit('overlayOpen', req ? { kind: req.kind } : null);
    this.relayout();
  }
  toast(t: Toast): void {
    window.clearTimeout(this.toastTimer);
    this.setOverlay({ kind: 'toast', toast: t });
    if (!this.frozen) this.toastTimer = window.setTimeout(() => { if (this.overlayReq?.kind === 'toast') this.setOverlay(null); }, 2600);
  }
  diagnostics(): DiagnosticsInfo {
    const t = this.tab();
    const ip = t.router?.ip ?? null;
    return {
      tabId: t.id,
      address: t.view === 'internal' ? null : `http://${ip}/`,
      connection: t.view === 'router'
        ? { mode: 'tls-mitm', tlsVersion: MODELS[ip!] ?? 'TLS 1.0', cipher: 'TLS_RSA_WITH_AES_128_CBC_SHA', rung: 3, certProblems: ['Self-signed', 'SHA-1 signature', 'Expired 2019-06-30'], certSubject: 'CN=HG531', certValidTo: '2019-06-30', handshakeMs: 41 }
        : null,
      network: NETWORK,
      app: { version: '0.1.0', channel: this.channel, installKind: 'installed', lowResource: this.lowResource, hardwareAcceleration: true },
    };
  }

  // ------------------------------------------------------------------ the bridge implementation
  readonly api: Record<string, (...a: any[]) => unknown> = {
    'app.openLink': (): void => undefined,
    'app.info': (): AppInfo => ({
      version: '0.1.0', channel: this.channel, installKind: 'installed', electron: this.channel === 'modern' ? '42.11.18' : '22.3.27', chromium: this.channel === 'modern' ? '148.0.0.0' : '108.0.5359.215', webgl3d: this.channel === 'modern', lowResource: this.lowResource,
      credits: [
        { title: 'ROUTER (3D model)', author: 'ReZuSZverus', license: 'CC BY 4.0', url: 'https://sketchfab.com/' },
        { title: 'Router We (3D model)', author: 'AmrTi70', license: 'CC BY 4.0', url: 'https://sketchfab.com/' },
        { title: 'Router with antennas (3D model)', author: 'assetfactory', license: 'Sketchfab Standard' },
        { title: 'Plus Jakarta Sans', author: 'Tokotype', license: 'SIL Open Font License 1.1' },
        { title: 'Cairo', author: 'The Cairo Project Authors', license: 'SIL Open Font License 1.1' },
      ],
    }),
    'settings.get': () => this.settings,
    'settings.set': (p: SettingsPatch) => {
      this.settings = { ...this.settings, ...p, security: { ...this.settings.security, ...(p.security ?? {}) } } as Settings;
      this.emit('settings', this.settings);
      return this.settings;
    },
    'settings.onChange': (cb: (s: Settings) => void) => this.on('settings', cb as (v: unknown) => void),
    'routers.list': () => this.routers.map(({ up: _u, ...r }) => r),
    'routers.save': (d: RouterDraft): SaveResult => {
      const name = d.name.trim(), ip = d.ip.trim();
      if (!name) return { ok: false, field: 'name', message: 'Add a name and an IP.' };
      if (!isIPv4(ip)) return { ok: false, field: 'ip', message: "That IP doesn't look right." };
      if (!isPrivate(ip)) return { ok: false, field: 'ip', message: 'Only local addresses (like 192.168.x.x) can be saved.' };
      const old = d.id ? this.routers.find((r) => r.id === d.id) : undefined;
      const owner = this.routers.find((r) => r.ip === ip && r.id !== d.id);
      if (owner) return { ok: false, field: 'ip', message: `Already saved as ${owner.name}` };
      if (d.rememberSignIn && !old?.creds && !d.password) return { ok: false, field: 'password', message: 'Add the password to save the sign-in.' };
      const creds = d.rememberSignIn;
      const r = old ?? { id: 'r' + this.seq++, up: UP_IPS.has(ip) } as SavedRouter & { up: boolean };
      Object.assign(r, { name, ip, icon: d.icon, creds, user: creds ? (d.user ?? '').trim() : '' });
      if (old && old.ip !== ip) r.up = UP_IPS.has(ip);
      if (!old) this.routers.push(r);
      this.status.set(r.id, { id: r.id, status: r.up ? 'online' : 'offline', ms: r.up ? 3 : undefined });
      this.emit('routers', this.api['routers.list']());
      this.emit('status', [...this.status.values()]);
      const { up: _u, ...pub } = r;
      return { ok: true, router: pub };
    },
    'routers.remove': (id: string) => { this.routers = this.routers.filter((r) => r.id !== id); this.emit('routers', this.api['routers.list']()); },
    'routers.forgetSignIn': (id: string) => {
      const r = this.routers.find((x) => x.id === id);
      if (r) { r.creds = false; r.user = ''; }
      this.emit('routers', this.api['routers.list']());
    },
    'routers.check': (ids?: string[]) => {
      const list = this.routers.filter((r) => !ids || ids.includes(r.id)).map((r) => ({ id: r.id, status: r.up ? 'online' : 'offline', ms: r.up ? 3 : undefined }) as RouterStatus);
      list.forEach((s) => this.status.set(s.id, s));
      this.emit('status', [...this.status.values()]);
      return list;
    },
    'routers.onChange': (cb: (l: SavedRouter[]) => void) => this.on('routers', cb as (v: unknown) => void),
    'routers.onStatus': (cb: (s: RouterStatus[]) => void) => { const off = this.on('status', cb as (v: unknown) => void); queueMicrotask(() => cb(clone([...this.status.values()]))); return off; },
    'routers.copyIp': (id: string) => { const r = this.routers.find((x) => x.id === id); try { void navigator.clipboard?.writeText(r?.ip ?? ''); } catch { /* preview */ } },
    'network.info': () => NETWORK,
    'network.scan': () => new Promise<FoundRouter[]>((res) => {
      const found: FoundRouter[] = [
        { ip: '192.168.1.250', label: 'Huawei HG531 · Wi-Fi', tls: 'Legacy TLS 1.0', savedId: null },
        { ip: '192.168.1.1', label: 'Gateway · Wi-Fi adapter', tls: 'HTTPS', savedId: null },
        { ip: '192.168.0.1', label: 'Gateway · Ethernet', tls: 'HTTP', savedId: null },
        { ip: '192.168.1.4', label: 'Huawei extender', tls: 'Legacy TLS 1.0', savedId: null },
      ].map((f) => ({ ...f, savedId: this.routers.find((r) => r.ip === f.ip)?.id ?? null }));
      if (this.frozen) res(found); else window.setTimeout(() => res(found), 1600);
    }),
    'nav.open': (input: string, target?: OpenTarget) => {
      const ip = input.trim().replace(/^https?:\/\//, '').replace(/\/.*$/, '');
      const saved = this.routers.find((r) => r.ip === ip);
      const t = this.tabFor(target);
      if (target !== 'newTab') this.active = t.id;
      const tgt: Target = saved ? { id: saved.id, name: saved.name, ip, icon: saved.icon } : { id: null, name: ip || input, ip: ip || input, icon: null };
      if (!isIPv4(ip)) { this.goto(t, { view: 'loading', router: tgt }); this.fail(t, tgt, 'invalid-address'); return; }
      if (!isPrivate(ip)) { this.goto(t, { view: 'loading', router: tgt }); this.fail(t, tgt, 'blocked-public'); return; }
      this.startOpen(t, tgt);
    },
    'nav.openRouter': (id: string, target?: OpenTarget) => {
      const tgt = this.targetFor(id);
      if (!tgt) return;
      const t = this.tabFor(target);
      if (!target || target === 'current') this.active = t.id;
      this.startOpen(t, tgt);
      if (target === 'newTab') { this.emit('tabs', this.tabInfos()); this.toast({ tone: 'ok', text: `${tgt.name} opened in a new tab` }); }
    },
    'nav.back': () => { const t = this.tab(); const s = t.back.pop(); if (!s) return; t.fwd.push(this.snap(t)); this.goto(t, { ...s, view: s.view === 'loading' || s.view === 'error' || s.view === 'router' ? 'internal' : s.view }, false); this.pushTab(t); },
    'nav.forward': () => { const t = this.tab(); const s = t.fwd.pop(); if (!s) return; t.back.push(this.snap(t)); this.goto(t, { ...s, view: s.view === 'internal' ? 'internal' : 'internal' }, false); this.pushTab(t); },
    'nav.reload': () => { const t = this.tab(); if (t.view === 'internal') this.pushTab(t); else if (t.router) { t.back.pop(); this.startOpen(t, t.router.id ? this.targetFor(t.router.id) ?? t.router : t.router); } },
    'nav.home': () => { const t = this.tab(); this.goto(t, { view: 'internal', page: 'start', router: null }); this.pushTab(t); },
    'nav.showPage': (page: InternalPage, target?: OpenTarget, section?: SettingsSection) => {
      const t = this.tabFor(target);
      this.active = t.id;
      this.goto(t, { view: 'internal', page, section, router: null });
      if (this.overlayReq && this.overlayReq.kind !== 'toast') this.setOverlay(null);
      this.pushTab(t);
    },
    'nav.useFoundIp': (routerId: string, ip: string) => {
      const r = this.routers.find((x) => x.id === routerId);
      if (!r) return;
      r.ip = ip; r.up = true;
      this.status.set(r.id, { id: r.id, status: 'online', ms: 3 });
      this.emit('routers', this.api['routers.list']());
      this.toast({ tone: 'ok', text: `${r.name} now uses ${ip}` });
      const t = this.tab();
      t.back.pop();
      this.startOpen(t, this.targetFor(r.id)!);
    },
    'tabs.newTab': () => { const t = this.newTabState(); this.tabs.push(t); this.active = t.id; if (this.overlayReq && this.overlayReq.kind !== 'toast') this.setOverlay(null); this.pushTab(t); },
    'tabs.close': (id: string) => {
      if (this.tabs.length === 1) { const t = this.tabs[0]; this.goto(t, { view: 'internal', page: 'start', router: null }, false); t.back = []; this.pushTab(t); return; }
      const i = this.tabs.findIndex((t) => t.id === id);
      this.tabs.splice(i, 1);
      if (this.active === id) this.active = this.tabs[Math.max(0, i - 1)].id;
      this.pushTab();
    },
    'tabs.activate': (id: string) => { this.active = id; this.pushTab(); },
    'tabs.move': (id: string, index: number) => {
      const i = this.tabs.findIndex((t) => t.id === id);
      if (i < 0) return;
      const [t] = this.tabs.splice(i, 1);
      this.tabs.splice(Math.max(0, Math.min(index, this.tabs.length)), 0, t);
      this.pushTab();
    },
    // the preview has one window: a tab dropped outside the strip stays
    'tabs.detach': () => this.pushTab(),
    'tabs.dragPreview': () => undefined,
    'tabs.onChange': (cb: (t: TabInfo[]) => void) => { const off = this.on('tabs', cb as (v: unknown) => void); queueMicrotask(() => cb(clone(this.tabInfos()))); return off; },
    'screen.getCurrent': () => this.screenState(),
    // ScreenState has no route, so a freshly mounted page learns it from the first push (see FIDELITY.md)
    'screen.onRoute': (cb: (r: unknown) => void) => { const off = this.on('route', cb); const t = this.tab(); if (t.view !== 'router') queueMicrotask(() => cb(clone(this.route(t)))); return off; },
    'screen.onProgress': (cb: (p: OpenProgress) => void) => this.on('progress', cb as (v: unknown) => void),
    'screen.onError': (cb: (e: OpenError) => void) => this.on('error', cb as (v: unknown) => void),
    'screen.onBanner': (cb: (b: PageBanner | null) => void) => { const off = this.on('banner', cb as (v: unknown) => void); queueMicrotask(() => cb(clone(this.tab().banner))); return off; },
    'overlay.open': (req: OverlayRequest) => this.setOverlay(req),
    'overlay.onRequest': (cb: (r: OverlayRequest | null) => void) => { const off = this.on('overlay', cb as (v: unknown) => void); queueMicrotask(() => cb(clone(this.overlayReq))); return off; },
    'overlay.onOpenChange': (cb: (o: unknown) => void) => { const off = this.on('overlayOpen', cb); queueMicrotask(() => cb(this.overlayReq ? { kind: this.overlayReq.kind } : null)); return off; },
    'overlay.close': () => { if (this.overlayReq?.kind === 'find') this.find = { query: '', activeMatch: 0, matches: 0 }; this.setOverlay(null); },
    'overlay.toast': (t: Toast) => this.toast(t),
    'overlay.respondSignIn': (id: string, a: SignInAnswer) => {
      if (this.pendingSignIn?.id === id) { const p = this.pendingSignIn; this.pendingSignIn = null; p.resolve(a); }
      this.setOverlay(null);
    },
    'find.open': () => this.setOverlay({ kind: 'find' }),
    'find.query': (q: string) => { this.find = { query: q, matches: q.trim() ? 7 : 0, activeMatch: q.trim() ? 1 : 0 }; this.emit('find', this.find); },
    'find.next': () => { const f = this.find; if (f.matches) { f.activeMatch = (f.activeMatch % f.matches) + 1; this.emit('find', f); } },
    'find.prev': () => { const f = this.find; if (f.matches) { f.activeMatch = ((f.activeMatch + f.matches - 2) % f.matches) + 1; this.emit('find', f); } },
    'find.close': () => { this.find = { query: '', activeMatch: 0, matches: 0 }; this.setOverlay(null); },
    'find.onResult': (cb: (r: FindResult) => void) => { const off = this.on('find', cb as (v: unknown) => void); queueMicrotask(() => cb(clone(this.find))); return off; },
    'diagnostics.get': () => this.diagnostics(),
    'diagnostics.onChange': (cb: (d: DiagnosticsInfo) => void) => this.on('diag', cb as (v: unknown) => void),
    'diagnostics.copyReport': () => { this.toast({ tone: 'ok', text: 'Report copied' }); },
    'browser.zoom': (d: -1 | 0 | 1) => { const z = d === 0 ? 100 : Math.max(50, Math.min(200, this.settings.zoomPercent + d * 10)); this.api['settings.set']({ zoomPercent: z }); },
    'browser.fullscreen': () => this.setOverlay(null),
    'browser.print': () => this.setOverlay(null),
    'browser.clearBrowsingData': () => this.toast({ tone: 'ok', text: 'Browsing data cleared' }),
    'browser.help': () => this.api['nav.showPage']('onboarding'),
    'browser.exit': () => this.setOverlay(null),
    'window.minimize': () => undefined,
    'window.toggleMaximize': () => { this.maximized = !this.maximized; this.emit('maximized', this.maximized); },
    'window.close': () => undefined,
    'window.onMaximized': (cb: (m: boolean) => void) => { const off = this.on('maximized', cb as (v: unknown) => void); queueMicrotask(() => cb(this.maximized)); return off; },
    'updater.getState': () => clone(this.updaterState),
    'updater.onChange': (cb: (s: UpdaterState) => void) => { const off = this.on('updater', cb as (v: unknown) => void); queueMicrotask(() => cb(clone(this.updaterState))); return off; },
    'updater.checkNow': () => clone(this.updaterState),
    'updater.download': () => clone(this.updaterState),
    'updater.cancel': () => undefined,
    'updater.apply': () => clone(this.updaterState),
    'updater.reveal': () => clone(this.updaterState),
    'updater.openNotes': () => undefined,
  };

  /** One call from a view. Throws like ipc-guard when the role may not make it. */
  call(role: UiRole, path: string, args: unknown[]): unknown {
    if (!this.allowed(role, path, args)) throw new Error(`[rp-mock] role "${role}" may not call ${path}${path === 'overlay.open' ? ':' + (args[0] as OverlayRequest)?.kind : ''}`);
    const fn = this.api[path];
    if (!fn) throw new Error(`[rp-mock] not implemented: ${path}`);
    // tabs/screen/route pushes after a call should reach every view (mirrors main pushing after IPC)
    return fn(...clone(args as unknown[]).map((a, i) => (typeof args[i] === 'function' ? args[i] : a)));
  }

  // ------------------------------------------------------------------ preview scenarios (screenshots)
  /** Puts the hub into a fixed, timer-free state for one screenshot. */
  scenario(name: string): void {
    this.frozen = true;
    this.timers.forEach((x) => clearTimeout(x));
    this.timers = [];
    window.clearTimeout(this.toastTimer);
    this.setOverlay(null);
    // a throwaway route first, so the page view resets its per-screen state even when the screen repeats
    this.emit('route', { page: 'loading' });
    const t = this.newTabState();
    const t2 = this.newTabState();
    const home = this.targetFor('r1')!;
    const ext = this.targetFor('r3')!;
    this.tabs = [t];
    this.active = t.id;
    const [base, ...rest] = name.split(':');
    const sec = rest[0] as SettingsSection | undefined;
    switch (base) {
      case 'start': break;
      case 'routers': t.page = 'routers'; break;
      case 'settings': t.page = 'settings'; t.section = sec ?? 'security'; break;
      case 'onboarding': t.page = 'onboarding'; break;
      case 'loading': {
        t.view = 'loading'; t.router = home;
        const k = Number(rest[0] ?? 1);
        t.progress = { tabId: t.id, router: { name: home.name, ip: home.ip, icon: home.icon }, stages: [
          { id: 'find', label: `Finding ${home.ip} on your network`, state: k > 0 ? 'done' : 'running' },
          { id: 'tls', label: "Agreeing on the router's old security (TLS 1.0)", state: k > 1 ? 'done' : k === 1 ? 'running' : 'pending' },
          { id: 'signin', label: 'Signing in as admin', state: k > 2 ? 'done' : k === 2 ? 'running' : 'pending' },
          { id: 'page', label: 'Opening the page', state: k > 3 ? 'done' : k === 3 ? 'running' : 'pending' },
        ] };
        break;
      }
      case 'error': t.view = 'error'; t.router = ext; this.fail(t, ext, rest[0] === 'bad-response' ? 'bad-response' : 'timeout'); break;
      case 'router': t.view = 'router'; t.router = home; t.banner = { tabId: t.id, tls: 'TLS 1.0', signedInAutomatically: true, user: 'admin' }; this.tabs.push(t2); t2.page = 'routers'; break;
      default: break;
    }
    if (base === 'router') this.tabs = [t2, t];
    this.emit('settings', this.settings);
    this.emit('routers', this.api['routers.list']());
    this.emit('status', [...this.status.values()]);
    this.pushTab(t);
    const anchor = (x: number, y: number, w = 36, h2 = 36) => ({ x, y, width: w, height: h2 });
    const ov: Record<string, OverlayRequest> = {
      menu: { kind: 'mainMenu', anchor: anchor(1232, 50) },
      routerMenu: { kind: 'routerMenu', routerId: 'r1', anchor: anchor(236, 252, 0, 0) },
      dialogAdd: { kind: 'routerDialog', routerId: null },
      dialogEdit: { kind: 'routerDialog', routerId: 'r1' },
      diagnostics: { kind: 'diagnostics', anchor: anchor(1148, 50) },
      confirmAsk: { kind: 'confirmSignIn', requestId: 'sq0', routerId: 'r1', name: 'Home router', ip: '192.168.1.250', user: 'admin', reason: 'ask' },
      confirmCert: { kind: 'confirmSignIn', requestId: 'sq0', routerId: 'r1', name: 'Home router', ip: '192.168.1.250', user: 'admin', reason: 'cert-changed' },
      find: { kind: 'find' },
      toast: { kind: 'toast', toast: { tone: 'ok', text: 'Home router opened in a new tab' } },
      toastBad: { kind: 'toast', toast: { tone: 'bad', text: "Can't reach Upstairs extender at 192.168.1.3" } },
    };
    const o = rest.find((x) => ov[x]) ?? (ov[rest[1]] ? rest[1] : null);
    if (o) {
      if (o === 'find') { this.find = { query: 'wlan', matches: 7, activeMatch: 2 }; }
      this.setOverlay(ov[o]);
      if (o === 'find') this.emit('find', this.find);
    } else this.setOverlay(null);
  }
  /** Back to live behaviour (timers on). */
  live(): void { this.frozen = false; }
}

declare global { interface Window { __rpHub?: Hub } }
