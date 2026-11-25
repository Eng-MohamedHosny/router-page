// Screenshots of every screen x 3 themes x light/dark (plus menus, dialogs, error states, each onboarding
// step, and Legacy / low-resource passes) into docs/ui-build/screens/<screen>-<theme>-<mode>.png.
//   npm run ui:shots                 everything
//   npm run ui:shots -- start error  only screens whose name starts with one of these
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './chromium.mjs';
import { buildPreview, serve } from './preview.mjs';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const OUT = join(HERE, '../../../docs/ui-build/screens');
mkdirSync(OUT, { recursive: true });
const PORT = 5180;

const click = (sel, frame = '#page') => async (p) => { await p.frameLocator(frame).locator(sel).first().click(); await p.waitForTimeout(350); };
const next = click('.onb-nav .btn-primary');
/** name, scenario, extra query, actions */
const SHOTS = [
  ['start', 'start'],
  ['routers', 'routers'],
  ['routers-search', 'routers', '', [async (p) => { await p.frameLocator('#page').locator('.search input').fill('ap'); await p.waitForTimeout(300); }]],
  ['routers-menu', 'routers:routerMenu'],
  ['menu', 'start:menu'],
  ['dialog-add', 'routers:dialogAdd'],
  ['dialog-add-error', 'routers:dialogAdd', '', [click('.dlg-actions .btn-primary', '#overlay')]],
  ['dialog-edit', 'routers:dialogEdit'],
  ['loading', 'loading:2'],
  ['error', 'error'],
  ['error-details', 'error', '', [click('.details-btn')]],
  ['error-found', 'error', '', [click('.tip-btn')]],
  ['router-page', 'router'],
  ['find', 'router:find'],
  ['diagnostics', 'router:diagnostics'],
  ['diagnostics-internal', 'start:diagnostics'],
  ['toast', 'start:toast'],
  ['toast-bad', 'start:toastBad'],
  ['confirm-ask', 'router:confirmAsk'],
  ['confirm-cert', 'router:confirmCert'],
  ['settings-security', 'settings:security'],
  ['settings-appearance', 'settings:appearance'],
  ['settings-general', 'settings:general'],
  ['settings-signins', 'settings:signins'],
  ['settings-routers', 'settings:routers'],
  ['settings-about', 'settings:about'],
  ['onboarding-1', 'onboarding'],
  ['onboarding-2', 'onboarding', '', [next]],
  ['onboarding-3', 'onboarding', '', [next, next]],
  ['onboarding-4', 'onboarding', '', [next, next, next]],
  ['onboarding-4-signin', 'onboarding', '', [next, next, next, click('.creds .switch')]],
  ['onboarding-5', 'onboarding', '', [next, next, next, next]],
];
const THEMES = ['sky', 'midnight', 'violet'];
const MODES = ['light', 'dark'];
const EXTRA = ['start', 'routers', 'loading', 'error', 'onboarding-1', 'menu', 'dialog-add', 'settings-appearance'];

const only = process.argv.slice(2);
const want = (n) => !only.length || only.some((o) => n.startsWith(o));

await buildPreview();
const server = await serve(PORT);
const browser = await launchChromium({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const ctx = await browser.newContext({ viewport: { width: 1400, height: 920 }, deviceScaleFactor: 1 });
const page = await ctx.newPage();
const errors = [];
// Playwright's bundled Chromium logs a bogus "'none' alongside other source expressions" warning for ANY served page
// with connect-src 'none' (reproduced with a one-line page); the policy itself is enforced. Ignore only that line.
page.on('console', (m) => { if (m.type() === 'error' && !/contains the keyword 'none' alongside/.test(m.text())) errors.push(m.text()); });

async function shot(file, scenario, query, actions = []) {
  errors.length = 0;
  await page.goto(`http://localhost:${PORT}/?scenario=${encodeURIComponent(scenario)}&${query}`);
  await page.waitForFunction(() => window.__ready === true, null, { timeout: 20000 });
  for (const a of actions) await a(page);
  await page.waitForTimeout(scenario.startsWith('start') || scenario.startsWith('onboarding') ? 1400 : 500);
  await page.locator('#frame').screenshot({ path: join(OUT, file), animations: 'allow' });
  if (errors.length) console.log('  console errors in', file, '\n   ', errors.join('\n    '));
}

let n = 0;
for (const [name, scenario, q = '', actions] of SHOTS) {
  if (!want(name)) continue;
  for (const theme of THEMES) for (const mode of MODES) {
    await shot(`${name}-${theme}-${mode}.png`, scenario, `theme=${theme}&mode=${mode}${q}`, actions);
    n++;
  }
  if (EXTRA.includes(name)) {
    for (const mode of MODES) {
      await shot(`${name}-legacy-${mode}.png`, scenario, `theme=sky&mode=${mode}&channel=legacy${q}`, actions);
      await shot(`${name}-lowres-${mode}.png`, scenario, `theme=sky&mode=${mode}&lowres=1${q}`, actions);
      n += 2;
    }
  }
  console.log('done', name);
}
console.log(`${n} screenshots in docs/ui-build/screens`);
await browser.close();
server.close();
