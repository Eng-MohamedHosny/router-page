/**
 * Preload for ROUTER frames (main frame, sub-frames, popups): the home of the additive IE shims
 * (browser-plan 5.3, M3). It is deliberately free of imports: in particular it never touches
 * `electron`, so router content gets ZERO IPC. Do not add an `ipcRenderer`/`contextBridge` use here.
 *
 * Until the shims land it only carries a probe the tests use to prove the preload reached every
 * frame (a DOM attribute, so no main-world API is added), and only when the app was started with
 * test hooks (`--rp-shim-probe` arrives through webPreferences.additionalArguments).
 */
(() => {
  try {
    if (!process.argv.includes('--rp-shim-probe')) return;
    const mark = () => document.documentElement?.setAttribute('data-rp-shim', '1');
    mark();
    document.addEventListener('readystatechange', mark);
  } catch {
    /* a preload must never break the page */
  }
})();
