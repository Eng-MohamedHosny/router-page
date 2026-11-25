/**
 * Pure decision functions for the router session's security policy (plan 5.4 +
 * section 11 #1). No Electron imports so they unit-test cleanly; src/main/security.ts
 * wires them into webRequest / navigation hooks.
 */
import { classifyHostSync, type ScopeKind } from './scope-policy';

export type ResourceType =
  | 'mainFrame'
  | 'subFrame'
  | 'stylesheet'
  | 'script'
  | 'image'
  | 'font'
  | 'object'
  | 'xhr'
  | 'ping'
  | 'cspReport'
  | 'media'
  | 'webSocket'
  | 'other';

export interface RequestInfo {
  url: string;
  method: string;
  resourceType: ResourceType | string;
  /** Scope of the request target (from resolve-once classification). */
  scope: ScopeKind;
  /** Hosts for which the user opted in to public scripts (default: none). */
  allowPublicScriptHosts?: ReadonlySet<string>;
  /**
   * Strict LAN-only mode (Legacy channel, unpatched Chromium 108): EVERY public sub-resource is
   * blocked unless its host is in `allowPublicHosts` (the per-host opt-in, default empty). An
   * opted-in host is then still subject to the normal public rules below (GET css/font/image;
   * script needs the separate script opt-in).
   */
  strictLanOnly?: boolean;
  allowPublicHosts?: ReadonlySet<string>;
}

export type RequestDecision =
  | { allow: true; /** request leaves the LAN scope: strip Referer/Origin */ publicRequest: boolean }
  | { allow: false; reason: string };

/** Schemes that never touch the network. */
const LOCAL_SCHEMES = new Set(['data:', 'blob:', 'about:', 'devtools:']);

export function decideRequest(r: RequestInfo): RequestDecision {
  let u: URL;
  try {
    u = new URL(r.url);
  } catch {
    return { allow: false, reason: 'unparseable-url' };
  }
  if (LOCAL_SCHEMES.has(u.protocol)) return { allow: true, publicRequest: false };
  if (!['http:', 'https:', 'ws:', 'wss:'].includes(u.protocol)) return { allow: false, reason: `scheme-${u.protocol}` };

  if (r.scope === 'private') return { allow: true, publicRequest: false };
  if (r.scope === 'blocked') return { allow: false, reason: 'target-out-of-scope' };

  // ---- public target: only GET of stylesheet / font / image over https (script opt-in) ----
  if (r.resourceType === 'mainFrame' || r.resourceType === 'subFrame') {
    return { allow: false, reason: 'public-navigation-blocked' };
  }
  if (r.strictLanOnly && !r.allowPublicHosts?.has(u.hostname.toLowerCase())) {
    return { allow: false, reason: 'public-subresource-blocked-strict-lan' };
  }
  if (u.protocol !== 'https:') return { allow: false, reason: 'public-plain-http-blocked' };
  if (r.method.toUpperCase() !== 'GET') return { allow: false, reason: 'public-non-get-blocked' };
  switch (r.resourceType) {
    case 'stylesheet':
    case 'font':
    case 'image':
      return { allow: true, publicRequest: true };
    case 'script':
      return r.allowPublicScriptHosts?.has(u.hostname.toLowerCase())
        ? { allow: true, publicRequest: true }
        : { allow: false, reason: 'public-script-blocked' };
    default:
      return { allow: false, reason: `public-${r.resourceType}-blocked` };
  }
}

/** Responses from public hosts must never redirect (an expired CDN name could bounce into the LAN). */
export function shouldBlockPublicResponse(statusCode: number): boolean {
  return statusCode >= 300 && statusCode < 400;
}

/**
 * Initiator rule: a redirect/request originating from a public context must not reach a private
 * target. (Public top-level pages can't exist; this is defence in depth for sub-resources.)
 */
export function isPublicToPrivate(initiatorScope: ScopeKind | 'unknown', targetScope: ScopeKind): boolean {
  return initiatorScope === 'public' && targetScope === 'private';
}

// ---------------------------------------------------------------- navigation

export type NavigationDecision =
  | { action: 'allow' }
  | { action: 'external'; reason: string } // public link: offer the system browser after confirmation
  | { action: 'block'; reason: string };

/**
 * Synchronous navigation check shared by will-navigate, will-redirect, will-frame-navigate
 * and setWindowOpenHandler (popups follow the identical policy).
 *
 * DNS names can't be resolved synchronously, so they are allowed here and enforced by the
 * async webRequest check (mainFrame/subFrame) and by the proxy itself.
 */
export function decideNavigation(url: string, testMode: boolean): NavigationDecision {
  let u: URL;
  try {
    u = new URL(url);
  } catch {
    return { action: 'block', reason: 'unparseable-url' };
  }
  if (u.protocol === 'about:') return u.href === 'about:blank' ? { action: 'allow' } : { action: 'block', reason: 'about-page' };
  if (u.protocol !== 'http:' && u.protocol !== 'https:') {
    return { action: 'block', reason: `scheme-${u.protocol}` };
  }
  const kind = classifyHostSync(u.hostname, testMode);
  if (kind === 'private' || kind === 'unknown') return { action: 'allow' };
  if (kind === 'public') return { action: 'external', reason: 'public-target' };
  return { action: 'block', reason: 'target-out-of-scope' };
}

/** Turns what the user typed in the address bar into a URL (http:// is the default: routers are F4). */
export function normalizeAddressInput(input: string): string | null {
  const t = input.trim();
  if (!t || /\s/.test(t)) return null;
  const withScheme = /^[a-z][a-z0-9+.-]*:\/\//i.test(t) ? t : `http://${t}`;
  try {
    return new URL(withScheme).href;
  } catch {
    return null;
  }
}
