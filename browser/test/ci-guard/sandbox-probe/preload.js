const { ipcRenderer } = require('electron');
ipcRenderer.send('probe', { sandboxed: process.sandboxed === true, contextIsolated: process.contextIsolated === true });
