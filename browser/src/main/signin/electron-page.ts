/**
 * The router view's main frame as a `LoginPage`. Scripts run once through the DevTools protocol
 * (the same debugger session the shim injector uses); nothing is registered or left in the page.
 *
 * Credentials travel only as Runtime.callFunctionOn argument values, never inside script source, and
 * no error here repeats the script, the arguments or the protocol's own message.
 */
import type { WebContents } from 'electron';
import type { LoginPage, PageNavigation } from './session';

interface Evaluation {
  result?: { value?: unknown; objectId?: string };
  exceptionDetails?: unknown;
}

const FAILED = 'the page script failed';

export function electronLoginPage(wc: WebContents): LoginPage {
  /** no sessionId and no contextId: the default context of the main frame, never a subframe */
  const send = async (method: string, params: Record<string, unknown>): Promise<Evaluation> => {
    try {
      if (!wc.debugger.isAttached()) wc.debugger.attach('1.3');
      const r = (await wc.debugger.sendCommand(method, params)) as Evaluation;
      if (!r.exceptionDetails) return r;
    } catch {
      /* rethrown below without the details */
    }
    throw new Error(FAILED);
  };

  return {
    url: () => (wc.isDestroyed() ? '' : wc.getURL()),

    async evaluate(script) {
      return (await send('Runtime.evaluate', { expression: script, returnByValue: true, silent: true })).result?.value;
    },

    async call(functionDeclaration, args) {
      // the main frame's global object; if the page navigates now, the call below fails instead of
      // reaching the next document
      const objectId = (await send('Runtime.evaluate', { expression: 'globalThis', silent: true })).result?.objectId;
      if (!objectId) throw new Error(FAILED);
      try {
        const r = await send('Runtime.callFunctionOn', {
          objectId,
          functionDeclaration,
          arguments: args.map((value) => ({ value })),
          returnByValue: true,
          awaitPromise: true,
          silent: true,
        });
        return r.result?.value;
      } finally {
        void wc.debugger.sendCommand('Runtime.releaseObject', { objectId }).catch(() => {});
      }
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
