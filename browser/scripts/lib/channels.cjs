// Shared helpers for the channel scripts. CommonJS on purpose: it is loaded by ESM scripts
// (scripts/*.mjs, esbuild.mjs), by Playwright's CJS test loader and by TypeScript tests alike.
'use strict';
const { existsSync, readFileSync } = require('node:fs');
const path = require('node:path');

const appDir = path.resolve(__dirname, '..', '..');
const channels = JSON.parse(readFileSync(path.join(appDir, 'channels', 'channels.json'), 'utf8'));
delete channels.$comment;

function channelOf(id) {
  const ch = channels[id];
  if (!ch) throw new Error(`unknown channel "${id}" (expected: ${Object.keys(channels).join(', ')})`);
  return ch;
}

/** dist/<channel>: the bundled app (has its own package.json, so `electron dist/<channel>` runs it). */
const distDir = (id) => path.join(appDir, 'dist', id);
/** Where electron-builder writes the channel's artifacts (ROUTERPAGE_RELEASE_DIR overrides the root, e.g. when a previous build is locked). */
const releaseDir = (id) => path.join(process.env.ROUTERPAGE_RELEASE_DIR || path.join(appDir, 'release'), id);
/** The npm package directory that holds this channel's `electron` package. */
const electronPackageDir = (id) => path.join(appDir, channelOf(id).electronPackageDir, 'node_modules', 'electron');
/** Directory with the unpacked Electron runtime of the channel (electron.exe etc.). */
const electronDistDir = (id) => path.join(electronPackageDir(id), 'dist');

/** Absolute path of the channel's Electron executable, or undefined when it is not installed yet. */
function electronBinary(id) {
  const pkg = electronPackageDir(id);
  const pathFile = path.join(pkg, 'path.txt');
  if (!existsSync(pathFile)) return undefined;
  const exe = path.join(pkg, 'dist', readFileSync(pathFile, 'utf8').trim());
  return existsSync(exe) ? exe : undefined;
}

function installedElectronVersion(id) {
  try {
    return readFileSync(path.join(electronDistDir(id), 'version'), 'utf8').replace(/^v/, '').trim();
  } catch {
    return undefined;
  }
}

module.exports = { appDir, channels, channelOf, distDir, releaseDir, electronPackageDir, electronDistDir, electronBinary, installedElectronVersion };
