import { describe, it, expect, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { createRequire } from 'node:module';
import { detectInstallKind, INSTALL_KIND_MARKER, parseInstallKind } from '../../src/main/install-kind.ts';
import { appDataFolderName, resolveUserDataDir } from '../../src/main/paths.ts';
import { resolveSelfTestLogPath, SELFTEST_FILE } from '../../src/main/selftest.ts';
import { buildReport } from '../../src/main/ui/report.ts';
import type { DiagnosticsInfo } from '../../src/shared/contract.ts';

const require = createRequire(import.meta.url);
const builderConfigPath = path.resolve(import.meta.dirname, '..', '..', 'electron-builder.config.cjs');
const originalDistChannel = process.env.ROUTERPAGE_DIST_CHANNEL;

afterEach(() => {
  if (originalDistChannel === undefined) delete process.env.ROUTERPAGE_DIST_CHANNEL;
  else process.env.ROUTERPAGE_DIST_CHANNEL = originalDistChannel;
  delete require.cache[builderConfigPath];
});

function loadBuilderConfig(channel: 'modern' | 'legacy'): Record<string, any> {
  process.env.ROUTERPAGE_DIST_CHANNEL = channel;
  delete require.cache[builderConfigPath];
  return require(builderConfigPath);
}

describe('installKind detection', () => {
  it('parses valid installKind spellings and rejects unknown values', () => {
    expect(parseInstallKind('installed')).toBe('installed');
    expect(parseInstallKind('  INSTALLED\r\n')).toBe('installed');
    expect(parseInstallKind('portable')).toBe('portable');
    expect(parseInstallKind('')).toBeUndefined();
    expect(parseInstallKind('msi')).toBeUndefined();
    expect(parseInstallKind(null)).toBeUndefined();
  });

  it('packaged builds read resources/install-kind and default to portable when absent', () => {
    const exeDir = path.join('C:', 'Apps', 'Router Page');
    const markerPath = path.join(exeDir, INSTALL_KIND_MARKER);
    expect(
      detectInstallKind({
        exeDir,
        isPackaged: true,
        readFile: (p) => (p === markerPath ? 'installed\n' : null),
      }),
    ).toBe('installed');
    expect(
      detectInstallKind({
        exeDir,
        isPackaged: true,
        readFile: () => null,
      }),
    ).toBe('portable');
  });

  it('packaged builds ignore ROUTERPAGE_INSTALL_KIND unless allowEnvOverride is set', () => {
    const exeDir = path.join('C:', 'Apps', 'Router Page');
    expect(
      detectInstallKind({
        exeDir,
        isPackaged: true,
        env: { ROUTERPAGE_INSTALL_KIND: 'installed' },
        readFile: () => null,
      }),
    ).toBe('portable');
    expect(
      detectInstallKind({
        exeDir,
        isPackaged: true,
        allowEnvOverride: true,
        env: { ROUTERPAGE_INSTALL_KIND: 'installed' },
        readFile: () => null,
      }),
    ).toBe('installed');
  });

  it('unpackaged dev runs default to portable and honour ROUTERPAGE_INSTALL_KIND', () => {
    const exeDir = path.join('C:', 'repo', 'node_modules', 'electron', 'dist');
    expect(detectInstallKind({ exeDir, isPackaged: false, env: {} })).toBe('portable');
    expect(detectInstallKind({ exeDir, isPackaged: false, env: { ROUTERPAGE_INSTALL_KIND: 'installed' } })).toBe('installed');
  });

  it('reads a real marker file on disk', () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-install-kind-'));
    try {
      expect(detectInstallKind({ exeDir: dir, isPackaged: true })).toBe('portable');
      const marker = path.join(dir, INSTALL_KIND_MARKER);
      fs.mkdirSync(path.dirname(marker), { recursive: true });
      fs.writeFileSync(marker, 'installed\n', 'utf8');
      expect(detectInstallKind({ exeDir: dir, isPackaged: true })).toBe('installed');
    } finally {
      fs.rmSync(dir, { recursive: true, force: true });
    }
  });
});

describe('portable vs installed profile and self-test log isolation', () => {
  const exeDir = path.join('C:', 'Users', 'alice', 'AppData', 'Local', 'Programs', 'Router Page');
  const appDataDir = path.join('C:', 'Users', 'alice', 'AppData', 'Roaming');

  it('installed builds always use %APPDATA% (distinct per channel) even when exeDir is writable', () => {
    expect(appDataFolderName('modern')).toBe('RouterPage');
    expect(appDataFolderName('legacy')).toBe('RouterPage-Legacy');
    expect(
      resolveUserDataDir({
        exeDir,
        appDataDir,
        installKind: 'installed',
        channel: 'modern',
        isWritable: () => true,
      }),
    ).toBe(path.join(appDataDir, 'RouterPage'));
    expect(
      resolveUserDataDir({
        exeDir,
        appDataDir,
        installKind: 'installed',
        channel: 'legacy',
        isWritable: () => true,
      }),
    ).toBe(path.join(appDataDir, 'RouterPage-Legacy'));
  });

  it('portable builds keep profile next to the exe when writable, and fall back per-channel to %APPDATA%', () => {
    expect(
      resolveUserDataDir({
        exeDir,
        appDataDir,
        installKind: 'portable',
        channel: 'legacy',
        isWritable: () => true,
      }),
    ).toBe(path.join(exeDir, 'RouterPageData'));
    expect(
      resolveUserDataDir({
        exeDir,
        appDataDir,
        installKind: 'portable',
        channel: 'legacy',
        isWritable: () => false,
      }),
    ).toBe(path.join(appDataDir, 'RouterPage-Legacy'));
  });

  it('installed builds write selftest.log into userData rather than the installation directory', () => {
    const userDataDir = path.join(appDataDir, 'RouterPage');
    expect(
      resolveSelfTestLogPath({
        exeDir,
        userDataDir,
        isPackaged: true,
        installKind: 'installed',
        isWritable: () => true,
      }),
    ).toBe(path.join(userDataDir, 'selftest.log'));
    expect(
      resolveSelfTestLogPath({
        exeDir,
        userDataDir,
        isPackaged: true,
        installKind: 'portable',
        isWritable: () => true,
      }),
    ).toBe(path.join(exeDir, SELFTEST_FILE));
  });
});

describe('Copy report includes installKind', () => {
  const base: DiagnosticsInfo = {
    tabId: 't1',
    address: null,
    connection: null,
    network: { wifiName: null, pcIp: null, subnet: null, gateway: null },
    app: { version: '0.1.0', channel: 'modern', installKind: 'installed', lowResource: false, hardwareAcceleration: true },
  };

  it('formats version, channel label and installKind clearly', () => {
    const installedModern = buildReport(base, { electron: '42.11.18', chromium: '148', os: 'Windows_NT 10.0 x64' });
    expect(installedModern).toContain('app: 0.1.0 · 64-bit (modern channel) · installed,');

    const portableLegacy = buildReport(
      { ...base, app: { ...base.app, channel: 'legacy', installKind: 'portable', lowResource: true, hardwareAcceleration: false } },
      { electron: '22.3.27', chromium: '108', os: 'Windows_NT 6.1 ia32' },
    );
    expect(portableLegacy).toContain('app: 0.1.0 · 32-bit (legacy channel) · portable,');
  });
});

describe('electron-builder config: side-by-side Modern and Legacy installers + portable zips', () => {
  it('uses distinct appId, productName, shortcutName and uninstallDisplayName per channel', () => {
    const modern = loadBuilderConfig('modern');
    const legacy = loadBuilderConfig('legacy');

    expect(modern.appId).not.toBe(legacy.appId);
    expect(modern.productName).toBe('Router Page');
    expect(legacy.productName).toBe('Router Page (32-bit)');
    expect(modern.nsis.shortcutName).toBe('Router Page');
    expect(legacy.nsis.shortcutName).toBe('Router Page (32-bit)');
    expect(modern.nsis.uninstallDisplayName).toBe('Router Page');
    expect(legacy.nsis.uninstallDisplayName).toBe('Router Page (32-bit)');
  });

  it('sets expected portable zip and NSIS setup artifact names and assisted per-user options', () => {
    for (const ch of ['modern', 'legacy'] as const) {
      const cfg = loadBuilderConfig(ch);
      const fileArch = ch === 'modern' ? 'x64' : 'x86';
      expect(cfg.artifactName).toBe(`RouterPage-\${version}-windows-${fileArch}-portable.\${ext}`);
      expect(cfg.nsis.artifactName).toBe(`RouterPage-\${version}-windows-${fileArch}-setup.\${ext}`);
      expect(cfg.nsis).toMatchObject({
        oneClick: false,
        allowToChangeInstallationDirectory: true,
        perMachine: false,
        createStartMenuShortcut: true,
        createDesktopShortcut: true,
        deleteAppDataOnUninstall: false,
        differentialPackage: false,
      });
      expect(fs.existsSync(cfg.nsis.include)).toBe(true);
      expect(fs.existsSync(cfg.nsis.installerIcon)).toBe(true);
    }
  });
});
