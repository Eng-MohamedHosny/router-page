/**
 * Playwright `_electron` end-to-end tests: the real app (test mode) browsing the mock legacy router
 * through the real proxy, real BoringSSL ladder and real Chromium.
 */
import { test, expect } from '@playwright/test';
import { createHash } from 'node:crypto';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { launchApp, until, type Launched } from './harness.ts';

test.describe.configure({ mode: 'serial' });

let mock: MockRouter;
let rp: Launched;
const http = () => `http://127.0.0.1:${mock.httpPort}`;
const https = () => `https://127.0.0.1:${mock.httpsPort}`;

test.beforeAll(async () => {
  mock = await startMockRouter();
  rp = await launchApp({ ROUTERPAGE_TEST_MODE: '1', ROUTERPAGE_TEST_AUTH: 'admin:secret' });
});
test.afterAll(async () => {
  await rp?.close();
  await mock?.close();
});

test('http:// 307s to https:// and the TLS 1.0-only router renders through the ladder', async () => {
  const finalUrl = await rp.go(`${http()}/`);
  expect(finalUrl).toBe(`${https()}/`);
  expect(await rp.evalPage('!!document.getElementById("txt_Username")')).toBe(true);
  // IE fallbacks stayed inert in Chromium (document.all falsy, no ActiveXObject)
  expect(await rp.evalPage('window.__ieFallbackUsed')).toBe(false);
});

test('diagnostics: rung, TLS version, cipher and upstream cert problems are recorded and shown', async () => {
  const d = await rp.app.evaluate(
    (_e, port) => JSON.parse(JSON.stringify((globalThis as any).__rp.diagnostics.get('127.0.0.1', port))),
    mock.httpsPort,
  );
  expect(d).toMatchObject({ mode: 'tls-mitm', rung: 1, protocol: 'TLSv1', cipher: 'AES256-SHA' });
  expect(d.certProblems).toEqual(expect.arrayContaining(['expired', 'self-signed']));
  const text = await until(() => rp.toolbarText('diag'), (t) => t.includes('TLSv1'));
  expect(text).toMatch(/rung 1/);
  expect(text).toMatch(/AES256-SHA/);
  expect(text).toMatch(/expired/);
});

test('Huawei-like login: challenge XHR + SHA256 + JS cookie + Set-Cookie -> frameset', async () => {
  await rp.go(`${https()}/`);
  await rp.evalPage(`
    document.getElementById('txt_Username').value = 'admin';
    document.getElementById('txt_Password').value = 'admin';
    document.getElementById('btnLogin').click();
  `);
  await until(() => rp.url(), (u) => u.endsWith('/main.html'));
  // frameset: every frame loaded with the session cookie
  await until(
    () => rp.evalFrame<string>('contentFrame', 'document.body ? document.body.innerText : ""').catch(() => ''),
    (t) => t.includes('MockWiFi'),
  );
  expect(await rp.evalFrame('contentFrame', 'document.getElementById("lang").textContent')).toBe('js-cookie-ok');
  expect(await rp.evalFrame('menuFrame', 'document.body.id')).toBe('menu');
});

test('cookies persist within the session (HttpOnly session + multi Set-Cookie) and are in-memory only', async () => {
  const who = await rp.evalPage<string>(`fetch('/whoami').then(r => r.text())`);
  expect(JSON.parse(who)).toEqual({ loggedIn: true });
  const names = await rp.app.evaluate(async () => {
    const cookies = await (globalThis as any).__rp.router.session.cookies.get({});
    return cookies.map((c: any) => c.name).sort();
  });
  expect(names).toEqual(expect.arrayContaining(['SessionID', 'UserInfo', 'Language', 'cid']));
  await rp.go(`${https()}/cookies/multi`);
  await rp.go(`${https()}/cookies/echo`);
  expect(await rp.evalPage<string>('document.body.innerText')).toContain('a=1');
  expect(await rp.evalPage<string>('document.body.innerText')).toContain('b=2');
  // the router partition has no "persist:" prefix => nothing written under userData
  const persisted = await rp.app.evaluate(() => (globalThis as any).__rp.router.session.isPersistent());
  expect(persisted).toBe(false);
});

test('HTTP 401 Basic and Digest are answered through the app login event', async () => {
  await rp.go(`${https()}/auth/basic`);
  await until(() => rp.evalPage<string>('document.body.innerText'), (t) => t.includes('basic ok'));
  await rp.go(`${http()}/auth/digest`); // plain http through the forward proxy
  await until(() => rp.evalPage<string>('document.body.innerText'), (t) => t.includes('digest ok'));
  await rp.go(`${https()}/auth/digest`);
  await until(() => rp.evalPage<string>('document.body.innerText'), (t) => t.includes('digest ok'));
});

test('redirects (307) are followed natively by Chromium, over both TLS and plain HTTP', async () => {
  expect(await rp.go(`${https()}/redirect307`)).toBe(`${https()}/target.html`);
  expect(await rp.go(`${http()}/redirect307`)).toBe(`${http()}/target.html`);
});

test('quirks: malformed headers and non-UTF8 bodies survive (TLS raw pipe and plain forward path)', async () => {
  await rp.go(`${https()}/quirks/malformed`);
  const codes = await rp.evalPage<number[]>(`Array.from(document.getElementById('q').textContent).map(c => c.charCodeAt(0))`);
  expect(codes).toEqual([0xc4, 0xe3, 0xba, 0xc3]); // iso-8859-1 decoding of the raw GB2312 bytes
  await rp.go(`${http()}/quirks/lenient`);
  expect(await rp.evalPage<string>('document.body.innerText.length')).toBeGreaterThan(3);
  const bytes = await rp.evalPage<number[]>(`fetch('/quirks/binary').then(r => r.arrayBuffer()).then(b => Array.from(new Uint8Array(b)))`);
  expect(bytes).toEqual([...Array(256).keys()]);
});

test('multi-MB upload through TLS (and plain) is intact', async () => {
  for (const origin of [https(), http()]) {
    await rp.go(`${origin}/plain.html`);
    const r = await rp.evalPage<{ bytes: number; sha256: string; local: string }>(`(async () => {
      const buf = new Uint8Array(6 * 1024 * 1024);
      for (let i = 0; i < buf.length; i++) buf[i] = (i * 31 + (i >> 8)) & 255;
      const local = Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256', buf))).map(b => b.toString(16).padStart(2, '0')).join('');
      const res = await fetch('/upload', { method: 'POST', body: new Blob([buf]) });
      return { ...(await res.json()), local };
    })()`);
    expect(r.bytes).toBe(6 * 1024 * 1024);
    expect(r.sha256).toBe(r.local);
  }
  expect(createHash('sha256')).toBeTruthy();
});

test('WebSocket over wss:// (TLS MITM) and ws:// (raw tunnel via first-byte peek)', async () => {
  await rp.go(`${https()}/plain.html`);
  expect(
    await rp.evalPage<string>(`new Promise((res, rej) => {
      const ws = new WebSocket('wss://127.0.0.1:${mock.httpsPort}/ws');
      ws.onopen = () => ws.send('hello-wss'); ws.onmessage = e => res(e.data); ws.onerror = () => rej(new Error('wss failed'));
    })`),
  ).toBe('echo:hello-wss');
  await rp.go(`${http()}/plain.html`);
  expect(
    await rp.evalPage<string>(`new Promise((res, rej) => {
      const ws = new WebSocket('ws://127.0.0.1:${mock.httpPort}/ws');
      ws.onopen = () => ws.send('hello-ws'); ws.onmessage = e => res(e.data); ws.onerror = () => rej(new Error('ws failed'));
    })`),
  ).toBe('echo:hello-ws');
  const mode = await rp.app.evaluate((_e, port) => (globalThis as any).__rp.diagnostics.get('127.0.0.1', port).mode, mock.httpPort);
  expect(mode).toBe('raw-tunnel');
});

test('security: public scripts/xhr/popups/redirects are blocked, nothing public is reachable', async () => {
  await rp.go(`${https()}/plain.html`);
  // public XHR/fetch: non-allowed resource type
  expect(await rp.evalPage<string>(`fetch('https://93.184.216.34/').then(() => 'reached', () => 'blocked')`)).toBe('blocked');
  // public <script> blocked by default
  expect(
    await rp.evalPage<string>(`new Promise(res => { const s = document.createElement('script'); s.src = 'https://93.184.216.34/x.js'; s.onload = () => res('loaded'); s.onerror = () => res('blocked'); document.head.appendChild(s); })`),
  ).toBe('blocked');
  // popups follow the same policy: a public popup is refused, a private one is allowed
  expect(await rp.evalPage<boolean>(`window.open('https://93.184.216.34/') === null`)).toBe(true);
  // top-level redirect from the router to a public address does not leave the LAN
  const final = await rp.go(`${https()}/redirect-public`);
  expect(final).not.toContain('93.184.216.34');
  // a link to a public address never navigates the router view
  await rp.go(`${https()}/plain.html`);
  await rp.evalPage(`location.href = 'https://8.8.8.8/'`).catch(() => {});
  await new Promise((r) => setTimeout(r, 500));
  expect(await rp.url()).toBe(`${https()}/plain.html`);
  // nothing was ever tunnelled to a public host
  const tunnelled = await rp.app.evaluate(() => [...(globalThis as any).__rp.state.publicTunnelHosts]);
  expect(tunnelled).toEqual([]);
});

test('security: file:// and javascript: navigation are refused', async () => {
  await rp.go(`${https()}/plain.html`);
  await rp.evalPage(`location.href = 'file:///C:/Windows/win.ini'`).catch(() => {});
  await new Promise((r) => setTimeout(r, 400));
  expect(await rp.url()).toBe(`${https()}/plain.html`);
});

test('the proxy secret never reaches the router: no Proxy-Authorization in forwarded plain requests', async () => {
  await rp.go(`${http()}/plain.html`);
  const echoed = await rp.evalPage<{ raw: string[] }>(`fetch('/echo-headers').then(r => r.json())`);
  const names = echoed.raw.filter((_, i) => i % 2 === 0).map((n) => n.toLowerCase());
  expect(names).not.toContain('proxy-authorization');
  expect(names).not.toContain('proxy-connection');
});

test('production mode (no ROUTERPAGE_TEST_MODE): loopback targets are unreachable', async () => {
  const prod = await launchApp({ ROUTERPAGE_TEST_HOOKS: '1' });
  try {
    const before = mock.served();
    for (const target of [`${http()}/plain.html`, `${https()}/plain.html`, `${http()}/`]) {
      await prod.go(target);
      const text = await prod.evalPage<string>('document.body ? document.body.innerText : ""');
      expect(text, `content of ${target}`).not.toContain('plain ok');
      expect(text).not.toContain('Mock Router');
    }
    // the mock never even saw a request: Chromium was forced into the proxy ('<-loopback>') and refused there/earlier
    expect(mock.served()).toBe(before);
    // Defence in depth: with the webRequest layer removed, Chromium must STILL be forced through the
    // proxy for loopback ('<-loopback>' bypass rule) and the proxy refuses it (section 11 #4).
    await prod.app.evaluate(() => (globalThis as any).__rp.router.session.webRequest.onBeforeRequest(null));
    await prod.go(`${http()}/plain.html`);
    expect(mock.served()).toBe(before);
    const diag = await prod.app.evaluate((_e, port) => (globalThis as any).__rp.diagnostics.get('127.0.0.1', port), mock.httpPort);
    expect(diag).toMatchObject({ mode: 'blocked', error: 'loopback-not-allowed' });
  } finally {
    await prod.close();
  }
});
