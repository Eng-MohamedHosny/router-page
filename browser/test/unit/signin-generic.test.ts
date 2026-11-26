/**
 * The generic sign-in's rules without a browser: the fingerprint, what two looks at a page mean, the
 * question to put, the order it is tried in, and what each outcome stores. The page scripts run for
 * real in test/e2e/ui-signin-generic.e2e.ts.
 */
import { describe, it, expect, beforeEach, afterEach } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { canonical, compareLooks, fingerprintOf, normalizePath, readFormProbe, readLook, sameFingerprint, type FormDescription, type PageLook } from '../../src/main/signin/generic.ts';
import { genericQuestion } from '../../src/main/signin/policy.ts';
import { SignInSession, type ConfirmRequest, type LoginPage, type SignInDeps } from '../../src/main/signin/session.ts';
import type { SignInModel } from '../../src/main/signin/models/types.ts';
import { SIGN_IN_MODELS } from '../../src/main/signin/models/index.ts';
import { genericForm } from '../../src/main/signin/models/generic-form.ts';
import { RouterStore } from '../../src/main/store/router-store.ts';
import { readConfig } from '../../src/main/config.ts';
import type { SignInAnswer } from '../../src/shared/contract.ts';

const field = (name: string) => ({ name, id: name, placeholder: '', autocomplete: '' });
const FORM: FormDescription = {
  framePath: '/login.htm',
  action: '/cgi-bin/login',
  username: field('username'),
  password: field('pwd'),
  visibleInputs: 2,
  submit: { id: 'btn', text: 'Log In' },
};
const SEEN = { verdict: 'ok', chain: '0', form: FORM };
const look = (over: Partial<PageLook> = {}): PageLook => ({ loading: false, docs: { '0': 1 }, elements: 40, errors: [], passwords: [field('pwd')], ...over });
const DASHBOARD = look({ docs: { '0': 2 }, elements: 200, passwords: [] });
/** error texts in the form's frame (the top one unless said otherwise) */
const errs = (...texts: string[]) => texts.map((text) => ({ at: '0', text }));

describe('the form fingerprint', () => {
  it('drops queries, fragments and ;session parameters from paths, and keeps blank frame names', () => {
    expect(normalizePath('/login.asp?sid=8f3a&x=1#top')).toBe('/login.asp');
    expect(normalizePath('/cgi-bin/luci/;stok=abc123/admin')).toBe('/cgi-bin/luci/admin');
    expect(normalizePath('/a;jsessionid=1/b')).toBe('/a/b');
    expect(normalizePath('//login.htm')).toBe('/login.htm');
    expect(normalizePath('')).toBe('/');
    expect(normalizePath('blank:main?x')).toBe('blank:main?x');
    expect(normalizePath('blank:0.1')).toBe('blank:0.1');
  });

  it('is the same for the same form, whatever the text spacing, case or session id', () => {
    const again = { ...FORM, framePath: '/login.htm', action: '/cgi-bin/login;sid=9', submit: { id: 'btn', text: '  log   in ' } };
    expect(sameFingerprint(fingerprintOf(FORM), fingerprintOf(again))).toBe(true);
    expect(fingerprintOf(FORM).submit!.textHash).toMatch(/^[0-9a-f]{16}$/);
    expect(JSON.stringify(fingerprintOf(FORM))).not.toContain('Log In');
  });

  it('differs when the path, action, a field, the input count or the button differs', () => {
    const base = fingerprintOf(FORM);
    for (const other of [
      { framePath: '/other.htm' },
      { action: '/cgi-bin/apply' },
      { username: null },
      { username: field('user2') },
      { password: field('pwd2') },
      { password: { ...field('pwd'), autocomplete: 'current-password' } },
      { visibleInputs: 3 },
      { submit: null },
      { submit: { id: 'btn', text: 'Apply' } },
      { submit: { id: 'btn2', text: 'Log In' } },
    ]) {
      expect(sameFingerprint(base, fingerprintOf({ ...FORM, ...other })), JSON.stringify(other)).toBe(false);
    }
    expect(sameFingerprint(base, { frame: '/login.htm' } as never)).toBe(false); // a hand-edited file
  });

  it('is compared as stored: key order does not matter', () => {
    const base = fingerprintOf(FORM);
    expect(sameFingerprint(base, JSON.parse(canonical(base)))).toBe(true);
    expect(canonical({ b: 1, a: { d: null, c: 'x' } })).toBe('{"a":{"c":"x","d":null},"b":1}');
  });

  it('checks what the page answers before believing it', () => {
    expect(readFormProbe(SEEN)).toEqual(SEEN);
    expect(readFormProbe({ verdict: 'captcha' })).toEqual({ verdict: 'captcha' });
    for (const bad of [undefined, 'ok', { verdict: 'ok' }, { ...SEEN, form: { ...FORM, password: null } }, { ...SEEN, form: { ...FORM, visibleInputs: '2' } }]) {
      expect(readFormProbe(bad)).toEqual({ verdict: 'dom' });
    }
    expect(readLook(null)).toBeUndefined();
    expect(readLook(look())).toEqual(look());
  });
});

describe('what a look after the submit means', () => {
  const diff = (before: PageLook, now: PageLook, chain = '0') => compareLooks(before, now, FORM, chain);

  it('counts only error text that was not there before', () => {
    const before = look({ errors: errs('Error log', 'Error log') });
    expect(diff(before, look({ errors: errs('Error log', 'Error log') })).newError).toBe(false);
    expect(diff(before, look({ errors: errs('Error log') })).newError).toBe(false);
    expect(diff(before, look({ errors: errs('Error log', 'Error log', 'Error log') })).newError).toBe(true);
    expect(diff(before, look({ errors: errs('Wrong password') })).newError).toBe(true);
  });

  it('listens to error text only while the sign-in box is there, and only from its own frame', () => {
    const dashboard = { ...DASHBOARD, errors: errs('0 errors', 'Failed packets: 0') };
    expect(diff(look(), dashboard)).toMatchObject({ newError: false, password: false, progressed: true });
    expect(diff(look(), look({ passwords: [field('wifiKey')], errors: errs('Wrong password') })).newError).toBe(false);

    const framed = look({ docs: { '0': 1, '0.0': 2, '0.1': 3 } });
    const says = (at: string) => ({ ...framed, errors: [{ at, text: 'Wrong password' }] });
    expect(diff(framed, says('0.1'), '0.1').newError).toBe(true);
    expect(diff(framed, says('0.0'), '0.1').newError).toBe(false);
    expect(diff(framed, says('0'), '0.1').newError).toBe(false);
  });

  it('calls a smaller page with new error text and no box an error page', () => {
    const gone = { docs: { '0': 2 }, passwords: [] };
    const invalid = errs('Invalid password');
    expect(diff(look(), look({ ...gone, elements: 4, errors: invalid })).errorPage).toBe(true);
    expect(diff(look(), look({ ...gone, elements: 4 })).errorPage).toBe(false); // no error text
    expect(diff(look(), look({ ...gone, elements: 40, errors: invalid })).errorPage).toBe(false); // not smaller
    expect(diff(look({ errors: invalid }), look({ ...gone, elements: 4, errors: invalid })).errorPage).toBe(false); // not new
    expect(diff(look(), look({ elements: 4, errors: invalid })).errorPage).toBe(false); // the box is still there
  });

  it('looks for the sign-in box itself: another password box on the dashboard is not it', () => {
    expect(diff(look(), look()).password).toBe(true);
    expect(diff(look(), look({ passwords: [field('wifiKey')] })).password).toBe(false);
  });

  it('knows a child frame reload from no change at all', () => {
    const framed = look({ docs: { '0': 1, '0.1': 5 } });
    expect(diff(framed, framed, '0.1')).toMatchObject({ formReloaded: false, progressed: false });
    expect(diff(framed, look({ docs: { '0': 1, '0.1': 9 } }), '0.1')).toMatchObject({ formReloaded: true, progressed: true });
    // another frame (a banner, a clock) reloading is not the form coming back
    expect(diff(framed, look({ docs: { '0': 1, '0.1': 5, '0.0': 3 } }), '0.1')).toMatchObject({ formReloaded: false, progressed: true });
  });

  it('calls only a big difference "changed" when nothing was reloaded', () => {
    expect(diff(look(), look({ elements: 37 })).progressed).toBe(false); // a spinner replaced the form
    expect(diff(look(), look({ elements: 55 })).progressed).toBe(true);
    expect(diff(look({ elements: 400 }), look({ elements: 440 })).progressed).toBe(false);
  });
});

describe('policy', () => {
  it('asks before the first generic sign-in and when the form is not the remembered one', () => {
    const now = fingerprintOf(FORM);
    expect(genericQuestion(undefined, now)).toBe('generic-first-use');
    expect(genericQuestion(now, now)).toBeUndefined();
    expect(genericQuestion(fingerprintOf({ ...FORM, framePath: '/x' }), now)).toBe('generic-form-changed');
  });

  it('tries the generic model last', () => {
    expect(SIGN_IN_MODELS.at(-1)).toBe(genericForm);
    expect(SIGN_IN_MODELS.filter((m) => m.generic)).toHaveLength(1);
  });

  it('can be forced from the environment (the app ignores it when packaged)', () => {
    expect(readConfig({}).forceGenericSignIn).toBe(false);
    expect(readConfig({ ROUTERPAGE_SIGNIN_FORCE_GENERIC: '1' }).forceGenericSignIn).toBe(true);
  });

  it('keeps every script free of credentials and bound to the origin', () => {
    const origin = 'https://192.168.1.1';
    for (const script of [genericForm.probeScript(origin), genericForm.observeScript!(origin)]) {
      expect(script).toContain(JSON.stringify(origin));
      expect(() => new Function(`return ${script}`)).not.toThrow();
    }
    expect(() => new Function(`return ${genericForm.submitFunction}`)).not.toThrow();
  });
});

// ------------------------------------------------------------------ the session

const CERT = 'c'.repeat(64);
const NET = { subnet: '192.168.1.0/24', gateway: '192.168.1.1' };

let dir: string;
let store: RouterStore;
let routerId: string;
const draft = (over: object = {}) => ({ name: 'Home', ip: '192.168.1.1', icon: 'a', rememberSignIn: true, user: 'admin', password: 'pw', ...over });
beforeEach(() => {
  dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-generic-'));
  store = new RouterStore({
    file: path.join(dir, 'routers.json'),
    secrets: { isEncryptionAvailable: () => true, encryptString: (s) => Buffer.from(s), decryptString: (b) => b.toString() },
    testMode: false,
    icons: () => new Set(),
    currentNetwork: () => NET,
  });
  routerId = (store.save(draft()) as { router: { id: string } }).router.id;
});
afterEach(() => fs.rmSync(dir, { recursive: true, force: true }));

function session(deps: Partial<SignInDeps> = {}, answer: SignInAnswer = 'allow') {
  const asked: ConfirmRequest[] = [];
  const seen = { captcha: 0, unsupported: 0 };
  const s = new SignInSession(
    { id: routerId, name: 'Home', ip: '192.168.1.1', user: 'admin' },
    {
      store,
      askBeforeSavedSignIn: () => false,
      certSha256: () => CERT,
      network: async () => NET,
      confirm: async (r) => (asked.push(r), answer),
      pin: () => () => {},
      verifyTimeoutMs: 300,
      settleMs: 30,
      stillThereMs: 100,
      probeIntervalMs: 5,
      detectWindowMs: 40,
      detectMaxMs: 400,
      genericGapMs: 15,
      onCaptcha: () => seen.captcha++,
      onUnsupported: () => seen.unsupported++,
      ...deps,
    },
  );
  return { s, asked, seen };
}

const MODEL: SignInModel = {
  id: 'generic-form',
  generic: true,
  probeScript: () => 'PROBE',
  observeScript: () => 'LOOK',
  submitFunction: 'function () {}',
  loginFormShownScript: 'false',
};

/** `probes` are answered in turn (the last repeats); `after` are the looks after the submit. */
function page(opts: { probes?: unknown[]; after?: PageLook[]; verdict?: string } = {}) {
  const probes = opts.probes ?? [SEEN];
  const after = opts.after ?? [DASHBOARD];
  let probed = 0;
  let looked = 0;
  const probeTimes: number[] = [];
  const calls: (readonly string[])[] = [];
  const p: LoginPage = {
    url: () => 'https://192.168.1.1/',
    async evaluate(script) {
      if (script === 'PROBE') {
        probeTimes.push(Date.now());
        return probes[Math.min(probed++, probes.length - 1)];
      }
      if (script !== 'LOOK') return true; // "is there a password box?"
      return calls.length ? after[Math.min(looked++, after.length - 1)] : look();
    },
    async call(_declaration, args) {
      calls.push(args);
      return opts.verdict ?? 'ok';
    },
    nextNavigation: async () => {
      throw new Error('generic never waits for a main-frame navigation');
    },
  };
  return { page: p, calls, probes: () => probed, probeTimes };
}

const run = (p: ReturnType<typeof page>, deps: Partial<SignInDeps> = {}, answer?: SignInAnswer) => {
  const w = session({ models: [MODEL], ...deps }, answer);
  return { ...w, outcome: w.s.runForm(p.page) };
};

describe('the generic sign-in session', () => {
  it('needs the same form on two looks a gap apart', async () => {
    const other = { ...SEEN, form: { ...FORM, visibleInputs: 3 } };
    const p = page({ probes: [SEEN, other, SEEN, SEEN] });
    expect(await run(p).outcome).toBe('success');
    expect(p.probes()).toBe(4);
    expect(p.probeTimes[3]! - p.probeTimes[2]!).toBeGreaterThanOrEqual(14);
  });

  it('gives up on a form that never holds still, without using the attempt', async () => {
    let n = 0;
    const p = page();
    p.page.evaluate = async (script) => (script === 'PROBE' ? { ...SEEN, form: { ...FORM, visibleInputs: n++ } } : false);
    const w = run(p);
    expect(await w.outcome).toBe('none');
    expect(w.s.attempted).toBe(false);
  });

  it('is skipped on every look where a model of its own says "wait"', async () => {
    const answers = ['wait', 'wait', 'wait', 'ok'];
    let own = 0;
    let generic = 0;
    const specific: SignInModel = { id: 'app', probeScript: () => 'APP', submitFunction: 'function () {}', loginFormShownScript: 'SHOWN' };
    const p = page();
    const evaluate = p.page.evaluate;
    p.page.evaluate = async (script) => {
      if (script === 'APP') return answers[Math.min(own++, 3)];
      if (script === 'PROBE') generic++;
      if (script === 'SHOWN') return false;
      return evaluate(script);
    };
    let navigated = false;
    p.page.nextNavigation = async () => (navigated ? null : ((navigated = true), { url: 'https://192.168.1.1/x', httpStatus: 200 }));
    const w = session({ models: [specific, MODEL] });
    expect(await w.s.runForm(p.page)).toBe('success');
    expect(generic).toBe(0);
    expect(p.calls[0]).toHaveLength(3); // the app's own submit function, not the generic one
    expect(w.asked).toEqual([]);
  });

  it('asks before the first use, with the path; remembers the form only after success; then is silent', async () => {
    const p = page();
    const w = run(p);
    expect(await w.outcome).toBe('success');
    expect(w.asked.map((r) => [r.reason, r.path, r.user])).toEqual([['generic-first-use', '/login.htm', 'admin']]);
    expect(store.get(routerId)!.genericForm).toEqual(fingerprintOf(FORM));
    expect(p.calls).toEqual([['https://192.168.1.1', 'admin', 'pw', canonical(FORM)]]);

    const again = run(page());
    expect(await again.outcome).toBe('success');
    expect(again.asked).toEqual([]);
  });

  it('asks "generic-form-changed" for another form; "deny" sends nothing and keeps the old one', async () => {
    await run(page()).outcome;
    const changed = page({ probes: [{ ...SEEN, form: { ...FORM, framePath: '/new.htm' } }] });
    const w = run(changed, {}, 'deny');
    expect(await w.outcome).toBe('declined');
    expect(w.asked.map((r) => [r.reason, r.path])).toEqual([['generic-form-changed', '/new.htm']]);
    expect(changed.calls).toEqual([]);
    expect(store.get(routerId)!.genericForm).toEqual(fingerprintOf(FORM));
  });

  it('puts the certificate question first, then the form question', async () => {
    store.setBinding(routerId, { ip: '192.168.1.1', scheme: 'https', port: 443, certSha256: 'd'.repeat(64) });
    const w = run(page(), {}, 'allow-and-update');
    expect(await w.outcome).toBe('success');
    expect(w.asked.map((r) => r.reason)).toEqual(['cert-changed', 'generic-first-use']);
    expect(store.get(routerId)!.binding!.certSha256).toBe(CERT);
  });

  it('"failed": a new error, the box back after a reload, or never leaving; pauses until re-confirmed', async () => {
    for (const after of [
      [look({ errors: errs('Wrong password') })],
      [look({ docs: { '0': 7 } })],
      [look()],
    ]) {
      store.save(draft({ id: routerId, password: 'pw2' }));
      const w = run(page({ after }), { verifyTimeoutMs: 2000 });
      expect(await w.outcome, JSON.stringify(after)).toBe('failed');
      expect(store.get(routerId)).toMatchObject({ lastSignInFailed: true });
      expect(store.get(routerId)!.genericForm).toBeUndefined();
    }
    // the next open sends nothing without a new "yes"
    const p = page();
    const next = run(p, {}, 'deny');
    expect(await next.outcome).toBe('declined');
    expect(p.calls).toEqual([]);
    // even with the form remembered
    store.setGenericForm(routerId, fingerprintOf(FORM));
    const again = run(page(), {}, 'deny');
    expect(await again.outcome).toBe('declined');
    expect(again.asked.map((r) => r.reason)).toEqual(['ask']);
    // typing the password again clears the pause (and the remembered form)
    store.save(draft({ id: routerId, password: 'pw3' }));
    expect(store.get(routerId)!.lastSignInFailed).toBeUndefined();
    expect(store.get(routerId)!.genericForm).toBeUndefined();
  });

  it('"uncertain": not signed in, nothing remembered, not paused, and the next open asks again', async () => {
    store.setGenericForm(routerId, fingerprintOf(FORM));
    for (const after of [[look({ elements: 36, passwords: [] })], [look({ loading: true })]]) {
      const results: string[] = [];
      const w = run(page({ after }), { onResult: (o) => results.push(o) });
      expect(await w.outcome).toBe('uncertain');
      expect(w.s.signedIn).toBe(false);
      expect(results).toEqual(['uncertain']);
      expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
      expect(store.get(routerId)!.genericForm).toBeUndefined();
      expect(store.get(routerId)!.binding?.certSha256).toBeUndefined();
    }
    const next = run(page(), {}, 'deny');
    await next.outcome;
    expect(next.asked.map((r) => r.reason)).toEqual(['generic-first-use']);
  });

  it('a status page with error counters is a success', async () => {
    const w = run(page({ after: [{ ...DASHBOARD, errors: errs('0 errors', 'Failed packets: 0') }] }), { verifyTimeoutMs: 2000 });
    expect(await w.outcome).toBe('success');
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('a smaller error page without the box is "uncertain", at once and with nothing remembered', async () => {
    const after = [look({ docs: { '0': 2 }, elements: 4, passwords: [], errors: errs('Invalid password') })];
    const w = run(page({ after }), { verifyTimeoutMs: 20_000 });
    expect(await w.outcome).toBe('uncertain');
    expect(store.get(routerId)!.genericForm).toBeUndefined();
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('success must hold: the box coming back in time is not success', async () => {
    const w = run(page({ after: [DASHBOARD, look({ docs: { '0': 3 } })] }), { verifyTimeoutMs: 2000 });
    expect(await w.outcome).toBe('failed');
  });

  it('a page that changed before the fill sends nothing', async () => {
    const w = run(page({ verdict: 'dom' }));
    expect(await w.outcome).toBe('skipped');
    expect(store.get(routerId)!.lastSignInFailed).toBeFalsy();
  });

  it('a captcha is reported once and uses no attempt', async () => {
    const p = page({ probes: [{ verdict: 'captcha' }] });
    const w = run(p);
    expect(await w.outcome).toBe('none');
    expect(await w.s.runForm(p.page)).toBe('none');
    expect(w.seen).toEqual({ captcha: 1, unsupported: 0 });
    expect(w.s.attempted).toBe(false);
    expect(p.calls).toEqual([]);
  });

  it('password only: an empty user name is saved, filled as empty; other models are not used without one', async () => {
    expect(store.save(draft({ id: routerId, user: '' }))).toMatchObject({ ok: true, router: { creds: true, user: '' } });
    expect(store.save({ ...draft({ user: undefined }), name: 'No user field', ip: '192.168.1.9' })).toMatchObject({ ok: true, router: { user: '' } });
    const p = page();
    expect(await run(p).outcome).toBe('success');
    expect(p.calls[0]!.slice(1, 3)).toEqual(['', 'pw']);

    const specific: SignInModel = { id: 'hg', probeScript: () => 'HG', submitFunction: 'function () {}', loginFormShownScript: 'SHOWN' };
    const other = page();
    other.page.evaluate = async () => 'ok';
    const w = session({ models: [specific] });
    expect(await w.s.runForm(other.page)).toBe('skipped');
    expect(other.calls).toEqual([]);
  });

  it('the remembered form survives a rename, not a new password or another account', () => {
    store.setGenericForm(routerId, fingerprintOf(FORM));
    store.save(draft({ id: routerId, name: 'Renamed', password: undefined }));
    expect(store.get(routerId)!.genericForm).toEqual(fingerprintOf(FORM));
    store.save(draft({ id: routerId, user: 'user', password: undefined }));
    expect(store.get(routerId)!.genericForm).toBeUndefined();
    expect(JSON.stringify(store.list())).not.toContain('genericForm');
  });
});
