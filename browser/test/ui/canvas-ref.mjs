// Renders the exported canvas boards (docs/design-handoff/boards) into reference PNGs, cut per window, so
// the app screenshots (docs/ui-build/screens) can be compared with the canvas 1:1:
//   docs/ui-build/canvas/<screen>-<theme>-<mode>.png
// The 3D/2D router slots are left empty here (they are mounted by the canvas runtime, not the markup).
import { existsSync, mkdirSync, readFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './chromium.mjs';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const ROOT = join(HERE, '../../..');
const BOARDS = join(ROOT, 'docs/design-handoff/boards');
const ASSETS = join(ROOT, 'docs/design-handoff/assets/routers');
const FONTS = join(HERE, '../../src/renderer/ui/public/fonts');
const OUT = join(ROOT, 'docs/ui-build/screens/canvas');
mkdirSync(OUT, { recursive: true });

// canvas asset ids -> catalog ids (the canvas served images as /_blob/<id>)
const cat = readFileSync(join(ROOT, 'docs/design-handoff/reference/router-art/catalog.js'), 'utf8');
const BLOB = {};
for (const m of cat.matchAll(/"id": "([^"]+)"[^}]*?"src": "\/_blob\/([0-9a-f]{32})"/g)) BLOB[m[2]] = m[1];

const FONT_CSS = [400, 500, 600, 700, 800].map((w) => `@font-face{font-family:'Plus Jakarta Sans';font-weight:${w};src:url(/fonts/plus-jakarta-sans-latin-${w}-normal.woff2) format('woff2')}`).join('\n');
const server = createServer((req, res) => {
  const u = decodeURIComponent(new URL(req.url, 'http://x').pathname);
  let file = null, type = 'text/html';
  if (u === '/') { res.writeHead(200, { 'content-type': 'text/html' }); res.end(`<!doctype html><html><head><style>${FONT_CSS} body{margin:0}</style></head><body></body></html>`); return; }
  if (u === '/dc-runtime.js') { file = join(HERE, 'dc-runtime.js'); type = 'text/javascript'; }
  else if (u.startsWith('/board/')) file = join(BOARDS, u.slice(7));
  else if (u.startsWith('/fonts/')) { file = join(FONTS, u.slice(7)); type = 'font/woff2'; }
  else if (u.startsWith('/_blob/')) { const id = BLOB[u.slice(7)]; if (id) { file = join(ASSETS, id + '.webp'); type = 'image/webp'; } }
  if (!file || !existsSync(file)) { res.writeHead(404); res.end(); return; }
  res.writeHead(200, { 'content-type': type });
  res.end(readFileSync(file));
});
await new Promise((r) => server.listen(5190, r));

const browser = await launchChromium();
const page = await browser.newPage({ viewport: { width: 2680, height: 880 } });

/** board file, setup run on the component before renderVals (as a function string), output name */
const FLOW_VIEW = (view, extra = '') => `(c) => { c.winModel(); c.W.forEach((w) => { w.menu = false; w.ctx = null; const t = w.tabs[0]; t.view = '${view}'; t.rid = 3; t.stage = 2; ${extra} }); }`;
const JOBS = [
  ['Final.dc.html', null, 'final-start'],
  ['Flow.dc.html', FLOW_VIEW('start'), 'start'],
  ['Flow.dc.html', FLOW_VIEW('routers'), 'routers'],
  ['Flow.dc.html', `(c) => { c.winModel(); c.W.forEach((w) => { w.menu = false; w.tabs[0].view = 'routers'; w.ctx = { rid: 1, x: 236, y: 252 }; }); }`, 'routers-menu'],
  ['Flow.dc.html', `(c) => { c.winModel(); c.W.forEach((w) => { w.ctx = null; w.menu = true; w.tabs[0].view = 'start'; }); }`, 'menu'],
  ['Flow.dc.html', FLOW_VIEW('routers', "w.form = { name: '', ip: '', icon: 'white2c', creds: false, user: '', pass: '' };"), 'dialog-add'],
  ['Flow.dc.html', FLOW_VIEW('routers', "w.form = { id: 1, name: 'Home router', ip: '192.168.1.250', icon: 'white2c', creds: true, user: 'admin', pass: '••••••••' };"), 'dialog-edit'],
  ['Flow.dc.html', FLOW_VIEW('loading', 't.rid = 1;'), 'loading'],
  ['Flow.dc.html', FLOW_VIEW('error'), 'error'],
  ['Flow.dc.html', FLOW_VIEW('error', 't.details = true;'), 'error-details'],
  ['Flow.dc.html', FLOW_VIEW('error', 't.scan = 2;'), 'error-found'],
  ['Flow.dc.html', FLOW_VIEW('page', 't.rid = 1;'), 'router-page'],
  ['Flow.dc.html', FLOW_VIEW('settings'), 'settings-security'],
  ['Routers.dc.html', null, 'myrouters-board'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 1; }`, 'onboarding-1'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 2; }`, 'onboarding-2'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 3; }`, 'onboarding-3'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 4; }`, 'onboarding-4'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 4; c.state.obCreds = true; }`, 'onboarding-4-signin'],
  ['Onboarding.dc.html', `(c) => { c.state.step = 5; c.state.doneName = 'Home router'; }`, 'onboarding-5'],
  ['Loading.dc.html', `(c) => { c.__iv = 1; c.state.stage = 2; }`, 'loading-ideas'],
];
const only = process.argv.slice(2);
for (const [file, setup, name] of JOBS) {
  if (only.length && !only.some((o) => name.startsWith(o))) continue;
  for (const theme of ['sky', 'midnight', 'violet']) {
    await page.goto('http://localhost:5190/');
    await page.evaluate((t) => localStorage.setItem('rp-palette', t), theme);
    await page.addScriptTag({ url: '/dc-runtime.js' });
    const html = await (await fetch(`http://localhost:5190/board/${file}`)).text();
    await page.evaluate(({ html, setup }) => window.renderBoard(html, setup ? (0, eval)(setup) : null), { html, setup });
    await page.evaluate(() => document.fonts.ready);
    await page.waitForTimeout(400);
    await page.screenshot({ path: join(OUT, `${name}-${theme}-light.png`), clip: { x: 40, y: 40, width: 1280, height: 800 } });
    await page.screenshot({ path: join(OUT, `${name}-${theme}-dark.png`), clip: { x: 1360, y: 40, width: 1280, height: 800 } });
  }
  console.log('ref', name);
}
await browser.close();
server.close();
