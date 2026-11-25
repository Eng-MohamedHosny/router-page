// Shared boot for the three views: the bridge, theme/mode/low-resource classes on <html>, and the
// start-page hero choice.
import type { AppInfo, RpBridge, Settings } from '../../../shared/contract';
import { DEFAULT_HERO, findArt } from './catalog';

export function rp(): RpBridge {
  if (!window.rp) throw new Error('window.rp is missing: the preload (app) or the mock (preview) must provide it');
  return window.rp;
}

export function resolvedMode(s: Settings): 'light' | 'dark' {
  return s.mode === 'system' ? (s.systemDark ? 'dark' : 'light') : s.mode;
}

export function applyTheme(s: Settings, info?: AppInfo): void {
  const root = document.documentElement;
  root.setAttribute('data-theme', s.theme);
  root.setAttribute('data-mode', resolvedMode(s));
  if (info) {
    root.setAttribute('data-channel', info.channel);
    root.classList.toggle('rp-lowres', info.lowResource);
  }
}

export interface Boot { info: AppInfo; settings: Settings }

/** Loads app info + settings, applies the theme, and keeps it live. */
export async function boot(onSettings?: (s: Settings) => void): Promise<Boot> {
  const bridge = rp();
  const [info, settings] = await Promise.all([bridge.app.info(), bridge.settings.get()]);
  applyTheme(settings, info);
  bridge.settings.onChange((s) => { applyTheme(s, info); onSettings?.(s); });
  return { info, settings };
}

// ---- start-page hero (owner decision: the picker lives in Settings → Appearance).
// The contract has no field for it yet (see FIDELITY.md "Contract changes"), so the choice lives in this
// UI's own storage, shared by all UI views of the trusted ui session.
const HERO_KEY = 'rp.hero';
export function heroId(): string {
  let v: string | null = null;
  try { v = localStorage.getItem(HERO_KEY); } catch { /* storage off */ }
  return findArt(v ?? DEFAULT_HERO).id;
}
export function setHeroId(id: string): void {
  try { localStorage.setItem(HERO_KEY, id); } catch { /* storage off */ }
  window.dispatchEvent(new CustomEvent('rp-hero', { detail: id }));
}
export function onHeroChange(cb: (id: string) => void): void {
  window.addEventListener('rp-hero', () => cb(heroId()));
  window.addEventListener('storage', (e) => { if (e.key === HERO_KEY) cb(heroId()); });
}

export const reducedMotion = (): boolean => window.matchMedia('(prefers-reduced-motion: reduce)').matches;
