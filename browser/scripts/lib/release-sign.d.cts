import type crypto from 'node:crypto';
import type { ChannelId } from '../../src/shared/contract';

export const SIGNING_DOMAIN_PREFIX: string;
export const APP_ID_BY_CHANNEL: Record<ChannelId, string>;
export const ARCH_BY_CHANNEL: Record<ChannelId, 'x64' | 'ia32'>;

export interface GeneratedKeyPair {
  keyId: string;
  publicKey: crypto.KeyObject;
  privateKey: crypto.KeyObject;
  publicKeyBase64: string;
  publicKeyPem: string;
  privateKeyPem: string;
  encrypted: boolean;
}

export interface SignedEnvelope {
  v: 1;
  keyId: string;
  payload: string;
  sig: string;
}

export interface AssetRecord {
  name: string;
  size: number;
  sha256: string;
  path?: string;
}

export interface ReleaseManifest {
  schema: 1;
  appId: string;
  channel: ChannelId;
  arch: 'x64' | 'ia32';
  version: string;
  tag: string;
  releasedAt: string;
  notesUrl?: string;
  assets: {
    portable: { name: string; size: number; sha256: string };
    installer: { name: string; size: number; sha256: string };
  };
}

export function assertStrictSemver(version: string): void;
export function assertValidRepo(repo: string): void;
export function exportPublicKeyBase64(publicKey: crypto.KeyObject): string;
export function deriveKeyId(publicKey: crypto.KeyObject): string;
export function isInsideGitWorkTree(targetPath: string, gitRoot?: string): boolean;
export function generateSigningKeyPair(opts?: { passphrase?: string }): GeneratedKeyPair;
export function writePrivateKeySafely(targetPath: string, privateKeyPem: string, opts?: { gitRoot?: string }): string;
export function loadPrivateKey(pemOrBuffer: string | Buffer, passphrase?: string): crypto.KeyObject;
export function hashFileStream(filePath: string): Promise<{ size: number; sha256: string }>;
export function inspectChannelArtifacts(
  channelDir: string,
  version: string,
  channel: ChannelId,
): Promise<{ portable: Required<AssetRecord>; installer: Required<AssetRecord> }>;
export function buildManifest(opts: {
  channel: ChannelId;
  version: string;
  releasedAt?: string;
  notesUrl?: string;
  portable: AssetRecord;
  installer: AssetRecord;
}): ReleaseManifest;
export function signManifest(manifest: ReleaseManifest, privateKey: crypto.KeyObject, keyId?: string): SignedEnvelope;
export function signBothChannels(opts: {
  modernDir: string;
  legacyDir: string;
  version: string;
  privateKey: crypto.KeyObject;
  keyId?: string;
  repo?: string;
  releasedAt?: string;
  outDir?: string;
}): Promise<{
  keyId: string;
  modernManifest: ReleaseManifest;
  legacyManifest: ReleaseManifest;
  modernEnvelope: SignedEnvelope;
  legacyEnvelope: SignedEnvelope;
  modernAssets: { portable: Required<AssetRecord>; installer: Required<AssetRecord> };
  legacyAssets: { portable: Required<AssetRecord>; installer: Required<AssetRecord> };
  modernEnvelopePath?: string;
  legacyEnvelopePath?: string;
}>;
