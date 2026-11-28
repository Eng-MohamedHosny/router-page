/**
 * Proxy <-> mock router integration on the system Node. The ladder runs through the real TLS
 * 1.0-only mock; `tuneOptions` only adds @SECLEVEL=0 for the system OpenSSL (BoringSSL inside
 * Electron needs no such tweak - that path is covered by the Electron e2e + CI guard).
 */
import { describe, it, expect, beforeAll, afterAll, vi } from 'vitest';
import http from 'node:http';
import net from 'node:net';
import tls from 'node:tls';
import { createHash } from 'node:crypto';
import { WebSocket } from 'ws';
import { CertAuthority } from '../../src/main/ca.ts';
import { createProxyState, type ProxyState } from '../../src/main/proxy/state.ts';
import { startProxy, type RunningProxy } from '../../src/main/proxy/server.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { LadderCache } from '../../src/main/tls-ladder.ts';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { basicAuth, dechunk, header, proxyConnect, proxyForward } from '../helpers/proxy-client.ts';

let mock: MockRouter;
let ca: CertAuthority;
let state: ProxyState;
let proxy: RunningProxy;
let diagnostics: DiagnosticsStore;
let cache: LadderCache;

beforeAll(async () => {
  mock = await startMockRouter();
  ca = await CertAuthority.create();
  state = createProxyState(ca, true); // test mode: loopback is the mock
  diagnostics = new DiagnosticsStore();
  cache = new LadderCache();
  proxy = await startProxy(state, {
    diagnostics,
    ladder: { cache, tuneOptions: (_r, o) => ({ ...o, ciphers: o.ciphers ? `${o.ciphers}:@SECLEVEL=0` : 'ALL:@SECLEVEL=0' }) },
  });
});
afterAll(async () => {
  await proxy.close();
  await mock.close();
});

const auth = () => basicAuth(state.secret);

/** HTTPS GET/POST through CONNECT + TLS to the proxy's MITM (client verifies our ephemeral CA). */
async function httpsViaProxy(path: string, opts: { method?: string; body?: Buffer; headers?: string[] } = {}) {
  const r = await proxyConnect(proxy.port, `127.0.0.1:${mock.httpsPort}`, auth());
  expect(r.status).toBe(200);
  const secure = tls.connect({ socket: r.socket, host: '127.0.0.1', ca: [ca.caCertPem], servername: undefined });
  r.socket.resume();
  await new Promise<void>((res, rej) => {
    secure.once('secureConnect', () => res());
    secure.once('error', rej);
  });
  const chunks: Buffer[] = [];
  secure.on('data', (c: Buffer) => chunks.push(c));
  let head = `${opts.method ?? 'GET'} ${path} HTTP/1.1\r\nHost: 127.0.0.1:${mock.httpsPort}\r\nConnection: close\r\n`;
  for (let i = 0; i < (opts.headers?.length ?? 0); i += 2) head += `${opts.headers![i]}: ${opts.headers![i + 1]}\r\n`;
  if (opts.body) head += `Content-Length: ${opts.body.length}\r\n`;
  secure.write(head + '\r\n');
  if (opts.body) secure.write(opts.body);
  await new Promise((res) => secure.once('close', res));
  const all = Buffer.concat(chunks);
  const end = all.indexOf('\r\n\r\n');
  const head0 = all.subarray(0, end).toString('latin1');
  let body: Buffer = all.subarray(end + 4);
  if (/^transfer-encoding:\s*chunked/im.test(head0)) body = dechunk(body);
  return { head: head0, body, secure };
}

describe('TLS-to-TLS MITM through the ladder', () => {
  it('serves a TLS 1.0 / AES256-SHA / expired-cert router to a modern client', async () => {
    const res = await httpsViaProxy('/ping');
    expect(res.head).toMatch(/^HTTP\/1\.1 200/);
    expect(res.body.toString()).toBe('pong');
  });

  it('records rung, negotiated version, cipher and the upstream cert problems', () => {
    const d = diagnostics.get('127.0.0.1', mock.httpsPort)!;
    expect(d).toMatchObject({ mode: 'tls-mitm', rung: 1, protocol: 'TLSv1', cipher: 'AES256-SHA' });
    expect(d.certProblems).toEqual(expect.arrayContaining(['expired', 'self-signed', 'hostname-mismatch']));
    expect(d.peerSubject).toContain('mediarouter.home');
    expect(d.attempts.at(-1)).toMatchObject({ rung: 1, ok: true });
  });

  it('caches the winning rung per (ip, port)', async () => {
    expect(cache.get('127.0.0.1', mock.httpsPort)).toBe(1);
    await httpsViaProxy('/ping');
    expect(diagnostics.get('127.0.0.1', mock.httpsPort)!.attempts).toHaveLength(1);
  });

  it('the proxy-minted leaf is what the client sees (never the router cert), SAN = IP', async () => {
    const r = await proxyConnect(proxy.port, `127.0.0.1:${mock.httpsPort}`, auth());
    const secure = tls.connect({ socket: r.socket, host: '127.0.0.1', ca: [ca.caCertPem] });
    r.socket.resume();
    await new Promise<void>((res, rej) => {
      secure.once('secureConnect', () => res());
      secure.once('error', rej);
    });
    const peer = secure.getPeerCertificate();
    expect(secure.authorized).toBe(true);
    expect(peer.subjectaltname).toBe('IP Address:127.0.0.1');
    expect(secure.getProtocol()).toMatch(/TLSv1\.[23]/); // client side is modern TLS
    secure.destroy();
  });

  it('preserves multi-value Set-Cookie, JS-cookie login flow, and non-UTF8 bytes untouched (raw pipe)', async () => {
    const multi = await httpsViaProxy('/cookies/multi');
    expect(multi.head.match(/^set-cookie:/gim)).toHaveLength(2);

    const bin = await httpsViaProxy('/quirks/binary');
    expect([...bin.body]).toEqual([...Array(256).keys()]);

    const mal = await httpsViaProxy('/quirks/malformed');
    expect(mal.head).toContain('GarbageLineNoColon'); // the quirks reach the browser untouched
    expect(mal.body.includes(Buffer.from([0xc4, 0xe3, 0xba, 0xc3]))).toBe(true);
  });

  it('streams a multi-MB upload intact', async () => {
    const payload = Buffer.alloc(6 * 1024 * 1024, 0xab);
    for (let i = 0; i < payload.length; i += 4099) payload[i] = i & 255;
    const res = await httpsViaProxy('/upload', { method: 'POST', body: payload });
    const json = JSON.parse(res.body.toString());
    expect(json.bytes).toBe(payload.length);
    expect(json.sha256).toBe(createHash('sha256').update(payload).digest('hex'));
  });

  it('a failing upstream leaves the client with a closed connection and a diagnostics error', async () => {
    const r = await proxyConnect(proxy.port, '127.0.0.1:9', auth()); // nothing listens on the discard port
    expect(r.status).toBe(200);
    r.socket.resume();
    r.socket.write(Buffer.from([0x16, 0x03, 0x01, 0x00, 0x05, 1, 2, 3, 4, 5]));
    await new Promise((res) => r.socket.once('close', res));
    await vi.waitFor(() => expect(diagnostics.get('127.0.0.1', 9)?.error).toMatch(/all TLS rungs failed/));
  });
});

describe('CONNECT first-byte peek: non-TLS goes to a raw TCP pipe (ws://)', () => {
  it('upgrades a plain WebSocket through the tunnel', async () => {
    const r = await proxyConnect(proxy.port, `127.0.0.1:${mock.httpPort}`, auth());
    expect(r.status).toBe(200);
    const ws = new WebSocket(`ws://127.0.0.1:${mock.httpPort}/ws`, { createConnection: () => r.socket });
    r.socket.resume();
    const reply = await new Promise<string>((resolve, reject) => {
      ws.on('open', () => ws.send('hi'));
      ws.on('message', (d) => resolve(d.toString()));
      ws.on('error', reject);
    });
    expect(reply).toBe('echo:hi');
    ws.close();
    expect(diagnostics.get('127.0.0.1', mock.httpPort)!.mode).toBe('raw-tunnel');
  });

  it('upgrades a secure WebSocket through the MITM tunnel', async () => {
    const r = await proxyConnect(proxy.port, `127.0.0.1:${mock.httpsPort}`, auth());
    const secure = tls.connect({ socket: r.socket, host: '127.0.0.1', ca: [ca.caCertPem] });
    r.socket.resume();
    const ws = new WebSocket(`wss://127.0.0.1:${mock.httpsPort}/ws`, { createConnection: () => secure });
    const reply = await new Promise<string>((resolve, reject) => {
      ws.on('open', () => ws.send('over-tls'));
      ws.on('message', (d) => resolve(d.toString()));
      ws.on('error', reject);
    });
    expect(reply).toBe('echo:over-tls');
    ws.close();
  });
});

describe('absolute-form forward proxy (section 11 #2)', () => {
  const base = () => `http://127.0.0.1:${mock.httpPort}`;

  it('(a) never leaks Proxy-Authorization / Proxy-Connection to the LAN; hop-by-hop headers stripped', async () => {
    const r = await proxyForward(proxy.port, `${base()}/echo-headers`, {
      proxyAuth: auth(),
      headers: ['Proxy-Connection', 'keep-alive', 'Keep-Alive', 'timeout=5', 'X-Custom', 'kept', 'Cookie', 'a=1'],
    });
    expect(r.status).toBe(200);
    const echoed = JSON.parse(r.body.toString()) as { raw: string[] };
    const names = echoed.raw.filter((_, i) => i % 2 === 0).map((n) => n.toLowerCase());
    expect(names).not.toContain('proxy-authorization');
    expect(names).not.toContain('proxy-connection');
    expect(names).not.toContain('keep-alive');
    expect(JSON.stringify(echoed.raw)).not.toContain(state.secret);
    expect(names).toEqual(expect.arrayContaining(['host', 'x-custom', 'cookie']));
  });

  it('(b) uses a non-keepalive upstream (Connection: close)', async () => {
    const r = await proxyForward(proxy.port, `${base()}/echo-headers`, { proxyAuth: auth() });
    const echoed = JSON.parse(r.body.toString()) as { raw: string[] };
    const i = echoed.raw.findIndex((n, k) => k % 2 === 0 && n.toLowerCase() === 'connection');
    expect(echoed.raw[i + 1]).toBe('close');
  });

  it('(c) preserves multi-value Set-Cookie as separate headers', async () => {
    const r = await proxyForward(proxy.port, `${base()}/cookies/multi`, { proxyAuth: auth() });
    expect(header(r, 'set-cookie')).toEqual(['a=1; Path=/', 'b=2; Path=/']);
    expect(header(r, 'connection').join()).not.toMatch(/keep-alive/i);
  });

  it('does not follow redirects: the 307 goes straight back to the browser', async () => {
    const r = await proxyForward(proxy.port, `${base()}/redirect307`, { proxyAuth: auth() });
    expect(r.status).toBe(307);
    expect(header(r, 'location')).toEqual(['/target.html']);
  });

  it('tolerates malformed upstream headers and keeps non-UTF8 body bytes intact', async () => {
    const r = await proxyForward(proxy.port, `${base()}/quirks/lenient`, { proxyAuth: auth() });
    expect(r.status).toBe(200);
    expect(header(r, 'set-cookie')).toEqual(['q=1']);
    expect(header(r, 'x-weird')).toEqual([]); // control char header dropped, not fatal
    expect(r.body.includes(Buffer.from([0xc4, 0xe3, 0xba, 0xc3]))).toBe(true);
    const bin = await proxyForward(proxy.port, `${base()}/quirks/binary`, { proxyAuth: auth() });
    expect([...bin.body]).toEqual([...Array(256).keys()]);
  });

  it('streams a request body upstream (POST upload)', async () => {
    const payload = Buffer.alloc(3 * 1024 * 1024, 7);
    const r = await proxyForward(proxy.port, `${base()}/upload`, { proxyAuth: auth(), method: 'POST', body: payload });
    expect(JSON.parse(r.body.toString())).toEqual({ bytes: payload.length, sha256: createHash('sha256').update(payload).digest('hex') });
  });

  it('returns 502 when the upstream is down', async () => {
    const r = await proxyForward(proxy.port, 'http://127.0.0.1:9/', { proxyAuth: auth() });
    expect(r.status).toBe(502);
  });

  it('reuses a keep-alive client socket across 20 requests without leaking listeners or warnings', async () => {
    const agent = new http.Agent({ keepAlive: true, maxSockets: 1 });
    const warnings: Error[] = [];
    const onWarning = (w: Error) => warnings.push(w);
    let serverSocket: net.Socket | undefined;
    let conns = 0;
    const onConn = (s: net.Socket) => {
      conns++;
      serverSocket = s;
    };
    process.on('warning', onWarning);
    proxy.server.on('connection', onConn);
    const getOnce = () =>
      new Promise<{ status: number; body: string }>((resolve, reject) => {
        const req = http.request(
          {
            host: '127.0.0.1',
            port: proxy.port,
            method: 'GET',
            path: `${base()}/ping`,
            agent,
            headers: { 'Proxy-Authorization': auth(), Connection: 'keep-alive' },
          },
          (res) => {
            const chunks: Buffer[] = [];
            res.on('data', (c: Buffer) => chunks.push(c));
            res.on('end', () => resolve({ status: res.statusCode ?? 0, body: Buffer.concat(chunks).toString() }));
            res.on('error', reject);
          },
        );
        req.on('error', reject);
        req.end();
      });
    try {
      let afterFirst: { error: number; close: number } | undefined;
      for (let i = 0; i < 20; i++) {
        const r = await getOnce();
        expect(r).toEqual({ status: 200, body: 'pong' });
        if (i === 0) {
          expect(serverSocket).toBeDefined();
          afterFirst = { error: serverSocket!.listenerCount('error'), close: serverSocket!.listenerCount('close') };
        }
      }
      expect(conns).toBe(1);
      expect(serverSocket!.listenerCount('error')).toBe(afterFirst!.error);
      expect(serverSocket!.listenerCount('close')).toBe(afterFirst!.close);
      expect(warnings).toEqual([]);
    } finally {
      proxy.server.off('connection', onConn);
      process.off('warning', onWarning);
      agent.destroy();
    }
  });
});
