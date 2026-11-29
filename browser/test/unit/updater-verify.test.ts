/**
 * Unit tests for Ed25519 envelope/manifest verification, domain separation, semver, and key maps.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { describe, it, expect } from 'vitest';
import { compareSemver, isStrictlyGreaterVersion, parseStrictSemver } from '../../src/main/updater/semver.ts';
import {
  APP_ID_BY_CHANNEL,
  MAX_ASSET_BYTES,
  MAX_ENVELOPE_BYTES,
  parseEd25519PublicKey,
  parseKeyMap,
  signingInput,
  verifyEnvelopeAndManifest,
  type VerifyEnvelopeContext,
} from '../../src/main/updater/verify.ts';

function makeKeypair() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const spkiDer = publicKey.export({ type: 'spki', format: 'der' }) as Buffer;
  const pubBase64 = spkiDer.toString('base64');
  const pubPem = publicKey.export({ type: 'spki', format: 'pem' }) as string;
  return { publicKey, privateKey, pubBase64, pubPem };
}

const VALID_SHA = 'a'.repeat(64);
const VALID_SHA_2 = 'b'.repeat(64);
const REPO = 'owner/router-page-releases';

function makeManifest(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    schema: 1,
    appId: APP_ID_BY_CHANNEL.modern,
    channel: 'modern',
    arch: 'x64',
    version: '1.2.3',
    tag: 'desktop-v1.2.3',
    releasedAt: '2026-11-28T12:00:00Z',
    notesUrl: `https://github.com/${REPO}/releases/tag/desktop-v1.2.3`,
    assets: {
      portable: {
        name: 'RouterPage-1.2.3-windows-x64-portable.zip',
        size: 1024,
        sha256: VALID_SHA,
      },
      installer: {
        name: 'RouterPage-1.2.3-windows-x64-setup.exe',
        size: 2048,
        sha256: VALID_SHA_2,
      },
    },
    ...overrides,
  };
}

function signEnvelope(
  manifest: unknown,
  privateKey: crypto.KeyObject,
  opts: { keyId?: string; rawWithoutPrefix?: boolean; envelopeOverrides?: Record<string, unknown> } = {},
): Buffer {
  const payloadBytes = Buffer.from(JSON.stringify(manifest), 'utf8');
  const data = opts.rawWithoutPrefix ? payloadBytes : signingInput(payloadBytes);
  const sig = crypto.sign(null, data, privateKey);
  const env = {
    v: 1,
    keyId: opts.keyId ?? 'k1',
    payload: payloadBytes.toString('base64'),
    sig: sig.toString('base64'),
    ...(opts.envelopeOverrides ?? {}),
  };
  return Buffer.from(JSON.stringify(env), 'utf8');
}

describe('strict semver', () => {
  it('accepts strict MAJOR.MINOR.PATCH and compares numerically', () => {
    expect(parseStrictSemver('0.1.0')).toEqual({ major: 0, minor: 1, patch: 0, raw: '0.1.0' });
    expect(parseStrictSemver('10.20.30')).toEqual({ major: 10, minor: 20, patch: 30, raw: '10.20.30' });
    expect(compareSemver(parseStrictSemver('1.9.0')!, parseStrictSemver('1.10.0')!)).toBe(-1);
    expect(compareSemver(parseStrictSemver('2.0.0')!, parseStrictSemver('1.99.99')!)).toBe(1);
    expect(compareSemver(parseStrictSemver('1.2.3')!, parseStrictSemver('1.2.3')!)).toBe(0);
    expect(isStrictlyGreaterVersion('0.1.1', '0.1.0')).toBe(true);
    expect(isStrictlyGreaterVersion('0.1.0', '0.1.0')).toBe(false);
    expect(isStrictlyGreaterVersion('0.0.9', '0.1.0')).toBe(false);
  });

  it('rejects prerelease, build metadata, v-prefix, leading zeros, and malformed strings', () => {
    for (const bad of [
      '',
      'v1.0.0',
      '1.0',
      '1.0.0.0',
      '1.0.0-alpha.1',
      '1.0.0-rc1',
      '1.0.0+build.1',
      '01.0.0',
      '1.02.0',
      '1.0.03',
      ' 1.0.0',
      '1.0.0 ',
      '1.0.-1',
      'a.b.c',
    ]) {
      expect(parseStrictSemver(bad), bad).toBeNull();
      expect(isStrictlyGreaterVersion(bad, '0.1.0'), bad).toBe(false);
    }
  });
});

describe('packaging/update-keys.json & key map parsing', () => {
  it('committed packaging/update-keys.json holds the release key, and it parses as Ed25519', () => {
    const file = path.resolve(import.meta.dirname, '..', '..', 'packaging', 'update-keys.json');
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8')) as Record<string, string>;
    expect(Object.keys(parsed)).toEqual(['rp-aab6728a267e7e64']);
    expect(parseEd25519PublicKey(parsed['rp-aab6728a267e7e64']!).asymmetricKeyType).toBe('ed25519');
  });

  it('parses both base64 SPKI DER and PEM Ed25519 public keys', () => {
    const kp = makeKeypair();
    expect(parseEd25519PublicKey(kp.pubBase64).asymmetricKeyType).toBe('ed25519');
    expect(parseEd25519PublicKey(kp.pubPem).asymmetricKeyType).toBe('ed25519');
    const map = parseKeyMap({ k1: kp.pubBase64, k2: kp.pubPem });
    expect(map.size).toBe(2);
  });

  it('rejects non-Ed25519 keys (e.g. RSA) and prototype-pollution keyIds', () => {
    const rsa = crypto.generateKeyPairSync('rsa', { modulusLength: 2048 });
    const rsaPem = rsa.publicKey.export({ type: 'spki', format: 'pem' }) as string;
    expect(() => parseEd25519PublicKey(rsaPem)).toThrow();
    const kp = makeKeypair();
    expect(() => parseKeyMap({ constructor: kp.pubBase64 })).toThrow();
    expect(() => parseKeyMap(JSON.parse(`{"__proto__":"${kp.pubBase64}"}`))).toThrow();
  });
});

describe('envelope and manifest verification', () => {
  const kp = makeKeypair();
  const baseCtx: VerifyEnvelopeContext = {
    keys: new Map([['k1', kp.publicKey]]),
    expectedChannel: 'modern',
    expectedArch: 'x64',
    currentVersion: '0.1.0',
    repo: REPO,
  };

  it('accepts a valid signed envelope and ignores unknown manifest fields', () => {
    const env = signEnvelope(makeManifest({ futureField: 'ignored', minVersion: '0.0.1' }), kp.privateKey);
    const res = verifyEnvelopeAndManifest(env, baseCtx);
    expect(res.ok).toBe(true);
    if (res.ok) {
      expect(res.manifest.version).toBe('1.2.3');
      expect(res.manifest.tag).toBe('desktop-v1.2.3');
      expect(res.manifest.assets.installer.name).toBe('RouterPage-1.2.3-windows-x64-setup.exe');
      expect(res.manifest.assets.portable.name).toBe('RouterPage-1.2.3-windows-x64-portable.zip');
      expect((res.manifest as unknown as Record<string, unknown>).futureField).toBeUndefined();
    }
  });

  it('accepts a valid manifest without optional notesUrl', () => {
    const m = makeManifest();
    delete m.notesUrl;
    const res = verifyEnvelopeAndManifest(signEnvelope(m, kp.privateKey), baseCtx);
    expect(res.ok).toBe(true);
    if (res.ok) expect(res.manifest.notesUrl).toBeUndefined();
  });

  it('rejects signature over raw payload WITHOUT the domain prefix', () => {
    const env = signEnvelope(makeManifest(), kp.privateKey, { rawWithoutPrefix: true });
    const res = verifyEnvelopeAndManifest(env, baseCtx);
    expect(res.ok).toBe(false);
    if (!res.ok) expect(res.code).toBe('bad-signature');
  });

  it('rejects tampered payload, wrong key, unknown keyId, prototype keyId, and wrong sig length', () => {
    const other = makeKeypair();
    // Wrong key
    const rWrongKey = verifyEnvelopeAndManifest(signEnvelope(makeManifest(), other.privateKey), baseCtx);
    expect(rWrongKey.ok).toBe(false);
    if (!rWrongKey.ok) expect(rWrongKey.code).toBe('bad-signature');

    // Unknown keyId
    const rUnknown = verifyEnvelopeAndManifest(signEnvelope(makeManifest(), kp.privateKey, { keyId: 'k999' }), baseCtx);
    expect(rUnknown.ok).toBe(false);
    if (!rUnknown.ok) expect(rUnknown.code).toBe('unknown-key');

    // Prototype keyId lookup ("toString", "constructor")
    for (const protoKey of ['toString', 'constructor', '__proto__']) {
      const rProto = verifyEnvelopeAndManifest(signEnvelope(makeManifest(), kp.privateKey, { keyId: protoKey }), baseCtx);
      expect(rProto.ok).toBe(false);
      if (!rProto.ok) expect(rProto.code).toBe('unknown-key');
    }

    // Wrong signature byte length (63 bytes and 65 bytes)
    for (const len of [0, 32, 63, 65]) {
      const rLen = verifyEnvelopeAndManifest(
        signEnvelope(makeManifest(), kp.privateKey, { envelopeOverrides: { sig: Buffer.alloc(len, 1).toString('base64') } }),
        baseCtx,
      );
      expect(rLen.ok).toBe(false);
      if (!rLen.ok) expect(['invalid-base64', 'invalid-signature-length']).toContain(rLen.code);
    }

    // Envelope > 64 KB
    const rBig = verifyEnvelopeAndManifest(Buffer.alloc(MAX_ENVELOPE_BYTES + 1, 0x20), baseCtx);
    expect(rBig.ok).toBe(false);
    if (!rBig.ok) expect(rBig.code).toBe('envelope-size');

    // Wrong envelope v
    const rV = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest(), kp.privateKey, { envelopeOverrides: { v: 2 } }),
      baseCtx,
    );
    expect(rV.ok).toBe(false);
    if (!rV.ok) expect(rV.code).toBe('invalid-envelope');
  });

  it('rejects cross-channel, cross-arch, and cross-appId replay', () => {
    // Valid legacy manifest replayed against modern build
    const legacyManifest = makeManifest({
      appId: APP_ID_BY_CHANNEL.legacy,
      channel: 'legacy',
      arch: 'ia32',
    });
    const rCross = verifyEnvelopeAndManifest(signEnvelope(legacyManifest, kp.privateKey), baseCtx);
    expect(rCross.ok).toBe(false);
    if (!rCross.ok) expect(rCross.code).toBe('channel-mismatch');

    // Correct channel, wrong appId
    const wrongAppId = makeManifest({ appId: APP_ID_BY_CHANNEL.legacy });
    const rApp = verifyEnvelopeAndManifest(signEnvelope(wrongAppId, kp.privateKey), baseCtx);
    expect(rApp.ok).toBe(false);
    if (!rApp.ok) expect(rApp.code).toBe('app-id-mismatch');

    // Correct channel + appId, wrong arch
    const wrongArch = makeManifest({ arch: 'ia32' });
    const rArch = verifyEnvelopeAndManifest(signEnvelope(wrongArch, kp.privateKey), baseCtx);
    expect(rArch.ok).toBe(false);
    if (!rArch.ok) expect(rArch.code).toBe('arch-mismatch');

    // Legacy context accepts valid legacy manifest
    const rLegacyOk = verifyEnvelopeAndManifest(signEnvelope(legacyManifest, kp.privateKey), {
      ...baseCtx,
      expectedChannel: 'legacy',
      expectedArch: 'ia32',
    });
    expect(rLegacyOk.ok).toBe(true);
  });

  it('rejects same/older version, prerelease version, tag mismatch, and bad schema/releasedAt', () => {
    // Same version
    const rSame = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ version: '0.1.0', tag: 'desktop-v0.1.0' }), kp.privateKey),
      baseCtx,
    );
    expect(rSame.ok).toBe(false);
    if (!rSame.ok) {
      expect(rSame.code).toBe('version-not-newer');
      expect(rSame.comparison).toBe(0);
    }

    // Downgrade
    const rOld = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ version: '0.0.9', tag: 'desktop-v0.0.9' }), kp.privateKey),
      baseCtx,
    );
    expect(rOld.ok).toBe(false);
    if (!rOld.ok) {
      expect(rOld.code).toBe('version-not-newer');
      expect(rOld.comparison).toBe(-1);
    }

    // Prerelease
    const rPre = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ version: '2.0.0-beta.1', tag: 'desktop-v2.0.0-beta.1' }), kp.privateKey),
      baseCtx,
    );
    expect(rPre.ok).toBe(false);
    if (!rPre.ok) expect(rPre.code).toBe('invalid-version');

    // Tag mismatch
    const rTag = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ version: '1.2.3', tag: 'desktop-v1.2.4' }), kp.privateKey),
      baseCtx,
    );
    expect(rTag.ok).toBe(false);
    if (!rTag.ok) expect(rTag.code).toBe('tag-mismatch');

    // Android releases share the repo: their tags (and a bare v-tag) never pass for a desktop update
    for (const tag of ['android-v1.2.3', 'v1.2.3']) {
      const r = verifyEnvelopeAndManifest(signEnvelope(makeManifest({ version: '1.2.3', tag }), kp.privateKey), baseCtx);
      expect(r.ok, tag).toBe(false);
      if (!r.ok) expect(r.code).toBe('tag-mismatch');
    }

    // Bad schema
    const rSchema = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ schema: 2 }), kp.privateKey),
      baseCtx,
    );
    expect(rSchema.ok).toBe(false);
    if (!rSchema.ok) expect(rSchema.code).toBe('invalid-schema');

    // Bad releasedAt
    const rDate = verifyEnvelopeAndManifest(
      signEnvelope(makeManifest({ releasedAt: 'not-a-date' }), kp.privateKey),
      baseCtx,
    );
    expect(rDate.ok).toBe(false);
    if (!rDate.ok) expect(rDate.code).toBe('invalid-released-at');
  });

  it('rejects every invalid asset field and invalid notesUrl', () => {
    const baseAssets = makeManifest().assets as Record<string, Record<string, unknown>>;

    const badAssetCases: Array<Record<string, unknown>> = [
      // Missing portable
      { installer: baseAssets.installer },
      // Missing installer
      { portable: baseAssets.portable },
      // Path traversal in name
      { portable: { ...baseAssets.portable, name: '../evil.zip' }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, name: 'a..b.zip' }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, name: 'dir/file.zip' }, installer: baseAssets.installer },
      // Wrong extension
      { portable: { ...baseAssets.portable, name: 'RouterPage.exe' }, installer: baseAssets.installer },
      { portable: baseAssets.portable, installer: { ...baseAssets.installer, name: 'RouterPage.msi' } },
      // Bad sha256 (uppercase, short, non-hex)
      { portable: { ...baseAssets.portable, sha256: 'A'.repeat(64) }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, sha256: 'a'.repeat(63) }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, sha256: 'g'.repeat(64) }, installer: baseAssets.installer },
      // Bad size (0, negative, float, > 200 MiB)
      { portable: { ...baseAssets.portable, size: 0 }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, size: -5 }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, size: 1.5 }, installer: baseAssets.installer },
      { portable: { ...baseAssets.portable, size: MAX_ASSET_BYTES + 1 }, installer: baseAssets.installer },
    ];

    for (const assets of badAssetCases) {
      const r = verifyEnvelopeAndManifest(signEnvelope(makeManifest({ assets }), kp.privateKey), baseCtx);
      expect(r.ok, JSON.stringify(assets)).toBe(false);
      if (!r.ok) expect(r.code).toBe('invalid-assets');
    }

    const badNotes = [
      'http://github.com/owner/router-page-releases/releases/tag/desktop-v1.2.3',
      'https://evil.com/owner/router-page-releases/releases/tag/desktop-v1.2.3',
      'https://user:pass@github.com/owner/router-page-releases/releases/tag/desktop-v1.2.3',
      'https://github.com:443/owner/router-page-releases/releases/tag/desktop-v1.2.3',
      'https://github.com:8443/owner/router-page-releases/releases/tag/desktop-v1.2.3',
      'https://github.com/other/repo/releases/tag/desktop-v1.2.3',
      'https://github.com/owner/router-page-releases/releases/../../other/repo/releases/tag/desktop-v1.2.3',
      'https://github.com/owner/router-page-releases/issues/1',
      'javascript:alert(1)',
      '',
    ];
    for (const notesUrl of badNotes) {
      const r = verifyEnvelopeAndManifest(signEnvelope(makeManifest({ notesUrl }), kp.privateKey), baseCtx);
      expect(r.ok, notesUrl).toBe(false);
      if (!r.ok) expect(r.code).toBe('invalid-notes-url');
    }
  });
});
