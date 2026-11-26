/**
 * The app's scrollbar look on router pages (the app's own screens get it from ui.css): pseudo-element rules
 * only, so nothing else on the page changes. Neutral greys, light or dark after the page's own background.
 * The router view keeps having no preload and no IPC; this is pushed from main.
 */
import { webFrameMain, type Event, type WebContents } from 'electron';

/** webkit pseudo-elements only: `scrollbar-color` / `-width` would override them from Chromium 121 on */
export function routerScrollbarCss(dark: boolean): string {
  const [thumb, hover, active] = dark
    ? ['rgba(196,206,220,.38)', 'rgba(196,206,220,.6)', 'rgba(196,206,220,.75)']
    : ['rgba(84,96,112,.42)', 'rgba(84,96,112,.65)', 'rgba(84,96,112,.8)'];
  return [
    '::-webkit-scrollbar { width: 12px; height: 12px; }',
    '::-webkit-scrollbar-track, ::-webkit-scrollbar-corner { background: transparent; }',
    '::-webkit-scrollbar-button { display: none; }',
    `::-webkit-scrollbar-thumb { background-color: ${thumb}; background-clip: padding-box; border: 3px solid transparent; border-radius: 6px; min-height: 40px; min-width: 40px; }`,
    `::-webkit-scrollbar-thumb:hover { background-color: ${hover}; border-width: 2px; }`,
    `::-webkit-scrollbar-thumb:active { background-color: ${active}; border-width: 2px; }`,
  ].join('\n');
}

/** Is the document's background dark? (no background of its own = the white default) */
const IS_DARK = `(() => {
  for (const e of [document.documentElement, document.body]) {
    if (!e) continue;
    const c = (getComputedStyle(e).backgroundColor.match(/[\\d.]+/g) || []).map(Number);
    if (c.length >= 3 && (c.length < 4 || c[3] > 0.5)) return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2] < 128;
  }
  return false;
})()`;

/** A style sheet adopted by a frame's document: no element is added to the page. */
const adopt = (css: string) => `try {
  const sheet = new CSSStyleSheet();
  sheet.replaceSync(${JSON.stringify(css)});
  document.adoptedStyleSheets = [...document.adoptedStyleSheets, sheet];
} catch {}`;

/** Styles every document the view shows from now on. */
export function styleRouterScrollbars(wc: WebContents, log: (m: string) => void): void {
  const failed = (e: unknown) => {
    if (!wc.isDestroyed()) log(`scrollbar style: ${(e as Error).message}`);
  };
  const dark = (run: (code: string) => Promise<unknown>): Promise<boolean> => run(IS_DARK).then(Boolean, () => false);
  wc.on('dom-ready', () => {
    // mainFrame, not wc.executeJavaScript: that one waits for the whole page to stop loading
    void dark((code) => wc.mainFrame.executeJavaScript(code))
      .then((isDark) => (wc.isDestroyed() ? undefined : wc.insertCSS(routerScrollbarCss(isDark), { cssOrigin: 'user' })))
      .catch(failed);
  });
  // insertCSS reaches the main frame only, and old router pages are often built from frames
  wc.on('did-frame-finish-load', (_e: Event, isMainFrame: boolean, processId: number, routingId: number) => {
    if (isMainFrame) return;
    const frame = webFrameMain.fromId(processId, routingId);
    if (!frame) return;
    void dark((code) => frame.executeJavaScript(code))
      .then((isDark) => frame.executeJavaScript(adopt(routerScrollbarCss(isDark))))
      .catch(failed);
  });
}
