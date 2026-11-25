/**
 * CI guard (plan section 7): Electron's OWN Node `tls` (BoringSSL) must still be able to talk
 * TLS 1.0 + AES256-SHA to the legacy mock. If an Electron upgrade ever drops TLS 1.0/1.1 or the
 * CBC/RSA ciphers, the whole product premise breaks and this test fails first.
 */
import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import path from 'node:path';
import { createRequire } from 'node:module';
import { startMockRouter, type MockRouter } from '../mock-router/index.ts';

const run = promisify(execFile);
const electronPath = createRequire(import.meta.url)('electron') as string;
const probe = path.resolve(__dirname, '../ci-guard/tls-probe.cjs');

let mock: MockRouter;
beforeAll(async () => {
  mock = await startMockRouter();
});
afterAll(async () => {
  await mock.close();
});

async function probeElectron(port: number, mode: 'legacy' | 'tls13') {
  const { stdout } = await run(electronPath, [probe, String(port), mode], {
    env: { ...process.env, ELECTRON_RUN_AS_NODE: '1' },
    timeout: 20000,
  });
  return JSON.parse(stdout.trim().split('\n').at(-1)!) as Record<string, unknown>;
}

describe('CI guard: Electron BoringSSL vs the TLS 1.0-only mock', () => {
  it('reaches a TLS 1.0 / AES256-SHA / expired-cert server with {minVersion TLSv1, maxVersion TLSv1.2}', async () => {
    const r = await probeElectron(mock.tlsPort, 'legacy');
    expect(r, JSON.stringify(r)).toMatchObject({ ok: true, protocol: 'TLSv1', cipher: 'AES256-SHA', status: '200', pong: true });
  });

  it('reaches it through the TLS 1.3 blackhole front as long as TLS 1.3 is not offered', async () => {
    const r = await probeElectron(mock.httpsPort, 'legacy');
    expect(r, JSON.stringify(r)).toMatchObject({ ok: true, protocol: 'TLSv1' });
  });

  it('hangs (blackhole) when the ClientHello offers TLS 1.3, which is why Chromium cannot connect natively', async () => {
    const before = mock.blackholed();
    const r = await probeElectron(mock.httpsPort, 'tls13');
    expect(r).toMatchObject({ ok: false, hung: true });
    expect(mock.blackholed()).toBe(before + 1);
  });
});
