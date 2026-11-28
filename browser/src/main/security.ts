/**
 * Electron wiring of the security policy (plan 5.4, section 11 #1/#4/#5).
 *
 * Four sessions:
 *  - ui     : our own UI views only. Every http/https/ws/wss request is cancelled.
 *  - router : in-memory partition (no "persist:" prefix => cookies/auth never hit disk), routed
 *             exclusively through the in-app proxy, locked down below.
 *  - preview: in-memory partition for the PDF viewer of the print preview only. No network at all, no
 *             permissions, and nothing of the router session (cookies, proxy, saved auth).
 *  - updater: in-memory partition for the auto-updater only (`net.request`, never attached to any
 *             WebContents). System proxy, default Chromium TLS (no verify proc), denyAllPermissions,
 *             and an `onBeforeRequest` allowlist matching the pinned update repo + GitHub asset hosts.
 */
import { app, dialog, session, shell, type Session, type WebContents, type BrowserWindow } from 'electron';
import type { ResolvedLanguage } from '../shared/contract';
import type { RuntimeConfig } from './config';
import type { ChannelPolicy } from './channel';
import type { Compat } from './compat';
import { decideRequest, decideNavigation, isPublicToPrivate, shouldBlockPublicResponse, type NavigationDecision } from './net-policy';
import { classifyHostSync, resolveScope, normalizeHost, type Resolver } from './scope-policy';
import { decideCertVerify, PROXY_USERNAME, type ProxyState } from './proxy/state';
import { stripReferrerHeaders } from './proxy/headers';
import { mainStrings } from './ui/strings-main';
import { validateUpdateUrl, type UpdateUrlPolicyOptions } from './updater/url-policy';

export const ROUTER_PARTITION = 'router';
export const UI_PARTITION = 'ui';
export const PREVIEW_PARTITION = 'preview';
export const UPDATER_PARTITION = 'updater';

export interface SecurityContext {
  config: RuntimeConfig;
  state: ProxyState;
  log: (m: string) => void;
  /** Called when a top-level navigation hit a public address (offer system browser). */
  onBlockedNavigation?: (url: string, decision: NavigationDecision, webContentsId?: number) => void;
  /** Saved sign-in for a router's HTTP Basic/Digest challenge; null = do not answer with it. */
  answerRouterAuth?: (
    wc: WebContents | undefined,
    url: string,
    challenge: { isProxy: boolean; host: string; port: number },
  ) => Promise<{ username: string; password: string } | null>;
  /** Every finished router-session response (the sign-in verification and proxy errors need it). */
  onRouterResponse?: (
    webContentsId: number | undefined,
    url: string,
    status: number,
    resourceType: string,
    proxyReason: string | undefined,
  ) => void;
  /** Per-host opt-in for public scripts (default empty => scripts from public hosts are blocked). */
  allowPublicScriptHosts: Set<string>;
  /** The SAME pinned resolver the proxy uses, so webRequest and proxy never disagree on a host's scope. */
  resolver: Resolver;
  /** Electron 22 <-> 42 differences (navigation events, router preload strategy). */
  compat: Compat;
  channel: ChannelPolicy;
  /**
   * Per-host opt-in for ANY public sub-resource. Only consulted in strict LAN-only mode (legacy),
   * where it is empty by default => every public sub-resource is blocked.
   */
  allowPublicHosts: Set<string>;
  /** Attaches the shim injector (DevTools protocol, main world) to a router popup's contents. */
  injectShims: (wc: WebContents) => void;
  /** Allowlist policy for `sessions.updater` (omitted when updater is disabled => all requests cancelled). */
  updaterUrlPolicy?: UpdateUrlPolicyOptions;
}

export interface Sessions {
  ui: Session;
  router: Session;
  preview: Session;
  updater: Session;
}

const NETWORK_URLS = ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*', 'ftp://*/*'];

function denyAllPermissions(s: Session): void {
  s.setPermissionRequestHandler((_wc, _permission, callback) => callback(false));
  s.setPermissionCheckHandler(() => false);
  s.setDevicePermissionHandler(() => false);
}

/** Creates both sessions and applies every session-level policy. */
export async function createSessions(ctx: SecurityContext): Promise<Sessions> {
  const ui = session.fromPartition(UI_PARTITION);
  const router = session.fromPartition(ROUTER_PARTITION);

  denyAllPermissions(ui);
  denyAllPermissions(router);
  await ui.setProxy({ mode: 'direct' });
  // defence in depth next to the CSP: our UI never talks to the network
  ui.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*'] }, (details, callback) => {
    ctx.log(`ui session: cancelled ${details.method} ${details.url}`);
    callback({ cancel: true });
  });

  // A neutral UA without the "Electron/x" token (embedded routers sometimes sniff).
  router.setUserAgent(router.getUserAgent().replace(/\s(Electron|router-page-browser)\/\S+/g, ''));

  // Fixed proxy; '<-loopback>' removes Chromium's implicit loopback bypass so loopback is forced
  // INTO the proxy, which refuses it in production and serves the mock router in test mode (#4).
  await router.setProxy({
    mode: 'fixed_servers',
    proxyRules: `127.0.0.1:${ctx.state.port}`,
    proxyBypassRules: '<-loopback>',
  });

  // Cert verification is bound to proxy state, not hostname guessing (#5).
  router.setCertificateVerifyProc((request, callback) => {
    callback(decideCertVerify({ hostname: request.hostname, certPem: request.certificate.data }, ctx.state));
  });

  installWebRequestPolicy(router, ctx);
  installLoginHandler(router, ctx);
  installWebContentsPolicy(router, ctx);

  // the print preview shows a local PDF: it needs no network, so it gets none (a link in a PDF goes nowhere)
  const preview = session.fromPartition(PREVIEW_PARTITION);
  denyAllPermissions(preview);
  await preview.setProxy({ mode: 'direct' });
  preview.webRequest.onBeforeRequest({ urls: NETWORK_URLS }, (details, callback) => {
    ctx.log(`preview session: cancelled ${details.method} ${details.url}`);
    callback({ cancel: true });
  });

  // Auto-updater session: isolated, system proxy, default Chromium TLS (no verify proc), never attached to a WebContents.
  const updater = session.fromPartition(UPDATER_PARTITION);
  denyAllPermissions(updater);
  await updater.setProxy({ mode: 'system' });
  updater.webRequest.onBeforeRequest({ urls: ['<all_urls>'] }, (details, callback) => {
    if (details.method !== 'GET' || !ctx.updaterUrlPolicy) {
      ctx.log(`updater session: cancelled ${details.method} ${details.url}`);
      callback({ cancel: true });
      return;
    }
    const check = validateUpdateUrl(details.url, ctx.updaterUrlPolicy);
    if (!check.ok) {
      ctx.log(`updater session: blocked ${details.url} (${check.reason})`);
      callback({ cancel: true });
      return;
    }
    callback({});
  });

  return { ui, router, preview, updater };
}

/**
 * Supplies the proxy secret ONLY to our own loopback proxy. Server 401s from non-router WebContents
 * are cancelled; router 401s are answered by the tab's saved sign-in or, in test mode, the test credentials.
 * A router's 401 is answered by the tab's saved sign-in (one answer per open), or by
 * the test credentials in test mode; anything else is cancelled.
 */
function installLoginHandler(router: Session, ctx: SecurityContext): void {
  app.on('login', (event, wc, request, authInfo, callback) => {
    event.preventDefault();
    if (authInfo.isProxy) {
      // Unchanged since before WS13: only our own loopback proxy ever gets the secret, whatever asks
      // (router-session requests may have no WebContents). The updater uses the system proxy, never this one.
      if (authInfo.host === '127.0.0.1' && authInfo.port === ctx.state.port) {
        callback(PROXY_USERNAME, ctx.state.secret);
      } else {
        callback(); // some other proxy asking: never hand it our secret
      }
      return;
    }
    // A server 401 from a non-router WebContents is cancelled. With no WebContents (e.g. the updater's
    // net.request) the pre-WS13 path below still applies: production cancels it (answerRouterAuth needs a
    // router tab; testAuth exists only in test mode and only for private hosts, never github.com).
    if (wc && wc.session !== router) {
      callback();
      return;
    }
    // Router HTTP 401 (Basic/Digest). There is no interactive prompt yet.
    const fallback = () => {
      if (ctx.config.testAuth && classifyHostSync(authInfo.host, ctx.config.testMode) === 'private') {
        callback(ctx.config.testAuth.username, ctx.config.testAuth.password);
      } else {
        callback();
      }
    };
    if (!ctx.answerRouterAuth) return fallback();
    ctx.answerRouterAuth(wc ?? undefined, request.url, authInfo).then(
      (creds) => (creds ? callback(creds.username, creds.password) : fallback()),
      () => callback(),
    );
  });
}

/** Public sub-resource policy (#1): GET stylesheet/font/image only, scripts opt-in, no 3xx, no Referer/Origin. */
function installWebRequestPolicy(router: Session, ctx: SecurityContext): void {
  const publicRequestIds = new Set<number>();
  const forget = (d: { id: number }) => void publicRequestIds.delete(d.id);

  router.webRequest.onBeforeRequest({ urls: ['<all_urls>'] }, (details, callback) => {
    void (async () => {
      try {
        const url = new URL(details.url);
        ctx.log(`webRequest ${details.method} ${details.resourceType} ${details.url}`);
        const isNet = ['http:', 'https:', 'ws:', 'wss:'].includes(url.protocol);
        const scope = isNet
          ? (await resolveScope(url.hostname, { testMode: ctx.config.testMode, resolver: ctx.resolver })).kind
          : ('private' as const);
        const initiator = details.referrer || (details as { initiator?: string }).initiator;
        if (initiator && /^https?:/.test(initiator)) {
          // Resolve DNS-named initiators too (pinned, so this is a cache hit for anything already loaded).
          const init = (await resolveScope(new URL(initiator).hostname, { testMode: ctx.config.testMode, resolver: ctx.resolver })).kind;
          if (isPublicToPrivate(init, scope)) return callback({ cancel: true });
        }
        const decision = decideRequest({
          url: details.url,
          method: details.method,
          resourceType: details.resourceType,
          scope,
          allowPublicScriptHosts: ctx.allowPublicScriptHosts,
          strictLanOnly: ctx.channel.strictLanOnly,
          allowPublicHosts: ctx.allowPublicHosts,
        });
        if (!decision.allow) {
          ctx.log(`blocked ${details.method} ${details.resourceType} ${details.url}: ${decision.reason}`);
          if (details.resourceType === 'mainFrame') {
            ctx.onBlockedNavigation?.(
              details.url,
              { action: scope === 'public' ? 'external' : 'block', reason: decision.reason },
              details.webContentsId,
            );
          }
          return callback({ cancel: true });
        }
        if (decision.publicRequest) publicRequestIds.add(details.id);
        callback({});
      } catch {
        callback({ cancel: true }); // fail closed
      }
    })();
  });

  router.webRequest.onBeforeSendHeaders({ urls: ['<all_urls>'] }, (details, callback) => {
    if (publicRequestIds.has(details.id)) {
      callback({ requestHeaders: stripReferrerHeaders(details.requestHeaders) as Record<string, string> });
    } else callback({});
  });

  router.webRequest.onHeadersReceived({ urls: ['<all_urls>'] }, (details, callback) => {
    if (publicRequestIds.has(details.id) && shouldBlockPublicResponse(details.statusCode)) {
      ctx.log(`blocked ${details.statusCode} redirect from public ${details.url}`);
      return callback({ cancel: true });
    }
    callback({});
  });
  router.webRequest.onCompleted({ urls: ['<all_urls>'] }, (details) => {
    forget(details);
    const header = Object.entries(details.responseHeaders ?? {}).find(([k]) => k.toLowerCase() === 'x-routerpage-reason');
    ctx.onRouterResponse?.(details.webContentsId, details.url, details.statusCode, details.resourceType, header?.[1]?.[0]);
  });
  router.webRequest.onErrorOccurred({ urls: ['<all_urls>'] }, forget);
}

/** Applies navigation/popup policy to EVERY webContents on the router session (popups included). */
function installWebContentsPolicy(router: Session, ctx: SecurityContext): void {
  app.on('web-contents-created', (_e, wc) => {
    if (wc.session !== router) return;
    hardenRouterContents(wc, ctx);
  });
}

export function hardenRouterContents(wc: WebContents, ctx: SecurityContext): void {
  const check = (url: string): NavigationDecision => decideNavigation(url, ctx.config.testMode);

  const guard = (event: { preventDefault(): void }, url: string) => {
    const d = check(url);
    if (d.action === 'allow') return;
    event.preventDefault();
    ctx.log(`navigation to ${url} ${d.action}: ${d.reason}`);
    ctx.onBlockedNavigation?.(url, d, wc.id);
  };
  // Electron 22 passes the URL as the 2nd argument (event.url is undefined there), 42 puts it on the
  // event; will-frame-navigate does not exist before 25 (webRequest subFrame checks cover that gap).
  ctx.compat.onNavigationAttempt(wc, (e, url) => guard(e, url));

  // Popups: identical policy; allowed ones open as in-app child windows on the same router session.
  wc.setWindowOpenHandler(({ url }) => {
    const d = check(url);
    if (d.action === 'allow') {
      return {
        action: 'allow',
        overrideBrowserWindowOptions: {
          width: 980,
          height: 720,
          autoHideMenuBar: true,
          webPreferences: { contextIsolation: true, sandbox: true, nodeIntegration: false },
        },
      };
    }
    ctx.log(`popup ${url} ${d.action}: ${d.reason}`);
    ctx.onBlockedNavigation?.(url, d, wc.id);
    return { action: 'deny' };
  });

  // Router popups get the same shims as the router view (every popup is itself hardened by web-contents-created,
  // so popups of popups are covered). runImmediately in the injector covers the attach-vs-first-load race.
  wc.on('did-create-window', (win) => ctx.injectShims(win.webContents));

  // No WebRTC UDP outside the proxy (would leak LAN addresses and bypass the proxy).
  wc.setWebRTCIPHandlingPolicy('disable_non_proxied_udp');
}

/** Public link -> ask, then open in the system browser (http/https only). */
export async function confirmOpenExternal(
  parent: BrowserWindow | undefined,
  url: string,
  lang: ResolvedLanguage = 'en',
): Promise<void> {
  if (!/^https?:\/\//i.test(url)) return;
  const host = normalizeHost(new URL(url).hostname);
  const m = mainStrings(lang);
  const opts = {
    type: 'question' as const,
    buttons: [m.openInSystemBrowser, m.cancel],
    defaultId: 1,
    cancelId: 1,
    title: m.publicAddrTitle,
    message: m.publicAddrMessage,
    detail: m.publicAddrDetail(host),
  };
  const r = parent ? await dialog.showMessageBox(parent, opts) : await dialog.showMessageBox(opts);
  if (r.response === 0) await shell.openExternal(url);
}
