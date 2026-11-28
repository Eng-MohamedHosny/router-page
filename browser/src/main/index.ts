import { app, dialog, Menu, safeStorage, nativeTheme } from 'electron';
import * as electron from 'electron';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { readConfig } from './config';
import { detectInstallKind } from './install-kind';
import { resolveUserDataDir } from './paths';
import { CertAuthority } from './ca';
import { createProxyState } from './proxy/state';
import { startProxy } from './proxy/server';
import { DiagnosticsStore, type HostDiagnostics } from './diagnostics';
import { createSessions, confirmOpenExternal } from './security';
import { createShell } from './shell';
import { createPinnedResolver } from './scope-policy';
import { channelPolicy, currentChannel, runtimeMatchesChannel } from './channel';
import { createCompat } from './compat';
import { applyTuning, decideTuning } from './tuning';
import { enforceProcessSeparation } from './process-separation';
import { attachShimInjector, buildShimSource } from './shim-injector';
import { SelfTestLog, maskHost, resolveSelfTestLogPath, summarizeMetrics } from './selftest';
import { decideUiMode, resolveUiDir } from './ui/mode';
import { startUi, type UiApp } from './ui/start';
import { SettingsStore } from './store/settings-store';
import { resolveSystemLanguage } from '../shared/locale';
import { formatUpdaterDiagnostics } from '../shared/updater';
import { mainStrings } from './ui/strings-main';
import { bakedUpdateKeys, bakedUpdateRepo } from './updater/baked';
import { resolveUpdaterConfig } from './updater/overrides';
import { UpdaterService } from './updater/service';

const config = readConfig();
const channel = currentChannel();
const policy = channelPolicy(channel);

// Debug logging to a file (Electron GUI processes on Windows don't print to a piped stdout).
const logFile = process.env.ROUTERPAGE_LOG;
function log(message: string): void {
  if (!logFile) return;
  try {
    fs.appendFileSync(logFile, `${new Date().toISOString()} ${message}\n`);
  } catch {
    /* logging must never crash the app */
  }
}

// Low-resource mode + Chromium switches (docs/platform-plan.md sections 3 and 4). Before `ready`.
const tuning = decideTuning({ channel, totalMemBytes: os.totalmem(), env: process.env, argv: process.argv });
applyTuning(app, tuning);

const exeDir = path.dirname(app.getPath('exe'));
const installKind = detectInstallKind({
  exeDir,
  isPackaged: app.isPackaged,
  env: process.env,
});

// Portable vs installed userData (installed uses %APPDATA% per channel; portable stays next to the exe).
// Unpackaged dev runs keep Electron's default unless ROUTERPAGE_PORTABLE=1 or ROUTERPAGE_USER_DATA is set.
if (config.userDataOverride) {
  app.setPath('userData', config.userDataOverride);
} else if (app.isPackaged || process.env.ROUTERPAGE_PORTABLE === '1') {
  app.setPath(
    'userData',
    resolveUserDataDir({
      exeDir,
      appDataDir: app.getPath('appData'),
      installKind,
      channel,
    }),
  );
}

const selftest = new SelfTestLog(
  resolveSelfTestLogPath({
    override: process.env.ROUTERPAGE_SELFTEST_LOG || undefined,
    isPackaged: app.isPackaged,
    installKind,
    exeDir,
    userDataDir: app.getPath('userData'),
  }),
);

function writeEnvironmentInfo(): void {
  const v = process.versions;
  selftest.raw(`Router Page self-test log - ${new Date().toISOString()}`);
  selftest.add('app', `Router Page ${app.getVersion()} (${app.isPackaged ? 'packaged' : 'unpackaged'}, ${installKind})`);
  selftest.add('install-kind', installKind);
  selftest.add('channel', `${channel}${runtimeMatchesChannel(channel) ? '' : ' (WARNING: this Electron does not match the channel)'}`);
  selftest.add('versions', { electron: v.electron, chromium: v.chrome, node: v.node });
  selftest.add('os', `${os.type()} ${os.release()} ${typeof os.version === 'function' ? os.version() : ''}`.trim());
  selftest.add('arch', `${process.arch} (os: ${os.arch()})`);
  const cpus = os.cpus();
  selftest.add('cpu', `${cpus[0]?.model ?? 'unknown'} x${cpus.length}`);
  selftest.add('ram', { totalMB: Math.round(os.totalmem() / 1048576), freeMB: Math.round(os.freemem() / 1048576) });
  selftest.add('low-resource', `${tuning.lowResource ? 'ON' : 'off'} (${tuning.lowResourceReason})`);
  selftest.add('hardware-acceleration', `${tuning.hardwareAcceleration ? 'ON' : 'off'} (${tuning.hardwareAccelerationReason})`);
  selftest.add('tuning', {
    rendererProcessLimit: tuning.rendererProcessLimit ?? 'default',
    siteIsolationTrialsDisabled: tuning.disableSiteIsolation,
    spellcheckOff: tuning.disableSpellcheck,
    jsFlags: tuning.jsFlags.join(' ') || 'default',
    disableFeatures: tuning.disableFeatures.join(',') || '-',
    disableBlinkFeatures: tuning.disableBlinkFeatures.join(',') || '-',
  });
  selftest.add('strict-lan-only', policy.strictLanOnly ? 'ON (all public sub-resources blocked unless opted in per host)' : 'off (public css/font/image only)');
  selftest.add('no-sandbox-switch', app.commandLine.hasSwitch('no-sandbox') ? 'PRESENT (renderer sandbox DISABLED)' : 'absent');
}

// Renderers are sandboxed by default (and every view sets sandbox:true explicitly). NOTE: do not call
// app.enableSandbox() here: combined with the --no-sandbox switch the test harness needs in
// restricted environments it crashes the main process.

function readSystemLanguage() {
  try {
    const preferred = typeof app.getPreferredSystemLanguages === 'function' ? app.getPreferredSystemLanguages() : undefined;
    return resolveSystemLanguage(app.getLocale(), preferred);
  } catch {
    return 'en' as const;
  }
}

function fatal(reason: string): void {
  selftest.add('FATAL', reason);
  log(`fatal: ${reason}`);
  try {
    dialog.showErrorBox(mainStrings(readSystemLanguage()).cannotStartTitle, reason);
  } catch {
    /* no UI available */
  }
  app.exit(3);
}

async function main(): Promise<void> {
  writeEnvironmentInfo();
  await app.whenReady();
  selftest.add('app-ready', `${Math.round(process.uptime() * 1000)} ms after process start`);

  const compat = createCompat(electron);
  selftest.add('compat', compat.describe());

  // The designer's UI (ui/*.html) or the minimal toolbar: see ui/mode.ts
  const uiDir = resolveUiDir({
    bundled: path.join(__dirname, '..', 'ui'),
    override: process.env.ROUTERPAGE_UI_DIR,
    allowOverride: config.testHooks && !app.isPackaged,
  });
  const uiMode = decideUiMode(process.env.ROUTERPAGE_UI, uiDir);
  selftest.add('ui', uiMode);
  let ui: UiApp | undefined;
  const settings =
    uiMode === 'new'
      ? new SettingsStore(path.join(app.getPath('userData'), 'settings.json'), () => nativeTheme.shouldUseDarkColors, log, readSystemLanguage)
      : undefined;

  const ca = await CertAuthority.create(); // ephemeral, in memory only
  const state = createProxyState(ca, config.testMode);
  const diagnostics = new DiagnosticsStore();
  // One pinned resolver shared by the proxy and the webRequest policy (no rebinding gap between them).
  const resolver = createPinnedResolver();
  const allowPublicHosts = new Set<string>(); // per-host opt-in (strict LAN-only mode); empty by default
  const proxy = await startProxy(state, {
    diagnostics,
    log,
    resolver,
    allowPublicTunnel: policy.strictLanOnly ? (host) => allowPublicHosts.has(host) : undefined,
    tlsPolicy: settings ? () => settings.get().security : undefined,
  });
  log(`proxy listening on 127.0.0.1:${proxy.port} testMode=${config.testMode} channel=${channel}`);

  const updaterConfig = resolveUpdaterConfig({
    isPackaged: app.isPackaged,
    testMode: config.testMode,
    bakedRepo: bakedUpdateRepo(),
    bakedKeys: bakedUpdateKeys(),
    env: process.env,
  });

  const shimSource = buildShimSource(fs.readFileSync(path.join(__dirname, '..', 'shims', 'router-shims.js'), 'utf8'), {
    probe: config.testHooks,
  });
  let shellWindow: electron.BrowserWindow | undefined;
  const allowPublicScriptHosts = new Set<string>();
  const sessions = await createSessions({
    config,
    state,
    log,
    allowPublicScriptHosts,
    allowPublicHosts,
    resolver,
    compat,
    channel: policy,
    injectShims: (wc) => void attachShimInjector(wc, shimSource, { log }),
    updaterUrlPolicy: updaterConfig.enabled
      ? { repo: updaterConfig.repo, loopbackOrigin: updaterConfig.loopbackOrigin }
      : undefined,
    onBlockedNavigation: (url, decision, webContentsId) => {
      if (ui) return ui.manager.onBlockedNavigation(url, decision, webContentsId);
      if (decision.action === 'external') void confirmOpenExternal(shellWindow, url, readSystemLanguage());
    },
    ...(uiMode === 'new'
      ? {
          answerRouterAuth: (wc, url, challenge) => ui?.manager.answerRouterAuth(wc, url, challenge) ?? Promise.resolve(null),
          onRouterResponse: (id, url, status, type, reason) => ui?.manager.onRouterResponse(id, url, status, type, reason),
        }
      : {}),
  });
  selftest.add('router-shims', 'injected over the DevTools protocol (main world, document start); router frames have no preload');
  if (tuning.disableSpellcheck) {
    for (const s of [sessions.ui, sessions.router]) {
      try {
        s.setSpellCheckerEnabled(false);
      } catch {
        /* not available on this platform */
      }
    }
  }

  const updater = new UpdaterService({
    config: updaterConfig,
    session: sessions.updater,
    channel,
    arch: channel === 'legacy' ? 'ia32' : 'x64',
    installKind,
    currentVersion: app.getVersion(),
    userDataDir: app.getPath('userData'),
    initialAutoCheck: settings?.get().autoCheckUpdates ?? true,
    flushSettings: () => settings?.flush(),
    log,
  });
  selftest.add('updater', formatUpdaterDiagnostics(updater.getState()));
  updater.onChange((st) => {
    if (st.status === 'available' || st.status === 'ready' || st.status === 'error') {
      selftest.add('updater', formatUpdaterDiagnostics(st));
    }
  });

  let toolbarHandle: Record<string, unknown> = {};
  /** The minimal M1 toolbar window (until the designer's UI is merged). */
  async function startToolbar(): Promise<boolean> {
    const shell = createShell({
      compat,
      sessions,
      diagnostics,
      rendererDir: path.join(__dirname, '..', 'renderer'),
      preloadPath: path.join(__dirname, '..', 'preload', 'toolbar.js'),
      testMode: config.testMode,
      injectShims: (wc) => attachShimInjector(wc, shimSource, { log }).ready,
      onSandboxReport: (r) => selftest.add('sandbox', `toolbar renderer process.sandboxed=${r.sandboxed} contextIsolated=${r.contextIsolated}`),
    });
    shellWindow = shell.window;
    shell.router.on('did-fail-load', (_e, code, desc, url, isMain) => {
      if (isMain) log(`did-fail-load ${code} ${desc} ${url}`);
    });
    shell.window.once('show', () => selftest.add('startup', `window shown ${Math.round(process.uptime() * 1000)} ms after process start`));

    try {
      await shell.ready;
    } catch (e) {
      fatal(`The window did not start: ${(e as Error).message}`);
      return false;
    }

    // The toolbar and the router page must never share a renderer process (platform plan section 1).
    const pids = () => ({ ui: shell.toolbar.getOSProcessId(), router: shell.router.getOSProcessId() });
    const check = (where: string) =>
      enforceProcessSeparation(pids(), (reason) => fatal(`${reason} (${where}). Router Page refuses to run in this state.`));
    if (!check('startup')) return false;
    selftest.add('processes', `ui renderer pid=${pids().ui}, router renderer pid=${pids().router} -> separated`);
    shell.router.on('did-navigate', () => void check('after navigation'));
    toolbarHandle = {
      router: shell.router,
      toolbar: shell.toolbar,
      navigate: shell.navigate,
      sandboxReport: shell.sandboxReport,
    };
    if (initial) shell.navigate(initial);
    return true;
  }

  const initial = process.argv.slice(1).find((a) => /^https?:\/\//i.test(a));
  if (settings) {
    ui = startUi({
      compat,
      sessions,
      diagnostics,
      proxy,
      resolver,
      settings,
      updater,
      safeStorage,
      config,
      channel,
      installKind,
      tuning,
      uiDir,
      preloadDir: path.join(__dirname, '..', 'preload'),
      shimSource,
      log,
      selftest,
      fatal,
      initialUrl: initial,
      env: process.env,
    });
    // Menu accelerators (reload, close, devtools) would bypass our own shortcut handling
    Menu.setApplicationMenu(null);
    try {
      await ui.ready;
    } catch (e) {
      return fatal(`The window did not start: ${(e as Error).message}`);
    }
  } else if (!(await startToolbar())) {
    return;
  }

  // Self-test: summed working set / private bytes shortly after start (default +10 s).
  const metricsDelay = Number(process.env.ROUTERPAGE_SELFTEST_DELAY_MS) || 10_000;
  setTimeout(() => {
    try {
      const m = summarizeMetrics(app.getAppMetrics());
      selftest.add('memory', `${m.processes} processes, working set ${m.workingSetMB} MB, private ${m.privateMB} MB (at +${metricsDelay} ms)`);
      for (const row of m.rows) selftest.raw(`    ${row}`);
    } catch (e) {
      selftest.add('memory', `unavailable: ${(e as Error).message}`);
    }
  }, metricsDelay).unref();

  // Every upstream (router) connection: handshake rung + latency (host masked to its /24).
  const seen = new Set<string>();
  diagnostics.on('update', (d: HostDiagnostics) => {
    if (d.mode !== 'tls-mitm' || seen.size > 50) return;
    const key = `${d.host}:${d.port}:${d.rung ?? 'x'}:${d.error ?? ''}`;
    if (seen.has(key)) return;
    seen.add(key);
    const okAttempt = [...d.attempts].reverse().find((a) => a.ok);
    const ms = okAttempt?.ms ?? d.attempts.reduce((n, a) => n + a.ms, 0);
    selftest.add(
      'router-handshake',
      d.error
        ? `${maskHost(d.host)}:${d.port} FAILED: ${d.error} (${d.attempts.length} rung attempts, ${ms} ms)`
        : `${maskHost(d.host)}:${d.port} rung ${d.rung} ${d.protocol} ${d.cipher} in ${ms} ms; cert problems: ${d.certProblems.join(',') || 'none'}`,
    );
  });

  if (config.testHooks) {
    // Test-only handle for Playwright (never exposes the proxy secret).
    (globalThis as Record<string, unknown>).__rp = {
      ...(ui ? ui.testHandle : toolbarHandle),
      diagnostics,
      proxyPort: proxy.port,
      state: { publicTunnelHosts: state.publicTunnelHosts },
      info: { channel, installKind, tuning, selftestFile: selftest.file, compat: compat.describe(), ui: uiMode },
      allowPublicHosts,
    };
  }

  app.on('window-all-closed', () => app.quit());
  app.on('before-quit', () => {
    updater.dispose();
    ui?.manager.dispose();
    void proxy.close();
  });
}

main().catch((e) => {
  log(`fatal: ${(e as Error).stack ?? e}`);
  selftest.add('FATAL', (e as Error).stack ?? String(e));
  app.exit(1);
});
