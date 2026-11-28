/** Builds the services of the new UI and opens the first window. */
import { app, nativeTheme, type SafeStorage } from 'electron';
import path from 'node:path';
import type { AppInfo, ChannelId, InstallKind, NetworkInfo } from '../../shared/contract';
import type { RuntimeConfig } from '../config';
import type { Compat } from '../compat';
import type { DiagnosticsStore } from '../diagnostics';
import type { Sessions } from '../security';
import type { RunningProxy } from '../proxy/server';
import type { Resolver } from '../scope-policy';
import type { SelfTestLog } from '../selftest';
import type { Tuning } from '../tuning';
import { enforceProcessSeparation } from '../process-separation';
import { SIGN_IN_MODELS } from '../signin/models';
import { genericForm } from '../signin/models/generic-form';
import { attachShimInjector } from '../shim-injector';
import { ViewRegistry } from '../ipc-guard';
import { RouterStore } from '../store/router-store';
import type { SettingsStore } from '../store/settings-store';
import type { UpdaterService } from '../updater/service';
import { createNetworkReader } from '../net/network-info';
import { readMac } from '../net/neighbor';
import { DEFAULT_PORTS, parseTestPorts } from '../net/reach';
import { loadIconCatalog } from '../validate';
import { credits } from './credits';
import { sweepPreviews } from './print-preview';
import { WindowManager } from './manager';
import type { Services, TestOptions } from './services';

export interface UiApp {
  manager: WindowManager;
  ready: Promise<void>;
  /** merged into globalThis.__rp when test hooks are on */
  testHandle: Record<string, unknown>;
}

export interface StartOptions {
  compat: Compat;
  sessions: Sessions;
  diagnostics: DiagnosticsStore;
  proxy: RunningProxy;
  resolver: Resolver;
  settings: SettingsStore;
  updater: UpdaterService;
  safeStorage: SafeStorage;
  config: RuntimeConfig;
  channel: ChannelId;
  installKind: InstallKind;
  tuning: Tuning;
  uiDir: string;
  preloadDir: string;
  shimSource: string;
  log: (m: string) => void;
  selftest: SelfTestLog;
  fatal: (reason: string) => void;
  initialUrl?: string;
  env: Record<string, string | undefined>;
}

export function startUi(o: StartOptions): UiApp {
  const testMode = o.config.testMode;
  // test-only overrides: none of them is read in production
  let fakeNetwork: NetworkInfo | undefined;
  let fakeCursor: { x: number; y: number } | undefined;
  const test: TestOptions = {
    ports: testMode ? parseTestPorts(o.env.ROUTERPAGE_TEST_PORTS) : new Map(),
    stageFloorMs: testMode ? Number(o.env.ROUTERPAGE_TEST_STAGE_MS) || 0 : 0,
    ...(testMode && o.env.ROUTERPAGE_TEST_SCAN ? { scanCandidates: o.env.ROUTERPAGE_TEST_SCAN.split(',') } : {}),
    network: () => fakeNetwork,
    cursor: () => (testMode ? fakeCursor : undefined),
    solidPreview: testMode && o.env.ROUTERPAGE_TEST_SOLID_PREVIEW === '1',
  };
  const readNetwork = createNetworkReader();
  const network = () => (testMode && fakeNetwork ? Promise.resolve(fakeNetwork) : readNetwork());
  // the network a password is saved on must be known synchronously: keep the last answer
  let lastNetwork: NetworkInfo | undefined;
  const trackedNetwork = async () => (lastNetwork = await network());
  void trackedNetwork();

  const userDataDir = app.getPath('userData');
  const icons = loadIconCatalog(o.uiDir);
  const routers = new RouterStore({
    file: path.join(userDataDir, 'routers.json'),
    secrets: o.safeStorage,
    testMode,
    icons: () => icons,
    currentNetwork: () => {
      const n = fakeNetwork ?? lastNetwork;
      return n?.gateway ? { subnet: n.subnet, gateway: n.gateway } : undefined;
    },
    lang: () => o.settings.resolvedLanguage(),
    log: o.log,
  });

  const appInfo = (): AppInfo => ({
    version: app.getVersion(),
    channel: o.channel,
    installKind: o.installKind,
    electron: process.versions.electron ?? '',
    chromium: process.versions.chrome ?? '',
    webgl3d: o.channel === 'modern' && !o.tuning.lowResource,
    lowResource: o.tuning.lowResource,
    credits: credits(o.channel),
  });

  // dev only (never in a packaged build): try the generic sign-in on a router that has its own model
  const forceGeneric = o.config.forceGenericSignIn && !app.isPackaged;
  if (forceGeneric) o.log('sign-in: ROUTERPAGE_SIGNIN_FORCE_GENERIC is on, only generic-form is used');

  let separationLogged = false;
  const services: Services = {
    compat: o.compat,
    sessions: o.sessions,
    routerSession: o.sessions.router,
    diagnostics: o.diagnostics,
    proxy: o.proxy,
    resolver: o.resolver,
    settings: o.settings,
    routers,
    updater: o.updater,
    registry: new ViewRegistry(),
    testMode,
    test,
    uiDir: o.uiDir,
    preloadDir: o.preloadDir,
    userDataDir,
    tuning: o.tuning,
    appInfo,
    network: trackedNetwork,
    // test only: a fake neighbour table (loopback has no entry), read live so a test can change it
    mac: (ip) => (testMode && process.env.ROUTERPAGE_TEST_MAC !== undefined ? Promise.resolve(process.env.ROUTERPAGE_TEST_MAC || undefined) : readMac(ip)),
    portsFor: (host) => test.ports.get(host) ?? DEFAULT_PORTS,
    signInModels: forceGeneric ? [genericForm] : SIGN_IN_MODELS,
    injectShims: (wc) => attachShimInjector(wc, o.shimSource, { log: o.log }),
    checkSeparation: (uiPid, routerPid, where) => {
      const ok = enforceProcessSeparation({ ui: uiPid, router: routerPid }, (reason) =>
        o.fatal(`${reason} (${where}). Router Page refuses to run in this state.`),
      );
      if (ok && !separationLogged) {
        separationLogged = true;
        o.selftest.add('processes', `ui renderer pid=${uiPid}, router renderer pid=${routerPid} -> separated`);
      }
      return ok;
    },
    log: o.log,
  };

  sweepPreviews(app.getPath('temp')); // print previews a crashed run left behind
  const manager = new WindowManager(services);
  let shownLogged = false;
  manager.onWindowShown = () => {
    if (shownLogged) return;
    shownLogged = true;
    o.selftest.add('startup', `window shown ${Math.round(process.uptime() * 1000)} ms after process start`);
  };
  manager.onSandboxReport = (r) =>
    o.selftest.add('sandbox', `toolbar renderer process.sandboxed=${r.sandboxed} contextIsolated=${r.contextIsolated}`);

  const first = manager.createWindow(o.initialUrl ? { input: o.initialUrl } : undefined);

  return {
    manager,
    ready: first.ready,
    testHandle: {
      mode: 'ui',
      manager,
      services,
      nativeTheme,
      setNetwork: (n: NetworkInfo | undefined) => (fakeNetwork = n),
      setCursor: (p: { x: number; y: number } | undefined) => (fakeCursor = p),
      credentialsFile: path.join(userDataDir, 'routers.json'),
    },
  };
}
