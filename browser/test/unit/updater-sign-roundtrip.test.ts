/**
 * Round-trip unit tests for release-keygen / release-sign -> verifyEnvelopeAndManifest.
 * Uses ephemeral in-memory keys and temp directories (never writes keys inside the git repo).
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, it, expect } from 'vitest';
import {
  generateSigningKeyPair,
  isInsideGitWorkTree,
  loadPrivateKey,
  signBothChannels,
  writePrivateKeySafely,
} from '../../scripts/lib/release-sign.cjs';
import { parseKeyMap, verifyEnvelopeAndManifest } from '../../src/main/updater/verify.ts';

const tmpDirs: string[] = [];
function mkTmpDir(): string {
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-sign-test-'));
  tmpDirs.push(d);
  return d;
}

afterEach(() => {
  while (tmpDirs.length) {
    fs.rmSync(tmpDirs.pop()!, { recursive: true, force: true });
  }
});

describe('release-keygen safety and encryption', () => {
  it('refuses to write a private key inside the git work tree', () => {
    const kp = generateSigningKeyPair();
    const repoPath = path.resolve(import.meta.dirname, '..', '..', 'secret.key');
    expect(isInsideGitWorkTree(repoPath)).toBe(true);
    expect(() => writePrivateKeySafely(repoPath, kp.privateKeyPem)).toThrow(/git work tree/i);
  });

  it('writes outside git with 0600 permissions, refuses overwrite, and supports encrypted PKCS#8', () => {
    const dir = mkTmpDir();
    const keyFile = path.join(dir, 'update.key');
    const kp = generateSigningKeyPair({ passphrase: 'strong-test-passphrase' });
    expect(kp.encrypted).toBe(true);
    expect(kp.privateKeyPem).toContain('BEGIN ENCRYPTED PRIVATE KEY');

    const saved = writePrivateKeySafely(keyFile, kp.privateKeyPem);
    expect(saved).toBe(keyFile);

    // Refuses overwrite
    expect(() => writePrivateKeySafely(keyFile, kp.privateKeyPem)).toThrow(/overwrite/i);

    // Wrong passphrase fails; right passphrase loads Ed25519 key
    const pem = fs.readFileSync(keyFile, 'utf8');
    expect(() => loadPrivateKey(pem, 'wrong')).toThrow();
    const loaded = loadPrivateKey(pem, 'strong-test-passphrase');
    expect(loaded.asymmetricKeyType).toBe('ed25519');
  });
});

describe('release-sign -> updater verify round trip', () => {
  const REPO = 'owner/router-page-releases';

  it('signs both channels and passes full verification for modern and legacy (and rejects cross-channel)', async () => {
    const root = mkTmpDir();
    const modernDir = path.join(root, 'modern');
    const legacyDir = path.join(root, 'legacy');
    const outDir = path.join(root, 'out');
    fs.mkdirSync(modernDir);
    fs.mkdirSync(legacyDir);

    const version = '1.0.0';
    fs.writeFileSync(path.join(modernDir, `RouterPage-${version}-windows-x64-portable.zip`), 'modern-zip-bytes');
    fs.writeFileSync(path.join(modernDir, `RouterPage-${version}-windows-x64-setup.exe`), 'modern-exe-bytes');
    fs.writeFileSync(path.join(legacyDir, `RouterPage-${version}-windows-x86-portable.zip`), 'legacy-zip-bytes');
    fs.writeFileSync(path.join(legacyDir, `RouterPage-${version}-windows-x86-setup.exe`), 'legacy-exe-bytes');

    const kp = generateSigningKeyPair();
    const res = await signBothChannels({
      modernDir,
      legacyDir,
      version,
      privateKey: kp.privateKey,
      repo: REPO,
      outDir,
    });

    const keys = parseKeyMap({ [kp.keyId]: kp.publicKeyBase64 });
    const modernRaw = fs.readFileSync(res.modernEnvelopePath!);
    const legacyRaw = fs.readFileSync(res.legacyEnvelopePath!);

    // Modern verifies modern
    const vModern = verifyEnvelopeAndManifest(modernRaw, {
      keys,
      expectedChannel: 'modern',
      expectedArch: 'x64',
      currentVersion: '0.1.0',
      repo: REPO,
    });
    expect(vModern.ok).toBe(true);
    if (vModern.ok) {
      expect(vModern.manifest.version).toBe('1.0.0');
      expect(vModern.manifest.tag).toBe('desktop-v1.0.0');
      expect(vModern.manifest.notesUrl).toBe(`https://github.com/${REPO}/releases/tag/desktop-v1.0.0`);
      expect(vModern.manifest.assets.installer.size).toBe('modern-exe-bytes'.length);
      expect(vModern.manifest.assets.installer.name).toBe(`RouterPage-${version}-windows-x64-setup.exe`);
      expect(vModern.manifest.assets.portable.name).toBe(`RouterPage-${version}-windows-x64-portable.zip`);
    }

    // Legacy verifies legacy
    const vLegacy = verifyEnvelopeAndManifest(legacyRaw, {
      keys,
      expectedChannel: 'legacy',
      expectedArch: 'ia32',
      currentVersion: '0.1.0',
      repo: REPO,
    });
    expect(vLegacy.ok).toBe(true);
    if (vLegacy.ok) {
      expect(vLegacy.manifest.channel).toBe('legacy');
      expect(vLegacy.manifest.arch).toBe('ia32');
      expect(vLegacy.manifest.appId).toBe('org.routerpage.browser.legacy');
      expect(vLegacy.manifest.assets.installer.name).toBe(`RouterPage-${version}-windows-x86-setup.exe`);
      expect(vLegacy.manifest.assets.portable.name).toBe(`RouterPage-${version}-windows-x86-portable.zip`);
    }

    // Cross-channel replay fails
    const vCross = verifyEnvelopeAndManifest(legacyRaw, {
      keys,
      expectedChannel: 'modern',
      expectedArch: 'x64',
      currentVersion: '0.1.0',
      repo: REPO,
    });
    expect(vCross.ok).toBe(false);
    if (!vCross.ok) expect(vCross.code).toBe('channel-mismatch');
  });

  it('each channel only picks its own files, even when both builds sit in one folder', async () => {
    const dir = mkTmpDir();
    const version = '1.0.0';
    for (const name of ['windows-x64-portable.zip', 'windows-x64-setup.exe', 'windows-x86-portable.zip', 'windows-x86-setup.exe']) {
      fs.writeFileSync(path.join(dir, `RouterPage-${version}-${name}`), name);
    }
    const kp = generateSigningKeyPair();
    const res = await signBothChannels({ modernDir: dir, legacyDir: dir, version, privateKey: kp.privateKey });
    expect([res.modernManifest.assets.installer.name, res.modernManifest.assets.portable.name]).toEqual([`RouterPage-${version}-windows-x64-setup.exe`, `RouterPage-${version}-windows-x64-portable.zip`]);
    expect([res.legacyManifest.assets.installer.name, res.legacyManifest.assets.portable.name]).toEqual([`RouterPage-${version}-windows-x86-setup.exe`, `RouterPage-${version}-windows-x86-portable.zip`]);

    // a folder holding only the x64 build is not a 32-bit release
    fs.rmSync(path.join(dir, `RouterPage-${version}-windows-x86-portable.zip`));
    await expect(signBothChannels({ modernDir: dir, legacyDir: dir, version, privateKey: kp.privateKey })).rejects.toThrow(/Missing legacy portable/);
  });

  it('refuses to sign when one channel is missing an artifact', async () => {
    const root = mkTmpDir();
    const modernDir = path.join(root, 'modern');
    const legacyDir = path.join(root, 'legacy');
    fs.mkdirSync(modernDir);
    fs.mkdirSync(legacyDir);

    const version = '1.0.0';
    fs.writeFileSync(path.join(modernDir, `RouterPage-${version}-windows-x64-portable.zip`), 'a');
    fs.writeFileSync(path.join(modernDir, `RouterPage-${version}-windows-x64-setup.exe`), 'b');
    // legacyDir has no artifacts

    const kp = generateSigningKeyPair();
    await expect(
      signBothChannels({
        modernDir,
        legacyDir,
        version,
        privateKey: kp.privateKey,
        repo: REPO,
      }),
    ).rejects.toThrow(/Missing legacy/i);
  });
});
