/**
 * Opt-in REAL-DEVICE smoke test: `npm run test:hg531`.
 *
 * Needs a Huawei HG531 V1 reachable on the LAN (default https://192.168.1.250, override with
 * HG531_HOST). READ-ONLY by design: it never types into a form, never logs in, never POSTs. It only
 * loads the login page through the real app (production mode: no test mode, loopback refused,
 * real BoringSSL ladder) and issues the same GET the login page itself issues for its challenge.
 */
import { test, expect } from '@playwright/test';
import net from 'node:net';
import { launchApp, until, type Launched } from '../e2e/harness.ts';

const HOST = process.env.HG531_HOST ?? '192.168.1.250';

function reachable(host: string, port: number, ms = 3000): Promise<boolean> {
  return new Promise((resolve) => {
    const s = net.connect({ host, port });
    const done = (ok: boolean) => {
      s.destroy();
      resolve(ok);
    };
    s.setTimeout(ms, () => done(false));
    s.once('connect', () => done(true));
    s.once('error', () => done(false));
  });
}

let rp: Launched | undefined;
test.beforeAll(async () => {
  test.skip(!(await reachable(HOST, 443)), `HG531 not reachable at ${HOST}:443`);
  // ROUTERPAGE_TEST_HOOKS only exposes the Playwright handle; it does NOT relax any security policy.
  rp = await launchApp({ ROUTERPAGE_TEST_HOOKS: '1' });
});
test.afterAll(async () => {
  await rp?.close();
});

test('HG531: login page renders through the proxy and the challenge XHR endpoint answers 200', async () => {
  const finalUrl = await rp!.go(`http://${HOST}/`);
  console.log('final URL:', finalUrl);
  expect(finalUrl).toMatch(new RegExp(`^https://${HOST.replace(/\./g, '\\.')}/`)); // http 307 -> https

  await until(() => rp!.evalPage<boolean>('!!document.getElementById("txt_Username")'), Boolean, 20000);
  expect(await rp!.evalPage<boolean>('!!document.getElementById("txt_Username")')).toBe(true);

  const challenge = await rp!.evalPage<{ status: number; length: number }>(
    `fetch('/html/ajaxref/updatachallangeajax.asp', { cache: 'no-store' }).then(async r => ({ status: r.status, length: (await r.text()).length }))`,
  );
  console.log('challenge endpoint:', JSON.stringify(challenge));
  expect(challenge.status).toBe(200);

  const diag = await rp!.app.evaluate(
    (_e, host) => JSON.parse(JSON.stringify((globalThis as any).__rp.diagnostics.get(host, 443) ?? null)),
    HOST,
  );
  console.log('diagnostics:', JSON.stringify(diag));
  expect(diag).toMatchObject({ mode: 'tls-mitm' });
  expect(diag.protocol).toMatch(/^TLSv1(\.[01])?$/);
  console.log('toolbar readout:', await rp!.toolbarText('diag'));
});
