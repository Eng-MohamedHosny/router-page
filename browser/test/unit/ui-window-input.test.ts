/** Tab dragging geometry, the mouse side buttons and moving a view between windows. */
import { describe, it, expect, vi } from 'vitest';
import { createCompat, type ElectronLike } from '../../src/main/compat.ts';
import { sideButton, watchSideButtons, WM_XBUTTONUP, type SideButton } from '../../src/main/ui/mouse-nav.ts';
import { dragAction, dropIndex, previewPosition, resolveDrop, tabWidth, tearOffPosition } from '../../src/main/ui/tab-drag.ts';

describe('tab strip geometry', () => {
  it('tabs are 230px and shrink when they do not all fit', () => {
    expect(tabWidth(1280, 1)).toBe(230);
    expect(tabWidth(1280, 4)).toBe(230);
    expect(tabWidth(1280, 10)).toBeCloseTo((1280 - 50 - 38 - 138 - 16) / 10);
    expect(tabWidth(300, 30)).toBeGreaterThan(0);
  });

  it('the drop position follows the middle of each tab', () => {
    expect(dropIndex(0, 1280, 3)).toBe(0);
    expect(dropIndex(50 + 114, 1280, 3)).toBe(0);
    expect(dropIndex(50 + 116, 1280, 3)).toBe(1);
    expect(dropIndex(50 + 230 * 2, 1280, 3)).toBe(2);
    expect(dropIndex(1279, 1280, 3)).toBe(3);
    expect(dropIndex(500, 1280, 0)).toBe(0);
  });

  it('RTL mirrors the strip: the app icon at the right edge, tabs growing leftward, captions at the left', () => {
    // the first tab spans 1280-50-230 .. 1280-50
    expect(dropIndex(1279, 1280, 3, true)).toBe(0);
    expect(dropIndex(1280 - 50 - 114, 1280, 3, true)).toBe(0);
    expect(dropIndex(1280 - 50 - 116, 1280, 3, true)).toBe(1);
    expect(dropIndex(1280 - 50 - 230 * 2, 1280, 3, true)).toBe(2);
    // over the caption buttons (left edge): after the last tab
    expect(dropIndex(20, 1280, 3, true)).toBe(3);
    const work = { x: 0, y: 0, width: 1920, height: 1032 };
    // the first tab's middle (1280-50-115 = 1115) lands under the pointer
    expect(tearOffPosition({ x: 1600, y: 300 }, { width: 1280, height: 800 }, work, true)).toEqual({ x: 485, y: 279 });
  });

  const a = { window: 'a', bounds: { x: 100, y: 100, width: 1000, height: 700 }, tabs: 2 };
  const b = { window: 'b', bounds: { x: 600, y: 50, width: 1000, height: 700 }, tabs: 3 };

  it('the front-most window under the cursor decides: its strip takes the tab, anywhere else is outside', () => {
    expect(resolveDrop({ x: 1500, y: 60 }, [a, b])).toEqual({ kind: 'strip', window: 'b', index: 3 });
    expect(resolveDrop({ x: 160, y: 120 }, [a, b])).toEqual({ kind: 'strip', window: 'a', index: 0 });
    expect(resolveDrop({ x: 160, y: 300 }, [a, b])).toEqual({ kind: 'outside' });
    expect(resolveDrop({ x: 20, y: 20 }, [a, b])).toEqual({ kind: 'outside' });
  });

  it('a strip hidden behind the window in front never receives the tab', () => {
    // (700, 70) is b's strip only; (700, 110) is inside a's strip AND b's content, so the order decides
    expect(resolveDrop({ x: 700, y: 70 }, [a, b])).toMatchObject({ window: 'b' });
    expect(resolveDrop({ x: 700, y: 110 }, [a, b])).toMatchObject({ window: 'a' });
    expect(resolveDrop({ x: 700, y: 110 }, [b, a])).toEqual({ kind: 'outside' });
  });

  it('a torn-off window puts its first tab under the pointer and stays on the screen', () => {
    const work = { x: 0, y: 0, width: 1920, height: 1032 };
    expect(tearOffPosition({ x: 600, y: 300 }, { width: 1280, height: 800 }, work)).toEqual({ x: 435, y: 279 });
    expect(tearOffPosition({ x: 1900, y: 1030 }, { width: 1280, height: 800 }, work)).toEqual({ x: 640, y: 990 });
    expect(tearOffPosition({ x: 5, y: 2 }, { width: 1280, height: 800 }, work)).toEqual({ x: 0, y: 0 });
  });
});

describe('mouse side buttons', () => {
  const wParam = (button: number) => {
    const b = Buffer.alloc(8);
    b.writeUInt32LE(button * 0x10000);
    return b;
  };

  it('reads the button from the high word (32 and 64 bit)', () => {
    expect(sideButton(wParam(1))).toBe('back');
    expect(sideButton(wParam(2))).toBe('forward');
    expect(sideButton(wParam(2).subarray(0, 4))).toBe('forward');
    expect(sideButton(wParam(0))).toBeNull();
    expect(sideButton(Buffer.alloc(0))).toBeNull();
  });

  function fakeWindow() {
    const hooks = new Map<number, (w: Buffer) => void>();
    let command: (e: unknown, c: string) => void = () => {};
    return {
      win: {
        on: (_event: string, cb: typeof command) => (command = cb),
        hookWindowMessage: (message: number, cb: (w: Buffer) => void) => hooks.set(message, cb),
      } as never,
      message: (button: number) => hooks.get(WM_XBUTTONUP)!(wParam(button)),
      command: (c: string) => command({}, c),
      hooks,
    };
  }
  it('reports the window message and app-command with their source, once per click', () => {
    const f = fakeWindow();
    const seen: `${SideButton} ${string}`[] = [];
    let now = 1000;
    watchSideButtons(f.win, (b, source) => seen.push(`${b} ${source}`), () => now, 'win32');
    f.message(1);
    f.command('browser-backward'); // the same click arriving twice
    expect(seen).toEqual(['back message']);
    now += 1000;
    f.command('browser-forward');
    now += 10;
    f.command('browser-forward'); // the same source twice = two real presses
    f.command('media-play-pause');
    expect(seen).toEqual(['back message', 'forward command', 'forward command']);
  });

  it('hooks window messages on Windows only', () => {
    const f = fakeWindow();
    watchSideButtons(f.win, () => {}, Date.now, 'linux');
    expect(f.hooks.size).toBe(0);
  });
});

describe('compat.moveView', () => {
  const view = (kind: string) =>
    class {
      kind = kind;
      webContents = { isDestroyed: () => false };
      setBounds = vi.fn();
    };
  const electron = { WebContentsView: view('wcv') as never, BrowserView: view('bv') as never } as ElectronLike;
  const bounds = { x: 0, y: 130, width: 800, height: 600 };

  it('modern: leaves one content view and joins the other', async () => {
    const c = createCompat(electron, { electron: '42.11.18' });
    const v = c.createView({});
    const log: string[] = [];
    const win = (name: string) =>
      ({ isDestroyed: () => false, contentView: { addChildView: () => log.push(`add ${name}`), removeChildView: () => log.push(`remove ${name}`) } }) as never;
    expect(await c.moveView(win('a'), win('b'), v, bounds)).toBe(true);
    expect(log).toEqual(['remove a', 'add b']);
    expect((v.native as unknown as { setBounds: ReturnType<typeof vi.fn> }).setBounds).toHaveBeenCalledWith(bounds);
  });

  it('legacy: detaches, yields, then attaches; gives up when the target closed meanwhile', async () => {
    const c = createCompat(electron, { electron: '22.3.27' });
    const v = c.createView({});
    const log: string[] = [];
    let closed = false;
    const from = { isDestroyed: () => false, removeBrowserView: () => log.push('remove') } as never;
    const to = { isDestroyed: () => closed, addBrowserView: () => log.push('add') } as never;
    const moved = c.moveView(from, to, v, bounds);
    expect(log).toEqual(['remove']); // not attached in the same turn
    expect(await moved).toBe(true);
    expect(log).toEqual(['remove', 'add']);
    const again = c.moveView(from, to, v, bounds);
    closed = true;
    expect(await again).toBe(false);
    expect(log).toEqual(['remove', 'add', 'remove']);
  });
});

describe('the preview of a torn-out tab', () => {
  it('says what letting go would do, and nothing over its own strip', () => {
    const strip = (window: string) => ({ kind: 'strip', window, index: 0 }) as const;
    expect(dragAction(strip('a'), 'a', 3, false)).toBeNull();
    expect(dragAction(strip('b'), 'a', 3, false)).toBe('thisWindow');
    expect(dragAction(strip('b'), 'a', 1, false)).toBe('thisWindow');
    expect(dragAction({ kind: 'outside' }, 'a', 3, false)).toBe('newWindow');
    // the only tab moves its own window; a full-screen window stays put
    expect(dragAction({ kind: 'outside' }, 'a', 1, false)).toBe('move');
    expect(dragAction({ kind: 'outside' }, 'a', 1, true)).toBeNull();
  });

  it('hangs beside the cursor and flips at the screen edges', () => {
    const work = { x: 0, y: 0, width: 1920, height: 1040 };
    const card = { width: 248, height: 66 };
    expect(previewPosition({ x: 500, y: 300 }, card, work)).toEqual({ x: 514, y: 318 });
    expect(previewPosition({ x: 1900, y: 1030 }, card, work)).toEqual({ x: 1900 - 14 - 248, y: 1030 - 18 - 66 });
    // a second screen to the left of the first
    expect(previewPosition({ x: -1900, y: 10 }, card, { x: -1920, y: 0, width: 1920, height: 1040 })).toEqual({ x: -1886, y: 28 });
  });
});
