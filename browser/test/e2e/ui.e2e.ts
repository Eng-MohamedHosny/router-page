/**
 * The three-view UI end to end, with the placeholder pages and the mock router: roles, router store,
 * open pipeline, error page data, tabs, overlay bounds, find, diagnostics, shortcuts, windows.
 */
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { channelId, packagedExe, until } from './harness.ts';
import { closedPort, launchUi, portsEnv, type UiHarness } from './ui-harness.ts';

test.describe.configure({ mode: 'serial' });
// placeholder pages cannot be loaded by a packaged build (the UI folder override is refused there)
test.skip(!!packagedExe, 'needs an unpackaged build');

const PASSWORD = 'S3cret-pw-42';
let mock: MockRouter;
let spare: MockRouter;
let ui: UiHarness;
let routerId = '';

test.beforeAll(async () => {
  mock = await startMockRouter({ password: PASSWORD });
  spare = await startMockRouter({ host: '127.0.0.4' });
  const dead = { httpsPort: await closedPort(), httpPort: await closedPort() };
  ui = await launchUi({
    ROUTERPAGE_TEST_PORTS: portsEnv({ '127.0.0.1': mock, '127.0.0.3': dead, '127.0.0.4': spare }),
    ROUTERPAGE_TEST_SCAN: '127.0.0.1,127.0.0.3',
    ROUTERPAGE_TEST_STAGE_MS: '250',
  });
});
test.afterAll(async () => {
  await ui?.close();
  await mock?.close();
  await spare?.close();
});

test('first launch: frameless window, onboarding route replayed to a late subscriber, roles on window.rp', async () => {
  const frame = await ui.app.evaluate(() => {
    const w = (globalThis as any).__rp.manager.all()[0].window;
    return { outer: w.getBounds(), content: w.getContentBounds() };
  });
  expect(frame.content.height).toBe(frame.outer.height); // no native title bar

  await until(() => ui.last('page', 'screen.onRoute'), (r: any) => r?.page === 'onboarding');
  const tabs = await ui.last('chrome', 'tabs.onChange');
  expect(tabs).toHaveLength(1);
  expect(tabs[0]).toMatchObject({ title: 'Welcome', view: 'internal', page: 'onboarding', address: '', badge: { kind: 'local' }, active: true });
  expect(await ui.views()).toEqual(['page', 'chrome']);
  const size = await ui.size();
  const b = await ui.bounds();
  expect(b.chrome).toEqual({ x: 0, y: 0, width: size.width, height: 94 });
  expect(b.page).toEqual({ x: 0, y: 94, width: size.width, height: size.height - 94 });

  const surface = (role: 'chrome' | 'page' | 'overlay') =>
    ui.run<string[]>(role, `Object.keys(window.rp).flatMap(a => Object.keys(window.rp[a]).map(m => a + '.' + m)).sort()`);
  const chrome = await surface('chrome');
  const page = await surface('page');
  const overlay = await surface('overlay');
  expect(chrome).toContain('window.minimize'); expect(chrome).toContain('overlay.onOpenChange');
  expect(chrome).not.toContain('routers.save');
  expect(page).toContain('network.scan');
  expect(page).toContain('routers.save');
  expect(page).not.toContain('window.close');
  expect(overlay).toContain('routers.save');
  expect(overlay).toContain('overlay.respondSignIn');
  expect(overlay).not.toContain('nav.open');
  expect(overlay).not.toContain('network.scan');
  // no Node / Electron globals in any view, and the pages' CSP is clean
  for (const role of ['chrome', 'page', 'overlay'] as const) {
    expect(await ui.run<string[]>(role, `['require','process','module','ipcRenderer'].filter(n => typeof window[n] !== 'undefined')`)).toEqual([]);
    expect(await ui.run(role, 'window.__csp')).toEqual([]);
  }
});

test('self-test log: the new UI, sandboxed chrome renderer', async () => {
  const file = await ui.app.evaluate(() => (globalThis as any).__rp.info.selftestFile as string);
  await until(async () => fs.readFileSync(file, 'utf8'), (t) => /startup: window shown/.test(t) && /sandbox: /.test(t));
  const text = fs.readFileSync(file, 'utf8');
  expect(text).toMatch(/ui: new/);
  expect(text).toMatch(/sandbox: toolbar renderer process\.sandboxed=true contextIsolated=true/);
});

test('main rejects what a role may not do; settings reach every view; recentIps and strictPublic are main-owned', async () => {
  const rejected = await ui.run<string>('chrome', `window.rp.settings.set({ security: { allowLegacyTls: false } }).then(() => 'accepted', () => 'rejected')`);
  expect(rejected).toBe('rejected');
  await ui.run('chrome', `window.rp.settings.set({ theme: 'violet', mode: 'dark' })`);
  await until(() => ui.last('page', 'settings.onChange'), (s: any) => s.theme === 'violet' && s.mode === 'dark');
  await until(() => ui.last('overlay', 'settings.onChange'), (s: any) => s.theme === 'violet');
  // an overlay kind outside the role is ignored
  await ui.run('chrome', `window.rp.overlay.open({ kind: 'routerDialog', routerId: null }), 0`);
  await new Promise((r) => setTimeout(r, 300));
  expect(await ui.views()).not.toContain('overlay');

  const s = await ui.run<any>(
    'page',
    `window.rp.settings.set({ onboardingDone: true, zoomPercent: 1000, recentIps: ['8.8.8.8'], security: { strictPublic: false } })`,
  );
  expect(s).toMatchObject({ onboardingDone: true, zoomPercent: 200, recentIps: [], security: { strictPublic: true, allowLegacyTls: true, acceptOldCerts: true } });
  await ui.run('page', `window.rp.settings.set({ zoomPercent: 100 })`);

  // the UI session cannot reach the network at all
  const net = await ui.app.evaluate(
    ({ net }, port) =>
      new Promise<string>((resolve) => {
        const session = (globalThis as any).__rp.services.sessions.ui;
        const request = net.request({ url: `http://127.0.0.1:${port}/ping`, session });
        request.on('response', () => resolve('reached'));
        request.on('error', (e: Error) => resolve(e.message));
        request.end();
      }),
    mock.httpPort,
  );
  expect(net).toContain('ERR_BLOCKED_BY_CLIENT');
});

test('routers: saved from the overlay, private addresses only, password never stored in clear nor sent back', async () => {
  const save = (draft: object) => ui.run<any>('overlay', `window.rp.routers.save(${JSON.stringify(draft)})`);
  expect(await save({ name: 'Public', ip: '8.8.8.8', icon: 'white2c', rememberSignIn: false })).toMatchObject({ ok: false, field: 'ip' });
  expect(await save({ name: 'APIPA', ip: '169.254.1.1', icon: 'white2c', rememberSignIn: false })).toMatchObject({ ok: false, field: 'ip' });
  const saved = await save({ name: 'Home router', ip: '127.0.0.1', icon: 'white2c', rememberSignIn: true, user: 'admin', password: PASSWORD });
  expect(saved).toMatchObject({ ok: true, router: { name: 'Home router', ip: '127.0.0.1', icon: 'white2c', creds: true, user: 'admin' } });
  expect(JSON.stringify(saved)).not.toContain(PASSWORD);
  routerId = saved.router.id;

  const file = fs.readFileSync(path.join(ui.userData, 'routers.json'), 'utf8');
  expect(file).not.toContain(PASSWORD);
  expect(file).toContain('"secret"');
  await until(() => ui.last('page', 'routers.onChange'), (l: any) => l?.length === 1);
  for (const role of ['chrome', 'page', 'overlay'] as const) {
    expect(await ui.run<string>(role, 'JSON.stringify(window.__events)')).not.toContain(PASSWORD);
  }
  const status = await ui.run<any[]>('page', 'window.rp.routers.check()');
  expect(status).toEqual([{ id: routerId, status: 'online', ms: expect.any(Number) }]);
  await until(() => ui.last('chrome', 'routers.onStatus'), (l: any) => l?.[0]?.status === 'online');
});

test('open pipeline: four stages, progress in tab and page, auto sign-in on the HG531-like form, verified banner', async () => {
  await ui.run('page', `window.rp.nav.showPage('routers')`);
  await ui.clearEvents('page');
  await ui.clearEvents('chrome');
  await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(routerId)})`);
  const loading = await ui.waitView('loading');
  expect(loading).toMatchObject({ title: 'Home router', routerId, failed: false });
  expect(loading.progress).toBeGreaterThan(0);
  // the router view renders (at its real size) hidden under the loading screen
  await until(() => ui.views(), (v) => v.join() === 'router,page,chrome', 5000);

  const tab = await ui.waitView('router');
  expect(tab).toMatchObject({ badge: { kind: 'tls', label: 'TLS 1.0' }, routerId, failed: false });
  expect(tab.address).toContain(`https://127.0.0.1:${mock.httpsPort}/main.html`);

  const progress = await ui.all<any>('page', 'screen.onProgress');
  const first = progress[0];
  expect(first.router).toEqual({ name: 'Home router', ip: '127.0.0.1', icon: 'white2c' });
  expect(first.stages.map((s: any) => s.id)).toEqual(['find', 'tls', 'signin', 'page']);
  const finished = progress.at(-1);
  expect(finished.stages.map((s: any) => s.state)).toEqual(['done', 'done', 'done', 'done']);
  expect(finished.stages[1].label).toContain('TLS 1.0');
  expect(finished.stages[2].label).toBe('Signing in as admin');
  // every stage was seen running, in order
  const ran = progress.flatMap((p: any) => p.stages.filter((s: any) => s.state === 'running').map((s: any) => s.id));
  expect([...new Set(ran)]).toEqual(['find', 'tls', 'signin', 'page']);
  expect((await ui.all<any>('page', 'screen.onRoute')).map((r) => r.page)).toContain('loading');

  const banner = await until(() => ui.last('chrome', 'screen.onBanner'), (b: any) => !!b);
  expect(banner).toMatchObject({ tabId: tab.id, tls: 'TLS 1.0', signedInAutomatically: true, user: 'admin' });
  expect(mock.stats.logins).toBe(1);
  expect(await ui.router<string>('location.pathname')).toBe('/main.html');
  // the router view: no preload, sandboxed, and its renderer is not the UI's
  const prefs = await ui.app.evaluate(() => {
    const w = (globalThis as any).__rp.manager.all()[0];
    const wc = w.activeRouterContents();
    const p = wc.getLastWebPreferences();
    return { preload: p.preload ?? null, sandbox: p.sandbox, contextIsolation: p.contextIsolation, pids: [w.chromeContents.getOSProcessId(), wc.getOSProcessId()] };
  });
  expect(prefs).toMatchObject({ preload: null, sandbox: true, contextIsolation: true });
  expect(prefs.pids[0]).not.toBe(prefs.pids[1]);
  expect(await ui.router<string[]>(`['require','process','ipcRenderer','rp'].filter(n => typeof window[n] !== 'undefined')`)).toEqual([]);
  // nothing about the sign-in is left in the page
  const leaked = `Object.getOwnPropertyNames(window).filter(k => { try { return typeof window[k] === 'string' && window[k].includes(${JSON.stringify(PASSWORD)}); } catch (e) { return false; } })`;
  expect(await ui.router<string[]>(leaked)).toEqual([]);

  expect(await ui.views()).toEqual(['router', 'chrome']);
  const size = await ui.size();
  const b = await ui.bounds();
  expect(b.chrome.height).toBe(130);
  expect(b.router).toEqual({ x: 0, y: 130, width: size.width, height: size.height - 130 });
  const settings = await ui.run<any>('page', 'window.rp.settings.get()');
  expect(settings.recentIps).toEqual(['127.0.0.1']);
});

test('reload never signs in again; back returns to the screen it was opened from, forward restores the page', async () => {
  await ui.run('chrome', 'window.rp.nav.reload()');
  await new Promise((r) => setTimeout(r, 1500));
  expect(mock.stats.logins).toBe(1);
  const tab = await ui.activeTab();
  expect(tab.canGoBack).toBe(true);
  await ui.run('chrome', 'window.rp.nav.back()');
  const back = await ui.waitView('internal');
  expect(back).toMatchObject({ page: 'routers', title: 'My routers', canGoForward: true });
  expect(await ui.views()).toEqual(['page', 'chrome']);
  expect((await ui.bounds()).chrome.height).toBe(94);
  await ui.run('chrome', 'window.rp.nav.forward()');
  await ui.waitView('router');
  expect(await ui.router<string>('location.pathname')).toBe('/main.html');
  expect(mock.stats.logins).toBe(1);
});

test('overlay: full window for menus, tight rects for toast and find, detached when idle, focus returns', async () => {
  const size = await ui.size();
  const anchor = { x: size.width - 60, y: 52, width: 36, height: 36 };
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].chromeContents.focus());
  await ui.run('chrome', `window.rp.overlay.open({ kind: 'mainMenu', anchor: ${JSON.stringify(anchor)} })`);
  await until(() => ui.last('overlay', 'overlay.onRequest'), (r: any) => r?.kind === 'mainMenu');
  expect((await ui.bounds()).overlay).toEqual({ x: 0, y: 0, width: size.width, height: size.height });
  expect((await ui.views()).at(-1)).toBe('overlay');
  await ui.run('overlay', 'window.rp.overlay.close()');
  await until(() => ui.views(), (v) => !v.includes('overlay'));
  expect(await ui.last('overlay', 'overlay.onRequest')).toBeNull();
  const focused = await ui.app.evaluate(({ webContents }) => {
    const w = (globalThis as any).__rp.manager.all()[0];
    const f = webContents.getFocusedWebContents();
    return f === w.chromeContents ? 'chrome' : f ? 'other' : 'none';
  });
  expect(['chrome', 'none']).toContain(focused); // 'none' when the desktop gave the window no focus at all

  await ui.run('overlay', `window.rp.overlay.toast({ tone: 'ok', text: 'saved' })`);
  await until(() => ui.views(), (v) => v.includes('overlay'));
  const toast = (await ui.bounds()).overlay!;
  expect(toast).toEqual({ x: Math.round((size.width - 360) / 2), y: size.height - 116, width: 360, height: 56 });
  // a view only swallows clicks inside its bounds: the rest of the page stays clickable
  const covers = (x: number, y: number) => x >= toast.x && x < toast.x + toast.width && y >= toast.y && y < toast.y + toast.height;
  expect(covers(size.width / 2, size.height / 2)).toBe(false);
  expect(covers(100, 200)).toBe(false);
  expect((await ui.views())[0]).toBe('router');
  await until(() => ui.views(), (v) => !v.includes('overlay'), 6000); // 2.6 s later it is gone

  // find
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].run('find'));
  await until(() => ui.last('overlay', 'overlay.onRequest'), (r: any) => r?.kind === 'find');
  expect((await ui.bounds()).overlay).toEqual({ x: size.width - 392, y: 130, width: 380, height: 56 });
  await ui.run('overlay', `window.rp.find.query('WLAN')`);
  const found = await until(() => ui.last('overlay', 'find.onResult'), (r: any) => r?.matches >= 1);
  expect(found.query).toBe('WLAN');
  await ui.run('overlay', 'window.rp.find.next()');
  await ui.run('overlay', 'window.rp.find.close()');
  await until(() => ui.views(), (v) => !v.includes('overlay'));

  // the chrome stays clickable next to the find bar: leaving the router page closes it
  await ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].run('find'));
  await until(() => ui.views(), (v) => v.includes('overlay'));
  await ui.run('chrome', 'window.rp.nav.home()');
  await until(() => ui.views(), (v) => v.join() === 'page,chrome');
  await ui.run('chrome', 'window.rp.nav.back()');
  await ui.waitView('router');
});

test('a screen change while minimized does not collapse the views', async () => {
  const win = (code: 'minimize' | 'restore') =>
    ui.app.evaluate((_e, c) => (globalThis as any).__rp.manager.all()[0].window[c](), code);
  const before = await ui.bounds();
  const size = await ui.size();
  await win('minimize');
  await ui.run('chrome', 'window.rp.nav.home()'); // lays out while the content area is 0x0
  await ui.run('chrome', 'window.rp.nav.back()');
  await win('restore');
  await until(() => ui.size(), (s) => s.width === size.width && s.height === size.height);
  await until(() => ui.bounds(), (b) => JSON.stringify(b) === JSON.stringify(before));
});

test('diagnostics: connection facts for the overlay; the copied report is sanitized', async () => {
  const d = await ui.run<any>('overlay', 'window.rp.diagnostics.get()');
  expect(d.connection).toMatchObject({ mode: 'tls-mitm', tlsVersion: 'TLS 1.0', cipher: 'AES256-SHA', rung: 1 });
  expect(d.connection.certProblems).toEqual(expect.arrayContaining(['expired', 'self-signed']));
  expect(d.app.channel).toBe(channelId);
  expect(['portable', 'installed']).toContain(d.app.installKind);
  const channelLabel = channelId === 'modern' ? '64-bit (modern channel)' : '32-bit (legacy channel)';
  const before = await ui.app.evaluate(({ clipboard }) => clipboard.readText());
  try {
    await ui.run('overlay', 'window.rp.diagnostics.copyReport()');
    const text = await ui.app.evaluate(({ clipboard }) => clipboard.readText());
    expect(text).toContain('Router Page diagnostics');
    expect(text).toContain(`app: ${d.app.version} · ${channelLabel} · ${d.app.installKind},`);
    expect(text).toContain('rung 1');
    expect(text).toContain('127.0.0.x');
    expect(text).not.toMatch(/127\.0\.0\.1\b/);
    expect(text).not.toMatch(/main\.html|SessionID|S3cret/);
  } finally {
    await ui.app.evaluate(({ clipboard }, t) => clipboard.writeText(t), before);
  }
});

test('tabs share ONE page view; shortcuts work from any view; new window is independent but shares routers', async () => {
  const key = (keyCode: string, role: 'chrome' | 'router') =>
    ui.app.evaluate(
      (_e, a) => {
        const w = (globalThis as any).__rp.manager.all()[0];
        const wc = a.role === 'chrome' ? w.chromeContents : w.activeRouterContents();
        wc.focus();
        wc.sendInputEvent({ type: 'keyDown', keyCode: a.keyCode, modifiers: ['control'] });
        wc.sendInputEvent({ type: 'keyUp', keyCode: a.keyCode, modifiers: ['control'] });
      },
      { keyCode, role },
    );
  const tabs = () => ui.app.evaluate(() => (globalThis as any).__rp.manager.all()[0].tabInfos() as any[]);

  await key('T', 'router');
  await until(tabs, (t) => t.length === 2);
  expect((await tabs())[1]).toMatchObject({ title: 'New router tab', page: 'start', active: true, routerId: null });
  await ui.run('chrome', 'window.rp.tabs.newTab()');
  await until(tabs, (t) => t.length === 3);
  const pageIds = await ui.app.evaluate(({ webContents }) =>
    webContents.getAllWebContents().filter((w: any) => w.getURL().endsWith('/page.html')).length,
  );
  expect(pageIds).toBe(1);

  const [first, second, third] = await tabs();
  await ui.run('chrome', `window.rp.tabs.activate(${JSON.stringify(first.id)})`);
  await until(() => ui.views(), (v) => v[0] === 'router');
  await ui.run('chrome', `window.rp.tabs.close(${JSON.stringify(second.id)})`);
  await ui.run('chrome', `window.rp.tabs.activate(${JSON.stringify(third.id)})`);
  await key('W', 'chrome'); // Ctrl+W closes the active tab
  await until(tabs, (t) => t.length === 1);

  // new window: its own tabs, the same routers and settings
  await ui.run('overlay', `window.rp.nav.openRouter(${JSON.stringify(routerId)}, 'newWindow')`);
  await until(() => ui.windows(), (n) => n === 2);
  await ui.waitView('router', 1);
  expect(await tabs()).toHaveLength(1);
  expect(mock.stats.logins).toBe(2); // a new open action: one new attempt
  await ui.run('chrome', `window.rp.settings.set({ theme: 'midnight' })`, 1);
  await until(() => ui.last('page', 'settings.onChange', 0), (s: any) => s.theme === 'midnight');
  await ui.run('chrome', 'window.rp.window.close()', 1).catch(() => {});
  await until(() => ui.windows(), (n) => n === 1);
  expect((await ui.activeTab()).view).toBe('router');
});

test('error page data: refused ports, network, technical details; "Use x.x.x.x" updates the router and retries', async () => {
  const saved = await ui.run<any>(
    'overlay',
    `window.rp.routers.save({ name: 'Moved router', ip: '127.0.0.3', icon: 'setA3', rememberSignIn: false })`,
  );
  const id = saved.router.id as string;
  await ui.run('page', `window.rp.nav.showPage('routers')`);
  await ui.clearEvents('page');
  await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(id)})`);
  const tab = await ui.waitView('error');
  expect(tab).toMatchObject({ failed: true, progress: 1, title: 'Moved router', routerId: id });
  const error = await until(() => ui.last('page', 'screen.onError'), (e: any) => !!e);
  expect(error).toMatchObject({
    tabId: tab.id,
    router: { id, name: 'Moved router', ip: '127.0.0.3', icon: 'setA3' },
    code: 'refused',
    technical: { error: 'ERR_CONNECTION_REFUSED', tlsAttempts: [] },
  });
  expect(error.technical.portsTried).toHaveLength(2);
  expect(error.waitedSeconds).toBeGreaterThanOrEqual(1);
  expect(Object.keys(error.network).sort()).toEqual(['gateway', 'pcIp', 'subnet', 'wifiName']);
  expect((await ui.last('page', 'screen.onRoute')).page).toBe('error');
  expect((await ui.run<any>('page', 'window.rp.screen.getCurrent()')).error.code).toBe('refused');

  const found = await ui.run<any[]>('page', 'window.rp.network.scan()');
  expect(found).toEqual([{ ip: '127.0.0.1', label: 'Mock Router Login', tls: 'TLS 1.0', savedId: routerId }]);

  const address = async () => (await ui.run<any[]>('page', 'window.rp.routers.list()')).find((r) => r.id === id).ip;
  // another router has that address: refused
  await ui.run('page', `window.rp.nav.useFoundIp(${JSON.stringify(id)}, '127.0.0.1')`);
  expect(await address()).toBe('127.0.0.3');

  await ui.run('page', `window.rp.nav.useFoundIp(${JSON.stringify(id)}, '127.0.0.4')`);
  await ui.waitView('router');
  expect(await address()).toBe('127.0.0.4');
  await ui.run('overlay', `window.rp.routers.remove(${JSON.stringify(id)})`);
});

test('typed addresses: public and garbage end on the error screen with the right code', async () => {
  for (const [input, code] of [
    ['8.8.8.8', 'blocked-public'],
    ['not an address', 'invalid-address'],
    ['169.254.10.10', 'invalid-address'],
  ] as const) {
    await ui.run('chrome', `window.rp.nav.open(${JSON.stringify(input)})`);
    await until(() => ui.run<any>('page', 'window.rp.screen.getCurrent()'), (s: any) => s.error?.code === code);
  }
  // a typed address with a port works and is remembered with it
  await ui.run('chrome', `window.rp.nav.open('http://127.0.0.1:${mock.httpPort}/plain.html')`);
  const tab = await ui.waitView('router');
  expect(tab.badge).toEqual({ kind: 'tls', label: 'HTTP' });
  const s = await ui.run<any>('page', 'window.rp.settings.get()');
  expect(s.recentIps[0]).toBe(`127.0.0.1:${mock.httpPort}`);
});

test('security switches are wired: a disabled switch fails the open and says so', async () => {
  const open = async () => {
    await ui.run('page', `window.rp.nav.showPage('routers')`);
    await ui.run('page', `window.rp.nav.openRouter(${JSON.stringify(routerId)})`);
  };
  const errorText = () => until(() => ui.run<any>('page', 'window.rp.screen.getCurrent()'), (s: any) => !!s.error).then((s: any) => s.error);

  await ui.run('page', `window.rp.settings.set({ security: { allowLegacyTls: false } })`);
  await open();
  let error = await errorText();
  expect(error.code).toBe('tls-failed');
  expect(error.technical.error).toContain('Legacy TLS is turned off in Settings');

  await ui.run('page', `window.rp.settings.set({ security: { allowLegacyTls: true, acceptOldCerts: false } })`);
  await open();
  error = await errorText();
  expect(error.code).toBe('tls-failed');
  expect(error.technical.error).toContain('Old and self-signed certificates are turned off in Settings');

  await ui.run('page', `window.rp.settings.set({ security: { acceptOldCerts: true } })`);
  await open();
  await ui.waitView('router');
});
