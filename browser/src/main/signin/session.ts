/**
 * Auto sign-in for ONE open action of one saved router (a new open = a new session).
 *
 *  - at most one attempt per session: a form submit or one HTTP auth answer, never a retry, never on
 *    reload (the HG531 locks the account after about three bad attempts);
 *  - the decision (TOFU binding, cert change, ask) is signin/policy.ts;
 *  - `signedIn` becomes true only after success was VERIFIED.
 *
 * No Electron imports: the page is reached through `LoginPage`, so every rule is unit-testable.
 */
import type { SignInAnswer } from '../../shared/contract';
import type { RouterStore } from '../store/router-store';
import { bindingAfterSuccess, decideSignIn, type NetworkId, type Scheme, type SignInFacts, type SignInTarget } from './policy';
import { SIGN_IN_MODELS, type SignInModel } from './models';

export interface PageNavigation {
  url: string;
  httpStatus: number;
}

/** The router page's main frame, as the form login needs it. */
export interface LoginPage {
  url(): string;
  /** one-shot Runtime.evaluate in the main frame */
  evaluate(script: string): Promise<unknown>;
  /**
   * Resolves with the next finished main-frame navigation, or null after `timeoutMs`. Must start
   * listening immediately (it is armed BEFORE the submit).
   */
  nextNavigation(timeoutMs: number): Promise<PageNavigation | null>;
}

export type SignInOutcome = 'success' | 'failed' | 'declined' | 'skipped';

export interface ConfirmRequest {
  routerId: string;
  name: string;
  ip: string;
  user: string;
  reason: 'ask' | 'cert-changed';
}

export interface SignInDeps {
  store: RouterStore;
  askBeforeSavedSignIn: () => boolean;
  /** SHA-256 of the certificate the proxy saw upstream for (ip, port) */
  certSha256: (ip: string, port: number) => string | undefined;
  network: () => Promise<NetworkId | undefined>;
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

export const FAILED_TEXT = 'Saved sign-in failed — sign in manually';

const portOf = (u: URL) => Number(u.port || (u.protocol === 'https:' ? 443 : 80));

export class SignInSession {
  /** the one attempt of this open action has been claimed */
  private used = false;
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
  private async authorize(target: SignInTarget): Promise<Authorized | undefined> {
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
      askBeforeSavedSignIn: this.deps.askBeforeSavedSignIn(),
      lastSignInFailed: record.lastSignInFailed,
    };
    const decision = decideSignIn(facts);
    if (decision.action === 'skip') {
      this.finish('skipped', decision.why);
      return undefined;
    }
    let answer: Authorized['answer'];
    if (decision.action === 'confirm') {
      const a = await this.deps.confirm({
        routerId: record.id,
        name: record.name,
        ip: target.ip,
        user: record.user,
        reason: decision.reason,
      });
      if (a === 'deny' || this.cancelled) {
        this.finish('declined');
        return undefined;
      }
      answer = a;
      // the dialog may have been open for minutes: the certificate must still be the one asked about
      if (https && this.deps.certSha256(target.ip, target.port) !== facts.certSha256) {
        this.finish('skipped', 'certificate changed again');
        return undefined;
      }
    }
    const unpin = https && facts.certSha256 ? this.deps.pin(target.ip, target.port, facts.certSha256) : () => {};
    return { facts, answer, unpin };
  }

  private succeed(auth: Authorized): void {
    auth.unpin();
    const binding = bindingAfterSuccess(auth.facts, auth.answer);
    if (binding) this.deps.store.setBinding(this.router.id, binding);
    else this.deps.store.setSignInFailed(this.router.id, false);
    this.finish('success');
  }

  private fail(auth: Authorized | undefined, why: string): void {
    auth?.unpin();
    this.deps.store.setSignInFailed(this.router.id, true);
    this.finish('failed', why);
  }

  // ---------------------------------------------------------------- form login

  /**
   * Called after a main-frame load. Returns 'none' when the page is not a known login form of this
   * router (the attempt is not consumed).
   */
  async runForm(page: LoginPage): Promise<SignInOutcome | 'none'> {
    if (this.used) return 'none';
    let url: URL;
    try {
      url = new URL(page.url());
    } catch {
      return 'none';
    }
    if ((url.protocol !== 'http:' && url.protocol !== 'https:') || url.hostname !== this.router.ip) return 'none';
    const origin = url.origin;
    let model: SignInModel | undefined;
    for (const m of this.deps.models ?? SIGN_IN_MODELS) {
      if ((await page.evaluate(m.probeScript(origin)).catch(() => undefined)) === 'ok') {
        model = m;
        break;
      }
    }
    if (!model || this.used) return 'none';
    this.used = true;

    const target: SignInTarget = { ip: url.hostname, scheme: url.protocol.slice(0, -1) as Scheme, port: portOf(url) };
    const auth = await this.authorize(target);
    if (!auth) return this.result!;

    const record = this.deps.store.get(this.router.id);
    const creds = this.deps.store.credentials(this.router.id);
    if (!record || !creds) {
      this.fail(auth, 'the saved password cannot be read');
      return this.result!;
    }
    const verifyMs = this.deps.verifyTimeoutMs ?? 10_000;
    const navigated = page.nextNavigation(verifyMs);
    let verdict: unknown;
    try {
      verdict = await withTimeout(page.evaluate(model.submitScript(origin, creds.user, creds.password)), verifyMs);
    } catch {
      verdict = 'ok'; // the submit navigated and took the script's context with it: verification decides
    }
    if (verdict !== 'ok') {
      // 'origin' / 'dom': the page changed under us and NOTHING was filled in
      auth.unpin();
      this.finish('skipped', `page changed (${String(verdict)})`);
      return this.result!;
    }
    if (await this.verifyForm(page, model, origin, navigated, verifyMs)) this.succeed(auth);
    else this.fail(auth, 'the router stayed on the sign-in page');
    return this.result!;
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
