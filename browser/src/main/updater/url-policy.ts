/**
 * URL and redirect-hop validation for the auto-updater (docs/auto-update-design.md §1, §2, §3, §6).
 * Pure: no Electron imports.
 */
import type { ChannelId } from '../../shared/contract';

export const MAX_REDIRECT_HOPS = 5;

export const ALLOWED_UPDATE_HOSTS: ReadonlySet<string> = new Set([
  'github.com',
  'objects.githubusercontent.com',
  'release-assets.githubusercontent.com',
]);

const REPO_SEGMENT_RE = /^[A-Za-z0-9._-]+$/;
const ENCODED_TRAVERSAL_RE = /%2f|%5c|%2e|\\/i;
const EXPLICIT_PORT_RE = /^https?:\/\/[^/?#@]+:\d+(?:[/?#]|$)/i;

export interface UpdateUrlPolicyOptions {
  /** Pinned `<owner>/<repo>` string. */
  repo: string;
  /**
   * Exact loopback origin (`http://127.0.0.1:<port>`) permitted ONLY when
   * `!app.isPackaged && config.testMode`. Undefined in production.
   */
  loopbackOrigin?: string;
}

export type UrlCheckResult =
  | { ok: true; url: URL }
  | { ok: false; reason: string };

/** True iff `repo` is a strict `<owner>/<repo>` with safe characters and no `.` / `..` segments. */
export function isValidUpdateRepo(repo: unknown): repo is string {
  if (typeof repo !== 'string') return false;
  const parts = repo.split('/');
  if (parts.length !== 2) return false;
  const [owner, name] = parts;
  if (!owner || !name) return false;
  if (owner === '.' || owner === '..' || name === '.' || name === '..') return false;
  return REPO_SEGMENT_RE.test(owner) && REPO_SEGMENT_RE.test(name);
}

/** Validate a test loopback feed base URL (`http://127.0.0.1:<port>[/prefix]`). */
export function parseLoopbackFeedUrl(raw: unknown): { url: URL; origin: string; basePath: string } | null {
  if (typeof raw !== 'string' || !raw || /[\u0000-\u001f\u007f\s]/.test(raw)) return null;
  let parsed: URL;
  try {
    parsed = new URL(raw);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'http:') return null;
  if (parsed.username !== '' || parsed.password !== '') return null;
  if (parsed.hostname !== '127.0.0.1') return null;
  if (!parsed.port) return null;
  const portNum = Number(parsed.port);
  if (!Number.isInteger(portNum) || portNum < 1 || portNum > 65535) return null;
  if (parsed.search || parsed.hash) return null;
  if (ENCODED_TRAVERSAL_RE.test(parsed.pathname)) return null;
  const basePath = parsed.pathname.replace(/\/+$/, '');
  return { url: parsed, origin: `http://127.0.0.1:${portNum}`, basePath };
}

/**
 * Validate every initial request URL and every redirect target for the updater session.
 * Also used by `sessions.updater.webRequest.onBeforeRequest` as defence in depth.
 */
export function validateUpdateUrl(rawUrl: string, opts: UpdateUrlPolicyOptions): UrlCheckResult {
  if (typeof rawUrl !== 'string' || !rawUrl) return { ok: false, reason: 'empty-url' };
  if (/[\u0000-\u001f\u007f]/.test(rawUrl)) return { ok: false, reason: 'control-chars' };
  if (!isValidUpdateRepo(opts.repo)) return { ok: false, reason: 'invalid-repo' };

  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return { ok: false, reason: 'invalid-url' };
  }

  if (parsed.username !== '' || parsed.password !== '') {
    return { ok: false, reason: 'userinfo-not-allowed' };
  }

  // Test-only loopback override: exact http://127.0.0.1:<port> match only.
  if (opts.loopbackOrigin && parsed.protocol === 'http:') {
    if (parsed.origin !== opts.loopbackOrigin) {
      return { ok: false, reason: 'loopback-origin-mismatch' };
    }
    if (ENCODED_TRAVERSAL_RE.test(parsed.pathname)) {
      return { ok: false, reason: 'encoded-path-traversal' };
    }
    return { ok: true, url: parsed };
  }

  if (parsed.protocol !== 'https:') {
    return { ok: false, reason: 'https-only' };
  }

  // Port must be empty or 443 (new URL normalizes :443 to '' for https:).
  if (parsed.port !== '' && parsed.port !== '443') {
    return { ok: false, reason: 'port-not-allowed' };
  }

  const host = parsed.hostname.toLowerCase();
  if (!ALLOWED_UPDATE_HOSTS.has(host)) {
    return { ok: false, reason: 'host-not-allowed' };
  }

  if (ENCODED_TRAVERSAL_RE.test(parsed.pathname)) {
    return { ok: false, reason: 'encoded-path-traversal' };
  }

  if (host === 'github.com') {
    const requiredPrefix = `/${opts.repo}/releases/`;
    if (!parsed.pathname.startsWith(requiredPrefix)) {
      return { ok: false, reason: 'github-path-not-pinned' };
    }
  }

  return { ok: true, url: parsed };
}

/**
 * Resolve a redirect `Location` header against `currentUrl` and validate the resulting hop.
 */
export function validateRedirectHop(
  currentUrl: string,
  location: string,
  hopCount: number,
  opts: UpdateUrlPolicyOptions,
): UrlCheckResult {
  if (hopCount > MAX_REDIRECT_HOPS) {
    return { ok: false, reason: 'too-many-redirects' };
  }
  if (typeof location !== 'string' || !location.trim()) {
    return { ok: false, reason: 'empty-redirect-location' };
  }
  if (/[\u0000-\u001f\u007f]/.test(location)) {
    return { ok: false, reason: 'control-chars' };
  }
  let resolved: string;
  try {
    resolved = new URL(location, currentUrl).toString();
  } catch {
    return { ok: false, reason: 'invalid-redirect-url' };
  }
  return validateUpdateUrl(resolved, opts);
}

/**
 * Validate `manifest.notesUrl` (docs/auto-update-design.md §2):
 * Origin must be `https://github.com`, with no userinfo or port, and path under `/<repo>/releases/`.
 */
export function validateNotesUrl(rawUrl: unknown, repo: string): UrlCheckResult {
  if (typeof rawUrl !== 'string' || !rawUrl) return { ok: false, reason: 'empty-url' };
  if (/[\u0000-\u001f\u007f\s]/.test(rawUrl)) return { ok: false, reason: 'control-chars' };
  if (!isValidUpdateRepo(repo)) return { ok: false, reason: 'invalid-repo' };
  if (EXPLICIT_PORT_RE.test(rawUrl)) return { ok: false, reason: 'port-not-allowed' };

  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return { ok: false, reason: 'invalid-url' };
  }

  if (parsed.origin !== 'https://github.com') return { ok: false, reason: 'invalid-origin' };
  if (parsed.username !== '' || parsed.password !== '') return { ok: false, reason: 'userinfo-not-allowed' };
  if (parsed.port !== '') return { ok: false, reason: 'port-not-allowed' };
  if (ENCODED_TRAVERSAL_RE.test(parsed.pathname)) return { ok: false, reason: 'encoded-path-traversal' };

  const requiredPrefix = `/${repo}/releases/`;
  if (!parsed.pathname.startsWith(requiredPrefix)) {
    return { ok: false, reason: 'github-path-not-pinned' };
  }

  return { ok: true, url: parsed };
}

export function buildManifestUrl(repo: string, channel: ChannelId, feedBaseUrl?: string): string {
  if (feedBaseUrl) {
    const clean = feedBaseUrl.replace(/\/+$/, '');
    return `${clean}/latest-${channel}.json`;
  }
  return `https://github.com/${repo}/releases/latest/download/latest-${channel}.json`;
}

export function buildAssetUrl(repo: string, tag: string, assetName: string, feedBaseUrl?: string): string {
  if (feedBaseUrl) {
    const clean = feedBaseUrl.replace(/\/+$/, '');
    return `${clean}/download/${tag}/${assetName}`;
  }
  return `https://github.com/${repo}/releases/download/${tag}/${assetName}`;
}

export function buildReleasesPageUrl(repo: string, tag?: string): string | null {
  if (!isValidUpdateRepo(repo)) return null;
  if (tag) {
    const candidate = `https://github.com/${repo}/releases/tag/${encodeURIComponent(tag)}`;
    return validateNotesUrl(candidate, repo).ok ? candidate : null;
  }
  return `https://github.com/${repo}/releases`;
}
