// The page view: renders the internal screen for the active tab (start, routers, settings, onboarding,
// loading, error) from screen.onRoute / getCurrent and the pushes. Switching screens resets per-screen state.
import type { RouterStatus, Settings } from '../../../shared/contract';
import { boot, resolvedMode, rp } from '../lib/app';
import { morph } from '../lib/dom';
import { type Ctx, makeArtCache, type PageState } from './ctx';
import { routersScreen, startScreen } from './screens-main';
import { errorScreen, loadingScreen, onboardingScreen, settingsScreen } from './screens-flow';

export async function startPage(): Promise<void> {
  const bridge = rp();
  const root = document.getElementById('root')!;
  document.documentElement.style.setProperty('--rp-view-top', '94px');

  let st: PageState;
  // main zooms this view: anchors it sends and the window background must be scaled back
  const applyZoom = (s: Settings) => {
    const zoom = s.zoomPercent / 100;
    document.documentElement.style.setProperty('--rp-zoom', String(zoom));
    document.documentElement.style.setProperty('--rp-unzoom', String(1 / zoom));
  };
  const dark = () => resolvedMode(st.settings) === 'dark';
  const arts = makeArtCache(dark);
  const used = new Set<string>();

  // the replayed settings can arrive before the state below exists (the app answers asynchronously)
  let latest: Settings | undefined;
  const { info, settings } = await boot((s) => { latest = s; applyZoom(s); if (st) { st.settings = s; render(); } });
  applyZoom(latest ?? settings);
  if (info.webgl3d) {
    // Modern only: the 3D hero bundle. Legacy never loads it (and dist/legacy has no hero3d.js).
    const s = document.createElement('script');
    s.src = 'hero3d.js';
    document.body.appendChild(s);
  }
  const [cur, routers, updater] = await Promise.all([bridge.screen.getCurrent(), bridge.routers.list(), bridge.updater.getState()]);
  st = {
    info, settings: latest ?? settings, routers, status: new Map(), progress: cur.progress, error: cur.error, updater, ui: {}, scan: null,
    route: cur.error ? { page: 'error' } : cur.progress ? { page: 'loading' } : { page: settings.onboardingDone ? 'start' : 'onboarding' },
  };

  const ctx: Ctx = {
    st,
    render: () => render(),
    dark,
    art: (key, id, kind, cls) => { used.add(key); return arts.get(key, id, kind, cls); },
    setLit: (key, n) => arts.setLit(key, n),
  };

  bridge.screen.onRoute((r) => {
    const same = r.page === st.route.page && r.section === st.route.section;
    st.route = r;
    if (!same) { st.ui = {}; st.scan = null; }
    render();
  });
  bridge.screen.onProgress((p) => { st.progress = p; if (st.route.page === 'loading') render(); });
  bridge.screen.onError((e) => { st.error = e; if (st.route.page === 'error') render(); });
  bridge.routers.onChange((l) => { st.routers = l; render(); });
  bridge.updater.onChange((u) => {
    st.updater = u;
    if (st.route.page === 'settings' && st.route.section === 'about') render();
  });
  // the app re-checks every few seconds: re-render only when a dot actually changes, so a poll never
  // restarts animations or interrupts the user
  const applyStatus = (list: RouterStatus[]) => {
    let changed = false;
    for (const s of list) {
      if (st.status.get(s.id)?.status !== s.status) changed = true;
      st.status.set(s.id, s);
    }
    if (changed) render();
  };
  bridge.routers.onStatus(applyStatus);
  void bridge.routers.check().then(applyStatus);

  // router-menu highlight: the overlay covers the window while a menu is open, so the first pointer
  // activity back in this view means it has closed
  window.addEventListener('rp-menu-for', (e) => { st.ui.menuFor = (e as CustomEvent<string>).detail; render(); });
  const clearMenu = () => { if (st.ui.menuFor) { st.ui.menuFor = null; render(); } };
  window.addEventListener('pointermove', clearMenu);
  window.addEventListener('focus', clearMenu);

  function render(): void {
    used.clear();
    const p = st.route.page;
    const nodes = p === 'start' ? startScreen(ctx)
      : p === 'routers' ? routersScreen(ctx)
      : p === 'settings' ? settingsScreen(ctx)
      : p === 'onboarding' ? onboardingScreen(ctx)
      : p === 'loading' ? loadingScreen(ctx)
      : errorScreen(ctx);
    morph(root, nodes);
    arts.drop(used);
  }
  render();
}
