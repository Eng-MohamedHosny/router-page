/**
 * The method table of RpBridge, shared by the preloads (which expose it) and main (which serves it).
 * No `electron` import, so both sides and the unit tests can load it.
 */
import { ROLE_API, type RpBridge, type UiRole } from '../shared/contract';

/** Every method of the contract (type-checked against it; a unit test checks completeness). */
export const API = {
  app: ['info', 'openLink'],
  settings: ['get', 'set', 'onChange'],
  routers: ['list', 'save', 'remove', 'forgetSignIn', 'check', 'onChange', 'onStatus', 'copyIp'],
  network: ['info', 'scan'],
  nav: ['open', 'openRouter', 'back', 'forward', 'reload', 'home', 'showPage', 'useFoundIp'],
  tabs: ['newTab', 'close', 'activate', 'move', 'detach', 'dragPreview', 'onChange'],
  screen: ['getCurrent', 'onRoute', 'onProgress', 'onError', 'onBanner'],
  overlay: ['open', 'onRequest', 'onOpenChange', 'close', 'toast', 'respondSignIn'],
  find: ['open', 'query', 'next', 'prev', 'close', 'onResult'],
  diagnostics: ['get', 'onChange', 'copyReport'],
  browser: ['zoom', 'fullscreen', 'print', 'clearBrowsingData', 'help', 'exit'],
  window: ['minimize', 'toggleMaximize', 'close', 'onMaximized'],
  updater: ['getState', 'onChange', 'checkNow', 'download', 'cancel', 'apply', 'reveal', 'openNotes'],
} satisfies { [A in keyof RpBridge]: (keyof RpBridge[A])[] };

/** Methods that return a Promise (request/response); everything else is fire-and-forget or a subscription. */
export const INVOKE: ReadonlySet<string> = new Set([
  'app.info',
  'app.openLink',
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
  'updater.getState',
  'updater.checkNow',
  'updater.download',
  'updater.apply',
  'updater.reveal',
  'updater.openNotes',
]);

export const isEvent = (method: string): boolean => /\.on[A-Z]/.test(method);

export const allMethods = (): string[] => Object.entries(API).flatMap(([area, names]) => names.map((n) => `${area}.${n}`));

/** Does `role` get this method at all? (qualified entries such as 'settings.set:appearance' count) */
export const roleHas = (role: UiRole, method: string): boolean => ROLE_API[role].some((m) => m.split(':')[0] === method);
