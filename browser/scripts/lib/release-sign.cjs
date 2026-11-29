// Shared signing and key-generation helpers for scripts/release-keygen.mjs and
// scripts/release-sign.mjs (and unit-tested in test/unit/updater-sign-roundtrip.test.ts).
'use strict';
const crypto = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');

/** Tag of a desktop release in the code repo, e.g. `desktop-v0.1.1` (Android uses `android-v...`). */
const DESKTOP_TAG_PREFIX = 'desktop-v';

const SIGNING_DOMAIN_PREFIX = 'RouterPage-Update-Manifest-v1\n';

const APP_ID_BY_CHANNEL = {
  modern: 'org.routerpage.browser',
  legacy: 'org.routerpage.browser.legacy',
};

const ARCH_BY_CHANNEL = {
  modern: 'x64',
  legacy: 'ia32',
};

/** The arch as artifact file names spell it (the manifest's `arch` field stays "ia32"). */
const FILE_ARCH_BY_CHANNEL = {
  modern: 'x64',
  legacy: 'x86',
};

const STRICT_SEMVER_RE = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;
const REPO_RE = /^[A-Za-z0-9._-]+\/[A-Za-z0-9._-]+$/;

function assertStrictSemver(version) {
  if (typeof version !== 'string' || !STRICT_SEMVER_RE.test(version)) {
    throw new Error(`Invalid version "${version}": must be strict MAJOR.MINOR.PATCH with no prerelease`);
  }
}

function assertValidRepo(repo) {
  if (typeof repo !== 'string' || !REPO_RE.test(repo)) {
    throw new Error(`Invalid repo "${repo}": must be "<owner>/<repo>"`);
  }
  const [owner, name] = repo.split('/');
  if (owner === '.' || owner === '..' || name === '.' || name === '..') {
    throw new Error(`Invalid repo "${repo}": path segments not allowed`);
  }
}

function exportPublicKeyBase64(publicKey) {
  const spkiDer = publicKey.export({ type: 'spki', format: 'der' });
  return Buffer.from(spkiDer).toString('base64');
}

function deriveKeyId(publicKey) {
  const spkiDer = publicKey.export({ type: 'spki', format: 'der' });
  const fp = crypto.createHash('sha256').update(spkiDer).digest('hex').slice(0, 16);
  return `rp-${fp}`;
}

/**
 * Resolve the deepest existing ancestor of `targetPath` via `realpathSync` so symlinked
 * paths pointing into a git work tree cannot bypass the check.
 */
function resolveRealPathBestEffort(targetPath) {
  const abs = path.resolve(targetPath);
  const parts = [];
  let cur = abs;
  while (true) {
    if (fs.existsSync(cur)) {
      const real = fs.realpathSync(cur);
      return parts.length ? path.join(real, ...parts.reverse()) : real;
    }
    const parent = path.dirname(cur);
    if (parent === cur) return abs;
    parts.push(path.basename(cur));
    cur = parent;
  }
}

/**
 * True if `targetPath` sits inside a git working tree (either under `gitRoot`, or any ancestor
 * containing a `.git` file/directory).
 */
function isInsideGitWorkTree(targetPath, gitRoot) {
  const resolved = resolveRealPathBestEffort(targetPath);
  if (gitRoot) {
    const realRoot = resolveRealPathBestEffort(gitRoot);
    const rel = path.relative(realRoot, resolved);
    if (rel === '' || (!rel.startsWith(`..${path.sep}`) && rel !== '..' && !path.isAbsolute(rel))) {
      return true;
    }
  }
  let dir = path.dirname(resolved);
  while (true) {
    if (fs.existsSync(path.join(dir, '.git'))) return true;
    const parent = path.dirname(dir);
    if (parent === dir) return false;
    dir = parent;
  }
}

function generateSigningKeyPair(opts = {}) {
  const { publicKey, privateKey } = crypto.generateKeyPairSync('ed25519');
  const passphrase = typeof opts.passphrase === 'string' && opts.passphrase.length > 0 ? opts.passphrase : undefined;
  const privateKeyPem = passphrase
    ? privateKey.export({ type: 'pkcs8', format: 'pem', cipher: 'aes-256-cbc', passphrase })
    : privateKey.export({ type: 'pkcs8', format: 'pem' });
  const publicKeyPem = publicKey.export({ type: 'spki', format: 'pem' });
  const publicKeyBase64 = exportPublicKeyBase64(publicKey);
  const keyId = deriveKeyId(publicKey);
  return {
    keyId,
    publicKey,
    privateKey,
    publicKeyBase64,
    publicKeyPem: String(publicKeyPem),
    privateKeyPem: String(privateKeyPem),
    encrypted: Boolean(passphrase),
  };
}

function writePrivateKeySafely(targetPath, privateKeyPem, opts = {}) {
  if (!targetPath || typeof targetPath !== 'string') {
    throw new Error('Target key path is required');
  }
  if (isInsideGitWorkTree(targetPath, opts.gitRoot)) {
    throw new Error(`Refusing to write private signing key inside a git work tree: ${targetPath}`);
  }
  const abs = path.resolve(targetPath);
  fs.mkdirSync(path.dirname(abs), { recursive: true });
  try {
    fs.writeFileSync(abs, privateKeyPem, { flag: 'wx', mode: 0o600 });
  } catch (err) {
    if (err && err.code === 'EEXIST') {
      throw new Error(`Refusing to overwrite existing key file: ${abs}`);
    }
    throw err;
  }
  return abs;
}

function loadPrivateKey(pemOrBuffer, passphrase) {
  const key = crypto.createPrivateKey({
    key: pemOrBuffer,
    format: 'pem',
    ...(passphrase ? { passphrase } : {}),
  });
  if (key.type !== 'private' || key.asymmetricKeyType !== 'ed25519') {
    throw new Error(`Expected Ed25519 private key, got ${key.type}/${key.asymmetricKeyType || 'unknown'}`);
  }
  return key;
}

function hashFileStream(filePath) {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    let size = 0;
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => {
      size += chunk.byteLength;
      hash.update(chunk);
    });
    stream.on('error', reject);
    stream.on('end', () => resolve({ size, sha256: hash.digest('hex') }));
  });
}

async function inspectChannelArtifacts(channelDir, version, channel) {
  assertStrictSemver(version);
  const fileArch = FILE_ARCH_BY_CHANNEL[channel];
  if (!fileArch) throw new Error(`Unknown channel: ${channel}`);
  if (!channelDir || !fs.existsSync(channelDir)) {
    throw new Error(`Missing release directory for ${channel}: ${channelDir}`);
  }

  const portableName = `RouterPage-${version}-windows-${fileArch}-portable.zip`;
  const installerName = `RouterPage-${version}-windows-${fileArch}-setup.exe`;
  const portablePath = path.join(channelDir, portableName);
  const installerPath = path.join(channelDir, installerName);

  if (!fs.existsSync(portablePath)) {
    throw new Error(`Missing ${channel} portable artifact: ${portablePath}`);
  }
  if (!fs.existsSync(installerPath)) {
    throw new Error(`Missing ${channel} installer artifact: ${installerPath}`);
  }

  const [portableHash, installerHash] = await Promise.all([
    hashFileStream(portablePath),
    hashFileStream(installerPath),
  ]);

  return {
    portable: { name: portableName, size: portableHash.size, sha256: portableHash.sha256, path: portablePath },
    installer: { name: installerName, size: installerHash.size, sha256: installerHash.sha256, path: installerPath },
  };
}

function buildManifest({ channel, version, releasedAt, notesUrl, portable, installer, tagPrefix = DESKTOP_TAG_PREFIX }) {
  assertStrictSemver(version);
  const appId = APP_ID_BY_CHANNEL[channel];
  const arch = ARCH_BY_CHANNEL[channel];
  if (!appId || !arch) throw new Error(`Unknown channel: ${channel}`);
  const manifest = {
    schema: 1,
    appId,
    channel,
    arch,
    version,
    tag: `${tagPrefix}${version}`,
    releasedAt: releasedAt || new Date().toISOString(),
    ...(notesUrl ? { notesUrl } : {}),
    assets: {
      portable: { name: portable.name, size: portable.size, sha256: portable.sha256 },
      installer: { name: installer.name, size: installer.size, sha256: installer.sha256 },
    },
  };
  return manifest;
}

function signManifest(manifest, privateKey, keyId) {
  const pub = crypto.createPublicKey(privateKey);
  const resolvedKeyId = keyId || deriveKeyId(pub);
  const payloadBytes = Buffer.from(JSON.stringify(manifest), 'utf8');
  const signingInput = Buffer.concat([Buffer.from(SIGNING_DOMAIN_PREFIX, 'utf8'), payloadBytes]);
  const sig = crypto.sign(null, signingInput, privateKey);
  return {
    v: 1,
    keyId: resolvedKeyId,
    payload: payloadBytes.toString('base64'),
    sig: sig.toString('base64'),
  };
}

/**
 * Inspect BOTH modern and legacy release outputs and sign BOTH channel envelopes.
 * Refuses to emit only one channel (docs/auto-update-design.md §1).
 */
async function signBothChannels(opts) {
  const { modernDir, legacyDir, version, privateKey, keyId, repo, releasedAt, outDir } = opts;
  // 'desktop-v' for the code repo (0.1.1+ clients); plain 'v' only for the bridge copy that 0.1.0 clients read
  const tagPrefix = opts.tagPrefix ?? DESKTOP_TAG_PREFIX;
  if (tagPrefix !== DESKTOP_TAG_PREFIX && tagPrefix !== 'v') throw new Error(`Unsupported tag prefix: ${tagPrefix}`);
  assertStrictSemver(version);
  if (!modernDir || !legacyDir) {
    throw new Error('Both modernDir and legacyDir are required (refusing to emit only one channel)');
  }
  let notesUrl;
  if (repo) {
    assertValidRepo(repo);
    notesUrl = `https://github.com/${repo}/releases/tag/${tagPrefix}${version}`;
  }
  const timestamp = releasedAt || new Date().toISOString();

  const [modernAssets, legacyAssets] = await Promise.all([
    inspectChannelArtifacts(modernDir, version, 'modern'),
    inspectChannelArtifacts(legacyDir, version, 'legacy'),
  ]);

  const modernManifest = buildManifest({
    channel: 'modern',
    version,
    releasedAt: timestamp,
    notesUrl,
    tagPrefix,
    portable: modernAssets.portable,
    installer: modernAssets.installer,
  });
  const legacyManifest = buildManifest({
    channel: 'legacy',
    version,
    releasedAt: timestamp,
    notesUrl,
    tagPrefix,
    portable: legacyAssets.portable,
    installer: legacyAssets.installer,
  });

  const modernEnvelope = signManifest(modernManifest, privateKey, keyId);
  const legacyEnvelope = signManifest(legacyManifest, privateKey, keyId);

  let modernEnvelopePath;
  let legacyEnvelopePath;
  if (outDir) {
    fs.mkdirSync(outDir, { recursive: true });
    modernEnvelopePath = path.join(outDir, 'latest-modern.json');
    legacyEnvelopePath = path.join(outDir, 'latest-legacy.json');
    fs.writeFileSync(modernEnvelopePath, JSON.stringify(modernEnvelope, null, 2) + '\n', 'utf8');
    fs.writeFileSync(legacyEnvelopePath, JSON.stringify(legacyEnvelope, null, 2) + '\n', 'utf8');
  }

  return {
    keyId: modernEnvelope.keyId,
    modernManifest,
    legacyManifest,
    modernEnvelope,
    legacyEnvelope,
    modernAssets,
    legacyAssets,
    modernEnvelopePath,
    legacyEnvelopePath,
  };
}

module.exports = {
  DESKTOP_TAG_PREFIX,
  SIGNING_DOMAIN_PREFIX,
  APP_ID_BY_CHANNEL,
  ARCH_BY_CHANNEL,
  assertStrictSemver,
  assertValidRepo,
  exportPublicKeyBase64,
  deriveKeyId,
  isInsideGitWorkTree,
  generateSigningKeyPair,
  writePrivateKeySafely,
  loadPrivateKey,
  hashFileStream,
  inspectChannelArtifacts,
  buildManifest,
  signManifest,
  signBothChannels,
};
