// Screenshots of every screen x 3 themes x light/dark (plus menus, dialogs, error states, each onboarding
// step, and Legacy / low-resource passes) into docs/ui-build/screens/<screen>-<theme>-<mode>.png.
//   npm run ui:shots                 everything
//   npm run ui:shots -- start error  only screens whose name starts with one of these
// Env: SHOTS_OUT=<dir> (write elsewhere: keep RTL/experiment shots out of the tracked folder),
//      SHOTS_LANG=ar (the UI language; files get an "-ar" suffix), SHOTS_THEMES=sky,midnight (a subset).
import { mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './chromium.mjs';
import { buildPreview, serve } from './preview.mjs';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const OUT = process.env.SHOTS_OUT || join(HERE, '../../../docs/ui-build/screens');
mkdirSync(OUT, { recursive: true });
const PORT = 5180;
const LANG = process.env.SHOTS_LANG || '';
const SUFFIX = LANG ? `-${LANG}` : '';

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
  ['error-broken', 'error:bad-response'],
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
const THEMES = process.env.SHOTS_THEMES ? process.env.SHOTS_THEMES.split(',') : ['sky', 'midnight', 'violet'];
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

// One page load per channel/low-resource combination (the 3D bundle is 5.6 MB under software WebGL);
// screens, themes and modes then switch in place through the mock hub.
let loadedFor = '';
async function shot(file, scenario, query, actions = []) {
  const qs = new URLSearchParams(query);
  const group = `${qs.get('channel') ?? 'modern'}|${qs.get('lowres') ?? '0'}`;
  if (group !== loadedFor) {
    await page.goto(`http://localhost:${PORT}/?${query}`);
    await page.waitForFunction(() => window.__ready === true, null, { timeout: 30000 });
    loadedFor = group;
  }
  errors.length = 0;
  if (process.env.SHOTS_VERBOSE) console.log('shot', file);
  await page.evaluate(({ scenario, theme, mode, lang }) => { const h = window.__rpHub; h.api['settings.set']({ theme, mode, ...(lang ? { language: lang } : {}) }); h.scenario(scenario); }, { scenario, theme: qs.get('theme'), mode: qs.get('mode'), lang: LANG });
  await page.waitForTimeout(450);
  for (const a of actions) await a(page);
  await page.waitForTimeout(scenario.startsWith('start') || scenario.startsWith('onboarding') ? 1300 : 450);
  await page.locator('#frame').screenshot({ path: join(OUT, file), animations: 'allow' });
  if (errors.length) console.log('  console errors in', file, '\n   ', errors.join('\n    '));
}

let n = 0;
for (const [name, scenario, q = '', actions] of SHOTS) {
  if (!want(name)) continue;
  for (const theme of THEMES) for (const mode of MODES) {
    await shot(`${name}-${theme}-${mode}${SUFFIX}.png`, scenario, `theme=${theme}&mode=${mode}${q}`, actions);
    n++;
  }
  console.log('done', name);
}
for (const [name, scenario, q = '', actions] of SHOTS) {
  if (!want(name) || !EXTRA.includes(name)) continue;
  for (const v of ['channel=legacy', 'lowres=1']) for (const mode of MODES) {
    await shot(`${name}-${v.startsWith('channel') ? 'legacy' : 'lowres'}-${mode}${SUFFIX}.png`, scenario, `theme=sky&mode=${mode}&${v}${q}`, actions);
    n++;
  }
  console.log('done extra', name);
}
console.log(`${n} screenshots in ${OUT}`);
await browser.close();
server.close();
