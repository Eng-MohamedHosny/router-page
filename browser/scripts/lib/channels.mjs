// Shared helpers for the channel scripts. Plain ESM, runs on the system Node.
import { createRequire } from 'node:module';
import { existsSync, readFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const appDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
const require = createRequire(import.meta.url);
export const channels = JSON.parse(readFileSync(path.join(appDir, 'channels', 'channels.json'), 'utf8'));
delete channels.$comment;

export function channelOf(id) {
  const ch = channels[id];
  if (!ch) throw new Error(`unknown channel "${id}" (expected: ${Object.keys(channels).join(', ')})`);
  return ch;
}

/** dist/<channel>: the bundled app (has its own package.json, so `electron dist/<channel>` runs it). */
export const distDir = (id) => path.join(appDir, 'dist', id);
/** Where electron-builder writes the channel's artifacts. */
export const releaseDir = (id) => path.join(appDir, 'release', id);
/** The npm package directory that holds this channel's `electron` package. */
export const electronPackageDir = (id) => path.join(appDir, channelOf(id).electronPackageDir, 'node_modules', 'electron');
/** Directory with the unpacked Electron runtime of the channel (electron.exe etc.). */
export const electronDistDir = (id) => path.join(electronPackageDir(id), 'dist');

/** Absolute path of the channel's Electron executable, or undefined when it is not installed yet. */
export function electronBinary(id) {
  const pkg = electronPackageDir(id);
  const pathFile = path.join(pkg, 'path.txt');
  if (!existsSync(pathFile)) return undefined;
  const exe = path.join(pkg, 'dist', readFileSync(pathFile, 'utf8').trim());
  return existsSync(exe) ? exe : undefined;
}

export function installedElectronVersion(id) {
  try {
    return readFileSync(path.join(electronDistDir(id), 'version'), 'utf8').replace(/^v/, '').trim();
  } catch {
    return undefined;
  }
}

export { require };
