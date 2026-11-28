/**
 * What every on*() subscription replays to a new subscriber (contract.ts "SUBSCRIPTIONS"). One entry per
 * subscription of RpBridge: the type makes a missing one a compile error. Pure: no Electron imports.
 */
import type {
  DiagnosticsInfo,
  FindResult,
  InternalPage,
  OverlayRequest,
  RouterStatus,
  RpBridge,
  SavedRouter,
  ScreenState,
  Settings,
  SettingsSection,
  TabInfo,
  UpdaterState,
} from '../../shared/contract';

/** 'area.onName' of every subscription in the bridge. */
export type Subscription = {
  [A in keyof RpBridge]: {
    [M in keyof RpBridge[A]]: M extends `on${string}` ? `${A}.${M}` : never;
  }[keyof RpBridge[A]];
}[keyof RpBridge];

/** The value the callback of subscription S receives. */
export type Payload<S extends Subscription> = S extends `${infer A}.${infer M}`
  ? A extends keyof RpBridge
    ? M extends keyof RpBridge[A]
      ? RpBridge[A][M] extends (cb: (value: infer V) => void) => unknown
        ? V
        : never
      : never
    : never
  : never;

export interface Route {
  page: InternalPage | 'loading' | 'error';
  section?: SettingsSection;
}

/** The current state of one window (and of the app) as the subscriptions see it. */
export interface ReplayState {
  settings(): Settings;
  routers(): SavedRouter[];
  statuses(): RouterStatus[];
  tabs(): TabInfo[];
  maximized(): boolean;
  /** null while the active tab shows a router page (the page view is hidden) */
  route(): Route | null;
  screen(): ScreenState;
  overlay(): OverlayRequest | null;
  find(): FindResult;
  diagnostics(): Promise<DiagnosticsInfo>;
  updater(): UpdaterState;
}

export const openState = (request: OverlayRequest | null): Payload<'overlay.onOpenChange'> =>
  request ? { kind: request.kind } : null;

/** `undefined` = there is no current value to replay. */
export const REPLAY: { [S in Subscription]: (state: ReplayState) => Payload<S> | undefined | Promise<Payload<S>> } = {
  'settings.onChange': (s) => s.settings(),
  'routers.onChange': (s) => s.routers(),
  'routers.onStatus': (s) => s.statuses(),
  'tabs.onChange': (s) => s.tabs(),
  'window.onMaximized': (s) => s.maximized(),
  'screen.onRoute': (s) => s.route() ?? undefined,
  'screen.onProgress': (s) => s.screen().progress ?? undefined,
  'screen.onError': (s) => s.screen().error ?? undefined,
  'screen.onBanner': (s) => s.screen().banner,
  'overlay.onRequest': (s) => s.overlay(),
  'overlay.onOpenChange': (s) => openState(s.overlay()),
  'find.onResult': (s) => s.find(),
  'diagnostics.onChange': (s) => s.diagnostics(),
  'updater.onChange': (s) => s.updater(),
};

export function replay(name: string, state: ReplayState, send: (value: unknown) => void): void {
  if (!Object.prototype.hasOwnProperty.call(REPLAY, name)) return;
  const value = REPLAY[name as Subscription](state);
  if (value instanceof Promise) void value.then(send, () => {});
  else if (value !== undefined) send(value);
}
