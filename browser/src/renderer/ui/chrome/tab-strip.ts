// Dragging a tab with the pointer: reorder inside the strip, or drop it outside to move it to another
// window. The renderer only moves elements and reports the result; main owns the tab order and decides
// where a dropped-out tab goes (it never learns a window from here).
//
// The offsets only exist while the pointer is down. However a drag ends (drop, Esc, lost capture, a drop
// main refuses), the strip is redrawn from its tab list, so no tab can stay out of its slot; the way back
// is an animation on the freshly drawn tabs that leaves nothing behind.
import { TAB_STRIP_HEIGHT } from '../../../main/ui/layout';

/** movement before a press becomes a drag */
const START = 5;
/** how far beyond the strip (above, below or past the window) the pointer takes the tab out */
const TEAR = 28;
/** how long a released tab takes to glide into its slot */
const SETTLE = 160;

export interface DragActions {
  /** the dragged tab becomes the active one, as in every browser */
  activate(id: string): void;
  move(id: string, index: number): void;
  detach(id: string): void;
  /** the dragged tab left the strip (its id) or came back / was let go (null): main shows the preview */
  preview(id: string | null): void;
  /** the press is over: render what was held back. `dragged`: the strip must be redrawn in any case */
  done(dragged: boolean): void;
}

interface Press {
  id: string;
  pointerId: number;
  x: number;
  y: number;
  el: HTMLElement;
  strip: HTMLElement;
  moved: boolean;
  out: boolean;
  tabs: HTMLElement[];
  boxes: { left: number; width: number }[];
  from: number;
  to: number;
}

/** where each tab (by id) and the "+" button ('+') were on screen when the drag ended */
interface Settling {
  id: string;
  left: Map<string, number>;
  at: number;
}

const slots = (strip: ParentNode) => [...strip.querySelectorAll<HTMLElement>('.tab, .tab-new')];
const keyOf = (el: HTMLElement) => el.getAttribute('data-tab') ?? '+';
/** low-resource PCs and "reduce motion" get the final position at once */
const still = () => document.documentElement.classList.contains('rp-lowres') || window.matchMedia('(prefers-reduced-motion: reduce)').matches;

export function createTabDrag(actions: DragActions) {
  let press: Press | null = null;
  let settling: Settling | null = null;

  const shift = (el: Element, x: number) => {
    (el as HTMLElement).style.setProperty('transform', x ? `translate(${x}px, 0px)` : 'none');
  };

  function start(p: Press): void {
    p.moved = true;
    settling = null;
    try {
      p.el.setPointerCapture(p.pointerId);
      // the system took the pointer away (Alt+Tab, a dialog): the release will never be reported
      p.el.addEventListener('lostpointercapture', onCancel);
    } catch {
      /* the pointer is already gone: pointerup / pointercancel ends the drag */
    }
    p.tabs = [...p.strip.querySelectorAll<HTMLElement>('.tab')];
    // a tab still gliding home is measured at home
    for (const el of slots(p.strip)) for (const a of el.getAnimations()) a.cancel();
    p.boxes = p.tabs.map((t) => t.getBoundingClientRect()).map((r) => ({ left: r.left, width: r.width }));
    p.from = p.to = p.tabs.indexOf(p.el);
    for (const t of p.tabs) t.classList.toggle('active', t === p.el);
    p.strip.classList.add('reordering');
    p.el.classList.add('dragging');
    actions.activate(p.id);
  }

  function follow(p: Press, e: PointerEvent): void {
    const own = p.boxes[p.from];
    if (!own) return;
    const out = e.clientY < -TEAR || e.clientY > TAB_STRIP_HEIGHT + TEAR || e.clientX < -TEAR || e.clientX > window.innerWidth + TEAR;
    if (out !== p.out) actions.preview(out ? p.id : null);
    p.out = out;
    p.el.classList.toggle('detaching', out);
    const first = p.boxes[0]!;
    const last = p.boxes[p.boxes.length - 1]!;
    // held outside, the tab waits in its own slot: nothing in the strip moves until the drop
    const dx = out ? 0 : Math.max(first.left - own.left, Math.min(e.clientX - p.x, last.left + last.width - own.width - own.left));
    const left = own.left + dx;
    // a neighbour gives way once the dragged tab's leading edge passes its middle
    let to = p.from;
    if (!out) {
      p.boxes.forEach((b, i) => {
        const middle = b.left + b.width / 2;
        if (i > p.from && left + own.width > middle) to++;
        else if (i < p.from && left < middle) to--;
      });
    }
    p.to = to;
    p.tabs.forEach((t, i) => {
      if (i !== p.from) shift(t, i > p.from && i <= to ? -own.width : i < p.from && i >= to ? own.width : 0);
    });
    shift(p.el, dx);
  }

  function end(commit: boolean): void {
    const p = press;
    if (!p) return;
    press = null;
    window.removeEventListener('pointermove', onMove, true);
    window.removeEventListener('pointerup', onUp, true);
    window.removeEventListener('pointercancel', onCancel, true);
    window.removeEventListener('keydown', onKey, true);
    p.el.removeEventListener('lostpointercapture', onCancel);
    // a plain click: its click event is still to come, so the DOM must not be replaced yet
    if (!p.moved) return void setTimeout(() => actions.done(false), 0);
    if (p.out) actions.preview(null);
    settling = { id: p.id, left: new Map(slots(p.strip).map((el) => [keyOf(el), el.getBoundingClientRect().left])), at: performance.now() };
    if (commit && p.out) actions.detach(p.id);
    else if (commit && p.to !== p.from) actions.move(p.id, p.to);
    actions.done(true);
  }

  const onMove = (e: PointerEvent) => {
    const p = press;
    if (!p || e.pointerId !== p.pointerId) return;
    // released somewhere that never told us. NOT the window's blur: activating the dragged tab moves the
    // keyboard to its page while the button is still down.
    if (!(e.buttons & 1)) return end(false);
    if (!p.moved) {
      if (Math.abs(e.clientX - p.x) < START && Math.abs(e.clientY - p.y) < START) return;
      start(p);
    }
    follow(p, e);
  };
  const onUp = (e: PointerEvent) => {
    if (press && e.pointerId === press.pointerId) end(true);
  };
  const onCancel = () => end(false);
  const onKey = (e: KeyboardEvent) => {
    if (e.key === 'Escape') end(false);
  };

  return {
    /** the id of the tab under the pointer: while there is one, the chrome must not re-render */
    pressed: (): string | null => press?.id ?? null,
    cancel: () => end(false),
    /**
     * Call after the strip was redrawn: tabs just released glide from where they were let go into their
     * slots. A redraw during the glide (main confirming the new order) carries it on.
     */
    glide(strip: HTMLElement): void {
      if (!settling) return;
      const elapsed = performance.now() - settling.at;
      if (elapsed >= SETTLE || still()) {
        settling = null;
        return;
      }
      for (const el of slots(strip)) {
        const was = settling.left.get(keyOf(el));
        const dx = was === undefined ? 0 : was - el.getBoundingClientRect().left;
        if (Math.abs(dx) < 1) continue;
        if (keyOf(el) === settling.id) el.classList.add('settling');
        const glide = el.animate([{ transform: `translateX(${dx}px)` }, { transform: 'translateX(0px)' }], { duration: SETTLE, easing: 'ease' });
        glide.currentTime = elapsed;
        glide.onfinish = () => el.classList.remove('settling');
      }
    },
    /** pointerdown on a tab (not on its close button) */
    down(e: PointerEvent, id: string): void {
      if (e.button !== 0 || (e.target as Element).closest('.tab-close')) return;
      end(false);
      const el = e.currentTarget as HTMLElement;
      press = { id, pointerId: e.pointerId, x: e.clientX, y: e.clientY, el, strip: el.parentElement!, moved: false, out: false, tabs: [], boxes: [], from: 0, to: 0 };
      window.addEventListener('pointermove', onMove, true);
      window.addEventListener('pointerup', onUp, true);
      window.addEventListener('pointercancel', onCancel, true);
      window.addEventListener('keydown', onKey, true);
    },
  };
}
