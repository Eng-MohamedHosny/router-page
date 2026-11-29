/**
 * Signed envelope and manifest verification (docs/auto-update-design.md §2).
 * Uses Node's built-in `node:crypto` Ed25519 (works on Node 16 / Electron 22 and Node 24 / Electron 42).
 * Pure: no Electron imports.
 */
import crypto from 'node:crypto';
import type { ChannelId } from '../../shared/contract';
import { compareSemver, parseStrictSemver } from './semver';
import { isValidUpdateRepo, validateNotesUrl } from './url-policy';

export const MAX_ENVELOPE_BYTES = 64 * 1024;
export const MAX_ASSET_BYTES = 200 * 1024 * 1024;
export const SIGNATURE_BYTES = 64;
export const SIGNING_DOMAIN_PREFIX = 'RouterPage-Update-Manifest-v1\n';

export type UpdateArch = 'x64' | 'ia32';

export const APP_ID_BY_CHANNEL: Record<ChannelId, string> = {
  modern: 'org.routerpage.browser',
  legacy: 'org.routerpage.browser.legacy',
};

export interface UpdateAssetInfo {
  readonly name: string;
  readonly size: number;
  readonly sha256: string;
}

export interface VerifiedUpdateManifest {
  readonly schema: 1;
  readonly appId: string;
  readonly channel: ChannelId;
  readonly arch: UpdateArch;
  readonly version: string;
  readonly tag: string;
  readonly releasedAt: string;
  readonly notesUrl?: string;
  readonly assets: {
    readonly portable: UpdateAssetInfo;
    readonly installer: UpdateAssetInfo;
  };
}

export interface VerifyEnvelopeContext {
  readonly keys: ReadonlyMap<string, crypto.KeyObject>;
  readonly expectedChannel: ChannelId;
  readonly expectedArch: UpdateArch;
  readonly currentVersion: string;
  readonly repo: string;
}

export type VerifyRejectCode =
  | 'envelope-size'
  | 'invalid-json'
  | 'invalid-envelope'
  | 'unknown-key'
  | 'invalid-base64'
  | 'invalid-signature-length'
  | 'bad-signature'
  | 'invalid-manifest-json'
  | 'invalid-schema'
  | 'channel-mismatch'
  | 'app-id-mismatch'
  | 'arch-mismatch'
  | 'invalid-version'
  | 'version-not-newer'
  | 'tag-mismatch'
  | 'invalid-released-at'
  | 'invalid-notes-url'
  | 'invalid-assets';

export type VerifyEnvelopeResult =
  | { ok: true; manifest: VerifiedUpdateManifest; keyId: string }
  | { ok: false; code: VerifyRejectCode; reason: string; comparison?: -1 | 0 };

const KEY_ID_RE = /^[A-Za-z0-9._-]{1,64}$/;
const ASSET_NAME_RE = /^[A-Za-z0-9._-]+$/;
/** Desktop releases share the code repo with Android ones; only `desktop-v<semver>` tags are ours. */
export const RELEASE_TAG_PREFIX = 'desktop-v';
const SHA256_RE = /^[0-9a-f]{64}$/;
const STRICT_BASE64_RE = /^(?:[A-Za-z0-9+/]{4})*(?:[A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$/;
const FORBIDDEN_KEYS = new Set(['__proto__', 'constructor', 'prototype']);

const isPlainObject = (v: unknown): v is Record<string, unknown> =>
  typeof v === 'object' && v !== null && !Array.isArray(v);

/** Strict standard base64 decoder: rejects whitespace, non-base64 chars, and non-canonical padding. */
export function decodeBase64Strict(raw: unknown): Buffer | null {
  if (typeof raw !== 'string' || raw.length === 0 || raw.length % 4 !== 0) return null;
  if (!STRICT_BASE64_RE.test(raw)) return null;
  const buf = Buffer.from(raw, 'base64');
  if (buf.toString('base64') !== raw) return null;
  return buf;
}

/**
 * Parse a baked Ed25519 public key from either SPKI PEM or single-line base64 SPKI DER.
 * Throws if the key is malformed or is not an Ed25519 public key.
 */
export function parseEd25519PublicKey(raw: string): crypto.KeyObject {
  if (typeof raw !== 'string' || !raw.trim()) {
    throw new Error('empty public key');
  }
  const trimmed = raw.trim();
  let key: crypto.KeyObject;
  if (trimmed.startsWith('-----BEGIN PUBLIC KEY-----')) {
    key = crypto.createPublicKey({ key: trimmed, format: 'pem', type: 'spki' });
  } else {
    const der = decodeBase64Strict(trimmed);
    if (!der) throw new Error('invalid base64 public key');
    key = crypto.createPublicKey({ key: der, format: 'der', type: 'spki' });
  }
  if (key.type !== 'public' || key.asymmetricKeyType !== 'ed25519') {
    throw new Error(`expected Ed25519 public key, got ${key.type}/${key.asymmetricKeyType ?? 'unknown'}`);
  }
  return key;
}

/**
 * Convert a JSON key map (`{ [keyId]: pubKey }`) into a `Map<string, KeyObject>`.
 * Uses `Object.hasOwn` and rejects prototype-pollution names and non-Ed25519 keys.
 */
export function parseKeyMap(raw: unknown): Map<string, crypto.KeyObject> {
  const out = new Map<string, crypto.KeyObject>();
  if (!isPlainObject(raw)) return out;
  for (const keyId of Object.keys(raw)) {
    if (!Object.hasOwn(raw, keyId)) continue;
    if (FORBIDDEN_KEYS.has(keyId) || !KEY_ID_RE.test(keyId)) {
      throw new Error(`invalid keyId: ${keyId}`);
    }
    const val = raw[keyId];
    if (typeof val !== 'string') {
      throw new Error(`public key for ${keyId} must be a string`);
    }
    out.set(keyId, parseEd25519PublicKey(val));
  }
  return out;
}

/** Build the domain-separated signing input buffer (`"RouterPage-Update-Manifest-v1\n" || payloadBytes`). */
export function signingInput(payloadBytes: Uint8Array): Buffer {
  return Buffer.concat([Buffer.from(SIGNING_DOMAIN_PREFIX, 'utf8'), Buffer.from(payloadBytes)]);
}

function validateAsset(raw: unknown, requiredExt: '.exe' | '.zip'): UpdateAssetInfo | null {
  if (!isPlainObject(raw)) return null;
  const { name, size, sha256 } = raw;
  if (typeof name !== 'string' || !ASSET_NAME_RE.test(name)) return null;
  if (name.includes('..') || !name.endsWith(requiredExt)) return null;
  if (typeof size !== 'number' || !Number.isInteger(size) || size < 1 || size > MAX_ASSET_BYTES) return null;
  if (typeof sha256 !== 'string' || !SHA256_RE.test(sha256)) return null;
  return { name, size, sha256 };
}

/**
 * Verify a raw signed envelope buffer and validate every manifest field against the running build.
 */
export function verifyEnvelopeAndManifest(
  rawBytes: Uint8Array | Buffer,
  ctx: VerifyEnvelopeContext,
): VerifyEnvelopeResult {
  if (!rawBytes || rawBytes.byteLength === 0 || rawBytes.byteLength > MAX_ENVELOPE_BYTES) {
    return { ok: false, code: 'envelope-size', reason: 'envelope is empty or exceeds 64 KB' };
  }

  let envObj: unknown;
  try {
    envObj = JSON.parse(Buffer.from(rawBytes).toString('utf8'));
  } catch {
    return { ok: false, code: 'invalid-json', reason: 'envelope is not valid JSON' };
  }

  if (!isPlainObject(envObj)) {
    return { ok: false, code: 'invalid-envelope', reason: 'envelope must be a JSON object' };
  }
  if (envObj.v !== 1) {
    return { ok: false, code: 'invalid-envelope', reason: 'envelope version v must be 1' };
  }
  const keyId = envObj.keyId;
  if (typeof keyId !== 'string' || !KEY_ID_RE.test(keyId) || FORBIDDEN_KEYS.has(keyId)) {
    return { ok: false, code: 'unknown-key', reason: 'invalid or missing keyId' };
  }
  const pubKey = ctx.keys.get(keyId);
  if (!pubKey) {
    return { ok: false, code: 'unknown-key', reason: `unknown signing key: ${keyId}` };
  }

  const payloadBytes = decodeBase64Strict(envObj.payload);
  if (!payloadBytes || payloadBytes.byteLength === 0 || payloadBytes.byteLength > MAX_ENVELOPE_BYTES) {
    return { ok: false, code: 'invalid-base64', reason: 'payload is not valid base64' };
  }
  const sigBytes = decodeBase64Strict(envObj.sig);
  if (!sigBytes) {
    return { ok: false, code: 'invalid-base64', reason: 'sig is not valid base64' };
  }
  if (sigBytes.byteLength !== SIGNATURE_BYTES) {
    return { ok: false, code: 'invalid-signature-length', reason: `signature must be ${SIGNATURE_BYTES} bytes` };
  }

  let verified = false;
  try {
    verified = crypto.verify(null, signingInput(payloadBytes), pubKey, sigBytes);
  } catch {
    verified = false;
  }
  if (!verified) {
    return { ok: false, code: 'bad-signature', reason: 'Ed25519 signature verification failed' };
  }

  let manifestObj: unknown;
  try {
    manifestObj = JSON.parse(payloadBytes.toString('utf8'));
  } catch {
    return { ok: false, code: 'invalid-manifest-json', reason: 'payload is not valid JSON' };
  }
  if (!isPlainObject(manifestObj)) {
    return { ok: false, code: 'invalid-manifest-json', reason: 'manifest must be a JSON object' };
  }

  if (manifestObj.schema !== 1) {
    return { ok: false, code: 'invalid-schema', reason: 'manifest schema must be 1' };
  }

  if (manifestObj.channel !== ctx.expectedChannel) {
    return { ok: false, code: 'channel-mismatch', reason: `channel mismatch: expected ${ctx.expectedChannel}` };
  }

  const expectedAppId = APP_ID_BY_CHANNEL[ctx.expectedChannel];
  if (manifestObj.appId !== expectedAppId) {
    return { ok: false, code: 'app-id-mismatch', reason: `appId mismatch: expected ${expectedAppId}` };
  }

  if (manifestObj.arch !== ctx.expectedArch) {
    return { ok: false, code: 'arch-mismatch', reason: `arch mismatch: expected ${ctx.expectedArch}` };
  }

  const manifestSemver = parseStrictSemver(manifestObj.version);
  if (!manifestSemver) {
    return { ok: false, code: 'invalid-version', reason: 'manifest version must be strict MAJOR.MINOR.PATCH' };
  }
  const currentSemver = parseStrictSemver(ctx.currentVersion);
  if (!currentSemver) {
    return { ok: false, code: 'invalid-version', reason: 'current app version is not strict MAJOR.MINOR.PATCH' };
  }

  if (manifestObj.tag !== `${RELEASE_TAG_PREFIX}${manifestSemver.raw}`) {
    return { ok: false, code: 'tag-mismatch', reason: `tag must equal ${RELEASE_TAG_PREFIX}${manifestSemver.raw}` };
  }

  if (
    typeof manifestObj.releasedAt !== 'string' ||
    manifestObj.releasedAt.length === 0 ||
    manifestObj.releasedAt.length > 64 ||
    Number.isNaN(Date.parse(manifestObj.releasedAt))
  ) {
    return { ok: false, code: 'invalid-released-at', reason: 'releasedAt must be a valid timestamp' };
  }

  let notesUrl: string | undefined;
  if (manifestObj.notesUrl !== undefined) {
    if (!isValidUpdateRepo(ctx.repo)) {
      return { ok: false, code: 'invalid-notes-url', reason: 'update repo is invalid' };
    }
    const notesCheck = validateNotesUrl(manifestObj.notesUrl, ctx.repo);
    if (!notesCheck.ok) {
      return { ok: false, code: 'invalid-notes-url', reason: `invalid notesUrl: ${notesCheck.reason}` };
    }
    notesUrl = notesCheck.url.toString();
  }

  if (!isPlainObject(manifestObj.assets)) {
    return { ok: false, code: 'invalid-assets', reason: 'assets object is missing' };
  }
  const portable = validateAsset(manifestObj.assets.portable, '.zip');
  const installer = validateAsset(manifestObj.assets.installer, '.exe');
  if (!portable || !installer) {
    return { ok: false, code: 'invalid-assets', reason: 'assets.portable (.zip) and assets.installer (.exe) are required and must be valid' };
  }

  // Strictly greater than the running app version (checked after full structural validation).
  const cmp = compareSemver(manifestSemver, currentSemver);
  if (cmp <= 0) {
    const comparison: -1 | 0 = cmp === 0 ? 0 : -1;
    return {
      ok: false,
      code: 'version-not-newer',
      reason: comparison === 0 ? 'already on latest version' : 'manifest version is older than current version',
      comparison,
    };
  }

  const manifest: VerifiedUpdateManifest = {
    schema: 1,
    appId: expectedAppId,
    channel: ctx.expectedChannel,
    arch: ctx.expectedArch,
    version: manifestSemver.raw,
    tag: `${RELEASE_TAG_PREFIX}${manifestSemver.raw}`,
    releasedAt: manifestObj.releasedAt,
    ...(notesUrl ? { notesUrl } : {}),
    assets: { portable, installer },
  };

  return { ok: true, manifest, keyId };
}
