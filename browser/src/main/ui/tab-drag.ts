/**
 * Where a dragged tab lands. The chrome view only says "this tab was dropped outside my strip": it never
 * names a window. Main looks at the cursor and at its own windows, all in DIPs. Pure.
 */
import { TAB_STRIP_HEIGHT, type Rect } from './layout';

export interface Point {
  x: number;
  y: number;
}

/** The fixed parts of the tab strip (ui.css / chrome.css): what is left of the tabs and right of them. */
export const STRIP = { left: 50, newTab: 38, captions: 138, gap: 16, tabWidth: 230 } as const;

/** How wide each of `count` tabs is in a window `width` wide: 230px (the canvas tab), shrinking when they do not all fit. */
export function tabWidth(width: number, count: number): number {
  const room = Math.max(0, width - STRIP.left - STRIP.newTab - STRIP.captions - STRIP.gap);
  return Math.min(STRIP.tabWidth, room / Math.max(1, count));
}

/** The position a tab dropped at `x` (window coordinates) takes among `count` tabs: 0..count. */
export function dropIndex(x: number, width: number, count: number, rtl = false): number {
  if (!count) return 0;
  const w = tabWidth(width, count);
  // RTL mirrors the strip: the app icon (STRIP.left) sits at the RIGHT edge, the tabs grow leftward from it and
  // the caption buttons are at the left edge.
  const offset = rtl ? width - STRIP.left - x : x - STRIP.left;
  const index = Math.round(offset / w);
  return Math.min(count, Math.max(0, index));
}

export interface DropCandidate<T> {
  window: T;
  /** content bounds in screen DIPs */
  bounds: Rect;
  tabs: number;
}

export type Drop<T> = { kind: 'strip'; window: T; index: number } | { kind: 'outside' };

const inside = (p: Point, r: Rect) => p.x >= r.x && p.x < r.x + r.width && p.y >= r.y && p.y < r.y + r.height;

/**
 * `candidates` are the visible windows, front-most first. The first one under the cursor decides: its
 * strip takes the tab, anywhere else in it (or on no window at all) is "outside". A window hidden behind
 * it never receives a tab.
 */
export function resolveDrop<T>(cursor: Point, candidates: readonly DropCandidate<T>[], rtl = false): Drop<T> {
  const hit = candidates.find((c) => inside(cursor, c.bounds));
  if (!hit || cursor.y >= hit.bounds.y + TAB_STRIP_HEIGHT) return { kind: 'outside' };
  return { kind: 'strip', window: hit.window, index: dropIndex(cursor.x - hit.bounds.x, hit.bounds.width, hit.tabs, rtl) };
}

/** Top-left of a window torn off at `cursor` (its first tab ends up under the pointer), kept on the screen. */
export function tearOffPosition(cursor: Point, size: { width: number; height: number }, work: Rect, rtl = false): Point {
  const tabCenterX = rtl ? size.width - STRIP.left - STRIP.tabWidth / 2 : STRIP.left + STRIP.tabWidth / 2;
  const x = cursor.x - tabCenterX;
  const y = cursor.y - TAB_STRIP_HEIGHT / 2;
  return {
    x: Math.round(Math.max(work.x, Math.min(x, work.x + work.width - Math.min(size.width, work.width)))),
    y: Math.round(Math.max(work.y, Math.min(y, work.y + work.height - TAB_STRIP_HEIGHT))),
  };
}

// ------------------------------------------------------------------ the floating preview of a torn-out tab

/** What letting go right now would do; null = nothing to announce (it goes back into its own strip). */
export type DragAction = 'newWindow' | 'thisWindow' | 'move';

export function dragAction<T>(drop: Drop<T>, source: T, tabs: number, fullScreen: boolean): DragAction | null {
  if (drop.kind === 'strip') return drop.window === source ? null : 'thisWindow';
  // the only tab takes its window with it (a full-screen one stays put): no new window appears
  if (tabs === 1) return fullScreen ? null : 'move';
  return 'newWindow';
}

/** The card hangs below and right of the cursor, flipping to the other side at a screen edge. */
export const PREVIEW_OFFSET = { x: 14, y: 18 } as const;

export function previewPosition(cursor: Point, card: { width: number; height: number }, work: Rect): Point {
  const right = cursor.x + PREVIEW_OFFSET.x;
  const below = cursor.y + PREVIEW_OFFSET.y;
  const x = right + card.width <= work.x + work.width ? right : cursor.x - PREVIEW_OFFSET.x - card.width;
  const y = below + card.height <= work.y + work.height ? below : cursor.y - PREVIEW_OFFSET.y - card.height;
  return { x: Math.round(Math.max(work.x, x)), y: Math.round(Math.max(work.y, y)) };
}
