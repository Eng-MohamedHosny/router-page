// Sandbox probe / gate (docs/platform-plan.md section 1): starts the channel's Electron, opens a
// SANDBOXED window and fails if the renderer crashes or is not actually sandboxed.
//   electron test/ci-guard/sandbox-probe        (env PROBE_OUT=<file> receives one JSON result)
// Electron 43-45 on this Windows build crashed every sandboxed renderer (0x80000003); 22 and 40-42 are fine.
const { app, BrowserWindow, ipcMain } = require('electron');
const fs = require('node:fs');
const path = require('node:path');

const out = process.env.PROBE_OUT;
let finished = false;
function done(result) {
  if (finished) return;
  finished = true;
  const full = { electron: process.versions.electron, chromium: process.versions.chrome, arch: process.arch, ...result };
  try {
    if (out) fs.writeFileSync(out, JSON.stringify(full));
  } catch {}
  app.exit(result.ok ? 0 : 1);
}

let report;
let crashed;
ipcMain.on('probe', (_e, r) => (report = r));

app.whenReady().then(async () => {
  const win = new BrowserWindow({
    show: false,
    webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false, preload: path.join(__dirname, 'preload.js') },
  });
  win.webContents.on('render-process-gone', (_e, d) => (crashed = `${d.reason} (exit ${d.exitCode})`));
  try {
    await win.loadURL('data:text/html,<title>probe</title><p>probe</p>');
    await new Promise((r) => setTimeout(r, 1500)); // late crashes show up shortly after load
    const two = await win.webContents.executeJavaScript('1 + 1');
    const pid = win.webContents.getOSProcessId();
    const ok = !crashed && two === 2 && pid > 0 && report?.sandboxed === true;
    done({ ok, crashed, sandboxed: report?.sandboxed ?? null, rendererPid: pid, error: ok ? undefined : crashed ? `renderer crashed: ${crashed}` : 'renderer not sandboxed or not responding' });
  } catch (e) {
    done({ ok: false, crashed, error: String(e && e.message ? e.message : e) });
  }
});
setTimeout(() => done({ ok: false, error: 'timeout: no result after 30 s', crashed }), 30000);
