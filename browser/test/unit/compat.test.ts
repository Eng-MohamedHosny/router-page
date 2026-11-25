import { describe, it, expect, vi } from 'vitest';
import { createCompat, detectCapabilities, navigationUrl, type ElectronLike } from '../../src/main/compat.ts';

/** Minimal fakes of the two Electron API generations. */
function fakeView(kind: string) {
  return class {
    kind = kind;
    webContents = makeWebContents();
    bounds: unknown;
    constructor(public options: unknown) {}
    setBounds(b: unknown) {
      this.bounds = b;
    }
  };
}
function makeWebContents(withHistory = false) {
  const handlers = new Map<string, (...a: unknown[]) => void>();
  const wc: Record<string, unknown> = {
    on: (ev: string, cb: (...a: unknown[]) => void) => handlers.set(ev, cb),
    handlers,
    destroyed: false,
    isDestroyed() {
      return this.destroyed as boolean;
    },
    close: vi.fn(function (this: { destroyed: boolean }) {
      this.destroyed = true;
    }),
    canGoBack: () => true,
    canGoForward: () => false,
    goBack: vi.fn(),
    goForward: vi.fn(),
  };
  if (withHistory) {
    wc.navigationHistory = { canGoBack: () => false, canGoForward: () => true, goBack: vi.fn(), goForward: vi.fn() };
  }
  return wc as never;
}

const modernElectron = (): ElectronLike => ({ WebContentsView: fakeView('wcv') as never, BrowserView: fakeView('bv') as never });
// Electron 22 ALSO exports a WebContentsView class (experimental, unusable: no win.contentView).
const legacyElectron = (): ElectronLike => ({ WebContentsView: fakeView('wcv') as never, BrowserView: fakeView('bv') as never });

describe('compat: capability detection', () => {
  it('uses WebContentsView from Electron 30 and BrowserView before, even if 22 exports a WebContentsView class', () => {
    expect(detectCapabilities(modernElectron(), { electron: '42.11.18' }).webContentsView).toBe(true);
    expect(detectCapabilities(legacyElectron(), { electron: '22.3.27' }).webContentsView).toBe(false);
    expect(detectCapabilities({ BrowserView: fakeView('bv') as never }, { electron: '42.11.18' }).webContentsView).toBe(false);
  });
  it('will-frame-navigate exists from Electron 25', () => {
    expect(detectCapabilities(modernElectron(), { electron: '42.11.18' }).willFrameNavigate).toBe(true);
    expect(detectCapabilities(legacyElectron(), { electron: '22.3.27' }).willFrameNavigate).toBe(false);
    expect(detectCapabilities(legacyElectron(), { electron: '25.0.0' }).willFrameNavigate).toBe(true);
  });
  it('throws a clear error when neither view class exists', () => {
    expect(() => createCompat({}, { electron: '42.0.0' })).toThrow(/Neither WebContentsView nor BrowserView/);
  });
});

describe('compat: views', () => {
  it('modern: WebContentsView attached/removed through win.contentView; webContents closed on destroy', () => {
    const c = createCompat(modernElectron(), { electron: '42.11.18' });
    const v = c.createView({ sandbox: true });
    expect(v.kind).toBe('WebContentsView');
    const contentView = { addChildView: vi.fn(), removeChildView: vi.fn() };
    const win = { contentView, isDestroyed: () => false } as never;
    c.attachView(win, v);
    expect(contentView.addChildView).toHaveBeenCalledWith(v.native);
    c.destroyView(win, v);
    expect(contentView.removeChildView).toHaveBeenCalledWith(v.native);
    expect((v.webContents as unknown as { close: () => void }).close).toHaveBeenCalled();
  });
  it('legacy: BrowserView through addBrowserView/removeBrowserView; webContents destroyed explicitly', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const v = c.createView({ sandbox: true });
    expect(v.kind).toBe('BrowserView');
    const win = { addBrowserView: vi.fn(), removeBrowserView: vi.fn(), isDestroyed: () => false } as never;
    c.attachView(win, v);
    expect((win as never as { addBrowserView: unknown }).addBrowserView).toHaveBeenCalledWith(v.native);
    c.destroyView(win, v);
    expect((win as never as { removeBrowserView: unknown }).removeBrowserView).toHaveBeenCalledWith(v.native);
    expect((v.webContents as unknown as { close: () => void }).close).toHaveBeenCalled();
  });
  it('destroyView falls back to destroy() when close() does not destroy, and tolerates a destroyed window', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const v = c.createView({});
    const wc = v.webContents as unknown as { close: () => void; destroy: () => void; isDestroyed: () => boolean; destroyed: boolean };
    wc.close = vi.fn(); // does nothing
    wc.destroy = vi.fn(() => (wc.destroyed = true));
    expect(() => c.destroyView({ isDestroyed: () => true } as never, v)).not.toThrow();
    expect(wc.destroy).toHaveBeenCalled();
  });
});

describe('compat: navigation history', () => {
  it('uses webContents.navigationHistory when present (Electron 32+)', () => {
    const c = createCompat(modernElectron(), { electron: '42.11.18' });
    const wc = makeWebContents(true);
    const h = c.history(wc);
    expect(h.canGoBack()).toBe(false);
    expect(h.canGoForward()).toBe(true);
    h.goBack();
    expect((wc as never as { navigationHistory: { goBack: unknown } }).navigationHistory.goBack).toHaveBeenCalled();
  });
  it('falls back to canGoBack/goBack on Electron 22', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const wc = makeWebContents(false);
    const h = c.history(wc);
    expect(h.canGoBack()).toBe(true);
    expect(h.canGoForward()).toBe(false);
    h.goForward();
    expect((wc as never as { goForward: unknown }).goForward).toHaveBeenCalled();
  });
});

describe('compat: navigation events', () => {
  it('navigationUrl reads the 2nd argument (Electron 22) OR event.url (42)', () => {
    expect(navigationUrl({}, 'http://192.168.1.1/')).toBe('http://192.168.1.1/');
    expect(navigationUrl({ url: 'http://10.0.0.1/' }, undefined)).toBe('http://10.0.0.1/');
    expect(navigationUrl({ url: 'http://a/' }, 'http://b/')).toBe('http://b/');
    expect(navigationUrl({}, undefined)).toBe('');
  });
  it('legacy: handler sees the URL passed positionally (event.url is undefined) for will-navigate and will-redirect, no will-frame-navigate', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const wc = makeWebContents() as never as { handlers: Map<string, (...a: unknown[]) => void> };
    const seen: Array<[string, string]> = [];
    c.onNavigationAttempt(wc as never, (_e, url, kind) => seen.push([kind, url]));
    expect([...wc.handlers.keys()].sort()).toEqual(['will-navigate', 'will-redirect']);
    wc.handlers.get('will-navigate')!({ preventDefault() {} }, 'https://example.com/');
    wc.handlers.get('will-redirect')!({ preventDefault() {} }, 'http://192.168.1.1/x');
    expect(seen).toEqual([
      ['navigate', 'https://example.com/'],
      ['redirect', 'http://192.168.1.1/x'],
    ]);
  });
  it('modern: URL on the event; will-frame-navigate is registered too', () => {
    const c = createCompat(modernElectron(), { electron: '42.11.18' });
    const wc = makeWebContents() as never as { handlers: Map<string, (...a: unknown[]) => void> };
    const seen: Array<[string, string]> = [];
    c.onNavigationAttempt(wc as never, (_e, url, kind) => seen.push([kind, url]));
    expect([...wc.handlers.keys()].sort()).toEqual(['will-frame-navigate', 'will-navigate', 'will-redirect']);
    wc.handlers.get('will-navigate')!({ url: 'https://example.com/', preventDefault() {} });
    wc.handlers.get('will-frame-navigate')!({ url: 'http://10.0.0.5/', preventDefault() {} });
    expect(seen).toEqual([
      ['navigate', 'https://example.com/'],
      ['frame-navigate', 'http://10.0.0.5/'],
    ]);
  });
  it('the handler can veto: preventDefault reaches the real event', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const wc = makeWebContents() as never as { handlers: Map<string, (...a: unknown[]) => void> };
    c.onNavigationAttempt(wc as never, (e, url) => {
      if (url.startsWith('https://')) e.preventDefault();
    });
    const ev = { preventDefault: vi.fn() };
    wc.handlers.get('will-navigate')!(ev, 'https://example.com/');
    expect(ev.preventDefault).toHaveBeenCalled();
  });
});

describe('compat: router preload strategy (subframes, router only)', () => {
  it('modern: a session-level frame preload; sub-frames need nodeIntegrationInSubFrames too (measured on Electron 42)', () => {
    const c = createCompat(modernElectron(), { electron: '42.11.18' });
    const registerPreloadScript = vi.fn();
    const plan = c.installRouterPreload({ registerPreloadScript } as never, 'C:/app/preload/router-shims.js');
    expect(registerPreloadScript).toHaveBeenCalledWith({ type: 'frame', filePath: 'C:/app/preload/router-shims.js' });
    expect(plan).toEqual({ mode: 'session-script', webPreferences: { nodeIntegrationInSubFrames: true } });
  });
  it('legacy: preload + nodeIntegrationInSubFrames in webPreferences (no node integration itself)', () => {
    const c = createCompat(legacyElectron(), { electron: '22.3.27' });
    const plan = c.installRouterPreload({} as never, 'C:/app/preload/router-shims.js');
    expect(plan.mode).toBe('web-preferences');
    expect(plan.webPreferences).toEqual({ preload: 'C:/app/preload/router-shims.js', nodeIntegrationInSubFrames: true });
    expect(plan.webPreferences).not.toHaveProperty('nodeIntegration');
  });
});
