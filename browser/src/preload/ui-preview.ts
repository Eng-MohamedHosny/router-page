/**
 * Sandboxed preload for the print preview tab (`print-preview.html`).
 * Exposes ONLY `window.rpPreview` — never `window.rp`, `electron`, `require`, or `process`.
 * Main verifies every IPC sender via `isTrustedSender` against registered preview views.
 */
import { contextBridge, ipcRenderer } from 'electron';
import type { PreviewBridge, PreviewTheme, PrintOptions } from '../shared/print-preview';

const bridge: PreviewBridge = {
  getData: () => ipcRenderer.invoke('rp-preview:get-data'),
  updateOptions: (options: PrintOptions) => ipcRenderer.invoke('rp-preview:update-options', options),
  print: (options: PrintOptions) => ipcRenderer.invoke('rp-preview:print', options),
  savePdf: () => ipcRenderer.invoke('rp-preview:save-pdf'),
  onTheme: (cb: (theme: PreviewTheme) => void) => {
    const listener = (_e: unknown, theme: PreviewTheme) => cb(theme);
    ipcRenderer.on('rp-preview:theme', listener);
    return () => void ipcRenderer.removeListener('rp-preview:theme', listener);
  },
  onSourceClosed: (cb: () => void) => {
    const listener = () => cb();
    ipcRenderer.on('rp-preview:source-closed', listener);
    return () => void ipcRenderer.removeListener('rp-preview:source-closed', listener);
  },
};

contextBridge.exposeInMainWorld('rpPreview', bridge);
