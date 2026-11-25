# Backlog (agreed with the user, not yet planned/debated)

## Auto-update (requested 2026-11-25)
Users must receive updates when we ship fixes. Needs a planning + debate round before implementation.

Constraints known so far:
- The main download is a **portable .zip**, and electron-updater's built-in flow targets installers (NSIS). The portable build needs its own flow:
  1. check a release manifest (GitHub Releases)
  2. download the new zip
  3. **verify a signature** (e.g. Ed25519, key embedded in the app; we have no code-signing cert yet)
  4. swap the files via a small helper on restart
- **Two channels:** Modern (Electron 42 x64) and Legacy (Electron 22 ia32). Each gets its own feed, and a Legacy install must never receive a Modern build.
- The update check is the **only** public network access the app makes. It must run in the `ui`/main side with strict TLS, never through the router session or the proxy.
- Win7 Legacy: the update download uses Chromium's network stack (`net` module), not Schannel, so GitHub's TLS 1.2+ works.
- An offline-first UX: never block router access on the update check, and let the user postpone.

## UI redesign
The user is designing it in Claude Design. Implementation starts after the design is chosen.

Constraints the design must respect:
- **Legacy = Chromium 108:** avoid CSS newer than that (e.g. native CSS nesting needs 112+).
- **Arabic RTL first**, plus English.
- **Weak PCs:** no heavy blur, shadows or continuous animation.
- **Layout:** a fixed-height toolbar view on top + the router page below (two separate views).
- **Screens needed:**
  - start screen (auto-detected routers, recent, manual entry)
  - toolbar
  - diagnostics panel + copy report
  - error screens (offline, APIPA, wrong subnet, unreachable, ActiveX unsupported)
  - Legacy-channel badge
  - update prompt
  - app icon
