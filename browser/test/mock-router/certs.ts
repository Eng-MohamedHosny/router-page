/**
 * Expired, self-signed RSA certificate like the HG531's (CN=mediarouter.home, expired).
 * RSA because the legacy cipher AES256-SHA uses RSA key exchange.
 */
import { webcrypto } from 'node:crypto';
import 'reflect-metadata'; // required by @peculiar/x509's tsyringe dependency
import * as x509 from '@peculiar/x509';

x509.cryptoProvider.set(webcrypto as unknown as Crypto);

export interface MockCert {
  certPem: string;
  keyPem: string;
}

export async function makeExpiredSelfSignedCert(cn = 'mediarouter.home'): Promise<MockCert> {
  const alg = {
    name: 'RSASSA-PKCS1-v1_5',
    hash: 'SHA-256',
    modulusLength: 2048,
    publicExponent: new Uint8Array([1, 0, 1]),
  };
  const keys = (await webcrypto.subtle.generateKey(alg, true, ['sign', 'verify'])) as CryptoKeyPair;
  const cert = await x509.X509CertificateGenerator.createSelfSigned({
    serialNumber: '01',
    name: `CN=${cn}`,
    notBefore: new Date('2020-01-01T00:00:00Z'),
    notAfter: new Date('2026-07-09T00:00:00Z'), // expired, like the real device
    signingAlgorithm: alg,
    keys,
  });
  const pkcs8 = Buffer.from(await webcrypto.subtle.exportKey('pkcs8', keys.privateKey)).toString('base64');
  return {
    certPem: cert.toString('pem'),
    keyPem: `-----BEGIN PRIVATE KEY-----\n${pkcs8.match(/.{1,64}/g)!.join('\n')}\n-----END PRIVATE KEY-----\n`,
  };
}
