/** `bg` of each theme (docs/design-handoff/tokens.json): the window never flashes white before the UI paints. */
import type { Settings, ThemeId } from '../../shared/contract';

export const THEME_BACKGROUND: Record<ThemeId, { light: string; dark: string }> = {
  sky: { light: '#EDF3F9', dark: '#0F1115' },
  midnight: { light: '#EDF3F9', dark: '#081120' },
  violet: { light: '#EEEBF8', dark: '#0B0A18' },
};

export const isDark = (s: Pick<Settings, 'mode' | 'systemDark'>): boolean => s.mode === 'dark' || (s.mode === 'system' && s.systemDark);

export const backgroundFor = (s: Pick<Settings, 'theme' | 'mode' | 'systemDark'>): string =>
  THEME_BACKGROUND[s.theme][isDark(s) ? 'dark' : 'light'];
