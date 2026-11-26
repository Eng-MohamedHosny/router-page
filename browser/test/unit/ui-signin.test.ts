/**
 * The five auto sign-in rules: (1) trust-on-first-use binding, (2) the one-shot form login with
 * origin + DOM checks, (3) HTTP 401, (4) at most one attempt per open, (5) ask first.
 */
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import vm from 'node:vm';
import { RouterStore } from '../../src/main/store/router-store.ts';
import { bindingAfterSuccess, decideSignIn, type Binding, type SignInFacts } from '../../src/main/signin/policy.ts';
import { hg531 } from '../../src/main/signin/models/hg531.ts';
import { SignInSession, type LoginPage, type PageNavigation, type SignInDeps } from '../../src/main/signin/session.ts';
import type { SignInModel } from '../../src/main/signin/models/types.ts';
import { parseArp, readMac } from '../../src/main/net/neighbor.ts';
import type { SignInAnswer } from '../../src/shared/contract.ts';

const NET = { subnet: '192.168.1.0/24', gateway: '192.168.1.1' };
const OTHER_NET = { subnet: '192.168.0.0/24', gateway: '192.168.0.1' };
const CERT = 'c'.repeat(64);
const NEW_CERT = 'd'.repeat(64);
const HTTPS = { ip: '192.168.1.250', scheme: 'https' as const, port: 443 };
const HTTP = { ip: '192.168.1.1', scheme: 'http' as const, port: 80 };
const MAC = 'ec:3e:b3:00:00:01';
const OTHER_MAC = 'ec:3e:b3:00:00:02';
const BOUND: Binding = { ...HTTPS, certSha256: CERT, network: NET };

const facts = (over: Partial<SignInFacts> = {}): SignInFacts => ({
  binding: BOUND,
  target: HTTPS,
  certSha256: CERT,
  network: NET,
  askBeforeSavedSignIn: false,
  ...over,
});

describe('rule 1: trust on first use', () => {
  it('goes silently only on the exact (ip, scheme, port) with the same certificate', () => {
    expect(decideSignIn(facts())).toEqual({ action: 'go' });
    expect(decideSignIn(facts({ network: OTHER_NET }))).toEqual({ action: 'go' }); // the certificate is the identity
  });

  it('asks "cert-changed" for another certificate, and fails closed without one', () => {
    expect(decideSignIn(facts({ certSha256: NEW_CERT }))).toEqual({ action: 'confirm', reason: 'cert-changed' });
    expect(decideSignIn(facts({ certSha256: NEW_CERT, askBeforeSavedSignIn: true }))).toEqual({ action: 'confirm', reason: 'cert-changed' });
    expect(decideSignIn(facts({ certSha256: undefined }))).toEqual({ action: 'skip', why: 'certificate-unknown' });
  });

  it('never signs in on another scheme or port (no downgrade to http)', () => {
    expect(decideSignIn(facts({ target: { ...HTTPS, scheme: 'http', port: 80 }, certSha256: undefined }))).toEqual({ action: 'skip', why: 'address-changed' });
    expect(decideSignIn(facts({ target: { ...HTTPS, port: 8443 } }))).toEqual({ action: 'skip', why: 'address-changed' });
  });

  it('asks when the router address changed', () => {
    expect(decideSignIn(facts({ target: { ...HTTPS, ip: '192.168.1.4' } }))).toEqual({ action: 'confirm', reason: 'ask' });
  });

  const httpFacts = (over: Partial<SignInFacts> = {}) =>
    facts({ binding: { ...HTTP, network: NET, mac: MAC }, target: HTTP, certSha256: undefined, mac: MAC, ...over });

  it('plain http: silent only for the same router MAC on the saved network', () => {
    expect(decideSignIn(httpFacts())).toEqual({ action: 'go' });
    expect(decideSignIn(httpFacts({ network: OTHER_NET }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(httpFacts({ network: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
  });

  it('plain http: another MAC on an identical-looking network (192.168.1.1/24) asks instead of filling', () => {
    expect(decideSignIn(httpFacts({ mac: OTHER_MAC }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(httpFacts({ mac: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
    // first use on the network the password was saved on, and bindings written before the MAC
    // existed: no question (the MAC is learned); another network still asks
    expect(decideSignIn(httpFacts({ binding: { network: NET } }))).toEqual({ action: 'go' });
    expect(decideSignIn(httpFacts({ binding: { ...HTTP, network: NET } }))).toEqual({ action: 'go' });
    expect(decideSignIn(httpFacts({ binding: { network: NET }, network: OTHER_NET }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(httpFacts({ binding: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(httpFacts({ binding: { network: NET }, mac: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
  });

  it('plain http: the first sign-in learns the MAC; a different MAC is never learned from "allow"', () => {
    const learned = { ...HTTP, network: NET, mac: MAC };
    expect(bindingAfterSuccess(httpFacts({ binding: { network: NET } }), 'allow')).toEqual(learned);
    // migration of an existing http binding without a MAC
    expect(bindingAfterSuccess(httpFacts({ binding: { ...HTTP, network: NET } }), 'allow')).toEqual(learned);
    expect(bindingAfterSuccess(httpFacts({ binding: { ...HTTP, network: NET } }), undefined)).toEqual(learned);
    expect(bindingAfterSuccess(httpFacts({ binding: { ...HTTP, network: NET }, network: OTHER_NET }), 'allow')).toBeUndefined();
    expect(bindingAfterSuccess(httpFacts({ mac: OTHER_MAC }), 'allow')).toBeUndefined();
    expect(bindingAfterSuccess(httpFacts({ mac: OTHER_MAC }), 'allow-and-update')).toEqual({ ...learned, mac: OTHER_MAC });
    // https bindings never carry one
    expect(bindingAfterSuccess(facts({ binding: { network: NET }, mac: MAC }), undefined)).toEqual(BOUND);
  });

  it('binds on the first success; later only for allow-and-update or the same certificate at a new IP', () => {
    expect(bindingAfterSuccess(facts({ binding: { network: NET } }), undefined)).toEqual(BOUND);
    expect(bindingAfterSuccess(facts(), undefined)).toBeUndefined();
    expect(bindingAfterSuccess(facts({ certSha256: NEW_CERT }), 'allow')).toBeUndefined();
    expect(bindingAfterSuccess(facts({ certSha256: NEW_CERT }), 'allow-and-update')).toEqual({ ...BOUND, certSha256: NEW_CERT });
    expect(bindingAfterSuccess(facts({ target: { ...HTTPS, ip: '192.168.1.4' } }), 'allow')).toEqual({ ...BOUND, ip: '192.168.1.4' });
    const http = facts({ binding: { ...HTTP, network: NET }, target: HTTP, certSha256: undefined, network: OTHER_NET });
    expect(bindingAfterSuccess(http, 'allow')).toBeUndefined(); // stays bound to the network it was saved on
    expect(bindingAfterSuccess(http, 'allow-and-update')).toEqual({ ...HTTP, network: OTHER_NET });
    // (the MAC rules for plain http have their own test)
  });
});

// ------------------------------------------------------------------ the HG531 scripts, run for real

/** A minimal DOM for the model's scripts: they run unchanged in a fresh VM context. */
function domPage(over: { origin?: string; submit?: boolean; fields?: boolean; subframe?: boolean } = {}) {
  const input = () => ({ tagName: 'INPUT', value: '' });
  const user = input();
  const pass = input();
  let submitted: number | undefined;
  const window: Record<string, unknown> = { location: { origin: over.origin ?? 'https://192.168.1.250' } };
  window.window = window;
  window.top = over.subframe ? {} : window;
  window.document = {
    getElementById: (id: string) => (over.fields === false ? null : id === 'txt_Username' ? user : id === 'txt_Password' ? pass : null),
    querySelector: () => (over.fields === false ? null : pass),
  };
  if (over.submit !== false) window.SubmitFormWithChallange = (flag: number) => (submitted = flag);
  const context = vm.createContext(window);
  return {
    run: (script: string) => vm.runInContext(script, context) as unknown,
    call: (declaration: string, ...args: string[]) => (vm.runInContext(`(${declaration})`, context) as (...a: string[]) => unknown)(...args),
    state: () => ({ user: user.value, password: pass.value, submitted }),
    globals: () => Object.keys(window),
  };
}

describe('rule 2: the HG531 form login script', () => {
  const origin = 'https://192.168.1.250';

  it('fills the fields and calls SubmitFormWithChallange(1), leaving nothing on window', () => {
    const page = domPage();
    const before = page.globals();
    expect(page.run(hg531.probeScript(origin))).toBe('ok');
    expect(page.state()).toEqual({ user: '', password: '', submitted: undefined });
    const nasty = `p"'\\</script>\u2028\n`;
    expect(page.call(hg531.submitFunction, origin, 'admin', nasty)).toBe('ok');
    expect(page.state()).toEqual({ user: 'admin', password: nasty, submitted: 1 });
    expect(page.globals()).toEqual(before);
    expect(hg531.probeScript(origin)).not.toContain('admin');
  });

  it('does nothing on a wrong origin, in a subframe, or when the DOM does not match', () => {
    for (const [page, verdict] of [
      [domPage({ origin: 'https://192.168.1.251' }), 'origin'],
      [domPage({ origin: 'http://192.168.1.250' }), 'origin'],
      [domPage({ origin: 'https://192.168.1.250:8443' }), 'origin'],
      [domPage({ subframe: true }), 'origin'],
      [domPage({ fields: false }), 'dom'],
      [domPage({ submit: false }), 'dom'],
    ] as const) {
      expect(page.call(hg531.submitFunction, origin, 'admin', 'pw')).toBe(verdict);
      expect(page.state()).toEqual({ user: '', password: '', submitted: undefined });
    }
  });
});

// ------------------------------------------------------------------ the session

let dir: string;
let store: RouterStore;
let routerId: string;
beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-signin-'));
  store = new RouterStore({
    file: path.join(dir, 'routers.json'),
    secrets: { isEncryptionAvailable: () => true, encryptString: (s) => Buffer.from(s), decryptString: (b) => b.toString() },
    testMode: false,
    icons: () => new Set(),
    currentNetwork: () => NET,
  });
  routerId = (store.save({ name: 'Home', ip: '192.168.1.250', icon: 'a', rememberSignIn: true, user: 'admin', password: 'pw' }) as { router: { id: string } }).router.id;
});
afterEach(() => fs.rmSync(dir, { recursive: true, force: true }));

interface World {
  answer: SignInAnswer;
  cert: string | undefined;
  ask: boolean;
  asked: { reason: string }[];
  pins: string[];
  unpinned: number;
  results: [string, string | undefined][];
  unsupported: number;
}

function session(over: Partial<World> = {}, deps: Partial<SignInDeps> = {}) {
  const world: World = { answer: 'allow', cert: CERT, ask: false, asked: [], pins: [], unpinned: 0, results: [], unsupported: 0, ...over };
  const s = new SignInSession(
    { id: routerId, name: 'Home', ip: '192.168.1.250', user: 'admin' },
    {
      store,
      askBeforeSavedSignIn: () => world.ask,
      certSha256: () => world.cert,
      network: async () => NET,
      confirm: async (r) => {
        world.asked.push({ reason: r.reason });
        return world.answer;
      },
      pin: (ip, port, sha) => {
        world.pins.push(`${ip}:${port}:${sha}`);
        return () => world.unpinned++;
      },
      onResult: (o, why) => world.results.push([o, why]),
      verifyTimeoutMs: 200,
      settleMs: 10,
      probeIntervalMs: 5,
      detectWindowMs: 30,
      detectMaxMs: 150,
      onUnsupported: () => world.unsupported++,
      ...deps,
    },
  );
  return { s, world };
}

/** A fake router page: what it shows after the submit is scripted. */
function loginPage(opts: { url?: string; after?: (PageNavigation | null)[]; stillLogin?: boolean; verdict?: string; submitThrows?: boolean } = {}) {
  const url = opts.url ?? 'https://192.168.1.250/';
  const after = opts.after ?? [{ url: 'https://192.168.1.250/index.asp', httpStatus: 200 }];
  const scripts: string[] = [];
  const calls: { declaration: string; args: readonly string[] }[] = [];
  const page: LoginPage = {
    url: () => url,
    async evaluate(script) {
      scripts.push(script);
      if (script === hg531.loginFormShownScript) return opts.stillLogin ?? false;
      return 'ok'; // probe
    },
    async call(declaration, args) {
      calls.push({ declaration, args });
      if (opts.submitThrows) throw new Error('Execution context was destroyed');
      return opts.verdict ?? 'ok';
    },
    nextNavigation: async () => after.shift() ?? null,
  };
  const submits = () => calls.length;
  return { page, scripts, calls, submits };
}

describe('the sign-in session', () => {
  it('first success: signs in, verifies, then binds (ip, scheme, port, certificate)', async () => {
    const { s, world } = session();
    const { page, submits } = loginPage();
    expect(s.signedIn).toBe(false);
    expect(await s.runForm(page)).toBe('success');
    expect(submits()).toBe(1);
    expect(s.signedIn).toBe(true);
    expect(world.pins).toEqual([`192.168.1.250:443:${CERT}`]);
    expect(world.unpinned).toBe(1);
    expect(store.get(routerId)).toMatchObject({ binding: BOUND, lastSignInFailed: false });
  });

  it('rule 4: one attempt per open, whatever happens next', async () => {
    const { s } = session();
    const { page, submits } = loginPage({ stillLogin: true });
    expect(await s.runForm(page)).toBe('failed');
    expect(await s.runForm(page)).toBe('none');
    expect(await s.answerAuth('https://192.168.1.250/', { isProxy: false, host: '192.168.1.250', port: 443 })).toBeNull();
    expect(submits()).toBe(1);
    expect(s.signedIn).toBe(false);
    expect(store.get(routerId)!.lastSignInFailed).toBe(true);
    expect(store.get(routerId)!.binding!.certSha256).toBeUndefined(); // nothing is trusted after a failure
  });

  it('two load events racing still submit only once', async () => {
    const { s } = session();
    const { page, submits } = loginPage();
    await Promise.all([s.runForm(page), s.runForm(page)]);
    expect(submits()).toBe(1);
  });

  it('verification: no navigation, an error status, another origin or a bounce back to the form are failures', async () => {
    const cases: Parameters<typeof loginPage>[0][] = [
      { after: [null] },
      { after: [{ url: 'https://192.168.1.250/x', httpStatus: 500 }] },
      { after: [{ url: 'https://192.168.1.99/', httpStatus: 200 }] },
      { after: [{ url: 'https://192.168.1.250/login', httpStatus: 200 }], stillLogin: true },
      // an intermediate page, then the login page again
      { after: [{ url: 'https://192.168.1.250/login.cgi', httpStatus: 200 }, { url: 'https://192.168.1.250/', httpStatus: 200 }], stillLogin: true },
    ];
    for (const c of cases) {
      const { s, world } = session();
      store.setSignInFailed(routerId, false);
      expect(await s.runForm(loginPage(c).page), JSON.stringify(c)).toBe('failed');
      expect(s.signedIn).toBe(false);
      expect(world.results[0]![0]).toBe('failed');
      expect(world.unpinned).toBe(1);
    }
  });

  it('a submit that destroys the script context is judged by what the page shows next', async () => {
    const { s } = session();
    expect(await s.runForm(loginPage({ submitThrows: true }).page)).toBe('success');
  });

  it('rule 2: not this router, or the page changed before the fill => nothing is sent', async () => {
    for (const url of ['https://192.168.1.1/', 'about:blank', 'https://evil.example/']) {
      const { s } = session();
      const { page, scripts } = loginPage({ url });
      expect(await s.runForm(page)).toBe('none');
      expect(scripts).toEqual([]);
      expect(s.attempted).toBe(false);
    }
    const { s } = session();
    const { page } = loginPage({ verdict: 'origin' });
    expect(await s.runForm(page)).toBe('skipped');
    expect(s.signedIn).toBe(false);
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('a page that is not a known login form does not consume the attempt', async () => {
    const { s } = session();
    const page: LoginPage = {
      url: () => 'https://192.168.1.250/',
      evaluate: async () => 'dom',
      call: async () => 'dom',
      nextNavigation: async () => null,
    };
    expect(await s.runForm(page)).toBe('none');
    expect(s.attempted).toBe(false);
  });

  it('rule 5: ask first; deny sends nothing and is not counted as a failure', async () => {
    const { s, world } = session({ ask: true, answer: 'deny' });
    const { page, submits } = loginPage();
    expect(await s.runForm(page)).toBe('declined');
    expect(world.asked).toEqual([{ reason: 'ask' }]);
    expect(submits()).toBe(0);
    expect(world.pins).toEqual([]);
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('after a failed sign-in the next open asks, even with "ask" off', async () => {
    store.setSignInFailed(routerId, true);
    const { s, world } = session();
    expect(await s.runForm(loginPage().page)).toBe('success');
    expect(world.asked).toEqual([{ reason: 'ask' }]);
    expect(store.get(routerId)!.lastSignInFailed).toBe(false);
  });

  it('rule 1: certificate changed => prompt; deny keeps the binding, allow does not re-bind, allow-and-update does', async () => {
    store.setBinding(routerId, BOUND);
    for (const [answer, outcome, cert, submitted] of [
      ['deny', 'declined', CERT, 0],
      ['allow', 'success', CERT, 1],
      ['allow-and-update', 'success', NEW_CERT, 1],
    ] as const) {
      const { s, world } = session({ cert: NEW_CERT, answer });
      const { page, submits } = loginPage();
      expect(await s.runForm(page), answer).toBe(outcome);
      expect(world.asked).toEqual([{ reason: 'cert-changed' }]);
      expect(submits()).toBe(submitted);
      expect(store.get(routerId)!.binding!.certSha256).toBe(cert);
    }
  });

  it('the certificate changing again while the question is open cancels the sign-in', async () => {
    store.setBinding(routerId, BOUND);
    const certs = [NEW_CERT, 'e'.repeat(64)];
    const { s } = session({ ask: true }, { certSha256: () => certs.shift() });
    const { page, submits } = loginPage();
    expect(await s.runForm(page)).toBe('skipped');
    expect(submits()).toBe(0);
  });

  it('cancel (the tab moved on) stops everything and stays silent', async () => {
    const { s, world } = session();
    s.cancel();
    const { page, submits } = loginPage();
    expect(await s.runForm(page)).toBe('none');
    expect(submits()).toBe(0);
    expect(world.results).toEqual([]);
  });

  it('credentials reach the page only as call arguments, never inside script source', async () => {
    store.save({ id: routerId, name: 'Home', ip: '192.168.1.250', icon: 'a', rememberSignIn: true, user: 'zz-user', password: 'zz-secret' });
    const { s } = session();
    const { page, scripts, calls } = loginPage();
    expect(await s.runForm(page)).toBe('success');
    expect(calls).toEqual([{ declaration: hg531.submitFunction, args: ['https://192.168.1.250', 'zz-user', 'zz-secret'] }]);
    expect(JSON.stringify([scripts, calls.map((c) => c.declaration)])).not.toMatch(/zz-user|zz-secret/);
  });

  // ------------------------------------------------ looking for the form (apps render it after load)

  /** A page whose probe answers are scripted; the last one repeats. */
  function probed(verdicts: string[], opts: { password?: boolean; urls?: string[] } = {}) {
    let url = opts.urls?.[0] ?? 'https://192.168.1.250/';
    let probes = 0;
    let submits = 0;
    const model: SignInModel = { id: 'fake', probeScript: () => 'PROBE', submitFunction: 'function () {}', loginFormShownScript: 'SHOWN' };
    const page: LoginPage = {
      url: () => url,
      async evaluate(script) {
        if (script === 'SHOWN') return false;
        if (script !== 'PROBE') return opts.password ?? false;
        url = opts.urls?.[Math.min(probes, (opts.urls?.length ?? 1) - 1)] ?? url;
        return verdicts[Math.min(probes++, verdicts.length - 1)];
      },
      call: async () => (submits++, 'ok'),
      nextNavigation: async () => ({ url: `${new URL(url).origin}/x`, httpStatus: 200 }),
    };
    let first = true;
    page.nextNavigation = async () => (first ? ((first = false), { url: `${new URL(url).origin}/x`, httpStatus: 200 }) : null);
    return { page, model, probes: () => probes, submits: () => submits };
  }

  it('keeps probing until the app has rendered its form', async () => {
    const p = probed(['dom', 'wait', 'wait', 'ok']);
    const { s } = session({}, { models: [p.model] });
    expect(await s.runForm(p.page)).toBe('success');
    expect(p.probes()).toBe(4);
    expect(p.submits()).toBe(1);
  });

  it('an app that is still starting gets longer than the normal window, but not forever', async () => {
    const slow = probed([...Array(12).fill('wait'), 'ok']);
    const a = session({}, { models: [slow.model], probeIntervalMs: 5, detectWindowMs: 10, detectMaxMs: 3000 });
    expect(await a.s.runForm(slow.page)).toBe('success');

    const never = probed(['wait']);
    const b = session({}, { models: [never.model] });
    const started = Date.now();
    expect(await b.s.runForm(never.page)).toBe('none');
    expect(Date.now() - started).toBeLessThan(2000);
    expect(never.submits()).toBe(0);
    expect(b.s.attempted).toBe(false);
  });

  it('follows the app from http to https and fills only there', async () => {
    store.setSignInFailed(routerId, false);
    const p = probed(['wait', 'wait', 'ok'], { urls: ['http://192.168.1.250/', 'https://192.168.1.250/login', 'https://192.168.1.250/login'] });
    const { s, world } = session({}, { models: [p.model] });
    expect(await s.runForm(p.page)).toBe('success');
    expect(world.pins).toEqual([`192.168.1.250:443:${CERT}`]);
    expect(store.get(routerId)!.binding).toMatchObject({ scheme: 'https', port: 443 });
  });

  it('an app recognised before the move to https keeps its longer deadline while the new page loads', async () => {
    const p = probed(['wait', ...Array(12).fill('dom'), 'ok'], { urls: ['http://192.168.1.250/', 'https://192.168.1.250/login'] });
    const { s } = session({}, { models: [p.model], detectWindowMs: 10, detectMaxMs: 3000 });
    expect(await s.runForm(p.page)).toBe('success');
  });

  it('searches once per open and stops when the tab moves on', async () => {
    const p = probed(['wait']);
    const { s, world } = session({}, { models: [p.model], detectMaxMs: 5000 });
    const run = s.runForm(p.page);
    expect(await s.runForm(p.page)).toBe('none');
    setTimeout(() => s.cancel(), 30);
    const started = Date.now();
    expect(await run).toBe('none');
    expect(Date.now() - started).toBeLessThan(1000);
    expect(p.submits()).toBe(0);
    expect(world.unsupported).toBe(0);
  });

  it('reports an unsupported login page once: saved sign-in, no model, and a password box', async () => {
    const p = probed(['dom'], { password: true });
    const { s, world } = session({}, { models: [p.model] });
    expect(await s.runForm(p.page)).toBe('none');
    expect(await s.runForm(p.page)).toBe('none');
    expect(world.unsupported).toBe(1);
    expect(p.submits()).toBe(0);
    expect(s.attempted).toBe(false);
  });

  it('says nothing without a password box, when already signed in, or after an HTTP 401 answer', async () => {
    const plain = probed(['dom'], { password: false });
    const a = session({}, { models: [plain.model] });
    await a.s.runForm(plain.page);
    expect(a.world.unsupported).toBe(0);

    const inside = probed(['signed-in'], { password: true }); // a settings page full of password boxes
    const b = session({}, { models: [inside.model] });
    expect(await b.s.runForm(inside.page)).toBe('none');
    expect(inside.probes()).toBe(1);
    expect(b.world.unsupported).toBe(0);

    const afterAuth = probed(['dom'], { password: true });
    const c = session({}, { models: [afterAuth.model] });
    await c.s.answerAuth('https://192.168.1.250/', { isProxy: false, host: '192.168.1.250', port: 443 });
    await c.s.runForm(afterAuth.page);
    expect(c.world.unsupported).toBe(0);
    c.s.cancel();
  });

  // ------------------------------------------------ single-page apps: judged in place

  /** No navigation at all: the page's own state changes after the submit. */
  function spa(states: string[], opts: { navigations?: (PageNavigation | null)[] } = {}) {
    let polls = 0;
    const navigations = [...(opts.navigations ?? [])];
    const model: SignInModel = {
      id: 'fake-spa',
      probeScript: () => 'PROBE',
      submitFunction: 'function () {}',
      loginFormShownScript: 'SHOWN',
      verifyStateScript: () => 'STATE',
    };
    const page: LoginPage = {
      url: () => 'https://192.168.1.250/login',
      evaluate: async (script) => (script === 'PROBE' ? 'ok' : states[Math.min(polls++, states.length - 1)]),
      call: async () => 'ok',
      nextNavigation: () => (navigations.length ? Promise.resolve(navigations.shift()!) : new Promise(() => {})),
    };
    return { page, model, polls: () => polls };
  }

  it('an in-place login with no navigation event is verified from the page state', async () => {
    const p = spa(['login-form', 'login-form', 'pending', 'logged-in']);
    const { s } = session({}, { models: [p.model], verifyTimeoutMs: 2000 });
    expect(await s.runForm(p.page)).toBe('success');
    expect(store.get(routerId)).toMatchObject({ lastSignInFailed: false, binding: BOUND });
  });

  it('the invalid-password message fails at once, long before the timeout', async () => {
    const p = spa(['login-form', 'failed', 'logged-in']);
    const { s } = session({}, { models: [p.model], verifyTimeoutMs: 20_000 });
    const started = Date.now();
    expect(await s.runForm(p.page)).toBe('failed');
    expect(Date.now() - started).toBeLessThan(3000);
    expect(p.polls()).toBe(2);
    expect(store.get(routerId)!.lastSignInFailed).toBe(true);
  });

  it('"busy" (one admin session at a time, another open): no failure, nothing paused, a notice', async () => {
    const p = spa(['login-form', 'busy']);
    let busy = 0;
    const { s } = session({}, { models: [p.model], verifyTimeoutMs: 20_000, onBusy: () => busy++ });
    expect(await s.runForm(p.page)).toBe('skipped');
    expect(busy).toBe(1);
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('"logged-in" must hold: a bounce back to the form, a stuck form or a bad navigation are failures', async () => {
    for (const [states, navigations] of [
      [['logged-in', 'login-form'], []],
      [['login-form'], []],
      [['pending'], []],
      [['logged-in'], [{ url: 'https://192.168.1.99/', httpStatus: 200 }]],
      [['logged-in'], [{ url: 'https://192.168.1.250/', httpStatus: 599 }]],
    ] as [string[], PageNavigation[]][]) {
      store.setSignInFailed(routerId, false);
      const p = spa(states, { navigations });
      const { s } = session({}, { models: [p.model], settleMs: 40, verifyTimeoutMs: 200 });
      expect(await s.runForm(p.page), JSON.stringify([states, navigations])).toBe('failed');
    }
  });

  it('plain http: another MAC asks (flagged unencrypted); a MAC that changes while asking sends nothing', async () => {
    const url = 'http://192.168.1.250/';
    const bound = { ip: '192.168.1.250', scheme: 'http' as const, port: 80, network: NET, mac: MAC };
    const page = () => loginPage({ url, after: [{ url: `${url}index.asp`, httpStatus: 200 }] });

    store.setBinding(routerId, bound);
    const same = session({}, { mac: async () => MAC });
    expect(await same.s.runForm(page().page)).toBe('success');
    expect(same.world.asked).toEqual([]);

    const asked: unknown[] = [];
    const other = session({}, { mac: async () => OTHER_MAC, confirm: async (r) => (asked.push(r), 'deny') });
    const denied = page();
    expect(await other.s.runForm(denied.page)).toBe('declined');
    expect(denied.submits()).toBe(0);
    expect(asked).toEqual([expect.objectContaining({ reason: 'ask', unencrypted: true })]);
    expect(store.get(routerId)!.binding!.mac).toBe(MAC);

    const unreadable = session({ answer: 'deny' });
    expect(await unreadable.s.runForm(page().page)).toBe('declined');

    const macs = [OTHER_MAC, 'ec:3e:b3:00:00:03'];
    const moved = session({}, { mac: async () => macs.shift() });
    const p = page();
    expect(await moved.s.runForm(p.page)).toBe('skipped');
    expect(p.submits()).toBe(0);
  });

  it('plain http 401: the first use learns the MAC without a question, then a new MAC asks', async () => {
    const url = 'http://192.168.1.250/';
    const challenge = { isProxy: false, host: '192.168.1.250', port: 80 };
    const first = session({}, { mac: async () => MAC });
    expect(await first.s.answerAuth(url, challenge)).toEqual({ username: 'admin', password: 'pw' });
    expect(first.world.asked).toEqual([]);
    first.s.onResponse(url, 200);
    expect(store.get(routerId)!.binding).toMatchObject({ scheme: 'http', port: 80, mac: MAC });
    expect(store.list()[0]).toMatchObject({ unencrypted: true });

    const second = session({}, { mac: async () => MAC });
    await second.s.answerAuth(url, challenge);
    expect(second.world.asked).toEqual([]);
    second.s.cancel();

    const third = session({}, { mac: async () => OTHER_MAC });
    await third.s.answerAuth(url, challenge);
    expect(third.world.asked).toEqual([{ reason: 'ask' }]);
    third.s.cancel();
  });

  describe('rule 3: HTTP 401', () => {
    const url = 'https://192.168.1.250/';
    const challenge = { isProxy: false, host: '192.168.1.250', port: 443 };

    it('answers once for its own router and verifies through the retried response', async () => {
      const { s } = session();
      expect(await s.answerAuth(url, challenge)).toEqual({ username: 'admin', password: 'pw' });
      expect(s.signedIn).toBe(false); // not before the router accepted it
      s.onResponse('https://192.168.1.250/other.png', 200);
      expect(s.outcome).toBeUndefined();
      s.onResponse(url, 200);
      expect(s.signedIn).toBe(true);
      expect(store.get(routerId)!.binding).toEqual(BOUND);
    });

    it('never answers the proxy, another host, or a request to another host', async () => {
      const { s } = session();
      expect(await s.answerAuth(url, { ...challenge, isProxy: true })).toBeNull();
      expect(await s.answerAuth(url, { ...challenge, host: '192.168.1.1' })).toBeNull();
      expect(await s.answerAuth('https://192.168.1.1/', challenge)).toBeNull();
      expect(s.attempted).toBe(false);
    });

    it('a second challenge means the password was wrong: no second answer', async () => {
      const { s, world } = session();
      expect(await s.answerAuth(url, challenge)).not.toBeNull();
      expect(await s.answerAuth(url, challenge)).toBeNull();
      expect(await s.answerAuth(url, challenge)).toBeNull();
      expect(s.outcome).toBe('failed');
      expect(world.results).toEqual([['failed', 'the router asked again (401)']]);
    });

    it('a 401 retry or silence is a failure', async () => {
      const a = session();
      await a.s.answerAuth(url, challenge);
      a.s.onResponse(url, 401);
      expect(a.s.outcome).toBe('failed');
      store.setSignInFailed(routerId, false);
      const b = session();
      await b.s.answerAuth(url, challenge);
      expect(await b.s.done).toBe('failed');
    });

    it('asks when the certificate differs from the trusted one; deny gives no credentials', async () => {
      store.setBinding(routerId, BOUND);
      const { s, world } = session({ cert: NEW_CERT, answer: 'deny' });
      expect(await s.answerAuth(url, challenge)).toBeNull();
      expect(world.asked).toEqual([{ reason: 'cert-changed' }]);
    });

    it('does not answer over another scheme or port than the bound one', async () => {
      store.setBinding(routerId, BOUND);
      const { s } = session();
      expect(await s.answerAuth('http://192.168.1.250/', { ...challenge, port: 80 })).toBeNull();
      expect(s.outcome).toBe('skipped');
    });
  });
});

// ------------------------------------------------------------------ the ARP table

describe('reading the router MAC address', () => {
  // an Arabic Windows prints these headings in Arabic: only the entry line is read
  const table = [
    '',
    'Interface: 192.168.1.50 --- 0x1a',
    '  Internet Address      Physical Address      Type',
    '  192.168.1.1           EC-3E-B3-00-00-01     dynamic   ',
    '  192.168.1.10          aa-bb-cc-00-00-10     dynamic   ',
    '  192.168.1.255         ff-ff-ff-ff-ff-ff     static    ',
  ].join('\r\n');

  it('takes the exact address only, normalized', () => {
    expect(parseArp(table, '192.168.1.1')).toBe(MAC);
    expect(parseArp(table, '192.168.1.10')).toBe('aa:bb:cc:00:00:10');
    expect(parseArp(table, '192.168.1.2')).toBeUndefined();
    expect(parseArp(table, '192.168.1.255')).toBeUndefined(); // broadcast
    expect(parseArp('No ARP Entries Found.', '192.168.1.1')).toBeUndefined();
  });

  it('is undefined when interfaces disagree, and never runs for something that is not an IPv4', async () => {
    expect(parseArp(`${table}\r\n  192.168.1.1  ec-3e-b3-00-00-02  dynamic`, '192.168.1.1')).toBeUndefined();
    const ran: string[] = [];
    const run = async (ip: string) => (ran.push(ip), table);
    expect(await readMac('192.168.1.1', run)).toBe(MAC);
    expect(await readMac('192.168.1.1 & calc', run)).toBeUndefined();
    expect(await readMac('router.local', run)).toBeUndefined();
    expect(ran).toEqual(['192.168.1.1']);
    expect(await readMac('192.168.1.1', async () => Promise.reject(new Error('no arp')))).toBeUndefined();
  });
});
