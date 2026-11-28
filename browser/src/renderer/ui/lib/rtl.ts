/**
 * Pure RTL geometry helpers shared by chrome tab dragging and overlay anchoring.
 * No DOM / Electron dependencies so every edge case is unit-testable.
 */
import type { AnchorRect } from '../../../shared/contract';

const VIEWPORT_MARGIN = 8;

/**
 * Horizontal `left` coordinate (px) for a toolbar-anchored popover (main menu, diagnostics):
 * - LTR: aligns the panel's right edge with the button's right edge.
 * - RTL: aligns the panel's left edge with the button's left edge.
 * Always clamped to stay inside the viewport.
 */
export function anchoredPanelLeft(
  anchor: AnchorRect,
  panelWidth: number,
  viewportWidth: number,
  rtl: boolean,
): number {
  const raw = rtl ? anchor.x : anchor.x + anchor.width - panelWidth;
  return Math.max(VIEWPORT_MARGIN, Math.min(raw, viewportWidth - panelWidth - VIEWPORT_MARGIN));
}

/**
 * Horizontal `left` coordinate (px) for a router context / `⋯` menu:
 * - Button anchor (`anchor.width > 0`):
 *   - LTR: ends 14px past the button's right edge (canvas spec).
 *   - RTL: starts 14px before the button's left edge (mirrored).
 * - Pointer right-click (`anchor.width === 0`):
 *   - LTR: opens to the right of the click.
 *   - RTL: opens to the left of the click.
 */
export function routerMenuLeft(
  anchor: AnchorRect,
  panelWidth: number,
  viewportWidth: number,
  rtl: boolean,
): number {
  const raw =
    anchor.width > 0
      ? rtl
        ? anchor.x - 14
        : anchor.x + anchor.width + 14 - panelWidth
      : rtl
        ? anchor.x - panelWidth
        : anchor.x;
  return Math.max(VIEWPORT_MARGIN, Math.min(raw, viewportWidth - panelWidth - VIEWPORT_MARGIN));
}

export interface TabBox {
  left: number;
  width: number;
}

export interface TabDragResult {
  dx: number;
  to: number;
  shifts: number[];
}

/**
 * Computes clamped drag offset, target index, and sibling translateX shifts for tab reordering
 * in either LTR (index 0 leftmost) or RTL (index 0 rightmost).
 */
export function tabDragStep(
  boxes: readonly TabBox[],
  from: number,
  rawDx: number,
  out: boolean,
  rtl: boolean,
): TabDragResult {
  const own = boxes[from];
  if (!own || boxes.length === 0) return { dx: 0, to: from, shifts: boxes.map(() => 0) };
  const first = boxes[0]!;
  const last = boxes[boxes.length - 1]!;
  const minLeft = rtl ? last.left : first.left;
  const maxLeft = rtl ? first.left + first.width - own.width : last.left + last.width - own.width;
  const dx = out ? 0 : Math.max(minLeft - own.left, Math.min(rawDx, maxLeft - own.left));
  const left = own.left + dx;

  let to = from;
  if (!out) {
    boxes.forEach((b, i) => {
      const middle = b.left + b.width / 2;
      if (rtl) {
        if (i > from && left < middle) to++;
        else if (i < from && left + own.width > middle) to--;
      } else {
        if (i > from && left + own.width > middle) to++;
        else if (i < from && left < middle) to--;
      }
    });
  }

  const sign = rtl ? -1 : 1;
  const shifts = boxes.map((_b, i) => {
    if (i === from) return 0;
    if (i > from && i <= to) return -own.width * sign;
    if (i < from && i >= to) return own.width * sign;
    return 0;
  });

  return { dx, to, shifts };
}
