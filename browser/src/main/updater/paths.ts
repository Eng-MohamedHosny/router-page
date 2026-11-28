/**
 * Path containment, pre-apply/reveal file re-verification, and startup cleanup
 * (docs/auto-update-design.md §4).
 * Pure Node.js: no Electron imports.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { compareSemver, parseStrictSemver } from './semver';

const SAFE_FILENAME_RE = /^[A-Za-z0-9._-]+$/;
const VERSION_IN_ASSET_RE = /^RouterPage-(\d+\.\d+\.\d+)-/;

export function isSafeAssetFileName(name: unknown): name is string {
  return typeof name === 'string' && SAFE_FILENAME_RE.test(name) && !name.includes('..');
}

/**
 * Pure lexical containment check: returns true iff `candidate` is strictly inside `baseDir`
 * (neither equal to `baseDir` nor escaping via `..` or a different drive).
 */
export function isPathStrictlyInside(baseDir: string, candidate: string, pathApi: typeof path = path): boolean {
  const resolvedBase = pathApi.resolve(baseDir);
  const resolvedCandidate = pathApi.resolve(candidate);
  const rel = pathApi.relative(resolvedBase, resolvedCandidate);
  if (!rel || rel === '.' || rel === '..') return false;
  if (rel.startsWith(`..${pathApi.sep}`) || pathApi.isAbsolute(rel)) return false;
  return true;
}

export type FileVerifyResult =
  | { ok: true; filePath: string; size: number; sha256: string }
  | { ok: false; reason: string };

/**
 * Re-verify a downloaded file before reuse, apply, or reveal:
 *  1. `fileName` is a safe single path segment (no separators, no `..`).
 *  2. `updatesDir` itself is a real directory (not a symlink).
 *  3. `lstat` on the target shows a regular file (no symlink / reparse point).
 *  4. `realpath(target)` is strictly inside `realpath(updatesDir)` (direct child).
 *  5. Streamed byte count and SHA-256 match the verified manifest in memory.
 */
export async function verifyContainedFile(
  updatesDir: string,
  fileName: string,
  expected: { size: number; sha256: string },
): Promise<FileVerifyResult> {
  if (!isSafeAssetFileName(fileName)) {
    return { ok: false, reason: 'unsafe-filename' };
  }

  let dirStat: fs.Stats;
  try {
    dirStat = await fs.promises.lstat(updatesDir);
  } catch {
    return { ok: false, reason: 'updates-dir-missing' };
  }
  if (dirStat.isSymbolicLink() || !dirStat.isDirectory()) {
    return { ok: false, reason: 'updates-dir-not-real-directory' };
  }

  const candidatePath = path.join(updatesDir, fileName);
  if (!isPathStrictlyInside(updatesDir, candidatePath)) {
    return { ok: false, reason: 'path-escapes-updates-dir' };
  }

  let fileStat: fs.Stats;
  try {
    fileStat = await fs.promises.lstat(candidatePath);
  } catch {
    return { ok: false, reason: 'file-missing' };
  }
  if (fileStat.isSymbolicLink()) {
    return { ok: false, reason: 'symlink-rejected' };
  }
  if (!fileStat.isFile()) {
    return { ok: false, reason: 'not-a-regular-file' };
  }
  if (fileStat.size !== expected.size) {
    return { ok: false, reason: 'size-mismatch' };
  }

  let realBase: string;
  let realTarget: string;
  try {
    realBase = await fs.promises.realpath(updatesDir);
    realTarget = await fs.promises.realpath(candidatePath);
  } catch {
    return { ok: false, reason: 'realpath-failed' };
  }

  if (!isPathStrictlyInside(realBase, realTarget) || path.dirname(realTarget) !== realBase) {
    return { ok: false, reason: 'realpath-escapes-updates-dir' };
  }

  let computed: { size: number; sha256: string };
  try {
    computed = await hashFile(realTarget);
  } catch {
    return { ok: false, reason: 'read-failed' };
  }

  if (computed.size !== expected.size) {
    return { ok: false, reason: 'size-mismatch' };
  }
  if (computed.sha256 !== expected.sha256) {
    return { ok: false, reason: 'sha256-mismatch' };
  }

  return { ok: true, filePath: realTarget, size: computed.size, sha256: computed.sha256 };
}

export async function hashFile(filePath: string): Promise<{ size: number; sha256: string }> {
  return new Promise((resolve, reject) => {
    const hash = crypto.createHash('sha256');
    let size = 0;
    const stream = fs.createReadStream(filePath);
    stream.on('data', (chunk) => {
      const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
      size += buf.byteLength;
      hash.update(buf);
    });
    stream.on('error', reject);
    stream.on('end', () => resolve({ size, sha256: hash.digest('hex') }));
  });
}

/** Extract a strict semver from a cached update filename like `RouterPage-1.2.3-modern-x64-setup.exe`. */
export function extractVersionFromAssetName(fileName: string): string | null {
  const m = VERSION_IN_ASSET_RE.exec(fileName);
  return m?.[1] ?? null;
}

export interface CleanupSummary {
  removed: string[];
  kept: string[];
  errors: string[];
}

/**
 * Startup cleanup (docs/auto-update-design.md §4):
 * Deletes `.part` files, symlinks, and cached files for versions at or below `currentVersion`.
 */
export async function cleanupUpdatesDir(updatesDir: string, currentVersion: string): Promise<CleanupSummary> {
  const summary: CleanupSummary = { removed: [], kept: [], errors: [] };
  const current = parseStrictSemver(currentVersion);

  let dirStat: fs.Stats;
  try {
    dirStat = await fs.promises.lstat(updatesDir);
  } catch {
    return summary;
  }
  if (dirStat.isSymbolicLink() || !dirStat.isDirectory()) {
    return summary;
  }

  let entries: string[];
  try {
    entries = await fs.promises.readdir(updatesDir);
  } catch (e) {
    summary.errors.push((e as Error).message);
    return summary;
  }

  for (const name of entries) {
    const full = path.join(updatesDir, name);
    let st: fs.Stats;
    try {
      st = await fs.promises.lstat(full);
    } catch {
      continue;
    }

    let shouldDelete = false;
    if (st.isSymbolicLink()) {
      shouldDelete = true;
    } else if (st.isFile()) {
      if (name.endsWith('.part')) {
        shouldDelete = true;
      } else if (current) {
        const fileVerStr = extractVersionFromAssetName(name);
        const fileVer = fileVerStr ? parseStrictSemver(fileVerStr) : null;
        if (fileVer && compareSemver(fileVer, current) <= 0) {
          shouldDelete = true;
        }
      }
    }

    if (shouldDelete) {
      try {
        await fs.promises.unlink(full);
        summary.removed.push(name);
      } catch (e) {
        summary.errors.push(`${name}: ${(e as Error).message}`);
      }
    } else {
      summary.kept.push(name);
    }
  }

  return summary;
}
