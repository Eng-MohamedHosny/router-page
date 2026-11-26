// electron-builder configuration for both channels (platform plan section 3).
//   ROUTERPAGE_DIST_CHANNEL=modern|legacy node node_modules/electron-builder/cli.js --config electron-builder.config.cjs --win zip 7z --x64|--ia32
// (normally via `npm run dist:modern` / `npm run dist:legacy`).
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

module.exports = {
  appId: 'org.routerpage.browser',
  productName: 'Router Page',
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
  artifactName: `RouterPage-\${version}-${id}-\${arch}.\${ext}`,
  win: {
    // the exe icon (and, through productName, its version info: Windows names the print dialog after it)
    icon: path.join(__dirname, 'build', 'icon.ico'),
    // unsigned for now (docs/browser-plan.md section 8). Only signing is off: `signAndEditExecutable: false`
    // would also leave electron.exe's own icon and "Electron" name in the packaged app. Editing the exe's
    // resources is plain JavaScript in electron-builder, nothing is downloaded.
    signExecutable: false,
    forceCodeSigning: false,
  },
  nsis: { oneClick: false, allowToChangeInstallationDirectory: true, perMachine: false, differentialPackage: false },
};
