/** Everything a window needs from the app, in one object (built once in main/index.ts). */
import type { Session, WebContents } from 'electron';
import type { AppInfo, NetworkInfo } from '../../shared/contract';
import type { Compat } from '../compat';
import type { DiagnosticsStore } from '../diagnostics';
import type { Sessions } from '../security';
import type { RunningProxy } from '../proxy/server';
import type { Resolver } from '../scope-policy';
import type { SettingsStore } from '../store/settings-store';
import type { RouterStore } from '../store/router-store';
import type { Ports } from '../net/reach';
import type { Injector } from '../shim-injector';
import type { Tuning } from '../tuning';
import type { ViewRegistry } from '../ipc-guard';
import type { SignInModel } from '../signin/models';
import type { UpdaterService } from '../updater/service';

export interface TestOptions {
  /** loopback -> mock router ports (ROUTERPAGE_TEST_PORTS) */
  ports: Map<string, Ports>;
  /** scan these instead of the subnet candidates */
  scanCandidates?: string[];
  /** minimum duration of a loading stage */
  stageFloorMs: number;
  /** fake PC network (so the http "network changed" rule is testable) */
  network?: () => NetworkInfo | undefined;
  /** fake mouse position in screen DIPs (so dropping a dragged tab is testable) */
  cursor?: () => { x: number; y: number } | undefined;
  /** draw the tab drag preview as on a PC without transparent windows */
  solidPreview?: boolean;
}

export interface Services {
  compat: Compat;
  sessions: Sessions;
  routerSession: Session;
  diagnostics: DiagnosticsStore;
  proxy: RunningProxy;
  resolver: Resolver;
  settings: SettingsStore;
  routers: RouterStore;
  updater: UpdaterService;
  registry: ViewRegistry;
  testMode: boolean;
  test: TestOptions;
  uiDir: string;
  preloadDir: string;
  userDataDir: string;
  tuning: Tuning;
  appInfo: () => AppInfo;
  network: () => Promise<NetworkInfo>;
  /** the MAC address answering at a LAN ip (OS neighbour table) */
  mac: (ip: string) => Promise<string | undefined>;
  portsFor: (host: string) => Ports;
  /** the sign-in form models, in the order they are tried */
  signInModels: readonly SignInModel[];
  injectShims: (wc: WebContents) => Injector;
  /** ui and router renderer processes must differ; false = the app is already stopping */
  checkSeparation: (uiPid: number, routerPid: number, where: string) => boolean;
  log: (m: string) => void;
}
