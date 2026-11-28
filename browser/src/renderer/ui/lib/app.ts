// Shared boot for the three views: the bridge and the theme/mode/language/dir/low-resource attributes on <html>.
import type { AppInfo, ResolvedLanguage, RpBridge, Settings } from '../../../shared/contract';
import { dirFor, resolveLanguage } from '../../../shared/locale';
import { setLanguage } from './strings';

export function rp(): RpBridge {
  if (!window.rp) throw new Error('window.rp is missing: the preload (app) or the mock (preview) must provide it');
  return window.rp;
}

export function resolvedMode(s: Settings): 'light' | 'dark' {
  return s.mode === 'system' ? (s.systemDark ? 'dark' : 'light') : s.mode;
}

export function resolvedLanguage(s: Pick<Settings, 'language' | 'systemLanguage'>): ResolvedLanguage {
  return resolveLanguage(s.language ?? 'system', s.systemLanguage ?? 'en');
}

export function applyLanguage(lang: ResolvedLanguage): void {
  const root = document.documentElement;
  root.setAttribute('lang', lang);
  root.setAttribute('dir', dirFor(lang));
  setLanguage(lang);
}

export function applyTheme(s: Settings, info?: AppInfo): void {
  const root = document.documentElement;
  root.setAttribute('data-theme', s.theme);
  root.setAttribute('data-mode', resolvedMode(s));
  applyLanguage(resolvedLanguage(s));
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


export const reducedMotion = (): boolean => window.matchMedia('(prefers-reduced-motion: reduce)').matches;
