/** Router and settings stores: safeStorage behaviour (including "encryption unavailable") and validation. */
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { RouterStore, type SecretBox } from '../../src/main/store/router-store.ts';
import { SettingsStore } from '../../src/main/store/settings-store.ts';
import { HERO_IDS, iconId, loadIconCatalog, routerDraft, routerIp, settingsPatch, overlayRequest, toast } from '../../src/main/validate.ts';
import { CATALOG, currentArtId, DEFAULT_HERO, DIALOG_ICONS, ICON_IDS, RETIRED_ICONS } from '../../src/renderer/ui/lib/catalog.ts';
import { quickChips } from '../../src/renderer/ui/lib/chips.ts';

let dir: string;
beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-store-'));
});
afterEach(() => fs.rmSync(dir, { recursive: true, force: true }));

/** A reversible fake of safeStorage whose output never contains the plaintext. */
const box = (available = true): SecretBox & { calls: number } => ({
  calls: 0,
  isEncryptionAvailable: () => available,
  encryptString(s) {
    this.calls++;
    return Buffer.from([...Buffer.from(s, 'utf8')].map((b) => b ^ 0x5a));
  },
  decryptString: (b) => Buffer.from([...b].map((x) => x ^ 0x5a)).toString('utf8'),
});

const store = (secrets: SecretBox = box(), extra: Partial<ConstructorParameters<typeof RouterStore>[0]> = {}) =>
  new RouterStore({
    file: path.join(dir, 'routers.json'),
    secrets,
    testMode: false,
    icons: () => new Set<string>(),
    currentNetwork: () => ({ subnet: '192.168.1.0/24', gateway: '192.168.1.1' }),
    ...extra,
  });

const draft = (over: object = {}) => ({
  name: 'Home',
  ip: '192.168.1.250',
  icon: 'white2c',
  rememberSignIn: true,
  user: 'admin',
  password: 'hunter2-secret',
  ...over,
});

const onDisk = () => fs.readFileSync(path.join(dir, 'routers.json'), 'utf8');

describe('RouterStore', () => {
  it('stores only the safeStorage ciphertext and never hands a secret to a renderer', () => {
    const s = store();
    const r = s.save(draft());
    expect(r).toMatchObject({ ok: true, router: { creds: true, user: 'admin' } });
    expect(onDisk()).not.toContain('hunter2-secret');
    expect(onDisk()).not.toContain(Buffer.from('hunter2-secret').toString('base64'));
    expect(JSON.stringify(s.list())).not.toMatch(/secret|hunter2|binding/);
    expect(s.credentials(s.list()[0]!.id)).toEqual({ user: 'admin', password: 'hunter2-secret' });
    // survives a restart
    expect(store().list()).toEqual(s.list());
  });

  it('refuses to save a password when encryption is unavailable: nothing is written, no plaintext fallback', () => {
    const secrets = box(false);
    const s = store(secrets);
    const r = s.save(draft());
    expect(r).toMatchObject({ ok: false, field: 'password' });
    expect((r as { message: string }).message).toMatch(/not saved/i);
    expect(secrets.calls).toBe(0);
    expect(s.list()).toEqual([]);
    expect(fs.existsSync(path.join(dir, 'routers.json'))).toBe(false);
    // the router itself can still be saved without a sign-in
    expect(s.save(draft({ rememberSignIn: false }))).toMatchObject({ ok: true, router: { creds: false, user: '' } });
    expect(onDisk()).not.toContain('hunter2');
  });

  it('treats a throwing safeStorage like an unavailable one, and an undecryptable secret as no sign-in', () => {
    const broken: SecretBox = {
      isEncryptionAvailable: () => true,
      encryptString: () => {
        throw new Error('DPAPI failed');
      },
      decryptString: () => {
        throw new Error('other user');
      },
    };
    expect(store(broken).save(draft())).toMatchObject({ ok: false, field: 'password' });
    const ok = store().save(draft());
    expect(ok.ok).toBe(true);
    expect(store(broken).credentials((ok as { router: { id: string } }).router.id)).toBeUndefined();
  });

  it('edit: omitted password keeps the stored one and its binding; a new password or user starts trust again', () => {
    const s = store();
    const id = (s.save(draft()) as { router: { id: string } }).router.id;
    expect(s.get(id)!.binding).toEqual({ network: { subnet: '192.168.1.0/24', gateway: '192.168.1.1' } });
    const bound = { ip: '192.168.1.250', scheme: 'https' as const, port: 443, certSha256: 'aa' };
    s.setBinding(id, bound);

    s.save({ id, name: 'Renamed', ip: '192.168.1.250', icon: 'setA3', rememberSignIn: true, user: 'admin' });
    expect(s.get(id)).toMatchObject({ name: 'Renamed', binding: bound });
    expect(s.credentials(id)!.password).toBe('hunter2-secret');

    s.save(draft({ id, password: 'another' }));
    expect(s.get(id)!.binding!.certSha256).toBeUndefined();
    s.setBinding(id, bound);
    s.save({ id, name: 'Home', ip: '192.168.1.250', icon: 'setA3', rememberSignIn: true, user: 'root' });
    expect(s.get(id)!.binding!.certSha256).toBeUndefined();
  });

  it('forgetSignIn, rememberSignIn=false and remove wipe the stored secret', () => {
    const s = store();
    const id = (s.save(draft()) as { router: { id: string } }).router.id;
    s.setBinding(id, { ip: '192.168.1.250', scheme: 'https', port: 443, certSha256: 'aa' });
    expect(s.forgetSignIn(id)).toBe(true);
    expect(onDisk()).not.toMatch(/"secret"|"binding"|admin/);
    s.save(draft({ id }));
    expect(onDisk()).toContain('"secret"');
    s.save(draft({ id, rememberSignIn: false, password: '' }));
    expect(onDisk()).not.toContain('"secret"');
    s.save(draft({ id }));
    expect(s.remove(id)).toBe(true);
    expect(onDisk()).not.toContain('"secret"');
    expect(s.list()).toEqual([]);
  });

  it('requires a password (not a username) to remember a sign-in, caps the number of routers, notifies changes', () => {
    const s = store();
    // password-only routers: the name may be empty
    const passwordOnly = s.save(draft({ user: '' }));
    expect(passwordOnly).toMatchObject({ ok: true, router: { creds: true, user: '' } });
    if (passwordOnly.ok) s.remove(passwordOnly.router.id);
    expect(s.save(draft({ password: undefined }))).toMatchObject({ ok: false, field: 'password' });
    expect(s.save(draft({ id: 'rdoesnotexist' }))).toMatchObject({ ok: false, field: 'general' });
    const seen: number[] = [];
    s.onChange((l) => seen.push(l.length));
    for (let i = 0; i < 100; i++) expect(s.save(draft({ rememberSignIn: false })).ok).toBe(true);
    expect(s.save(draft({ rememberSignIn: false }))).toMatchObject({ ok: false, field: 'general' });
    expect(seen).toHaveLength(100);
  });

  it('drops records with a non-private address and survives a corrupt file', () => {
    const file = path.join(dir, 'routers.json');
    fs.writeFileSync(file, JSON.stringify({ version: 1, routers: [{ id: 'a', name: 'x', ip: '8.8.8.8', icon: 'a', user: '' }] }));
    expect(store().list()).toEqual([]);
    fs.writeFileSync(file, '{ not json');
    expect(store().list()).toEqual([]);
    expect(fs.existsSync(`${file}.bad`)).toBe(true);
  });
});

describe('argument validation', () => {
  it('saved router addresses: private IPv4 only', () => {
    for (const ip of ['192.168.1.1', '10.0.0.138', '172.16.4.1', '100.64.0.1', ' 192.168.0.1 ']) {
      expect(routerIp(ip, false), ip).toBe(ip.trim());
    }
    for (const ip of [
      '8.8.8.8', '127.0.0.1', '169.254.1.1', '255.255.255.255', '192.168.1.255', '192.168.1.0', '224.0.0.1', '0.0.0.0',
      '172.32.0.1', '192.168.001.1', '192.168.1', 'router.local', 'fd00::1', '::ffff:192.168.1.1', '192.168.1.1:80', '', 5, null,
    ]) {
      expect(routerIp(ip, false), String(ip)).toBeNull();
    }
    expect(routerIp('127.0.0.1', true)).toBe('127.0.0.1');
    expect(routerIp('8.8.8.8', true)).toBeNull();
  });

  it('strips unknown keys, caps strings and drops control characters', () => {
    const r = routerDraft(
      { ...draft({ name: '  Home\u0000\n ' }), creds: true, secret: 'x', __proto__: { polluted: true } },
      { testMode: false, icons: new Set() },
    );
    expect(r).toEqual({ ok: true, draft: { name: 'Home', ip: '192.168.1.250', icon: 'white2c', rememberSignIn: true, user: 'admin', password: 'hunter2-secret' } });
    expect(routerDraft(draft({ name: 'x'.repeat(61) }), { testMode: false, icons: new Set() })).toMatchObject({ field: 'name' });
    expect(routerDraft(draft({ user: 'x'.repeat(65) }), { testMode: false, icons: new Set() })).toMatchObject({ field: 'user' });
    expect(routerDraft(draft({ password: 'x'.repeat(129) }), { testMode: false, icons: new Set() })).toMatchObject({ field: 'password' });
    expect(routerDraft('nope', { testMode: false, icons: new Set() })).toMatchObject({ field: 'general' });
  });

  it('icons: the catalog from the asset folder, else a safe pattern', () => {
    expect(loadIconCatalog(dir).size).toBe(0);
    expect(iconId('setA3', new Set())).toBe('setA3');
    expect(iconId('../../x', new Set())).toBeNull();
    expect(iconId('x'.repeat(41), new Set())).toBeNull();
    fs.mkdirSync(path.join(dir, 'assets', 'routers'), { recursive: true });
    fs.writeFileSync(path.join(dir, 'assets', 'routers', 'white2c.webp'), '');
    const catalog = loadIconCatalog(dir);
    expect([...catalog]).toEqual(['white2c']);
    expect(iconId('white2c', catalog)).toBe('white2c');
    expect(iconId('setA3', catalog)).toBeNull();
  });

  it('settings patches: enums, clamped zoom, only the three security switches', () => {
    expect(settingsPatch({ theme: 'neon', mode: 'dim', zoomPercent: 7, nope: 1 })).toEqual({ zoomPercent: 50 });
    expect(settingsPatch({ zoomPercent: 1e9 })).toEqual({ zoomPercent: 200 });
    expect(settingsPatch({ zoomPercent: 'NaN' })).toEqual({});
    expect(settingsPatch({ security: { strictPublic: false, allowLegacyTls: false, acceptOldCerts: 'no' }, recentIps: ['x'] })).toEqual({
      security: { allowLegacyTls: false },
    });
  });

  it('settings.hero: only an id of the shipped art catalog (3D models and 2D routers)', () => {
    expect([...HERO_IDS].sort()).toEqual(CATALOG.map((c) => c.id).sort());
    for (const kind of ['glb', 'img', 'svg']) expect(CATALOG.some((c) => c.kind === kind), kind).toBe(true);
    expect(HERO_IDS.has(DEFAULT_HERO)).toBe(true);
    for (const id of ['glb:rezus', 'glb:we', 'glb:antennas', 'white2c', 'setA3']) expect(settingsPatch({ hero: id })).toEqual({ hero: id });
    for (const bad of ['glb:wi-fi', 'nope', '../x', '', 7, null, { id: 'white2c' }, 'x'.repeat(5000)]) {
      expect(settingsPatch({ hero: bad })).toEqual({});
    }
  });

  it('overlay requests: only renderer kinds, finite anchors, and a prefill can never carry a password', () => {
    const anchor = { x: 1, y: 2, width: 3, height: 4 };
    expect(overlayRequest({ kind: 'mainMenu', anchor })).toEqual({ kind: 'mainMenu', anchor });
    expect(overlayRequest({ kind: 'mainMenu', anchor: { ...anchor, x: Infinity } })).toBeNull();
    expect(overlayRequest({ kind: 'confirmSignIn', requestId: 'c1' })).toBeNull();
    expect(overlayRequest({ kind: 'toast', toast: { tone: 'ok', text: 'x' } })).toBeNull();
    expect(overlayRequest({ kind: 'routerDialog', routerId: null, prefill: { ip: '192.168.1.4', password: 'pw', extra: 1 } })).toEqual({
      kind: 'routerDialog',
      routerId: null,
      prefill: { ip: '192.168.1.4' },
    });
    expect(overlayRequest({ kind: 'routerMenu', routerId: '../x', anchor })).toBeNull();
    expect(toast({ tone: 'ok', text: 'x'.repeat(500) })!.text).toHaveLength(200);
    expect(toast({ tone: 'warn', text: 'x' })).toBeNull();
  });
});

describe('pictures that left the set move to their twin', () => {
  it('the table: retired ids are gone from the catalog and the asset folder, their twins are in both', () => {
    const shipped = loadIconCatalog(path.resolve('src', 'renderer', 'ui', 'public'));
    expect(Object.keys(RETIRED_ICONS).sort()).toEqual(['black3c', 'white2b']);
    for (const [old, twin] of Object.entries(RETIRED_ICONS)) {
      expect(shipped.has(old), old).toBe(false);
      expect(CATALOG.some((c) => c.id === old), old).toBe(false);
      expect(shipped.has(twin), twin).toBe(true);
      expect(CATALOG.some((c) => c.id === twin && c.kind === 'img'), twin).toBe(true);
      expect(currentArtId(old)).toBe(twin);
    }
    expect(currentArtId('setA3')).toBe('setA3');
    expect(currentArtId('toString')).toBe('toString');
    // every picture the catalog and the quick picks name is shipped
    expect([...ICON_IDS].sort()).toEqual([...shipped].sort());
    for (const id of DIALOG_ICONS) expect(shipped.has(id), id).toBe(true);
  });

  it('a saved router with a retired picture loads with the twin, and is written back that way', () => {
    fs.writeFileSync(
      path.join(dir, 'routers.json'),
      JSON.stringify({
        version: 1,
        routers: [
          { id: 'r1', name: 'A', ip: '192.168.1.1', icon: 'white2b', user: '' },
          { id: 'r2', name: 'B', ip: '192.168.1.2', icon: 'black3c', user: '' },
          { id: 'r3', name: 'C', ip: '192.168.1.3', icon: 'setA3', user: '' },
        ],
      }),
    );
    const s = store(box(), { icons: () => new Set(['white2c', 'black3e', 'setA3']) });
    expect(s.list().map((r) => r.icon)).toEqual(['white2c', 'black3e', 'setA3']);
    s.updateIp('r3', '192.168.1.4');
    expect(onDisk()).not.toMatch(/white2b|black3c/);
  });

  it('a draft or a saved hero that names a retired picture takes the twin too', () => {
    const icons = new Set(['white2c', 'black3e']);
    expect(routerDraft(draft({ icon: 'black3c' }), { testMode: false, icons })).toMatchObject({ ok: true, draft: { icon: 'black3e' } });
    fs.writeFileSync(path.join(dir, 'settings.json'), JSON.stringify({ version: 1, hero: 'white2b' }));
    expect(new SettingsStore(path.join(dir, 'settings.json')).get().hero).toBe('white2c');
  });
});

describe('start page quick chips', () => {
  it('the real history, then only the common default', () => {
    expect(quickChips([])).toEqual([{ ip: '192.168.1.1', recent: false }]);
    expect(quickChips(['192.168.8.1', '10.0.0.138', '192.168.0.1'])).toEqual([
      { ip: '192.168.8.1', recent: true },
      { ip: '10.0.0.138', recent: true },
      { ip: '192.168.0.1', recent: true },
      { ip: '192.168.1.1', recent: false },
    ]);
  });

  it('never lists an address twice', () => {
    expect(quickChips(['192.168.1.1', '192.168.1.1'])).toEqual([{ ip: '192.168.1.1', recent: true }]);
  });
});

describe('SettingsStore', () => {
  const file = () => path.join(dir, 'settings.json');

  it('defaults: legacy TLS and old certificates allowed, strictPublic always true, ask off', () => {
    const s = new SettingsStore(file(), () => true).get();
    expect(s).toEqual({
      theme: 'sky',
      mode: 'system',
      systemDark: true,
      zoomPercent: 100,
      security: { allowLegacyTls: true, acceptOldCerts: true, askBeforeSavedSignIn: false, strictPublic: true },
      recentIps: [],
      onboardingDone: false,
      hero: 'glb:rezus',
    });
  });

  it('hero is stored; an unknown id is ignored, in a patch and in the file', () => {
    const store = new SettingsStore(file());
    expect(store.apply({ hero: 'setA3' }).hero).toBe('setA3');
    expect(store.apply({ hero: 'not-a-router' }).hero).toBe('setA3');
    expect(new SettingsStore(file()).get().hero).toBe('setA3');
    fs.writeFileSync(file(), JSON.stringify({ theme: 'violet', hero: '<img>' }));
    expect(new SettingsStore(file()).get()).toMatchObject({ theme: 'violet', hero: 'glb:rezus' });
  });

  it('persists patches; recentIps are main-owned, newest first, three at most', () => {
    const store = new SettingsStore(file());
    store.apply({ theme: 'violet', security: { acceptOldCerts: false }, recentIps: ['6.6.6.6'], systemDark: true });
    for (const ip of ['10.0.0.1', '10.0.0.2', '10.0.0.3', '10.0.0.4', '10.0.0.3']) store.addRecent(ip);
    const again = new SettingsStore(file()).get();
    expect(again.theme).toBe('violet');
    expect(again.systemDark).toBe(false);
    expect(again.security).toMatchObject({ acceptOldCerts: false, allowLegacyTls: true, strictPublic: true });
    expect(again.recentIps).toEqual(['10.0.0.3', '10.0.0.4', '10.0.0.2']);
  });

  it('a hand-edited file cannot turn strictPublic off or smuggle values in', () => {
    fs.writeFileSync(file(), JSON.stringify({ theme: 'neon', zoomPercent: 9000, security: { strictPublic: false }, recentIps: [1, 'a'] }));
    const s = new SettingsStore(file()).get();
    expect(s).toMatchObject({ theme: 'sky', zoomPercent: 200, recentIps: ['a'], security: { strictPublic: true } });
  });
});
