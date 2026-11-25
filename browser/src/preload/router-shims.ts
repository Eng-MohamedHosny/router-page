/**
 * Preload for ROUTER frames (main frame, sub-frames, popups): the home of the additive IE shims
 * (browser-plan 5.3, M3). It is deliberately free of imports: in particular it never touches
 * `electron`, so router content gets ZERO IPC. Do not add an `ipcRenderer`/`contextBridge` use here.
 *
 * Until the shims land it only carries a probe the tests use to prove the preload reached every
 * frame (a DOM attribute, so no main-world API is added), and only when the app was started with
 * test hooks (`--rp-shim-probe` arrives through webPreferences.additionalArguments).
 *
 * NOTE for the shims (M3): this script runs once per WINDOW object, not once per document. A frame's
 * initial about:blank window is reused by a same-origin navigation, so the preload can run against
 * the empty initial document and never again for the real one (seen under CPU load on Electron 22).
 * Shims must therefore patch what survives (window, prototypes), and per-document work must hook
 * window-level events (DOMContentLoaded / load bubble to the persistent window), never `document`.
 */
(() => {
  try {
    if (!process.argv.includes('--rp-shim-probe')) return;
    // `document` is re-read on every call: the window (and this script) outlives the document.
    const mark = (): boolean => {
      const el = window.document.documentElement;
      if (el) el.setAttribute('data-rp-shim', '1');
      return !!el;
    };
    if (!mark()) {
      const mo = new MutationObserver(() => {
        if (mark()) mo.disconnect();
      });
      mo.observe(document, { childList: true });
    }
    window.addEventListener('DOMContentLoaded', mark);
    window.addEventListener('load', mark);
  } catch {
    /* a preload must never break the page */
  }
})();
