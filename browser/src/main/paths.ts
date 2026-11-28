import fs from 'node:fs';
import path from 'node:path';
import type { ChannelId, InstallKind } from '../shared/contract';

/** True if a file can be created inside `dir` (creating `dir` if needed). */
export function isDirWritable(dir: string): boolean {
  try {
    fs.mkdirSync(dir, { recursive: true });
    const probe = path.join(dir, `.write-test-${process.pid}`);
    fs.writeFileSync(probe, '');
    fs.unlinkSync(probe);
    return true;
  } catch {
    return false;
  }
}

/** Per-channel %APPDATA% folder name so Modern and Legacy installed copies never share a Chromium profile. */
export function appDataFolderName(channel: ChannelId = 'modern'): string {
  return channel === 'legacy' ? 'RouterPage-Legacy' : 'RouterPage';
}

/**
 * Profile / userData directory rule:
 *  - Installed (`installKind === 'installed'`): always `%APPDATA%\RouterPage` (Modern) or
 *    `%APPDATA%\RouterPage-Legacy` (Legacy), never inside the installation folder.
 *  - Portable (`installKind === 'portable'`, default): self-contained `<exeDir>\RouterPageData`
 *    when writable, falling back to `%APPDATA%` if the portable folder is read-only.
 * Pure so it can be unit tested.
 */
export function resolveUserDataDir(opts: {
  exeDir: string;
  appDataDir: string;
  installKind?: InstallKind;
  channel?: ChannelId;
  isWritable?: (dir: string) => boolean;
  dirName?: string;
}): string {
  const appDataTarget = path.join(opts.appDataDir, appDataFolderName(opts.channel));
  if (opts.installKind === 'installed') return appDataTarget;
  const name = opts.dirName ?? 'RouterPageData';
  const writable = opts.isWritable ?? isDirWritable;
  const portable = path.join(opts.exeDir, name);
  return writable(portable) ? portable : appDataTarget;
}
