/**
 * Auto sign-in end to end (mock routers only, never a real device): one attempt per open, the
 * verified banner, ask-first, the certificate-changed prompt with re-binding, the HTTP 401 flow, and
 * the same UI in low-resource mode with hardware acceleration off.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { packagedExe, until } from './harness.ts';
import { launchUi, portsEnv, type UiHarness } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });
// placeholder pages cannot be loaded by a packaged build (the UI folder override is refused there)
test.skip(!!packagedExe, 'needs an unpackaged build');

const PASSWORD = 'right-pw';
const FAILED_TOAST = 'Saved sign-in failed — sign in manually';
let form: MockRouter;
let basic: MockRouter;
let ui: UiHarness;
let formId = '';
let basicId = '';

test.beforeAll(async () => {
  form = await startMockRouter({ password: PASSWORD });
  basic = await startMockRouter({ host: '127.0.0.2', rootAuth: 'basic' });
  ui = await launchUi({ ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': form, '127.0.0.2': basic }) });
  await ui.run('page', `window.rp.settings.set({ onboardingDone: true })`);
});
test.afterAll(async () => {
  await ui?.close();
  await form?.close();
  await basic?.close();
});

const save = (draft: object) =>
  ui.run<any>('overlay', `window.rp.routers.save(${JSON.stringify({ icon: 'white2c', rememberSignIn: true, user: 'admin', ...draft })})`);

async function open(id: string): Promise<void> {
  await ui.run('page', `window.rp.nav.showPage('routers')`);
  await ui.clearEvents('chrome');
  await ui.clearEvents('overlay');
  await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(id)})`);
}

const banner = () => ui.run<any>('page', 'window.rp.screen.getCurrent()').then((s) => s.banner);
const settle = (ms = 1500) => new Promise((r) => setTimeout(r, ms));
const confirmShown = () =>
  until(
    () => ui.all<any>('overlay', 'overlay.onRequest').then((l) => l.find((r) => r?.kind === 'confirmSignIn')),
    (r) => !!r,
  );
const toasts = () => ui.all<any>('overlay', 'overlay.onRequest').then((l) => l.filter((r) => r?.kind === 'toast').map((r) => r.toast.text));
const answer = (requestId: string, a: string) =>
  ui.run('overlay', `window.rp.overlay.respondSignIn(${JSON.stringify(requestId)}, ${JSON.stringify(a)})`);
const stored = (id: string) =>
  JSON.parse(fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8')).routers.find((r: any) => r.id === id);

test('a wrong saved password: exactly one attempt, no loop on reload, banner stays false, toast', async () => {
  formId = (await save({ name: 'Form router', ip: '127.0.0.1', password: 'wrong-pw' })).router.id;
  await open(formId);
  await ui.waitView('router');
  await until(toasts, (t) => t.includes(FAILED_TOAST));
  expect(await banner()).toMatchObject({ signedInAutomatically: false, user: null });
  expect(await ui.router<boolean>('!!document.getElementById("txt_Password")')).toBe(true);
  await ui.run('chrome', 'window.rp.nav.reload()');
  await settle();
  await ui.run('chrome', 'window.rp.nav.reload()');
  await settle();
  expect(form.stats.logins).toBe(1);
  expect(stored(formId).lastSignInFailed).toBe(true);
});

test('after a failure the next open asks first; "deny" sends nothing', async () => {
  await open(formId);
  const request = await confirmShown();
  expect(request).toMatchObject({ kind: 'confirmSignIn', routerId: formId, name: 'Form router', ip: '127.0.0.1', user: 'admin', reason: 'ask' });
  expect(JSON.stringify(request)).not.toContain('wrong-pw');
  const size = await ui.size();
  expect((await ui.bounds()).overlay).toEqual({ x: 0, y: 0, width: size.width, height: size.height });
  // an answer for another request id is ignored, and nothing is sent while the question is open
  await answer('c000000000000000000', 'allow');
  await settle(800);
  expect(form.stats.logins).toBe(1);
  await answer(request.requestId, 'deny');
  await ui.waitView('router');
  await settle(800);
  expect(form.stats.logins).toBe(1);
  expect(await banner()).toMatchObject({ signedInAutomatically: false });
});

test('a new password binds on first verified success: (ip, scheme, port) + certificate SHA-256', async () => {
  await save({ id: formId, name: 'Form router', ip: '127.0.0.1', password: PASSWORD });
  expect(stored(formId).binding?.certSha256).toBeUndefined();
  await open(formId);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(form.stats.logins).toBe(2);
  const record = stored(formId);
  expect(record.lastSignInFailed).toBe(false);
  expect(record.binding).toMatchObject({ ip: '127.0.0.1', scheme: 'https', port: form.httpsPort, certSha256: expect.stringMatching(/^[0-9a-f]{64}$/) });
});

test('"Ask before using a saved sign-in": confirm first, then sign in on "allow"', async () => {
  await ui.run('page', `window.rp.settings.set({ security: { askBeforeSavedSignIn: true } })`);
  await open(formId);
  const request = await confirmShown();
  expect(request.reason).toBe('ask');
  await settle(800);
  expect(form.stats.logins).toBe(2);
  await answer(request.requestId, 'allow');
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(form.stats.logins).toBe(3);
  await ui.run('page', `window.rp.settings.set({ security: { askBeforeSavedSignIn: false } })`);
});

test('the question belongs to its tab: it waits while another tab is in front, and goes away with the tab', async () => {
  await ui.run('page', `window.rp.settings.set({ security: { askBeforeSavedSignIn: true } })`);
  const tabs = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].tabInfos() as any[]);
  const asked = () => ui.all<any>('overlay', 'overlay.onRequest').then((l) => l.some((r) => r?.kind === 'confirmSignIn'));
  const openThenSwitchAway = async () => {
    await open(formId);
    const own = (await ui.activeTab()).id as string;
    await ui.run('chrome', 'window.rp.tabs.newTab()');
    await settle(2000);
    expect(await asked()).toBe(false);
    return own;
  };
  const logins = form.stats.logins;

  let own = await openThenSwitchAway();
  await ui.run('chrome', `window.rp.tabs.activate(${JSON.stringify(own)})`);
  const request = await confirmShown();
  await answer(request.requestId, 'deny');
  await ui.waitView('router');

  const others = (await tabs()).map((t) => t.id).filter((id) => id !== own);
  for (const id of others) await ui.run('chrome', `window.rp.tabs.close(${JSON.stringify(id)})`);
  own = await openThenSwitchAway();
  await ui.run('chrome', `window.rp.tabs.close(${JSON.stringify(own)})`);
  await settle(800);
  expect(await asked()).toBe(false);
  expect(form.stats.logins).toBe(logins);
  expect(await tabs()).toHaveLength(1);
  await ui.run('page', `window.rp.settings.set({ security: { askBeforeSavedSignIn: false } })`);
});

test('the router certificate changed: no automatic sign-in; "deny" sends nothing, "allow-and-update" re-binds', async () => {
  const before = stored(formId).binding.certSha256 as string;
  const ports = { http: form.httpPort, https: form.httpsPort };
  await form.close();
  form = await startMockRouter({ password: PASSWORD, ports }); // same address, another certificate

  await open(formId);
  let request = await confirmShown();
  expect(request.reason).toBe('cert-changed');
  expect(form.stats.logins).toBe(0);
  await answer(request.requestId, 'deny');
  await ui.waitView('router');
  await settle(800);
  expect(form.stats.logins).toBe(0);
  expect(stored(formId).binding.certSha256).toBe(before);

  await open(formId);
  request = await confirmShown();
  expect(request.reason).toBe('cert-changed');
  await answer(request.requestId, 'allow-and-update');
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(form.stats.logins).toBe(1);
  const after = stored(formId).binding.certSha256 as string;
  expect(after).not.toBe(before);

  await open(formId);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(form.stats.logins).toBe(2);
  expect(await ui.all<any>('overlay', 'overlay.onRequest').then((l) => l.some((r) => r?.kind === 'confirmSignIn'))).toBe(false);
});

test('HTTP 401: answered once for the tab opened for that router, verified by the non-401 retry', async () => {
  basicId = (await save({ name: 'Basic router', ip: '127.0.0.2', password: 'secret' })).router.id;
  await open(basicId);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
  expect(await ui.router<string>('document.body.innerText')).toContain('signed in over http auth');
  expect(stored(basicId).binding).toMatchObject({ ip: '127.0.0.2', scheme: 'https', port: basic.httpsPort });
  // opening it again challenges again (the auth cache is cleared), so the certificate is checked again
  await open(basicId);
  await ui.waitView('router');
  await until(banner, (b) => b?.signedInAutomatically === true);
});

test('HTTP 401 with a wrong password: one Authorization header, never a retry', async () => {
  await save({ id: basicId, name: 'Basic router', ip: '127.0.0.2', password: 'nope' });
  const before = basic.stats.authHeaders;
  await open(basicId);
  await ui.waitView('router');
  await until(toasts, (t) => t.includes(FAILED_TOAST));
  await settle();
  expect(basic.stats.authHeaders - before).toBe(1);
  expect(await banner()).toMatchObject({ signedInAutomatically: false });
});

test('a tab that was not opened for the saved router gets no credentials for it', async () => {
  const before = basic.stats.authHeaders;
  // the form router's tab loads a frame / navigates to the basic router: the challenge is not answered
  await open(formId);
  await ui.waitView('router');
  await ui.router(`location.href = 'https://127.0.0.2:${basic.httpsPort}/', 0`);
  await until(() => ui.activeTab(), (t: any) => t.address.startsWith('https://127.0.0.2:'));
  await settle(1500);
  expect(basic.stats.authHeaders).toBe(before);
});

test('forget sign-in wipes the secret and the binding', async () => {
  await ui.run('page', `window.rp.routers.forgetSignIn(${JSON.stringify(formId)})`);
  const record = stored(formId);
  expect(record.secret).toBeUndefined();
  expect(record.binding).toBeUndefined();
  expect(record.user).toBe('');
  const logins = form.stats.logins;
  await open(formId);
  await ui.waitView('router');
  await settle();
  expect(form.stats.logins).toBe(logins);
});

test('low-resource mode with hardware acceleration off: the three views, overlay and sign-in still work', async () => {
  const low = await startMockRouter({ password: PASSWORD });
  const lowUi = await launchUi({
    ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': low }),
    ROUTERPAGE_LOW_RESOURCE: '1',
    ROUTERPAGE_HWACCEL: '0',
  });
  try {
    expect(await lowUi.run<any>('page', 'window.rp.app.info()')).toMatchObject({ lowResource: true, webgl3d: false });
    const saved = await lowUi.run<any>(
      'overlay',
      `window.rp.routers.save({ name: 'Low', ip: '127.0.0.1', icon: 'white2c', rememberSignIn: true, user: 'admin', password: '${PASSWORD}' })`,
    );
    await lowUi.run('page', `window.rp.nav.openRouter(${JSON.stringify(saved.router.id)})`);
    await lowUi.waitView('router');
    await until(
      () => lowUi.run<any>('page', 'window.rp.screen.getCurrent()'),
      (s: any) => s.banner?.signedInAutomatically === true,
    );
    expect(low.stats.logins).toBe(1);
    await lowUi.run('overlay', `window.rp.overlay.toast({ tone: 'ok', text: 'low' })`);
    await until(() => lowUi.views(), (v) => v.join() === 'router,chrome,overlay');
  } finally {
    await lowUi.close();
    await low.close();
  }
});
