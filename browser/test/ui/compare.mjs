// Side-by-side canvas vs app images + a pixel difference score for every screen that has a canvas reference.
//   node test/ui/compare.mjs   ->  docs/ui-build/compare/<screen>-<theme>-<mode>.png  and  compare.json
// Left: canvas board (test/ui/canvas-ref.mjs). Right: the app (npm run ui:shots). Bottom: the difference.
// The hero router area is masked in the score (the canvas reference renders without its 3D/2D art).
import { existsSync, mkdirSync, readFileSync, readdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './chromium.mjs';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const DOCS = join(HERE, '../../../docs/ui-build');
const OUT = join(DOCS, 'screens/compare');
mkdirSync(OUT, { recursive: true });
const PAIRS = { start: 'start', routers: 'routers', 'routers-menu': 'routers-menu', menu: 'menu', 'dialog-add': 'dialog-add', 'dialog-edit': 'dialog-edit', loading: 'loading', error: 'error', 'error-details': 'error-details', 'error-found': 'error-found', 'router-page': 'router-page', 'settings-security': 'settings-security', 'onboarding-1': 'onboarding-1', 'onboarding-2': 'onboarding-2', 'onboarding-3': 'onboarding-3', 'onboarding-4': 'onboarding-4', 'onboarding-4-signin': 'onboarding-4-signin', 'onboarding-5': 'onboarding-5' };
// art areas (x, y, w, h in window px) excluded from the score: they are empty on the canvas reference
const MASK = { start: [430, 90, 420, 230], loading: [440, 130, 400, 260], 'onboarding-1': [450, 90, 380, 220], 'onboarding-2': [450, 90, 380, 220], 'onboarding-3': [450, 90, 380, 220], 'onboarding-4': [450, 90, 380, 220], 'onboarding-4-signin': [450, 90, 380, 220], 'onboarding-5': [450, 90, 380, 220], 'error-found': [540, 100, 200, 160], error: [540, 100, 200, 160], 'error-details': [540, 100, 200, 160] };

const browser = await launchChromium();
const page = await browser.newPage({ viewport: { width: 2600, height: 1700 } });
await page.setContent('<body style="margin:0;background:#888"></body>');
const result = {};
const files = readdirSync(join(DOCS, 'screens/canvas'));
for (const f of files) {
  const m = /^(.*)-(sky|midnight|violet)-(light|dark)\.png$/.exec(f);
  if (!m || !PAIRS[m[1]]) continue;
  const app = join(DOCS, 'screens', `${PAIRS[m[1]]}-${m[2]}-${m[3]}.png`);
  if (!existsSync(app)) continue;
  const a = readFileSync(join(DOCS, 'canvas', f)).toString('base64');
  const b = readFileSync(app).toString('base64');
  const score = await page.evaluate(async ({ a, b, mask }) => {
    const load = (s) => new Promise((r) => { const i = new Image(); i.onload = () => r(i); i.src = 'data:image/png;base64,' + s; });
    const [ia, ib] = await Promise.all([load(a), load(b)]);
    document.body.innerHTML = '';
    const c = document.createElement('canvas');
    c.width = 2580; c.height = 1620;
    document.body.appendChild(c);
    const g = c.getContext('2d');
    g.fillStyle = '#888'; g.fillRect(0, 0, c.width, c.height);
    g.drawImage(ia, 0, 0); g.drawImage(ib, 1300, 0);
    const da = g.getImageData(0, 0, 1280, 800).data, db = g.getImageData(1300, 0, 1280, 800).data;
    const diff = g.createImageData(1280, 800);
    let sum = 0, n = 0;
    for (let y = 0; y < 800; y++) for (let x = 0; x < 1280; x++) {
      const i = (y * 1280 + x) * 4;
      const d = (Math.abs(da[i] - db[i]) + Math.abs(da[i + 1] - db[i + 1]) + Math.abs(da[i + 2] - db[i + 2])) / 3;
      const masked = mask && x >= mask[0] && x < mask[0] + mask[2] && y >= mask[1] && y < mask[1] + mask[3];
      if (!masked) { sum += d; n++; }
      diff.data[i] = diff.data[i + 1] = diff.data[i + 2] = 255 - Math.min(255, d * 4); diff.data[i + 3] = 255;
    }
    g.putImageData(diff, 650, 815);
    return { mean: +(sum / n).toFixed(2) };
  }, { a, b, mask: MASK[m[1]] ?? null });
  const png = await page.locator('canvas').screenshot();
  writeFileSync(join(OUT, f), png);
  result[f.replace('.png', '')] = score.mean;
}
writeFileSync(join(OUT, 'compare.json'), JSON.stringify(result, null, 1));
const worst = Object.entries(result).sort((x, y) => y[1] - x[1]).slice(0, 12);
console.log('mean abs pixel difference (0-255), worst first:\n' + worst.map(([k, v]) => `  ${v}\t${k}`).join('\n'));
await browser.close();
