/**
 * Scope classification: decides which network targets the app may talk to.
 *
 *  - private : RFC1918, 100.64/10 (CGNAT), IPv6 ULA fc00::/7. In ROUTERPAGE_TEST_MODE
 *              loopback counts as private too (so the mock router is reachable).
 *  - public  : globally routable unicast. Only ever reachable through the
 *              restricted non-MITM tunnel (plan 5.4 / section 11 #1).
 *  - loopback: 127/8, ::1 (production: always refused).
 *  - blocked : link-local, multicast, reserved, unspecified, transition prefixes.
 *
 * Classification is done on RESOLVED ADDRESSES (resolve-once, plan 5.1): the
 * proxy then dials the validated IP, never the name, so DNS rebinding can't
 * swap the target between check and use.
 */
import { isIP } from 'node:net';
import dns from 'node:dns';

export type AddressClass = 'private' | 'public' | 'loopback' | 'blocked';

export interface ClassifiedAddress {
  ip: string; // normalized (IPv4-mapped IPv6 collapsed to dotted quad)
  family: 4 | 6;
  cls: AddressClass;
}

export type ScopeKind = 'private' | 'public' | 'blocked';

export interface ScopeDecision {
  kind: ScopeKind;
  /** Validated address to dial (first address of the winning class). */
  ip?: string;
  family?: 4 | 6;
  /** All validated addresses, IPv4 first. */
  addresses: ClassifiedAddress[];
  reason?: string;
}

export type Resolver = (hostname: string) => Promise<{ address: string; family: number }[]>;

export const systemResolver: Resolver = async (hostname) =>
  dns.promises.lookup(hostname, { all: true, verbatim: true });

/**
 * DNS pinning: the FIRST successful answer for a host is reused for the rest of the launch.
 *
 * The webRequest policy and the proxy both classify hosts. If each resolved DNS on its own, a
 * rebinding name could look private to webRequest (=> any resource type allowed) and public to the
 * proxy (=> strict-TLS public tunnel), smuggling a public <script> past the policy, or the reverse.
 * Sharing one pinned resolver makes both layers see the same addresses. Failures are not cached.
 */
export function createPinnedResolver(base: Resolver = systemResolver): Resolver {
  const pinned = new Map<string, Promise<{ address: string; family: number }[]>>();
  return (hostname) => {
    const key = normalizeHost(hostname);
    let p = pinned.get(key);
    if (!p) {
      p = base(hostname).then(
        (answers) => answers.map((a) => ({ address: a.address, family: a.family })),
        (err) => {
          pinned.delete(key);
          throw err;
        },
      );
      pinned.set(key, p);
    }
    return p;
  };
}

export function stripBrackets(host: string): string {
  return host.startsWith('[') && host.endsWith(']') ? host.slice(1, -1) : host;
}

/** Lower-cases and strips brackets / trailing dot so hosts compare reliably. */
export function normalizeHost(host: string): string {
  return stripBrackets(host).toLowerCase().replace(/\.$/, '');
}

function parseV4(ip: string): number[] | null {
  const m = /^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/.exec(ip);
  if (!m) return null;
  const o = m.slice(1).map(Number);
  return o.every((n) => n >= 0 && n <= 255) ? o : null;
}

/** Expands an IPv6 literal into eight 16-bit groups (handles ::, embedded v4, zone ids). */
export function parseV6(input: string): number[] | null {
  let ip = input.split('%')[0]!;
  if (isIP(ip) !== 6) return null;
  const v4tail = /(\d+\.\d+\.\d+\.\d+)$/.exec(ip);
  if (v4tail) {
    const o = parseV4(v4tail[1]!);
    if (!o) return null;
    ip =
      ip.slice(0, -v4tail[1]!.length) +
      ((o[0]! << 8) | o[1]!).toString(16) +
      ':' +
      ((o[2]! << 8) | o[3]!).toString(16);
  }
  const halves = ip.split('::');
  if (halves.length > 2) return null;
  const head = halves[0] ? halves[0].split(':') : [];
  const tail = halves.length === 2 && halves[1] ? halves[1].split(':') : [];
  const missing = 8 - head.length - tail.length;
  if (halves.length === 1 ? missing !== 0 : missing < 0) return null;
  const groups = [...head, ...Array(halves.length === 2 ? missing : 0).fill('0'), ...tail];
  const nums = groups.map((g) => parseInt(g, 16));
  return nums.length === 8 && nums.every((n) => Number.isInteger(n) && n >= 0 && n <= 0xffff) ? nums : null;
}

function classifyV4(o: number[]): AddressClass {
  const [a, b, c] = o as [number, number, number, number];
  if (a === 127) return 'loopback';
  if (a === 10) return 'private';
  if (a === 172 && b >= 16 && b <= 31) return 'private';
  if (a === 192 && b === 168) return 'private';
  if (a === 100 && b >= 64 && b <= 127) return 'private'; // CGNAT 100.64/10
  if (a === 0) return 'blocked'; // "this network"
  if (a === 169 && b === 254) return 'blocked'; // link-local / APIPA
  if (a >= 224) return 'blocked'; // multicast, reserved, broadcast
  if (a === 192 && b === 0 && c === 0) return 'blocked'; // IETF protocol assignments
  if (a === 192 && b === 0 && c === 2) return 'blocked'; // TEST-NET-1
  if (a === 198 && (b === 18 || b === 19)) return 'blocked'; // benchmarking
  if (a === 198 && b === 51 && c === 100) return 'blocked'; // TEST-NET-2
  if (a === 203 && b === 0 && c === 113) return 'blocked'; // TEST-NET-3
  if (a === 192 && b === 88 && c === 99) return 'blocked'; // 6to4 relay anycast
  return 'public';
}

function classifyV6(g: number[]): { cls: AddressClass; mappedV4?: string } {
  const allZero = (from: number, to: number) => g.slice(from, to).every((x) => x === 0);
  if (allZero(0, 7) && g[7] === 1) return { cls: 'loopback' }; // ::1
  if (allZero(0, 8)) return { cls: 'blocked' }; // ::
  // IPv4-mapped ::ffff:a.b.c.d -> classify the embedded IPv4 address
  if (allZero(0, 5) && g[5] === 0xffff) {
    const v4 = [g[6]! >> 8, g[6]! & 255, g[7]! >> 8, g[7]! & 255];
    return { cls: classifyV4(v4), mappedV4: v4.join('.') };
  }
  if (allZero(0, 6)) return { cls: 'blocked' }; // IPv4-compatible (deprecated) ::a.b.c.d
  if ((g[0]! & 0xfe00) === 0xfc00) return { cls: 'private' }; // fc00::/7 ULA
  if ((g[0]! & 0xffc0) === 0xfe80) return { cls: 'blocked' }; // link-local
  if ((g[0]! & 0xff00) === 0xff00) return { cls: 'blocked' }; // multicast
  if (g[0] === 0x0064 && g[1] === 0xff9b) return { cls: 'blocked' }; // NAT64: embeds arbitrary v4
  if (g[0] === 0x2002) return { cls: 'blocked' }; // 6to4: embeds arbitrary v4
  if (g[0] === 0x2001 && g[1] === 0) return { cls: 'blocked' }; // Teredo
  if (g[0] === 0x2001 && g[1] === 0x0db8) return { cls: 'blocked' }; // documentation
  if ((g[0]! & 0xe000) === 0x2000) return { cls: 'public' }; // 2000::/3 global unicast
  return { cls: 'blocked' };
}

/** Classifies a literal IPv4/IPv6 address. Returns null if `input` is not a literal. */
export function classifyAddress(input: string): ClassifiedAddress | null {
  const ip = stripBrackets(input);
  const fam = isIP(ip.split('%')[0]!);
  if (fam === 4) {
    return { ip, family: 4, cls: classifyV4(parseV4(ip)!) };
  }
  if (fam === 6) {
    const g = parseV6(ip);
    if (!g) return { ip, family: 6, cls: 'blocked' };
    const r = classifyV6(g);
    if (r.mappedV4) return { ip: r.mappedV4, family: 4, cls: r.cls };
    return { ip: ip.toLowerCase(), family: 6, cls: r.cls };
  }
  return null;
}

/** Folds a set of classified addresses into one decision (all-or-nothing). */
export function decideScope(addresses: ClassifiedAddress[], testMode: boolean): ScopeDecision {
  if (addresses.length === 0) return { kind: 'blocked', addresses, reason: 'no-address' };
  const inScope = (c: AddressClass) => c === 'private' || (testMode && c === 'loopback');
  const classes = new Set(addresses.map((a) => (inScope(a.cls) ? 'private' : a.cls)));
  if (classes.size > 1) {
    // Mixed answers (e.g. public + private) are the classic rebinding trick: refuse.
    return { kind: 'blocked', addresses, reason: 'mixed-answers' };
  }
  const cls = [...classes][0]!;
  if (cls === 'loopback') return { kind: 'blocked', addresses, reason: 'loopback-not-allowed' };
  if (cls === 'blocked') return { kind: 'blocked', addresses, reason: 'reserved-address' };
  // Prefer IPv4 for LAN gear.
  const sorted = [...addresses.filter((a) => a.family === 4), ...addresses.filter((a) => a.family === 6)];
  return { kind: cls as ScopeKind, ip: sorted[0]!.ip, family: sorted[0]!.family, addresses: sorted };
}

/** Resolve (once) and classify a host. Literals skip DNS. */
export async function resolveScope(
  host: string,
  opts: { testMode: boolean; resolver?: Resolver },
): Promise<ScopeDecision> {
  const h = stripBrackets(host);
  const literal = classifyAddress(h);
  if (literal) return decideScope([literal], opts.testMode);
  let answers;
  try {
    answers = await (opts.resolver ?? systemResolver)(h);
  } catch (e) {
    return { kind: 'blocked', addresses: [], reason: `dns-failure:${(e as NodeJS.ErrnoException).code ?? 'error'}` };
  }
  const classified: ClassifiedAddress[] = [];
  for (const a of answers) {
    const c = classifyAddress(a.address);
    if (!c) return { kind: 'blocked', addresses: [], reason: 'unparseable-answer' };
    classified.push(c);
  }
  return decideScope(classified, opts.testMode);
}

/**
 * Synchronous best-effort check usable from will-navigate & friends, where we can't await DNS.
 * Returns 'unknown' for DNS names; those are enforced asynchronously (webRequest + proxy).
 */
export function classifyHostSync(host: string, testMode: boolean): ScopeKind | 'unknown' {
  const literal = classifyAddress(stripBrackets(host));
  if (!literal) return 'unknown';
  return decideScope([literal], testMode).kind;
}
