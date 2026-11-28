/**
 * One open action in four stages (HANDOFF section 4 "Loading"): find -> tls -> signin -> page.
 * Every stage change is reported as an OpenProgress; any failure produces an OpenError. The window
 * supplies the side effects (probing, loading the router view, signing in), so this file has no
 * Electron imports and unit-tests with fakes.
 */
import type { NetworkInfo, OpenError, OpenErrorCode, OpenProgress, ResolvedLanguage } from '../../shared/contract';
import { reach as realReach, unreachableCode, type Ports, type Reach } from '../net/reach';
import { tlsLabel } from '../net/format';
import { LadderError, OldCertificateError, RUNGS, type RungAttempt, type UpstreamInfo } from '../tls-ladder';
import type { Binding } from '../signin/policy';
import { mainStrings } from '../ui/strings-main';
import { candidatePorts, chooseUrl, urlFor, type Target } from './target';

export type StageId = OpenProgress['stages'][number]['id'];
export type StageState = OpenProgress['stages'][number]['state'];

export interface OpenSpec {
  tabId: string;
  target: Target;
  router: { id: string | null; name: string; ip: string; icon: string | null };
  /** the saved sign-in's user, when this open will try one */
  signInUser?: string;
  binding?: Binding;
}

export interface LoadResult {
  ok: boolean;
  url: string;
  /** Chromium net error ('ERR_...') or an HTTP status from our proxy */
  error?: string;
  code?: OpenErrorCode;
}

export interface PipelineDeps {
  /** 'private' to go on; the scope classification of the host (DNS resolved once, pinned) */
  scope: (host: string) => Promise<{ kind: 'private' | 'public' | 'blocked'; ip?: string; reason?: string }>;
  portsFor: (host: string) => Ports;
  reach?: (ip: string, ports: number[]) => Promise<Reach>;
  /** TLS ladder against (ip, port); records diagnostics. Throws LadderError. */
  probeTls: (ip: string, port: number, hostname: string) => Promise<UpstreamInfo>;
  /** TLS label ("TLS 1.1") already negotiated for a URL (e.g. after an http->https redirect). */
  tlsForUrl?: (url: string) => string | null;
  security: () => { allowLegacyTls: boolean; acceptOldCerts: boolean };
  network: () => Promise<NetworkInfo>;
  /** loads the URL in the router view; resolves when the first document finished or failed */
  load: (url: string) => Promise<LoadResult>;
  /** runs the saved sign-in (if any) on the loaded page; false = the attempt failed */
  signIn: () => Promise<boolean>;
  /** resolves when the page stopped loading */
  settled: () => Promise<LoadResult>;
  progress: (p: OpenProgress) => void;
  /** true once the tab moved on: stop silently */
  cancelled: () => boolean;
  /** UI language for the four loading stage labels (default 'en'). */
  lang?: ResolvedLanguage;
  /** test only: minimum duration of a stage, so the loading screen is visible */
  stageFloorMs?: number;
  now?: () => number;
}

export type OpenResult =
  | { kind: 'ok'; url: string; tls: string }
  | { kind: 'error'; error: OpenError }
  | { kind: 'cancelled' };

class Cancelled {}

const attemptText = (a: RungAttempt) =>
  `rung ${a.rung} (${RUNGS[a.rung].label}): ${a.ok ? 'ok' : a.timedOut ? `timeout after ${a.ms} ms` : a.error}`;

export async function runOpen(spec: OpenSpec, deps: PipelineDeps): Promise<OpenResult> {
  const now = deps.now ?? Date.now;
  const started = now();
  const host = spec.target.host;
  const m = mainStrings(deps.lang);
  const labels: Record<StageId, string> = {
    find: m.stageFind(spec.router.ip),
    tls: m.stageTls,
    signin: spec.signInUser ? m.stageSignInAs(spec.signInUser) : m.stageSignInPage,
    page: m.stagePage,
  };
  const states: Record<StageId, StageState> = { find: 'pending', tls: 'pending', signin: 'pending', page: 'pending' };
  const emit = () =>
    deps.progress({
      tabId: spec.tabId,
      router: { name: spec.router.name, ip: spec.router.ip, icon: spec.router.icon },
      stages: (['find', 'tls', 'signin', 'page'] as const).map((id) => ({ id, label: labels[id], state: states[id] })),
    });

  let stage: StageId = 'find';
  let stageStarted = now();
  const check = () => {
    if (deps.cancelled()) throw new Cancelled();
  };
  const begin = (id: StageId) => {
    check();
    stage = id;
    stageStarted = now();
    states[id] = 'running';
    emit();
  };
  const end = async (state: StageState = 'done') => {
    const wait = (deps.stageFloorMs ?? 0) - (now() - stageStarted);
    if (wait > 0) await new Promise((r) => setTimeout(r, wait));
    check();
    states[stage] = state;
    emit();
  };

  const technical: OpenError['technical'] = { error: '', portsTried: [], tlsAttempts: [] };
  const fail = async (code: OpenErrorCode, error: string): Promise<OpenResult> => {
    check();
    states[stage] = 'failed';
    emit();
    const network = await deps.network();
    check();
    return {
      kind: 'error',
      error: {
        tabId: spec.tabId,
        router: spec.router,
        code,
        waitedSeconds: Math.max(1, Math.round((now() - started) / 1000)),
        network,
        technical: { ...technical, error },
      },
    };
  };

  try {
    // ---- 1. find ------------------------------------------------------------------------------
    begin('find');
    const scope = await deps.scope(host);
    check();
    if (scope.kind === 'public') return await fail('blocked-public', 'Public addresses are not opened here');
    if (scope.kind !== 'private' || !scope.ip) {
      const reason = scope.reason ?? 'out of scope';
      return await fail(reason.startsWith('dns-failure') ? 'unreachable' : 'invalid-address', reason);
    }
    const candidates = candidatePorts(spec.target, deps.portsFor(host), spec.binding);
    technical.portsTried = candidates.map((c) => c.port);
    const probe = deps.reach ?? ((ip: string, ports: number[]) => realReach(ip, ports));
    const found = await probe(scope.ip, technical.portsTried);
    check();
    const url = chooseUrl(spec.target, candidates, found.open, spec.binding);
    if (!url) {
      const code = unreachableCode(found.results);
      const net = code === 'refused' ? 'ERR_CONNECTION_REFUSED' : code === 'unreachable' ? 'ERR_ADDRESS_UNREACHABLE' : 'ERR_CONNECTION_TIMED_OUT';
      return await fail(code, net);
    }
    await end();

    // ---- 2. tls -------------------------------------------------------------------------------
    begin('tls');
    const needsTls = url.startsWith('https:');
    const httpsPort = candidates.find((c) => c.scheme === 'https' && found.open.includes(c.port))?.port;
    let negotiated: string | null = null;
    if (httpsPort !== undefined) {
      try {
        const info = await deps.probeTls(scope.ip, httpsPort, host);
        technical.tlsAttempts = info.attempts.map(attemptText);
        negotiated = tlsLabel(info.protocol);
        if (negotiated) labels.tls = m.stageTlsWith(negotiated);
      } catch (e) {
        if (e instanceof LadderError) technical.tlsAttempts = e.attempts.map(attemptText);
        // plain http still works without it: only a failure when the page needs https
        if (needsTls) {
          const security = deps.security();
          let message = (e as Error).message;
          if (!(e instanceof OldCertificateError) && !security.allowLegacyTls) {
            message = `Legacy TLS is turned off in Settings (TLS 1.2 or newer failed: ${message})`;
          }
          return await fail('tls-failed', message);
        }
      }
    }
    check();
    if (!needsTls && !negotiated) labels.tls = m.stageTlsPlain;
    await end();

    // ---- 3. signin ----------------------------------------------------------------------------
    begin('signin');
    let first = await deps.load(url);
    check();
    // the router answered over http but its page arrived broken: try its https side once
    if (!first.ok && first.code === 'bad-response' && url.startsWith('http:') && negotiated && httpsPort !== undefined) {
      const secure = await deps.load(urlFor(spec.target, 'https', httpsPort));
      check();
      // when both fail, say what is true: the router was reached and its answer was broken
      first = secure.ok ? secure : { ...first, error: `${first.error}; https: ${secure.error}` };
    }
    if (!first.ok) return await fail(first.code ?? 'unreachable', first.error ?? 'load failed');
    const signedIn = await deps.signIn();
    check();
    await end(signedIn ? 'done' : 'failed'); // a failed sign-in still shows the router's page

    // ---- 4. page ------------------------------------------------------------------------------
    begin('page');
    const last = await deps.settled();
    check();
    if (!last.ok) return await fail(last.code ?? 'unreachable', last.error ?? 'load failed');
    await end();
    const finalUrl = last.url || first.url || url;
    const tls = /^https:/i.test(finalUrl) ? (deps.tlsForUrl?.(finalUrl) ?? negotiated ?? 'TLS') : 'HTTP';
    return { kind: 'ok', url: finalUrl, tls };
  } catch (e) {
    if (e instanceof Cancelled) return { kind: 'cancelled' };
    // an unexpected error must still end on the error screen, never on a stuck spinner
    if (deps.cancelled()) return { kind: 'cancelled' };
    return fail('unreachable', (e as Error).message).catch(() => ({ kind: 'cancelled' }) as OpenResult);
  }
}

/** Chromium's net error for a failed main-frame load -> what the error screen says. */
export function codeForNetError(error: string, tlsFailed: boolean): OpenErrorCode {
  if (/BLOCKED/.test(error)) return 'blocked-public';
  if (/INVALID_URL|UNSAFE_PORT/.test(error)) return 'invalid-address';
  if (/CONNECTION_REFUSED/.test(error)) return 'refused';
  if (/TIMED_OUT/.test(error)) return 'timeout';
  if (tlsFailed || /SSL|CERT/.test(error)) return 'tls-failed';
  // the router was reached: what it sent back is the problem
  if (/CONTENT_LENGTH_MISMATCH|CHUNKED_ENCODING|EMPTY_RESPONSE|INVALID_(HTTP_)?RESPONSE|RESPONSE_HEADERS_/.test(error)) return 'bad-response';
  return 'unreachable';
}

/** The X-RouterPage-Reason of an error response from our own proxy -> what the error screen says. */
export function codeForProxyReason(reason: string): OpenErrorCode {
  if (reason === 'upstream-error') return 'unreachable';
  return reason === 'bad-upstream-response' ? 'bad-response' : 'blocked-public';
}
