/**
 * IE-compat shims for ROUTER pages (browser-plan 5.3, M3). Delivered by the main process through the
 * DevTools protocol (Page.addScriptToEvaluateOnNewDocument, no worldName) so the code runs in the page's
 * MAIN world, at document start, once per document, in every frame. There is NO preload on router
 * frames, hence no IPC of any kind reachable from router content.
 *
 * Rules for the real shims: additive only (never make document.all truthy, never define ActiveXObject),
 * define a thing only when it is absent, and keep everything inside try/catch.
 *
 * Today it only carries a probe used by the tests (`probe` is true only when the app runs with test hooks).
 * NOTE: Chromium may reuse a frame's/popup's initial about:blank window for a same-origin navigation; the
 * protocol then does not run the new-document script again for the real document. Shims must therefore patch
 * what survives (window, prototypes) and do per-document work from window-level events (DOMContentLoaded /
 * load bubble to the persistent window), never from `document` listeners.
 * `__RP_CFG` is declared by the wrapper built in src/main/shim-injector.ts.
 */
declare const __RP_CFG: { probe: boolean };

(() => {
  try {
    if (!__RP_CFG.probe) return;
    // visible to the page's own scripts (proves main-world delivery)
    (window as unknown as Record<string, unknown>).__rpShimProbe = true;
    const mark = (): boolean => {
      const el = document.documentElement;
      if (el) el.setAttribute('data-rp-shim', '1');
      return !!el;
    };
    if (!mark()) {
      // document start: <html> does not exist yet
      const mo = new MutationObserver(() => {
        if (mark()) mo.disconnect();
      });
      mo.observe(document, { childList: true });
    }
    // window reuse (see the note above): re-mark whichever document is current when it finishes parsing
    window.addEventListener('DOMContentLoaded', mark);
    window.addEventListener('load', mark);
  } catch {
    /* a shim must never break the page */
  }
})();
