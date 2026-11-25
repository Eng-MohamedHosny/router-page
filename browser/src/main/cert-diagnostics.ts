/**
 * Analyses the (unverified) certificate a legacy router presented upstream so the
 * diagnostics readout can say *why* Chromium would have refused it. Purely
 * informational: the proxy always connects with rejectUnauthorized:false.
 */
import { X509Certificate } from 'node:crypto';
import { isIP } from 'node:net';
import 'reflect-metadata'; // required by @peculiar/x509's tsyringe dependency
import * as x509 from '@peculiar/x509';

export type CertProblem =
  | 'expired'
  | 'not-yet-valid'
  | 'self-signed'
  | 'untrusted-issuer'
  | 'hostname-mismatch'
  | 'weak-key'
  | 'sha1-signature'
  | 'md5-signature';

export interface PeerCertInfo {
  subject: string;
  issuer: string;
  validFrom: string;
  validTo: string;
  problems: CertProblem[];
}

export function analyzeCertificate(
  der: Buffer,
  host: string,
  now: Date = new Date(),
  authorizationError?: string,
): PeerCertInfo {
  const problems: CertProblem[] = [];
  const cert = new X509Certificate(der);
  const from = new Date(cert.validFrom);
  const to = new Date(cert.validTo);
  if (now > to) problems.push('expired');
  if (now < from) problems.push('not-yet-valid');

  let selfSigned = false;
  try {
    selfSigned = cert.issuer === cert.subject && cert.verify(cert.publicKey);
  } catch {
    selfSigned = cert.issuer === cert.subject;
  }
  if (selfSigned) problems.push('self-signed');
  // e.g. the HG531: signed by Huawei's own private root.home, which no system trusts
  else if (authorizationError && /SELF_SIGNED|UNABLE_TO_(GET|VERIFY)/.test(authorizationError)) {
    problems.push('untrusted-issuer');
  }

  const h = host.replace(/^\[|\]$/g, '');
  const matches = isIP(h) ? cert.checkIP(h) !== undefined : cert.checkHost(h) !== undefined;
  if (!matches) problems.push('hostname-mismatch');

  const details = cert.publicKey.asymmetricKeyDetails;
  if (cert.publicKey.asymmetricKeyType === 'rsa' && (details?.modulusLength ?? 2048) < 2048) {
    problems.push('weak-key');
  }

  try {
    const hash = (new x509.X509Certificate(new Uint8Array(der)).signatureAlgorithm as { hash?: { name?: string } }).hash?.name ?? '';
    if (/sha-?1$/i.test(hash)) problems.push('sha1-signature');
    if (/md[245]/i.test(hash)) problems.push('md5-signature');
  } catch {
    /* unparseable by the second parser: not fatal for diagnostics */
  }

  return {
    subject: cert.subject.replace(/\n/g, ', '),
    issuer: cert.issuer.replace(/\n/g, ', '),
    validFrom: from.toISOString(),
    validTo: to.toISOString(),
    problems,
  };
}
