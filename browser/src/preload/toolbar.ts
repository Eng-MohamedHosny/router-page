import { contextBridge, ipcRenderer } from 'electron';

/** Narrow bridge for the toolbar page: four commands in, two event streams out. */
contextBridge.exposeInMainWorld('rp', {
  go: (input: string) => ipcRenderer.send('rp:go', String(input)),
  back: () => ipcRenderer.send('rp:back'),
  forward: () => ipcRenderer.send('rp:forward'),
  reload: () => ipcRenderer.send('rp:reload'),
  onState: (cb: (s: unknown) => void) => ipcRenderer.on('rp:state', (_e, s) => cb(s)),
  onDiagnostics: (cb: (text: string) => void) => ipcRenderer.on('rp:diagnostics', (_e, t) => cb(String(t))),
});

// For the self-test log: is THIS renderer really sandboxed (process.sandboxed is only defined in sandboxed preloads)?
ipcRenderer.send('rp:sandbox-report', { sandboxed: process.sandboxed === true, contextIsolated: process.contextIsolated === true });
