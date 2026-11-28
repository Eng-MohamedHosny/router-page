/**
 * Contract v2.1 "SUBSCRIPTIONS": every on*() of the bridge replays the current value to a new subscriber.
 * The real preload bridge runs against a fake ipcRenderer whose 'rp:subscribe' is answered by the same
 * replay table main uses (main/ui/replay.ts), behind the same role check.
 */
import { describe, it, expect, vi, beforeEach } from 'vitest';
import { ROLE_API, type UiRole } from '../../src/shared/contract.ts';
import { isMethodAllowed } from '../../src/main/ipc-guard.ts';
import { REPLAY, replay, type ReplayState } from '../../src/main/ui/replay.ts';
import { allMethods, isEvent, roleHas } from '../../src/preload/api.ts';

type Listener = (event: unknown, value: unknown) => void;
const fake = vi.hoisted(() => ({
  listeners: new Map<string, Set<(event: unknown, value: unknown) => void>>(),
  onSend: undefined as undefined | ((channel: string, arg: unknown) => void),
}));
vi.mock('electron', () => ({
  contextBridge: { exposeInMainWorld: () => {} },
  ipcRenderer: {
    on: (channel: string, l: Listener) => {
      if (!fake.listeners.has(channel)) fake.listeners.set(channel, new Set());
      fake.listeners.get(channel)!.add(l);
    },
    removeListener: (channel: string, l: Listener) => fake.listeners.get(channel)?.delete(l),
    send: (channel: string, arg: unknown) => fake.onSend?.(channel, arg),
    invoke: async () => undefined,
  },
}));

const { buildBridge } = await import('../../src/preload/bridge.ts');

const ROLES: UiRole[] = ['chrome', 'page', 'overlay'];
const EVENTS = allMethods().filter(isEvent);

const progress = { tabId: 't1', router: { name: 'R', ip: '192.168.1.1', icon: null }, stages: [] };
const error = {
  tabId: 't1',
  router: { id: null, name: 'R', ip: '192.168.1.1', icon: null },
  code: 'timeout' as const,
  waitedSeconds: 5,
  network: { wifiName: null, pcIp: null, subnet: null, gateway: null },
  technical: { error: 'x', portsTried: [], tlsAttempts: [] },
};
const banner = { tabId: 't1', tls: 'TLS 1.0', signedInAutomatically: false, user: null };

/** A state in which every subscription has a current value (progress and error never coexist in the app). */
const full: ReplayState = {
  settings: () => ({ theme: 'sky' }) as never,
  routers: () => [{ id: 'r1' }] as never,
  statuses: () => [{ id: 'r1', status: 'online' }],
  tabs: () => [{ id: 't1' }] as never,
  maximized: () => false,
  route: () => ({ page: 'settings', section: 'about' }),
  screen: () => ({ tabId: 't1', progress, error, banner }),
  overlay: () => ({ kind: 'mainMenu', anchor: { x: 1, y: 2, width: 3, height: 4 } }),
  find: () => ({ query: 'a', activeMatch: 1, matches: 2 }),
  diagnostics: async () => ({ tabId: 't1' }) as never,
  updater: () => ({ status: 'disabled', reason: 'unconfigured' }),
};

const expected: Record<string, unknown> = {
  'settings.onChange': { theme: 'sky' },
  'routers.onChange': [{ id: 'r1' }],
  'routers.onStatus': [{ id: 'r1', status: 'online' }],
  'tabs.onChange': [{ id: 't1' }],
  'window.onMaximized': false,
  'screen.onRoute': { page: 'settings', section: 'about' },
  'screen.onProgress': progress,
  'screen.onError': error,
  'screen.onBanner': banner,
  'overlay.onRequest': { kind: 'mainMenu', anchor: { x: 1, y: 2, width: 3, height: 4 } },
  'overlay.onOpenChange': { kind: 'mainMenu' },
  'find.onResult': { query: 'a', activeMatch: 1, matches: 2 },
  'diagnostics.onChange': { tabId: 't1' },
  'updater.onChange': { status: 'disabled', reason: 'unconfigured' },
};

let state: ReplayState = full;
let role: UiRole = 'chrome';

beforeEach(() => {
  fake.listeners.clear();
  state = full;
  // what main does in manager.ts: authorize, then replay to the sender on the event's channel
  fake.onSend = (channel, name) => {
    if (channel !== 'rp:subscribe' || typeof name !== 'string' || !isEvent(name) || !isMethodAllowed(role, name, [])) return;
    replay(name, state, (value) => {
      // asynchronous, like real IPC
      queueMicrotask(() => fake.listeners.get(`rp:event:${name}`)?.forEach((l) => l({}, value)));
    });
  };
});

const flush = () => new Promise((r) => setTimeout(r, 0));

async function subscribe(r: UiRole, method: string): Promise<unknown[]> {
  role = r;
  const [area, name] = method.split('.') as [string, string];
  const got: unknown[] = [];
  (buildBridge(r)[area]![name] as (cb: (v: unknown) => void) => () => void)((v) => got.push(v));
  await flush();
  return got;
}

describe('every on*() replays the current value', () => {
  it('the replay table and the bridge list the same subscriptions', () => {
    expect(Object.keys(REPLAY).sort()).toEqual([...EVENTS].sort());
    expect(Object.keys(expected).sort()).toEqual([...EVENTS].sort());
  });

  for (const method of EVENTS) {
    const roles = ROLES.filter((r) => roleHas(r, method));
    it(`${method} (${roles.join(', ') || 'no role'})`, async () => {
      expect(roles.length, `${method} is in no role of ROLE_API`).toBeGreaterThan(0);
      for (const r of roles) expect(await subscribe(r, method), r).toEqual([expected[method]]);
    });
  }

  it('a null current value is replayed; a value that does not exist is not', async () => {
    state = {
      ...full,
      route: () => null,
      screen: () => ({ tabId: 't1', progress: null, error: null, banner: null }),
      overlay: () => null,
    };
    expect(await subscribe('chrome', 'screen.onBanner')).toEqual([null]);
    expect(await subscribe('overlay', 'overlay.onRequest')).toEqual([null]);
    expect(await subscribe('chrome', 'overlay.onOpenChange')).toEqual([null]);
    for (const method of ['screen.onRoute', 'screen.onProgress', 'screen.onError']) {
      expect(await subscribe('page', method), method).toEqual([]);
    }
  });

  it('unsubscribing stops the pushes; a role without the subscription does not get it', async () => {
    role = 'chrome';
    const got: unknown[] = [];
    const off = (buildBridge('chrome').tabs!.onChange as (cb: (v: unknown) => void) => () => void)((v) => got.push(v));
    off();
    await flush();
    expect(got).toEqual([]);
    expect(buildBridge('page').overlay!.onOpenChange).toBeUndefined();
    expect(ROLE_API.chrome).toContain('overlay.onOpenChange');
    expect(ROLE_API.page).not.toContain('overlay.onOpenChange');
    expect(ROLE_API.overlay).not.toContain('overlay.onOpenChange');
  });
});
