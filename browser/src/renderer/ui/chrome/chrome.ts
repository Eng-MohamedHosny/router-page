// The chrome view (94px; 130px with the router banner): tab strip, toolbar, address pill, loading bar.
// Canvas: 00d Linked flow, tab strip + toolbar.
import type { OverlayRequest, PageBanner, SavedRouter, Settings, TabInfo, UpdaterState } from '../../../shared/contract';
import { STRIP, tabWidth } from '../../../main/ui/tab-drag';
import { boot, resolvedMode, rp } from '../lib/app';
import { h, icon, morph } from '../lib/dom';
import { t as tr, tc } from '../lib/strings';
import { captionGlyph, logoGlyph } from './glyphs';
import { createTabDrag } from './tab-strip';

interface State { tabs: TabInfo[]; banner: PageBanner | null; settings: Settings; routers: SavedRouter[]; updater: UpdaterState | null; maximized: boolean; typing: string | null; open: OverlayRequest['kind'] | null }

export async function startChrome(): Promise<void> {
  const bridge = rp();
  const root = document.getElementById('root')!;
  const st: State = { tabs: [], banner: null, settings: null as unknown as Settings, routers: [], updater: null, maximized: false, typing: null, open: null };
  let ready = false;
  const { settings } = await boot((s) => { st.settings = s; if (ready) render(); });
  st.settings ??= settings;
  const cur = await bridge.screen.getCurrent();
  st.banner = cur.banner;
  st.routers = await bridge.routers.list();
  st.updater = await bridge.updater.getState();

  bridge.tabs.onChange((t) => { st.tabs = t; render(); });
  bridge.screen.onBanner((b) => { st.banner = b; render(); });
  bridge.routers.onChange((l) => { st.routers = l; render(); });
  bridge.updater.onChange((u) => { st.updater = u; render(); });
  bridge.window.onMaximized((m) => { st.maximized = m; render(); });
  // canvas: ⋮ and diagnostics stay highlighted while their panel is open
  bridge.overlay.onOpenChange((o) => { st.open = o?.kind ?? null; render(); });

  const anchorOf = (el: Element) => { const r = el.getBoundingClientRect(); return { x: r.left, y: r.top, width: r.width, height: r.height }; };

  // No keyboard shortcuts here: the app handles them for every view (main/ui/shortcuts.ts).

  // re-rendering takes the focused address input out of the document, which fires its blur: that blur must
  // not throw away what the user is typing
  let rendering = false;
  // while a tab is pressed or dragged the strip stays as it is (replacing it would pull the tab from under
  // the pointer); the toolbar and banner below it keep following
  let held = false;
  let activeId = '';

  const drag = createTabDrag({
    activate: (id) => { if (!st.tabs.some((t) => t.id === id && t.active)) bridge.tabs.activate(id); },
    move: (id, index) => {
      // show the new order at once; main's push confirms it
      const from = st.tabs.findIndex((t) => t.id === id);
      if (from >= 0) st.tabs.splice(index, 0, ...st.tabs.splice(from, 1));
      bridge.tabs.move(id, index);
    },
    detach: (id) => bridge.tabs.detach(id),
    preview: (id) => bridge.tabs.dragPreview(id),
    done: (dragged) => { if (dragged || held) render(); },
  });
  // main calls this when a drag cannot go on: Esc pressed while the keyboard is on the page, or the window
  // lost the focus. Harmless when nothing is pressed.
  (window as unknown as { rpCancelTabDrag(): void }).rpCancelTabDrag = () => drag.cancel();

  function render(): void {
    const pressed = drag.pressed();
    // closed under the pointer: cancelling renders again, without a press
    if (pressed && !st.tabs.some((t) => t.id === pressed)) {
      held = true;
      return drag.cancel();
    }
    held = !!pressed;
    const active = st.tabs.find((t) => t.active) ?? st.tabs[0];
    // what was being typed belongs to the tab it was typed in
    if (active && active.id !== activeId) { if (activeId) st.typing = null; activeId = active.id; }
    const dark = resolvedMode(st.settings) === 'dark';
    const page = active?.view === 'internal' ? active.page : null;

    const S = tr();
    const SC = tc();
    const width = tabWidth(window.innerWidth, st.tabs.length);
    const size = width < STRIP.tabWidth / 3 ? 'tiny' : width < STRIP.tabWidth * 0.6 ? 'narrow' : null;
    const tabs = h('div', { class: ['tabs', size], role: 'tablist', 'aria-label': S.tabsLabel },
      h('div', { class: 'app-icon-wrap' },
        h('button', { class: 'app-btn', 'aria-label': SC.home, title: SC.home, 'data-k': 'home', onClick: () => bridge.nav.home() }, logoGlyph())),
      st.tabs.map((t) => {
        const ic = t.view === 'pdf' ? 'print' : t.view === 'internal' && t.page === 'settings' ? 'gear' : 'router';
        return h('div', { class: ['tab', t.active && 'active'], 'data-tab': t.id, title: t.title, onPointerdown: (e: PointerEvent) => drag.down(e, t.id) },
          h('button', { class: 'tab-main', role: 'tab', 'aria-selected': String(t.active), 'data-k': 'tab-' + t.id, onClick: () => bridge.tabs.activate(t.id),
            onAuxclick: (e: MouseEvent) => { if (e.button === 1) bridge.tabs.close(t.id); } },
            t.view === 'loading' ? icon('spinner', 14, 2.6, { class: 'spin' }) : icon(ic, 14, 2),
            h('span', { class: 'tab-title', dir: 'auto' }, t.title)),
          h('button', { class: 'tab-close', 'aria-label': `${S.closeTab}: ${t.title}`, onClick: () => bridge.tabs.close(t.id) }, icon('close', 12, 2.4)));
      }),
      h('button', { class: 'tab-new', 'aria-label': S.newTab, title: `${S.newTab} (Ctrl+T)`, onClick: () => bridge.tabs.newTab() }, icon('plus', 15, 2)),
      h('div', { class: 'tabs-spacer' }),
      // the caption buttons follow the strip's direction, as on Arabic Windows and in Chrome: in RTL they sit
      // at the left edge with close OUTERMOST, then maximize / restore, then minimize
      h('div', { class: 'winbtns' },
        h('button', { class: 'winbtn', 'aria-label': S.minimize, onClick: () => bridge.window.minimize() }, captionGlyph('minimize')),
        h('button', { class: 'winbtn', 'aria-label': st.maximized ? S.restore : S.maximize, onClick: () => bridge.window.toggleMaximize() }, captionGlyph(st.maximized ? 'restore' : 'maximize')),
        h('button', { class: 'winbtn close', 'aria-label': S.closeWindow, onClick: () => bridge.window.close() }, captionGlyph('close'))));

    const isRouter = active && active.view !== 'internal';
    const badge = active?.badge;
    // canvas: internal pages other than the start page show their own address (routerpage://routers)
    const internalAddr = active?.view === 'pdf' ? 'routerpage://print-preview'
      : active?.view !== 'internal' ? ''
      : active.page === 'routers' ? 'routerpage://routers'
      : active.page === 'settings' ? `routerpage://settings/${active.section ?? 'general'}` : '';
    const addrValue = st.typing ?? (active?.address || internalAddr);
    const input = h('input', {
      type: 'text', dir: 'ltr', spellcheck: 'false', autocomplete: 'off', 'aria-label': S.addressLabel, placeholder: S.addressPlaceholder, value: addrValue, 'data-k': 'addr',
      onInput: (e: Event) => { st.typing = (e.target as HTMLInputElement).value; },
      onFocus: (e: Event) => (e.target as HTMLInputElement).select(),
      onBlur: () => { if (!rendering) st.typing = null; },
      onKeydown: (e: KeyboardEvent) => {
        // an internal page's own routerpage:// address is not a router to open
        if (e.key === 'Enter') { const v = (e.target as HTMLInputElement).value.trim(); st.typing = null; if (v && !v.startsWith('routerpage://')) bridge.nav.open(v, e.altKey ? 'newTab' : 'current'); (e.target as HTMLInputElement).blur(); }
        else if (e.key === 'Escape') { st.typing = null; (e.target as HTMLInputElement).blur(); render(); }
      },
    });
    const bar = h('span', { class: ['loadbar', active?.failed && 'failed'], 'aria-hidden': 'true', style: { width: active?.progress != null ? Math.round(active.progress * 100) + '%' : '0%', opacity: active?.progress != null ? 1 : 0 } });

    const upd = st.updater;
    const updateNotice =
      upd && (upd.status === 'available' || upd.status === 'ready')
        ? h('button', {
            class: ['update-pill', upd.status === 'ready' && 'ready'],
            'data-k': 'update-notice',
            'data-testid': 'update-notice',
            title: upd.status === 'ready' ? S.updNoticeReady(upd.version) : S.updNoticeAvailable(upd.version),
            'aria-label': upd.status === 'ready' ? S.updNoticeReady(upd.version) : S.updNoticeAvailable(upd.version),
            onClick: () => bridge.nav.showPage('settings', 'current', 'about'),
          }, icon('download', 14, 2.2), h('span', null, upd.status === 'ready' ? S.updPillReady : S.updPillAvailable(upd.version)))
        : null;

    const toolbar = h('div', { class: 'toolbar' }, bar,
      h('button', { class: 'tb-btn', 'aria-label': S.back, disabled: !active?.canGoBack, onClick: () => bridge.nav.back() }, icon('back', 18, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.forward, disabled: !active?.canGoForward, onClick: () => bridge.nav.forward() }, icon('forward', 18, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.reload, onClick: () => bridge.nav.reload() }, icon('reload', 17, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.startPage, onClick: () => bridge.nav.home() }, icon('home', 17, 2)),
      h('button', { class: ['routers-btn', page === 'routers' && 'on'], 'aria-label': S.myRouters, title: S.myRoutersTitle, 'aria-current': page === 'routers' ? 'page' : null, onClick: () => bridge.nav.showPage('routers') },
        icon('router', 17, 2), S.myRouters),
      h('div', { class: 'addr' },
        badge ? h('span', { class: ['badge', badge.kind === 'tls' && 'tls'], dir: badge.kind === 'tls' ? 'ltr' : null }, icon('shield', 11, 2.4), badge.kind === 'tls' ? badge.label : S.badgeLocal) : null,
        input),
      updateNotice,
      h('button', { class: 'tb-btn', 'aria-label': dark ? S.toLight : S.toDark, title: dark ? S.toLight : S.toDark,
        onClick: () => bridge.settings.set({ mode: dark ? 'light' : 'dark' }) }, dark ? icon('sun', 18, 2) : icon('moon', 17, 2)),
      h('button', { class: ['tb-btn', st.open === 'diagnostics' && 'on'], 'aria-label': S.diagnostics, 'aria-haspopup': 'dialog', 'aria-expanded': String(st.open === 'diagnostics'), title: S.diagnostics,
        onClick: (e: MouseEvent) => bridge.overlay.open({ kind: 'diagnostics', anchor: anchorOf(e.currentTarget as Element) }) }, icon('pulse', 18, 2)),
      h('button', { class: ['tb-btn', st.open === 'mainMenu' && 'on'], 'aria-label': S.menu, 'aria-haspopup': 'menu', 'aria-expanded': String(st.open === 'mainMenu'), title: S.menu,
        onClick: (e: MouseEvent) => bridge.overlay.open({ kind: 'mainMenu', anchor: anchorOf(e.currentTarget as Element) }) }, icon('dotsV', 18)));

    const b = isRouter && active.view === 'router' ? st.banner : null;
    const banner = b ? h('div', { class: 'banner', role: 'status' },
      icon('shield', 14, 2.4),
      S.bannerOpened(b.tls) + (b.signedInAutomatically && b.user ? S.bannerSignedIn(b.user) : ''),
      h('span', { class: 'grow' }),
      h('span', { class: 'right' }, S.bannerRight)) : null;

    rendering = true;
    if (pressed) {
      while (root.children.length > 1) root.lastElementChild!.remove();
      root.append(toolbar, ...(banner ? [banner] : []));
    } else {
      morph(root, [tabs, toolbar, banner]);
      drag.glide(tabs);
    }
    rendering = false;
  }
  ready = true;
  render();
  // how many tabs fit depends on the width
  window.addEventListener('resize', () => render());
  // the caption glyphs are drawn for one pixel ratio: draw again when the window moves to another screen
  const watchRatio = () =>
    window.matchMedia(`(resolution: ${window.devicePixelRatio}dppx)`).addEventListener('change', () => { render(); watchRatio(); }, { once: true });
  watchRatio();
}
