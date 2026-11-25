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
import type { SignInAnswer } from '../../src/shared/contract.ts';

const NET = { subnet: '192.168.1.0/24', gateway: '192.168.1.1' };
const OTHER_NET = { subnet: '192.168.0.0/24', gateway: '192.168.0.1' };
const CERT = 'c'.repeat(64);
const NEW_CERT = 'd'.repeat(64);
const HTTPS = { ip: '192.168.1.250', scheme: 'https' as const, port: 443 };
const HTTP = { ip: '192.168.1.1', scheme: 'http' as const, port: 80 };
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

  it('plain http is bound to the network the password was saved on', () => {
    const http = { binding: { network: NET }, target: HTTP, certSha256: undefined };
    expect(decideSignIn(facts(http))).toEqual({ action: 'go' });
    expect(decideSignIn(facts({ ...http, network: OTHER_NET }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(facts({ ...http, network: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
    expect(decideSignIn(facts({ ...http, binding: undefined }))).toEqual({ action: 'confirm', reason: 'ask' });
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
    expect(page.run(hg531.submitScript(origin, 'admin', nasty))).toBe('ok');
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
      expect(page.run(hg531.submitScript(origin, 'admin', 'pw'))).toBe(verdict);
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
}

function session(over: Partial<World> = {}, deps: Partial<SignInDeps> = {}) {
  const world: World = { answer: 'allow', cert: CERT, ask: false, asked: [], pins: [], unpinned: 0, results: [], ...over };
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
  const page: LoginPage = {
    url: () => url,
    async evaluate(script) {
      scripts.push(script);
      if (script === hg531.loginFormShownScript) return opts.stillLogin ?? false;
      if (script.includes('u.value =')) {
        if (opts.submitThrows) throw new Error('Execution context was destroyed');
        return opts.verdict ?? 'ok';
      }
      return 'ok'; // probe
    },
    nextNavigation: async () => after.shift() ?? null,
  };
  const submits = () => scripts.filter((x) => x.includes('u.value =')).length;
  return { page, scripts, submits };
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
    const page: LoginPage = { url: () => 'https://192.168.1.250/', evaluate: async () => 'dom', nextNavigation: async () => null };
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
