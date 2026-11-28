/**
 * Runtime detection of whether this copy of Router Page is a portable zip or an NSIS installation.
 *
 * The NSIS installer writes `<exeDir>/resources/install-kind` containing `installed` during
 * `customInstall` (see `packaging/installer.nsh`). The portable zip never contains this marker.
 *
 * Used for:
 *  - userData location (portable stays self-contained next to the exe; installed uses %APPDATA%),
 *  - self-test log location (installed writes into userData to keep the install directory clean),
 *  - About / Diagnostics / Copy report readout, and
 *  - future auto-updater behaviour.
 */
import fs from 'node:fs';
import path from 'node:path';
import type { InstallKind } from '../shared/contract';

export type { InstallKind };

/** Relative path under `<exeDir>` written by the Windows NSIS installer. */
export const INSTALL_KIND_MARKER = path.join('resources', 'install-kind');

export interface DetectInstallKindInput {
  /** Directory containing the executable (`path.dirname(app.getPath('exe'))`). */
  exeDir: string;
  /** `app.isPackaged` — marker files are only read for packaged builds. */
  isPackaged: boolean;
  /** Environment variables; `ROUTERPAGE_INSTALL_KIND` is honoured when unpackaged or explicitly allowed. */
  env?: Record<string, string | undefined>;
  /** Allow `ROUTERPAGE_INSTALL_KIND` even if `isPackaged` is true (tests only). */
  allowEnvOverride?: boolean;
  /** File reader override for unit tests; returns UTF-8 text or `null` if absent/unreadable. */
  readFile?: (filePath: string) => string | null;
}

export function parseInstallKind(value: string | null | undefined): InstallKind | undefined {
  const normalized = value?.trim().toLowerCase();
  return normalized === 'installed' || normalized === 'portable' ? normalized : undefined;
}

function readMarkerFile(filePath: string): string | null {
  try {
    return fs.readFileSync(filePath, 'utf8');
  } catch {
    return null;
  }
}

export function detectInstallKind(input: DetectInstallKindInput): InstallKind {
  if (!input.isPackaged || input.allowEnvOverride) {
    const fromEnv = parseInstallKind(input.env?.ROUTERPAGE_INSTALL_KIND);
    if (fromEnv) return fromEnv;
  }
  if (input.isPackaged) {
    const reader = input.readFile ?? readMarkerFile;
    const fromMarker = parseInstallKind(reader(path.join(input.exeDir, INSTALL_KIND_MARKER)));
    if (fromMarker) return fromMarker;
  }
  return 'portable';
}
