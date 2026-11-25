import fs from 'node:fs';
import path from 'node:path';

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

/**
 * Portable userData rule (plan section 11 #6): next to the exe when that folder is
 * writable, otherwise %APPDATA%. Pure so it can be unit tested.
 */
export function resolveUserDataDir(opts: {
  exeDir: string;
  appDataDir: string;
  isWritable?: (dir: string) => boolean;
  dirName?: string;
}): string {
  const name = opts.dirName ?? 'RouterPageData';
  const writable = opts.isWritable ?? isDirWritable;
  const portable = path.join(opts.exeDir, name);
  return writable(portable) ? portable : path.join(opts.appDataDir, 'RouterPage');
}
