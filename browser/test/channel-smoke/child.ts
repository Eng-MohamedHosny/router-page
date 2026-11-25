/**
 * Runs INSIDE the channel's Electron runtime (ELECTRON_RUN_AS_NODE=1; Node 24 for Modern, Node 16.17 for Legacy)
 * and exercises the Node-side core of the app against the mock router started by run.ts:
 *   - the ephemeral CA (@peculiar/x509 on WebCrypto): create, mint leaves, verify, real TLS handshake
 *   - the TLS ladder (BoringSSL) against the TLS 1.0-only router and the TLS 1.3 blackhole front
 *   - the proxy end to end: CONNECT -> MITM -> router, plus the strict LAN-only public tunnel backstop
 * Prints one JSON line per check and a final {"summary": ...} line. Usage: child.cjs <tlsPort> <httpsPort>
 */
import tls from 'node:tls';
import net from 'node:net';
import { CertAuthority } from '../../src/main/ca.ts';
import { createProxyState } from '../../src/main/proxy/state.ts';
import { startProxy } from '../../src/main/proxy/server.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { connectWithLadder, LadderCache } from '../../src/main/tls-ladder.ts';
import { basicAuth, proxyConnect } from '../helpers/proxy-client.ts';

const [tlsPort, httpsPort] = process.argv.slice(2, 4).map(Number) as [number, number];
const results: Array<{ name: string; ok: boolean; detail?: string }> = [];

async function check(name: string, fn: () => Promise<string | void>): Promise<void> {
  try {
    const detail = await fn();
    results.push({ name, ok: true, detail: detail || undefined });
  } catch (e) {
    results.push({ name, ok: false, detail: (e as Error).stack ?? String(e) });
  }
  console.log(JSON.stringify(results[results.length - 1]));
}
const assert = (cond: unknown, msg: string) => {
  if (!cond) throw new Error(msg);
};

function secureHandshake(opts: tls.ConnectionOptions): Promise<tls.TLSSocket> {
  return new Promise((resolve, reject) => {
    const s = tls.connect(opts);
    s.once('secureConnect', () => resolve(s));
    s.once('error', reject);
  });
}

async function main(): Promise<void> {
  await check('runtime', async () => {
    const v = process.versions;
    assert(v.electron, 'not running inside Electron');
    return `electron ${v.electron} / node ${v.node} / chrome ${v.chrome} / ${process.arch}`;
  });

  let ca!: CertAuthority;
  await check('CA: create()', async () => {
    ca = await CertAuthority.create();
    assert(ca.caCertPem.startsWith('-----BEGIN CERTIFICATE-----'), 'no PEM');
  });
  await check('CA: leafFor(IP) + leafFor(DNS), cached, SAN set', async () => {
    const a = await ca.leafFor('127.0.0.1');
    const b = await ca.leafFor('router.home');
    assert(a.fingerprint.length === 64 && b.fingerprint.length === 64 && a.fingerprint !== b.fingerprint, 'bad fingerprints');
    assert((await ca.leafFor('127.0.0.1')) === a, 'leaf not cached');
    assert(ca.isMintedLeaf('127.0.0.1', a.fingerprint) && !ca.isMintedLeaf('router.home', a.fingerprint), 'isMintedLeaf wrong');
  });
  await check('CA: signedByThisCa() true for own leaf, false for another CA and for garbage', async () => {
    const other = await CertAuthority.create();
    const mine = await ca.leafFor('127.0.0.1');
    const theirs = await other.leafFor('127.0.0.1');
    assert(ca.signedByThisCa(mine.certPem), 'own leaf rejected');
    assert(!ca.signedByThisCa(theirs.certPem), 'foreign leaf accepted');
    assert(!ca.signedByThisCa('garbage'), 'garbage accepted');
  });
  await check('CA: a real TLS handshake verifies the leaf against the CA (IP SAN)', async () => {
    const leaf = await ca.leafFor('127.0.0.1');
    // same construction as the proxy's MITM: a raw TCP socket wrapped in a server-side TLSSocket
    const server = net.createServer((sock) => {
      const t = new tls.TLSSocket(sock, { isServer: true, secureContext: leaf.secureContext });
      t.on('error', () => {});
      t.end('hi');
    });
    await new Promise<void>((r) => server.listen(0, '127.0.0.1', r));
    const port = (server.address() as net.AddressInfo).port;
    try {
      const c = await secureHandshake({ host: '127.0.0.1', port, ca: [ca.caCertPem] });
      assert(c.authorized, `not authorized: ${c.authorizationError}`);
      c.destroy();
    } finally {
      server.close();
    }
  });

  await check('ladder: TLS 1.0-only router (AES256-SHA, expired cert) on rung 1', async () => {
    const r = await connectWithLadder({ ip: '127.0.0.1', port: tlsPort, hostname: '127.0.0.1' }, { cache: new LadderCache() });
    assert(r.info.protocol === 'TLSv1' && r.info.cipher === 'AES256-SHA', `${r.info.protocol}/${r.info.cipher}`);
    assert(r.info.peer?.problems.includes('expired'), 'expired not detected');
    r.socket.destroy();
    return `rung ${r.info.rung} ${r.info.protocol} ${r.info.cipher}`;
  });
  await check('ladder: through the TLS 1.3 blackhole front (must not offer TLS 1.3)', async () => {
    const r = await connectWithLadder({ ip: '127.0.0.1', port: httpsPort, hostname: '127.0.0.1' }, { cache: new LadderCache() });
    assert(r.info.protocol === 'TLSv1', r.info.protocol);
    r.socket.destroy();
  });

  const state = createProxyState(ca, true);
  const diagnostics = new DiagnosticsStore();
  const proxy = await startProxy(state, { diagnostics, ladder: { cache: new LadderCache() } });
  try {
    await check('proxy: CONNECT -> TLS MITM -> legacy router answers 200 pong', async () => {
      const r = await proxyConnect(proxy.port, `127.0.0.1:${httpsPort}`, basicAuth(state.secret));
      assert(r.status === 200, `CONNECT ${r.status}`);
      const secure = tls.connect({ socket: r.socket, host: '127.0.0.1', ca: [ca.caCertPem] });
      r.socket.resume();
      await new Promise<void>((res, rej) => {
        secure.once('secureConnect', () => res());
        secure.once('error', rej);
      });
      assert(secure.authorized, 'client did not verify the minted leaf');
      const chunks: Buffer[] = [];
      secure.on('data', (c: Buffer) => chunks.push(c));
      secure.write(`GET /ping HTTP/1.1\r\nHost: 127.0.0.1:${httpsPort}\r\nConnection: close\r\n\r\n`);
      await new Promise((res) => secure.once('close', res));
      const text = Buffer.concat(chunks).toString('latin1');
      assert(/^HTTP\/1\.1 200/.test(text) && text.includes('pong'), text.slice(0, 120));
      const d = diagnostics.get('127.0.0.1', httpsPort)!;
      assert(d.rung === 1 && d.protocol === 'TLSv1', JSON.stringify(d));
      return `via ladder rung ${d.rung}, ${d.protocol}, ${d.cipher}`;
    });
    await check('proxy: unauthenticated client is refused (407)', async () => {
      const r = await proxyConnect(proxy.port, `127.0.0.1:${httpsPort}`);
      assert(r.status === 407, `status ${r.status}`);
      r.socket.destroy();
    });
  } finally {
    await proxy.close();
  }

  // Strict LAN-only backstop (legacy): a public CONNECT is refused before any dial (8.8.8.8 is never contacted).
  const strictState = createProxyState(ca, false);
  const strict = await startProxy(strictState, { diagnostics: new DiagnosticsStore(), allowPublicTunnel: () => false });
  try {
    await check('proxy: strict LAN-only refuses a public CONNECT with 403 (no dial)', async () => {
      const r = await proxyConnect(strict.port, '8.8.8.8:443', basicAuth(strictState.secret));
      assert(r.status === 403, `status ${r.status}`);
      r.socket.destroy();
    });
  } finally {
    await strict.close();
  }

  const failed = results.filter((r) => !r.ok).length;
  console.log(JSON.stringify({ summary: { total: results.length, failed } }));
  process.exit(failed ? 1 : 0);
}

main().catch((e) => {
  console.log(JSON.stringify({ name: 'fatal', ok: false, detail: String((e && e.stack) || e) }));
  console.log(JSON.stringify({ summary: { total: results.length, failed: results.length + 1 } }));
  process.exit(1);
});
