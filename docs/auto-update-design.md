# Auto-update design (desktop), agreed with Neon on 2026-11-28

Status: AGREED after 2 rounds (the Linux debate thread id is in HANDOFF-desktop.md). Implementation is WS13.

## 1. Feed and channel layout
- The feed is a separate **public releases-only** repo `<owner>/<releasesRepo>`. The source repo stays private.
- The repo is baked in at build time as `UPDATE_REPO`. If `UPDATE_REPO` is empty or no public key is baked in, the updater is fully **disabled**.
- Every release carries BOTH channel envelopes. `release-sign.mjs` refuses to emit only one. For a one-channel hotfix, re-publish the other channel's envelope unchanged.
- To check, the client fetches `https://github.com/<repo>/releases/latest/download/latest-<channel>.json`.
- Assets always come from the pinned tag, `https://github.com/<repo>/releases/download/<tag>/<name>`, never from `/latest/`.

## 2. Signed envelope and manifest
- The envelope is one file, at most 64 KB: `{ v:1, keyId, payload:"<base64 manifest JSON>", sig:"<base64 Ed25519>" }`.
- To verify, call `crypto.verify(null, concat(utf8("RouterPage-Update-Manifest-v1\n"), payloadBytes), keys.get(keyId), sig)`:
  - the sig must be exactly 64 bytes;
  - keys come from the baked `packaging/update-keys.json` (keyId → public key), looked up with a `Map` or `Object.hasOwn`.
- The manifest is `{ schema:1, appId, channel, arch, version, tag, releasedAt, notesUrl?, assets:{ portable:{name,size,sha256}, installer:{name,size,sha256} } }`.
- Validation:
  - `appId` is `org.routerpage.browser` (modern) or `org.routerpage.browser.legacy` (legacy).
  - `channel` and `arch` (x64 / ia32) must match the running build.
  - `version` is strict `MAJOR.MINOR.PATCH`, with no prerelease, and is strictly greater than the app version.
  - `tag` equals `v${version}`.
  - `name` matches `^[A-Za-z0-9._-]+$`, contains no `..`, and ends in `.exe` (installer) or `.zip` (portable).
  - `sha256` is 64 lowercase hex characters.
  - `size` is an integer from 1 to 200 MiB.
  - `notesUrl` is parsed with `new URL()`. Its origin must be `https://github.com`, with no userinfo or port and a path under `/<repo>/releases/`. Only main opens it.
  - Unknown fields are ignored. There is no `minVersion`.

## 3. Network isolation
- `sessions.updater = session.fromPartition('updater')`, set up in security.ts:
  - `denyAllPermissions`;
  - default Chromium TLS, with no verify proc;
  - the system proxy, never the router proxy;
  - never attached to a WebContents;
  - an `onBeforeRequest` allowlist as defence in depth.
- Requests use `net.request({ session, redirect:'manual', useSessionCookies:false })`, which works on Electron 22.
- Every redirect hop is checked on the parsed URL:
  - https only, with no userinfo, and the port empty or 443;
  - the host must be one of {github.com, objects.githubusercontent.com, release-assets.githubusercontent.com};
  - on github.com, the path must start with `/<repo>/releases/`;
  - at most 5 hops;
  - the final status must be 200.
- Byte caps are enforced per chunk: 64 KB for the envelope, and `min(200 MiB, expected size)` for an asset.
- Timeouts: 15 s for the manifest, 30 s stall, 10 min total.
- `app.on('login')` calls `callback()` unless `wc && wc.session === router`.

## 4. Download, verification and cleanup
- Background checks are **check-only**. A download starts only when the user asks for it, and it can be cancelled.
- The download streams to `<userData>/updates/<name>.part`, computing the SHA-256 and the byte count as it goes. When both match: fsync, close and rename. When anything goes wrong, the `.part` file is deleted.
- Before apply, before reveal, and before reusing a cached file, the updater re-checks:
  - the size and SHA-256 against the verified manifest in memory;
  - that `lstat` shows no symlink or reparse point;
  - that the realpath is inside `realpath(<userData>/updates)`.
- On startup, it deletes `.part` files and cached files for versions at or below the current one. ENOSPC and other IO errors move to the error state and trigger cleanup.

## 5. Apply
- **Installed:**
  - A single-flight lock prevents two installers.
  - Spawn the installer with `['/S','--updated','--force-run']` and `{detached, shell:false, windowsHide, stdio:'ignore'}`, then `.unref()`, flush the settings, and call `app.quit()`.
  - With electron-builder's assisted NSIS, `--force-run` is required for the relaunch, and `--updated` is required for the graceful wait.
  - If the spawn fails: release the lock, move to the error state, and keep the app running.
- **Portable:** no self-replace. Call `shell.showItemInFolder(verifiedZip)` (never `openPath`) and show short instructions.

## 6. Test overrides
- The feed URL, test public key and loopback `http://127.0.0.1:<port>` overrides are honoured ONLY when `!app.isPackaged && config.testMode`.

## 7. IPC and state
- **chrome role:** `updater.getState` and `updater.onChange`. Clicking the notice navigates to Settings → About.
- **page role:** getState, onChange, checkNow, download, cancel, apply, reveal, openNotes.
- **overlay role:** none.
- `onChange` replays the current state on subscribe.
- States are `disabled | idle | checking | available | downloading(pct) | ready | error(msg)`.
  - `checkNow` and `download` are single-flight.
  - `before-quit` aborts requests and clears timers.

## 8. Settings and schedule
- `autoCheckUpdates: boolean`, default true. Only the page role can edit it; it isn't part of `settings.set:appearance`.
- The timers are `.unref()`'d: the first check runs 60 s after start, then every 24 h. Toggling the setting starts or stops them.

## 9. Release tooling
- `scripts/release-keygen.mjs`:
  - it won't write inside the git work tree or overwrite an existing key;
  - it supports a passphrase-encrypted PKCS#8 key;
  - it prints the keyId and the public key for `packaging/update-keys.json`.
- `scripts/release-sign.mjs`: it reads both channels' dist outputs, computes the sizes and hashes, and writes both envelopes. The key path comes only from argv or env.
- `.gitignore` blocks `*.pem` and `*.key`.
- The owner's release steps are in `docs/auto-update.md`.

## 10. Diagnostics and Win7
- The updater state goes into `selftest.log` and the Copy report.
- TLS errors (for example, the Chromium 108 root store on Win7) fail closed, with a "download manually from the releases page" message.

## 11. Tests
- **Unit:** the envelope and manifest (valid input and every reject case), the domain prefix, semver, the redirect validator, path containment, state-machine concurrency, and override gating.
- **Windows e2e later:** a loopback mock feed on an unpackaged test build, plus a silent NSIS upgrade and relaunch.

## Owner actions needed before it goes live
1. Create the public releases-only repo.
2. Run `release-keygen` on his PC and keep the private key off the repo.
3. Commit the public key into `packaging/update-keys.json` and set `UPDATE_REPO`.
