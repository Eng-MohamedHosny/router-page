/**
 * Low-resource decision, Chromium switches, process separation, IPC sender validation, self-test
 * log helpers and the legacy strict LAN-only policy (docs/platform-plan.md sections 1, 3, 4, 6).
 */
import { describe, it, expect, vi, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import net from 'node:net';
import {
  applyTuning,
  decideTuning,
  parseTri,
  readFlag,
  LOW_RAM_THRESHOLD_BYTES,
  LOW_RESOURCE_RENDERER_LIMIT,
  type TuningInput,
} from '../../src/main/tuning.ts';
import { checkProcessSeparation, enforceProcessSeparation } from '../../src/main/process-separation.ts';
import { isTrustedSender } from '../../src/main/ipc-guard.ts';
import { maskHost, resolveSelfTestLogPath, SELFTEST_FILE, SelfTestLog, summarizeMetrics } from '../../src/main/selftest.ts';
import { decideRequest } from '../../src/main/net-policy.ts';
import { CertAuthority } from '../../src/main/ca.ts';
import { createProxyState } from '../../src/main/proxy/state.ts';
import { startProxy } from '../../src/main/proxy/server.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { basicAuth, proxyConnect } from '../helpers/proxy-client.ts';

const GiB = 1024 ** 3;
const input = (o: Partial<TuningInput> = {}): TuningInput => ({ channel: 'modern', totalMemBytes: 16 * GiB, env: {}, argv: [], ...o });

describe('low-resource decision', () => {
  it('modern with plenty of RAM: off; hardware acceleration on', () => {
    const t = decideTuning(input());
    expect(t).toMatchObject({ lowResource: false, hardwareAcceleration: true, rendererProcessLimit: undefined, disableSiteIsolation: false });
    expect(t.jsFlags).toEqual([]);
  });
  it('auto-on for the legacy channel, whatever the RAM', () => {
    const t = decideTuning(input({ channel: 'legacy', totalMemBytes: 32 * GiB }));
    expect(t).toMatchObject({ lowResource: true, hardwareAcceleration: false, rendererProcessLimit: 2 });
    expect(t.lowResourceReason).toMatch(/legacy/);
    expect(t.jsFlags).toEqual(['--max-old-space-size=256']);
  });
  it('auto-on when total RAM <= 4 GiB (inclusive), off just above', () => {
    expect(decideTuning(input({ totalMemBytes: 4 * GiB })).lowResource).toBe(true);
    expect(decideTuning(input({ totalMemBytes: 2 * GiB })).lowResource).toBe(true);
    expect(decideTuning(input({ totalMemBytes: LOW_RAM_THRESHOLD_BYTES + 1 })).lowResource).toBe(false);
  });
  it('max-old-space-size=256 only on legacy (modern low-RAM machines keep V8 defaults)', () => {
    expect(decideTuning(input({ totalMemBytes: 2 * GiB })).jsFlags).toEqual([]);
    expect(decideTuning(input({ channel: 'legacy' })).jsFlags).toEqual(['--max-old-space-size=256']);
  });
  it('renderer-process-limit is at least 2, never 1', () => {
    expect(LOW_RESOURCE_RENDERER_LIMIT).toBeGreaterThanOrEqual(2);
    const sw = vi.fn();
    applyTuning({ commandLine: { appendSwitch: sw }, disableHardwareAcceleration() {} }, { ...decideTuning(input({ channel: 'legacy' })), rendererProcessLimit: 1 });
    expect(sw).toHaveBeenCalledWith('renderer-process-limit', '2');
  });
  it('site isolation trials and the spellchecker are only turned off in low-resource mode', () => {
    expect(decideTuning(input({ channel: 'legacy' }))).toMatchObject({ disableSiteIsolation: true, disableSpellcheck: true });
    expect(decideTuning(input())).toMatchObject({ disableSiteIsolation: false, disableSpellcheck: false });
  });

  it('can be forced either way by environment or command line (command line wins)', () => {
    expect(decideTuning(input({ env: { ROUTERPAGE_LOW_RESOURCE: '1' } })).lowResource).toBe(true);
    expect(decideTuning(input({ channel: 'legacy', env: { ROUTERPAGE_LOW_RESOURCE: '0' } })).lowResource).toBe(false);
    expect(decideTuning(input({ channel: 'legacy', argv: ['--no-low-resource'] })).lowResource).toBe(false);
    expect(decideTuning(input({ argv: ['--low-resource'] })).lowResource).toBe(true);
    expect(decideTuning(input({ argv: ['--low-resource=auto'], totalMemBytes: 2 * GiB })).lowResource).toBe(true);
    expect(decideTuning(input({ channel: 'legacy', env: { ROUTERPAGE_LOW_RESOURCE: '1' }, argv: ['--low-resource=off'] })).lowResource).toBe(false);
  });

  it('hardware acceleration is a SEPARATE switch (A/B on the Win7 box)', () => {
    // low-resource on, GPU forced on
    const a = decideTuning(input({ channel: 'legacy', argv: ['--hwaccel=on'] }));
    expect(a).toMatchObject({ lowResource: true, hardwareAcceleration: true });
    // low-resource off, GPU forced off
    const b = decideTuning(input({ env: { ROUTERPAGE_HWACCEL: '0' } }));
    expect(b).toMatchObject({ lowResource: false, hardwareAcceleration: false });
    expect(decideTuning(input({ channel: 'legacy', env: { ROUTERPAGE_HWACCEL: 'auto' } })).hardwareAcceleration).toBe(false);
    expect(decideTuning(input({ channel: 'legacy', argv: ['--no-hwaccel'] })).hardwareAcceleration).toBe(false);
  });

  it('parses flag spellings', () => {
    expect(parseTri('1')).toBe('on');
    expect(parseTri('OFF')).toBe('off');
    expect(parseTri('auto')).toBe('auto');
    expect(parseTri('banana')).toBeUndefined();
    expect(readFlag('hwaccel', ['x', '--hwaccel=off', '--hwaccel=on'])).toBe('on'); // last wins
    expect(readFlag('hwaccel', ['--hwaccelx'])).toBeUndefined();
  });
});

describe('applyTuning: Chromium switches', () => {
  const run = (i: TuningInput) => {
    const switches: Array<[string, string | undefined]> = [];
    const disableHardwareAcceleration = vi.fn();
    applyTuning({ commandLine: { appendSwitch: (n: string, v?: string) => switches.push([n, v]) }, disableHardwareAcceleration }, decideTuning(i));
    return { switches: Object.fromEntries(switches), names: switches.map((s) => s[0]), disableHardwareAcceleration };
  };
  it('legacy low-resource: limit, site isolation, js flags, GPU off; no WebGPU switches', () => {
    const r = run(input({ channel: 'legacy' }));
    expect(r.switches).toMatchObject({ 'renderer-process-limit': '2', 'js-flags': '--max-old-space-size=256' });
    expect('disable-site-isolation-trials' in r.switches).toBe(true);
    expect(r.disableHardwareAcceleration).toHaveBeenCalledOnce();
    expect(r.names).not.toContain('disable-features');
  });
  it('modern: WebGPU disabled through BOTH switches, each appended exactly once', () => {
    const r = run(input());
    expect(r.switches['disable-features']).toBe('WebGPUService,WebGPU');
    expect(r.switches['disable-blink-features']).toBe('WebGPU');
    expect(r.names.filter((n) => n === 'disable-features')).toHaveLength(1);
    expect(r.disableHardwareAcceleration).not.toHaveBeenCalled();
    expect(r.names).not.toContain('renderer-process-limit');
  });
});

describe('ui != router process assertion', () => {
  it('passes for two distinct positive pids', () => {
    expect(checkProcessSeparation(100, 200)).toEqual({ ok: true });
  });
  it('fails when both views share a process', () => {
    expect(checkProcessSeparation(4242, 4242)).toMatchObject({ ok: false, reason: expect.stringMatching(/share renderer process 4242/) });
  });
  it.each([0, undefined, NaN, -1, '12', 1.5])('fails when a pid is not available yet (%s)', (bad) => {
    expect(checkProcessSeparation(bad, 7).ok).toBe(false);
    expect(checkProcessSeparation(7, bad).ok).toBe(false);
  });
  it('enforce calls fatal exactly when separation fails', () => {
    const fatal = vi.fn();
    expect(enforceProcessSeparation({ ui: 1, router: 2 }, fatal)).toBe(true);
    expect(fatal).not.toHaveBeenCalled();
    expect(enforceProcessSeparation({ ui: 5, router: 5 }, fatal)).toBe(false);
    expect(fatal).toHaveBeenCalledWith(expect.stringMatching(/share renderer process 5/));
  });
});

describe('IPC sender validation', () => {
  const contents = { id: 1 };
  const mainFrame = { processId: 10, routingId: 3, url: 'file:///app/renderer/toolbar.html' };
  const target = { contents, mainFrame, url: 'file:///app/renderer/toolbar.html' };
  it('accepts the toolbar main frame showing our file', () => {
    expect(isTrustedSender({ sender: contents, senderFrame: { ...mainFrame } }, target)).toBe(true);
    expect(isTrustedSender({ sender: contents, senderFrame: { ...mainFrame, url: mainFrame.url + '#x' } }, target)).toBe(true);
  });
  it('rejects another webContents (e.g. the router view)', () => {
    expect(isTrustedSender({ sender: { id: 2 }, senderFrame: { ...mainFrame } }, target)).toBe(false);
  });
  it('rejects a sub-frame of the right webContents, a missing frame, and a navigated-away toolbar', () => {
    expect(isTrustedSender({ sender: contents, senderFrame: { processId: 10, routingId: 9, url: mainFrame.url } }, target)).toBe(false);
    expect(isTrustedSender({ sender: contents, senderFrame: { processId: 11, routingId: 3, url: mainFrame.url } }, target)).toBe(false);
    expect(isTrustedSender({ sender: contents, senderFrame: null }, target)).toBe(false);
    expect(isTrustedSender({ sender: contents }, target)).toBe(false);
    expect(isTrustedSender({ sender: contents, senderFrame: { ...mainFrame, url: 'http://192.168.1.1/' } }, target)).toBe(false);
  });
});

describe('self-test log helpers', () => {
  it('log path: next to the exe when packaged and writable, else userData; unpackaged uses userData; override wins', () => {
    const base = { exeDir: 'C:/RouterPage', userDataDir: 'C:/Users/x/AppData/RouterPage' };
    expect(resolveSelfTestLogPath({ ...base, isPackaged: true, isWritable: () => true })).toBe(path.join('C:/RouterPage', SELFTEST_FILE));
    expect(resolveSelfTestLogPath({ ...base, isPackaged: true, isWritable: () => false })).toBe(path.join(base.userDataDir, 'selftest.log'));
    expect(resolveSelfTestLogPath({ ...base, isPackaged: false, isWritable: () => true })).toBe(path.join(base.userDataDir, 'selftest.log'));
    expect(resolveSelfTestLogPath({ ...base, isPackaged: true, override: 'D:/x.log' })).toBe('D:/x.log');
  });
  it('sums working set and private bytes (KB -> MB) across all processes', () => {
    const s = summarizeMetrics([
      { pid: 1, type: 'Browser', memory: { workingSetSize: 81920, privateBytes: 40960 }, sandboxed: false },
      { pid: 2, type: 'Tab', memory: { workingSetSize: 20480, privateBytes: 10240 }, sandboxed: true },
      { pid: 3, type: 'Utility', name: 'Network Service', memory: { workingSetSize: 1024 } },
    ]);
    expect(s).toMatchObject({ processes: 3, workingSetMB: 101, privateMB: 50 });
    expect(s.rows[1]).toContain('sandboxed=true');
    expect(s.rows[2]).toContain('Utility:Network Service');
  });
  it('masks private IPv4 hosts to their /24', () => {
    expect(maskHost('192.168.1.250')).toBe('192.168.1.x');
    expect(maskHost('router.home')).toBe('router.home');
  });
  it('writes lines and keeps the previous log as .prev', () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-selftest-'));
    try {
      const file = path.join(dir, 'log.txt');
      const a = new SelfTestLog(file);
      a.add('channel', 'legacy');
      a.add('ram', { totalMB: 2048 });
      expect(fs.readFileSync(file, 'utf8')).toMatch(/channel: legacy\n.*ram: {"totalMB":2048}/);
      new SelfTestLog(file).add('second', 'run');
      expect(fs.readFileSync(`${file}.prev`, 'utf8')).toContain('channel: legacy');
      expect(fs.readFileSync(file, 'utf8')).not.toContain('channel: legacy');
    } finally {
      fs.rmSync(dir, { recursive: true, force: true });
    }
  });
});

describe('legacy strict LAN-only: public sub-resources blocked by default', () => {
  const pub = (o: Partial<Parameters<typeof decideRequest>[0]> = {}) =>
    decideRequest({ url: 'https://cdn.example.com/a.css', method: 'GET', resourceType: 'stylesheet', scope: 'public', strictLanOnly: true, ...o });

  it.each(['stylesheet', 'font', 'image', 'script', 'xhr', 'media', 'other'])('blocks public %s', (resourceType) => {
    expect(pub({ resourceType })).toEqual({ allow: false, reason: 'public-subresource-blocked-strict-lan' });
  });
  it('still allows private targets and local schemes', () => {
    expect(pub({ url: 'https://192.168.1.250/a.css', scope: 'private' })).toEqual({ allow: true, publicRequest: false });
    expect(pub({ url: 'data:text/css,a{}', scope: 'private' }).allow).toBe(true);
  });
  it('subframes and main frames to public hosts stay blocked (navigation reason)', () => {
    expect(pub({ resourceType: 'subFrame' })).toMatchObject({ allow: false, reason: 'public-navigation-blocked' });
  });
  it('the per-host opt-in allows css/font/image for that host only, scripts still need their own opt-in', () => {
    const allowPublicHosts = new Set(['cdn.example.com']);
    expect(pub({ allowPublicHosts })).toEqual({ allow: true, publicRequest: true });
    expect(pub({ allowPublicHosts, url: 'https://other.example.com/a.css' }).allow).toBe(false);
    expect(pub({ allowPublicHosts, resourceType: 'script' })).toMatchObject({ allow: false, reason: 'public-script-blocked' });
    expect(pub({ allowPublicHosts, resourceType: 'script', allowPublicScriptHosts: new Set(['cdn.example.com']) }).allow).toBe(true);
    expect(pub({ allowPublicHosts, resourceType: 'xhr' }).allow).toBe(false);
  });
  it('modern (not strict) keeps the section-11 behaviour', () => {
    expect(pub({ strictLanOnly: false })).toEqual({ allow: true, publicRequest: true });
    expect(pub({ strictLanOnly: undefined, resourceType: 'font' }).allow).toBe(true);
  });

  describe('proxy backstop (allowPublicTunnel)', () => {
    let ca: CertAuthority;
    const open: Array<{ close(): Promise<void> }> = [];
    afterEach(async () => {
      await Promise.all(open.splice(0).map((p) => p.close()));
    });
    async function start(allow: ((h: string) => boolean) | undefined, dialed: string[]) {
      ca ??= await CertAuthority.create();
      const state = createProxyState(ca, false);
      const echo = net.createServer((s) => s.pipe(s));
      await new Promise<void>((r) => echo.listen(0, '127.0.0.1', () => r()));
      const echoPort = (echo.address() as net.AddressInfo).port;
      const proxy = await startProxy(state, {
        diagnostics: new DiagnosticsStore(),
        resolver: async (h) => [{ address: h === 'cdn.example.com' ? '93.184.216.34' : '93.184.216.35', family: 4 }],
        netConnect: (o) => {
          dialed.push(String((o as net.TcpNetConnectOpts).host));
          return net.connect(echoPort, '127.0.0.1');
        },
        publicDialTimeoutMs: 500,
        allowPublicTunnel: allow,
      });
      open.push({ close: async () => { await proxy.close(); echo.close(); } });
      return { proxy, state };
    }

    it('refuses a public CONNECT with 403 and never dials when the host is not opted in', async () => {
      const dialed: string[] = [];
      const { proxy, state } = await start((h) => new Set(['cdn.example.com']).has(h), dialed);
      const denied = await proxyConnect(proxy.port, 'other.example.com:443', basicAuth(state.secret));
      expect(denied.status).toBe(403);
      expect(dialed).toEqual([]);
      denied.socket.destroy();
    });
    it('opens the tunnel for an opted-in host', async () => {
      const dialed: string[] = [];
      const { proxy, state } = await start((h) => h === 'cdn.example.com', dialed);
      const ok = await proxyConnect(proxy.port, 'cdn.example.com:443', basicAuth(state.secret));
      expect(ok.status).toBe(200);
      expect(dialed).toEqual(['93.184.216.34']);
      ok.socket.destroy();
    });
    it('without the hook (modern) public tunnels follow the webRequest policy only', async () => {
      const dialed: string[] = [];
      const { proxy, state } = await start(undefined, dialed);
      const ok = await proxyConnect(proxy.port, 'other.example.com:443', basicAuth(state.secret));
      expect(ok.status).toBe(200);
      ok.socket.destroy();
    });
  });
});
