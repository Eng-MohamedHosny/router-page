/**
 * Validation of everything a UI renderer sends over IPC. Renderers are our own files, but they are
 * treated as untrusted: every argument is rebuilt here from known keys (unknown keys are stripped),
 * strings are length-capped and addresses go through scope-policy. Pure: no Electron imports.
 */
import fs from 'node:fs';
import path from 'node:path';
import type {
  AnchorRect,
  InternalPage,
  OpenTarget,
  OverlayRequest,
  ResolvedLanguage,
  RouterDraft,
  SettingsPatch,
  SettingsSection,
  SignInAnswer,
  Toast,
} from '../shared/contract';
import { LANGUAGE_SETTINGS } from '../shared/locale';
import { CATALOG, currentArtId } from '../renderer/ui/lib/catalog';
import { classifyAddress } from './scope-policy';
import { mainStrings } from './ui/strings-main';

export const LIMITS = {
  routerName: 60,
  ip: 45,
  user: 64,
  password: 128,
  address: 2048,
  findQuery: 256,
  toastText: 200,
  id: 64,
  maxRouters: 100,
  zoomMin: 50,
  zoomMax: 200,
} as const;

const isObject = (v: unknown): v is Record<string, unknown> => !!v && typeof v === 'object' && !Array.isArray(v);

export function str(v: unknown, max: number): string | null {
  return typeof v === 'string' && v.length <= max ? v : null;
}

/** Ids we generate (and the UI echoes back). */
export function id(v: unknown): string | null {
  return typeof v === 'string' && /^[A-Za-z0-9_-]{1,64}$/.test(v) ? v : null;
}

function oneOf<T extends string>(v: unknown, allowed: readonly T[]): T | null {
  return typeof v === 'string' && (allowed as readonly string[]).includes(v) ? (v as T) : null;
}

export const PAGES: readonly InternalPage[] = ['start', 'routers', 'settings', 'onboarding'];
export const SECTIONS: readonly SettingsSection[] = ['general', 'appearance', 'security', 'signins', 'routers', 'about'];

export const page = (v: unknown): InternalPage | null => oneOf(v, PAGES);
export const section = (v: unknown): SettingsSection | undefined => oneOf(v, SECTIONS) ?? undefined;
export const openTarget = (v: unknown): OpenTarget => oneOf(v, ['current', 'newTab', 'newWindow'] as const) ?? 'current';
export const signInAnswer = (v: unknown): SignInAnswer | null => oneOf(v, ['allow', 'allow-and-update', 'deny'] as const);

/**
 * A saved router's address: a dotted-quad PRIVATE IPv4 address that scope-policy accepts (RFC1918 /
 * CGNAT). Public, loopback, APIPA, multicast and broadcast are refused (loopback only in test mode,
 * for the mock router). The network (.0) and directed-broadcast (.255) addresses are refused too.
 */
export function routerIp(v: unknown, testMode: boolean): string | null {
  if (typeof v !== 'string') return null;
  const t = v.trim();
  if (!/^(0|[1-9]\d{0,2})(\.(0|[1-9]\d{0,2})){3}$/.test(t)) return null; // no leading zeros (octal trick)
  const c = classifyAddress(t);
  if (!c || c.family !== 4) return null;
  if (testMode && c.cls === 'loopback') return t;
  if (c.cls !== 'private') return null;
  const last = t.slice(t.lastIndexOf('.') + 1);
  if (last === '0' || last === '255') return null;
  return t;
}

/**
 * The saved router that already has this address, other than `self`. One router per address: a save that
 * takes another's is refused.
 */
export function addressOwner<T extends { id: string; ip: string }>(routers: readonly T[], ip: string, self?: string): T | undefined {
  return routers.find((r) => r.ip === ip && r.id !== self);
}

export const addressTaken = (name: string, lang: ResolvedLanguage = 'en'): string => mainStrings(lang).valAddressTaken(name);

// ------------------------------------------------------------------ icons

export const ICON_FALLBACK_PATTERN = /^[A-Za-z0-9-]{1,40}$/;

/**
 * The icon catalog = the file names in the designer's asset folder (<uiDir>/assets/routers/*.webp).
 * When that folder is absent (placeholder UI) any short [A-Za-z0-9-] id is accepted (catalog ids
 * such as 'setA3' are mixed case).
 */
export function loadIconCatalog(uiDir: string): ReadonlySet<string> {
  try {
    const names = fs
      .readdirSync(path.join(uiDir, 'assets', 'routers'))
      .filter((f) => /\.(webp|png)$/i.test(f))
      .map((f) => f.replace(/\.(webp|png)$/i, ''))
      .filter((n) => ICON_FALLBACK_PATTERN.test(n));
    return new Set(names);
  } catch {
    return new Set();
  }
}

export function iconId(v: unknown, catalog: ReadonlySet<string>): string | null {
  if (typeof v !== 'string' || !ICON_FALLBACK_PATTERN.test(v)) return null;
  return catalog.size === 0 || catalog.has(v) ? v : null;
}

// ------------------------------------------------------------------ routers

export type DraftCheck =
  | { ok: true; draft: RouterDraft }
  | { ok: false; field: 'name' | 'ip' | 'user' | 'password' | 'general'; message: string };

export function routerDraft(raw: unknown, opts: { testMode: boolean; icons: ReadonlySet<string>; lang?: ResolvedLanguage }): DraftCheck {
  const m = mainStrings(opts.lang);
  if (!isObject(raw)) return { ok: false, field: 'general', message: m.valInvalidRequest };
  let existing: string | undefined;
  if (raw.id !== undefined && raw.id !== null) {
    const i = id(raw.id);
    if (!i) return { ok: false, field: 'general', message: m.valUnknownRouter };
    existing = i;
  }
  const name = str(raw.name, 512)?.replace(/[\u0000-\u001f\u007f]/g, '').trim();
  if (!name) return { ok: false, field: 'name', message: m.valAddName };
  if (name.length > LIMITS.routerName) return { ok: false, field: 'name', message: m.valNameTooLong };
  const ip = routerIp(raw.ip, opts.testMode);
  if (!ip) {
    const filled = typeof raw.ip === 'string' && raw.ip.trim() !== '';
    return {
      ok: false,
      field: 'ip',
      message: filled ? m.valEnterLocalIp : m.valAddIp,
    };
  }
  const icon = iconId(typeof raw.icon === 'string' ? currentArtId(raw.icon) : raw.icon, opts.icons);
  if (!icon) return { ok: false, field: 'general', message: m.valChooseIcon };
  const rememberSignIn = raw.rememberSignIn === true;
  const draft: RouterDraft = { name, ip, icon, rememberSignIn };
  if (existing) draft.id = existing;
  if (rememberSignIn) {
    if (raw.user !== undefined) {
      const user = str(raw.user, LIMITS.user);
      if (user === null) return { ok: false, field: 'user', message: m.valUserTooLong };
      draft.user = user.trim();
    }
    if (raw.password !== undefined) {
      const password = str(raw.password, LIMITS.password);
      if (password === null) return { ok: false, field: 'password', message: m.valPassTooLong };
      draft.password = password;
    }
  }
  return { ok: true, draft };
}

// ------------------------------------------------------------------ settings

const APPEARANCE_KEYS = ['theme', 'mode', 'zoomPercent', 'hero'] as const;

/** Settings.hero: only an id of the art catalog the UI ships (3D models and 2D routers). */
export const HERO_IDS: ReadonlySet<string> = new Set(CATALOG.map((c) => c.id));
/** Settings keys that exist but are NOT part of "appearance": a restricted role naming one is rejected. */
export const NON_APPEARANCE_KEYS = ['security', 'onboardingDone', 'autoCheckUpdates', 'recentIps', 'systemDark', 'strictPublic', 'language', 'systemLanguage'] as const;

export function clampZoom(v: number): number {
  return Math.min(LIMITS.zoomMax, Math.max(LIMITS.zoomMin, Math.round(v)));
}

export function settingsPatch(raw: unknown): SettingsPatch {
  const out: SettingsPatch = {};
  if (!isObject(raw)) return out;
  const theme = oneOf(raw.theme, ['sky', 'midnight', 'violet'] as const);
  if (theme) out.theme = theme;
  const mode = oneOf(raw.mode, ['light', 'dark', 'system'] as const);
  if (mode) out.mode = mode;
  const language = oneOf(raw.language, LANGUAGE_SETTINGS);
  if (language) out.language = language;
  if (typeof raw.zoomPercent === 'number' && Number.isFinite(raw.zoomPercent)) out.zoomPercent = clampZoom(raw.zoomPercent);
  if (typeof raw.onboardingDone === 'boolean') out.onboardingDone = raw.onboardingDone;
  if (typeof raw.autoCheckUpdates === 'boolean') out.autoCheckUpdates = raw.autoCheckUpdates;
  if (typeof raw.hero === 'string' && HERO_IDS.has(raw.hero)) out.hero = raw.hero;
  if (isObject(raw.security)) {
    const s: NonNullable<SettingsPatch['security']> = {};
    for (const k of ['allowLegacyTls', 'acceptOldCerts', 'askBeforeSavedSignIn'] as const) {
      if (typeof raw.security[k] === 'boolean') s[k] = raw.security[k] as boolean;
    }
    out.security = s;
  }
  return out;
}

/** True when a patch only touches theme / mode / zoomPercent / hero (unknown keys are ignored). */
export function isAppearanceOnly(raw: unknown): boolean {
  if (!isObject(raw)) return false;
  return !Object.keys(raw).some((k) => (NON_APPEARANCE_KEYS as readonly string[]).includes(k));
}
export { APPEARANCE_KEYS };

// ------------------------------------------------------------------ overlay

export function anchor(raw: unknown): AnchorRect | null {
  if (!isObject(raw)) return null;
  const n = (v: unknown) => (typeof v === 'number' && Number.isFinite(v) ? Math.min(20000, Math.max(-20000, v)) : null);
  const x = n(raw.x);
  const y = n(raw.y);
  const width = n(raw.width);
  const height = n(raw.height);
  return x === null || y === null || width === null || height === null ? null : { x, y, width, height };
}

export function toast(raw: unknown): Toast | null {
  if (!isObject(raw)) return null;
  const tone = oneOf(raw.tone, ['ok', 'bad'] as const);
  const text = typeof raw.text === 'string' ? raw.text.slice(0, LIMITS.toastText) : '';
  return tone && text ? { tone, text } : null;
}

/** A prefill never carries a password: whatever the sender put there is dropped. */
function prefill(raw: unknown): Partial<RouterDraft> | undefined {
  if (!isObject(raw)) return undefined;
  const out: Partial<RouterDraft> = {};
  if (typeof raw.name === 'string') out.name = raw.name.slice(0, LIMITS.routerName);
  if (typeof raw.ip === 'string') out.ip = raw.ip.slice(0, LIMITS.ip);
  if (typeof raw.icon === 'string' && ICON_FALLBACK_PATTERN.test(raw.icon)) out.icon = raw.icon;
  if (typeof raw.rememberSignIn === 'boolean') out.rememberSignIn = raw.rememberSignIn;
  if (typeof raw.user === 'string') out.user = raw.user.slice(0, LIMITS.user);
  return out;
}

/** The overlay requests a RENDERER may ask for. confirmSignIn, toast and find are main's / their own calls. */
export function overlayRequest(raw: unknown): OverlayRequest | null {
  if (!isObject(raw)) return null;
  switch (raw.kind) {
    case 'mainMenu':
    case 'diagnostics': {
      const a = anchor(raw.anchor);
      return a ? { kind: raw.kind, anchor: a } : null;
    }
    case 'routerMenu': {
      const a = anchor(raw.anchor);
      const routerId = id(raw.routerId);
      return a && routerId ? { kind: 'routerMenu', routerId, anchor: a } : null;
    }
    case 'routerDialog': {
      const routerId = raw.routerId === null || raw.routerId === undefined ? null : id(raw.routerId);
      if (raw.routerId && !routerId) return null;
      const p = prefill(raw.prefill);
      return p ? { kind: 'routerDialog', routerId, prefill: p } : { kind: 'routerDialog', routerId };
    }
    default:
      return null;
  }
}
