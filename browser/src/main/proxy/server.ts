/**
 * The in-process proxy (plan 5.1 + section 11).
 *
 * Listens on 127.0.0.1:<ephemeral>, demands a per-launch Proxy-Authorization secret,
 * and handles three request kinds after a one-time resolve + scope classification:
 *
 *  CONNECT, private target  -> 200, then PEEK the first client byte:
 *                              0x16 (TLS ClientHello) -> TLS-to-TLS MITM: client side terminated
 *                                with a leaf from the ephemeral CA, upstream dialed through the
 *                                TLS ladder, then raw byte piping (no HTTP parsing: cookies,
 *                                401s, redirects, WebSockets, uploads stay native to Chromium);
 *                              anything else (e.g. ws://) -> raw TCP pipe to the validated IP.
 *  absolute-form http://    -> forward proxy for private targets (guards a-d, section 11 #2).
 *                              Lenient with broken routers, like a desktop browser: the body is
 *                              re-framed (upstream Content-Length dropped) and a short one is ended
 *                              cleanly. A router that answers nothing usable gets
 *                              'bad-upstream-response', not 'upstream-error'.
 *  CONNECT, public target   -> plain TCP tunnel, :443 only, 3 s dial timeout, never MITM'd and
 *                              never given relaxed TLS. Whether a public request is *allowed at
 *                              all* (resource type, method, redirects) is decided earlier by the
 *                              webRequest policy; this is only the network-level backstop.
 *
 * Anything else (loopback in production, mixed public/private answers, reserved ranges,
 * plain-HTTP to public hosts) is refused with 403.
 */
import http from 'node:http';
import net from 'node:net';
import tls from 'node:tls';
import { Duplex } from 'node:stream';
import { resolveScope, normalizeHost, type Resolver, type ScopeDecision } from '../scope-policy';
import { connectWithLadder, LadderError, type LadderDeps } from '../tls-ladder';
import type { DiagnosticsStore } from '../diagnostics';
import { parseAuthority } from './authority';
import { dropContentLength, filterRequestHeaders, filterResponseHeaders, responseHasBody } from './headers';
import { isProxyAuthorized, type ProxyState } from './state';

export interface ProxyDeps {
  diagnostics: DiagnosticsStore;
  resolver?: Resolver;
  /** Raw TCP dialer (test seam). */
  netConnect?: (options: net.NetConnectOpts) => net.Socket;
  ladder?: LadderDeps;
  log?: (message: string) => void;
  /** Dial timeout for public tunnels (default 3000 ms, plan section 11 #1). */
  publicDialTimeoutMs?: number;
  /** Dial timeout for private raw tunnels / forwarded HTTP (default 10000 ms). */
  privateDialTimeoutMs?: number;
  /** How long to wait for the first byte after `200` on CONNECT (default 20000 ms). */
  peekTimeoutMs?: number;
  /**
   * Strict LAN-only backstop (Legacy channel): called with the host of every public CONNECT; return
   * false to refuse the tunnel (403). Omitted = public tunnels follow only the webRequest policy.
   */
  allowPublicTunnel?: (host: string) => boolean;
  /** The user's security switches, read per upstream connection (default: both allowed). */
  tlsPolicy?: () => { allowLegacyTls: boolean; acceptOldCerts: boolean };
}

export interface RunningProxy {
  server: http.Server;
  port: number;
  close(): Promise<void>;
  /** Drops every tunnel (a security switch changed: the new rules must apply to new connections). */
  dropConnections(): void;
  /** Pins (ip, port) to one certificate and drops live tunnels that use another. Returns the unpin. */
  pin(ip: string, port: number, certSha256: string): () => void;
}

const noop = () => {};
const UPSTREAM_TIMEOUT = 'upstream timeout';

export async function startProxy(state: ProxyState, deps: ProxyDeps): Promise<RunningProxy> {
  const proxy = new Proxy(state, deps);
  const server = http.createServer((req, res) => void proxy.handleRequest(req, res));
  server.on('connect', (req, socket, head) => void proxy.handleConnect(req, socket as net.Socket, head));
  server.on('clientError', (_e, socket) => socket.destroy());
  // Node 16 (Electron 22, Legacy channel) has no server.closeAllConnections(): track client sockets ourselves.
  const clientConns = new Set<net.Socket>();
  server.on('connection', (s) => {
    clientConns.add(s);
    s.once('close', () => clientConns.delete(s));
  });
  server.requestTimeout = 0; // multi-MB uploads must not be cut off
  await new Promise<void>((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => resolve());
  });
  const port = (server.address() as net.AddressInfo).port;
  state.port = port;
  return {
    server,
    port,
    close: () =>
      new Promise<void>((resolve) => {
        proxy.destroyAll();
        server.close(() => resolve());
        for (const c of clientConns) c.destroy();
      }),
    dropConnections: () => proxy.destroyAll(),
    pin: (ip, port, sha) => proxy.pin(ip, port, sha),
  };
}

class Proxy {
  private readonly sockets = new Set<Duplex>();
  private readonly seenClients = new WeakSet<Duplex>();
  /** live MITM upstreams and the certificate each one presented */
  private readonly upstreams = new Map<Duplex, { key: string; sha?: string }>();

  pin(ip: string, port: number, sha: string): () => void {
    const key = `${ip}|${port}`;
    this.state.certPins.set(key, sha);
    for (const [socket, u] of this.upstreams) if (u.key === key && u.sha !== sha) socket.destroy();
    return () => {
      if (this.state.certPins.get(key) === sha) this.state.certPins.delete(key);
    };
  }

  constructor(
    private readonly state: ProxyState,
    private readonly deps: ProxyDeps,
  ) {}

  destroyAll(): void {
    for (const s of this.sockets) s.destroy();
  }

  private track(...socks: Duplex[]): void {
    for (const s of socks) {
      if (this.sockets.has(s)) continue;
      this.sockets.add(s);
      s.once('close', () => this.sockets.delete(s));
    }
  }

  private attachClient(socket: net.Socket): void {
    if (this.seenClients.has(socket)) return;
    this.seenClients.add(socket);
    this.track(socket);
    socket.on('error', noop);
  }

  private log(m: string): void {
    this.deps.log?.(m);
  }

  private dial(opts: net.NetConnectOpts): net.Socket {
    return (this.deps.netConnect ?? net.connect)(opts);
  }

  private scope(host: string): Promise<ScopeDecision> {
    return resolveScope(host, { testMode: this.state.testMode, resolver: this.deps.resolver });
  }

  /** Dial with a hard timeout; resolves with a connected socket. */
  private dialWithTimeout(ip: string, port: number, timeoutMs: number): Promise<net.Socket> {
    return new Promise((resolve, reject) => {
      const s = this.dial({ host: ip, port });
      this.track(s);
      s.setNoDelay(true);
      let done = false;
      const timer = setTimeout(() => {
        if (done) return;
        done = true;
        s.destroy();
        reject(new Error(`dial timeout after ${timeoutMs}ms`));
      }, timeoutMs);
      s.once('connect', () => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        resolve(s);
      });
      s.once('error', (e) => {
        if (done) return;
        done = true;
        clearTimeout(timer);
        reject(e);
      });
    });
  }

  // ---------------------------------------------------------------- CONNECT

  async handleConnect(req: http.IncomingMessage, client: net.Socket, head: Buffer): Promise<void> {
    this.attachClient(client);
    client.setNoDelay(true);
    this.log(`CONNECT ${req.url}`);

    if (!isProxyAuthorized(req.headers['proxy-authorization'], this.state)) {
      return rejectSocket(client, 407, 'proxy-auth-required');
    }
    const auth = parseAuthority(req.url ?? '');
    if (!auth) return rejectSocket(client, 400, 'bad-authority');

    const scope = await this.scope(auth.host);
    if (scope.kind === 'blocked' || !scope.ip) {
      this.deps.diagnostics.recordMode(auth.host, auth.port, undefined, 'blocked', scope.reason);
      this.log(`CONNECT ${auth.host}:${auth.port} refused: ${scope.reason}`);
      return rejectSocket(client, 403, scope.reason ?? 'out-of-scope');
    }

    if (scope.kind === 'public') return this.publicTunnel(client, head, auth.host, auth.port, scope.ip);
    return this.privateTunnel(client, head, auth.host, auth.port, scope.ip);
  }

  /** Public targets: plain TCP tunnel, :443 only. No MITM, no TLS relaxation. */
  private async publicTunnel(client: net.Socket, head: Buffer, host: string, port: number, ip: string) {
    if (port !== 443) {
      this.deps.diagnostics.recordMode(host, port, ip, 'blocked', 'public-non-443');
      return rejectSocket(client, 403, 'public-port-not-allowed');
    }
    if (this.deps.allowPublicTunnel && !this.deps.allowPublicTunnel(normalizeHost(host))) {
      this.deps.diagnostics.recordMode(host, port, ip, 'blocked', 'public-blocked-strict-lan');
      return rejectSocket(client, 403, 'public-blocked-strict-lan');
    }
    let upstream: net.Socket;
    try {
      upstream = await this.dialWithTimeout(ip, port, this.deps.publicDialTimeoutMs ?? 3000);
    } catch (e) {
      this.deps.diagnostics.recordMode(host, port, ip, 'public-tunnel', (e as Error).message);
      return rejectSocket(client, 502, 'public-dial-failed');
    }
    // Remember the host so the cert verify proc hands verification back to Chromium (-3).
    this.state.publicTunnelHosts.add(normalizeHost(host));
    this.deps.diagnostics.recordMode(host, port, ip, 'public-tunnel');
    if (client.destroyed) { upstream.destroy(); return; }
    client.write('HTTP/1.1 200 Connection Established\r\n\r\n');
    if (head.length) upstream.write(head);
    pipeBoth(client, upstream);
  }

  private async privateTunnel(client: net.Socket, head: Buffer, host: string, port: number, ip: string) {
    client.write('HTTP/1.1 200 Connection Established\r\n\r\n');

    // Peek the first byte: 0x16 = TLS handshake record, anything else = not TLS.
    const first = await peekFirstChunk(client, head, this.deps.peekTimeoutMs ?? 20000);
    if (!first) { client.destroy(); return; }

    if (first[0] === 0x16) return this.tlsMitm(client, first, host, port, ip);
    return this.rawTunnel(client, first, host, port, ip);
  }

  private async rawTunnel(client: net.Socket, first: Buffer, host: string, port: number, ip: string) {
    let upstream: net.Socket;
    try {
      upstream = await this.dialWithTimeout(ip, port, this.deps.privateDialTimeoutMs ?? 10000);
    } catch (e) {
      this.deps.diagnostics.recordMode(host, port, ip, 'raw-tunnel', (e as Error).message);
      { client.destroy(); return; }
    }
    this.deps.diagnostics.recordMode(host, port, ip, 'raw-tunnel');
    upstream.write(first);
    pipeBoth(client, upstream);
  }

  private async tlsMitm(client: net.Socket, first: Buffer, host: string, port: number, ip: string) {
    const policy = this.deps.tlsPolicy?.();
    const ladderP = connectWithLadder(
      { ip, port, hostname: host },
      {
        ...this.deps.ladder,
        ...(policy && !policy.allowLegacyTls ? { minVersion: 'TLSv1.2' as const } : {}),
        ...(policy && !policy.acceptOldCerts ? { requireValidCert: true } : {}),
      },
    );
    ladderP.catch(noop); // handled below; avoid unhandled-rejection if the client side fails first

    let clientTls: tls.TLSSocket;
    try {
      const leaf = await this.state.ca.leafFor(host);
      // Wrap in a JS Duplex: TLSSocket would otherwise adopt the raw handle and lose the peeked bytes.
      const wrapped = prependedDuplex(client, first);
      this.track(wrapped);
      clientTls = new tls.TLSSocket(wrapped, { isServer: true, secureContext: leaf.secureContext });
    } catch (e) {
      void ladderP.then((r) => r.socket.destroy(), noop);
      this.log(`leaf mint failed for ${host}: ${(e as Error).message}`);
      { client.destroy(); return; }
    }
    this.track(clientTls);
    clientTls.on('error', noop);
    const handshaken = new Promise<void>((resolve, reject) => {
      clientTls.once('secure', () => resolve());
      clientTls.once('error', reject);
      clientTls.once('close', () => reject(new Error('client closed during handshake')));
    });
    handshaken.catch(noop);

    const [up, cl] = await Promise.allSettled([ladderP, handshaken]);
    if (up.status === 'rejected') {
      const err = up.reason as Error;
      const attempts = err instanceof LadderError ? err.attempts : [];
      this.deps.diagnostics.recordFailure(host, port, ip, err.message, attempts);
      this.log(`upstream ${host}:${port} failed: ${err.message}`);
      clientTls.destroy();
      return;
    }
    const upstream = up.value;
    this.track(upstream.socket);
    upstream.socket.on('error', noop);
    const key = `${ip}|${port}`;
    const pinned = this.state.certPins.get(key);
    if (pinned && upstream.info.certSha256 !== pinned) {
      this.deps.diagnostics.recordFailure(host, port, ip, 'certificate changed while signing in', upstream.info.attempts);
      this.log(`upstream ${host}:${port} refused: certificate differs from the pinned one`);
      upstream.socket.destroy();
      clientTls.destroy();
      return;
    }
    this.upstreams.set(upstream.socket, { key, sha: upstream.info.certSha256 });
    upstream.socket.once('close', () => this.upstreams.delete(upstream.socket));
    this.deps.diagnostics.recordUpstream(host, port, ip, upstream.info);
    if (cl.status === 'rejected') {
      // Chromium refused our leaf (or hung up); nothing to pipe.
      this.log(`client TLS handshake for ${host} failed: ${(cl.reason as Error).message}`);
      upstream.socket.destroy();
      return;
    }
    upstream.socket.setNoDelay(true);
    pipeBoth(clientTls, upstream.socket);
  }

  // ------------------------------------------------------- absolute-form HTTP

  async handleRequest(req: http.IncomingMessage, res: http.ServerResponse): Promise<void> {
    this.attachClient(req.socket);
    this.log(`${req.method} ${req.url}`);
    const fail = (status: number, reason: string) => {
      this.log(`-> ${status} ${reason}`);
      if (res.headersSent) { res.destroy(); return; }
      res.writeHead(status, {
        'Content-Length': '0',
        Connection: 'close',
        'X-RouterPage-Reason': reason,
        ...(status === 407 ? { 'Proxy-Authenticate': 'Basic realm="Router Page"' } : {}),
      });
      res.end();
    };

    if (!isProxyAuthorized(req.headers['proxy-authorization'], this.state)) return fail(407, 'proxy-auth-required');

    let url: URL;
    try {
      url = new URL(req.url ?? '');
    } catch {
      return fail(400, 'not-absolute-form');
    }
    if (url.protocol !== 'http:') return fail(400, 'only-http-absolute-form');

    const port = Number(url.port || 80);
    const hostname = url.hostname.replace(/^\[|\]$/g, '');
    const scope = await this.scope(hostname);
    if (scope.kind !== 'private' || !scope.ip) {
      // Plain HTTP to public hosts is never forwarded (public sub-resources go through the TLS tunnel).
      this.deps.diagnostics.recordMode(hostname, port, undefined, 'blocked', scope.reason ?? 'public-plain-http');
      return fail(403, scope.reason ?? 'public-plain-http');
    }

    const headers = filterRequestHeaders(req.rawHeaders); // guard (a)
    if (!headers.some((h, i) => i % 2 === 0 && h.toLowerCase() === 'host')) headers.push('Host', url.host);
    headers.push('Connection', 'close');

    let upstream: http.ClientRequest;
    try {
      upstream = http.request({
        host: scope.ip, // dial the validated IP, not the name
        port,
        method: req.method,
        path: url.pathname + url.search,
        headers: headers as unknown as http.OutgoingHttpHeaders, // Node accepts the flat raw array form
        agent: new http.Agent({ keepAlive: false }), // guard (b)
        insecureHTTPParser: true, // tolerate quirky embedded servers
        setHost: false,
      });
    } catch (e) {
      return fail(400, `bad-request:${(e as Error).message}`);
    }
    this.deps.diagnostics.recordMode(hostname, port, scope.ip, 'http-forward');

    upstream.setTimeout(this.deps.privateDialTimeoutMs ? this.deps.privateDialTimeoutMs * 3 : 30000, () =>
      upstream.destroy(new Error(UPSTREAM_TIMEOUT)),
    );
    let connected = false;
    let answered = false;
    upstream.on('socket', (s) => {
      this.track(s);
      if (s.connecting) s.once('connect', () => (connected = true));
      else connected = true;
    });
    // `on`, not `once`: a parse error after the response started may be followed by more
    upstream.on('error', (e) => {
      if (req.socket.destroyed) return; // Chromium gave up first
      this.log(`forward ${hostname}:${port} failed: ${e.message}`);
      if (answered) return; // relayBody() finishes whatever already arrived
      // connected but nothing usable came back: the router WAS reached
      if (connected && e.message !== UPSTREAM_TIMEOUT) {
        this.deps.diagnostics.recordNote(hostname, port, `broken response: ${e.message}`);
        return fail(502, 'bad-upstream-response');
      }
      fail(502, 'upstream-error');
    });
    upstream.once('response', (up) => {
      answered = true;
      this.log(`upstream ${up.statusCode} ${JSON.stringify(up.rawHeaders)}`);
      const status = up.statusCode ?? 502;
      const hasBody = responseHasBody(req.method, status);
      let raw = sanitizeRawHeaders(filterResponseHeaders(up.rawHeaders)); // guard (c)
      if (hasBody) raw = dropContentLength(raw);
      try {
        const msg = safeStatusMessage(up.statusMessage);
        if (msg) res.writeHead(status, msg, raw);
        else res.writeHead(status, raw);
      } catch {
        upstream.destroy();
        return fail(502, 'bad-upstream-response');
      }
      // never follow redirects: 3xx goes straight back to Chromium
      this.relayBody(req, res, up, hasBody, (note) => {
        this.log(`forward ${hostname}:${port} ${note}`);
        this.deps.diagnostics.recordNote(hostname, port, note);
      });
    });
    res.on('close', () => {
      if (!res.writableFinished) upstream.destroy();
    });
    req.pipe(upstream);
  }

  /**
   * Copies a router's body to Chromium. An upstream that stops early still ends the response cleanly, so
   * Chromium shows what arrived. Bytes beyond the declared Content-Length are discarded by Node's parser.
   */
  private relayBody(
    req: http.IncomingMessage,
    res: http.ServerResponse,
    up: http.IncomingMessage,
    hasBody: boolean,
    report: (note: string) => void,
  ): void {
    const declared = hasBody ? Number(up.headers['content-length'] ?? NaN) : NaN;
    let received = 0;
    let done = false;
    const finish = () => {
      if (done) return;
      done = true;
      if (req.socket.destroyed) return;
      const short = hasBody && (!up.complete || received < declared);
      if (short) report(`short body: expected ${Number.isNaN(declared) ? 'more' : declared} got ${received}`);
      // a 200 with nothing at all is not a page: dropping it gives an honest error instead of a blank one
      // (the headers are not on the wire yet, they leave with the first byte)
      // a cut-off download (e.g. a config backup) must fail visibly, never save as if complete
      const attachment = /^\s*attachment/i.test(String(up.headers['content-disposition'] ?? ''));
      if (short && (attachment || (received === 0 && up.statusCode === 200))) res.destroy();
      else res.end();
    };
    up.on('data', (chunk: Buffer) => {
      received += chunk.length;
      if (!res.write(chunk)) up.pause();
    });
    res.on('drain', () => up.resume());
    up.once('end', finish);
    up.once('aborted', () => {
      // emitted just before Node destroys the stream: take what is still buffered (read() emits 'data')
      while (up.read() !== null);
      finish();
    });
    up.on('error', finish);
    up.once('close', () => {
      if (!up.complete) finish();
    });
  }
}

// ------------------------------------------------------------------ helpers

function rejectSocket(socket: net.Socket, status: number, reason: string): void {
  const text = { 400: 'Bad Request', 403: 'Forbidden', 407: 'Proxy Authentication Required', 502: 'Bad Gateway' }[status] ?? 'Error';
  const extra = status === 407 ? 'Proxy-Authenticate: Basic realm="Router Page"\r\n' : '';
  socket.end(
    `HTTP/1.1 ${status} ${text}\r\n${extra}X-RouterPage-Reason: ${reason}\r\nConnection: close\r\nContent-Length: 0\r\n\r\n`,
  );
}

/** Resolves with the first bytes sent by the client (already-buffered `head` wins). */
function peekFirstChunk(socket: net.Socket, head: Buffer, timeoutMs: number): Promise<Buffer | null> {
  if (head.length > 0) return Promise.resolve(head);
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      socket.removeListener('data', onData);
      resolve(null);
    }, timeoutMs);
    const onData = (chunk: Buffer) => {
      clearTimeout(timer);
      socket.pause();
      resolve(chunk);
    };
    socket.once('data', onData);
    socket.once('close', () => {
      clearTimeout(timer);
      resolve(null);
    });
  });
}

/**
 * A Duplex view of `socket` that first replays the already-peeked bytes. Used to feed a
 * TLS server socket without it adopting the net.Socket handle (which would drop them).
 */
export function prependedDuplex(socket: net.Socket, first: Buffer): Duplex {
  const d = new Duplex({
    read() {
      socket.resume();
    },
    write(chunk, _enc, cb) {
      socket.write(chunk, cb);
    },
    final(cb) {
      socket.end(cb);
    },
    destroy(err, cb) {
      socket.destroy(err ?? undefined);
      cb(err);
    },
  });
  d.push(first);
  socket.on('data', (c: Buffer) => {
    if (!d.push(c)) socket.pause();
  });
  socket.once('end', () => d.push(null));
  socket.once('close', () => d.destroy());
  socket.on('error', (e) => d.destroy(e));
  return d;
}

/** Bidirectional raw pipe; tears both sides down together. */
export function pipeBoth(a: Duplex, b: Duplex): void {
  a.on('error', noop);
  b.on('error', noop);
  a.pipe(b);
  b.pipe(a);
  const closeBoth = () => {
    a.destroy();
    b.destroy();
  };
  a.once('close', closeBoth);
  b.once('close', closeBoth);
  a.resume?.();
}

/** Drops header names/values Node would refuse to write (malformed upstream headers). */
export function sanitizeRawHeaders(raw: string[]): string[] {
  const out: string[] = [];
  for (let i = 0; i < raw.length; i += 2) {
    try {
      http.validateHeaderName(raw[i]!);
      http.validateHeaderValue(raw[i]!, raw[i + 1]!);
      out.push(raw[i]!, raw[i + 1]!);
    } catch {
      /* skip malformed header line */
    }
  }
  return out;
}

function safeStatusMessage(msg: string | undefined): string {
  return msg && /^[\t\x20-\x7e]*$/.test(msg) ? msg : '';
}
