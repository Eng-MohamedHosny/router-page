/**
 * What the user asked to open: parse the typed address, and decide which URL to load once we know
 * which ports answer. Pure.
 */
import { normalizeAddressInput } from '../net-policy';
import { LIMITS } from '../validate';
import type { Ports } from '../net/reach';
import type { Binding, Scheme } from '../signin/policy';

export interface Target {
  /** normalized URL as typed (http:// assumed) */
  url: URL;
  /** host without brackets */
  host: string;
  explicitScheme: boolean;
  explicitPort: boolean;
}

export function parseTarget(input: string): Target | null {
  if (typeof input !== 'string' || input.length > LIMITS.address) return null;
  const typed = input.trim();
  const normalized = normalizeAddressInput(typed);
  if (!normalized) return null;
  let url: URL;
  try {
    url = new URL(normalized);
  } catch {
    return null;
  }
  if ((url.protocol !== 'http:' && url.protocol !== 'https:') || !url.hostname || url.username || url.password) return null;
  return {
    url,
    host: url.hostname.replace(/^\[|\]$/g, ''),
    explicitScheme: /^[a-z][a-z0-9+.-]*:\/\//i.test(typed),
    explicitPort: url.port !== '',
  };
}

const defaultPort = (scheme: Scheme) => (scheme === 'https' ? 443 : 80);

/** The ports worth probing for this target. */
export function candidatePorts(t: Target, ports: Ports, binding?: Binding): { port: number; scheme: Scheme }[] {
  if (t.explicitPort) {
    const scheme: Scheme = t.url.protocol === 'https:' ? 'https' : 'http';
    return [{ port: Number(t.url.port), scheme }];
  }
  if (t.explicitScheme) {
    const scheme: Scheme = t.url.protocol === 'https:' ? 'https' : 'http';
    // `new URL` drops a typed default port, so "http://x" and "http://x:80" mean the same
    return [{ port: scheme === 'https' ? ports.https : ports.http, scheme }];
  }
  const both: { port: number; scheme: Scheme }[] = [
    { port: ports.https, scheme: 'https' },
    { port: ports.http, scheme: 'http' },
  ];
  if (binding?.scheme && binding.port !== undefined && !both.some((p) => p.port === binding.port && p.scheme === binding.scheme)) {
    both.push({ port: binding.port, scheme: binding.scheme });
  }
  return both;
}

export function urlFor(t: Target, scheme: Scheme, port: number): string {
  const host = t.url.hostname; // keeps IPv6 brackets
  const authority = port === defaultPort(scheme) ? host : `${host}:${port}`;
  return `${scheme}://${authority}${t.url.pathname}${t.url.search}`;
}

/**
 * Which URL to load. A router with a bound sign-in is opened where the sign-in is bound (never
 * downgraded to http); otherwise http first, because routers redirect themselves to https.
 */
export function chooseUrl(
  t: Target,
  candidates: readonly { port: number; scheme: Scheme }[],
  open: readonly number[],
  binding?: Binding,
): string | null {
  if (t.explicitScheme || t.explicitPort) {
    const c = candidates[0]!;
    return open.includes(c.port) ? urlFor(t, c.scheme, c.port) : null;
  }
  if (binding?.scheme && binding.port !== undefined && open.includes(binding.port)) return urlFor(t, binding.scheme, binding.port);
  const pick = candidates.find((c) => c.scheme === 'http' && open.includes(c.port)) ?? candidates.find((c) => open.includes(c.port));
  return pick ? urlFor(t, pick.scheme, pick.port) : null;
}

/** How a successful open is remembered in the start page chips ("192.168.1.1" or "192.168.1.1:8080"). */
export function recentAddress(t: Target): string {
  return t.explicitPort ? `${t.url.hostname}:${t.url.port}` : t.url.hostname;
}
