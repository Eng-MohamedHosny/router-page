/**
 * Auto sign-in for ONE open action of one saved router (a new open = a new session).
 *
 *  - at most one attempt per session: a form submit or one HTTP auth answer, never a retry, never on
 *    reload (the HG531 locks the account after about three bad attempts);
 *  - the decision (TOFU binding, cert change, ask) is signin/policy.ts;
 *  - `signedIn` becomes true only after success was VERIFIED;
 *  - a login form is looked for by bounded polling (single-page apps render it after load);
 *  - a page with a password box that no model knows is reported once (onUnsupported);
 *  - the generic model runs last, must see the same form twice, asks before a form it has not signed
 *    in with, and may end 'uncertain' (nothing is remembered, the next open asks again).
 *
 * No Electron imports: the page is reached through `LoginPage`, so every rule is unit-testable.
 */
import type { SignInAnswer } from '../../shared/contract';
import type { RouterStore } from '../store/router-store';
import { canonical, compareLooks, fingerprintOf, readFormProbe, readLook, type FormFingerprint, type FormProbe, type LookDiff, type PageLook } from './generic';
import { bindingAfterSuccess, decideSignIn, genericQuestion, type NetworkId, type Scheme, type SignInFacts, type SignInTarget } from './policy';
import { SIGN_IN_MODELS, type SignInModel } from './models';

export interface PageNavigation {
  url: string;
  httpStatus: number;
}

/** The router page's main frame, as the form login needs it. */
export interface LoginPage {
  url(): string;
  /** one-shot Runtime.evaluate in the main frame; never given a script that contains a credential */
  evaluate(script: string): Promise<unknown>;
  /** calls a constant `function (...)` in the main frame, passing the values as arguments */
  call(functionDeclaration: string, args: readonly string[]): Promise<unknown>;
  /**
   * Resolves with the next finished main-frame navigation, or null after `timeoutMs`. Must start
   * listening immediately (it is armed BEFORE the submit).
   */
  nextNavigation(timeoutMs: number): Promise<PageNavigation | null>;
}

/** 'uncertain' = sent, and the page showed neither success nor failure in time */
export type SignInOutcome = 'success' | 'failed' | 'uncertain' | 'declined' | 'skipped';

export interface ConfirmRequest {
  routerId: string;
  name: string;
  ip: string;
  user: string;
  reason: 'ask' | 'cert-changed' | 'generic-first-use' | 'generic-form-changed';
  /** generic reasons only: the path of the page that holds the form */
  path?: string;
  /** the password would travel over plain http */
  unencrypted?: boolean;
}

export interface SignInDeps {
  store: RouterStore;
  askBeforeSavedSignIn: () => boolean;
  /** SHA-256 of the certificate the proxy saw upstream for (ip, port) */
  certSha256: (ip: string, port: number) => string | undefined;
  network: () => Promise<NetworkId | undefined>;
  /** the router's MAC address from the OS neighbour table: the identity of a plain-http router */
  mac?: (ip: string) => Promise<string | undefined>;
  confirm: (r: ConfirmRequest) => Promise<SignInAnswer>;
  /** refuse any upstream connection to (ip, port) with another certificate; returns the unpin */
  pin: (ip: string, port: number, sha: string) => () => void;
  /** final, user-visible result ('declined' is silent) */
  onResult?: (outcome: SignInOutcome, why?: string) => void;
  log?: (m: string) => void;
  models?: readonly SignInModel[];
  /** how long to wait for the post-login page / non-401 answer */
  verifyTimeoutMs?: number;
  /** quiet time after the post-login page before judging it (login pages often bounce) */
  settleMs?: number;
  /** a password box is on the page and nothing here can fill it (at most once per open) */
  onUnsupported?: () => void;
  /** the login form also asks for a code (at most once per open; no attempt is used) */
  onCaptcha?: () => void;
  /** the router allows one session and another one is open: not a wrong password */
  onBusy?: () => void;
  /** generic: how far apart the two looks that must agree are */
  genericGapMs?: number;
  /** generic: how long the password box may stay, with no reload, before the sign-in counts as failed */
  stillThereMs?: number;
  /** how often the page is probed */
  probeIntervalMs?: number;
  /** how long one page may take to show a known login form */
  detectWindowMs?: number;
  /** the overall limit, for an app that is recognised but still starting (or moving to https) */
  detectMaxMs?: number;
}

export interface AuthChallenge {
  isProxy: boolean;
  host: string;
  port: number;
}

interface Authorized {
  facts: SignInFacts;
  answer?: 'allow' | 'allow-and-update';
  unpin: () => void;
}

type GenericFound = Extract<FormProbe, { verdict: 'ok' }>;

interface Found {
  model: SignInModel;
  url: URL;
  generic?: GenericFound;
}

export const FAILED_TEXT = 'Saved sign-in failed — sign in manually';
export const UNSUPPORTED_TEXT = 'Auto sign-in isn’t supported for this router yet';
export const UNCERTAIN_TEXT = "Couldn't confirm sign-in — check the page";
export const CAPTCHA_TEXT = 'This router asks for a code — sign in manually';
export const BUSY_TEXT = 'Signed in elsewhere — sign out there or wait';

/** main frame only; hidden password boxes (settings pages keep some) do not count */
const hasPasswordBox = (origin: string) => `(function () {
  if (window.top !== window || window.location.origin !== ${JSON.stringify(origin)}) return false;
  return Array.prototype.some.call(document.querySelectorAll('input[type="password"]'), function (el) { return el.getClientRects().length > 0; });
})()`;

const sleep = (ms: number) => new Promise<void>((r) => setTimeout(r, ms));

const portOf = (u: URL) => Number(u.port || (u.protocol === 'https:' ? 443 : 80));

export class SignInSession {
  /** the one attempt of this open action has been claimed */
  private used = false;
  /** the page was already searched for a login form (once per open) */
  private searched = false;
  private cancelled = false;
  private pending401: { url: string; auth: Authorized; timer?: ReturnType<typeof setTimeout> } | undefined;
  private result: SignInOutcome | undefined;
  private resolveDone!: (o: SignInOutcome) => void;
  /** resolves when the attempt (if any is ever made) has a final outcome */
  readonly done: Promise<SignInOutcome>;

  constructor(
    readonly router: { id: string; name: string; ip: string; user: string },
    private readonly deps: SignInDeps,
  ) {
    this.done = new Promise((r) => (this.resolveDone = r));
  }

  get attempted(): boolean {
    return this.used;
  }

  get outcome(): SignInOutcome | undefined {
    return this.result;
  }

  get signedIn(): boolean {
    return this.result === 'success';
  }

  /** The tab moved on: no further attempt, release pins. */
  cancel(): void {
    this.cancelled = true;
    this.used = true;
    if (this.pending401) {
      clearTimeout(this.pending401.timer);
      this.pending401.auth.unpin();
      this.pending401 = undefined;
    }
  }

  private finish(outcome: SignInOutcome, why?: string): SignInOutcome {
    if (this.result) return this.result;
    this.result = outcome;
    this.deps.log?.(`sign-in ${this.router.id}: ${outcome}${why ? ` (${why})` : ''}`);
    if (!this.cancelled) this.deps.onResult?.(outcome, why);
    this.resolveDone(outcome);
    return outcome;
  }

  /** policy + confirmation + certificate pin. Undefined = no attempt (the outcome is already set). */
  private async authorize(target: SignInTarget, form?: FormFingerprint): Promise<Authorized | undefined> {
    const record = this.deps.store.get(this.router.id);
    if (!record?.secret) {
      this.finish('skipped', 'no saved sign-in');
      return undefined;
    }
    const https = target.scheme === 'https';
    const facts: SignInFacts = {
      binding: record.binding,
      target,
      certSha256: https ? this.deps.certSha256(target.ip, target.port) : undefined,
      network: await this.deps.network(),
      mac: https ? undefined : await this.deps.mac?.(target.ip),
      askBeforeSavedSignIn: this.deps.askBeforeSavedSignIn(),
      lastSignInFailed: record.lastSignInFailed,
    };
    const decision = decideSignIn(facts);
    if (decision.action === 'skip') {
      this.finish('skipped', decision.why);
      return undefined;
    }
    // the questions to put, in order: a changed certificate first; a form not agreed to before
    // replaces the plain "sign in?"
    const generic = form ? genericQuestion(record.genericForm, form) : undefined;
    const reasons: ConfirmRequest['reason'][] = [];
    if (decision.action === 'confirm' && (decision.reason === 'cert-changed' || !generic)) reasons.push(decision.reason);
    if (generic) reasons.push(generic);
    let answer: Authorized['answer'];
    if (reasons.length) {
      for (const reason of reasons) {
        const a = await this.deps.confirm({
          routerId: record.id,
          name: record.name,
          ip: target.ip,
          user: record.user,
          reason,
          ...(form && reason === generic ? { path: form.frame } : {}),
          ...(https ? {} : { unencrypted: true }),
        });
        if (a === 'deny' || this.cancelled) {
          this.finish('declined');
          return undefined;
        }
        answer ??= a;
      }
      // the dialog may have been open for minutes: the certificate must still be the one asked about
      if (https && this.deps.certSha256(target.ip, target.port) !== facts.certSha256) {
        this.finish('skipped', 'certificate changed again');
        return undefined;
      }
      if (!https && (await this.deps.mac?.(target.ip)) !== facts.mac) {
        this.finish('skipped', 'the router changed while asking');
        return undefined;
      }
    }
    const unpin = https && facts.certSha256 ? this.deps.pin(target.ip, target.port, facts.certSha256) : () => {};
    return { facts, answer, unpin };
  }

  private succeed(auth: Authorized, form?: FormFingerprint): void {
    auth.unpin();
    const binding = bindingAfterSuccess(auth.facts, auth.answer);
    if (binding) this.deps.store.setBinding(this.router.id, binding);
    else this.deps.store.setSignInFailed(this.router.id, false);
    if (form) this.deps.store.setGenericForm(this.router.id, form);
    this.finish('success');
  }

  private fail(auth: Authorized | undefined, why: string): void {
    auth?.unpin();
    this.deps.store.setSignInFailed(this.router.id, true);
    this.finish('failed', why);
  }

  /**
   * generic only: nothing is remembered, and the next open asks before sending anything (with no
   * first-use question, an unrecognised wrong-password page must not be retried silently)
   */
  private unsure(auth: Authorized): void {
    auth.unpin();
    this.deps.store.setGenericForm(this.router.id, undefined);
    this.deps.store.setSignInFailed(this.router.id, true);
    this.finish('uncertain', 'the page showed neither success nor failure');
  }

  // ---------------------------------------------------------------- form login

  /**
   * Called after the main-frame load. Returns 'none' when no known login form of this router showed
   * up (the attempt is not consumed).
   */
  async runForm(page: LoginPage): Promise<SignInOutcome | 'none'> {
    if (this.used || this.searched) return 'none';
    this.searched = true;
    const found = await this.findForm(page);
    if (!found || this.used) return 'none';
    const { model, url, generic } = found;
    this.used = true;
    const origin = url.origin;
    this.deps.log?.(`sign-in ${this.router.id}: login form found (${model.id})`);

    // only the generic model knows what to do without a user name
    const saved = this.deps.store.get(this.router.id);
    if (!model.generic && saved?.secret && !saved.user) return this.finish('skipped', 'no username saved for this router');

    const target: SignInTarget = { ip: url.hostname, scheme: url.protocol.slice(0, -1) as Scheme, port: portOf(url) };
    const form = generic ? fingerprintOf(generic.form) : undefined;
    const auth = await this.authorize(target, form);
    if (!auth) return this.result!;

    const record = this.deps.store.get(this.router.id);
    const creds = this.deps.store.credentials(this.router.id);
    if (!record || !creds) {
      this.fail(auth, 'the saved password cannot be read');
      return this.result!;
    }
    const verifyMs = this.deps.verifyTimeoutMs ?? model.verifyTimeoutMs ?? 10_000;
    // generic: success and failure are measured against what all frames showed BEFORE the submit (a
    // frameset often navigates a child frame only, so main-frame navigations say nothing)
    const look = () => withTimeout(page.evaluate(model.observeScript!(origin)), 2000).then(readLook, () => undefined);
    const before = generic ? await look() : undefined;
    if (generic && !before) {
      auth.unpin();
      return this.finish('skipped', 'page changed (not readable)');
    }
    const navigated = generic ? Promise.resolve(null) : page.nextNavigation(verifyMs);
    const args = [origin, creds.user, creds.password, ...(generic ? [canonical(generic.form)] : [])];
    let verdict: unknown;
    try {
      verdict = await withTimeout(page.call(model.submitFunction, args), verifyMs);
    } catch {
      verdict = 'ok'; // the submit navigated and took the script's context with it: verification decides
    }
    if (verdict !== 'ok') {
      // 'origin' / 'dom' / 'disabled': NOTHING was sent
      auth.unpin();
      this.finish('skipped', `page changed (${String(verdict)})`);
      return this.result!;
    }
    if (generic) {
      const seen = await this.verifyGeneric(look, (now) => compareLooks(before!, now, generic.form, generic.chain), verifyMs);
      if (seen === 'success') this.succeed(auth, form);
      else if (seen === 'failed') this.fail(auth, 'the router did not accept the sign-in');
      else this.unsure(auth);
      return this.result!;
    }
    const ok = model.verifyStateScript
      ? await this.verifyState(page, model.verifyStateScript(origin), origin, navigated, verifyMs)
      : await this.verifyForm(page, model, origin, navigated, verifyMs);
    if (ok === 'busy') {
      // the password was not judged: nothing is paused, the next open tries again
      auth.unpin();
      this.deps.onBusy?.();
      this.finish('skipped', 'the router has another session open');
    } else if (ok) this.succeed(auth);
    else this.fail(auth, 'the router stayed on the sign-in page');
    return this.result!;
  }

  /**
   * Probes the page about every 150 ms until a model matches, for about 2.5 s. Once a model has
   * recognised its app still starting, it gets up to 20 s, across a move to another origin
   * (http -> https) too; such a move also starts the short window again. No probe carries a credential.
   *
   * The generic model is skipped while another model says 'wait', and must describe the same form on
   * two looks about 300 ms apart.
   */
  private async findForm(page: LoginPage): Promise<Found | undefined> {
    const interval = this.deps.probeIntervalMs ?? 150;
    const windowMs = this.deps.detectWindowMs ?? 2500;
    const maxMs = this.deps.detectMaxMs ?? 20_000;
    const started = Date.now();
    let since = started;
    let origin = '';
    let starting = false;
    const gapMs = this.deps.genericGapMs ?? 300;
    let candidate: { key: string; at: number } | undefined;
    while (!this.used) {
      let url: URL;
      try {
        url = new URL(page.url());
      } catch {
        return undefined;
      }
      if ((url.protocol !== 'http:' && url.protocol !== 'https:') || url.hostname !== this.router.ip) return undefined;
      if (url.origin !== origin) {
        origin = url.origin;
        since = Date.now();
        candidate = undefined;
      }
      let waiting = false;
      for (const model of this.deps.models ?? SIGN_IN_MODELS) {
        if (model.generic) {
          if (waiting) {
            candidate = undefined;
            continue;
          }
          if (candidate && Date.now() - candidate.at < gapMs) continue;
        }
        const value = await withTimeout(page.evaluate(model.probeScript(origin)), 2000).catch(() => undefined);
        if (this.used) return undefined;
        if (model.generic) {
          const seen = readFormProbe(value);
          if (seen.verdict === 'captcha') {
            this.deps.log?.(`sign-in ${this.router.id}: the login form asks for a code`);
            this.deps.onCaptcha?.();
            return undefined;
          }
          if (seen.verdict !== 'ok') {
            candidate = undefined;
            continue;
          }
          const key = `${seen.chain} ${canonical(seen.form)}`;
          if (candidate?.key === key) return { model, url, generic: seen };
          candidate = { key, at: Date.now() };
          continue;
        }
        if (value === 'ok') return { model, url };
        if (value === 'signed-in') return undefined;
        if (value === 'wait') starting = waiting = true;
      }
      const now = Date.now();
      // a form seen once gets time for its second look (but one that keeps changing not forever)
      const confirming = !!candidate && now - since < windowMs + 4 * gapMs;
      if (now - started >= maxMs || (!starting && !confirming && now - since >= windowMs)) break;
      await sleep(interval);
    }
    if (this.used) return undefined;
    const unknown = await withTimeout(page.evaluate(hasPasswordBox(origin)), 2000).catch(() => false);
    if (unknown === true && !this.used) {
      this.deps.log?.(`sign-in ${this.router.id}: no model knows this login page`);
      this.deps.onUnsupported?.();
    }
    return undefined;
  }

  /** Success = a main-frame navigation to post-login content that stays there. */
  private async verifyForm(
    page: LoginPage,
    model: SignInModel,
    origin: string,
    first: Promise<PageNavigation | null>,
    verifyMs: number,
  ): Promise<boolean> {
    let nav = await first;
    for (let hop = 0; nav && hop < 6; hop++) {
      if (nav.httpStatus >= 400 || !nav.url.startsWith(`${origin}/`)) return false;
      // generous on purpose: a failure page that bounces back to the form late must not read as success
      const further = await page.nextNavigation(Math.min(this.deps.settleMs ?? 1500, verifyMs));
      if (further) {
        nav = further;
        continue;
      }
      return (await page.evaluate(model.loginFormShownScript).catch(() => true)) === false;
    }
    return false;
  }

  /**
   * Single-page apps swap views in place, so the page itself says what happened. Polled until it
   * reports success that holds for the settle time, or failure; a navigation wakes the poll early
   * (and one to an error or another origin fails).
   */
  private async verifyState(
    page: LoginPage,
    script: string,
    origin: string,
    first: Promise<PageNavigation | null>,
    verifyMs: number,
  ): Promise<boolean | 'busy'> {
    const deadline = Date.now() + verifyMs;
    const settleMs = this.deps.settleMs ?? 1500;
    const interval = this.deps.probeIntervalMs ?? 150;
    let navigation: Promise<PageNavigation | null> | undefined = first;
    let loggedInSince: number | undefined;
    while (!this.cancelled && Date.now() < deadline) {
      const tick = sleep(interval).then(() => undefined);
      const event: PageNavigation | null | undefined = await (navigation ? Promise.race([navigation, tick]) : tick);
      if (event) {
        if (event.httpStatus >= 400 || !event.url.startsWith(`${origin}/`)) return false;
        navigation = page.nextNavigation(Math.max(1, deadline - Date.now()));
      } else if (event === null) {
        navigation = undefined;
      }
      const state = await withTimeout(page.evaluate(script), 2000).catch(() => 'pending');
      if (state === 'failed') return false;
      if (state === 'busy') return 'busy';
      if (state !== 'logged-in') {
        loggedInSince = undefined;
        continue;
      }
      loggedInSince ??= Date.now();
      if (Date.now() - loggedInSince >= settleMs) return true;
    }
    return false;
  }

  /**
   * Generic logins, judged from all same-origin frames. 'failed': the password box still there with a
   * new error text beside it, back after a reload, or never leaving. A smaller page with new error text and no
   * box is 'uncertain'. 'success': the box gone AND a new document or a
   * substantially different page, for the settle time. Anything else runs out as 'uncertain'.
   */
  private async verifyGeneric(
    look: () => Promise<PageLook | undefined>,
    diff: (now: PageLook) => LookDiff,
    verifyMs: number,
  ): Promise<'success' | 'failed' | 'uncertain'> {
    const started = Date.now();
    const settleMs = this.deps.settleMs ?? 1500;
    const stillThereMs = this.deps.stillThereMs ?? 8000;
    const interval = this.deps.probeIntervalMs ?? 150;
    let gone: number | undefined;
    let back: number | undefined;
    let doubt: number | undefined;
    while (!this.cancelled && Date.now() - started < verifyMs) {
      await sleep(interval);
      const now = await look();
      const seen = now && diff(now);
      if (seen?.newError) return 'failed';
      if (!seen || seen.loading) {
        gone = back = doubt = undefined;
        continue;
      }
      if (seen.password) {
        gone = doubt = undefined;
        if (seen.formReloaded) {
          back ??= Date.now();
          if (Date.now() - back >= settleMs) return 'failed';
        } else if (Date.now() - started >= stillThereMs) return 'failed';
        continue;
      }
      back = undefined;
      if (seen.errorPage) {
        gone = undefined;
        doubt ??= Date.now();
        if (Date.now() - doubt >= settleMs) return 'uncertain';
        continue;
      }
      doubt = undefined;
      if (!seen.progressed) {
        gone = undefined;
        continue;
      }
      gone ??= Date.now();
      if (Date.now() - gone >= settleMs) return 'success';
    }
    return 'uncertain';
  }

  // ---------------------------------------------------------------- HTTP Basic / Digest

  /** The app 'login' event of this tab's contents. Null = do not answer. */
  async answerAuth(requestUrl: string, challenge: AuthChallenge): Promise<{ username: string; password: string } | null> {
    if (challenge.isProxy || challenge.host !== this.router.ip) return null;
    let url: URL;
    try {
      url = new URL(requestUrl);
    } catch {
      return null;
    }
    if ((url.protocol !== 'http:' && url.protocol !== 'https:') || url.hostname !== this.router.ip) return null;
    if (this.used) {
      // asked again after we answered: the password was wrong. Never answer twice.
      const p = this.pending401;
      if (p && p.url === requestUrl) {
        clearTimeout(p.timer);
        this.pending401 = undefined;
        this.fail(p.auth, 'the router asked again (401)');
      }
      return null;
    }
    this.used = true;
    const target: SignInTarget = { ip: url.hostname, scheme: url.protocol.slice(0, -1) as Scheme, port: challenge.port };
    const auth = await this.authorize(target);
    if (!auth) return null;
    const creds = this.deps.store.credentials(this.router.id);
    if (!creds || this.cancelled) {
      this.fail(auth, 'the saved password cannot be read');
      return null;
    }
    this.pending401 = { url: requestUrl, auth };
    this.pending401.timer = setTimeout(() => {
      if (!this.pending401) return;
      this.pending401 = undefined;
      this.fail(auth, 'no answer after signing in');
    }, this.deps.verifyTimeoutMs ?? 10_000);
    return { username: creds.user, password: creds.password };
  }

  /** Every finished response of this tab's contents (webRequest onCompleted). */
  onResponse(url: string, status: number): void {
    const p = this.pending401;
    if (!p || url !== p.url) return;
    clearTimeout(p.timer);
    this.pending401 = undefined;
    if (status === 401 || status === 403 || status >= 500) this.fail(p.auth, `HTTP ${status} after signing in`);
    else this.succeed(p.auth);
  }

  /** True while an HTTP auth answer is waiting for its verification. */
  get verifying(): boolean {
    return !!this.pending401;
  }
}

function withTimeout<T>(p: Promise<T>, ms: number): Promise<T> {
  return new Promise((resolve, reject) => {
    const t = setTimeout(() => reject(new Error('timeout')), ms);
    p.then(
      (v) => {
        clearTimeout(t);
        resolve(v);
      },
      (e) => {
        clearTimeout(t);
        reject(e);
      },
    );
  });
}
