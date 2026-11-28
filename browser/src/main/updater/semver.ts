/**
 * Strict MAJOR.MINOR.PATCH semantic version parsing and comparison.
 * No leading "v", no prerelease suffixes, no build metadata, no leading zeros.
 * Pure: no Electron imports.
 */

export interface StrictSemver {
  readonly major: number;
  readonly minor: number;
  readonly patch: number;
  readonly raw: string;
}

const STRICT_SEMVER_RE = /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/;

export function parseStrictSemver(raw: unknown): StrictSemver | null {
  if (typeof raw !== 'string') return null;
  const m = STRICT_SEMVER_RE.exec(raw);
  if (!m) return null;
  const major = Number(m[1]);
  const minor = Number(m[2]);
  const patch = Number(m[3]);
  if (!Number.isSafeInteger(major) || !Number.isSafeInteger(minor) || !Number.isSafeInteger(patch)) {
    return null;
  }
  return { major, minor, patch, raw };
}

export function compareSemver(a: StrictSemver, b: StrictSemver): -1 | 0 | 1 {
  if (a.major !== b.major) return a.major < b.major ? -1 : 1;
  if (a.minor !== b.minor) return a.minor < b.minor ? -1 : 1;
  if (a.patch !== b.patch) return a.patch < b.patch ? -1 : 1;
  return 0;
}

/** True iff both strings are valid strict MAJOR.MINOR.PATCH versions and candidate > current. */
export function isStrictlyGreaterVersion(candidate: string, current: string): boolean {
  const a = parseStrictSemver(candidate);
  const b = parseStrictSemver(current);
  if (!a || !b) return false;
  return compareSemver(a, b) === 1;
}
