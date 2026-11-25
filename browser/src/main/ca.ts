/**
 * Ephemeral in-memory certificate authority (plan 5.2).
 *
 * A fresh CA is generated on every launch and NEVER written to disk or added to
 * the OS trust store. Leaf certificates (one per target host, SAN always set)
 * are minted on demand for the TLS-to-TLS MITM and kept in memory.
 *
 * X.509 library choice: @peculiar/x509. It is TypeScript-native, tiny, actively
 * maintained and delegates all crypto to WebCrypto (available in Electron's
 * main process), so ECDSA P-256 keys/certs are minted in milliseconds. node-forge
 * is pure JS (slow RSA keygen, weaker EC support) and has seen little maintenance.
 */
import { webcrypto, X509Certificate as NodeX509, randomBytes, createHash } from 'node:crypto';
import tls from 'node:tls';
import 'reflect-metadata'; // required by @peculiar/x509's tsyringe dependency
import * as x509 from '@peculiar/x509';
import { isIP } from 'node:net';
import { normalizeHost } from './scope-policy';

x509.cryptoProvider.set(webcrypto as unknown as Crypto);

const SIGNING_ALG = { name: 'ECDSA', hash: 'SHA-256' } as const;
const KEY_ALG = { name: 'ECDSA', namedCurve: 'P-256' } as const;
const CA_LIFETIME_MS = 30 * 24 * 3600 * 1000; // short-lived on purpose
const BACKDATE_MS = 10 * 60 * 1000;

export interface Leaf {
  host: string;
  certPem: string;
  keyPem: string;
  /** lowercase hex SHA-256 of the DER certificate */
  fingerprint: string;
  secureContext: tls.SecureContext;
}

function serial(): string {
  const b = randomBytes(16);
  b[0] = b[0]! & 0x7f; // positive INTEGER
  if (b[0] === 0) b[0] = 1;
  return b.toString('hex');
}

function toPem(label: string, der: ArrayBuffer): string {
  const b64 = Buffer.from(der).toString('base64').match(/.{1,64}/g)!.join('\n');
  return `-----BEGIN ${label}-----\n${b64}\n-----END ${label}-----\n`;
}

/** lowercase hex SHA-256 of a certificate given as PEM or DER. */
export function certFingerprint(cert: string | Buffer): string {
  const x = new NodeX509(cert);
  return createHash('sha256').update(x.raw).digest('hex');
}

export class CertAuthority {
  private readonly leaves = new Map<string, Promise<Leaf>>();
  /** host -> fingerprints of leaves minted for that host during this launch */
  private readonly minted = new Map<string, Set<string>>();

  private constructor(
    readonly caCertPem: string,
    private readonly caCert: x509.X509Certificate,
    private readonly caKey: CryptoKey,
    private readonly leafKeys: CryptoKeyPair,
    private readonly leafKeyPem: string,
  ) {}

  static async create(): Promise<CertAuthority> {
    const keys = (await webcrypto.subtle.generateKey(KEY_ALG, true, ['sign', 'verify'])) as CryptoKeyPair;
    const now = Date.now();
    const ca = await x509.X509CertificateGenerator.createSelfSigned({
      serialNumber: serial(),
      name: `CN=Router Page ephemeral CA ${randomBytes(4).toString('hex')}`,
      notBefore: new Date(now - BACKDATE_MS),
      notAfter: new Date(now + CA_LIFETIME_MS),
      signingAlgorithm: SIGNING_ALG,
      keys,
      extensions: [
        new x509.BasicConstraintsExtension(true, 0, true),
        new x509.KeyUsagesExtension(x509.KeyUsageFlags.keyCertSign | x509.KeyUsageFlags.cRLSign, true),
        await x509.SubjectKeyIdentifierExtension.create(keys.publicKey),
      ],
    });
    // One shared key pair for all leaves: they only live in this process.
    const leafKeys = (await webcrypto.subtle.generateKey(KEY_ALG, true, ['sign', 'verify'])) as CryptoKeyPair;
    const leafKeyPem = toPem('PRIVATE KEY', await webcrypto.subtle.exportKey('pkcs8', leafKeys.privateKey));
    return new CertAuthority(ca.toString('pem'), ca, keys.privateKey, leafKeys, leafKeyPem);
  }

  /** Returns (minting if needed) the leaf for `host`; SAN is always set (IP or DNS). */
  leafFor(host: string): Promise<Leaf> {
    const key = normalizeHost(host);
    let p = this.leaves.get(key);
    if (!p) {
      p = this.mint(key);
      this.leaves.set(key, p);
    }
    return p;
  }

  private async mint(host: string): Promise<Leaf> {
    const now = Date.now();
    const san: x509.JsonGeneralName = isIP(host.split('%')[0]!)
      ? { type: 'ip', value: host }
      : { type: 'dns', value: host };
    const cert = await x509.X509CertificateGenerator.create({
      serialNumber: serial(),
      subject: `CN=${host.replace(/[,+="\\<>#;]/g, '_')}`,
      issuer: this.caCert.subject,
      notBefore: new Date(now - BACKDATE_MS),
      notAfter: new Date(now + CA_LIFETIME_MS - 3600_000),
      signingAlgorithm: SIGNING_ALG,
      publicKey: this.leafKeys.publicKey,
      signingKey: this.caKey,
      extensions: [
        new x509.BasicConstraintsExtension(false, undefined, true),
        new x509.KeyUsagesExtension(x509.KeyUsageFlags.digitalSignature, true),
        new x509.ExtendedKeyUsageExtension([x509.ExtendedKeyUsage.serverAuth], false),
        new x509.SubjectAlternativeNameExtension([san], false),
        await x509.AuthorityKeyIdentifierExtension.create(this.caCert, false),
      ],
    });
    const certPem = cert.toString('pem');
    const fingerprint = certFingerprint(certPem);
    let set = this.minted.get(host);
    if (!set) this.minted.set(host, (set = new Set()));
    set.add(fingerprint);
    return {
      host,
      certPem,
      keyPem: this.leafKeyPem,
      fingerprint,
      secureContext: tls.createSecureContext({ cert: certPem, key: this.leafKeyPem }),
    };
  }

  /** True if `fingerprint` belongs to a leaf this launch minted for `host`. */
  isMintedLeaf(host: string, fingerprint: string): boolean {
    return this.minted.get(normalizeHost(host))?.has(fingerprint.toLowerCase()) ?? false;
  }

  /** Defence in depth: cryptographically check a cert was signed by this launch's CA. */
  signedByThisCa(certPem: string | Buffer): boolean {
    try {
      const caNode = new NodeX509(this.caCertPem);
      return new NodeX509(certPem).verify(caNode.publicKey);
    } catch {
      return false;
    }
  }
}
