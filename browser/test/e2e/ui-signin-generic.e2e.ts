/**
 * The generic sign-in end to end (mock routers only, never a real device): the login shapes it must
 * fill (plain, password only, no button, framesets and iframes, a hashing onclick, an XHR login), the
 * pages it must never touch, and its outcomes (first-use question, changed form, failed, uncertain,
 * captcha).
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { scrambled, type GenericMock } from '../mock-router/generic.ts';
import { packagedExe, until } from './harness.ts';
import { launchUi, portsEnv, type UiHarness } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });
test.skip(!!packagedExe, 'needs an unpackaged build');

// quotes, backslash, markup and non-ASCII must arrive exactly as saved
const PASSWORD = `g@"'\\</script>é-١`;
const FAILED = 'Saved sign-in failed — sign in manually';
const UNCERTAIN = "Couldn't confirm sign-in — check the page";
const CAPTCHA = 'This router asks for a code — sign in manually';
const MAC = 'ec:3e:b3:00:00:02';

const fixture: GenericMock = { fixture: 'plain' };
let mock: MockRouter;
let ui: UiHarness;

test.beforeAll(async () => {
  mock = await startMockRouter({ password: PASSWORD, generic: fixture });
  ui = await launchUi({ ROUTERPAGE_TEST_MAC: MAC, ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': mock }) });
  await ui.run('page', `window.rp.settings.set({ onboardingDone: true })`);
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
});

const settle = (ms: number) => new Promise((r) => setTimeout(r, ms));
const banner = () => ui.run<any>('page', 'window.rp.screen.getCurrent()').then((s) => s.banner);
const requests = () => ui.all<any>('overlay', 'overlay.onRequest');
const toasts = () => requests().then((l) => l.filter((r) => r?.kind === 'toast').map((r) => r.toast.text as string));
const asked = () => requests().then((l) => l.find((r) => r?.kind === 'confirmSignIn'));
const question = () => until(asked, (r) => !!r);
const answer = (requestId: string, a: string) =>
  ui.run('overlay', `window.rp.overlay.respondSignIn(${JSON.stringify(requestId)}, ${JSON.stringify(a)})`);
const stored = (id: string) =>
  JSON.parse(fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8')).routers.find((r: any) => r.id === id);
const save = (draft: object) =>
  ui
    .run<any>('overlay', `window.rp.routers.save(${JSON.stringify({ name: 'G', ip: '127.0.0.1', icon: 'white2c', rememberSignIn: true, user: 'admin', password: PASSWORD, ...draft })})`)
    .then((r) => {
      expect(r.ok, JSON.stringify(r)).toBe(true);
      return r.router.id as string;
    });

async function open(id: string): Promise<void> {
  await ui.run('page', `window.rp.nav.showPage('routers')`);
  await ui.clearEvents('chrome');
  await ui.clearEvents('overlay');
  await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(id)})`);
}

/** A new saved router that sees `name` at '/', opened. */
async function fresh(name: string, draft: object = {}): Promise<string> {
  fixture.fixture = name;
  mock.stats.logins = 0;
  mock.stats.lastLogin = undefined;
  // one saved router per address: the previous fixture's goes first
  await ui.run('overlay', 'window.rp.routers.list().then((l) => Promise.all(l.map((r) => window.rp.routers.remove(r.id))))');
  const id = await save({ name, ...draft });
  await open(id);
  return id;
}

const signedIn = async () => {
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
};

for (const [name, formPath] of [
  ['plain', '/'],
  ['pwonly', '/'],
  ['nobutton', '/'],
  ['frameset', '/flogin'],
  ['iframe', '/flogin'],
  ['blankframe', 'blank:loginBox'],
  ['hashed', '/'],
  ['jslink', '/'],
  ['errordash', '/'],
  ['hiddenerror', '/'],
] as const) {
  test(`${name}: asks once with the form's path, signs in, remembers; the next open is silent`, async () => {
    const user = name === 'pwonly' ? '' : 'admin';
    const id = await fresh(name, { user });
    const request = await question();
    expect(request).toMatchObject({ reason: 'generic-first-use', path: formPath, ip: '127.0.0.1', user });
    expect(JSON.stringify(request)).not.toContain('</script>');
    expect(mock.stats.logins).toBe(0);
    expect(stored(id).genericForm).toBeUndefined();
    await answer(request.requestId, 'allow');
    await signedIn();
    expect(mock.stats.logins).toBe(1);
    expect(mock.stats.lastLogin).toEqual({ user, password: name === 'hashed' || name === 'jslink' ? scrambled(PASSWORD) : PASSWORD });
    expect(stored(id)).toMatchObject({ lastSignInFailed: false, genericForm: { frame: formPath } });

    await open(id);
    await signedIn();
    expect(mock.stats.logins).toBe(2);
    expect(await asked()).toBeUndefined();
    expect(fs.readFileSync(ui.logFile, 'utf8')).not.toContain('</script>é');
  });
}

test('a changed form asks again; "deny" sends nothing and keeps the remembered one', async () => {
  const id = await fresh('plain');
  await answer((await question()).requestId, 'allow');
  await signedIn();
  const remembered = stored(id).genericForm;

  fixture.fixture = 'renamed';
  await open(id);
  const request = await question();
  expect(request.reason).toBe('generic-form-changed');
  await answer(request.requestId, 'deny');
  await ui.waitView('router');
  await settle(1500);
  expect(mock.stats.logins).toBe(1);
  expect(stored(id).genericForm).toEqual(remembered);
});

for (const name of ['plain', 'frameset', 'hiddenerror'] as const) {
  test(`${name}, wrong password: "failed" once, nothing on reload, the next open only asks`, async () => {
    const id = await fresh(name, { password: 'wrong-password' });
    await answer((await question()).requestId, 'allow');
    const started = Date.now();
    await until(toasts, (t) => t.includes(FAILED), 20_000);
    expect(Date.now() - started).toBeLessThan(15_000);
    expect(mock.stats.logins).toBe(1);
    expect(stored(id)).toMatchObject({ lastSignInFailed: true });
    expect(stored(id).genericForm).toBeUndefined();
    expect(await banner()).toMatchObject({ signedInAutomatically: false });
    await ui.run('chrome', 'window.rp.nav.reload()');
    await settle(2500);
    expect(mock.stats.logins).toBe(1);

    fixture.fixture = name;
    await open(id);
    await answer((await question()).requestId, 'deny');
    await settle(1000);
    expect(mock.stats.logins).toBe(1);
  });
}

for (const name of ['pppoe', 'pppoe-empty', 'wifi', 'chpass', 'applyonly', 'logout', 'crossframe'] as const) {
  test(`${name}: never filled, nothing asked, nothing sent`, async () => {
    const id = await fresh(name);
    await ui.waitView('router');
    await settle(1500);
    expect(await asked()).toBeUndefined();
    expect(mock.stats.logins).toBe(0);
    expect(stored(id).lastSignInFailed).toBeFalsy();
    if (name !== 'crossframe') {
      const values = await ui.router<string[]>('Array.from(document.querySelectorAll("input[type=password]"), (e) => e.value)');
      expect(values.filter((v) => v && v !== 'secret' && v !== '12345678')).toEqual([]);
    }
  });
}

test('captcha: its own notice once, no question, no attempt', async () => {
  const id = await fresh('captcha');
  await ui.waitView('router');
  await until(toasts, (t) => t.includes(CAPTCHA));
  await settle(1500);
  expect((await toasts()).filter((t) => t === CAPTCHA)).toHaveLength(1);
  expect(await asked()).toBeUndefined();
  expect(mock.stats.logins).toBe(0);
  expect(stored(id).lastSignInFailed).toBeFalsy();
});

test('errorpage, wrong password: an error page without the box is "uncertain", nothing remembered', async () => {
  const id = await fresh('errorpage', { password: 'wrong-password' });
  await answer((await question()).requestId, 'allow');
  await until(toasts, (t) => t.includes(UNCERTAIN), 20_000);
  expect(mock.stats.logins).toBe(1);
  expect(await banner()).toMatchObject({ signedInAutomatically: false });
  expect(stored(id).genericForm).toBeUndefined();
  expect(stored(id).lastSignInFailed).toBeFalsy();
  await open(id);
  const request = await question();
  expect(request.reason).toBe('generic-first-use');
  await answer(request.requestId, 'deny');
  expect(mock.stats.logins).toBe(1);
});

test('a dashboard that never arrives: "uncertain", nothing remembered, not disabled, asks again', async () => {
  const id = await fresh('slow');
  await answer((await question()).requestId, 'allow');
  await until(toasts, (t) => t.includes(UNCERTAIN), 40_000);
  expect(mock.stats.logins).toBe(1);
  expect(await banner()).toMatchObject({ signedInAutomatically: false });
  expect(stored(id).genericForm).toBeUndefined();
  expect(stored(id).lastSignInFailed).toBeFalsy();
  await open(id);
  const request = await question();
  expect(request.reason).toBe('generic-first-use');
  await answer(request.requestId, 'deny');
});

test('ROUTERPAGE_SIGNIN_FORCE_GENERIC: the generic path signs in on a router that has its own model', async () => {
  const hg531 = await startMockRouter({ host: '127.0.0.2', password: 'right-pw' }); // its page hashes ASCII only
  const forced = await launchUi({ ROUTERPAGE_SIGNIN_FORCE_GENERIC: '1', ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.2': hg531 }) });
  try {
    await forced.run('page', `window.rp.settings.set({ onboardingDone: true })`);
    const saved = await forced.run<any>(
      'overlay',
      `window.rp.routers.save(${JSON.stringify({ name: 'HG', ip: '127.0.0.2', icon: 'white2c', rememberSignIn: true, user: 'admin', password: 'right-pw' })})`,
    );
    await forced.run('page', `window.rp.nav.openRouter(${JSON.stringify(saved.router.id)})`);
    const request = await until(
      () => forced.all<any>('overlay', 'overlay.onRequest').then((l) => l.find((r) => r?.kind === 'confirmSignIn')),
      (r) => !!r,
    );
    expect(request.reason).toBe('generic-first-use');
    await forced.run('overlay', `window.rp.overlay.respondSignIn(${JSON.stringify(request.requestId)}, 'allow')`);
    await until(
      () => forced.run<any>('page', 'window.rp.screen.getCurrent()'),
      (s: any) => s.banner?.signedInAutomatically === true,
    );
    expect(hg531.stats.logins).toBe(1);
    expect(fs.readFileSync(forced.logFile, 'utf8')).toContain('login form found (generic-form)');
  } finally {
    await forced.close();
    await hg531.close();
  }
});
