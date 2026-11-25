import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import tls from 'node:tls';
import http from 'node:http';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';
import { inspectClientHello } from '../mock-router/client-hello.ts';

let mock: MockRouter;
beforeAll(async () => {
  mock = await startMockRouter();
});
afterAll(async () => {
  await mock.close();
});

/** System-Node client options able to speak TLS 1.0 / AES256-SHA (needs @SECLEVEL=0). */
const legacy = (port: number, max: 'TLSv1' | 'TLSv1.2' | 'TLSv1.3' = 'TLSv1.2'): tls.ConnectionOptions => ({
  host: '127.0.0.1',
  port,
  minVersion: 'TLSv1',
  maxVersion: max,
  ciphers: 'ALL:@SECLEVEL=0',
  rejectUnauthorized: false,
});

describe('mock router TLS fixtures', () => {
  it('direct server is TLS 1.0-only with AES256-SHA and an expired self-signed cert', async () => {
    const info = await new Promise<{ protocol: string | null; cipher: string; validTo: string }>((resolve, reject) => {
      const s = tls.connect(legacy(mock.tlsPort), () => {
        resolve({ protocol: s.getProtocol(), cipher: s.getCipher().name, validTo: s.getPeerCertificate().valid_to });
        s.destroy();
      });
      s.on('error', reject);
    });
    expect(info.protocol).toBe('TLSv1');
    expect(info.cipher).toBe('AES256-SHA');
    expect(new Date(info.validTo).getTime()).toBeLessThan(Date.now());
  });

  it('TLS 1.3 blackhole: front forwards a 1.0-1.2 hello but stays silent for a 1.3 hello', async () => {
    const ok = await new Promise<string | null>((resolve, reject) => {
      const s = tls.connect(legacy(mock.httpsPort, 'TLSv1.2'), () => {
        resolve(s.getProtocol());
        s.destroy();
      });
      s.on('error', reject);
    });
    expect(ok).toBe('TLSv1');

    const before = mock.blackholed();
    const outcome = await new Promise<string>((resolve) => {
      const s = tls.connect(legacy(mock.httpsPort, 'TLSv1.3'), () => resolve('connected'));
      s.on('error', () => resolve('error'));
      setTimeout(() => {
        s.destroy();
        resolve('hung');
      }, 1500);
    });
    expect(outcome).toBe('hung');
    expect(mock.blackholed()).toBe(before + 1);
  });

  it('plain http `/` answers 307 to the https front', async () => {
    const res = await new Promise<http.IncomingMessage>((resolve) => http.get(`http://127.0.0.1:${mock.httpPort}/`, resolve));
    expect(res.statusCode).toBe(307);
    expect(res.headers.location).toBe(`https://127.0.0.1:${mock.httpsPort}/`);
    res.resume();
  });
});

describe('ClientHello inspection', () => {
  it('reports incomplete / not-tls for partial or non-TLS input', () => {
    expect(inspectClientHello(Buffer.alloc(0))).toBe('incomplete');
    expect(inspectClientHello(Buffer.from('GET / HTTP/1.1'))).toBe('not-tls');
    expect(inspectClientHello(Buffer.from([0x16, 3, 1, 0x02, 0x00, 1]))).toBe('incomplete');
  });
});
