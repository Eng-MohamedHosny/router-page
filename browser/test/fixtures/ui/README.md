# Placeholder UI pages (e2e only)

Stand-ins for the designer's `src/renderer/ui/public/{chrome,page,overlay}.html`, used while those
pages are built on another branch. They only record what main sends them (`window.__events`), so the
tests drive the app through the real preload, IPC and ipc-guard.

Loaded only when `ROUTERPAGE_UI=new` + `ROUTERPAGE_UI_DIR=test/fixtures/ui` on an unpackaged build
with test hooks. The shipped app always loads `dist/<channel>/ui/`.
