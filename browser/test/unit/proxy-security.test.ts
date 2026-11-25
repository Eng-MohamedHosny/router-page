/**
 * Security regression tests (plan section 7) against the REAL proxy implementation, with
 * injected resolver/dialer so no external network is touched.
 */
import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import net from 'node:net';
import { CertAuthority } from '../../src/main/ca.ts';
import { createProxyState, type ProxyState } from '../../src/main/proxy/state.ts';
import { startProxy, type RunningProxy } from '../../src/main/proxy/server.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { basicAuth, proxyConnect, proxyForward } from '../helpers/proxy-client.ts';

const DNS: Record<string, string[]> = {
  'cdn.example.com': ['93.184.216.34'],
  'mixed.example.com': ['93.184.216.34', '192.168.1.1'],
  'rebind.example.com': ['127.0.0.1'],
  'lan.home': ['192.168.1.250'],
};

let ca: CertAuthority;
let echo: net.Server;
let echoPort: number;
const dialed: { host: string; port: number }[] = [];
const resolveCalls: string[] = [];

async function make(testMode: boolean) {
  const state = createProxyState(ca, testMode);
  const diagnostics = new DiagnosticsStore();
  const proxy = await startProxy(state, {
    diagnostics,
    resolver: async (h) => {
      resolveCalls.push(h);
      const a = DNS[h];
      if (!a) throw Object.assign(new Error('nx'), { code: 'ENOTFOUND' });
      return a.map((address) => ({ address, family: 4 }));
    },
    // any dial is redirected to the local echo server, but we record where it WOULD have gone
    netConnect: (o) => {
      const opts = o as net.TcpNetConnectOpts;
      dialed.push({ host: String(opts.host), port: Number(opts.port) });
      return net.connect(echoPort, '127.0.0.1');
    },
    publicDialTimeoutMs: 500,
  });
  return { state, proxy, diagnostics };
}

let prod: { state: ProxyState; proxy: RunningProxy; diagnostics: DiagnosticsStore };

beforeAll(async () => {
  ca = await CertAuthority.create();
  echo = net.createServer((s) => s.pipe(s));
  await new Promise<void>((r) => echo.listen(0, '127.0.0.1', () => r()));
  echoPort = (echo.address() as net.AddressInfo).port;
  prod = await make(false);
});
afterAll(async () => {
  await prod.proxy.close();
  echo.close();
});

describe('proxy authentication', () => {
  it('rejects an unauthenticated CONNECT with 407 + a Basic challenge', async () => {
    const r = await proxyConnect(prod.proxy.port, '192.168.1.1:443');
    expect(r.status).toBe(407);
    expect(r.headers['proxy-authenticate']).toMatch(/^Basic/);
    r.socket.destroy();
  });
  it('rejects a CONNECT with the wrong secret', async () => {
    const r = await proxyConnect(prod.proxy.port, '192.168.1.1:443', basicAuth('not-the-secret'));
    expect(r.status).toBe(407);
    r.socket.destroy();
  });
  it('rejects unauthenticated absolute-form requests with 407', async () => {
    const r = await proxyForward(prod.proxy.port, 'http://192.168.1.1/');
    expect(r.status).toBe(407);
  });
  it('rejects non-absolute (direct) requests to the proxy', async () => {
    const r = await proxyForward(prod.proxy.port, '/', { proxyAuth: basicAuth(prod.state.secret) });
    expect(r.status).toBe(400);
  });
  it('listens on loopback only, on an ephemeral port', () => {
    expect((prod.proxy.server.address() as net.AddressInfo).address).toBe('127.0.0.1');
    expect(prod.proxy.port).toBeGreaterThan(1023);
  });
});

describe('scope enforcement', () => {
  const auth = () => basicAuth(prod.state.secret);

  it('refuses loopback in production mode (CONNECT and absolute-form, literal and via DNS rebinding)', async () => {
    for (const target of ['127.0.0.1:443', '[::1]:443', 'rebind.example.com:443']) {
      const r = await proxyConnect(prod.proxy.port, target, auth());
      expect(r.status, target).toBe(403);
      expect(r.headers['x-routerpage-reason']).toBe('loopback-not-allowed');
      r.socket.destroy();
    }
    const f = await proxyForward(prod.proxy.port, 'http://127.0.0.1:8080/', { proxyAuth: auth() });
    expect(f.status).toBe(403);
  });

  it('refuses link-local / reserved targets', async () => {
    for (const target of ['169.254.169.254:80', '0.0.0.0:80', '[fe80::1]:80']) {
      const r = await proxyConnect(prod.proxy.port, target, auth());
      expect(r.status, target).toBe(403);
      r.socket.destroy();
    }
  });

  it('mixed public/private DNS answers are refused outright', async () => {
    const r = await proxyConnect(prod.proxy.port, 'mixed.example.com:443', auth());
    expect(r.status).toBe(403);
    expect(r.headers['x-routerpage-reason']).toBe('mixed-answers');
    r.socket.destroy();
  });

  it('a DNS name resolving to a PUBLIC ip is tunnelled raw, never MITM-ed', async () => {
    dialed.length = 0;
    const r = await proxyConnect(prod.proxy.port, 'cdn.example.com:443', auth());
    expect(r.status).toBe(200);
    // Send something that looks like a TLS record; a MITM would try to handshake, a raw tunnel echoes it.
    const probe = Buffer.from([0x16, 0x03, 0x01, 0x00, 0x04, 0xde, 0xad, 0xbe, 0xef]);
    const echoed = await new Promise<Buffer>((resolve) => {
      r.socket.once('data', resolve);
      r.socket.resume();
      r.socket.write(probe);
    });
    expect(echoed.equals(probe)).toBe(true);
    expect(dialed).toEqual([{ host: '93.184.216.34', port: 443 }]); // validated IP, not the name
    expect(prod.state.publicTunnelHosts.has('cdn.example.com')).toBe(true);
    expect(prod.state.ca.isMintedLeaf('cdn.example.com', 'x')).toBe(false);
    r.socket.destroy();
  });

  it('public tunnels are limited to :443', async () => {
    const r = await proxyConnect(prod.proxy.port, 'cdn.example.com:8443', auth());
    expect(r.status).toBe(403);
    expect(r.headers['x-routerpage-reason']).toBe('public-port-not-allowed');
    r.socket.destroy();
  });

  it('plain http:// to a public host is never forwarded', async () => {
    dialed.length = 0;
    const r = await proxyForward(prod.proxy.port, 'http://cdn.example.com/a.css', { proxyAuth: auth() });
    expect(r.status).toBe(403);
    expect(dialed).toEqual([]);
  });

  it('resolves exactly once per request and dials the validated IP, not the name (rebinding)', async () => {
    resolveCalls.length = 0;
    dialed.length = 0;
    const r = await proxyConnect(prod.proxy.port, 'lan.home:80', auth());
    expect(r.status).toBe(200);
    r.socket.resume();
    r.socket.write('GET / HTTP/1.1\r\n\r\n');
    await new Promise((res) => r.socket.once('data', res));
    expect(resolveCalls).toEqual(['lan.home']);
    expect(dialed).toEqual([{ host: '192.168.1.250', port: 80 }]);
    r.socket.destroy();
  });

  it('unresolvable names are refused, not dialled', async () => {
    const r = await proxyConnect(prod.proxy.port, 'nope.invalid:443', auth());
    expect(r.status).toBe(403);
    expect(r.headers['x-routerpage-reason']).toMatch(/^dns-failure/);
    r.socket.destroy();
  });

  it('records blocked attempts in diagnostics', () => {
    expect(prod.diagnostics.get('127.0.0.1', 443)).toMatchObject({ mode: 'blocked', error: 'loopback-not-allowed' });
  });
});

describe('public dial timeout', () => {
  it('gives up on a silent public host after the configured timeout (offline setups must not stall)', async () => {
    const state = createProxyState(ca, false);
    // a listener that never completes: dial to an unroutable-ish blackhole via a socket that never connects
    const { Socket } = net;
    const proxy = await startProxy(state, {
      diagnostics: new DiagnosticsStore(),
      resolver: async () => [{ address: '93.184.216.34', family: 4 }],
      netConnect: () => new Socket(), // never connects, never errors
      publicDialTimeoutMs: 300,
    });
    const started = Date.now();
    const r = await proxyConnect(proxy.port, 'slow.example.com:443', basicAuth(state.secret));
    expect(r.status).toBe(502);
    expect(Date.now() - started).toBeLessThan(2000);
    r.socket.destroy();
    await proxy.close();
  });
});
