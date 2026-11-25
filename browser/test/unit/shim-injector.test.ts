import { describe, it, expect, vi } from 'vitest';
import vm from 'node:vm';
import { attachShimInjector, buildShimSource, type ContentsLike } from '../../src/main/shim-injector.ts';

function fake() {
  const calls: Array<{ method: string; params?: any; sessionId?: string }> = [];
  const handlers: Record<string, (...a: any[]) => void> = {};
  let attached = false;
  let destroyed = false;
  const dbg = {
    attach: vi.fn(() => {
      attached = true;
    }),
    isAttached: () => attached,
    sendCommand: vi.fn(async (method: string, params?: any, sessionId?: string) => {
      calls.push({ method, params, sessionId });
      return {};
    }),
    on: (ev: string, cb: (...a: any[]) => void) => void (handlers[ev] = cb),
  };
  const wc: ContentsLike = { debugger: dbg as never, isDestroyed: () => destroyed };
  return { wc, dbg, calls, handlers, setDestroyed: (v: boolean) => (destroyed = v), detach: () => (attached = false) };
}

describe('shim injector (DevTools protocol, main world)', () => {
  it('attaches protocol 1.3 and registers the script WITHOUT a worldName, runImmediately, then auto-attach', async () => {
    const f = fake();
    await attachShimInjector(f.wc, 'SRC').ready;
    expect(f.dbg.attach).toHaveBeenCalledWith('1.3');
    expect(f.calls.map((c) => c.method)).toEqual(['Page.enable', 'Page.addScriptToEvaluateOnNewDocument', 'Target.setAutoAttach']);
    const add = f.calls[1]!.params;
    expect(add).toEqual({ source: 'SRC', runImmediately: true });
    expect('worldName' in add).toBe(false);
    expect(f.calls[2]!.params).toEqual({ autoAttach: true, waitForDebuggerOnStart: false, flatten: true });
  });

  it('registers the same script on attached cross-process iframe sessions and lets go of workers', async () => {
    const f = fake();
    await attachShimInjector(f.wc, 'SRC').ready;
    f.calls.length = 0;
    f.handlers.message!({}, 'Target.attachedToTarget', { sessionId: 'S1', targetInfo: { type: 'iframe' } });
    f.handlers.message!({}, 'Target.attachedToTarget', { sessionId: 'W1', targetInfo: { type: 'worker' } });
    await new Promise((r) => setTimeout(r, 10));
    expect(f.calls).toContainEqual({ method: 'Page.addScriptToEvaluateOnNewDocument', params: { source: 'SRC', runImmediately: true }, sessionId: 'S1' });
    expect(f.calls.find((c) => c.method === 'Target.setAutoAttach' && c.sessionId === 'S1')).toBeTruthy();
    expect(f.calls).toContainEqual({ method: 'Target.detachFromTarget', params: { sessionId: 'W1' }, sessionId: undefined });
  });

  it('re-attaches after a detach (e.g. DevTools took the session) unless the contents are destroyed', async () => {
    const f = fake();
    await attachShimInjector(f.wc, 'SRC', { retryDelayMs: 5 }).ready;
    f.calls.length = 0;
    f.detach();
    f.handlers.detach!({}, 'replaced_with_devtools');
    await new Promise((r) => setTimeout(r, 40));
    expect(f.dbg.attach).toHaveBeenCalledTimes(2);
    expect(f.calls.map((c) => c.method)).toContain('Page.addScriptToEvaluateOnNewDocument');

    f.setDestroyed(true);
    f.detach();
    f.handlers.detach!({}, 'target closed');
    await new Promise((r) => setTimeout(r, 40));
    expect(f.dbg.attach).toHaveBeenCalledTimes(2);
  });

  it('retries a failing attach and never rejects `ready`', async () => {
    const f = fake();
    let n = 0;
    f.dbg.attach.mockImplementation(() => {
      if (n++ < 2) throw new Error('Another debugger is already attached');
    });
    await attachShimInjector(f.wc, 'SRC', { retryDelayMs: 2, maxRetries: 5 }).ready;
    expect(f.dbg.attach).toHaveBeenCalledTimes(3);
    const g = fake();
    g.dbg.attach.mockImplementation(() => {
      throw new Error('nope');
    });
    const log = vi.fn();
    await expect(attachShimInjector(g.wc, 'SRC', { retryDelayMs: 1, maxRetries: 2, log }).ready).resolves.toBeUndefined();
    expect(log).toHaveBeenCalledWith(expect.stringMatching(/giving up/));
  });
});

describe('shim source wrapper', () => {
  const shim = `(() => { try { if (!__RP_CFG.probe) return; window.__rpShimProbe = true; document.documentElement.setAttribute('data-rp-shim','1'); } catch (e) {} })();`;
  const run = (cfg: { probe: boolean }) => {
    const attrs: Record<string, string> = {};
    const ctx: any = { document: { documentElement: { setAttribute: (k: string, v: string) => (attrs[k] = v) } } };
    ctx.window = ctx;
    vm.runInNewContext(buildShimSource(shim, cfg), ctx);
    return { attrs, win: ctx };
  };
  it('probe on: marks the document and the window; probe off: touches nothing', () => {
    const on = run({ probe: true });
    expect(on.attrs['data-rp-shim']).toBe('1');
    expect(on.win.__rpShimProbe).toBe(true);
    const off = run({ probe: false });
    expect(off.attrs).toEqual({});
    expect(off.win.__rpShimProbe).toBeUndefined();
  });
  it('leaks no globals besides what the shim sets (config lives in the wrapper scope)', () => {
    expect(run({ probe: false }).win.__RP_CFG).toBeUndefined();
  });
});
