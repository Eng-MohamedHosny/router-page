/** Overlay precedence, window geometry, shortcuts, the UI switch, the open pipeline and the report. */
import { credits } from '../../src/main/ui/credits.ts';
import { describe, it, expect, vi, afterEach } from 'vitest';
import type { DiagnosticsInfo, OpenProgress } from '../../src/shared/contract.ts';
import { OverlayController, TOAST_MS, type OverlayHost } from '../../src/main/ui/overlay.ts';
import { chromeHeight, overlayBounds, viewBounds } from '../../src/main/ui/layout.ts';
import { matchShortcut } from '../../src/main/ui/shortcuts.ts';
import { decideUiMode, resolveUiDir } from '../../src/main/ui/mode.ts';
import { buildReport } from '../../src/main/ui/report.ts';
import { backgroundFor } from '../../src/main/ui/theme.ts';
import { candidatePorts, chooseUrl, parseTarget, recentAddress } from '../../src/main/open/target.ts';
import { codeForNetError, codeForProxyReason, runOpen, type PipelineDeps } from '../../src/main/open/pipeline.ts';
import { S } from '../../src/renderer/ui/lib/strings.ts';
import { netErrorText } from '../../src/main/net/net-errors.ts';
import { LadderError } from '../../src/main/tls-ladder.ts';

afterEach(() => vi.useRealTimers());

function overlay() {
  const log: string[] = [];
  const host: OverlayHost = {
    send: (r) => log.push(`send:${r?.kind ?? 'null'}`),
    show: (kind, focus) => log.push(`show:${kind}:${focus ? 'focus' : 'nofocus'}`),
    hide: () => log.push('hide'),
    rememberFocus: () => log.push('remember'),
    restoreFocus: () => log.push('restore'),
  };
  return { c: new OverlayController(host), log };
}
const anchor = { x: 0, y: 0, width: 1, height: 1 };

describe('overlay controller', () => {
  it('menus take the focus and give it back; toasts take none and leave after 2.6 s', () => {
    vi.useFakeTimers();
    const { c, log } = overlay();
    c.open({ kind: 'mainMenu', anchor });
    c.close();
    expect(log).toEqual(['remember', 'send:mainMenu', 'show:mainMenu:focus', 'send:null', 'hide', 'restore']);
    log.length = 0;
    c.toast({ tone: 'ok', text: 'a' });
    vi.advanceTimersByTime(TOAST_MS - 1);
    expect(c.kind).toBe('toast');
    vi.advanceTimersByTime(1);
    expect(c.kind).toBeNull();
    expect(log).toEqual(['send:toast', 'show:toast:nofocus', 'send:null', 'hide']);
  });

  it('a toast waits for an open menu or dialog to close', () => {
    vi.useFakeTimers();
    const { c } = overlay();
    c.open({ kind: 'routerDialog', routerId: null });
    c.toast({ tone: 'ok', text: 'saved' });
    expect(c.kind).toBe('routerDialog');
    c.close();
    expect(c.current).toEqual({ kind: 'toast', toast: { tone: 'ok', text: 'saved' } });
  });

  it('focus is remembered once across a chain of overlays (router menu -> Edit)', () => {
    const { c, log } = overlay();
    c.open({ kind: 'routerMenu', routerId: 'r1', anchor });
    c.open({ kind: 'routerDialog', routerId: 'r1' });
    expect(log.filter((l) => l === 'remember')).toHaveLength(1);
  });

  it('the sign-in question outranks everything; closing or dismissing it means deny', async () => {
    const { c } = overlay();
    const fields = { routerId: 'r1', name: 'n', ip: '192.168.1.1', user: 'u', reason: 'ask' as const };
    const first = c.confirm(fields);
    expect(c.open({ kind: 'mainMenu', anchor })).toBe(false);
    c.toast({ tone: 'ok', text: 'later' });
    expect(c.kind).toBe('confirmSignIn');
    const id = (c.current as { requestId: string }).requestId;
    expect(c.respond('c-other', 'allow')).toBe(false);
    expect(c.respond(id, 'allow-and-update')).toBe(true);
    expect(await first).toBe('allow-and-update');
    expect(c.respond(id, 'allow')).toBe(false);

    c.close(); // the queued toast
    const second = c.confirm(fields);
    c.dismiss();
    expect(await second).toBe('deny');
    const third = c.confirm(fields);
    c.dispose();
    expect(await third).toBe('deny');
  });

  it('dismiss keeps a toast', () => {
    const { c } = overlay();
    c.toast({ tone: 'ok', text: 'a' });
    c.dismiss();
    expect(c.kind).toBe('toast');
  });
});

describe('window geometry', () => {
  const size = { width: 1280, height: 800 };
  it('chrome is 94px, 130px on a router page', () => {
    expect(viewBounds(size, chromeHeight(false))).toEqual({
      chrome: { x: 0, y: 0, width: 1280, height: 94 },
      content: { x: 0, y: 94, width: 1280, height: 706 },
    });
    expect(chromeHeight(true)).toBe(130);
  });
  it('overlay bounds per kind: full for menus and dialogs, tight for find and toast', () => {
    for (const kind of ['mainMenu', 'routerMenu', 'routerDialog', 'diagnostics', 'confirmSignIn'] as const) {
      expect(overlayBounds(kind, size, 130)).toEqual({ x: 0, y: 0, ...size });
    }
    expect(overlayBounds('find', size, 130)).toEqual({ x: 888, y: 130, width: 380, height: 56 });
    expect(overlayBounds('toast', size, 94)).toEqual({ x: 460, y: 684, width: 360, height: 56 });
    expect(overlayBounds('toast', { width: 300, height: 90 }, 94)).toEqual({ x: 0, y: 0, width: 300, height: 56 });
  });
  it('window background follows the theme and the system mode', () => {
    expect(backgroundFor({ theme: 'sky', mode: 'system', systemDark: true })).toBe('#0F1115');
    expect(backgroundFor({ theme: 'violet', mode: 'light', systemDark: true })).toBe('#EEEBF8');
  });
});

describe('shortcuts', () => {
  const key = (code: string, mods: { control?: boolean; shift?: boolean; alt?: boolean } = {}, name = code) =>
    matchShortcut({ type: 'keyDown', code, key: name, ...mods });
  it('matches the handoff shortcuts on physical keys (any keyboard layout)', () => {
    expect(key('KeyT', { control: true }, 'ف')).toBe('newTab');
    expect(key('KeyO', { control: true, shift: true })).toBe('showRouters');
    expect(key('KeyD', { control: true })).toBe('addRouter');
    expect(key('KeyF', { control: true })).toBe('find');
    expect(key('KeyP', { control: true })).toBe('print');
    expect(key('Delete', { control: true, shift: true })).toBe('clearData');
    expect(key('F1')).toBe('help');
    expect(key('KeyL', { control: true })).toBe('focusAddress');
    expect(key('KeyW', { control: true })).toBe('closeTab');
    expect(key('ArrowLeft', { alt: true })).toBe('back');
    expect(key('Digit0', { control: true })).toBe('zoomReset');
    expect(key('Tab', { control: true })).toBe('nextTab');
    expect(key('Tab', { control: true, shift: true })).toBe('previousTab');
    for (let n = 1; n <= 8; n++) {
      expect(key(`Digit${n}`, { control: true })).toBe(`selectTab${n}`);
      expect(key(`Numpad${n}`, { control: true })).toBe(`selectTab${n}`);
    }
    expect(key('Digit3', { control: true }, '٣')).toBe('selectTab3');
    expect(key('Digit9', { control: true })).toBe('selectLastTab');
    expect(key('Numpad9', { control: true })).toBe('selectLastTab');
    expect(key('PageUp', { control: true, shift: true })).toBe('moveTabLeft');
    expect(key('PageDown', { control: true, shift: true })).toBe('moveTabRight');
    expect(key('Numpad9', { control: true, shift: true }, 'PageUp')).toBe('moveTabLeft');
    expect(key('Numpad3', { control: true, shift: true }, 'PageDown')).toBe('moveTabRight');
  });
  it('ignores typing, AltGr and key-up', () => {
    expect(key('KeyT')).toBeNull();
    expect(key('Digit1')).toBeNull();
    expect(key('Digit9')).toBeNull();
    expect(key('PageUp')).toBeNull();
    expect(key('PageDown')).toBeNull();
    expect(key('Digit1', { shift: true }, '!')).toBeNull();
    expect(key('Digit1', { control: true, shift: true })).toBeNull();
    expect(key('Digit1', { alt: true })).toBeNull();
    expect(key('Digit1', { control: true, alt: true })).toBeNull();
    expect(key('PageUp', { control: true })).toBeNull();
    expect(key('PageDown', { control: true })).toBeNull();
    expect(key('KeyC', { control: true })).toBeNull();
    expect(key('KeyT', { control: true, alt: true })).toBeNull();
    expect(key('Delete')).toBeNull();
    expect(matchShortcut({ type: 'keyUp', code: 'KeyT', key: 't', control: true })).toBeNull();
  });
});

describe('credits', () => {
  it('both channels credit all three shipped router models (3D or their 2D renders); three.js on Modern only', () => {
    for (const channel of ['modern', 'legacy'] as const) {
      const authors = credits(channel).map((c) => c.author);
      expect(authors).toEqual(expect.arrayContaining(['ReZuSZverus', 'AmrTi70', 'assetfactory', 'Tokotype', 'The Cairo Project Authors']));
      expect(authors.includes('three.js authors')).toBe(channel === 'modern');
    }
  });
});

describe('the UI switch', () => {
  it('auto turns the new UI on only when all three pages exist', () => {
    expect(decideUiMode(undefined, 'ui', () => true)).toBe('new');
    expect(decideUiMode('auto', 'ui', (f) => !f.endsWith('overlay.html'))).toBe('toolbar');
    expect(decideUiMode('toolbar', 'ui', () => true)).toBe('toolbar');
    expect(decideUiMode('new', 'ui', () => false)).toBe('new');
  });
  it('a UI folder override is honoured only when allowed (unpackaged test runs)', () => {
    expect(resolveUiDir({ bundled: 'bundled', override: 'x', allowOverride: false })).toBe('bundled');
    expect(resolveUiDir({ bundled: 'bundled', override: undefined, allowOverride: true })).toBe('bundled');
    expect(resolveUiDir({ bundled: 'bundled', override: 'x', allowOverride: true })).not.toBe('bundled');
  });
});

describe('targets', () => {
  const ports = { https: 443, http: 80 };
  it('typed address: probe both, prefer http (routers redirect themselves), never downgrade a bound router', () => {
    const t = parseTarget('192.168.1.1')!;
    const c = candidatePorts(t, ports);
    expect(c.map((x) => x.port)).toEqual([443, 80]);
    expect(chooseUrl(t, c, [443, 80])).toBe('http://192.168.1.1/');
    expect(chooseUrl(t, c, [443])).toBe('https://192.168.1.1/');
    expect(chooseUrl(t, c, [])).toBeNull();
    const bound = { ip: '192.168.1.1', scheme: 'https' as const, port: 443 };
    expect(chooseUrl(t, c, [443, 80], bound)).toBe('https://192.168.1.1/');
  });
  it('an explicit scheme or port is respected', () => {
    const t = parseTarget('192.168.1.1:8080/status')!;
    expect(candidatePorts(t, ports)).toEqual([{ port: 8080, scheme: 'http' }]);
    expect(chooseUrl(t, candidatePorts(t, ports), [8080])).toBe('http://192.168.1.1:8080/status');
    expect(recentAddress(t)).toBe('192.168.1.1:8080');
    expect(candidatePorts(parseTarget('https://192.168.1.1')!, ports)).toEqual([{ port: 443, scheme: 'https' }]);
  });
  it('rejects what is not a router address', () => {
    for (const bad of ['', 'two words', 'ftp://x', 'file:///c:/x', 'http://user:pw@192.168.1.1/', 'x'.repeat(3000)]) {
      expect(parseTarget(bad), bad.slice(0, 30)).toBeNull();
    }
  });
});

describe('open pipeline', () => {
  const network = { wifiName: null, pcIp: '192.168.1.5', subnet: '192.168.1.0/24', gateway: '192.168.1.1' };
  const spec = () => ({
    tabId: 't1',
    target: parseTarget('192.168.1.250')!,
    router: { id: null, name: 'R', ip: '192.168.1.250', icon: null },
  });
  const run = (over: Partial<PipelineDeps> = {}) => {
    const progress: OpenProgress[] = [];
    const deps: PipelineDeps = {
      scope: async () => ({ kind: 'private', ip: '192.168.1.250' }),
      portsFor: () => ({ https: 443, http: 80 }),
      reach: async () => ({ open: [443], results: [{ port: 443, ok: true, ms: 1 }] }),
      probeTls: async () => ({ rung: 1, protocol: 'TLSv1.1', cipher: 'AES256-SHA', attempts: [{ rung: 1, ok: true, ms: 5 }], fromCache: false }),
      security: () => ({ allowLegacyTls: true, acceptOldCerts: true }),
      network: async () => network,
      load: async (url) => ({ ok: true, url }),
      signIn: async () => true,
      settled: async () => ({ ok: true, url: 'https://192.168.1.250/' }),
      progress: (p) => progress.push(p),
      cancelled: () => false,
      ...over,
    };
    return runOpen(spec(), deps).then((result) => ({ result, progress }));
  };
  const states = (p: OpenProgress) => p.stages.map((s) => s.state);

  it('runs find, tls, signin, page in order', async () => {
    const { result, progress } = await run();
    expect(result).toEqual({ kind: 'ok', url: 'https://192.168.1.250/', tls: 'TLS 1.1' });
    expect(states(progress[0]!)).toEqual(['running', 'pending', 'pending', 'pending']);
    expect(states(progress.at(-1)!)).toEqual(['done', 'done', 'done', 'done']);
    expect(progress.at(-1)!.stages[1]!.label).toContain('(TLS 1.1)');
  });

  it('a failed sign-in marks its stage and still opens the page', async () => {
    const { result, progress } = await run({ signIn: async () => false });
    expect(result.kind).toBe('ok');
    expect(states(progress.at(-1)!)).toEqual(['done', 'done', 'failed', 'done']);
  });

  it('nothing answers: error with code, ports and network', async () => {
    const { result, progress } = await run({
      reach: async () => ({ open: [], results: [{ port: 443, ok: false, code: 'ETIMEDOUT', ms: 5000 }, { port: 80, ok: false, code: 'ETIMEDOUT', ms: 5000 }] }),
    });
    expect(result).toMatchObject({
      kind: 'error',
      error: { code: 'timeout', network, technical: { error: 'ERR_CONNECTION_TIMED_OUT', portsTried: [443, 80], tlsAttempts: [] } },
    });
    expect(states(progress.at(-1)!)[0]).toBe('failed');
  });

  it('TLS failure when https is needed; with legacy TLS off the message points at Settings', async () => {
    const fail = async () => {
      throw new LadderError('all TLS rungs failed', [{ rung: 1, ok: false, error: 'alert', ms: 3 }]);
    };
    const on = await run({ probeTls: fail });
    expect(on.result).toMatchObject({ kind: 'error', error: { code: 'tls-failed' } });
    expect((on.result as any).error.technical.tlsAttempts).toEqual(['rung 1 (TLS1.0-1.2): alert']);
    const off = await run({ probeTls: fail, security: () => ({ allowLegacyTls: false, acceptOldCerts: true }) });
    expect((off.result as any).error.technical.error).toContain('Legacy TLS is turned off in Settings');
    // plain http still opens when only the https side is broken
    const http = await run({
      probeTls: fail,
      reach: async () => ({ open: [443, 80], results: [] }),
      settled: async () => ({ ok: true, url: 'http://192.168.1.250/' }),
    });
    expect(http.result).toMatchObject({ kind: 'ok', tls: 'HTTP' });
  });

  it('public and reserved addresses never get probed', async () => {
    const reach = vi.fn();
    expect((await run({ scope: async () => ({ kind: 'public' }), reach })).result).toMatchObject({ error: { code: 'blocked-public' } });
    expect((await run({ scope: async () => ({ kind: 'blocked', reason: 'reserved-address' }), reach })).result).toMatchObject({ error: { code: 'invalid-address' } });
    expect((await run({ scope: async () => ({ kind: 'blocked', reason: 'dns-failure:ENOTFOUND' }), reach })).result).toMatchObject({ error: { code: 'unreachable' } });
    expect(reach).not.toHaveBeenCalled();
  });

  it('cancellation stops silently; an unexpected error still ends on the error screen', async () => {
    let cancelled = false;
    const gone = await run({ cancelled: () => cancelled, load: async (url) => ((cancelled = true), { ok: true, url }) });
    expect(gone.result).toEqual({ kind: 'cancelled' });
    const crash = await run({
      load: async () => {
        throw new Error('boom');
      },
    });
    expect(crash.result).toMatchObject({ kind: 'error', error: { code: 'unreachable', technical: { error: 'boom' } } });
  });

  it('maps Chromium net errors to error codes', () => {
    expect(codeForNetError('ERR_CONNECTION_REFUSED', false)).toBe('refused');
    expect(codeForNetError('ERR_TIMED_OUT', false)).toBe('timeout');
    expect(codeForNetError('ERR_CONNECTION_CLOSED', true)).toBe('tls-failed');
    expect(codeForNetError('ERR_BLOCKED_BY_CLIENT', false)).toBe('blocked-public');
    expect(codeForNetError('ERR_ADDRESS_UNREACHABLE', false)).toBe('unreachable');
  });

  it('a broken response means the router was reached', () => {
    for (const name of [
      'ERR_CONTENT_LENGTH_MISMATCH (-354)',
      'ERR_INCOMPLETE_CHUNKED_ENCODING (-355)',
      'ERR_INVALID_CHUNKED_ENCODING',
      'ERR_EMPTY_RESPONSE',
      'ERR_INVALID_HTTP_RESPONSE',
      'ERR_INVALID_RESPONSE',
      'ERR_RESPONSE_HEADERS_TRUNCATED',
    ]) {
      expect(codeForNetError(name, false), name).toBe('bad-response');
    }
    // an empty reply behind a failed TLS handshake is still a TLS failure
    expect(codeForNetError('ERR_EMPTY_RESPONSE', true)).toBe('tls-failed');
    expect(codeForProxyReason('bad-upstream-response')).toBe('bad-response');
    expect(codeForProxyReason('upstream-error')).toBe('unreachable');
    expect(codeForProxyReason('public-plain-http')).toBe('blocked-public');
  });

  it('names net errors whose description Chromium leaves empty', () => {
    expect(netErrorText(-354, '')).toBe('ERR_CONTENT_LENGTH_MISMATCH (-354)');
    expect(netErrorText(-102, 'ERR_CONNECTION_REFUSED')).toBe('ERR_CONNECTION_REFUSED (-102)');
    expect(netErrorText(-999)).toBe('net error -999');
  });

  describe('https fallback for a broken http page', () => {
    const broken = { ok: false, url: 'http://192.168.1.250/', code: 'bad-response' as const, error: 'ERR_CONTENT_LENGTH_MISMATCH (-354)' };
    const bothOpen = async () => ({ open: [443, 80], results: [] });
    const plain: Partial<PipelineDeps> = { reach: bothOpen, settled: async () => ({ ok: true, url: '' }) };

    it('retries once on https and opens it', async () => {
      const load = vi.fn(async (url: string) => (url.startsWith('https:') ? { ok: true, url } : broken));
      const { result } = await run({ ...plain, load });
      expect(load.mock.calls.map((c) => c[0])).toEqual(['http://192.168.1.250/', 'https://192.168.1.250/']);
      expect(result).toEqual({ kind: 'ok', url: 'https://192.168.1.250/', tls: 'TLS 1.1' });
    });

    it('when https fails too, still says the router answered (no further retries)', async () => {
      const load = vi.fn(async (url: string) =>
        url.startsWith('https:') ? { ok: false, url, code: 'unreachable' as const, error: 'ERR_CONNECTION_RESET (-101)' } : broken,
      );
      const { result } = await run({ ...plain, load });
      expect(load).toHaveBeenCalledTimes(2);
      expect(result).toMatchObject({
        kind: 'error',
        error: { code: 'bad-response', technical: { error: 'ERR_CONTENT_LENGTH_MISMATCH (-354); https: ERR_CONNECTION_RESET (-101)' } },
      });
    });

    it('no retry without a negotiated https side, or for other errors', async () => {
      const noTls = vi.fn(async () => broken);
      await run({
        ...plain,
        load: noTls,
        probeTls: async () => {
          throw new LadderError('all TLS rungs failed', []);
        },
      });
      expect(noTls).toHaveBeenCalledTimes(1);
      const closed = vi.fn(async () => broken);
      await run({ ...plain, load: closed, reach: async () => ({ open: [80], results: [] }) });
      expect(closed).toHaveBeenCalledTimes(1);
      const refused = vi.fn(async (url: string) => ({ ok: false, url, code: 'refused' as const, error: 'ERR_CONNECTION_REFUSED' }));
      await run({ ...plain, load: refused });
      expect(refused).toHaveBeenCalledTimes(1);
    });

    it('a cancelled open does not retry', async () => {
      let cancelled = false;
      const load = vi.fn(async () => ((cancelled = true), broken));
      const { result } = await run({ ...plain, load, cancelled: () => cancelled });
      expect(result).toEqual({ kind: 'cancelled' });
      expect(load).toHaveBeenCalledTimes(1);
    });
  });

  describe('http -> https redirect TLS version for the banner', () => {
    it('uses tlsForUrl when an explicit http:// target redirects to https without probing TLS upfront', async () => {
      const probeTls = vi.fn();
      const tlsForUrl = vi.fn((url: string) => (url === 'https://192.168.1.250/' ? 'TLS 1.1' : null));
      const httpSpec = {
        tabId: 't1',
        target: parseTarget('http://192.168.1.250')!,
        router: { id: null, name: 'R', ip: '192.168.1.250', icon: null },
      };
      const result = await runOpen(httpSpec, {
        scope: async () => ({ kind: 'private', ip: '192.168.1.250' }),
        portsFor: () => ({ https: 443, http: 80 }),
        reach: async () => ({ open: [80], results: [{ port: 80, ok: true, ms: 1 }] }),
        probeTls,
        tlsForUrl,
        security: () => ({ allowLegacyTls: true, acceptOldCerts: true }),
        network: async () => network,
        load: async () => ({ ok: true, url: 'https://192.168.1.250/' }),
        signIn: async () => true,
        settled: async () => ({ ok: true, url: 'https://192.168.1.250/' }),
        progress: () => {},
        cancelled: () => false,
      });
      expect(probeTls).not.toHaveBeenCalled();
      expect(tlsForUrl).toHaveBeenCalledWith('https://192.168.1.250/');
      expect(result).toEqual({ kind: 'ok', url: 'https://192.168.1.250/', tls: 'TLS 1.1' });
      expect(S.bannerOpened((result as { tls: string }).tls)).toBe('Opened with legacy TLS 1.1 on your local network');
    });

    it('prefers tlsForUrl over an earlier probed port when the redirect lands on another https port', async () => {
      const { result } = await run({
        reach: async () => ({ open: [443, 80], results: [] }),
        probeTls: async () => ({ rung: 1, protocol: 'TLSv1.2', cipher: 'AES256-SHA', attempts: [{ rung: 1, ok: true, ms: 5 }], fromCache: false }),
        tlsForUrl: (url) => (url === 'https://192.168.1.250:8443/' ? 'TLS 1.0' : null),
        load: async () => ({ ok: true, url: 'https://192.168.1.250:8443/' }),
        settled: async () => ({ ok: true, url: 'https://192.168.1.250:8443/' }),
      });
      expect(result).toEqual({ kind: 'ok', url: 'https://192.168.1.250:8443/', tls: 'TLS 1.0' });
    });

    it('falls back to negotiated or generic TLS when tlsForUrl returns null, and HTTP when staying on http', async () => {
      const fallbackProbed = await run({ tlsForUrl: () => null });
      expect(fallbackProbed.result).toEqual({ kind: 'ok', url: 'https://192.168.1.250/', tls: 'TLS 1.1' });

      const httpOnly = await run({
        reach: async () => ({ open: [80], results: [] }),
        tlsForUrl: () => 'TLS 1.1',
        load: async () => ({ ok: true, url: 'http://192.168.1.250/' }),
        settled: async () => ({ ok: true, url: 'http://192.168.1.250/' }),
      });
      expect(httpOnly.result).toEqual({ kind: 'ok', url: 'http://192.168.1.250/', tls: 'HTTP' });
    });
  });
});

describe('diagnostics report', () => {
  it('masks private addresses and drops paths, queries and the Wi-Fi name', () => {
    const info: DiagnosticsInfo = {
      tabId: 't1',
      address: 'https://192.168.1.250/index.asp?token=SECRET',
      connection: {
        mode: 'tls-mitm',
        tlsVersion: 'TLS 1.1',
        cipher: 'AES256-SHA',
        rung: 1,
        certProblems: ['expired'],
        certSubject: 'CN=192.168.1.250',
        certValidTo: '2026-07-09',
        handshakeMs: 12,
      },
      network: { wifiName: 'MyHomeWifi', pcIp: '192.168.1.5', subnet: '192.168.1.0/24', gateway: '192.168.1.1' },
      app: { version: '0.1.0', channel: 'legacy', installKind: 'portable', lowResource: true, hardwareAcceleration: false },
    };
    const text = buildReport(info, { electron: '22', chromium: '108', os: 'Windows', updater: 'disabled (unconfigured)', error: 'dial 10.1.2.3 failed' });
    expect(text).toContain('app: 0.1.0 · 32-bit (legacy channel) · portable,');
    expect(text).toContain('updater: disabled (unconfigured)');
    expect(text).toContain('address: https://192.168.1.x');
    expect(text).toContain('TLS 1.1, AES256-SHA, rung 1');
    expect(text).not.toMatch(/SECRET|index\.asp|MyHomeWifi|192\.168\.1\.250|192\.168\.1\.5\b|10\.1\.2\.3/);
  });
});
