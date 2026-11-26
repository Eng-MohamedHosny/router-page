/**
 * When may a saved sign-in be used? (trust on first use). Pure.
 *
 * Saved credentials are bound to the exact (ip, scheme, port) AND the upstream TLS certificate seen
 * at the first successful sign-in. Plain HTTP has no certificate, so it is bound to the router's MAC
 * address (OS neighbour table) and the network (gateway + subnet) the password was saved on. Gateway +
 * subnet alone are no identity: most home networks are 192.168.1.1/24.
 */

import { sameFingerprint, type FormFingerprint } from './generic';

export interface NetworkId {
  subnet: string | null;
  gateway: string | null;
}

export type Scheme = 'http' | 'https';

export interface Binding {
  ip?: string;
  scheme?: Scheme;
  port?: number;
  /** SHA-256 (hex) of the router's upstream TLS certificate */
  certSha256?: string;
  /** the network the password was saved on */
  network?: NetworkId;
  /** plain http only: the router's MAC address, learned at the first confirmed sign-in */
  mac?: string;
}

export interface SignInTarget {
  ip: string;
  scheme: Scheme;
  port: number;
}

export interface SignInFacts {
  binding?: Binding;
  target: SignInTarget;
  /** certificate of the upstream connection right now (https only) */
  certSha256?: string;
  network?: NetworkId;
  /** plain http only: the MAC address answering at the target ip right now */
  mac?: string;
  askBeforeSavedSignIn: boolean;
  lastSignInFailed?: boolean;
}

export type SignInDecision =
  /** do not sign in at all */
  | { action: 'skip'; why: 'address-changed' | 'certificate-unknown' }
  | { action: 'confirm'; reason: 'ask' | 'cert-changed' }
  | { action: 'go' };

export function sameNetwork(a: NetworkId | undefined, b: NetworkId | undefined): boolean {
  return !!a?.gateway && !!b?.gateway && a.gateway === b.gateway && !!a.subnet && a.subnet === b.subnet;
}

export function decideSignIn(f: SignInFacts): SignInDecision {
  const b = f.binding;
  const https = f.target.scheme === 'https';
  // https without a known certificate: nothing to check the binding against, so fail closed
  if (https && !f.certSha256) return { action: 'skip', why: 'certificate-unknown' };
  // bound to another scheme or port (e.g. the https router suddenly asks over plain http): never
  if ((b?.scheme && b.scheme !== f.target.scheme) || (b?.port !== undefined && b.port !== f.target.port)) {
    return { action: 'skip', why: 'address-changed' };
  }
  if (https && b?.certSha256 && b.certSha256 !== f.certSha256) return { action: 'confirm', reason: 'cert-changed' };

  const certMatches = https && !!b?.certSha256;
  // the router's address was changed since the last successful sign-in
  if (b?.ip && b.ip !== f.target.ip) return { action: 'confirm', reason: 'ask' };
  // plain http: an unreadable MAC address, or one other than the router's learned one, is never
  // filled silently. The first sign-in after the user saved the password learns it (the user just
  // typed the password for this router: asking again adds nothing).
  if (!https && (!f.mac || (!!b?.mac && b.mac !== f.mac))) return { action: 'confirm', reason: 'ask' };
  if (!certMatches) {
    // plain http: the network must be the saved one too. https first use: also ask on another network.
    const differs = https ? !!b?.network && !sameNetwork(b.network, f.network) : !sameNetwork(b?.network, f.network);
    if (differs) return { action: 'confirm', reason: 'ask' };
  }
  if (f.askBeforeSavedSignIn || f.lastSignInFailed) return { action: 'confirm', reason: 'ask' };
  return { action: 'go' };
}

export type GenericReason = 'generic-first-use' | 'generic-form-changed';

/**
 * The generic sign-in fills a form only after the user agreed to THAT form: `saved` is the one a
 * verified sign-in used. Undefined = the same form, nothing to ask on its account.
 */
export function genericQuestion(saved: FormFingerprint | undefined, seen: FormFingerprint): GenericReason | undefined {
  // first use: the user saved this password for this router; the detection rules (one empty
  // password box, no settings/change-password/logout page) stand in for a question
  if (!saved) return undefined;
  return sameFingerprint(saved, seen) ? undefined : 'generic-form-changed';
}

/**
 * The binding to store after a VERIFIED successful sign-in, or undefined to keep the old one.
 * A binding is written on the first success, when the user chose 'allow-and-update', when the same
 * certificate was found at a new IP address (the certificate is the identity), and when a plain-http
 * binding without a MAC address gets its first sign-in on the bound network. A DIFFERENT
 * MAC address is never learned from a plain 'allow'.
 */
export function bindingAfterSuccess(f: SignInFacts, answer: 'allow' | 'allow-and-update' | undefined): Binding | undefined {
  const b = f.binding;
  const firstUse = !b?.scheme;
  const movedSameCert = f.target.scheme === 'https' && !!b?.certSha256 && b.certSha256 === f.certSha256 && b.ip !== f.target.ip;
  const learnMac =
    f.target.scheme === 'http' && !!f.mac && !b?.mac && (!b?.network || sameNetwork(b.network, f.network));
  if (!firstUse && answer !== 'allow-and-update' && !movedSameCert && !learnMac) return undefined;
  const next: Binding = { ip: f.target.ip, scheme: f.target.scheme, port: f.target.port };
  if (f.target.scheme === 'https') next.certSha256 = f.certSha256;
  else if (f.mac) next.mac = f.mac;
  const network = f.network?.gateway ? f.network : b?.network;
  if (network) next.network = network;
  return next;
}
