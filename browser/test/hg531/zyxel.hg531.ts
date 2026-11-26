/**
 * Opt-in REAL-DEVICE smoke test for the ZyXEL router. READ-ONLY: no saved sign-in exists, nothing is
 * typed, clicked or submitted, and the app's own start-up requests are GETs. It opens the router
 * through the pipeline (http, then the app moves itself to https) and runs the model's PROBE script
 * (no credentials) against the real login page. Also checks that the ARP table gives its MAC.
 * Skipped when no ZyXEL answers (ZYXEL_HOST, default 192.168.1.1).
 */
import { test, expect } from '@playwright/test';
import { genericForm } from '../../src/main/signin/models/generic-form.ts';
import { hg531 } from '../../src/main/signin/models/hg531.ts';
import { zyxelSpa } from '../../src/main/signin/models/zyxel-spa.ts';
import { readMac } from '../../src/main/net/neighbor.ts';
import { packagedExe, until } from '../e2e/harness.ts';
import { launchUi, type UiHarness } from '../e2e/ui-harness.ts';
import { tcpProbe } from '../../src/main/net/reach.ts';
import http from 'node:http';

const HOST = process.env.ZYXEL_HOST ?? '192.168.1.1';
let ui: UiHarness | undefined;

test.skip(!!packagedExe, 'needs an unpackaged build');

const looksZyxel = () =>
  new Promise<boolean>((resolve) => {
    const req = http.get({ host: HOST, path: '/', timeout: 3000 }, (res) => {
      let body = '';
      res.on('data', (c) => (body += c));
      res.on('end', () => resolve(/Web-Based Configurator/i.test(body) && body.includes('static/js/zyxel.js')));
    });
    req.on('timeout', () => req.destroy());
    req.on('error', () => resolve(false));
  });

test.beforeAll(async () => {
  test.skip(!(await tcpProbe(HOST, 80, 3000)).ok || !(await looksZyxel()), `no ZyXEL router at ${HOST}`);
  ui = await launchUi({ ROUTERPAGE_TEST_MODE: '', ROUTERPAGE_TEST_HOOKS: '1' });
});
test.afterAll(async () => {
  await ui?.close();
});

test('ZyXEL: the rendered login form is recognised on https; nothing is filled', async () => {
  const origin = `https://${HOST}`;
  const started = Date.now();
  await ui!.run('chrome', `window.rp.nav.open(${JSON.stringify(HOST)})`);
  await ui!.waitView('router', 0, 45_000);
  await until(() => ui!.router<string>(zyxelSpa.probeScript(origin)).catch(() => ''), (v) => v === 'ok', 40_000);
  console.log(`[zyxel] login form ready ${Date.now() - started} ms after the open started`);
  expect(await ui!.router<string>(hg531.probeScript(origin))).toBe('dom');
  // its password boxes are plain text inputs: the generic model must not see a form here
  expect(await ui!.router(genericForm.probeScript(origin))).toEqual({ verdict: 'dom' });
  expect(await ui!.router<string>(zyxelSpa.verifyStateScript!(origin))).toBe('login-form');
  expect(
    await ui!.router<string[]>('Array.from(document.querySelectorAll("#username, #userpassword"), (e) => e.value)'),
  ).toEqual(['', '', '']);
  expect(await ui!.router<boolean>('document.getElementById("loginBtn").disabled')).toBe(true);
  const screen = await ui!.run<any>('page', 'window.rp.screen.getCurrent()');
  expect(screen.banner).toMatchObject({ signedInAutomatically: false, user: null });
  // an https sign-in is bound to this certificate: without it the policy would skip
  const diag = await ui!.app.evaluate((_e, host) => (globalThis as any).__rp.diagnostics.get(host, 443) ?? null, HOST);
  expect(diag?.certSha256).toMatch(/^[0-9a-f]{64}$/);
  console.log(`[zyxel] ${diag.protocol} ${diag.cipher}, certificate problems: ${diag.certProblems.join(', ') || 'none'}`);
  expect(await readMac(HOST)).toMatch(/^([0-9a-f]{2}:){5}[0-9a-f]{2}$/);
});
