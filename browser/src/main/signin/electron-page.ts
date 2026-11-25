/**
 * The router view's main frame as a `LoginPage`. Scripts run once through the DevTools protocol
 * (the same debugger session the shim injector uses); nothing is registered or left in the page.
 */
import type { WebContents } from 'electron';
import type { LoginPage, PageNavigation } from './session';

export function electronLoginPage(wc: WebContents): LoginPage {
  return {
    url: () => (wc.isDestroyed() ? '' : wc.getURL()),

    async evaluate(script) {
      if (!wc.debugger.isAttached()) wc.debugger.attach('1.3');
      // no sessionId and no contextId: the default context of the main frame, never a subframe
      const r = (await wc.debugger.sendCommand('Runtime.evaluate', {
        expression: script,
        returnByValue: true,
        silent: true,
      })) as { result?: { value?: unknown }; exceptionDetails?: unknown };
      if (r.exceptionDetails) throw new Error('the page script failed');
      return r.result?.value;
    },

    nextNavigation(timeoutMs) {
      return new Promise<PageNavigation | null>((resolve) => {
        let status: number | undefined;
        let done = false;
        const finish = (value: PageNavigation | null) => {
          if (done) return;
          done = true;
          clearTimeout(timer);
          if (!wc.isDestroyed()) {
            wc.removeListener('did-navigate', onNavigate);
            wc.removeListener('did-finish-load', onFinish);
            wc.removeListener('did-navigate-in-page', onInPage);
            wc.removeListener('did-fail-load', onFail);
          }
          resolve(value);
        };
        const onNavigate = (_e: unknown, _url: string, httpResponseCode: number) => {
          status = httpResponseCode;
        };
        // a finished load counts only after a navigation committed since we started listening
        const onFinish = () => {
          if (status !== undefined) finish({ url: wc.getURL(), httpStatus: status });
        };
        const onInPage = (_e: unknown, url: string, isMainFrame: boolean) => {
          if (isMainFrame) finish({ url, httpStatus: 200 });
        };
        const onFail = (_e: unknown, code: number, _d: string, url: string, isMainFrame: boolean) => {
          if (isMainFrame && code !== -3) finish({ url, httpStatus: 599 });
        };
        const timer = setTimeout(() => finish(null), timeoutMs);
        wc.on('did-navigate', onNavigate);
        wc.on('did-finish-load', onFinish);
        wc.on('did-navigate-in-page', onInPage);
        wc.on('did-fail-load', onFail);
      });
    },
  };
}
