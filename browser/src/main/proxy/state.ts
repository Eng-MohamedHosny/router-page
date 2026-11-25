/**
 * Proxy state shared with the cert verify proc (plan section 11 #5): certificate
 * decisions are bound to what the proxy actually did, never to hostname guessing.
 */
import { randomBytes, timingSafeEqual } from 'node:crypto';
import { CertAuthority, certFingerprint } from '../ca';
import { normalizeHost } from '../scope-policy';

export interface ProxyState {
  readonly ca: CertAuthority;
  /** Per-launch random secret answered to the proxy 407 challenge. */
  readonly secret: string;
  readonly testMode: boolean;
  /** Hosts the proxy opened plain (non-MITM) tunnels for; Chromium verifies those itself. */
  readonly publicTunnelHosts: Set<string>;
  /**
   * "ip|port" -> certificate SHA-256. While a saved password is being used, an upstream connection
   * presenting any other certificate is refused, so the password cannot reach another device.
   */
  readonly certPins: Map<string, string>;
  port: number;
}

export const PROXY_USERNAME = 'routerpage';

export function createProxyState(ca: CertAuthority, testMode: boolean): ProxyState {
  return { ca, secret: randomBytes(24).toString('base64url'), testMode, publicTunnelHosts: new Set(), certPins: new Map(), port: 0 };
}

/** Constant-time check of a `Proxy-Authorization` header value. */
export function isProxyAuthorized(header: string | undefined, state: Pick<ProxyState, 'secret'>): boolean {
  if (!header) return false;
  const m = /^Basic\s+([A-Za-z0-9+/=]+)$/i.exec(header.trim());
  if (!m) return false;
  const given = Buffer.from(Buffer.from(m[1]!, 'base64').toString('utf8'));
  const want = Buffer.from(`${PROXY_USERNAME}:${state.secret}`);
  return given.length === want.length && timingSafeEqual(given, want);
}

/** Result codes of Electron's setCertificateVerifyProc. */
export const CERT_OK = 0;
export const CERT_REJECT = -2;
export const CERT_USE_CHROMIUM = -3;

export interface CertVerifyRequest {
  hostname: string;
  /** PEM of the leaf certificate presented to Chromium. */
  certPem: string;
}

/**
 * - leaf minted by THIS launch's CA for this host -> 0  (accept)
 * - host the proxy public-tunnelled               -> -3 (Chromium's own verification)
 * - anything else                                 -> -2 (reject)
 */
export function decideCertVerify(
  req: CertVerifyRequest,
  state: Pick<ProxyState, 'ca' | 'publicTunnelHosts'>,
): number {
  const host = normalizeHost(req.hostname);
  let fp: string;
  try {
    fp = certFingerprint(req.certPem);
  } catch {
    return CERT_REJECT;
  }
  if (state.ca.isMintedLeaf(host, fp) && state.ca.signedByThisCa(req.certPem)) return CERT_OK;
  if (state.publicTunnelHosts.has(host)) return CERT_USE_CHROMIUM;
  return CERT_REJECT;
}
