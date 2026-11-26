// Drives the preview like a user and checks every interaction in HANDOFF §4–§5 against the mock.
//   node test/ui/interactions.mjs      (prints PASS/FAIL per check; exit code 1 on any failure)
import { launchChromium } from './chromium.mjs';
import { buildPreview, serve } from './preview.mjs';

const PORT = 5185;
await buildPreview();
const server = await serve(PORT);
const browser = await launchChromium({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage({ viewport: { width: 1400, height: 920 } });
const cspErrors = [];
page.on('pageerror', (e) => console.log('PAGEERROR', e.message));
page.on('console', (m) => { const t = m.text(); if (m.type() === 'error' && !/alongside with other source|Failed to load resource/.test(t)) console.log('CONSOLE', m.location().url.split('/').pop(), t.slice(0, 160)); if (/Content Security Policy|Content-Security-Policy/.test(t) && !/alongside with other source/.test(t)) cspErrors.push(t); });

let fails = 0;
const check = async (name, fn) => {
  try { await fn(); console.log('PASS', name); }
  catch (e) { fails++; await page.screenshot({ path: `test/ui/.out/fail-${fails}.png` }).catch(() => {}); console.log('  STATE', JSON.stringify(await page.evaluate(() => ({ req: window.__rpHub.overlayReq, ov: document.getElementById('overlay').style.cssText, pageShown: document.getElementById('page').style.display }))), (await O().locator('#root').innerHTML().catch(() => '')).slice(0, 120)); console.log('FAIL', name, '-', String(e.message ?? e).split('\n').filter((l) => /waiting|intercept|resolved|retrying|not stable|visible/.test(l)).slice(-4).join(' | ') || String(e.message).split('\n')[0]); }
};
const P = () => page.frameLocator('#page');
const C = () => page.frameLocator('#chrome');
const O = () => page.frameLocator('#overlay');
const visible = (id) => page.locator(id).evaluate((el) => getComputedStyle(el).display !== 'none' && el.offsetWidth > 0);
const until = async (fn, ms = 6000) => { const t = Date.now(); while (Date.now() - t < ms) { if (await fn()) return; await page.waitForTimeout(100); } throw new Error('timed out'); };

await page.goto(`http://localhost:${PORT}/`);
await page.waitForFunction(() => window.__ready === true, null, { timeout: 30000 });

await check('start page renders hero card, chips and Your routers strip', async () => {
  await P().getByText("Let's open your router").waitFor();
  // the two recent addresses (192.168.1.1 is one of them) and "Find my router"
  if (await P().locator('.chip').count() !== 3) throw new Error('chips');
  if (await P().locator('.mini').count() !== 4) throw new Error('minis');
});
await check('click a saved router: loading stages, then the router page with the banner', async () => {
  await P().locator('.mini').first().click();
  await P().getByText('Opening Home router').waitFor();
  await until(() => visible('#router'), 8000);
  await C().getByText(/Opened with legacy TLS 1.0/).waitFor();
});
await check('typing an IP in the start field opens it', async () => {
  await C().locator('[aria-label="Start page"]').click();
  await P().locator('.ipfield input').fill('192.168.1.254');
  await P().locator('.ipfield input').press('Enter');
  await P().getByText('Opening 192.168.1.254').waitFor();
  await C().locator('[aria-label="Start page"]').click();
});
await check('toolbar My routers button opens My routers and highlights', async () => {
  await C().locator('.routers-btn').click();
  await P().getByRole('heading', { name: 'My routers' }).waitFor();
  await until(async () => (await C().locator('.routers-btn.on').count()) === 1);
});
await check('Ctrl+click a tile opens it in a new tab (+ toast)', async () => {
  const before = await C().locator('.tab').count();
  await P().locator('.tile-open').nth(1).click({ modifiers: ['Control'] });
  await until(async () => (await C().locator('.tab').count()) === before + 1);
  await O().getByText(/opened in a new tab/).waitFor();
});
await check('right-click a tile opens the router menu; Esc closes it', async () => {
  await page.waitForTimeout(2800); // let the toast go
  await P().locator('.tile').first().click({ button: 'right' });
  await O().getByText('Home router · 192.168.1.250').waitFor();
  await O().locator('.menu').press('Escape');
  await until(async () => !(await visible('#overlay')));
});
await check('⋯ opens the same menu; arrow keys move; Edit… opens the dialog', async () => {
  await P().locator('.tile-more').first().click();
  await O().locator('.menu.router').waitFor();
  await O().locator('.menu').press('ArrowDown');
  const focused = await O().locator(':focus').textContent();
  if (!/Open/.test(focused)) throw new Error('focus ' + focused);
  await O().getByRole('menuitem', { name: /Edit/ }).click();
  await O().getByRole('dialog', { name: 'Edit router' }).waitFor();
});
await check('dialog validation: empty name, bad IP, then save + toast', async () => {
  await O().locator('[data-k="dlg-name"]').fill('');
  await O().getByRole('button', { name: 'Save changes' }).click();
  await O().getByText('Add a name and an IP.').waitFor();
  await O().locator('[data-k="dlg-name"]').fill('Home router 2');
  await O().locator('[data-k="dlg-ip"]').fill('300.1.1.1');
  await O().getByRole('button', { name: 'Save changes' }).click();
  await O().getByText("That IP doesn't look right.").waitFor();
  await O().locator('[data-k="dlg-ip"]').fill('192.168.1.250');
  await O().getByRole('button', { name: 'Save changes' }).click();
  await O().getByText('Home router 2 saved').waitFor();
  await P().getByText('Home router 2').waitFor();
});
await check('Add router adds a tile', async () => {
  await page.waitForTimeout(2800);
  const before = await P().locator('.tile').count();
  await P().getByRole('button', { name: 'Add router' }).click();
  await O().locator('[data-k="dlg-name"]').fill('Kitchen AP');
  await O().locator('[data-k="dlg-ip"]').fill('192.168.1.77');
  await O().getByRole('button', { name: 'Add router' }).click();
  await until(async () => (await P().locator('.tile').count()) === before + 1);
});
await check('search filters tiles', async () => {
  await P().locator('.search input').fill('kitchen');
  await until(async () => (await P().locator('.tile').count()) === 1);
  await P().locator('.search input').fill('');
});
await check('tile hover lifts it', async () => {
  const t = P().locator('.tile').first();
  await t.hover();
  await page.waitForTimeout(300);
  const tr = await t.evaluate((el) => getComputedStyle(el).transform);
  if (tr === 'none') throw new Error('no transform');
});
await check('offline router: error page, scan finds 192.168.1.4, Use retries', async () => {
  await P().getByRole('button', { name: /Open Upstairs extender/ }).click();
  await P().getByText("Can't reach Upstairs extender").waitFor({ timeout: 8000 });
  await P().getByRole('button', { name: 'Details' }).click();
  await P().getByText(/ERR_CONNECTION_TIMED_OUT/).waitFor();
  await P().getByRole('button', { name: 'Scan network' }).click();
  await P().getByRole('button', { name: 'Use 192.168.1.4' }).waitFor({ timeout: 6000 });
  await P().getByRole('button', { name: 'Use 192.168.1.4' }).click();
  await P().getByText('Opening Upstairs extender').waitFor();
});
await check('⋮ menu → Theme Midnight switches every view', async () => {
  await C().locator('[aria-label="Menu"]').click();
  await O().getByRole('radio', { name: /Midnight/ }).click();
  for (const f of ['#chrome', '#page', '#overlay']) {
    await until(async () => (await page.frameLocator(f).locator('html').getAttribute('data-theme')) === 'midnight');
  }
  await O().locator('.menu').press('Escape');
});
await check('sun/moon button toggles dark mode', async () => {
  await C().locator('[aria-label="Switch to dark mode"]').click();
  await until(async () => (await P().locator('html').getAttribute('data-mode')) === 'dark');
});
await check('Ctrl+Shift+O (in the chrome view) opens My routers', async () => {
  await C().locator('[aria-label="Start page"]').click();
  await C().locator('.addr input').press('Control+Shift+O');
  await P().getByRole('heading', { name: 'My routers' }).waitFor();
});
await check('settings security switch flips (page role)', async () => {
  await C().locator('[aria-label="Menu"]').click();
  await O().getByRole('menuitem', { name: /Security for old routers/ }).click();
  const sw = P().getByRole('switch', { name: 'Ask before using a saved sign-in' });
  await sw.click();
  await until(async () => (await sw.getAttribute('aria-checked')) === 'true');
});
await check('confirm sign-in appears when "Ask before" is on, and Sign in continues', async () => {
  await C().locator('.routers-btn').click();
  await P().getByRole('button', { name: /Open Home router 2/ }).click();
  await O().getByRole('alertdialog').waitFor({ timeout: 8000 });
  await O().getByRole('button', { name: 'Sign in', exact: true }).click();
  await until(() => visible('#router'), 8000);
});
await check('find bar opens in its tight bounds and counts matches', async () => {
  await C().locator('[aria-label="Menu"]').click();
  await O().getByRole('menuitem', { name: /Find on page/ }).click();
  await O().locator('.findbar input').fill('wlan');
  await O().getByText('1 of 7').waitFor();
  const box = await page.locator('#overlay').boundingBox();
  if (Math.round(box.width) !== 380 || Math.round(box.height) !== 56) throw new Error(`${box.width}x${box.height}`);
  await O().locator('.findbar input').press('Escape');
});
await check('diagnostics popover shows the TLS connection and copies a report', async () => {
  await C().locator('[aria-label="Connection diagnostics"]').click();
  await O().getByText('TLS_RSA_WITH_AES_128_CBC_SHA').waitFor();
  await O().getByRole('button', { name: 'Copy report' }).click();
  await O().getByText('Report copied').waitFor();
});
await check('role enforcement: the page view may not call routers.remove', async () => {
  const msg = await page.frameLocator('#page').locator('html').evaluate(() => { try { window.rp.routers.remove('r1'); return 'allowed'; } catch (e) { return String(e.message); } });
  if (!/may not call routers.remove/.test(msg)) throw new Error(msg);
});
await check('role enforcement: the chrome view may not change security settings', async () => {
  const msg = await page.frameLocator('#chrome').locator('html').evaluate(() => { try { window.rp.settings.set({ security: { allowLegacyTls: false } }); return 'allowed'; } catch (e) { return String(e.message); } });
  if (!/may not call settings.set/.test(msg)) throw new Error(msg);
});
await check('onboarding: 4 steps, scan list, save adds the router', async () => {
  await page.evaluate(() => { window.__rpHub.live(); window.__rpHub.api['nav.showPage']('onboarding'); });
  await P().getByText('Welcome to Router Page').waitFor();
  for (const b of ['Get started', 'Got it']) await P().getByRole('button', { name: b }).click();
  await P().getByRole('radio', { name: /192.168.1.250/ }).waitFor({ timeout: 6000 });
  await P().getByRole('button', { name: 'Use this router' }).click();
  await P().locator('[data-k="ob-name"]').fill('Welcome router');
  await P().getByRole('button', { name: 'Save and open' }).click();
  await P().getByText("You're all set").waitFor();
});
await check('zero CSP violations in the UI views', async () => { if (cspErrors.length) throw new Error(cspErrors[0]); });

console.log(fails ? `${fails} FAILED` : 'ALL PASSED');
await browser.close();
server.close();
process.exit(fails ? 1 : 0);
