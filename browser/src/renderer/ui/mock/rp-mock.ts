// Preview-only `window.rp`. The preview server injects this script before each view's entry script, so it
// runs only when the real preload is absent. Every call goes to the shared Hub in the preview host page and
// is checked against ROLE_API for this view's role (chrome / page / overlay), like main's ipc-guard.
import type { RpBridge, UiRole } from '../../../shared/contract';
import { Hub } from './hub';

const AREAS: Record<string, string[]> = {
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
};

function roleOf(): UiRole {
  const f = location.pathname.split('/').pop() ?? '';
  return f.startsWith('chrome') ? 'chrome' : f.startsWith('overlay') ? 'overlay' : 'page';
}

if (!window.rp) {
  const role = roleOf();
  let hub: Hub | undefined;
  try { hub = window.parent !== window ? window.parent.__rpHub : undefined; } catch { /* cross-origin parent */ }
  if (!hub) hub = window.__rpHub ??= new Hub({ channel: 'modern', lowResource: false });
  const h = hub;
  const bridge: Record<string, Record<string, unknown>> = {};
  for (const [area, methods] of Object.entries(AREAS)) {
    bridge[area] = {};
    for (const m of methods) {
      const path = `${area}.${m}`;
      bridge[area][m] = (...args: unknown[]) => {
        if (!h.allowed(role, path, args)) {
          const msg = `[rp-mock] role "${role}" may not call ${path}`;
          console.error(msg);
          throw new Error(msg);
        }
        const out = h.call(role, path, args);
        if (m.startsWith('on')) return out; // Unsubscribe
        return Promise.resolve(out);
      };
    }
  }
  window.rp = bridge as unknown as RpBridge;
}
