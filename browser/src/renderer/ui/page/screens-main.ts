// Start page (00 Final + 00d start view) and My routers (00c / 00d routers view).
import type { SavedRouter } from '../../../shared/contract';
import { rp } from '../lib/app';
import { iconSrc } from '../lib/catalog';
import { quickChips } from '../lib/chips';
import { h, icon } from '../lib/dom';
import { t as tr } from '../lib/strings';
import { addFound, anchorFrom, type Ctx, footer, runScan, savedFor, statusOf, toWindow } from './ctx';

function openFromEvent(r: SavedRouter, e: MouseEvent): void {
  rp().nav.openRouter(r.id, e.ctrlKey || e.metaKey || e.button === 1 ? 'newTab' : e.shiftKey ? 'newWindow' : 'current');
}
function routerMenu(r: SavedRouter, e: MouseEvent, fromButton: boolean): void {
  e.preventDefault();
  e.stopPropagation();
  // measure first: the highlight re-renders the screen, and a detached button measures 0 x 0
  const anchor = anchorFrom(e, fromButton);
  window.dispatchEvent(new CustomEvent('rp-menu-for', { detail: r.id }));
  rp().overlay.open({ kind: 'routerMenu', routerId: r.id, anchor });
}
function routerKeys(r: SavedRouter, e: KeyboardEvent): void {
  // a keyboard-opened menu acts like a right-click at the tile's START corner (the right one in RTL, where the
  // menu then opens leftwards: rtl.ts routerMenuLeft)
  const rtl = document.documentElement.dir === 'rtl';
  const startX = (rr: DOMRect, inset: number) => (rtl ? rr.right - inset : rr.left + inset);
  if (e.key === 'F2') { e.preventDefault(); rp().overlay.open({ kind: 'routerDialog', routerId: r.id }); }
  else if (e.key === 'Delete') { e.preventDefault(); const t = e.currentTarget as HTMLElement; const rr = t.getBoundingClientRect(); rp().overlay.open({ kind: 'routerMenu', routerId: r.id, anchor: toWindow(startX(rr, 0), rr.bottom) }); }
  else if (e.key === 'ContextMenu' || (e.shiftKey && e.key === 'F10')) { e.preventDefault(); const rr = (e.currentTarget as HTMLElement).getBoundingClientRect(); rp().overlay.open({ kind: 'routerMenu', routerId: r.id, anchor: toWindow(startX(rr, 20), rr.top + 20) }); }
}

/** "Find my router" results: the same rows as onboarding step 3, and a click opens the device. */
function scanPanel(c: Ctx): Node | null {
  const S = tr();
  const { st } = c;
  const scan: string | undefined = st.ui.scan;
  if (!scan) return null;
  const found = scan === 'done' ? st.scan ?? [] : [];
  return h('div', { class: 'scan-panel', 'aria-live': 'polite' },
    scan === 'busy' ? h('div', { class: 'found-note' }, icon('spinner', 16, 2.6, { class: 'spin' }), S.ob3Scanning)
    : !found.length ? h('div', { class: 'found-note' }, S.scanEmpty)
    : [h('span', { class: 'lbl' }, S.foundOnNetwork),
      found.map((f) => {
        const saved = savedFor(st, f);
        const name = saved?.name ?? f.label ?? '';
        return h('div', { class: 'found-item' },
          h('button', { class: 'found-row', 'aria-label': S.openAt(name || S.routerTabFallback, f.ip), 'data-k': 'found-' + f.ip,
            onClick: (e: MouseEvent) => {
              const target = e.ctrlKey || e.metaKey ? 'newTab' : 'current';
              if (saved) rp().nav.openRouter(saved.id, target); else rp().nav.open(f.ip, target);
            } },
            icon('router', 18, 2), h('span', { class: 'ip', dir: 'ltr' }, f.ip), h('span', { class: 'nm' }, name),
            f.tls ? h('span', { class: 'bd', dir: 'ltr' }, f.tls) : null, icon('chevron', 14, 2.4)),
          saved ? null : addFound(f));
      })]);
}

export function startScreen(c: Ctx): Node[] {
  const S = tr();
  const { st } = c;
  const bridge = rp();
  const ip: string = c.st.ui.ip ?? '';
  const submit = (target: 'current' | 'newTab' = 'current') => { const v = (c.st.ui.ip ?? '').trim(); if (v) bridge.nav.open(v, target); };
  const chips = quickChips(st.settings.recentIps);
  const busy = st.ui.scan === 'busy';
  const find = () => {
    runScan(c, () => document.querySelector('.scan-panel')?.scrollIntoView({ block: 'nearest' }));
    c.render();
  };

  const card = h('div', { class: 'hero-card glass' },
    h('div', { class: 'hero-glow', 'aria-hidden': 'true' }),
    c.art('hero', st.settings.hero, 'hero', 'hero-slot'),
    h('h1', null, S.startTitle),
    h('p', { class: 'lead' }, S.startLead),
    h('div', { class: 'ipfield' },
      icon('router', 20, 2),
      h('input', { type: 'text', dir: 'ltr', 'aria-label': S.routerAddress, placeholder: S.ipPlaceholder, value: ip, spellcheck: 'false', autocomplete: 'off', 'data-k': 'start-ip',
        onInput: (e: Event) => { c.st.ui.ip = (e.target as HTMLInputElement).value; },
        onKeydown: (e: KeyboardEvent) => { if (e.key === 'Enter') submit(e.altKey ? 'newTab' : 'current'); } }),
      h('button', { class: 'btn-primary', onClick: (e: MouseEvent) => submit(e.ctrlKey ? 'newTab' : 'current') }, S.open, icon('arrow', 16, 2.2))),
    h('div', { class: 'chips' }, chips.map((x) =>
      h('button', { class: 'chip', title: x.recent ? S.openedBefore : S.commonAddress, onClick: () => { c.st.ui.ip = x.ip; c.render(); } },
        x.recent ? icon('clock', 12, 2.4, { label: S.openedBefore }) : null, h('span', { dir: 'ltr' }, x.ip))),
      h('button', { class: 'chip find-btn', 'data-k': 'find-router', 'aria-busy': busy ? 'true' : null, onClick: find },
        busy ? icon('spinner', 13, 3, { class: 'spin' }) : icon('search', 13, 2.4),
        busy ? S.scanning : st.ui.scan === 'done' ? S.scanAgain : S.findRouter)),
    scanPanel(c));

  const minis = st.routers.slice(0, 4).map((r) => {
    const off = statusOf(st, r.id) === 'offline';
    return h('button', { class: 'mini', title: S.rightClickMore, 'aria-label': S.openAt(r.name, r.ip),
      onClick: (e: MouseEvent) => openFromEvent(r, e), onAuxclick: (e: MouseEvent) => { if (e.button === 1) openFromEvent(r, e); },
      onContextmenu: (e: MouseEvent) => routerMenu(r, e, false), onKeydown: (e: KeyboardEvent) => routerKeys(r, e) },
      h('img', { src: iconSrc(r.icon), alt: '', class: off ? 'dim' : null }),
      h('span', { class: 't' }, h('span', { class: 'n', dir: 'auto' }, r.name), h('span', { class: 'ip' }, h('span', { class: ['dot', off && 'off'] }), h('span', { dir: 'ltr' }, r.ip))));
  });

  return [
    h('div', { class: 'start', 'data-scroll': 'start' }, card,
      st.routers.length ? h('div', { class: 'strip-head' },
        h('span', { class: 'lbl' }, S.yourRouters),
        h('button', { class: 'link', onClick: () => bridge.nav.showPage('routers') }, S.seeAll(st.routers.length), icon('chevron', 14, 2.4))) : null,
      st.routers.length ? h('div', { class: 'minis' }, minis) : null),
    footer(),
  ];
}

export function routersScreen(c: Ctx): Node[] {
  const S = tr();
  const { st } = c;
  const bridge = rp();
  const q: string = (st.ui.q ?? '').trim().toLowerCase();
  const shown = st.routers.filter((r) => !q || r.name.toLowerCase().includes(q) || r.ip.includes(q));
  const tiles = shown.map((r) => {
    const s = statusOf(st, r.id);
    const off = s === 'offline';
    return h('div', { class: ['tile glass', st.ui.menuFor === r.id && 'menu-open'], onContextmenu: (e: MouseEvent) => routerMenu(r, e, false) },
      h('button', { class: 'tile-open', 'aria-label': S.openAt(r.name, r.ip),
        onClick: (e: MouseEvent) => openFromEvent(r, e), onAuxclick: (e: MouseEvent) => { if (e.button === 1) openFromEvent(r, e); },
        onKeydown: (e: KeyboardEvent) => routerKeys(r, e) },
        h('span', { class: ['tile-status', off && 'off', s === 'checking' && 'checking'] }, s === 'online' ? S.online : off ? S.offline : S.checking),
        h('span', { class: 'thumb' }, h('img', { src: iconSrc(r.icon), alt: '', class: off ? 'dim' : null })),
        h('span', { class: 'tile-name', dir: 'auto' }, r.name),
        h('span', { class: 'tile-ip', dir: 'ltr' }, r.ip),
        h('span', { class: ['tile-cred', r.creds && 'on'] }, icon(r.creds ? 'key' : 'lock', 13, 2.2), r.creds ? S.signsInAs(r.user || 'admin') : S.asksForSignIn)),
      h('button', { class: 'tile-more', 'aria-label': S.moreFor(r.name), 'aria-haspopup': 'menu', onClick: (e: MouseEvent) => routerMenu(r, e, true) }, icon('dotsH', 22)));
  });
  const add = () => bridge.overlay.open({ kind: 'routerDialog', routerId: null });
  return [
    h('div', { class: 'routers', 'data-scroll': 'routers-page' },
      h('div', { class: 'routers-head' },
        h('div', { class: 't' }, h('h1', null, S.myRouters), h('p', null, S.routersLead(st.routers.length))),
        h('div', { class: 'search' }, icon('search', 15, 2),
          h('input', { type: 'search', 'aria-label': S.searchRouters, placeholder: S.searchPlaceholder, value: st.ui.q ?? '', 'data-k': 'search',
            onInput: (e: Event) => { st.ui.q = (e.target as HTMLInputElement).value; c.render(); } })),
        h('button', { class: 'btn-primary add-btn', onClick: add }, icon('plus', 16, 2.4), S.addRouter)),
      h('div', { class: 'grid', 'data-scroll': 'routers' },
        tiles,
        q && !shown.length ? h('div', { class: 'empty' }, S.noMatches) : null,
        h('button', { class: 'tile-add', onClick: add },
          h('span', { class: 'plus' }, icon('plus', 20, 2.4)),
          h('span', { class: 'a' }, S.addARouter),
          h('span', { class: 'b' }, S.addARouterSub)))),
    footer(),
  ];
}
