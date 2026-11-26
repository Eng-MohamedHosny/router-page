// The chrome view (94px; 130px with the router banner): tab strip, toolbar, address pill, loading bar.
// Canvas: 00d Linked flow, tab strip + toolbar.
import type { OverlayRequest, PageBanner, SavedRouter, Settings, TabInfo } from '../../../shared/contract';
import { boot, resolvedMode, rp } from '../lib/app';
import { h, icon, morph } from '../lib/dom';
import { S } from '../lib/strings';

interface State { tabs: TabInfo[]; banner: PageBanner | null; settings: Settings; routers: SavedRouter[]; maximized: boolean; typing: string | null; open: OverlayRequest['kind'] | null }

export async function startChrome(): Promise<void> {
  const bridge = rp();
  const root = document.getElementById('root')!;
  const st: State = { tabs: [], banner: null, settings: null as unknown as Settings, routers: [], maximized: false, typing: null, open: null };
  let ready = false;
  const { settings } = await boot((s) => { st.settings = s; if (ready) render(); });
  st.settings ??= settings;
  const cur = await bridge.screen.getCurrent();
  st.banner = cur.banner;
  st.routers = await bridge.routers.list();

  bridge.tabs.onChange((t) => { st.tabs = t; render(); });
  bridge.screen.onBanner((b) => { st.banner = b; render(); });
  bridge.routers.onChange((l) => { st.routers = l; render(); });
  bridge.window.onMaximized((m) => { st.maximized = m; render(); });
  // canvas: ⋮ and diagnostics stay highlighted while their panel is open
  bridge.overlay.onOpenChange((o) => { st.open = o?.kind ?? null; render(); });

  const anchorOf = (el: Element) => { const r = el.getBoundingClientRect(); return { x: r.left, y: r.top, width: r.width, height: r.height }; };

  // No keyboard shortcuts here: the app handles them for every view (main/ui/shortcuts.ts).

  // re-rendering takes the focused address input out of the document, which fires its blur: that blur must
  // not throw away what the user is typing
  let rendering = false;

  function render(): void {
    const active = st.tabs.find((t) => t.active) ?? st.tabs[0];
    const dark = resolvedMode(st.settings) === 'dark';
    const page = active?.view === 'internal' ? active.page : null;

    const tabs = h('div', { class: 'tabs', role: 'tablist', 'aria-label': 'Tabs' },
      h('div', { class: 'app-icon-wrap' }, h('div', { class: 'app-icon' }, icon('app', 18, 2, { label: S.appName }))),
      st.tabs.map((t) => {
        const ic = t.view === 'internal' && t.page === 'settings' ? 'gear' : 'router';
        return h('div', { class: ['tab', t.active && 'active'] },
          h('button', { class: 'tab-main', role: 'tab', 'aria-selected': String(t.active), 'data-k': 'tab-' + t.id, onClick: () => bridge.tabs.activate(t.id),
            onAuxclick: (e: MouseEvent) => { if (e.button === 1) bridge.tabs.close(t.id); } },
            t.view === 'loading' ? icon('spinner', 14, 2.6, { class: 'spin' }) : icon(ic, 14, 2),
            h('span', { class: 'tab-title' }, t.title)),
          h('button', { class: 'tab-close', 'aria-label': `${S.closeTab}: ${t.title}`, onClick: () => bridge.tabs.close(t.id) }, icon('close', 12, 2.4)));
      }),
      h('button', { class: 'tab-new', 'aria-label': S.newTab, title: `${S.newTab} (Ctrl+T)`, onClick: () => bridge.tabs.newTab() }, icon('plus', 15, 2)),
      h('div', { class: 'tabs-spacer' }),
      h('div', { class: 'winbtns' },
        h('button', { class: 'winbtn', 'aria-label': S.minimize, onClick: () => bridge.window.minimize() }, icon('minimize', 14, 1.6)),
        h('button', { class: 'winbtn', 'aria-label': st.maximized ? S.restore : S.maximize, onClick: () => bridge.window.toggleMaximize() }, icon(st.maximized ? 'restore' : 'maximize', 12, 1.8)),
        h('button', { class: 'winbtn close', 'aria-label': S.closeWindow, onClick: () => bridge.window.close() }, icon('close', 14, 1.6))));

    const isRouter = active && active.view !== 'internal';
    const badge = active?.badge;
    // canvas: internal pages other than the start page show their own address (routerpage://routers)
    const internalAddr = active?.view !== 'internal' ? ''
      : active.page === 'routers' ? 'routerpage://routers'
      : active.page === 'settings' ? `routerpage://settings/${active.section ?? 'general'}` : '';
    const addrValue = st.typing ?? (active?.address || internalAddr);
    const input = h('input', {
      type: 'text', spellcheck: 'false', autocomplete: 'off', 'aria-label': S.addressLabel, placeholder: S.addressPlaceholder, value: addrValue, 'data-k': 'addr',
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

    const toolbar = h('div', { class: 'toolbar' }, bar,
      h('button', { class: 'tb-btn', 'aria-label': S.back, disabled: !active?.canGoBack, onClick: () => bridge.nav.back() }, icon('back', 18, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.forward, disabled: !active?.canGoForward, onClick: () => bridge.nav.forward() }, icon('forward', 18, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.reload, onClick: () => bridge.nav.reload() }, icon('reload', 17, 2)),
      h('button', { class: 'tb-btn', 'aria-label': S.startPage, onClick: () => bridge.nav.home() }, icon('home', 17, 2)),
      h('button', { class: ['routers-btn', page === 'routers' && 'on'], 'aria-label': S.myRouters, title: S.myRoutersTitle, 'aria-current': page === 'routers' ? 'page' : null, onClick: () => bridge.nav.showPage('routers') },
        icon('router', 17, 2), S.myRouters),
      h('div', { class: 'addr' },
        badge ? h('span', { class: ['badge', badge.kind === 'tls' && 'tls'] }, icon('shield', 11, 2.4), badge.kind === 'tls' ? badge.label : S.badgeLocal) : null,
        input),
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
    morph(root, [tabs, toolbar, banner]);
    rendering = false;
  }
  ready = true;
  render();
}
