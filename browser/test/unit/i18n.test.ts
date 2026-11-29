// WS12: Arabic UI. Every EN key has an AR twin of the same shape; locale + RTL helpers.
import { describe, expect, it } from 'vitest';
import { AR, EN, SC_AR, SC_EN, arCount, catalogTitle, certProblemLabel, stringsFor } from '../../src/renderer/ui/lib/strings';
import { MAIN_AR, MAIN_EN, mainStrings } from '../../src/main/ui/strings-main';
import { dirFor, isArabicLocale, isRtl, resolveLanguage, resolveSystemLanguage } from '../../src/shared/locale';
import { anchoredPanelLeft, routerMenuLeft, tabDragStep } from '../../src/renderer/ui/lib/rtl';
import { settingsPatch } from '../../src/main/validate';

type Problem = string;

/** Walks EN and AR together; returns a list of mismatches (path + why). */
function compare(en: unknown, ar: unknown, path: string, out: Problem[]): void {
  if (typeof en === 'function') {
    if (typeof ar !== 'function') return void out.push(`${path}: not a function in AR`);
    const args = Array.from({ length: Math.max(en.length, 3) }, () => 'x');
    let enOut: unknown;
    try { enOut = (en as (...a: unknown[]) => unknown)(...args); } catch { return; }
    const arOut = (ar as (...a: unknown[]) => unknown)(...args);
    if (typeof arOut !== typeof enOut) out.push(`${path}: returns ${typeof arOut}, EN returns ${typeof enOut}`);
    else if (typeof arOut === 'string' && typeof enOut === 'string' && enOut.trim() !== '' && arOut.trim() === '') out.push(`${path}: empty`);
    return;
  }
  if (typeof en === 'string') {
    if (typeof ar !== 'string') return void out.push(`${path}: not a string in AR`);
    if (en.trim() !== '' && ar.trim() === '') out.push(`${path}: empty`);
    return;
  }
  if (Array.isArray(en)) {
    if (!Array.isArray(ar)) return void out.push(`${path}: not an array in AR`);
    if (ar.length !== en.length) out.push(`${path}: length ${ar.length} vs ${en.length}`);
    en.forEach((v, i) => compare(v, ar[i], `${path}[${i}]`, out));
    return;
  }
  if (en && typeof en === 'object') {
    if (!ar || typeof ar !== 'object') return void out.push(`${path}: not an object in AR`);
    for (const k of Object.keys(en)) {
      if (!Object.prototype.hasOwnProperty.call(ar, k)) out.push(`${path}.${k}: missing in AR`);
      else compare((en as Record<string, unknown>)[k], (ar as Record<string, unknown>)[k], `${path}.${k}`, out);
    }
  }
}

const hasArabic = (s: string) => /[؀-ۿ]/.test(s);

describe('string tables', () => {
  it.each([
    ['renderer', EN, AR],
    ['chrome', SC_EN, SC_AR],
    ['main', MAIN_EN, MAIN_AR],
  ])('%s: AR has every EN key with the same shape, none empty', (_n, en, ar) => {
    const problems: Problem[] = [];
    compare(en, ar, '', problems);
    expect(problems).toEqual([]);
  });

  it('AR tables are actually Arabic (spot checks)', () => {
    expect(hasArabic(AR.startTitle)).toBe(true);
    expect(hasArabic(AR.settings)).toBe(true);
    expect(hasArabic(SC_AR.home)).toBe(true);
    expect(hasArabic(MAIN_AR.tooManyWindows)).toBe(true);
  });

  it('keeps the brand name in Latin letters', () => {
    expect(AR.appName).toBe('Router Page');
  });

  it('picks the table by language', () => {
    expect(stringsFor('ar')).toBe(AR);
    expect(stringsFor('en')).toBe(EN);
    expect(mainStrings('ar')).toBe(MAIN_AR);
    expect(mainStrings()).toBe(MAIN_EN);
  });

  it('unknown catalog ids and cert tokens fall back safely', () => {
    expect(catalogTitle('no-such-id', 'Fallback', 'ar')).toBe('Fallback');
    expect(certProblemLabel('__proto__', 'ar')).toBe('__proto__');
  });
});

describe('locale resolution', () => {
  it('detects Arabic tags', () => {
    for (const t of ['ar', 'ar-EG', 'AR_sa', ' ar ']) expect(isArabicLocale(t)).toBe(true);
    for (const t of ['en-US', 'arn', 'fr', '', null, undefined]) expect(isArabicLocale(t)).toBe(false);
  });

  it('system language: app locale first, then the top preferred language only', () => {
    expect(resolveSystemLanguage('ar-EG')).toBe('ar');
    expect(resolveSystemLanguage('en-US', ['ar-EG', 'en-US'])).toBe('ar');
    expect(resolveSystemLanguage('en-US', ['en-US', 'ar-EG'])).toBe('en');
    expect(resolveSystemLanguage(undefined, null)).toBe('en');
  });

  it('setting overrides the system language', () => {
    expect(resolveLanguage('system', 'ar')).toBe('ar');
    expect(resolveLanguage('system', 'en')).toBe('en');
    expect(resolveLanguage('en', 'ar')).toBe('en');
    expect(resolveLanguage('ar', 'en')).toBe('ar');
  });

  it('direction', () => {
    expect(isRtl('ar')).toBe(true);
    expect(dirFor('ar')).toBe('rtl');
    expect(dirFor('en')).toBe('ltr');
  });

  it('settings patch accepts only known languages', () => {
    expect(settingsPatch({ language: 'ar' }).language).toBe('ar');
    expect(settingsPatch({ language: 'system' }).language).toBe('system');
    expect(settingsPatch({ language: 'fr' }).language).toBeUndefined();
    expect(settingsPatch({ systemLanguage: 'ar' })).not.toHaveProperty('systemLanguage');
  });
});

describe('RTL geometry', () => {
  const anchor = { x: 900, y: 10, width: 32, height: 32 };

  it('anchored panel: right edges align in LTR, left edges in RTL, clamped', () => {
    expect(anchoredPanelLeft(anchor, 300, 1200, false)).toBe(900 + 32 - 300);
    expect(anchoredPanelLeft(anchor, 300, 1200, true)).toBe(892); // 900 clamped to 1200-300-8
    expect(anchoredPanelLeft({ ...anchor, x: 100 }, 300, 1200, true)).toBe(100);
  });

  it('router menu from a right-click opens towards the reading direction', () => {
    const click = { x: 500, y: 50, width: 0, height: 0 };
    expect(routerMenuLeft(click, 200, 1200, false)).toBe(500);
    expect(routerMenuLeft(click, 200, 1200, true)).toBe(300);
  });

  it('tab drag: dragging the first tab towards the end moves it in both directions', () => {
    const ltr = [{ left: 0, width: 100 }, { left: 100, width: 100 }, { left: 200, width: 100 }];
    expect(tabDragStep(ltr, 0, 160, false, false).to).toBe(2);
    expect(tabDragStep(ltr, 0, 60, false, false).to).toBe(1);
    // RTL: index 0 is the rightmost tab; moving it left (negative dx) moves it towards the end.
    const rtl = [{ left: 200, width: 100 }, { left: 100, width: 100 }, { left: 0, width: 100 }];
    expect(tabDragStep(rtl, 0, -160, false, true).to).toBe(2);
    expect(tabDragStep(rtl, 0, -60, false, true).to).toBe(1);
    expect(tabDragStep(rtl, 0, 50, false, true).dx).toBe(0); // clamped: nothing to the right of the first tab
  });
});

describe('Arabic counted nouns follow the Arabic plural rules', () => {
  const f = { zero: 'zero', one: 'one', two: 'two', few: '# few', many: '# many', other: '# other' };
  it('picks the form by count', () => {
    expect([0, 1, 2, 3, 10, 11, 99, 100, 101, 103, 111].map((n) => arCount(n, f))).toEqual(
      ['zero', 'one', 'two', '3 few', '10 few', '11 many', '99 many', '100 other', '101 other', '103 few', '111 many']);
  });
  it('reads naturally in the routers lead and the timeout line', () => {
    expect(AR.routersLead(1)).toMatch(/^راوتر واحد محفوظ/);
    expect(AR.routersLead(2)).toMatch(/^راوتران محفوظان/);
    expect(AR.routersLead(5)).toMatch(/^5 راوترات محفوظة/);
    expect(AR.routersLead(12)).toMatch(/^12 راوتراً محفوظاً/);
    expect(AR.errLead.timeout('192.168.1.1', 2)).toContain('ثانيتين');
    expect(AR.errLead.timeout('192.168.1.1', 8)).toContain('8 ثوانٍ');
  });
});
