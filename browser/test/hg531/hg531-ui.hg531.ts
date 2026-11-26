/**
 * Opt-in REAL-DEVICE smoke test of the three-view UI. READ-ONLY like hg531.hg531.ts: no saved
 * sign-in exists, nothing is typed or submitted. It opens the router through the four-stage pipeline
 * and runs the HG531 model's PROBE script (no credentials) against the real login page.
 */
import { test, expect } from '@playwright/test';
import { genericForm } from '../../src/main/signin/models/generic-form.ts';
import { hg531 } from '../../src/main/signin/models/hg531.ts';
import { packagedExe, until } from '../e2e/harness.ts';
import { launchUi, type UiHarness } from '../e2e/ui-harness.ts';
import { tcpProbe } from '../../src/main/net/reach.ts';

const HOST = process.env.HG531_HOST ?? '192.168.1.250';
let ui: UiHarness | undefined;

test.skip(!!packagedExe, 'needs an unpackaged build');

test.beforeAll(async () => {
  test.skip(!(await tcpProbe(HOST, 443, 3000)).ok, `HG531 not reachable at ${HOST}:443`);
  // production policy: no test mode; the hooks only expose the Playwright handle and the placeholder pages
  ui = await launchUi({ ROUTERPAGE_TEST_MODE: '', ROUTERPAGE_TEST_HOOKS: '1' });
});
test.afterAll(async () => {
  await ui?.close();
});

test('HG531 through the new UI: pipeline, TLS badge, login form recognised by the sign-in model', async () => {
  await ui!.run('chrome', `window.rp.nav.open(${JSON.stringify(HOST)})`);
  const tab = await ui!.waitView('router', 0, 45_000);
  expect(tab.address).toMatch(new RegExp(`^https://${HOST.replace(/\./g, '\.')}/`));
  expect(tab.badge).toMatchObject({ kind: 'tls' });
  expect(tab.badge.label).toMatch(/^TLS 1\.[01]$/);
  await until(() => ui!.router<boolean>('!!document.getElementById("txt_Username")'), Boolean, 20_000);
  expect(await ui!.router<string>(hg531.probeScript(`https://${HOST}`))).toBe('ok');
  // the generic probe is read-only too: what ROUTERPAGE_SIGNIN_FORCE_GENERIC would fill here
  expect(await ui!.router(genericForm.probeScript(`https://${HOST}`))).toMatchObject({
    verdict: 'ok',
    form: { username: { id: 'txt_Username' }, password: { id: 'txt_Password' }, submit: { id: 'btnLogin' } },
  });
  expect(await ui!.router<string>('document.getElementById("txt_Password").value')).toBe('');
  const banner = await ui!.run<any>('page', 'window.rp.screen.getCurrent()');
  expect(banner.banner).toMatchObject({ signedInAutomatically: false, user: null });
});
