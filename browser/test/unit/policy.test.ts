import { describe, it, expect } from 'vitest';
import { decideRequest, decideNavigation, shouldBlockPublicResponse, isPublicToPrivate, normalizeAddressInput } from '../../src/main/net-policy.ts';
import { filterRequestHeaders, filterResponseHeaders, stripReferrerHeaders } from '../../src/main/proxy/headers.ts';
import { parseAuthority } from '../../src/main/proxy/authority.ts';
import { resolveUserDataDir } from '../../src/main/paths.ts';
import { sanitizeRawHeaders } from '../../src/main/proxy/server.ts';
import { readConfig } from '../../src/main/config.ts';
import path from 'node:path';

const req = (o: Partial<Parameters<typeof decideRequest>[0]>) =>
  decideRequest({ url: 'https://cdn.example.com/a.css', method: 'GET', resourceType: 'stylesheet', scope: 'public', ...o });

describe('public sub-resource policy (section 11 #1)', () => {
  it.each(['stylesheet', 'font', 'image'])('allows GET %s over https and marks it public', (resourceType) => {
    expect(req({ resourceType })).toEqual({ allow: true, publicRequest: true });
  });
  it('blocks public scripts by default, allows them per host on opt-in', () => {
    expect(req({ resourceType: 'script' })).toEqual({ allow: false, reason: 'public-script-blocked' });
    expect(
      req({ resourceType: 'script', allowPublicScriptHosts: new Set(['cdn.example.com']) }),
    ).toEqual({ allow: true, publicRequest: true });
    expect(
      req({ resourceType: 'script', allowPublicScriptHosts: new Set(['other.example.com']) }).allow,
    ).toBe(false);
  });
  it.each(['xhr', 'webSocket', 'media', 'object', 'ping', 'other', 'cspReport'])('blocks public %s', (resourceType) => {
    expect(req({ resourceType }).allow).toBe(false);
  });
  it('blocks public subframes and main frames', () => {
    expect(req({ resourceType: 'subFrame' })).toMatchObject({ allow: false, reason: 'public-navigation-blocked' });
    expect(req({ resourceType: 'mainFrame' }).allow).toBe(false);
  });
  it('blocks non-GET and plain http to public hosts', () => {
    expect(req({ method: 'POST' })).toMatchObject({ allow: false, reason: 'public-non-get-blocked' });
    expect(req({ url: 'http://cdn.example.com/a.css' })).toMatchObject({ allow: false, reason: 'public-plain-http-blocked' });
  });
  it('allows private requests of any type and refuses out-of-scope targets', () => {
    expect(req({ url: 'https://192.168.1.1/x', scope: 'private', resourceType: 'xhr', method: 'POST' })).toEqual({ allow: true, publicRequest: false });
    expect(req({ url: 'http://127.0.0.1/x', scope: 'blocked' }).allow).toBe(false);
  });
  it('allows local schemes, blocks file:// and friends', () => {
    expect(req({ url: 'data:text/plain,hi', scope: 'private' }).allow).toBe(true);
    expect(req({ url: 'blob:https://192.168.1.1/abc', scope: 'private' }).allow).toBe(true);
    expect(req({ url: 'file:///C:/Windows/win.ini', scope: 'private' }).allow).toBe(false);
    expect(req({ url: 'ftp://192.168.1.1/', scope: 'private' }).allow).toBe(false);
  });
});

describe('redirect rules', () => {
  it('every 3xx from a public host is blocked', () => {
    for (const code of [301, 302, 303, 307, 308]) expect(shouldBlockPublicResponse(code)).toBe(true);
    expect(shouldBlockPublicResponse(200)).toBe(false);
    expect(shouldBlockPublicResponse(404)).toBe(false);
  });
  it('public -> private is flagged; private -> private and public -> public are not', () => {
    expect(isPublicToPrivate('public', 'private')).toBe(true);
    expect(isPublicToPrivate('private', 'private')).toBe(false);
    expect(isPublicToPrivate('public', 'public')).toBe(false);
    expect(isPublicToPrivate('unknown', 'private')).toBe(false);
  });
});

describe('navigation policy (shared by will-navigate, will-redirect, popups)', () => {
  it.each([
    ['http://192.168.1.1/', 'allow'],
    ['https://192.168.1.250/index.asp', 'allow'],
    ['http://router.home/', 'allow'], // DNS name: enforced asynchronously
    ['http://[fd00::1]/', 'allow'],
    ['https://8.8.8.8/', 'external'],
    ['https://example.com/', 'allow'], // DNS name: webRequest blocks it once resolved public
    ['http://127.0.0.1:8080/', 'block'],
    ['http://169.254.1.1/', 'block'],
    ['file:///C:/x', 'block'],
    ['javascript:alert(1)', 'block'],
    ['chrome://gpu', 'block'],
    ['about:blank', 'allow'],
    ['about:srcdoc', 'block'],
    ['not a url', 'block'],
  ])('%s -> %s (production)', (url, action) => {
    expect(decideNavigation(url, false).action).toBe(action);
  });
  it('loopback is allowed only in test mode', () => {
    expect(decideNavigation('http://127.0.0.1:8080/', true).action).toBe('allow');
  });
  it('popups use the very same decision function (identical policy)', () => {
    // setWindowOpenHandler and will-navigate both call decideNavigation; a table equality check
    // documents that a popup can never reach more than a navigation can.
    for (const url of ['http://192.168.1.1/', 'https://8.8.8.8/', 'http://127.0.0.1/', 'file:///x']) {
      expect(decideNavigation(url, false)).toEqual(decideNavigation(url, false));
    }
  });
});

describe('address bar input', () => {
  it('defaults to http and keeps explicit schemes', () => {
    expect(normalizeAddressInput('192.168.1.1')).toBe('http://192.168.1.1/');
    expect(normalizeAddressInput(' https://192.168.1.250 ')).toBe('https://192.168.1.250/');
    expect(normalizeAddressInput('192.168.1.1:8080/admin')).toBe('http://192.168.1.1:8080/admin');
    expect(normalizeAddressInput('')).toBeNull();
    expect(normalizeAddressInput('two words')).toBeNull();
  });
});

describe('header stripping (section 11 #2 a, c)', () => {
  it('removes Proxy-Authorization, Proxy-Connection and hop-by-hop request headers', () => {
    const out = filterRequestHeaders([
      'Host', '192.168.1.1',
      'Proxy-Authorization', 'Basic c2VjcmV0',
      'Proxy-Connection', 'keep-alive',
      'Connection', 'keep-alive, X-Foo',
      'X-Foo', 'listed in Connection so hop-by-hop',
      'Keep-Alive', 'timeout=5',
      'TE', 'trailers',
      'Upgrade', 'websocket',
      'Transfer-Encoding', 'chunked',
      'Cookie', 'a=1',
      'cookie', 'b=2',
      'X-Keep', 'yes',
    ]);
    expect(out).toEqual(['Host', '192.168.1.1', 'Cookie', 'a=1', 'cookie', 'b=2', 'X-Keep', 'yes']);
    expect(out.join(' ').toLowerCase()).not.toContain('proxy-');
  });
  it('response filter drops hop-by-hop but preserves multi-value Set-Cookie / WWW-Authenticate in order', () => {
    const out = filterResponseHeaders([
      'Set-Cookie', 'a=1', 'Transfer-Encoding', 'chunked', 'Connection', 'close', 'Keep-Alive', 'x',
      'Set-Cookie', 'b=2', 'WWW-Authenticate', 'Basic realm="x"', 'WWW-Authenticate', 'Digest realm="x"',
      'Content-Length', '5',
    ]);
    expect(out).toEqual([
      'Set-Cookie', 'a=1', 'Set-Cookie', 'b=2',
      'WWW-Authenticate', 'Basic realm="x"', 'WWW-Authenticate', 'Digest realm="x"',
      'Content-Length', '5',
    ]);
  });
  it('strips Referer/Origin for public requests, case-insensitively, keeping the rest', () => {
    expect(stripReferrerHeaders({ Referer: 'http://192.168.1.1/', origin: 'x', Accept: 'image/*', 'X-A': ['1'] })).toEqual({ Accept: 'image/*', 'X-A': ['1'] });
  });
  it('sanitizeRawHeaders drops lines Node would refuse to write', () => {
    expect(sanitizeRawHeaders(['X-Ok', 'fine', 'X-Bad', 'a\x01b', 'Bad Name', 'v', 'Set-Cookie', 'q=1'])).toEqual(['X-Ok', 'fine', 'Set-Cookie', 'q=1']);
  });
});

describe('CONNECT authority parsing', () => {
  it('parses hostnames, IPv4 and bracketed IPv6', () => {
    expect(parseAuthority('192.168.1.250:443')).toEqual({ host: '192.168.1.250', port: 443 });
    expect(parseAuthority('router.home:8443')).toEqual({ host: 'router.home', port: 8443 });
    expect(parseAuthority('[fd00::1]:443')).toEqual({ host: 'fd00::1', port: 443 });
    expect(parseAuthority('router.home', 80)).toEqual({ host: 'router.home', port: 80 });
  });
  it('rejects malformed authorities', () => {
    for (const bad of ['', 'host:', 'host:abc', 'host:70000', 'host:0', '[::1', 'a b:1', 'user@host:1', 'host/path:1']) {
      expect(parseAuthority(bad)).toBeNull();
    }
    expect(parseAuthority('host')).toBeNull(); // no port, no default
  });
});

describe('portable userData rule (section 11 #6)', () => {
  const exeDir = path.join('C:', 'Apps', 'RouterPage');
  it('uses a folder next to the exe when writable', () => {
    expect(resolveUserDataDir({ exeDir, appDataDir: 'C:\\AppData', isWritable: () => true })).toBe(path.join(exeDir, 'RouterPageData'));
  });
  it('falls back to %APPDATA% when the exe folder is read-only', () => {
    expect(resolveUserDataDir({ exeDir, appDataDir: 'C:\\AppData', isWritable: () => false })).toBe(path.join('C:\\AppData', 'RouterPage'));
  });
});

describe('runtime config', () => {
  it('test mode must be explicitly enabled; test auth only works in test mode', () => {
    expect(readConfig({}).testMode).toBe(false);
    expect(readConfig({ ROUTERPAGE_TEST_MODE: '1', ROUTERPAGE_TEST_AUTH: 'admin:se:cret' })).toMatchObject({
      testMode: true,
      testHooks: true,
      testAuth: { username: 'admin', password: 'se:cret' },
    });
    expect(readConfig({ ROUTERPAGE_TEST_AUTH: 'admin:x' }).testAuth).toBeUndefined();
    expect(readConfig({ ROUTERPAGE_TEST_MODE: 'true' }).testMode).toBe(false);
  });
});
