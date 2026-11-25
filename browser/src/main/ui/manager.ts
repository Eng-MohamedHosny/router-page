/**
 * App-wide half of the new UI: the windows, the guarded IPC handlers, the broadcasts of settings and
 * routers, reachability polling, the network scan, and routing the router session's events (401,
 * responses, blocked navigations) to the window that owns the view.
 */
import { app, clipboard, ipcMain, nativeTheme, shell, type IpcMainEvent, type IpcMainInvokeEvent, type WebContents } from 'electron';
import fs from 'node:fs';
import path from 'node:path';
import type { FoundRouter, InternalPage, RouterStatus, SettingsSection, UiRole } from '../../shared/contract';
import { allMethods, INVOKE, isEvent } from '../../preload/api';
import { isMethodAllowed } from '../ipc-guard';
import type { NavigationDecision } from '../net-policy';
import { confirmOpenExternal } from '../security';
import { defaultLadderCache } from '../tls-ladder';
import { reach } from '../net/reach';
import { scanCandidates, scanNetwork } from '../net/scan';
import type { AuthChallenge } from '../signin/session';
import * as v from '../validate';
import { AppWindow, type OpenRequest, type WindowHost } from './window';
import type { Services } from './services';

const POLL_MS = 10_000;
const CHECK_TIMEOUT_MS = 2500;
const MAX_WINDOWS = 8;

const HELP_TEXT = `Router Page
===========

Router Page opens the admin page of your router, including old ones that current browsers refuse
(TLS 1.0 / 1.1, expired and self-signed certificates). The relaxed security applies only to
addresses on your local network.

- Type your router's IP address (for example 192.168.1.1) and press Enter, or pick a saved router.
- My routers keeps names, icons and an optional saved sign-in (encrypted by Windows).
- Shortcuts: Ctrl+T new tab, Ctrl+W close tab, Ctrl+Shift+O My routers, Ctrl+D add a router,
  Ctrl+F find, Ctrl+P print, Ctrl+Shift+Del clear browsing data, F5 reload, F11 full screen.
- Problems: open the diagnostics button in the toolbar, choose "Copy report" and send it with
  your description. The report contains no passwords or cookies.
`;

type Handler = (w: AppWindow, args: unknown[]) => unknown;

export class WindowManager implements WindowHost {
  private readonly windows = new Map<number, AppWindow>();
  private nextId = 1;
  private readonly statuses = new Map<string, RouterStatus>();
  private poll: ReturnType<typeof setInterval> | undefined;
  private pollSoon: ReturnType<typeof setTimeout> | undefined;
  private lastCheck = 0;
  private scanning: Promise<FoundRouter[]> | undefined;
  onSandboxReport?: (r: { sandboxed: boolean; contextIsolated: boolean }) => void;
  onWindowShown?: () => void;

  constructor(private readonly s: Services) {
    this.registerIpc();
    s.settings.onChange((next, previous) => {
      const a = next.security;
      const b = previous.security;
      if (a.allowLegacyTls !== b.allowLegacyTls || a.acceptOldCerts !== b.acceptOldCerts) this.securityChanged();
      for (const w of this.windows.values()) w.onSettings();
    });
    nativeTheme.on('updated', () => s.settings.notify());
    s.routers.onChange((list) => {
      for (const id of [...this.statuses.keys()]) if (!list.some((r) => r.id === id)) this.statuses.delete(id);
      this.broadcast('routers.onChange', list);
      this.visibilityChanged(true);
    });
    s.diagnostics.on('update', () => {
      for (const w of this.windows.values()) w.diagnosticsChanged();
    });
    this.poll = setInterval(() => {
      if (this.statusesVisible()) void this.check(undefined, false);
    }, POLL_MS);
    this.poll.unref?.();
  }

  dispose(): void {
    clearInterval(this.poll);
    clearTimeout(this.pollSoon);
  }

  // ---------------------------------------------------------------- windows

  createWindow(open?: OpenRequest | { page: InternalPage; section?: SettingsSection }): AppWindow {
    if (this.windows.size >= MAX_WINDOWS) {
      const last = [...this.windows.values()].at(-1)!;
      last.window.focus();
      return last;
    }
    const id = this.nextId++;
    const w = new AppWindow(id, this.s, this, open);
    this.windows.set(id, w);
    w.window.once('show', () => this.onWindowShown?.());
    return w;
  }

  all(): AppWindow[] {
    return [...this.windows.values()];
  }

  closed(win: AppWindow): void {
    this.windows.delete(win.id);
  }

  ipInUse(ip: string, except: object): boolean {
    return this.all().some((w) => w.showsIp(ip, except));
  }

  private broadcast(event: string, value: unknown): void {
    for (const w of this.windows.values()) w.emit(event, value);
  }

  // ---------------------------------------------------------------- router session hooks

  private windowFor(webContentsId: number | undefined): AppWindow | undefined {
    return webContentsId === undefined ? undefined : this.all().find((w) => w.ownsRouterContents(webContentsId));
  }

  answerRouterAuth(wc: WebContents | undefined | null, url: string, challenge: AuthChallenge) {
    const w = wc ? this.windowFor(wc.id) : undefined;
    return w ? w.answerAuth(wc!.id, url, challenge) : Promise.resolve(null);
  }

  onRouterResponse(webContentsId: number | undefined, url: string, status: number, resourceType: string, proxyReason?: string): void {
    this.windowFor(webContentsId)?.onRouterResponse(webContentsId!, url, status, resourceType, proxyReason);
  }

  onBlockedNavigation(url: string, decision: NavigationDecision, webContentsId?: number): void {
    const w = this.windowFor(webContentsId);
    if (w) return w.onBlockedNavigation(webContentsId, url, decision);
    // a popup of a router page
    if (decision.action === 'external') void confirmOpenExternal(this.all()[0]?.window, url);
  }

  // ---------------------------------------------------------------- reachability

  private statusesVisible(): boolean {
    return this.all().some((w) => {
      const p = w.visiblePage();
      return p === 'start' || p === 'routers';
    });
  }

  /** A window switched to a screen that shows status dots: refresh them soon. */
  visibilityChanged(force = false): void {
    if (this.pollSoon) return;
    this.pollSoon = setTimeout(() => {
      this.pollSoon = undefined;
      if (!this.statusesVisible()) return;
      const unchecked = this.s.routers.list().some((r) => !this.statuses.has(r.id));
      if (unchecked || (force && this.s.routers.list().length) || Date.now() - this.lastCheck > POLL_MS / 2) {
        void this.check(undefined, false);
      }
    }, 100);
    this.pollSoon.unref?.();
  }

  private statusList(): RouterStatus[] {
    return this.s.routers.list().map((r) => this.statuses.get(r.id) ?? { id: r.id, status: 'checking' });
  }

  async check(ids?: string[], announce = true): Promise<RouterStatus[]> {
    const wanted = this.s.routers.list().filter((r) => !ids || ids.includes(r.id));
    this.lastCheck = Date.now();
    if (announce && wanted.length) {
      for (const r of wanted) this.statuses.set(r.id, { id: r.id, status: 'checking' });
      this.broadcast('routers.onStatus', this.statusList());
    }
    const queue = [...wanted];
    const results: RouterStatus[] = [];
    const worker = async () => {
      for (let r = queue.shift(); r; r = queue.shift()) {
        const ports = this.s.portsFor(r.ip);
        // saved routers are private addresses only (validate.routerIp), so this stays on the LAN
        const found = await reach(r.ip, [ports.https, ports.http], { timeoutMs: CHECK_TIMEOUT_MS, graceMs: 50 });
        const status: RouterStatus = found.open.length
          ? { id: r.id, status: 'online', ms: Math.max(1, found.ms ?? 1) }
          : { id: r.id, status: 'offline' };
        this.statuses.set(r.id, status);
        results.push(status);
      }
    };
    await Promise.all(Array.from({ length: Math.min(6, queue.length) }, worker));
    this.broadcast('routers.onStatus', this.statusList());
    return wanted.flatMap((r) => results.find((x) => x.id === r.id) ?? []);
  }

  private scan(): Promise<FoundRouter[]> {
    this.scanning ??= (async () => {
      const security = this.s.settings.get().security;
      const candidates = this.s.test.scanCandidates ?? scanCandidates(await this.s.network());
      return scanNetwork({
        candidates,
        portsFor: this.s.portsFor,
        savedIdFor: (ip) => this.s.routers.byIp(ip)[0]?.id ?? null,
        ladder: {
          ...(security.allowLegacyTls ? {} : { minVersion: 'TLSv1.2' as const }),
          ...(security.acceptOldCerts ? {} : { requireValidCert: true }),
        },
      });
    })().finally(() => (this.scanning = undefined));
    return this.scanning;
  }

  // ---------------------------------------------------------------- browser actions

  private securityChanged(): void {
    // new rules apply to new connections: close the ones made under the old rules
    defaultLadderCache.clear();
    this.s.proxy.dropConnections();
    const session = this.s.routerSession as unknown as { closeAllConnections?: () => Promise<void> };
    void session.closeAllConnections?.();
  }

  async clearBrowsingData(): Promise<void> {
    await this.s.routerSession.clearStorageData();
    await this.s.routerSession.clearCache();
    await this.s.routerSession.clearAuthCache();
  }

  help(): void {
    const file = path.join(this.s.userDataDir, 'help.txt');
    try {
      fs.writeFileSync(file, HELP_TEXT.replace(/\n/g, '\r\n'));
      if (!this.s.testMode) void shell.openPath(file);
    } catch (e) {
      this.s.log(`help: ${(e as Error).message}`);
    }
  }

  exit(): void {
    app.quit();
  }

  private forgetSecretsInSession(): void {
    // Chromium keeps answered HTTP credentials: drop them whenever a saved sign-in changes
    void this.s.routerSession.clearAuthCache();
  }

  // ---------------------------------------------------------------- IPC

  private handlers(): Record<string, Handler> {
    const s = this.s;
    const routerId = (x: unknown) => {
      const id = v.id(x);
      return id && s.routers.get(id) ? id : null;
    };
    const tabId = (x: unknown) => v.id(x);
    const request = (x: unknown): OpenRequest | null => {
      const input = v.str(x, v.LIMITS.address)?.trim();
      return input ? { input } : null;
    };
    return {
      'app.info': () => s.appInfo(),
      'settings.get': () => s.settings.get(),
      'settings.set': (_w, [patch]) => s.settings.apply(patch),
      'routers.list': () => s.routers.list(),
      'routers.save': async (_w, [draft]) => {
        await s.network(); // a password is bound to the network it is saved on: read it fresh
        const result = s.routers.save(draft);
        if (result.ok) this.forgetSecretsInSession();
        return result;
      },
      'routers.remove': (_w, [x]) => {
        const id = routerId(x);
        if (id && s.routers.remove(id)) this.forgetSecretsInSession();
      },
      'routers.forgetSignIn': (_w, [x]) => {
        const id = routerId(x);
        if (id && s.routers.forgetSignIn(id)) this.forgetSecretsInSession();
      },
      'routers.check': (_w, [ids]) =>
        this.check(Array.isArray(ids) ? ids.slice(0, v.LIMITS.maxRouters).flatMap((x) => v.id(x) ?? []) : undefined),
      'routers.copyIp': (_w, [x]) => {
        const id = routerId(x);
        if (id) clipboard.writeText(s.routers.get(id)!.ip);
      },
      'network.info': () => s.network(),
      'network.scan': () => this.scan(),
      'nav.open': (w, [input, target]) => {
        const r = request(input);
        if (r) w.navigate(r, v.openTarget(target));
      },
      'nav.openRouter': (w, [x, target]) => {
        const id = routerId(x);
        if (id) w.navigate({ routerId: id }, v.openTarget(target));
      },
      'nav.back': (w) => w.back(),
      'nav.forward': (w) => w.forward(),
      'nav.reload': (w) => w.reload(),
      'nav.home': (w) => w.home(),
      'nav.showPage': (w, [page, target, section]) => {
        const p = v.page(page);
        if (p) w.showPage(p, v.openTarget(target), v.section(section));
      },
      'nav.useFoundIp': (w, [x, ip]) => {
        const id = routerId(x);
        const address = v.routerIp(ip, s.testMode);
        if (id && address) w.useFoundIp(id, address);
      },
      'tabs.newTab': (w) => void w.newTab(),
      'tabs.close': (w, [x]) => {
        const id = tabId(x);
        if (id) w.closeTab(id);
      },
      'tabs.activate': (w, [x]) => {
        const id = tabId(x);
        if (id) w.activate(id);
      },
      'screen.getCurrent': (w) => w.screenState(),
      'overlay.open': (w, [raw]) => {
        const req = v.overlayRequest(raw);
        if (req) w.openOverlay(req);
      },
      'overlay.close': (w) => w.overlay.close(),
      'overlay.toast': (w, [raw]) => {
        const toast = v.toast(raw);
        if (toast) w.toast(toast);
      },
      'overlay.respondSignIn': (w, [requestId, answer]) => {
        const id = v.id(requestId);
        const a = v.signInAnswer(answer);
        if (id && a) w.overlay.respond(id, a);
      },
      'find.open': (w) => w.findOpen(),
      'find.query': (w, [text]) => {
        const t = v.str(text, v.LIMITS.findQuery);
        if (t !== null) w.findQuery(t);
      },
      'find.next': (w) => w.findStep(true),
      'find.prev': (w) => w.findStep(false),
      'find.close': (w) => w.findClose(),
      'diagnostics.get': (w) => w.diagnosticsInfo(),
      'diagnostics.copyReport': (w) => w.copyReport(),
      'browser.zoom': (w, [delta]) => {
        if (delta === -1 || delta === 0 || delta === 1) w.zoom(delta);
      },
      'browser.fullscreen': (w) => w.fullscreen(),
      'browser.print': (w) => w.print(),
      'browser.clearBrowsingData': (w) => w.clearBrowsingData(),
      'browser.help': () => this.help(),
      'browser.exit': () => this.exit(),
      'window.minimize': (w) => w.window.minimize(),
      'window.toggleMaximize': (w) => (w.window.isMaximized() ? w.window.unmaximize() : w.window.maximize()),
      'window.close': (w) => w.window.close(),
    };
  }

  /** The window of a trusted sender whose role may call `method`, else null. */
  private authorize(event: IpcMainEvent | IpcMainInvokeEvent, method: string, args: unknown[]): { w: AppWindow; role: UiRole } | null {
    const identity = this.s.registry.identify(event);
    if (!identity || !isMethodAllowed(identity.role, method, args)) {
      this.s.log(`ipc rejected: ${method} from ${identity?.role ?? 'unknown sender'}`);
      return null;
    }
    const w = this.windows.get(identity.windowId);
    return w ? { w, role: identity.role } : null;
  }

  private registerIpc(): void {
    const handlers = this.handlers();
    for (const method of allMethods()) {
      if (isEvent(method)) continue;
      const handler = handlers[method];
      if (!handler) throw new Error(`no IPC handler for ${method}`);
      if (INVOKE.has(method)) {
        ipcMain.handle(`rp:${method}`, (event, ...args) => {
          const ok = this.authorize(event, method, args);
          if (!ok) throw new Error(`not allowed: ${method}`);
          return handler(ok.w, args);
        });
      } else {
        ipcMain.on(`rp:${method}`, (event, ...args) => {
          const ok = this.authorize(event, method, args);
          if (!ok) return;
          try {
            handler(ok.w, args);
          } catch (e) {
            this.s.log(`ipc ${method}: ${(e as Error).stack ?? e}`);
          }
        });
      }
    }

    ipcMain.on('rp:subscribe', (event, name: unknown) => {
      if (typeof name !== 'string' || !isEvent(name)) return;
      const ok = this.authorize(event, name, []);
      if (!ok) return;
      const send = (value: unknown) => {
        if (!event.sender.isDestroyed()) event.sender.send(`rp:event:${name}`, value);
      };
      if (name === 'settings.onChange') send(this.s.settings.get());
      else if (name === 'routers.onChange') send(this.s.routers.list());
      else if (name === 'routers.onStatus') send(this.statusList());
      else ok.w.replay(name, event.sender);
    });

    ipcMain.on('rp:sandbox-report', (event, r: unknown) => {
      const identity = this.s.registry.identify(event);
      if (identity?.role !== 'chrome' || !r || typeof r !== 'object') return;
      const o = r as Record<string, unknown>;
      const report = { sandboxed: o.sandboxed === true, contextIsolated: o.contextIsolated === true };
      const w = this.windows.get(identity.windowId);
      if (w) w.sandboxReport = report;
      this.onSandboxReport?.(report);
    });
  }
}
