/** Reachability, network info parsing, scan labels, and the security switches wired into the ladder. */
import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import net from 'node:net';
import tls from 'node:tls';
import { parseTestPorts, reach, unreachableCode } from '../../src/main/net/reach.ts';
import { parseDefaultRoutes, parseWifiName, readNetworkInfo, subnetOf } from '../../src/main/net/network-info.ts';
import { identify, labelFrom, parseHttpResponse, scanCandidates, scanNetwork } from '../../src/main/net/scan.ts';
import { connectWithLadder, LadderCache, LadderError, OldCertificateError, type LadderDeps } from '../../src/main/tls-ladder.ts';
import { startProxy } from '../../src/main/proxy/server.ts';
import { createProxyState } from '../../src/main/proxy/state.ts';
import { CertAuthority } from '../../src/main/ca.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { basicAuth, proxyConnect } from '../helpers/proxy-client.ts';

/** system OpenSSL needs @SECLEVEL=0 for TLS 1.0 (BoringSSL in Electron does not) */
const tune: LadderDeps['tuneOptions'] = (_r, o) => ({ ...o, ciphers: o.ciphers ? `${o.ciphers}:@SECLEVEL=0` : 'ALL:@SECLEVEL=0' });

let mock: MockRouter;
beforeAll(async () => {
  mock = await startMockRouter();
});
afterAll(async () => {
  await mock.close();
});

const target = () => ({ ip: '127.0.0.1', port: mock.httpsPort, hostname: '127.0.0.1' });
const ladder = (extra: LadderDeps = {}): LadderDeps => ({ cache: new LadderCache(), tuneOptions: tune, handshakeTimeoutMs: 1500, ...extra });

describe('security switches in the TLS ladder', () => {
  it('with both switches on, the TLS 1.0 router with an expired certificate connects', async () => {
    const r = await connectWithLadder(target(), ladder());
    r.socket.destroy();
    expect(r.info.protocol).toBe('TLSv1');
    expect(r.info.certSha256).toMatch(/^[0-9a-f]{64}$/);
  });

  it('allowLegacyTls off: only TLS 1.2 or newer is offered, so it fails (and TLS 1.0 rungs are skipped)', async () => {
    const cache = new LadderCache();
    cache.set('127.0.0.1', mock.httpsPort, 2); // a cached TLS 1.0 rung must not be reused
    const e = await connectWithLadder(target(), ladder({ cache, minVersion: 'TLSv1.2' })).then(
      () => undefined,
      (err: LadderError) => err,
    );
    expect(e).toBeInstanceOf(LadderError);
    expect(e!.attempts.map((a) => a.rung).every((id) => id === 1 || id === 4)).toBe(true);
  }, 15_000);

  it('acceptOldCerts off: the expired self-signed certificate fails the connection, once', async () => {
    const e = await connectWithLadder(target(), ladder({ requireValidCert: true })).then(
      () => undefined,
      (err: OldCertificateError) => err,
    );
    expect(e).toBeInstanceOf(OldCertificateError);
    expect(e!.message).toContain('Old and self-signed certificates are turned off in Settings');
    expect(e!.problems).toEqual(expect.arrayContaining(['expired', 'self-signed']));
    expect(e!.attempts).toHaveLength(1);
  });

  it('the proxy reads the switches per connection, and a certificate pin refuses another certificate', async () => {
    const policy = { allowLegacyTls: true, acceptOldCerts: false };
    const diagnostics = new DiagnosticsStore();
    const state = createProxyState(await CertAuthority.create(), true);
    const proxy = await startProxy(state, { diagnostics, ladder: ladder(), tlsPolicy: () => policy });
    /** one browser-like TLS connection through the proxy; resolves with what it recorded upstream */
    const tunnel = async () => {
      const recorded = new Promise<{ error?: string }>((resolve) => diagnostics.once('update', resolve));
      const c = await proxyConnect(proxy.port, `127.0.0.1:${mock.httpsPort}`, basicAuth(state.secret));
      const client = tls.connect({ socket: c.socket, rejectUnauthorized: false });
      client.on('error', () => {});
      c.socket.resume();
      const d = await recorded;
      client.destroy();
      c.socket.destroy();
      return d;
    };
    try {
      expect((await tunnel()).error).toContain('Old and self-signed certificates are turned off');
      policy.acceptOldCerts = true;
      const ok = await tunnel();
      expect(ok.error).toBeUndefined();
      const unpin = proxy.pin('127.0.0.1', mock.httpsPort, 'f'.repeat(64));
      expect((await tunnel()).error).toBe('certificate changed while signing in');
      unpin();
      expect((await tunnel()).error).toBeUndefined();
    } finally {
      await proxy.close();
    }
  }, 20_000);
});

describe('reachability', () => {
  it('reports open ports, and refused / timeout / unreachable', async () => {
    const dead = await new Promise<number>((resolve) => {
      const s = net.createServer().listen(0, '127.0.0.1', () => {
        const { port } = s.address() as net.AddressInfo;
        s.close(() => resolve(port));
      });
    });
    const r = await reach('127.0.0.1', [dead, mock.httpPort], { timeoutMs: 3000 });
    expect(r.open).toEqual([mock.httpPort]);
    expect(r.ms).toBeGreaterThanOrEqual(0);
    const none = await reach('127.0.0.1', [dead], { timeoutMs: 3000 });
    expect(none.open).toEqual([]);
    expect(unreachableCode(none.results)).toBe('refused');
    expect(unreachableCode([{ port: 80, ok: false, code: 'ETIMEDOUT', ms: 1 }])).toBe('timeout');
    expect(unreachableCode([{ port: 80, ok: false, code: 'EHOSTUNREACH', ms: 1 }])).toBe('unreachable');
  });

  it('parses the test-only port map', () => {
    expect(parseTestPorts('127.0.0.1=https:5001,http:5002;127.0.0.2=http:9').get('127.0.0.2')).toEqual({ https: 443, http: 9 });
    expect(parseTestPorts(undefined).size).toBe(0);
  });
});

describe('network info (localized tool output)', () => {
  const route = [
    '===========================================================================',
    'المسارات النشطة:',
    '          0.0.0.0          0.0.0.0         10.8.0.1         10.8.0.2    5',
    '          0.0.0.0          0.0.0.0      192.168.1.1    192.168.1.50     35',
    '          0.0.0.0          0.0.0.0      192.168.1.1  Default',
    '        127.0.0.0        255.0.0.0         On-link         127.0.0.1    331',
  ].join('\r\n');
  const netsh = [
    'يوجد واجهة واحدة على النظام: ',
    '',
    '    الاسم                    : Wi-Fi',
    '    العنوان الفعلي           : aa:bb:cc:dd:ee:ff',
    '    SSID                   : Home-WiFi',
    '    BSSID                  : 11:22:33:44:55:66',
    '',
  ].join('\r\n');

  it('reads default routes and the Wi-Fi name without depending on the language', () => {
    expect(parseDefaultRoutes(route).map((r) => r.gateway)).toEqual(['10.8.0.1', '192.168.1.1']);
    expect(subnetOf('192.168.1.50', '255.255.255.0')).toBe('192.168.1.0/24');
    expect(subnetOf('10.1.2.3', '255.0.0.0')).toBe('10.0.0.0/8');
    expect(parseWifiName(netsh, 'AA-BB-CC-DD-EE-FF')).toBe('Home-WiFi');
    expect(parseWifiName(netsh, '00:00:00:00:00:01')).toBeNull(); // the default route is not that adapter
    expect(parseWifiName(netsh.replace('Home-WiFi', 'bad�name'), 'aa:bb:cc:dd:ee:ff')).toBeNull();
    expect(parseWifiName('', 'aa:bb:cc:dd:ee:ff')).toBeNull();
  });

  it('combines the interface and the route that belongs to a private adapter', async () => {
    const iface = (address: string, mac: string) => [{ address, netmask: '255.255.255.0', family: 'IPv4' as const, internal: false, mac, cidr: null }];
    const info = await readNetworkInfo({
      interfaces: () => ({ 'Wi-Fi': iface('192.168.1.50', 'aa:bb:cc:dd:ee:ff'), VPN: iface('203.0.113.9', '00:00:00:00:00:01') }),
      run: async (cmd) => (cmd === 'route' ? route : netsh),
    });
    expect(info).toEqual({ wifiName: 'Home-WiFi', pcIp: '192.168.1.50', subnet: '192.168.1.0/24', gateway: '192.168.1.1' });
    expect(await readNetworkInfo({ interfaces: () => ({}), run: async () => '' })).toEqual({ wifiName: null, pcIp: null, subnet: null, gateway: null });
  });
});

describe('scan', () => {
  it('candidates: gateway, .1/.254/.250 of the subnet, then common addresses, without this PC', () => {
    const c = scanCandidates({ gateway: '192.168.5.1', pcIp: '192.168.5.250', subnet: '192.168.5.0/24' });
    expect(c.slice(0, 2)).toEqual(['192.168.5.1', '192.168.5.254']);
    expect(c).not.toContain('192.168.5.250');
    expect(c).toEqual(expect.arrayContaining(['192.168.0.1', '192.168.1.1', '192.168.8.1', '192.168.100.1', '10.0.0.1']));
    expect(new Set(c).size).toBe(c.length);
    expect(scanCandidates({ gateway: '8.8.8.8', pcIp: null, subnet: null })).not.toContain('8.8.8.8');
  });

  it('labels from the title, the Server header and the certificate', () => {
    expect(labelFrom({ title: 'HG531' })).toBe('Huawei HG531');
    expect(labelFrom({ title: 'Welcome to hg532e' })).toBe('Huawei HG532e');
    expect(labelFrom({ title: 'Login', certSubject: 'CN=mediarouter.home' })).toBe('Huawei router');
    expect(labelFrom({ title: 'ZyXEL VMG3312' })).toBe('ZyXEL VMG3312');
    expect(labelFrom({ title: '401 Unauthorized', server: 'TP-LINK Router' })).toBe('TP-Link router');
    expect(labelFrom({ title: '', server: 'mini_httpd/1.19' })).toBe('mini_httpd/1.19');
    expect(labelFrom({ title: 'a\u0000b\n<script>'.repeat(20) })!.length).toBeLessThanOrEqual(60);
    expect(labelFrom({ title: 'Login' })).toBeNull();
    expect(labelFrom({ title: '.::Welcome to the Web-Based Configurator::.' })).toBe('Zyxel router');
    expect(labelFrom({ title: '*** My Router ***' })).toBe('My Router');
    expect(labelFrom({ title: '.::Welcome to the Web-Based Configurator::.' })).toBe('Zyxel router');
    expect(labelFrom({ title: '*** My Router ***' })).toBe('My Router');
    expect(parseHttpResponse('HTTP/1.1 200 OK\r\nServer: x\r\n\r\n<title>A &amp; B</title>')).toEqual({ title: 'A & B', server: 'x' });
  });

  it('identifies the mock router over the ladder (TLS version) and over plain HTTP', async () => {
    expect(await identify('127.0.0.1', { https: mock.httpsPort }, { ladder: ladder() })).toEqual({ label: 'Mock Router Login', tls: 'TLS 1.0' });
    expect((await identify('127.0.0.1', { http: mock.httpPort }, { ladder: ladder() })).tls).toBe('HTTP');
  });

  it('keeps candidate order, caps concurrency and fills savedId', async () => {
    let running = 0;
    let peak = 0;
    const found = await scanNetwork({
      candidates: Array.from({ length: 20 }, (_, i) => `10.0.0.${i + 1}`),
      concurrency: 4,
      portsFor: () => ({ https: 443, http: 80 }),
      savedIdFor: (ip) => (ip === '10.0.0.3' ? 'r1' : null),
      reach: async (ip) => {
        peak = Math.max(peak, ++running);
        await new Promise((r) => setTimeout(r, ip === '10.0.0.3' ? 40 : 5));
        running--;
        return { open: ip === '10.0.0.3' || ip === '10.0.0.7' ? [80] : [], results: [] };
      },
      identify: async () => ({ label: 'x', tls: 'HTTP' }),
    });
    expect(peak).toBe(4);
    expect(found).toEqual([
      { ip: '10.0.0.3', label: 'x', tls: 'HTTP', savedId: 'r1' },
      { ip: '10.0.0.7', label: 'x', tls: 'HTTP', savedId: null },
    ]);
  });
});
