/**
 * Unit tests for path containment, symlink rejection, startup cleanup, and state machine concurrency.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, describe, it, expect, vi } from 'vitest';
import {
  cleanupUpdatesDir,
  isPathStrictlyInside,
  verifyContainedFile,
} from '../../src/main/updater/paths.ts';
import {
  UpdaterNetworkError,
  UpdaterStateMachine,
  type UpdaterAdapters,
} from '../../src/main/updater/state-machine.ts';
import { APP_ID_BY_CHANNEL, signingInput } from '../../src/main/updater/verify.ts';

const tmpDirs: string[] = [];
function mkTmpDir(): string {
  const d = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-updater-test-'));
  tmpDirs.push(d);
  return d;
}

afterEach(() => {
  while (tmpDirs.length) {
    fs.rmSync(tmpDirs.pop()!, { recursive: true, force: true });
  }
});

const REPO = 'owner/router-page-releases';

function makeSignedFixtures() {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const installerData = Buffer.from('fake-nsis-installer-payload');
  const portableData = Buffer.from('fake-portable-zip-payload');
  const installerSha = crypto.createHash('sha256').update(installerData).digest('hex');
  const portableSha = crypto.createHash('sha256').update(portableData).digest('hex');

  const manifest = {
    schema: 1,
    appId: APP_ID_BY_CHANNEL.modern,
    channel: 'modern',
    arch: 'x64',
    version: '1.2.0',
    tag: 'desktop-v1.2.0',
    releasedAt: '2026-11-28T12:00:00Z',
    notesUrl: `https://github.com/${REPO}/releases/tag/desktop-v1.2.0`,
    assets: {
      portable: {
        name: 'RouterPage-1.2.0-windows-x64-portable.zip',
        size: portableData.byteLength,
        sha256: portableSha,
      },
      installer: {
        name: 'RouterPage-1.2.0-windows-x64-setup.exe',
        size: installerData.byteLength,
        sha256: installerSha,
      },
    },
  };
  const payloadBytes = Buffer.from(JSON.stringify(manifest), 'utf8');
  const sig = crypto.sign(null, signingInput(payloadBytes), privateKey);
  const envelope = Buffer.from(
    JSON.stringify({
      v: 1,
      keyId: 'k1',
      payload: payloadBytes.toString('base64'),
      sig: sig.toString('base64'),
    }),
    'utf8',
  );
  return { publicKey, privateKey, manifest, envelope, installerData, portableData, installerSha, portableSha };
}

describe('path containment and startup cleanup', () => {
  it('checks lexical path containment strictly (POSIX and Windows)', () => {
    expect(isPathStrictlyInside('/tmp/updates', '/tmp/updates/app.exe', path.posix)).toBe(true);
    expect(isPathStrictlyInside('/tmp/updates', '/tmp/updates', path.posix)).toBe(false);
    expect(isPathStrictlyInside('/tmp/updates', '/tmp/updates-evil/app.exe', path.posix)).toBe(false);
    expect(isPathStrictlyInside('/tmp/updates', '/tmp/updates/../secret.exe', path.posix)).toBe(false);

    expect(isPathStrictlyInside('C:\\Users\\a\\updates', 'C:\\Users\\a\\updates\\app.exe', path.win32)).toBe(true);
    expect(isPathStrictlyInside('C:\\Users\\a\\updates', 'D:\\Users\\a\\updates\\app.exe', path.win32)).toBe(false);
    expect(isPathStrictlyInside('C:\\Users\\a\\updates', 'C:\\Users\\a\\updates\\..\\evil.exe', path.win32)).toBe(false);
  });

  it('verifies a regular contained file and rejects symlinks, escapes, size/hash mismatches', async () => {
    const root = mkTmpDir();
    const updatesDir = path.join(root, 'updates');
    fs.mkdirSync(updatesDir);

    const content = Buffer.from('hello-update-binary');
    const sha256 = crypto.createHash('sha256').update(content).digest('hex');
    const goodName = 'RouterPage-1.2.0-windows-x64-setup.exe';
    fs.writeFileSync(path.join(updatesDir, goodName), content);

    const ok = await verifyContainedFile(updatesDir, goodName, { size: content.byteLength, sha256 });
    expect(ok.ok).toBe(true);

    // Tampered hash
    const badHash = await verifyContainedFile(updatesDir, goodName, { size: content.byteLength, sha256: '0'.repeat(64) });
    expect(badHash).toEqual({ ok: false, reason: 'sha256-mismatch' });

    // Tampered size
    const badSize = await verifyContainedFile(updatesDir, goodName, { size: content.byteLength + 1, sha256 });
    expect(badSize).toEqual({ ok: false, reason: 'size-mismatch' });

    // Unsafe filename traversal
    const badName = await verifyContainedFile(updatesDir, '../outside.exe', { size: content.byteLength, sha256 });
    expect(badName).toEqual({ ok: false, reason: 'unsafe-filename' });

    // Symlink pointing outside updatesDir
    const outside = path.join(root, 'outside.exe');
    fs.writeFileSync(outside, content);
    const linkName = 'RouterPage-1.2.0-symlink.exe';
    fs.symlinkSync(outside, path.join(updatesDir, linkName));
    const sym = await verifyContainedFile(updatesDir, linkName, { size: content.byteLength, sha256 });
    expect(sym).toEqual({ ok: false, reason: 'symlink-rejected' });

    // updatesDir itself is a symlink
    const symDir = path.join(root, 'updates-link');
    fs.symlinkSync(updatesDir, symDir);
    const symDirRes = await verifyContainedFile(symDir, goodName, { size: content.byteLength, sha256 });
    expect(symDirRes).toEqual({ ok: false, reason: 'updates-dir-not-real-directory' });
  });

  it('cleans up .part files, symlinks, and versions <= current while keeping newer versions', async () => {
    const root = mkTmpDir();
    const updatesDir = path.join(root, 'updates');
    fs.mkdirSync(updatesDir);

    fs.writeFileSync(path.join(updatesDir, 'RouterPage-1.2.0-windows-x64-setup.exe.part'), 'partial');
    fs.writeFileSync(path.join(updatesDir, 'RouterPage-0.9.0-windows-x64-setup.exe'), 'old');
    fs.writeFileSync(path.join(updatesDir, 'RouterPage-1.0.0-windows-x64-setup.exe'), 'same');
    fs.writeFileSync(path.join(updatesDir, 'RouterPage-1.1.0-windows-x64-setup.exe'), 'newer');
    fs.symlinkSync(path.join(updatesDir, 'RouterPage-1.1.0-windows-x64-setup.exe'), path.join(updatesDir, 'evil.exe'));

    const res = await cleanupUpdatesDir(updatesDir, '1.0.0');
    expect(res.errors).toEqual([]);
    expect(res.removed.sort()).toEqual([
      'RouterPage-0.9.0-windows-x64-setup.exe',
      'RouterPage-1.0.0-windows-x64-setup.exe',
      'RouterPage-1.2.0-windows-x64-setup.exe.part',
      'evil.exe',
    ]);
    expect(res.kept).toEqual(['RouterPage-1.1.0-windows-x64-setup.exe']);
    expect(fs.existsSync(path.join(updatesDir, 'RouterPage-1.1.0-windows-x64-setup.exe'))).toBe(true);
  });
});

describe('UpdaterStateMachine', () => {
  it('stays disabled when config is disabled', async () => {
    const adapters = makeAdapters();
    const sm = new UpdaterStateMachine({
      config: { enabled: false, reason: 'unconfigured' },
      channel: 'modern',
      arch: 'x64',
      installKind: 'installed',
      currentVersion: '0.1.0',
      adapters,
    });
    expect(sm.getState()).toEqual({ status: 'disabled', reason: 'unconfigured' });
    expect(await sm.checkNow()).toEqual({ status: 'disabled', reason: 'unconfigured' });
    expect(adapters.fetchEnvelope).not.toHaveBeenCalled();
  });

  it('enforces single-flight checkNow and single-flight download, and supports cancel', async () => {
    const fx = makeSignedFixtures();
    let resolveFetch!: (b: Buffer) => void;
    let resolveDl!: (p: string) => void;
    let cachedOk = false;

    const adapters = makeAdapters({
      fetchEnvelope: vi.fn(() => new Promise<Buffer>((r) => (resolveFetch = r))),
      verifyCachedFile: vi.fn(async (fileName) =>
        cachedOk
          ? { ok: true as const, filePath: `/updates/${fileName}`, size: fx.installerData.byteLength, sha256: fx.installerSha }
          : { ok: false as const, reason: 'file-missing' },
      ),
      downloadAsset: vi.fn(async (req) => {
        req.onProgress(5, req.expectedSize);
        return new Promise<string>((resolve, reject) => {
          resolveDl = (p) => {
            cachedOk = true;
            resolve(p);
          };
          req.signal.addEventListener('abort', () => reject(new Error('aborted')));
        });
      }),
    });

    const sm = new UpdaterStateMachine({
      config: { enabled: true, repo: REPO, keys: new Map([['k1', fx.publicKey]]) },
      channel: 'modern',
      arch: 'x64',
      installKind: 'installed',
      currentVersion: '0.1.0',
      adapters,
    });

    // Concurrent checkNow -> single network call
    const p1 = sm.checkNow();
    const p2 = sm.checkNow();
    expect(sm.getState().status).toBe('checking');
    expect(adapters.fetchEnvelope).toHaveBeenCalledTimes(1);
    resolveFetch(fx.envelope);
    const [s1, s2] = await Promise.all([p1, p2]);
    expect(s1.status).toBe('available');
    expect(s2.status).toBe('available');

    // Concurrent download -> single network call, then cancel -> back to available
    const d1 = sm.download();
    const d2 = sm.download();
    expect(sm.getState().status).toBe('downloading');
    await new Promise((r) => setTimeout(r, 0));
    expect(adapters.downloadAsset).toHaveBeenCalledTimes(1);
    sm.cancel();
    expect(sm.getState().status).toBe('available');
    await Promise.all([d1, d2]);

    // Download again to completion
    const d3 = sm.download();
    await new Promise((r) => setTimeout(r, 0));
    resolveDl('/updates/RouterPage-1.2.0-windows-x64-setup.exe');
    const ready = await d3;
    expect(ready.status).toBe('ready');
  });

  it('enforces single-flight apply lock and recovers to error state on spawn failure', async () => {
    const fx = makeSignedFixtures();
    let rejectSpawn!: (e: Error) => void;
    const adapters = makeAdapters({
      fetchEnvelope: vi.fn(async () => fx.envelope),
      verifyCachedFile: vi.fn(async (fileName) => ({
        ok: true as const,
        filePath: `/updates/${fileName}`,
        size: fx.installerData.byteLength,
        sha256: fx.installerSha,
      })),
      spawnInstaller: vi.fn(() => new Promise<void>((_res, rej) => (rejectSpawn = rej))),
    });

    const sm = new UpdaterStateMachine({
      config: { enabled: true, repo: REPO, keys: new Map([['k1', fx.publicKey]]) },
      channel: 'modern',
      arch: 'x64',
      installKind: 'installed',
      currentVersion: '0.1.0',
      adapters,
    });

    // Cached file passes re-verification -> goes straight to ready
    const st = await sm.checkNow();
    expect(st.status).toBe('ready');

    // Two concurrent apply calls -> only one spawnInstaller call
    const a1 = sm.apply();
    const a2 = sm.apply();
    // Wait a tick for verifyCachedFile to resolve and reach spawnInstaller
    await new Promise((r) => setTimeout(r, 10));
    expect(adapters.spawnInstaller).toHaveBeenCalledTimes(1);

    rejectSpawn(new Error('EACCES spawn failed'));
    const [r1] = await Promise.all([a1, a2]);
    expect(r1.status).toBe('error');
    if (r1.status === 'error') {
      expect(r1.code).toBe('apply');
      expect(r1.message).toContain('EACCES');
    }
  });

  it('portable installKind selects zip and reveals in folder after re-verification (apply is no-op)', async () => {
    const fx = makeSignedFixtures();
    const adapters = makeAdapters({
      fetchEnvelope: vi.fn(async () => fx.envelope),
      verifyCachedFile: vi.fn(async (fileName) => ({
        ok: true as const,
        filePath: `/updates/${fileName}`,
        size: fx.portableData.byteLength,
        sha256: fx.portableSha,
      })),
    });

    const sm = new UpdaterStateMachine({
      config: { enabled: true, repo: REPO, keys: new Map([['k1', fx.publicKey]]) },
      channel: 'modern',
      arch: 'x64',
      installKind: 'portable',
      currentVersion: '0.1.0',
      adapters,
    });

    const st = await sm.checkNow();
    expect(st.status).toBe('ready');
    if (st.status === 'ready') expect(st.fileName).toBe(fx.manifest.assets.portable.name);

    // apply() is ignored on portable
    await sm.apply();
    expect(adapters.spawnInstaller).not.toHaveBeenCalled();

    // reveal() re-verifies and calls revealInFolder
    await sm.reveal();
    expect(adapters.revealInFolder).toHaveBeenCalledWith(`/updates/${fx.manifest.assets.portable.name}`);
  });

  it('transitions to error(tls) with canOpenReleases on TLS error', async () => {
    const fx = makeSignedFixtures();
    const adapters = makeAdapters({
      fetchEnvelope: vi.fn(async () => {
        throw new UpdaterNetworkError('tls', 'ERR_CERT_AUTHORITY_INVALID');
      }),
    });
    const sm = new UpdaterStateMachine({
      config: { enabled: true, repo: REPO, keys: new Map([['k1', fx.publicKey]]) },
      channel: 'modern',
      arch: 'x64',
      installKind: 'installed',
      currentVersion: '0.1.0',
      adapters,
    });
    const st = await sm.checkNow();
    expect(st.status).toBe('error');
    if (st.status === 'error') {
      expect(st.code).toBe('tls');
      expect(st.canOpenReleases).toBe(true);
    }
    await sm.openNotes();
    expect(adapters.openExternal).toHaveBeenCalledWith(`https://github.com/${REPO}/releases`);
  });
});

function makeAdapters(overrides: Partial<UpdaterAdapters> = {}): UpdaterAdapters {
  return {
    fetchEnvelope: vi.fn(async () => Buffer.alloc(0)),
    downloadAsset: vi.fn(async () => '/updates/file'),
    verifyCachedFile: vi.fn(async () => ({ ok: false as const, reason: 'file-missing' })),
    spawnInstaller: vi.fn(async () => {}),
    revealInFolder: vi.fn(async () => {}),
    openExternal: vi.fn(async () => {}),
    now: () => '2026-11-28T12:00:00.000Z',
    ...overrides,
  };
}
