/**
 * Delivers the router shims (src/shims/router-shims.ts) through the DevTools protocol instead of a
 * preload script. With contextIsolation a preload lives in an isolated world (page scripts could never
 * see window.attachEvent & co) and runs once per WINDOW, not per document; the protocol's
 * Page.addScriptToEvaluateOnNewDocument (no worldName) runs in the MAIN world at document start, once
 * per document, in the main frame and every subframe of the process.
 *
 *  - runImmediately also runs it in the document that is already loaded (attach races, popups).
 *  - Cross-process (out-of-process iframe) subframes are covered by Target.setAutoAttach (flatten): the
 *    same script is registered on each attached iframe session.
 *  - If the debugger detaches (DevTools replaced it, a crash) it is attached again unless the contents are gone.
 *  - No preload and no nodeIntegrationInSubFrames on the router view: zero IPC by construction.
 */

export interface DebuggerLike {
  attach(protocolVersion?: string): void;
  isAttached(): boolean;
  sendCommand(method: string, params?: Record<string, unknown>, sessionId?: string): Promise<unknown>;
  on(event: 'detach', cb: (event: unknown, reason: string) => void): unknown;
  on(event: 'message', cb: (event: unknown, method: string, params: any, sessionId?: string) => void): unknown;
}
export interface ContentsLike {
  debugger: DebuggerLike;
  isDestroyed(): boolean;
}

export interface InjectorOptions {
  log?: (message: string) => void;
  retryDelayMs?: number;
  maxRetries?: number;
}

export interface Injector {
  /** Resolves once the script is registered (so the first navigation may start); never rejects. */
  ready: Promise<void>;
}

/** Wraps the bundled shim (an IIFE referencing `__RP_CFG`) with its config. Chrome 108 compatible output is the bundler's job. */
export function buildShimSource(shimJs: string, cfg: { probe: boolean }): string {
  return `(function(){var __RP_CFG=${JSON.stringify(cfg)};\n${shimJs}\n})();\n//# sourceURL=routerpage-shims.js`;
}

const AUTO_ATTACH = { autoAttach: true, waitForDebuggerOnStart: false, flatten: true };

export function attachShimInjector(wc: ContentsLike, source: string, opts: InjectorOptions = {}): Injector {
  const log = opts.log ?? (() => {});
  const delay = opts.retryDelayMs ?? 250;
  const maxRetries = opts.maxRetries ?? 8;
  const dbg = wc.debugger;
  let retries = 0;

  const register = async (sessionId?: string) => {
    await dbg.sendCommand('Page.enable', {}, sessionId);
    await dbg.sendCommand('Page.addScriptToEvaluateOnNewDocument', { source, runImmediately: true }, sessionId);
  };

  const start = async (): Promise<void> => {
    if (wc.isDestroyed()) return;
    try {
      if (!dbg.isAttached()) dbg.attach('1.3');
      await register();
      await dbg.sendCommand('Target.setAutoAttach', AUTO_ATTACH);
      retries = 0;
    } catch (e) {
      log(`shim injector: ${(e as Error).message}`);
      if (retries++ < maxRetries && !wc.isDestroyed()) {
        await new Promise((r) => setTimeout(r, delay));
        return start();
      }
      log('shim injector: giving up (shims will be missing on this contents)');
    }
  };

  dbg.on('message', (_e, method, params, sessionId) => {
    if (method !== 'Target.attachedToTarget') return;
    const childSession = params?.sessionId as string | undefined;
    if (!childSession) return;
    if (params?.targetInfo?.type === 'iframe') {
      void register(childSession)
        .then(() => dbg.sendCommand('Target.setAutoAttach', AUTO_ATTACH, childSession))
        .catch((e) => log(`shim injector (iframe target): ${(e as Error).message}`));
    } else {
      // workers etc. are not router documents: let go of them
      void dbg.sendCommand('Target.detachFromTarget', { sessionId: childSession }).catch(() => {});
    }
    void sessionId;
  });

  dbg.on('detach', (_e, reason) => {
    if (wc.isDestroyed()) return;
    log(`shim injector: debugger detached (${reason}); re-attaching`);
    retries = 0;
    setTimeout(() => void start(), delay);
  });

  return { ready: start() };
}
