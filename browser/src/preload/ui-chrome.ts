/** Preload of the chrome view (tab strip + toolbar). */
import { ipcRenderer } from 'electron';
import { expose } from './bridge';

expose('chrome');

// For the self-test log: is THIS renderer really sandboxed (process.sandboxed is only defined in sandboxed preloads)?
ipcRenderer.send('rp:sandbox-report', { sandboxed: process.sandboxed === true, contextIsolated: process.contextIsolated === true });
