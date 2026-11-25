# HG531 findings

Status: **stub**. Automated findings below are filled in; the post-login findings need the manual M0 check.

## Automated results (no login, read-only)

Run on 2026-11-25 with `npm run test:hg531` (from `browser/`) against `http://192.168.1.250`:

| Check | Result |
|---|---|
| `http://192.168.1.250/` | `307 Location: https://192.168.1.250/` followed by the app |
| Upstream TLS via the in-app proxy | ladder **rung 1** (TLS 1.0-1.2 offered) -> **TLSv1.1**, cipher **AES256-SHA** |
| Upstream certificate | `CN=mediarouter.home`, expired 2026-07-09, hostname mismatch (shown in the toolbar as `expired, hostname-mismatch`) |
| Login page renders | `#txt_Username` present; page loaded `/js/util.js` and its images without errors |
| `GET /html/ajaxref/updatachallangeajax.asp` | `200`, 23-byte body |

The page loaded all its sub-resources (`/js/util.js`, `/lang/footer.res`, ~20 images) over parallel CONNECT tunnels without trouble.

## Manual M0 check

Goal: log in to the real router with the built app, look at the post-login pages, and tell us which
IE-era behaviour they depend on. This decides the IE-compat shim list for M3. **Nothing is stored by the
app**: cookies live in an in-memory session partition and are gone when you close the window.
Do **not** change settings on pages other than the one listed in step 6.

### 1. Build and start

From a terminal in the repository (Windows 11, Node 24+):

```powershell
cd browser
npm install
npm run build
npm start
```

`npm start` rebuilds and opens the window. (The packaged build will come with M4.)

### 2. Open the router

Type `192.168.1.250` into the address bar and press Enter (or click **Go**). The app tries `http://` first
and follows the router's own redirect to `https://`.

Expected readout under the address bar (the diagnostics line):

```
legacy TLS rung 1 - TLSv1.1 - AES256-SHA - cert: expired, hostname-mismatch
```

If it differs (a different rung, or an error text), copy that line: it is the most useful data point.

### 3. Log in

Enter the router username/password yourself. Nothing is saved.

### 4. Visit these pages (WLAN, WAN, System)

For each one, note whether it **renders fully**, whether any **button/menu does nothing**, and whether the
page shows an **ActiveX/Flash/"please use Internet Explorer"** message:

- **WLAN**: basic settings (SSID, channel, security) and the advanced page if there is one.
- **WAN**: connection/PPPoE settings and the status page.
- **System**: device info/status, user management, time, and the maintenance page (backup/restore/firmware
  are **only to be looked at, not run**).

### 5. Collect data from DevTools

Open DevTools for the router page: press **F12** (or **Ctrl+Shift+I**) while the router page has focus.
(If the keystroke does nothing, tell us; a debug menu entry will be added in M2.)

On each page above:

1. **Console tab**: copy any red errors (e.g. `ActiveXObject is not defined`, `attachEvent is not a function`,
   `showModalDialog ...`, `document.all ...`). A screenshot of the console is fine.
2. **Network tab** (tick *Preserve log*): note any request that is **red/failed**, or any **status other
   than 200/304**, and any request that goes to a **public host** (a `cdn`/Google fonts etc.): the app blocks
   public scripts by design.
3. **Sources/Search (Ctrl+Shift+F)**: search the page's scripts for `attachEvent`, `showModalDialog`,
   `createPopup`, `ActiveXObject`, `document.all`, `window.event`, `execScript`, and `document.write(`; list
   which files contain them (file names are enough).
4. **Frames**: if the page uses a `<frameset>`, note whether every frame loads (menu, top bar, content).

### 6. One harmless setting (optional)

If you are comfortable doing so, change one trivial setting that is easy to revert (for example the WLAN
description/SSID *hint* text, or the device description), save it, and confirm the router shows the
change after a reload. Then change it back. Note **whether Save/Apply worked** and whether the router
asked for a reboot.

### 7. What to report back

Paste these into the issue/conversation (remove your password; the report should contain no credentials):

1. The diagnostics line from step 2 (and again after login, if it changed).
2. For each of WLAN, WAN, System: *renders fully / partly / broken*, plus the console errors from step 5.1.
3. The list of files and API names found in step 5.3.
4. Failed/odd requests from step 5.2.
5. Whether the harmless setting in step 6 saved correctly.
6. Anything that looked wrong visually (garbled Chinese/Arabic text is **expected** for the GB2312-in-latin1
   parts and is worth noting only if it blocks use).

## Post-login findings (to be filled in)

| Area | Renders | IE-only APIs seen | Failed requests | Notes |
|---|---|---|---|---|
| WLAN | | | | |
| WAN | | | | |
| System | | | | |

Shim decisions for M3 (derived from the table above):

- [ ] `attachEvent` / `detachEvent`
- [ ] `createPopup`
- [ ] `showModalDialog`
- [ ] other
