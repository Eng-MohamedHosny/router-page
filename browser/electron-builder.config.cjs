// electron-builder configuration for both channels (platform plan section 3).
//   ROUTERPAGE_DIST_CHANNEL=modern|legacy node node_modules/electron-builder/cli.js --config electron-builder.config.cjs --win zip nsis --x64|--ia32
// (normally via `npm run dist:modern` / `npm run dist:legacy`).
//
// Produces BOTH a portable .zip and an assisted Windows NSIS installer .exe per channel.
// Modern (x64) and Legacy (ia32, Win7 SP1+; "32-bit" to users) use distinct appId, productName, install directory,
// shortcuts and uninstall registry keys so both can be installed side by side without clobbering
// each other.
//
// The app directory is dist/<channel> (esbuild output + its own package.json with NO dependencies:
// every library is bundled, so "production dependencies only" is none). The Electron runtime comes from
// the channel's own installed package (electronDist), so nothing is downloaded at packaging time and
// the version/arch are exactly the pinned ones.
'use strict';
const path = require('node:path');
const { channelOf, electronDistDir, releaseDir } = require('./scripts/lib/channels.cjs');

const id = process.env.ROUTERPAGE_DIST_CHANNEL || 'modern';
const ch = channelOf(id);
const isLegacy = id === 'legacy';
// What users see. The channel id stays "legacy" in code, folders and the update feed, but users read
// "Legacy" as "an old version of the app", so the Windows 7 build is the "32-bit" one everywhere visible.
const productName = isLegacy ? 'Router Page (32-bit)' : 'Router Page';
// the arch as it appears in file names (electron-builder's ${arch} would say "ia32")
const fileArch = isLegacy ? 'x86' : 'x64';
const iconPath = path.join(__dirname, 'build', 'icon.ico');

module.exports = {
  appId: isLegacy ? 'org.routerpage.browser.legacy' : 'org.routerpage.browser',
  productName,
  executableName: 'RouterPage',
  copyright: 'Router Page contributors (MIT)',
  electronVersion: ch.electron,
  electronDist: electronDistDir(id),
  directories: { app: path.join('dist', id), output: releaseDir(id) },
  asar: true,
  electronLanguages: ['en-US', 'ar'],
  compression: 'maximum',
  // sourcemaps are for development only
  files: ['**/*', '!**/*.map'],
  npmRebuild: false,
  nodeGypRebuild: false,
  buildDependenciesFromSource: false,
  afterPack: path.join(__dirname, 'scripts', 'after-pack.cjs'),
  // one-click A/B launchers for the hardware-acceleration test (docs/win7-test.md); they sit next to the exe
  extraFiles: [{ from: 'packaging', to: '.', filter: ['*.bat'] }],
  artifactName: `RouterPage-\${version}-windows-${fileArch}-portable.\${ext}`,
  win: {
    // the exe icon (and, through productName, its version info: Windows names the print dialog after it)
    icon: iconPath,
    // unsigned for now (docs/browser-plan.md section 8). Only signing is off: `signAndEditExecutable: false`
    // would also leave electron.exe's own icon and "Electron" name in the packaged app. Editing the exe's
    // resources is plain JavaScript in electron-builder, nothing is downloaded.
    signExecutable: false,
    forceCodeSigning: false,
  },
  nsis: {
    oneClick: false,
    allowToChangeInstallationDirectory: true,
    perMachine: false,
    allowElevation: true,
    createStartMenuShortcut: true,
    createDesktopShortcut: true,
    shortcutName: productName,
    uninstallDisplayName: productName,
    installerIcon: iconPath,
    uninstallerIcon: iconPath,
    installerHeaderIcon: iconPath,
    include: path.join(__dirname, 'packaging', 'installer.nsh'),
    deleteAppDataOnUninstall: false,
    differentialPackage: false,
    artifactName: `RouterPage-\${version}-windows-${fileArch}-setup.\${ext}`,
  },
};
