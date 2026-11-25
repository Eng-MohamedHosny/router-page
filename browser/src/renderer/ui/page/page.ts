// The page view: renders the internal screen for the active tab (start, routers, settings, onboarding,
// loading, error) from screen.onRoute / getCurrent and the pushes. Switching screens resets per-screen state.
import type { RouterStatus } from '../../../shared/contract';
import { boot, heroId, onHeroChange, resolvedMode, rp } from '../lib/app';
import { morph } from '../lib/dom';
import { type Ctx, makeArtCache, type PageState } from './ctx';
import { routersScreen, startScreen } from './screens-main';
import { errorScreen, loadingScreen, onboardingScreen, settingsScreen } from './screens-flow';

export async function startPage(): Promise<void> {
  const bridge = rp();
  const root = document.getElementById('root')!;
  document.documentElement.style.setProperty('--rp-view-top', '94px');

  let st: PageState;
  const dark = () => resolvedMode(st.settings) === 'dark';
  const arts = makeArtCache(dark);
  const used = new Set<string>();

  const { info, settings } = await boot((s) => { st.settings = s; render(); });
  if (info.webgl3d) {
    // Modern only: the 3D hero bundle. Legacy never loads it (and dist/legacy has no hero3d.js).
    const s = document.createElement('script');
    s.src = 'hero3d.js';
    document.body.appendChild(s);
  }
  const [cur, routers] = await Promise.all([bridge.screen.getCurrent(), bridge.routers.list()]);
  st = {
    info, settings, routers, status: new Map(), progress: cur.progress, error: cur.error, hero: heroId(), ui: {}, scan: null,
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
  bridge.routers.onStatus((list: RouterStatus[]) => { list.forEach((s) => st.status.set(s.id, s)); render(); });
  onHeroChange((id) => { st.hero = id; render(); });
  void bridge.routers.check().then((list) => { list.forEach((s) => st.status.set(s.id, s)); render(); });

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
