/**
 * App-wide half of the new UI: the windows, the guarded IPC handlers, the broadcasts of settings and
 * routers, reachability polling, the network scan, and routing the router session's events (401,
 * responses, blocked navigations) to the window that owns the view.
 */
import { app, clipboard, ipcMain, shell, nativeTheme, screen, type IpcMainEvent, type IpcMainInvokeEvent, type WebContents } from 'electron';
import type { AuthorLink, FoundRouter, RouterStatus, UiRole } from '../../shared/contract';

/** The About page's profile buttons. Fixed here so the renderer can never pick the URL. */
const AUTHOR_LINKS: Record<AuthorLink, string> = {
  github: 'https://github.com/Eng-MohamedHosny',
  linkedin: 'https://www.linkedin.com/in/eng-mohamedhosny',
};
import { allMethods, INVOKE, isEvent } from '../../preload/api';
import { isMethodAllowed, isTrustedSender } from '../ipc-guard';
import type { NavigationDecision } from '../net-policy';
import { confirmOpenExternal } from '../security';
import { defaultLadderCache } from '../tls-ladder';
import { reach } from '../net/reach';
import { scanCandidates, scanNetwork } from '../net/scan';
import type { AuthChallenge } from '../signin/session';
import * as v from '../validate';
import { AppWindow, MAX_TABS, type OpenRequest, type Tab, type WindowHost, type WindowStart } from './window';
import { replay } from './replay';
import { dragAction, resolveDrop, tearOffPosition, type DropCandidate } from './tab-drag';
import { DragPreview } from './drag-preview';
import { mainStrings } from './strings-main';
import { isRtl } from '../../shared/locale';
import type { Services } from './services';

const POLL_MS = 10_000;
const CHECK_TIMEOUT_MS = 2500;
export const MAX_WINDOWS = 8;

type Handler = (w: AppWindow, args: unknown[]) => unknown;

export class WindowManager implements WindowHost {
  private readonly windows = new Map<number, AppWindow>();
  /** window ids, the most recently focused first: which window is on top where two overlap */
  private recent: number[] = [];
  private nextId = 1;
  private readonly statuses = new Map<string, RouterStatus>();
  private poll: ReturnType<typeof setInterval> | undefined;
  private pollSoon: ReturnType<typeof setTimeout> | undefined;
  private lastCheck = 0;
  private scanning: Promise<FoundRouter[]> | undefined;
  onSandboxReport?: (r: { sandboxed: boolean; contextIsolated: boolean }) => void;
  onWindowShown?: () => void;
  /** registered print-preview views: webContents -> owning tab + expected print-preview.html URL */
  private readonly previews = new Map<WebContents, { tab: Tab; fileUrl: string }>();
  /** the card that follows the cursor while a tab is held outside its strip */
  readonly dragPreview: DragPreview;

  constructor(private readonly s: Services) {
    this.dragPreview = new DragPreview(s);
    this.registerIpc();
    s.settings.onChange((next, previous) => {
      const a = next.security;
      const b = previous.security;
      if (a.allowLegacyTls !== b.allowLegacyTls || a.acceptOldCerts !== b.acceptOldCerts) this.securityChanged();
      if (next.autoCheckUpdates !== previous.autoCheckUpdates) s.updater.setAutoCheck(next.autoCheckUpdates);
      for (const w of this.windows.values()) w.onSettings();
    });
    s.updater.onChange((st) => this.broadcast('updater.onChange', st));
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
    this.previews.clear();
    this.dragPreview.destroy();
  }

  registerPreview(wc: WebContents, tab: Tab, fileUrl: string): void {
    this.previews.set(wc, { tab, fileUrl });
  }

  unregisterPreview(wc: WebContents): void {
    this.previews.delete(wc);
  }

  notifyPreviewSourceClosed(sourceTab: Tab): void {
    for (const [wc, entry] of this.previews) {
      if (entry.tab.pdf?.sourceTab === sourceTab) {
        entry.tab.pdf.sourceTab = undefined;
        if (!wc.isDestroyed()) wc.send('rp-preview:source-closed');
      }
    }
  }

  // ---------------------------------------------------------------- windows

  createWindow(open?: WindowStart): AppWindow {
    if (this.windows.size >= MAX_WINDOWS) {
      // refused, and said so where the user is: never open the request in some other window
      const current = this.byRecency()[0]!;
      current.toast({ tone: 'bad', text: mainStrings(this.s.settings.resolvedLanguage()).tooManyWindows });
      return current;
    }
    const id = this.nextId++;
    const w = new AppWindow(id, this.s, this, open);
    this.windows.set(id, w);
    this.recent.unshift(id);
    w.window.on('focus', () => (this.recent = [id, ...this.recent.filter((x) => x !== id)]));
    w.window.once('show', () => this.onWindowShown?.());
    return w;
  }

  private byRecency(): AppWindow[] {
    return this.recent.flatMap((id) => this.windows.get(id) ?? []);
  }

  all(): AppWindow[] {
    return [...this.windows.values()];
  }

  closed(win: AppWindow): void {
    this.windows.delete(win.id);
    this.recent = this.recent.filter((x) => x !== win.id);
    // the preview is a window too: left alive it would keep the app running after its last window
    if (!this.windows.size || this.dragPreview.owner === win) this.dragPreview.destroy();
  }

  // ---------------------------------------------------------------- dragging a tab out of its strip

  /**
   * The chrome view of `source` says its dragged tab is outside the strip (or, with null, no longer is). The
   * card's place and words come from the cursor, read here on every frame.
   */
  previewDrag(source: AppWindow, tabId: string | null): void {
    const tab = tabId === null || !source.canRelease(tabId) ? undefined : source.tabInfos().find((t) => t.id === tabId);
    if (!tab) {
      if (this.dragPreview.owner === source) this.dragPreview.hide();
      return;
    }
    const icon = tab.view === 'internal' && tab.page === 'settings' ? 'gear' : 'router';
    this.dragPreview.follow(source, { title: tab.title, icon }, () => {
      if (source.window.isDestroyed()) return null;
      const cursor = this.cursor();
      const rtl = isRtl(this.s.settings.resolvedLanguage());
      const drop = resolveDrop(cursor, this.dropCandidates(source), rtl);
      const action = dragAction(drop, source, source.tabCount, source.window.isFullScreen());
      return { cursor, action };
    });
  }

  private cursor(): { x: number; y: number } {
    return this.s.test.cursor?.() ?? screen.getCursorScreenPoint();
  }

  /**
   * The chrome view of `source` says its tab was dropped outside its strip. Where it goes is decided here,
   * from the cursor: onto another window's strip, into a new window, or (the only tab) the window moves.
   */
  async detachTab(source: AppWindow, tabId: string): Promise<void> {
    if (this.dragPreview.owner === source) this.dragPreview.hide();
    if (!source.canRelease(tabId)) return;
    const lang = this.s.settings.resolvedLanguage();
    const m = mainStrings(lang);
    const rtl = isRtl(lang);
    const cursor = this.cursor();
    const drop = resolveDrop(cursor, this.dropCandidates(source), rtl);
    if (drop.kind === 'strip') {
      if (drop.window === source) return source.moveTab(tabId, drop.index);
      if (drop.window.tabCount >= MAX_TABS) return drop.window.toast({ tone: 'bad', text: m.tooManyTabs });
      return this.transferTab(source, tabId, drop.window, drop.index);
    }
    const win = source.window;
    const size = win.isMaximized() || win.isFullScreen() ? win.getNormalBounds() : win.getBounds();
    const position = tearOffPosition(cursor, size, screen.getDisplayNearestPoint(cursor).workArea, rtl);
    if (source.tabCount === 1) {
      if (win.isFullScreen()) return;
      if (win.isMaximized()) win.unmaximize();
      win.setPosition(position.x, position.y);
      return;
    }
    if (this.windows.size >= MAX_WINDOWS) return source.toast({ tone: 'bad', text: m.tooManyWindows });
    const target = this.createWindow({ bounds: { ...position, width: size.width, height: size.height } });
    return this.transferTab(source, tabId, target, 0);
  }

  /** The source first (the drag started on top of it), then the others by how recently they had focus. */
  private dropCandidates(source: AppWindow): DropCandidate<AppWindow>[] {
    return [source, ...this.byRecency().filter((w) => w !== source)]
      .filter((w) => !w.window.isDestroyed() && w.window.isVisible() && !w.window.isMinimized())
      .map((w) => ({ window: w, bounds: w.window.getContentBounds(), tabs: w.tabCount }));
  }

  /** Moves a tab with its live router view. The view leaves the source before an empty source closes. */
  private async transferTab(from: AppWindow, tabId: string, to: AppWindow, index: number): Promise<void> {
    const released = from.releaseTab(tabId, to);
    if (!released) return;
    const { tab } = released;
    let attached = released.attached;
    if (attached && tab.view) attached = await this.s.compat.moveView(from.window, to.window, tab.view, to.routerBounds());
    if (to.window.isDestroyed()) {
      // the target was closed meanwhile: the tab stays where it was
      if (!from.window.isDestroyed()) from.adoptTab(tab, from.tabCount, false);
      else if (tab.view) this.s.compat.destroyView(to.window, tab.view);
      return;
    }
    to.adoptTab(tab, index, attached);
    if (to.window.isVisible()) to.window.focus();
    if (!from.window.isDestroyed() && !from.tabCount) from.window.close();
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
    if (decision.action === 'external') void confirmOpenExternal(this.all()[0]?.window, url, this.s.settings.resolvedLanguage());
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
      'app.openLink': async (_w, [id]) => {
        const url = AUTHOR_LINKS[id as AuthorLink];
        if (url) await shell.openExternal(url);
      },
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
      // both act on the CALLER's tabs only; the chrome never names a window
      'tabs.move': (w, [x, index]) => {
        const id = tabId(x);
        if (id && Number.isInteger(index)) w.moveTab(id, index as number);
      },
      'tabs.detach': (w, [x]) => {
        const id = tabId(x);
        if (id) void this.detachTab(w, id).catch((e) => s.log(`tab detach failed: ${(e as Error).stack ?? e}`));
      },
      'tabs.dragPreview': (w, [x]) => this.previewDrag(w, tabId(x)),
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
      'browser.help': (w) => w.help(),
      'browser.exit': () => this.exit(),
      'window.minimize': (w) => w.window.minimize(),
      'window.toggleMaximize': (w) => (w.window.isMaximized() ? w.window.unmaximize() : w.window.maximize()),
      'window.close': (w) => w.window.close(),
      'updater.getState': () => s.updater.getState(),
      'updater.checkNow': () => s.updater.checkNow(),
      'updater.download': () => s.updater.download(),
      'updater.cancel': () => void s.updater.cancel(),
      'updater.apply': () => s.updater.apply(),
      'updater.reveal': () => s.updater.reveal(),
      'updater.openNotes': () => s.updater.openNotes(),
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
      const state = {
        ...ok.w.replayState(),
        settings: () => this.s.settings.get(),
        routers: () => this.s.routers.list(),
        statuses: () => this.statusList(),
        updater: () => this.s.updater.getState(),
      };
      replay(name, state, (value) => {
        if (!event.sender.isDestroyed()) event.sender.send(`rp:event:${name}`, value);
      });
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

    const authorizePreview = (event: IpcMainInvokeEvent, channel: string): Tab => {
      const entry = this.previews.get(event.sender);
      if (!entry || event.sender.isDestroyed()) {
        this.s.log(`preview ipc rejected: ${channel} from unknown sender`);
        throw new Error(`not allowed: ${channel}`);
      }
      if (!isTrustedSender(event, { contents: event.sender, mainFrame: event.sender.mainFrame, url: entry.fileUrl })) {
        this.s.log(`preview ipc rejected: ${channel} from untrusted frame`);
        throw new Error(`not allowed: ${channel}`);
      }
      return entry.tab;
    };

    ipcMain.handle('rp-preview:get-data', (event) => {
      const tab = authorizePreview(event, 'rp-preview:get-data');
      return tab.owner.previewGetData(tab);
    });
    ipcMain.handle('rp-preview:update-options', (event, options: unknown) => {
      const tab = authorizePreview(event, 'rp-preview:update-options');
      return tab.owner.previewUpdateOptions(tab, options);
    });
    ipcMain.handle('rp-preview:print', (event, options: unknown) => {
      const tab = authorizePreview(event, 'rp-preview:print');
      tab.owner.previewPrint(tab, options);
    });
    ipcMain.handle('rp-preview:save-pdf', (event) => {
      const tab = authorizePreview(event, 'rp-preview:save-pdf');
      return tab.owner.previewSavePdf(tab);
    });
  }
}
