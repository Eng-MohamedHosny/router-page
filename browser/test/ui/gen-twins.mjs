// Renders the 2D "twin" of each approved 3D model with the real 3D hero (hero3d.js) and saves it as
// src/renderer/ui/public/assets/hero/<model>.webp. Legacy (no WebGL 3D), low-resource mode, the picker
// thumbnails and the first paint before the 3D bundle loads all use these.
//   node test/ui/preview.mjs --build && node test/ui/gen-twins.mjs
import { launchChromium } from './chromium.mjs';
import { writeFileSync, mkdirSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { serve } from './preview.mjs';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const OUTDIR = join(HERE, '../../src/renderer/ui/public/assets/hero');
mkdirSync(OUTDIR, { recursive: true });
const VIEW = { rezus: { startAngle: -0.5, distance: 7.0, darkExposure: 1.7, exposure: 1.1 }, antennas: { startAngle: 2.64, distance: 7.6, elevation: 0.22, darkExposure: 1.7, exposure: 1.1 }, we: { startAngle: 2.64, distance: 6.4, size: 2.4 } };

const server = await serve(5179);
const browser = await launchChromium({ args: ['--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
const page = await browser.newPage({ viewport: { width: 900, height: 700 }, deviceScaleFactor: 2, reducedMotion: 'reduce' });
await page.goto('http://localhost:5179/mock-router.html');
await page.setContent('<!doctype html><body style="margin:0;background:transparent"><canvas id="c" style="width:720px;height:560px;display:block"></canvas></body>');
await page.addScriptTag({ url: 'http://localhost:5179/modern/ui/hero3d.js' });
for (const [model, view] of Object.entries(VIEW)) {
  await page.evaluate(async ({ model, view }) => {
    const old = document.getElementById('c');
    const c = document.createElement('canvas');
    c.id = 'c'; c.style.cssText = 'width:720px;height:560px;display:block';
    old.replaceWith(c);
    await new Promise((res) => { c.addEventListener('rp-hero-ready', res, { once: true }); window.RPHero3D.mount(c, { model, theme: 'light', view }); });
    await new Promise((r) => setTimeout(r, 900));
  }, { model, view });
  const png = await page.locator('#c').screenshot({ omitBackground: true });
  const webp = await page.evaluate(async (b64) => {
    const img = new Image();
    img.src = 'data:image/png;base64,' + b64;
    await img.decode();
    const cv = document.createElement('canvas');
    cv.width = 720; cv.height = 560;
    cv.getContext('2d').drawImage(img, 0, 0, 720, 560);
    return cv.toDataURL('image/webp', 0.9).split(',')[1];
  }, png.toString('base64'));
  writeFileSync(join(OUTDIR, `${model}.webp`), Buffer.from(webp, 'base64'));
  console.log('twin', model);
}
await browser.close();
server.close();
