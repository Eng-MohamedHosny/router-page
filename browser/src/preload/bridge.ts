/**
 * Builds `window.rp` for one UI view: ONLY the methods ROLE_API gives that role, each over its own
 * named IPC channel. The preload runs sandboxed with context isolation, so the page gets plain
 * functions and nothing of `electron`. Main re-checks every call (ipc-guard): this is not the
 * security boundary, it keeps a wrong call from compiling into a silent no-op.
 */
import { contextBridge, ipcRenderer } from 'electron';
import { ROLE_API, type RpBridge, type UiRole } from '../shared/contract';

/** Every method of the contract (type-checked against it; a unit test checks completeness). */
export const API = {
  app: ['info'],
  settings: ['get', 'set', 'onChange'],
  routers: ['list', 'save', 'remove', 'forgetSignIn', 'check', 'onChange', 'onStatus', 'copyIp'],
  network: ['info', 'scan'],
  nav: ['open', 'openRouter', 'back', 'forward', 'reload', 'home', 'showPage', 'useFoundIp'],
  tabs: ['newTab', 'close', 'activate', 'onChange'],
  screen: ['getCurrent', 'onRoute', 'onProgress', 'onError', 'onBanner'],
  overlay: ['open', 'onRequest', 'close', 'toast', 'respondSignIn'],
  find: ['open', 'query', 'next', 'prev', 'close', 'onResult'],
  diagnostics: ['get', 'onChange', 'copyReport'],
  browser: ['zoom', 'fullscreen', 'print', 'clearBrowsingData', 'help', 'exit'],
  window: ['minimize', 'toggleMaximize', 'close', 'onMaximized'],
} satisfies { [A in keyof RpBridge]: (keyof RpBridge[A])[] };

/** Methods that return a Promise (request/response); everything else is fire-and-forget or a subscription. */
export const INVOKE: ReadonlySet<string> = new Set([
  'app.info',
  'settings.get',
  'settings.set',
  'routers.list',
  'routers.save',
  'routers.remove',
  'routers.forgetSignIn',
  'routers.check',
  'routers.copyIp',
  'network.info',
  'network.scan',
  'screen.getCurrent',
  'diagnostics.get',
  'diagnostics.copyReport',
]);

export const isEvent = (method: string): boolean => /\.on[A-Z]/.test(method);

/** Does `role` get this method at all? (qualified entries such as 'settings.set:appearance' count) */
export const roleHas = (role: UiRole, method: string): boolean => ROLE_API[role].some((m) => m.split(':')[0] === method);

export function buildBridge(role: UiRole): Record<string, Record<string, unknown>> {
  const bridge: Record<string, Record<string, unknown>> = {};
  for (const [area, names] of Object.entries(API)) {
    for (const name of names) {
      const method = `${area}.${name}`;
      if (!roleHas(role, method)) continue;
      let fn: (...args: any[]) => unknown;
      if (isEvent(method)) {
        fn = (cb: (value: unknown) => void) => {
          const channel = `rp:event:${method}`;
          const listener = (_e: unknown, value: unknown) => cb(value);
          ipcRenderer.on(channel, listener);
          // main answers with the current value, so a late subscriber never misses the state
          ipcRenderer.send('rp:subscribe', method);
          return () => void ipcRenderer.removeListener(channel, listener);
        };
      } else if (INVOKE.has(method)) {
        fn = (...args) => ipcRenderer.invoke(`rp:${method}`, ...args);
      } else {
        fn = (...args) => ipcRenderer.send(`rp:${method}`, ...args);
      }
      (bridge[area] ??= {})[name] = fn;
    }
  }
  return bridge;
}

export function expose(role: UiRole): void {
  contextBridge.exposeInMainWorld('rp', buildBridge(role));
}
