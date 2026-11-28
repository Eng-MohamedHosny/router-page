/**
 * Unit tests for redirect/URL validation and test-override gating (docs/auto-update-design.md §3, §6).
 */
import crypto from 'node:crypto';
import { describe, it, expect } from 'vitest';
import {
  ENV_TEST_FEED_URL,
  ENV_TEST_KEYS,
  ENV_TEST_REPO,
  resolveUpdaterConfig,
} from '../../src/main/updater/overrides.ts';
import {
  isValidUpdateRepo,
  MAX_REDIRECT_HOPS,
  validateNotesUrl,
  validateRedirectHop,
  validateUpdateUrl,
} from '../../src/main/updater/url-policy.ts';

const REPO = 'Eng-MohamedHosny/router-page-releases';

function makePubBase64(): string {
  const { publicKey } = crypto.generateKeyPairSync('ed25519');
  return (publicKey.export({ type: 'spki', format: 'der' }) as Buffer).toString('base64');
}

describe('repo and URL/redirect validation', () => {
  it('validates repo format strictly', () => {
    expect(isValidUpdateRepo(REPO)).toBe(true);
    expect(isValidUpdateRepo('a/b')).toBe(true);
    for (const bad of ['', 'onlyowner', 'a/b/c', '../repo', 'owner/..', 'owner/.', 'owner/repo?x=1', 'owner/repo#x', 'a b/c']) {
      expect(isValidUpdateRepo(bad), bad).toBe(false);
    }
  });

  it('allows pinned github.com releases URLs and official GitHub asset CDN hosts', () => {
    const opts = { repo: REPO };
    expect(validateUpdateUrl(`https://github.com/${REPO}/releases/latest/download/latest-modern.json`, opts).ok).toBe(true);
    expect(validateUpdateUrl(`https://github.com/${REPO}/releases/download/v1.0.0/RouterPage-1.0.0-modern-x64-setup.exe`, opts).ok).toBe(true);
    expect(validateUpdateUrl(`https://github.com:443/${REPO}/releases/download/v1.0.0/a.exe`, opts).ok).toBe(true);
    expect(validateUpdateUrl('https://objects.githubusercontent.com/github-production-release-asset-2e65be/123?sig=abc', opts).ok).toBe(true);
    expect(validateUpdateUrl('https://release-assets.githubusercontent.com/github-production-release-asset/123', opts).ok).toBe(true);
  });

  it('rejects http, userinfo, non-443 ports, unallowed hosts, and github path escapes incl. /../ normalisation', () => {
    const opts = { repo: REPO };
    const cases: Array<[string, string]> = [
      [`http://github.com/${REPO}/releases/latest/download/latest-modern.json`, 'https-only'],
      [`https://user@github.com/${REPO}/releases/download/v1.0.0/a.exe`, 'userinfo-not-allowed'],
      [`https://user:pass@objects.githubusercontent.com/asset`, 'userinfo-not-allowed'],
      [`https://github.com:8443/${REPO}/releases/download/v1.0.0/a.exe`, 'port-not-allowed'],
      [`https://objects.githubusercontent.com:8443/asset`, 'port-not-allowed'],
      [`https://evil.com/${REPO}/releases/download/v1.0.0/a.exe`, 'host-not-allowed'],
      [`https://evil.github.com/${REPO}/releases/download/v1.0.0/a.exe`, 'host-not-allowed'],
      [`https://raw.githubusercontent.com/${REPO}/main/a.json`, 'host-not-allowed'],
      [`https://github.com/other/repo/releases/download/v1.0.0/a.exe`, 'github-path-not-pinned'],
      [`https://github.com/${REPO}/blob/main/file`, 'github-path-not-pinned'],
      // Path traversal normalisation via /../ and %2e%2e (WHATWG URL normalises both)
      [`https://github.com/${REPO}/releases/../../other/repo/releases/download/v1.0.0/a.exe`, 'github-path-not-pinned'],
      [`https://github.com/${REPO}/releases/%2e%2e/%2e%2e/other/repo/releases/a.exe`, 'github-path-not-pinned'],
      [`https://github.com/${REPO}/releases/download%2f..%2f..%2fother`, 'encoded-path-traversal'],
    ];

    for (const [url, expectedReason] of cases) {
      const res = validateUpdateUrl(url, opts);
      expect(res.ok, url).toBe(false);
      if (!res.ok) expect(res.reason, url).toBe(expectedReason);
    }
  });

  it('enforces redirect hop limit and validates relative/absolute Location headers', () => {
    const opts = { repo: REPO };
    const start = `https://github.com/${REPO}/releases/latest/download/latest-modern.json`;

    // Valid relative redirect inside pinned releases path
    expect(validateRedirectHop(start, `/${REPO}/releases/download/v1.0.0/latest-modern.json`, 1, opts).ok).toBe(true);
    // Relative /../ redirect escaping the repo path
    const escaped = validateRedirectHop(start, '../../../../evil/repo/releases/download/v1.0.0/a.json', 1, opts);
    expect(escaped.ok).toBe(false);
    if (!escaped.ok) expect(escaped.reason).toBe('github-path-not-pinned');
    // Redirect to allowed CDN
    expect(validateRedirectHop(start, 'https://release-assets.githubusercontent.com/abc', MAX_REDIRECT_HOPS, opts).ok).toBe(true);
    // Exceeding MAX_REDIRECT_HOPS (5)
    const tooMany = validateRedirectHop(start, 'https://release-assets.githubusercontent.com/abc', MAX_REDIRECT_HOPS + 1, opts);
    expect(tooMany.ok).toBe(false);
    if (!tooMany.ok) expect(tooMany.reason).toBe('too-many-redirects');
    // Downgrade to http on redirect
    const downgrade = validateRedirectHop(start, 'http://objects.githubusercontent.com/abc', 1, opts);
    expect(downgrade.ok).toBe(false);
    if (!downgrade.ok) expect(downgrade.reason).toBe('https-only');
  });

  it('validates notesUrl strictly (no port, no userinfo, github.com only, path pinned)', () => {
    expect(validateNotesUrl(`https://github.com/${REPO}/releases/tag/v1.0.0`, REPO).ok).toBe(true);
    expect(validateNotesUrl(`https://github.com:443/${REPO}/releases/tag/v1.0.0`, REPO).ok).toBe(false);
    expect(validateNotesUrl(`https://user@github.com/${REPO}/releases/tag/v1.0.0`, REPO).ok).toBe(false);
    expect(validateNotesUrl(`https://objects.githubusercontent.com/${REPO}/releases/tag/v1.0.0`, REPO).ok).toBe(false);
    expect(validateNotesUrl(`https://github.com/${REPO}/releases/../../evil/repo/releases/tag/v1.0.0`, REPO).ok).toBe(false);
  });
});

describe('test overrides gating (docs/auto-update-design.md §6)', () => {
  const pub = makePubBase64();
  const env = {
    [ENV_TEST_FEED_URL]: 'http://127.0.0.1:45678/feed',
    [ENV_TEST_KEYS]: JSON.stringify({ test1: pub }),
    [ENV_TEST_REPO]: 'test/custom-releases',
  };

  it('disables updater when baked repo is empty or baked keys are empty', () => {
    expect(
      resolveUpdaterConfig({ isPackaged: true, testMode: false, bakedRepo: '', bakedKeys: {}, env: {} }),
    ).toEqual({ enabled: false, reason: 'unconfigured' });

    expect(
      resolveUpdaterConfig({ isPackaged: true, testMode: false, bakedRepo: REPO, bakedKeys: {}, env: {} }),
    ).toEqual({ enabled: false, reason: 'no-keys' });

    expect(
      resolveUpdaterConfig({ isPackaged: true, testMode: false, bakedRepo: '', bakedKeys: { k1: pub }, env: {} }),
    ).toEqual({ enabled: false, reason: 'no-repo' });
  });

  it('enables updater when both baked repo and valid baked key are present', () => {
    const cfg = resolveUpdaterConfig({
      isPackaged: true,
      testMode: false,
      bakedRepo: REPO,
      bakedKeys: { k1: pub },
      env: {},
    });
    expect(cfg.enabled).toBe(true);
    if (cfg.enabled) {
      expect(cfg.repo).toBe(REPO);
      expect(cfg.keys.has('k1')).toBe(true);
      expect(cfg.feedBaseUrl).toBeUndefined();
      expect(cfg.loopbackOrigin).toBeUndefined();
    }
  });

  it('IGNORES all test overrides when packaged, even if testMode is true', () => {
    const cfg = resolveUpdaterConfig({
      isPackaged: true,
      testMode: true,
      bakedRepo: '',
      bakedKeys: {},
      env,
    });
    expect(cfg).toEqual({ enabled: false, reason: 'unconfigured' });

    const cfgWithBaked = resolveUpdaterConfig({
      isPackaged: true,
      testMode: true,
      bakedRepo: REPO,
      bakedKeys: { prod: pub },
      env,
    });
    expect(cfgWithBaked.enabled).toBe(true);
    if (cfgWithBaked.enabled) {
      expect(cfgWithBaked.repo).toBe(REPO);
      expect(cfgWithBaked.keys.has('prod')).toBe(true);
      expect(cfgWithBaked.keys.has('test1')).toBe(false);
      expect(cfgWithBaked.feedBaseUrl).toBeUndefined();
      expect(cfgWithBaked.loopbackOrigin).toBeUndefined();
    }
  });

  it('IGNORES all test overrides when unpackaged but testMode is false', () => {
    const cfg = resolveUpdaterConfig({
      isPackaged: false,
      testMode: false,
      bakedRepo: '',
      bakedKeys: {},
      env,
    });
    expect(cfg).toEqual({ enabled: false, reason: 'unconfigured' });
  });

  it('HONOURS loopback feed + test keys ONLY when !isPackaged && testMode', () => {
    const cfg = resolveUpdaterConfig({
      isPackaged: false,
      testMode: true,
      bakedRepo: '',
      bakedKeys: {},
      env,
    });
    expect(cfg.enabled).toBe(true);
    if (cfg.enabled) {
      expect(cfg.repo).toBe('test/custom-releases');
      expect(cfg.feedBaseUrl).toBe('http://127.0.0.1:45678/feed');
      expect(cfg.loopbackOrigin).toBe('http://127.0.0.1:45678');
      expect(cfg.keys.has('test1')).toBe(true);
      // URL validator accepts ONLY that exact loopback origin for http:
      expect(validateUpdateUrl('http://127.0.0.1:45678/feed/latest-modern.json', { repo: cfg.repo, loopbackOrigin: cfg.loopbackOrigin }).ok).toBe(true);
      expect(validateUpdateUrl('http://127.0.0.1:9999/feed/latest-modern.json', { repo: cfg.repo, loopbackOrigin: cfg.loopbackOrigin }).ok).toBe(false);
      expect(validateUpdateUrl('http://localhost:45678/feed/latest-modern.json', { repo: cfg.repo, loopbackOrigin: cfg.loopbackOrigin }).ok).toBe(false);
    }
  });

  it('rejects non-loopback or userinfo test feed URLs even in test mode', () => {
    for (const badFeed of [
      'http://evil.com:8080/feed',
      'http://localhost:45678/feed',
      'http://user:pass@127.0.0.1:45678/feed',
      'http://127.0.0.1/feed',
      'https://127.0.0.1:45678/feed',
    ]) {
      const cfg = resolveUpdaterConfig({
        isPackaged: false,
        testMode: true,
        bakedRepo: REPO,
        bakedKeys: { k1: pub },
        env: { [ENV_TEST_FEED_URL]: badFeed },
      });
      expect(cfg.enabled).toBe(true);
      if (cfg.enabled) {
        expect(cfg.feedBaseUrl, badFeed).toBeUndefined();
        expect(cfg.loopbackOrigin, badFeed).toBeUndefined();
      }
    }
  });
});
