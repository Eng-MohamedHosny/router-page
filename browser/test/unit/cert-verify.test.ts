import { describe, it, expect, beforeAll } from 'vitest';
import { X509Certificate } from 'node:crypto';
import { CertAuthority } from '../../src/main/ca.ts';
import { decideCertVerify, createProxyState, CERT_OK, CERT_REJECT, CERT_USE_CHROMIUM, isProxyAuthorized, PROXY_USERNAME } from '../../src/main/proxy/state.ts';
import { analyzeCertificate } from '../../src/main/cert-diagnostics.ts';
import { makeExpiredSelfSignedCert } from '../mock-router/certs.ts';

let ca: CertAuthority;
let otherCa: CertAuthority;
beforeAll(async () => {
  ca = await CertAuthority.create();
  otherCa = await CertAuthority.create();
});

describe('ephemeral CA', () => {
  it('mints leaves with the right SAN type and serverAuth, signed by the CA', async () => {
    const ipLeaf = await ca.leafFor('192.168.1.250');
    const dnsLeaf = await ca.leafFor('Router.Home');
    const ipCert = new X509Certificate(ipLeaf.certPem);
    const dnsCert = new X509Certificate(dnsLeaf.certPem);
    expect(ipCert.subjectAltName).toBe('IP Address:192.168.1.250');
    expect(dnsCert.subjectAltName).toBe('DNS:router.home');
    expect(ipCert.checkIP('192.168.1.250')).toBeDefined();
    expect(ipCert.keyUsage).toContain('1.3.6.1.5.5.7.3.1');
    expect(ca.signedByThisCa(ipLeaf.certPem)).toBe(true);
    expect(otherCa.signedByThisCa(ipLeaf.certPem)).toBe(false);
  });

  it('IPv6 leaf gets an IP SAN', async () => {
    const leaf = await ca.leafFor('[fd00::1]');
    expect(new X509Certificate(leaf.certPem).subjectAltName).toMatch(/IP Address:FD00:0:0:0:0:0:0:1/i);
  });

  it('caches leaves per host', async () => {
    expect(await ca.leafFor('a.home')).toBe(await ca.leafFor('A.HOME'));
  });

  it('is memory only: the CA private key is never exposed or written', () => {
    expect(Object.keys(ca)).not.toContain('keyPem');
    expect(ca.caCertPem).toContain('BEGIN CERTIFICATE');
  });
});

describe('decideCertVerify (section 11 #5)', () => {
  it('accepts a leaf this launch minted for that host', async () => {
    const state = createProxyState(ca, false);
    const leaf = await ca.leafFor('192.168.1.1');
    expect(decideCertVerify({ hostname: '192.168.1.1', certPem: leaf.certPem }, state)).toBe(CERT_OK);
  });

  it('rejects a leaf minted for a different host', async () => {
    const state = createProxyState(ca, false);
    const leaf = await ca.leafFor('192.168.1.1');
    expect(decideCertVerify({ hostname: '192.168.1.2', certPem: leaf.certPem }, state)).toBe(CERT_REJECT);
  });

  it("rejects a leaf from another launch's CA (even with a matching host)", async () => {
    const state = createProxyState(ca, false);
    const foreign = await otherCa.leafFor('192.168.1.1');
    expect(decideCertVerify({ hostname: '192.168.1.1', certPem: foreign.certPem }, state)).toBe(CERT_REJECT);
  });

  it("rejects the router's own expired self-signed cert if it somehow reached Chromium", async () => {
    const state = createProxyState(ca, false);
    const raw = await makeExpiredSelfSignedCert();
    expect(decideCertVerify({ hostname: '192.168.1.1', certPem: raw.certPem }, state)).toBe(CERT_REJECT);
  });

  it('hands public-tunnelled hosts back to Chromium (-3), others are rejected (-2)', async () => {
    const state = createProxyState(ca, false);
    const raw = await makeExpiredSelfSignedCert();
    state.publicTunnelHosts.add('cdn.example.com');
    expect(decideCertVerify({ hostname: 'CDN.example.com', certPem: raw.certPem }, state)).toBe(CERT_USE_CHROMIUM);
    expect(decideCertVerify({ hostname: 'evil.example.com', certPem: raw.certPem }, state)).toBe(CERT_REJECT);
  });

  it('rejects garbage certificate data', () => {
    expect(decideCertVerify({ hostname: 'x', certPem: 'not a cert' }, createProxyState(ca, false))).toBe(CERT_REJECT);
  });
});

describe('proxy auth secret', () => {
  it('accepts only the per-launch secret', () => {
    const s = createProxyState(ca, false);
    const good = 'Basic ' + Buffer.from(`${PROXY_USERNAME}:${s.secret}`).toString('base64');
    expect(isProxyAuthorized(good, s)).toBe(true);
    expect(isProxyAuthorized(undefined, s)).toBe(false);
    expect(isProxyAuthorized('Basic ' + Buffer.from(`${PROXY_USERNAME}:wrong`).toString('base64'), s)).toBe(false);
    expect(isProxyAuthorized('Bearer abc', s)).toBe(false);
    expect(createProxyState(ca, false).secret).not.toBe(s.secret);
  });
});

describe('upstream certificate diagnostics', () => {
  it('flags expired + self-signed + hostname mismatch (the HG531 profile)', async () => {
    const raw = await makeExpiredSelfSignedCert('mediarouter.home');
    const der = new X509Certificate(raw.certPem).raw;
    const info = analyzeCertificate(der, '192.168.1.250', new Date('2026-11-25T00:00:00Z'));
    expect(info.problems).toEqual(expect.arrayContaining(['expired', 'self-signed', 'hostname-mismatch']));
    expect(info.subject).toContain('mediarouter.home');
  });
  it('flags a not-yet-valid cert and passes a good one', async () => {
    const leaf = await ca.leafFor('192.168.7.7');
    const der = new X509Certificate(leaf.certPem).raw;
    expect(analyzeCertificate(der, '192.168.7.7').problems).toEqual(['self-signed'].filter(() => false));
    expect(analyzeCertificate(der, '192.168.7.7', new Date('2000-01-01')).problems).toContain('not-yet-valid');
  });
});
