// Shared state of the page view (one per window, reused by every tab that shows an internal screen).
import type { AppInfo, FoundRouter, InternalPage, OpenError, OpenProgress, RouterStatus, SavedRouter, Settings, SettingsSection, UpdaterState } from '../../../shared/contract';
import { rp } from '../lib/app';
import { type ArtHandle, mountHero, mountRouterArt } from '../lib/art';
import { h, icon } from '../lib/dom';
import { t as tr } from '../lib/strings';

export interface PageState {
  info: AppInfo;
  settings: Settings;
  routers: SavedRouter[];
  status: Map<string, RouterStatus>;
  route: { page: InternalPage | 'loading' | 'error'; section?: SettingsSection };
  progress: OpenProgress | null;
  error: OpenError | null;
  updater: UpdaterState;
  /** per-screen UI state; reset on every route change */
  ui: Record<string, any>;
  scan: FoundRouter[] | null;
}

export interface Ctx {
  st: PageState;
  render(): void;
  dark(): boolean;
  /** a hero / router art host that survives re-renders while the same art + mode is shown */
  art(key: string, id: string, kind: 'hero' | 'router' | 'steps', cls: string): HTMLElement;
  setLit(key: string, n: number): void;
}

export function makeArtCache(dark: () => boolean) {
  const nodes = new Map<string, { el: HTMLElement; handle: ArtHandle; sig: string; lit?: number }>();
  return {
    get(key: string, id: string, kind: 'hero' | 'router' | 'steps', cls: string): HTMLElement {
      const S = tr();
      const sig = `${id}|${kind}|${dark()}`;
      const cur = nodes.get(key);
      if (cur && cur.sig === sig) {
        cur.el.className = cls;
        cur.el.setAttribute('aria-label', S.heroAlt);
        return cur.el;
      }
      cur?.handle.dispose();
      const el = h('div', { class: cls, role: 'img', 'aria-label': S.heroAlt });
      // mount after insertion so the art can measure its box
      const handle: ArtHandle = { item: null as never, setLit: () => undefined, dispose: () => undefined };
      const entry: { el: HTMLElement; handle: ArtHandle; sig: string; lit?: number } = { el, handle, sig };
      nodes.set(key, entry);
      requestAnimationFrame(() => {
        if (nodes.get(key) !== entry) return;
        entry.handle = kind === 'hero' ? mountHero(el, id, dark()) : mountRouterArt(el, id, dark(), kind === 'steps');
        if (entry.lit != null) entry.handle.setLit(entry.lit);
      });
      return el;
    },
    setLit(key: string, n: number) { const e = nodes.get(key); if (e) { e.lit = n; e.handle.setLit(n); } },
    drop(keep: Set<string>) { for (const [k, v] of nodes) if (!keep.has(k)) { v.handle.dispose(); nodes.delete(k); } },
  };
}

/** Starts a network scan for the screen on show (c.st.ui.scan: 'busy' then 'done'). The caller renders the
 *  busy state; the result renders itself, unless the user has left the screen meanwhile. */
export function runScan(c: Ctx, then?: () => void): void {
  const ui = c.st.ui;
  if (ui.scan === 'busy') return;
  ui.scan = 'busy';
  c.st.scan = null;
  void rp().network.scan().catch(() => []).then((list) => {
    if (c.st.ui !== ui) return;
    c.st.scan = list;
    ui.scan = 'done';
    c.render();
    then?.();
  });
}

export const footer = () => {
  const S = tr();
  return h('div', { class: 'footer' },
    h('span', { class: 'f-lead' }, icon('shield', 13, 2.2), h('span', { class: 'f-item' }, S.footerTls)),
    h('span', { class: 'f-sep', 'aria-hidden': 'true' }, '·'), h('span', { class: 'f-item' }, S.footerCerts),
    h('span', { class: 'f-sep', 'aria-hidden': 'true' }, '·'), h('span', { class: 'f-item' }, S.footerLocal));
};

export function statusOf(st: PageState, id: string): RouterStatus['status'] {
  return st.status.get(id)?.status ?? 'checking';
}

/** Where this view starts in the window (it sits under the chrome): added to every anchor it sends. */
const viewTop = (): number => rootNumber('--rp-view-top', 0);
const rootNumber = (name: string, fallback: number): number =>
  Number(getComputedStyle(document.documentElement).getPropertyValue(name).replace('px', '')) || fallback;

/** A rectangle of this view in window coordinates: the view is zoomed (--rp-zoom), the window is not. */
export function toWindow(x: number, y: number, width = 0, height = 0) {
  const zoom = rootNumber('--rp-zoom', 1);
  return { x: x * zoom, y: y * zoom + viewTop(), width: width * zoom, height: height * zoom };
}

/** Right-click / ⋯ anchor in window coordinates. */
export function anchorFrom(e: MouseEvent, fromButton: boolean) {
  if (!fromButton) return toWindow(e.clientX, e.clientY);
  const r = (e.currentTarget as Element).getBoundingClientRect();
  return toWindow(r.left, r.top, r.width, r.height);
}

/** The saved router at a found device's address (as of now: it may have been added since the scan). */
export const savedFor = (st: PageState, f: FoundRouter): SavedRouter | undefined => st.routers.find((r) => r.ip === f.ip);

/** "Add router" next to a found device that is not saved yet: the Add router dialog, already filled in. */
export const addFound = (f: FoundRouter): HTMLElement => {
  const S = tr();
  return h('button', {
    class: 'add-found', 'aria-label': S.addFoundAt(f.ip), title: S.addFoundAt(f.ip), 'data-k': 'add-' + f.ip,
    onClick: () => rp().overlay.open({ kind: 'routerDialog', routerId: null, prefill: { ip: f.ip, name: f.label ?? '' } }),
  }, icon('routerAdd', 18, 2), h('span', null, S.addFound));
};
