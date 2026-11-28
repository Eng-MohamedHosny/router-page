/**
 * App-wide settings (userData/settings.json). `systemDark`, `systemLanguage`, `strictPublic` and `recentIps`
 * are owned by the main process: they are never taken from a patch.
 */
import type { ColorMode, LanguageSetting, ResolvedLanguage, SecuritySettings, Settings, SettingsPatch, ThemeId } from '../../shared/contract';
import { resolveLanguage } from '../../shared/locale';
import { currentArtId, DEFAULT_HERO } from '../../renderer/ui/lib/catalog';
import { oncePerIp } from '../../renderer/ui/lib/chips';
import { clampZoom, settingsPatch } from '../validate';
import { JsonFile } from './json-file';

export const MAX_RECENT = 3;

interface Document {
  version: 1;
  theme: ThemeId;
  mode: ColorMode;
  language: LanguageSetting;
  zoomPercent: number;
  security: Omit<SecuritySettings, 'strictPublic'>;
  recentIps: string[];
  onboardingDone: boolean;
  autoCheckUpdates: boolean;
  hero: string;
}

export function defaultDocument(): Document {
  return {
    version: 1,
    theme: 'sky',
    mode: 'light',
    language: 'system',
    zoomPercent: 100,
    // askBeforeSavedSignIn is off by default, as on the design canvas (boards/Flow.dc.html).
    security: { allowLegacyTls: true, acceptOldCerts: true, askBeforeSavedSignIn: false },
    recentIps: [],
    onboardingDone: false,
    autoCheckUpdates: true,
    hero: DEFAULT_HERO,
  };
}

export class SettingsStore {
  private doc: Document;
  private readonly file: JsonFile<Document>;
  private readonly listeners = new Set<(s: Settings, previous: Settings) => void>();

  constructor(
    file: string,
    private readonly systemDark: () => boolean = () => false,
    private readonly log: (m: string) => void = () => {},
    private readonly systemLanguage: () => ResolvedLanguage = () => 'en',
  ) {
    this.file = new JsonFile<Document>(file, log);
    const read = this.file.read();
    const d = defaultDocument();
    if (read && typeof read === 'object') {
      // run what is on disk through the same validator as a patch (a hand-edited file stays sane)
      const clean = settingsPatch(typeof read.hero === 'string' ? { ...read, hero: currentArtId(read.hero) } : read);
      const security = { ...d.security, ...(clean.security ?? {}) };
      Object.assign(d, clean, { security });
      if (Array.isArray(read.recentIps)) {
        d.recentIps = oncePerIp(read.recentIps.filter((x) => typeof x === 'string' && x.length <= 80)).slice(0, MAX_RECENT);
      }
    }
    this.doc = d;
  }

  onChange(cb: (s: Settings, previous: Settings) => void): () => void {
    this.listeners.add(cb);
    return () => this.listeners.delete(cb);
  }

  get(): Settings {
    const d = this.doc;
    return {
      theme: d.theme,
      mode: d.mode,
      systemDark: this.systemDark(),
      language: d.language,
      systemLanguage: this.systemLanguage(),
      zoomPercent: d.zoomPercent,
      security: { ...d.security, strictPublic: true },
      recentIps: [...d.recentIps],
      onboardingDone: d.onboardingDone,
      autoCheckUpdates: d.autoCheckUpdates,
      hero: d.hero,
    };
  }

  /** Synchronously flush the current settings document to disk (used before updater quit). */
  flush(): void {
    try {
      this.file.write(this.doc);
    } catch (e) {
      this.log(`settings.json flush failed: ${(e as Error).message}`);
    }
  }

  resolvedLanguage(): ResolvedLanguage {
    return resolveLanguage(this.doc.language, this.systemLanguage());
  }

  apply(raw: unknown): Settings {
    const patch: SettingsPatch = settingsPatch(raw);
    const { security, ...rest } = patch;
    if (rest.zoomPercent !== undefined) rest.zoomPercent = clampZoom(rest.zoomPercent);
    this.commit({ ...this.doc, ...rest, security: { ...this.doc.security, ...(security ?? {}) } });
    return this.get();
  }

  addRecent(address: string): void {
    const recentIps = oncePerIp([address, ...this.doc.recentIps]).slice(0, MAX_RECENT);
    this.commit({ ...this.doc, recentIps });
  }

  /** systemDark changed (nativeTheme): tell the views. */
  notify(): void {
    const s = this.get();
    for (const l of this.listeners) l(s, s);
  }

  private commit(next: Document): void {
    const previous = this.get();
    if (JSON.stringify(next) === JSON.stringify(this.doc)) return;
    this.doc = next;
    try {
      this.file.write(next);
    } catch (e) {
      this.log(`settings.json write failed: ${(e as Error).message}`); // keep working with the in-memory value
    }
    const s = this.get();
    for (const l of this.listeners) l(s, previous);
  }
}
