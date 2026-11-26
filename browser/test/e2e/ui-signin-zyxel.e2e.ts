/**
 * Auto sign-in on a ZyXEL-like single-page app, end to end (mock only, never a real device):
 * detection of a form rendered after load, filling the app's own bound inputs, in-place success and
 * failure, the http -> https move, the plain-http MAC anchor, the "not supported" notice, and which
 * pages each model fires on.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { SIGN_IN_MODELS } from '../../src/main/signin/models/index.ts';
import { zyxelSpa } from '../../src/main/signin/models/zyxel-spa.ts';
import { genericForm } from '../../src/main/signin/models/generic-form.ts';
import { packagedExe, until } from './harness.ts';
import { launchUi, portsEnv, type UiHarness } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });
test.skip(!!packagedExe, 'needs an unpackaged build');

// quotes, backslash, markup and non-ASCII must arrive exactly as saved
const PASSWORD = `p@"'\\</script>é-١`;
const FAILED_TOAST = 'Saved sign-in failed — sign in manually';
const UNSUPPORTED_TOAST = 'Auto sign-in isn’t supported for this router yet';
const MAC = 'ec:3e:b3:00:00:01';

const SNAPSHOT = fs.readFileSync(path.join(__dirname, '..', 'fixtures', 'zyxel', 'login-snapshot.html'), 'utf8');
const page = (title: string, body: string) => `<!doctype html><html><head><meta charset="utf-8"><title>${title}</title></head><body>${body}</body></html>`;
const FIELDS = '<input id="username"><input type="password" id="userpassword"><button id="loginBtn" type="button">Login</button>';
const ZYXEL_TITLE = '.::Welcome to the Web-Based Configurator::.';
const ZYXEL_SCRIPT = '<script src="./static/js/zyxel.js"></script>';
// the domain list is what no model (the generic one included) knows what to do with
const OTHER_ROUTER = page('TP-LINK', '<form><input id="username"><input type="password" id="userpassword"><select name="domain"><option>local</option></select><button id="loginBtn">Log in</button></form>');

const PAGES: Record<string, string> = {
  '/snapshot': SNAPSHOT,
  '/other-router': OTHER_ROUTER,
  '/title-only': page(ZYXEL_TITLE, `<div id="app">${FIELDS}</div>`),
  '/script-only': page('Router', `<div id="app">${FIELDS}</div>${ZYXEL_SCRIPT}`),
  '/no-app': page(ZYXEL_TITLE, `${FIELDS}${ZYXEL_SCRIPT}`),
  // a newer firmware with an ordinary password box
  '/plain-variant': page(ZYXEL_TITLE, `<div id="app">${FIELDS}</div>${ZYXEL_SCRIPT}`),
  // a ZyXEL login this model cannot fill
  '/unknown-variant': page(ZYXEL_TITLE, `<div id="app"><div id="Login-login"><input name="acct"><input type="password" name="pw"></div></div>${ZYXEL_SCRIPT}`),
  // the masked box without its bound twin: never write into the mask
  '/mask-only': page(ZYXEL_TITLE, `<div id="app"><input id="username"><input id="userpassword" class="maskPassword"><button id="loginBtn">Login</button></div>${ZYXEL_SCRIPT}`),
};

let spa: MockRouter; // moves itself from http to https, like the real router
let plain: MockRouter; // stays on http
let unknown: MockRouter;
let pages: MockRouter;
let ui: UiHarness;
let spaId = '';

test.beforeAll(async () => {
  spa = await startMockRouter({ password: PASSWORD, zyxel: { redirectToHttps: true } });
  plain = await startMockRouter({ host: '127.0.0.2', password: PASSWORD, zyxel: {} });
  unknown = await startMockRouter({ host: '127.0.0.3', pages: { '/': OTHER_ROUTER } });
  pages = await startMockRouter({ host: '127.0.0.4', pages: PAGES, zyxel: {} });
  ui = await launchUi({
    ROUTERPAGE_TEST_MAC: MAC,
    ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': spa, '127.0.0.2': plain, '127.0.0.3': unknown, '127.0.0.4': pages }),
  });
  await ui.run('page', `window.rp.settings.set({ onboardingDone: true })`);
});
test.afterAll(async () => {
  await ui?.close();
  for (const m of [spa, plain, unknown, pages]) await m?.close();
});

const save = (draft: object) =>
  ui.run<any>('overlay', `window.rp.routers.save(${JSON.stringify({ icon: 'white2c', rememberSignIn: true, user: 'admin', ...draft })})`);
async function open(id: string): Promise<void> {
  await ui.run('page', `window.rp.nav.showPage('routers')`);
  await ui.clearEvents('chrome');
  await ui.clearEvents('overlay');
  await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(id)})`);
}
const settle = (ms = 1500) => new Promise((r) => setTimeout(r, ms));
const banner = () => ui.run<any>('page', 'window.rp.screen.getCurrent()').then((s) => s.banner);
const overlayRequests = () => ui.all<any>('overlay', 'overlay.onRequest');
const toasts = () => overlayRequests().then((l) => l.filter((r) => r?.kind === 'toast').map((r) => r.toast.text as string));
const confirmShown = () => until(() => overlayRequests().then((l) => l.find((r) => r?.kind === 'confirmSignIn')), (r) => !!r);
const answer = (requestId: string, a: string) =>
  ui.run('overlay', `window.rp.overlay.respondSignIn(${JSON.stringify(requestId)}, ${JSON.stringify(a)})`);
const stored = (id: string) =>
  JSON.parse(fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8')).routers.find((r: any) => r.id === id);

test('ZyXEL app: waits for the form, follows the app to https, signs in once and verifies in place', async () => {
  spaId = (await save({ name: 'ZyXEL', ip: '127.0.0.1', password: PASSWORD })).router.id;
  await open(spaId);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(spa.stats.logins).toBe(1);
  // its own model: the generic one does not step in while this one says "wait"
  expect(fs.readFileSync(ui.logFile, 'utf8')).toContain('login form found (zyxel-spa)');
  expect(fs.readFileSync(ui.logFile, 'utf8')).not.toContain('(generic-form)');
  expect(spa.stats.lastLogin).toEqual({ user: 'admin', password: PASSWORD });
  expect(await ui.router<string>('location.protocol + location.pathname')).toBe('https:/');
  expect(stored(spaId)).toMatchObject({
    lastSignInFailed: false,
    binding: { scheme: 'https', port: spa.httpsPort, certSha256: expect.stringMatching(/^[0-9a-f]{64}$/) },
  });
  expect(stored(spaId).binding.mac).toBeUndefined();
  expect(fs.readFileSync(ui.logFile, 'utf8')).not.toContain('</script>é');
  // the dashboard has a (Wi-Fi) password box: no "not supported" notice for a signed-in page
  await settle(3500);
  expect(await toasts()).toEqual([]);
});

test('ZyXEL app, wrong password: one attempt, failed fast on the message, nothing on reload', async () => {
  await save({ id: spaId, name: 'ZyXEL', ip: '127.0.0.1', password: 'wrong-password' });
  const started = Date.now();
  await open(spaId);
  await ui.waitView('router');
  await until(toasts, (t) => t.includes(FAILED_TOAST));
  expect(Date.now() - started).toBeLessThan(15_000); // not the 20 s verification timeout
  expect(await banner()).toMatchObject({ signedInAutomatically: false, user: null });
  expect(await ui.router<string>('document.getElementById("zypswd").textContent')).toContain('Invalid');
  await ui.run('chrome', 'window.rp.nav.reload()');
  await settle(2500);
  expect(spa.stats.logins).toBe(2);
  expect(stored(spaId).lastSignInFailed).toBe(true);
});

test('plain http: the first use asks and learns the MAC; another MAC asks again; "deny" sends nothing', async () => {
  const id = (await save({ name: 'Plain', ip: '127.0.0.2', password: PASSWORD })).router.id as string;
  await open(id);
  let request = await confirmShown();
  expect(request).toMatchObject({ reason: 'ask', unencrypted: true, routerId: id });
  expect(plain.stats.logins).toBe(0);
  await answer(request.requestId, 'allow');
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(plain.stats.logins).toBe(1);
  expect(stored(id).binding).toMatchObject({ scheme: 'http', port: plain.httpPort, mac: MAC });
  const listed = await ui.run<any[]>('page', 'window.rp.routers.list()');
  expect(listed.find((r) => r.id === id)).toMatchObject({ unencrypted: true });

  // the same router again: silent
  await open(id);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(plain.stats.logins).toBe(2);
  expect((await overlayRequests()).some((r) => r?.kind === 'confirmSignIn')).toBe(false);

  // another machine answers at this address (another café's 192.168.1.1)
  for (const mac of ['aa:bb:cc:00:00:99', '']) {
    await ui.app.evaluate((_e, m) => void (process.env.ROUTERPAGE_TEST_MAC = m), mac);
    await open(id);
    request = await confirmShown();
    expect(request.reason).toBe('ask');
    await answer(request.requestId, 'deny');
    await ui.waitView('router');
    await settle(800);
    expect(plain.stats.logins).toBe(2);
    expect(stored(id).binding.mac).toBe(MAC);
  }
  await ui.app.evaluate((_e, m) => void (process.env.ROUTERPAGE_TEST_MAC = m), MAC);
});

test('a login page no model knows: one "not supported" notice per open, nothing typed', async () => {
  const id = (await save({ name: 'Unknown', ip: '127.0.0.3', password: PASSWORD })).router.id as string;
  for (let i = 0; i < 2; i++) {
    await open(id);
    await ui.waitView('router');
    await until(toasts, (t) => t.includes(UNSUPPORTED_TOAST));
    await settle(800);
    expect((await toasts()).filter((t) => t === UNSUPPORTED_TOAST)).toHaveLength(1);
  }
  expect(await ui.router<string>('document.getElementById("userpassword").value')).toBe('');
  expect(stored(id).lastSignInFailed).toBeFalsy();
});

test('detection: each model fires only on its own pages; the real ZyXEL login DOM is recognised', async () => {
  const origin = `http://127.0.0.4:${pages.httpPort}`;
  const probe = async (route: string) => {
    await ui.run('chrome', `window.rp.nav.open(${JSON.stringify(origin + route)})`);
    await until(
      () => ui.router<string>('location.pathname + " " + document.readyState').catch(() => ''),
      (s) => s === `${route} complete`,
    );
    const out: Record<string, string> = {};
    for (const model of SIGN_IN_MODELS.filter((m) => !m.generic)) out[model.id] = await ui.router<string>(model.probeScript(origin));
    return out;
  };
  expect(await probe('/snapshot')).toEqual({ 'huawei-hg531': 'dom', 'zyxel-spa': 'ok' });
  expect(await ui.router<string>(zyxelSpa.verifyStateScript!(origin))).toBe('login-form');
  expect(await probe('/plain-variant')).toEqual({ 'huawei-hg531': 'dom', 'zyxel-spa': 'ok' });
  for (const route of ['/other-router', '/title-only', '/script-only', '/no-app', '/unknown-variant', '/mask-only', '/ping']) {
    expect(await probe(route), route).toEqual({ 'huawei-hg531': 'dom', 'zyxel-spa': 'dom' });
  }
  // the generic model (tried last) leaves alone what is not a plain login form
  for (const route of ['/other-router', '/unknown-variant', '/mask-only', '/ping']) {
    await probe(route);
    expect(await ui.router(genericForm.probeScript(origin)), route).toEqual({ verdict: 'dom' });
  }
  // a script aimed at another origin does nothing at all
  expect(await ui.router<string>(zyxelSpa.probeScript('https://192.168.1.1'))).toBe('origin');
});

test('the fill script: writes the bound inputs; a form the app rejects is left empty and unclicked', async () => {
  const origin = `http://127.0.0.4:${pages.httpPort}`; // no saved router lives here: nothing runs by itself
  await ui.run('chrome', `window.rp.nav.open(${JSON.stringify(`${origin}/login`)})`);
  await until(() => ui.router<string>(zyxelSpa.probeScript(origin)).catch(() => ''), (v) => v === 'ok');
  const fill = (at: string, password: string) =>
    ui.router<string>(`(${zyxelSpa.submitFunction})(${[at, 'admin', password].map((x) => JSON.stringify(x)).join()})`);
  const values = () => ui.router<string[]>('Array.from(document.querySelectorAll("#app input"), (e) => e.value)');

  expect(await fill('http://192.168.1.1', 'admin-password')).toBe('origin');
  expect(await fill(origin, 'abc')).toBe('disabled'); // the app keeps its button disabled: too short
  await settle(300);
  expect(await values()).toEqual(['', '', '']);
  expect(pages.stats.logins).toBe(0);

  expect(await fill(origin, 'admin')).toBe('ok'); // the mock's password
  await until(() => ui.router<string>(zyxelSpa.verifyStateScript!(origin)), (v) => v === 'logged-in');
  expect(pages.stats).toMatchObject({ logins: 1, lastLogin: { user: 'admin', password: 'admin' } });
  // once signed in, the same page is "signed-in": nothing to fill
  expect(await ui.router<string>(zyxelSpa.probeScript(origin))).toBe('signed-in');
});
