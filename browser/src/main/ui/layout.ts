/** Window geometry (docs/ui-build/UI-IMPLEMENTER.md section 2 and the OverlayRequest contract). Pure. */
import type { OverlayRequest } from '../../shared/contract';

export const CHROME_HEIGHT = 94;
export const BANNER_HEIGHT = 36;
export const TAB_STRIP_HEIGHT = 42;
export const FIND_SIZE = { width: 380, height: 56, right: 12 } as const;
export const TOAST_SIZE = { width: 360, height: 56, bottom: 60 } as const;

export interface Size {
  width: number;
  height: number;
}
export interface Rect extends Size {
  x: number;
  y: number;
}

export const chromeHeight = (routerPageShown: boolean): number => CHROME_HEIGHT + (routerPageShown ? BANNER_HEIGHT : 0);

export function viewBounds(size: Size, chrome: number): { chrome: Rect; content: Rect } {
  return {
    chrome: { x: 0, y: 0, width: size.width, height: chrome },
    content: { x: 0, y: chrome, width: size.width, height: Math.max(0, size.height - chrome) },
  };
}

/**
 * Menus, dialogs and the sign-in prompt take the whole window (an outside click closes them). A view
 * swallows every click inside its bounds, so find and toast get tight rects.
 * In RTL, the find bar mirrors from top-right to top-left.
 */
export function overlayBounds(kind: OverlayRequest['kind'], size: Size, chrome: number, rtl = false): Rect {
  if (kind === 'find') {
    const width = Math.min(FIND_SIZE.width, size.width);
    const maxX = Math.max(0, size.width - width);
    const x = rtl ? Math.min(FIND_SIZE.right, maxX) : Math.max(0, size.width - width - FIND_SIZE.right);
    return { x, y: chrome, width, height: FIND_SIZE.height };
  }
  if (kind === 'toast') {
    const width = Math.min(TOAST_SIZE.width, size.width);
    return {
      x: Math.round((size.width - width) / 2),
      y: Math.max(0, size.height - TOAST_SIZE.bottom - TOAST_SIZE.height),
      width,
      height: TOAST_SIZE.height,
    };
  }
  return { x: 0, y: 0, width: size.width, height: size.height };
}
