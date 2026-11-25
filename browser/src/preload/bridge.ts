/**
 * Builds `window.rp` for one UI view: ONLY the methods ROLE_API gives that role, each over its own
 * named IPC channel. The preload runs sandboxed with context isolation, so the page gets plain
 * functions and nothing of `electron`. Main re-checks every call (ipc-guard): this is not the
 * security boundary, it just gives each view the surface its role has.
 */
import { contextBridge, ipcRenderer } from 'electron';
import type { UiRole } from '../shared/contract';
import { allMethods, INVOKE, isEvent, roleHas } from './api';

export function buildBridge(role: UiRole): Record<string, Record<string, unknown>> {
  const bridge: Record<string, Record<string, unknown>> = {};
  for (const method of allMethods()) {
    if (!roleHas(role, method)) continue;
    const [area, name] = method.split('.') as [string, string];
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
  return bridge;
}

export function expose(role: UiRole): void {
  contextBridge.exposeInMainWorld('rp', buildBridge(role));
}
