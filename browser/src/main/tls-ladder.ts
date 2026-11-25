/**
 * Upstream TLS ladder (plan 5.1 + section 11 #3).
 *
 * Chromium always offers TLS 1.3, which the HG531 answers with silence, so the
 * proxy talks to legacy routers itself using Electron's in-process Node `tls`
 * (BoringSSL). Rungs, each with a 3 s handshake timeout (TCP connect included):
 *
 *   1. TLS 1.0 - 1.2
 *   2. TLS 1.0 only
 *   3. TLS 1.0 only, compact cipher list (small ClientHello), no SNI
 *   4. TLS 1.2 - 1.3 (only tried when rung 1 got an explicit protocol_version alert)
 *
 * Never an IP literal as SNI. The winning rung is cached per (ip, port) in memory;
 * the cache entry is dropped when it stops working.
 */
import tls from 'node:tls';
import { isIP } from 'node:net';
import { createHash } from 'node:crypto';
import { analyzeCertificate, type PeerCertInfo } from './cert-diagnostics';

export type RungId = 1 | 2 | 3 | 4;

export interface RungSpec {
  id: RungId;
  label: string;
  options: tls.ConnectionOptions;
  /** Never send SNI on this rung, even for DNS names. */
  noSni: boolean;
}

export const RUNGS: Record<RungId, RungSpec> = {
  1: { id: 1, label: 'TLS1.0-1.2', options: { minVersion: 'TLSv1', maxVersion: 'TLSv1.2' }, noSni: false },
  2: { id: 2, label: 'TLS1.0', options: { minVersion: 'TLSv1', maxVersion: 'TLSv1' }, noSni: false },
  3: {
    id: 3,
    label: 'TLS1.0-compact',
    options: { minVersion: 'TLSv1', maxVersion: 'TLSv1', ciphers: 'AES256-SHA:AES128-SHA:DES-CBC3-SHA' },
    noSni: true,
  },
  4: { id: 4, label: 'TLS1.2-1.3', options: { minVersion: 'TLSv1.2', maxVersion: 'TLSv1.3' }, noSni: false },
};

export interface LadderTarget {
  /** Validated IP to dial. */
  ip: string;
  port: number;
  /** Name the user asked for (DNS name or IP literal); only a DNS name may become SNI. */
  hostname: string;
}

export interface RungAttempt {
  rung: RungId;
  ok: boolean;
  error?: string;
  timedOut?: boolean;
  ms: number;
}

export interface UpstreamInfo {
  rung: RungId;
  protocol: string;
  cipher: string;
  peer?: PeerCertInfo;
  authorizationError?: string;
  /** SHA-256 (hex) of the leaf certificate the router presented (auto sign-in binds to it) */
  certSha256?: string;
  attempts: RungAttempt[];
  fromCache: boolean;
}

export interface LadderResult {
  socket: tls.TLSSocket;
  info: UpstreamInfo;
}

export class LadderError extends Error {
  constructor(
    message: string,
    readonly attempts: RungAttempt[],
  ) {
    super(message);
    this.name = 'LadderError';
  }
}

/** The handshake worked, but "Accept old and self-signed certificates" is off. */
export class OldCertificateError extends LadderError {
  constructor(
    readonly problems: string[],
    attempts: RungAttempt[],
  ) {
    super(`Old and self-signed certificates are turned off in Settings (certificate: ${problems.join(', ')})`, attempts);
    this.name = 'OldCertificateError';
  }
}

export class LadderCache {
  private readonly map = new Map<string, RungId>();
  private key(ip: string, port: number): string {
    return `${ip}|${port}`;
  }
  get(ip: string, port: number): RungId | undefined {
    return this.map.get(this.key(ip, port));
  }
  set(ip: string, port: number, rung: RungId): void {
    this.map.set(this.key(ip, port), rung);
  }
  delete(ip: string, port: number): void {
    this.map.delete(this.key(ip, port));
  }
  clear(): void {
    this.map.clear();
  }
}

export interface LadderDeps {
  tlsConnect?: typeof tls.connect;
  cache?: LadderCache;
  handshakeTimeoutMs?: number;
  /** Test seam: lets tests adapt options for the system OpenSSL (e.g. @SECLEVEL=0). Unused in production. */
  tuneOptions?: (rung: RungSpec, options: tls.ConnectionOptions) => tls.ConnectionOptions;
  now?: () => number;
  /** "Allow TLS 1.0 and 1.1" is off: nothing below TLS 1.2 is offered to any host. */
  minVersion?: 'TLSv1.2';
  /** "Accept old and self-signed certificates" is off: a certificate with problems fails the connection. */
  requireValidCert?: boolean;
}

export const defaultLadderCache = new LadderCache();

const PROTOCOL_VERSION_ALERT = /protocol[_ ]version/i;

export function isProtocolVersionAlert(err: unknown): boolean {
  const e = err as NodeJS.ErrnoException | undefined;
  return !!e && PROTOCOL_VERSION_ALERT.test(`${e.code ?? ''} ${e.message ?? ''}`);
}

class RungError extends Error {
  constructor(
    message: string,
    readonly timedOut: boolean,
    readonly cause0?: unknown,
  ) {
    super(message);
  }
}

function attemptRung(
  spec: RungSpec,
  target: LadderTarget,
  deps: Required<Pick<LadderDeps, 'tlsConnect' | 'handshakeTimeoutMs'>> & Pick<LadderDeps, 'tuneOptions'>,
): Promise<tls.TLSSocket> {
  return new Promise((resolve, reject) => {
    let options: tls.ConnectionOptions = {
      ...spec.options,
      host: target.ip,
      port: target.port,
      rejectUnauthorized: false, // legacy routers: expired/self-signed is the norm; problems are recorded instead
    };
    if (!spec.noSni && isIP(target.hostname.replace(/^\[|\]$/g, '')) === 0) {
      options.servername = target.hostname;
    }
    if (deps.tuneOptions) options = deps.tuneOptions(spec, options);

    const socket = deps.tlsConnect(options);
    let settled = false;
    const timer = setTimeout(() => {
      if (settled) return;
      settled = true;
      socket.destroy();
      reject(new RungError(`handshake timeout after ${deps.handshakeTimeoutMs}ms`, true));
    }, deps.handshakeTimeoutMs);

    socket.once('secureConnect', () => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve(socket);
    });
    socket.once('error', (err) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      socket.destroy();
      reject(new RungError(err.message, false, err));
    });
  });
}

/** Order in which rungs are tried when nothing is cached. */
export function ladderOrder(rung1AlertedProtocolVersion: boolean): RungId[] {
  return rung1AlertedProtocolVersion ? [4, 2, 3] : [2, 3];
}

export async function connectWithLadder(target: LadderTarget, userDeps: LadderDeps = {}): Promise<LadderResult> {
  const deps = {
    tlsConnect: userDeps.tlsConnect ?? tls.connect,
    handshakeTimeoutMs: userDeps.handshakeTimeoutMs ?? 3000,
    tuneOptions: userDeps.tuneOptions,
  };
  const cache = userDeps.cache ?? defaultLadderCache;
  const now = userDeps.now ?? Date.now;
  const attempts: RungAttempt[] = [];

  const errors = new Map<RungId, unknown>();
  const legacyOff = userDeps.minVersion === 'TLSv1.2';
  const allowed = (id: RungId) => !legacyOff || RUNGS[id].options.maxVersion !== 'TLSv1';
  const specFor = (id: RungId): RungSpec =>
    legacyOff ? { ...RUNGS[id], options: { ...RUNGS[id].options, minVersion: 'TLSv1.2' } } : RUNGS[id];
  const tryRung = async (id: RungId, fromCache: boolean): Promise<LadderResult | undefined> => {
    const started = now();
    try {
      const socket = await attemptRung(specFor(id), target, deps);
      attempts.push({ rung: id, ok: true, ms: now() - started });
      const info = describe(socket, id, target, attempts, fromCache);
      if (userDeps.requireValidCert) {
        // the host name is judged by our own check (cert-diagnostics): rung 3 sends no SNI
        const chain = info.authorizationError && !/ALTNAME/.test(info.authorizationError) ? [info.authorizationError] : [];
        const problems: string[] = info.peer ? (info.peer.problems.length ? info.peer.problems : chain) : ['unreadable'];
        if (problems.length) {
          socket.destroy();
          throw new OldCertificateError(problems, [...attempts]);
        }
      }
      cache.set(target.ip, target.port, id);
      return { socket, info };
    } catch (e) {
      if (e instanceof OldCertificateError) throw e; // another rung would show the same certificate
      const re = e as RungError;
      attempts.push({ rung: id, ok: false, error: re.message, timedOut: re.timedOut, ms: now() - started });
      errors.set(id, re.cause0 ?? re);
      return undefined;
    }
  };
  const tried = (id: RungId) => attempts.some((a) => a.rung === id);

  const cached = cache.get(target.ip, target.port);
  if (cached && allowed(cached)) {
    const r = await tryRung(cached, true);
    if (r) return r;
    cache.delete(target.ip, target.port); // stale: fall through to the full ladder
  }

  if (!tried(1)) {
    const r = await tryRung(1, false);
    if (r) return r;
  }
  // with TLS 1.0 / 1.1 off only rung 1 (floor raised to 1.2) and rung 4 are left
  for (const id of legacyOff ? ([4] as RungId[]) : ladderOrder(isProtocolVersionAlert(errors.get(1)))) {
    if (tried(id) || !allowed(id)) continue;
    const r = await tryRung(id, false);
    if (r) return r;
  }
  const summary = attempts.map((a) => `rung${a.rung}:${a.timedOut ? 'timeout' : a.error}`).join('; ');
  throw new LadderError(`all TLS rungs failed (${summary})`, attempts);
}

function describe(
  socket: tls.TLSSocket,
  rung: RungId,
  target: LadderTarget,
  attempts: RungAttempt[],
  fromCache: boolean,
): UpstreamInfo {
  let peer: PeerCertInfo | undefined;
  const authError = socket.authorizationError;
  let certSha256: string | undefined;
  try {
    const raw = socket.getPeerCertificate(false)?.raw;
    if (raw) certSha256 = createHash('sha256').update(raw).digest('hex');
    if (raw) peer = analyzeCertificate(raw, target.hostname, new Date(), authError ? String(authError) : undefined);
  } catch {
    /* diagnostics only */
  }
  return {
    rung,
    protocol: socket.getProtocol() ?? 'unknown',
    cipher: socket.getCipher()?.name ?? 'unknown',
    peer,
    authorizationError: authError ? String(authError) : undefined,
    certSha256,
    attempts: [...attempts],
    fromCache,
  };
}
