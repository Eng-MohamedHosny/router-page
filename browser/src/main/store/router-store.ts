/**
 * Saved routers (userData/routers.json).
 *
 * The password exists on disk ONLY as a safeStorage (Windows DPAPI) ciphertext. When encryption is
 * not available the save is refused: there is no plaintext fallback. The ciphertext never leaves
 * this process: `list()` is what renderers see, and it carries no secret.
 *
 * `binding` is the trust-on-first-use record of auto sign-in (signin/policy.ts).
 */
import fs from 'node:fs';
import { randomBytes } from 'node:crypto';
import { currentArtId } from '../../renderer/ui/lib/catalog';
import type { ResolvedLanguage, SavedRouter, SaveResult } from '../../shared/contract';
import { addressOwner, addressTaken, LIMITS, routerDraft, routerIp } from '../validate';
import { mainStrings } from '../ui/strings-main';
import type { FormFingerprint } from '../signin/generic';
import type { Binding, NetworkId } from '../signin/policy';
import { JsonFile } from './json-file';

export interface SecretBox {
  isEncryptionAvailable(): boolean;
  encryptString(plain: string): Buffer;
  decryptString(encrypted: Buffer): string;
}

export interface RouterRecord {
  id: string;
  name: string;
  ip: string;
  icon: string;
  user: string;
  /** base64 of safeStorage.encryptString(password); absent = no saved sign-in */
  secret?: string;
  binding?: Binding;
  /** the last automatic sign-in failed: ask before the next one (routers lock out after a few tries) */
  lastSignInFailed?: boolean;
  /** the sign-in form a VERIFIED generic sign-in used; absent = ask before the next generic one */
  genericForm?: FormFingerprint;
  /** when the user last saved it (ms); absent on records older than the one-router-per-address rule */
  updatedAt?: number;
}

/**
 * One router per address. Of the records sharing one, the winner is the one with a saved sign-in; among
 * equals, the most recently saved (older files carry no time: then the one added last).
 */
export function mergeDuplicates<T extends Pick<RouterRecord, 'ip' | 'secret' | 'updatedAt'>>(records: readonly T[]): T[] {
  const prefer = (a: T, b: T) => Number(!!a.secret) - Number(!!b.secret) || (a.updatedAt ?? 0) - (b.updatedAt ?? 0);
  const best = new Map<string, T>();
  for (const r of records) {
    const cur = best.get(r.ip);
    if (!cur || prefer(r, cur) >= 0) best.set(r.ip, r);
  }
  return records.filter((r) => best.get(r.ip) === r);
}

interface Document {
  version: 1;
  routers: RouterRecord[];
}

export interface RouterStoreDeps {
  file: string;
  secrets: SecretBox;
  testMode: boolean;
  icons: () => ReadonlySet<string>;
  /** the network the PC is on right now (recorded when a password is saved) */
  currentNetwork?: () => NetworkId | undefined;
  /** active UI language for user-facing validation messages (default 'en') */
  lang?: () => ResolvedLanguage;
  log?: (m: string) => void;
}

export class RouterStore {
  private records: RouterRecord[];
  private readonly doc: JsonFile<Document>;
  private readonly listeners = new Set<(list: SavedRouter[]) => void>();

  constructor(private readonly deps: RouterStoreDeps) {
    this.doc = new JsonFile<Document>(deps.file, deps.log);
    const read = this.doc.read();
    const loaded = Array.isArray(read?.routers)
      ? read.routers
          .filter((r) => !!r && typeof r.id === 'string' && typeof r.name === 'string' && !!routerIp(r.ip, deps.testMode))
          // a picture that left the set: the router takes its twin (written back with the next change)
          .map((r) => (typeof r.icon === 'string' && currentArtId(r.icon) !== r.icon ? { ...r, icon: currentArtId(r.icon) } : r))
      : [];
    this.records = mergeDuplicates(loaded);
    const merged = loaded.length - this.records.length;
    // written back at once, so it happens one time only, after a copy of the file as it was
    // (routers.json.before-merge: dropped entries can be recovered by hand). The log line names nothing.
    if (merged) {
      try {
        fs.copyFileSync(deps.file, `${deps.file}.before-merge`);
      } catch {
        /* no copy, no merge on disk: the duplicates stay in the file and merge again next start */
        return;
      }
    }
    if (merged && this.commit(this.records)) deps.log?.(`routers.json: merged ${merged} duplicate router(s), one per address`);
  }

  onChange(cb: (list: SavedRouter[]) => void): () => void {
    this.listeners.add(cb);
    return () => this.listeners.delete(cb);
  }

  /** Renderer-safe view: no ciphertext, no binding. */
  list(): SavedRouter[] {
    return this.records.map(toPublic);
  }

  get(id: string): RouterRecord | undefined {
    const r = this.records.find((x) => x.id === id);
    return r ? { ...r, binding: r.binding ? { ...r.binding } : undefined } : undefined;
  }

  byIp(ip: string): RouterRecord[] {
    return this.records.filter((r) => r.ip === ip).map((r) => this.get(r.id)!);
  }

  save(raw: unknown): SaveResult {
    const lang = this.deps.lang?.() ?? 'en';
    const m = mainStrings(lang);
    const checked = routerDraft(raw, { testMode: this.deps.testMode, icons: this.deps.icons(), lang });
    if (!checked.ok) return checked;
    const d = checked.draft;
    const previous = d.id ? this.records.find((r) => r.id === d.id) : undefined;
    if (d.id && !previous) return { ok: false, field: 'general', message: m.valRouterGone };
    const owner = addressOwner(this.records, d.ip, d.id);
    if (owner) return { ok: false, field: 'ip', message: addressTaken(owner.name, lang) };
    if (!previous && this.records.length >= LIMITS.maxRouters) {
      return { ok: false, field: 'general', message: m.valMaxRouters(LIMITS.maxRouters) };
    }

    const next: RouterRecord = {
      id: previous?.id ?? `r${randomBytes(9).toString('hex')}`,
      name: d.name,
      ip: d.ip,
      icon: d.icon,
      user: '',
      updatedAt: Date.now(),
    };

    if (d.rememberSignIn) {
      // empty is allowed: some routers ask for a password only
      const user = d.user ?? previous?.user ?? '';
      next.user = user;
      // An omitted (or blank) password on edit keeps the stored one.
      const fresh = d.password !== undefined && d.password !== '' ? d.password : undefined;
      if (fresh === undefined) {
        if (!previous?.secret) return { ok: false, field: 'password', message: m.valEnterPassword };
        next.secret = previous.secret;
        if (previous.user === user) {
          next.binding = previous.binding;
          next.lastSignInFailed = previous.lastSignInFailed;
          next.genericForm = previous.genericForm;
        } else {
          next.binding = this.freshBinding(); // other account: trust again from the first use
        }
      } else {
        if (!this.encryptionAvailable()) return { ok: false, field: 'password', message: m.valNoEncryption };
        try {
          next.secret = this.deps.secrets.encryptString(fresh).toString('base64');
        } catch (e) {
          this.deps.log?.(`encryptString failed: ${(e as Error).message}`);
          return { ok: false, field: 'password', message: m.valNoEncryption };
        }
        next.binding = this.freshBinding(); // new credentials: a new trust-on-first-use
      }
    }

    const records = previous ? this.records.map((r) => (r.id === next.id ? next : r)) : [...this.records, next];
    if (!this.commit(records)) return { ok: false, field: 'general', message: m.valDiskWriteFailed };
    return { ok: true, router: toPublic(next) };
  }

  /** Removing a router drops its record, secret included. */
  remove(id: string): boolean {
    const records = this.records.filter((r) => r.id !== id);
    return records.length !== this.records.length && this.commit(records);
  }

  forgetSignIn(id: string): boolean {
    return this.update(id, (r) => ({ id: r.id, name: r.name, ip: r.ip, icon: r.icon, user: '', updatedAt: Date.now() }));
  }

  /** "Use x.x.x.x" on the error page. The binding keeps its old ip, so sign-in asks before using it there. */
  updateIp(id: string, ip: string): boolean {
    const ok = routerIp(ip, this.deps.testMode);
    return !!ok && !addressOwner(this.records, ok, id) && this.update(id, (r) => ({ ...r, ip: ok, updatedAt: Date.now() }));
  }

  /** The decrypted sign-in, for the main process only. Undefined when none or undecryptable. */
  credentials(id: string): { user: string; password: string } | undefined {
    const r = this.records.find((x) => x.id === id);
    if (!r?.secret || !this.encryptionAvailable()) return undefined;
    try {
      return { user: r.user, password: this.deps.secrets.decryptString(Buffer.from(r.secret, 'base64')) };
    } catch (e) {
      // e.g. a portable folder moved to another Windows account: DPAPI cannot open it
      this.deps.log?.(`decryptString failed: ${(e as Error).message}`);
      return undefined;
    }
  }

  setBinding(id: string, binding: Binding): void {
    this.update(id, (r) => (r.secret ? { ...r, binding: { ...binding }, lastSignInFailed: false } : r));
  }

  setSignInFailed(id: string, failed: boolean): void {
    this.update(id, (r) => (r.secret ? { ...r, lastSignInFailed: failed } : r));
  }

  /** undefined forgets the form: the next generic sign-in asks again */
  setGenericForm(id: string, form: FormFingerprint | undefined): void {
    this.update(id, (r) => (r.secret ? { ...r, genericForm: form } : r));
  }

  private freshBinding(): Binding | undefined {
    const network = this.deps.currentNetwork?.();
    return network ? { network } : undefined;
  }

  private encryptionAvailable(): boolean {
    try {
      return this.deps.secrets.isEncryptionAvailable() === true;
    } catch {
      return false;
    }
  }

  private update(id: string, change: (r: RouterRecord) => RouterRecord): boolean {
    if (!this.records.some((r) => r.id === id)) return false;
    return this.commit(this.records.map((r) => (r.id === id ? change(r) : r)));
  }

  private commit(records: RouterRecord[]): boolean {
    try {
      this.doc.write({ version: 1, routers: records });
    } catch (e) {
      this.deps.log?.(`routers.json write failed: ${(e as Error).message}`);
      return false;
    }
    this.records = records;
    const list = this.list();
    for (const l of this.listeners) l(list);
    return true;
  }
}

function toPublic(r: RouterRecord): SavedRouter {
  return {
    id: r.id,
    name: r.name,
    ip: r.ip,
    icon: r.icon,
    creds: !!r.secret,
    user: r.secret ? r.user : '',
    ...(r.secret && r.binding?.scheme === 'http' ? { unencrypted: true } : {}),
  };
}
