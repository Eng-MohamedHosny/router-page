/**
 * Language & RTL resolution shared by main, renderer, and unit tests.
 * Zero dependencies, plain functions.
 */

export type LanguageSetting = 'system' | 'en' | 'ar';
export type ResolvedLanguage = 'en' | 'ar';

export const LANGUAGE_SETTINGS: readonly LanguageSetting[] = ['system', 'en', 'ar'];

/** True when a BCP-47 / OS locale tag denotes Arabic (e.g. "ar", "ar-EG", "ar_SA"). */
export function isArabicLocale(tag: string | null | undefined): boolean {
  if (!tag) return false;
  return /^ar(?:$|[-_])/i.test(tag.trim());
}

/**
 * Resolves the OS/Electron locale to 'ar' or 'en'.
 * Checks the primary app locale first, then the top preferred system language (index 0)
 * so a user whose primary Windows language is Arabic gets Arabic even if Electron fell back
 * to an English pak, while an English Windows user with an Arabic secondary keyboard stays English.
 */
export function resolveSystemLanguage(
  locale: string | null | undefined,
  preferredLanguages?: readonly string[] | null,
): ResolvedLanguage {
  if (isArabicLocale(locale)) return 'ar';
  if (preferredLanguages && preferredLanguages.length > 0 && isArabicLocale(preferredLanguages[0])) return 'ar';
  return 'en';
}

export function resolveLanguage(setting: LanguageSetting, systemLanguage: ResolvedLanguage): ResolvedLanguage {
  return setting === 'system' ? systemLanguage : setting;
}

export function isRtl(lang: ResolvedLanguage): boolean {
  return lang === 'ar';
}

export function dirFor(lang: ResolvedLanguage): 'rtl' | 'ltr' {
  return lang === 'ar' ? 'rtl' : 'ltr';
}
