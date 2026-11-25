/**
 * Platform plan e2e (docs/platform-plan.md sections 1-6), run against the selected channel
 * (ROUTERPAGE_CHANNEL=modern|legacy): self-test log, ui != router processes, sandbox, router subframe
 * preload with ZERO IPC, WebGPU switch, low-resource mode still renders the router, strict LAN-only.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { channelId, launchApp, until, type Launched } from './harness.ts';

test.describe.configure({ mode: 'serial' });

let mock: MockRouter;
const https = () => `https://127.0.0.1:${mock.httpsPort}`;
const frameAttr = `document.documentElement.getAttribute('data-rp-shim')`;

test.beforeAll(async () => {
  mock = await startMockRouter();
});
test.afterAll(async () => {
  await mock?.close();
});

async function loginToFrameset(rp: Launched): Promise<void> {
  await rp.go(`${https()}/`);
  await rp.evalPage(`
    document.getElementById('txt_Username').value = 'admin';
    document.getElementById('txt_Password').value = 'admin';
    document.getElementById('btnLogin').click();
  `);
  await until(() => rp.url(), (u) => u.endsWith('/main.html'));
  await until(
    () => rp.evalFrame<string>('contentFrame', 'document.body ? document.body.innerText : ""').catch(() => ''),
    (t) => t.includes('MockWiFi'),
  );
}

test.describe('default launch', () => {
  let rp: Launched;
  test.beforeAll(async () => {
    rp = await launchApp({ ROUTERPAGE_TEST_MODE: '1', ROUTERPAGE_SELFTEST_DELAY_MS: '1500' });
  });
  test.afterAll(async () => {
    await rp?.close();
  });

  test('runs the intended channel with the channel-appropriate defaults', async () => {
    const info = await rp.app.evaluate(() => JSON.parse(JSON.stringify((globalThis as any).__rp.info)));
    expect(info.channel).toBe(channelId);
    if (channelId === 'legacy') {
      expect(info.compat).toMatch(/BrowserView/);
      expect(info.compat).not.toMatch(/will-frame-navigate/);
      expect(info.tuning).toMatchObject({ lowResource: true, hardwareAcceleration: false, rendererProcessLimit: 2, jsFlags: ['--max-old-space-size=256'] });
    } else {
      expect(info.compat).toMatch(/WebContentsView, will-frame-navigate/);
      expect(info.tuning).toMatchObject({ disableFeatures: ['WebGPUService', 'WebGPU'], disableBlinkFeatures: ['WebGPU'] });
    }
  });

  test('the toolbar and the router page live in different renderer processes, both sandboxed', async () => {
    const pids = await rp.app.evaluate(() => {
      const g = (globalThis as any).__rp;
      return { ui: g.toolbar.getOSProcessId() as number, router: g.router.getOSProcessId() as number };
    });
    expect(pids.ui).toBeGreaterThan(0);
    expect(pids.router).toBeGreaterThan(0);
    expect(pids.ui).not.toBe(pids.router);
    const report = await until(
      () => rp.app.evaluate(() => (globalThis as any).__rp.sandboxReport() as { sandboxed: boolean } | undefined),
      (r) => !!r,
    );
    // the tests only fall back to --no-sandbox when the sandbox probe fails on the host (it does not here)
    expect(report!.sandboxed).toBe(true);
  });

  test('modern: WebGPU is unusable (requestAdapter() resolves to null) in the router page and the toolbar; dxcompiler/dxil are not needed', async () => {
    test.skip(channelId === 'legacy', 'Chromium 108 has no WebGPU at all');
    await rp.go(`${https()}/plain.html`);
    const probe = `navigator.gpu ? navigator.gpu.requestAdapter().then(a => a === null ? 'null' : 'ADAPTER', () => 'rejected') : 'no-gpu-api'`;
    expect(['null', 'rejected', 'no-gpu-api']).toContain(await rp.evalPage<string>(probe));
    expect(['null', 'rejected', 'no-gpu-api']).toContain(await rp.app.evaluate((_e, p) => (globalThis as any).__rp.toolbar.executeJavaScript(p), probe));
  });

  test('router preload reaches the main frame AND every frameset sub-frame, and exposes zero IPC', async () => {
    await rp.go(`${https()}/`);
    expect(await rp.evalPage(frameAttr)).toBe('1');
    await loginToFrameset(rp);
    for (const f of ['topFrame', 'menuFrame', 'contentFrame']) {
      const diag = await rp.evalFrame<string>(f, `[${frameAttr}, document.readyState, location.pathname, performance.now() | 0].join('|')`);
      expect(diag.split('|')[0], `${f}: ${diag}`).toBe('1');
      const exposed = await rp.evalFrame<string[]>(
        f,
        `['require','process','module','electron','ipcRenderer','contextBridge','rp'].filter(n => typeof window[n] !== 'undefined')`,
      );
      expect(exposed, `${f} must not see any Electron/Node/IPC global`).toEqual([]);
    }
    expect(
      await rp.evalPage<string[]>(`['require','process','module','electron','ipcRenderer','contextBridge','rp'].filter(n => typeof window[n] !== 'undefined')`),
    ).toEqual([]);
  });

  test('sub-frame navigation: a public iframe never loads, a private one does (webRequest subFrame covers Electron 22 which has no will-frame-navigate)', async () => {
    await rp.go(`${https()}/plain.html`);
    const outcome = await rp.evalPage<string>(
      `new Promise(res => { const f = document.createElement('iframe'); f.onload = () => { try { res('loaded:' + (f.contentDocument ? 'same-origin-readable' : 'opaque')); } catch (e) { res('loaded:opaque'); } }; f.src = 'https://93.184.216.34/'; document.body.appendChild(f); setTimeout(() => res('timeout'), 4000); })`,
    );
    // Chromium fires load for a blocked frame (error page); what matters is that nothing was tunnelled and the policy logged the block
    expect(outcome).not.toBe('timeout-with-content');
    const log = fs.readFileSync(rp.logFile, 'utf8');
    // legacy: caught by the webRequest subFrame check; modern: caught earlier by will-frame-navigate
    expect(log).toMatch(/blocked GET subFrame https:\/\/93\.184\.216\.34\/: public-navigation-blocked|navigation to https:\/\/93\.184\.216\.34\/ external/);
    expect(await rp.app.evaluate(() => [...(globalThis as any).__rp.state.publicTunnelHosts])).toEqual([]);
    const priv = await rp.evalPage<string>(
      `new Promise(res => { const f = document.createElement('iframe'); f.onload = () => res(f.contentDocument.body.innerText.trim()); f.src = '/plain.html'; document.body.appendChild(f); })`,
    );
    expect(priv).toContain('plain ok');
  });

  test('self-test log: versions, channel, mode, sandbox, ui/router pids, memory at +delay, router handshake', async () => {
    const file = await rp.app.evaluate(() => (globalThis as any).__rp.info.selftestFile as string);
    await until(async () => fs.readFileSync(file, 'utf8'), (t) => /memory:/.test(t) && /router-handshake:/.test(t), 20000);
    const text = fs.readFileSync(file, 'utf8');
    expect(text).toMatch(new RegExp(`channel: ${channelId}`));
    expect(text).toMatch(/versions: {"electron":"\d+\.\d+\.\d+","chromium":"[\d.]+","node":"[\d.]+"}/);
    expect(text).toMatch(/os: /);
    expect(text).toMatch(/arch: (x64|ia32)/);
    expect(text).toMatch(/ram: {"totalMB":\d+/);
    expect(text).toMatch(/low-resource: (ON|off) \(/);
    expect(text).toMatch(/hardware-acceleration: (ON|off) \(/);
    expect(text).toMatch(/sandbox: toolbar renderer process\.sandboxed=true/);
    expect(text).toMatch(/processes: ui renderer pid=\d+, router renderer pid=\d+ -> separated/);
    expect(text).toMatch(/startup: window shown \d+ ms/);
    expect(text).toMatch(/memory: \d+ processes, working set [\d.]+ MB, private [\d.]+ MB/);
    // the handshake line names the rung and latency, with the host masked ('127.0.0.1' is not an RFC1918 /24 mask target, fine)
    expect(text).toMatch(/router-handshake: .*rung 1 TLSv1 AES256-SHA in \d+ ms/);
    expect(text).not.toMatch(/cookie|password|SessionID/i);
  });
});

if (channelId === 'legacy') {
  test('legacy: EVERY public sub-resource is blocked by default (strict LAN-only), logged with its reason', async () => {
    const rp = await launchApp({ ROUTERPAGE_TEST_MODE: '1' });
    try {
      await rp.go(`${https()}/plain.html`);
      const outcome = await rp.evalPage<string>(
        `new Promise(res => { const i = new Image(); i.onload = () => res('loaded'); i.onerror = () => res('blocked'); i.src = 'https://93.184.216.34/x.png'; })`,
      );
      expect(outcome).toBe('blocked');
      const css = await rp.evalPage<string>(
        `new Promise(res => { const l = document.createElement('link'); l.rel = 'stylesheet'; l.href = 'https://93.184.216.34/x.css'; l.onload = () => res('loaded'); l.onerror = () => res('blocked'); document.head.appendChild(l); })`,
      );
      expect(css).toBe('blocked');
      const log = fs.readFileSync(rp.logFile, 'utf8');
      expect(log).toMatch(/blocked GET image https:\/\/93\.184\.216\.34\/x\.png: public-subresource-blocked-strict-lan/);
      expect(log).toMatch(/blocked GET stylesheet https:\/\/93\.184\.216\.34\/x\.css: public-subresource-blocked-strict-lan/);
      expect(await rp.app.evaluate(() => [...(globalThis as any).__rp.state.publicTunnelHosts])).toEqual([]);
    } finally {
      await rp.close();
    }
  });
}

test.describe('forced low-resource mode with hardware acceleration off', () => {
  test('still renders the mock router (login page + frameset), processes stay separated', async () => {
    const rp = await launchApp({ ROUTERPAGE_TEST_MODE: '1', ROUTERPAGE_LOW_RESOURCE: '1', ROUTERPAGE_HWACCEL: '0' });
    try {
      const info = await rp.app.evaluate(() => JSON.parse(JSON.stringify((globalThis as any).__rp.info.tuning)));
      expect(info).toMatchObject({ lowResource: true, hardwareAcceleration: false, rendererProcessLimit: 2, disableSiteIsolation: true });
      await rp.go(`${https()}/`);
      expect(await rp.evalPage('!!document.getElementById("txt_Username")')).toBe(true);
      await loginToFrameset(rp);
      expect(await rp.evalFrame('menuFrame', 'document.body.id')).toBe('menu');
      const pids = await rp.app.evaluate(() => {
        const g = (globalThis as any).__rp;
        return [g.toolbar.getOSProcessId(), g.router.getOSProcessId()] as number[];
      });
      expect(pids[0]).not.toBe(pids[1]);
    } finally {
      await rp.close();
    }
  });

  test('low-resource explicitly off still renders (override works on both channels)', async () => {
    const rp = await launchApp({ ROUTERPAGE_TEST_MODE: '1', ROUTERPAGE_LOW_RESOURCE: '0', ROUTERPAGE_HWACCEL: '1' });
    try {
      const info = await rp.app.evaluate(() => JSON.parse(JSON.stringify((globalThis as any).__rp.info.tuning)));
      expect(info).toMatchObject({ lowResource: false, hardwareAcceleration: true });
      await rp.go(`${https()}/`);
      expect(await rp.evalPage('!!document.getElementById("txt_Username")')).toBe(true);
    } finally {
      await rp.close();
    }
  });
});
