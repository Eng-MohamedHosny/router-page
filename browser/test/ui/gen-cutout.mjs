// Cuts the white router out of the canvas "app icon" picture (white router on a blue rounded square) and
// writes it as a transparent image like the other photos: src/renderer/ui/public/assets/routers/icon1.webp.
// The original stays in docs/design-handoff/assets/routers/, so this can be run again.
//   node test/ui/gen-cutout.mjs
// The background is a deep blue (red channel 0..30) and the router is white (red 150+), so the red channel is
// the matte. The Wi-Fi sign above the antennas is white in the original; it is recoloured to the blue of the
// other white photos, or it would vanish on a light surface.
// Prints the crop box: gen-assets.mjs needs it to place the LEDs and the Wi-Fi glow.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { launchChromium } from './chromium.mjs';

const BROWSER = join(fileURLToPath(new URL('.', import.meta.url)), '..', '..');
const SRC = join(BROWSER, '../docs/design-handoff/assets/routers/icon1.webp');
const OUT = join(BROWSER, 'src/renderer/ui/public/assets/routers/icon1.webp');

const browser = await launchChromium();
const page = await browser.newPage();
const result = await page.evaluate(async (b64) => {
  const img = new Image();
  img.src = 'data:image/webp;base64,' + b64;
  await img.decode();
  const W = img.width, H = img.height, N = W * H;
  const canvas = document.createElement('canvas');
  canvas.width = W; canvas.height = H;
  const ctx = canvas.getContext('2d');
  ctx.drawImage(img, 0, 0);
  const data = ctx.getImageData(0, 0, W, H);
  const d = data.data;
  const red = (i) => d[i * 4];

  // 1. what is router: bright enough in red, away from the rounded square's own light rim and above the
  //    floor reflection
  const core = new Uint8Array(N);
  for (let y = 30; y < 612; y++) for (let x = 40; x < W - 40; x++) if (red(y * W + x) > 70) core[y * W + x] = 1;

  // 2. keep only the big pieces (router, antennas, the three Wi-Fi arcs), drop specks
  const label = new Int32Array(N);
  const keep = new Uint8Array(N);
  let next = 0;
  for (let s = 0; s < N; s++) {
    if (!core[s] || label[s]) continue;
    const id = ++next;
    const stack = [s], members = [];
    label[s] = id;
    while (stack.length) {
      const i = stack.pop();
      members.push(i);
      const x = i % W;
      for (const j of [x > 0 ? i - 1 : -1, x < W - 1 ? i + 1 : -1, i - W, i + W]) {
        if (j >= 0 && j < N && core[j] && !label[j]) { label[j] = id; stack.push(j); }
      }
    }
    if (members.length > 400) for (const i of members) keep[i] = 1;
  }

  // 3. everything the outside cannot reach is router too (the dark icons and shadows on the front panel)
  const outside = new Uint8Array(N);
  const stack = [0];
  outside[0] = 1;
  while (stack.length) {
    const i = stack.pop();
    const x = i % W;
    for (const j of [x > 0 ? i - 1 : -1, x < W - 1 ? i + 1 : -1, i - W, i + W]) {
      if (j >= 0 && j < N && !keep[j] && !outside[j]) { outside[j] = 1; stack.push(j); }
    }
  }

  // 4. alpha: solid inside; on the 2px boundary it follows the red channel between background and router
  const near = (i, mask, r) => {
    const x = i % W, y = (i / W) | 0;
    for (let dy = -r; dy <= r; dy++) for (let dx = -r; dx <= r; dx++) {
      const nx = x + dx, ny = y + dy;
      if (nx >= 0 && ny >= 0 && nx < W && ny < H && mask[ny * W + nx]) return true;
    }
    return false;
  };
  const inside = new Uint8Array(N);
  for (let i = 0; i < N; i++) inside[i] = outside[i] ? 0 : 1;
  const out = new ImageData(W, H);
  const o = out.data;
  for (let i = 0; i < N; i++) {
    const edgeIn = inside[i] && near(i, outside, 2);
    const edgeOut = outside[i] && near(i, inside, 2);
    if (outside[i] && !edgeOut) continue;
    let a = 1;
    let r = d[i * 4], g = d[i * 4 + 1], b = d[i * 4 + 2];
    if (edgeIn || edgeOut) {
      // the router colour next to this pixel: the brightest solid neighbour
      const x = i % W, y = (i / W) | 0;
      let fg = -1, bg = 255;
      for (let dy = -3; dy <= 3; dy++) for (let dx = -3; dx <= 3; dx++) {
        const nx = x + dx, ny = y + dy;
        if (nx < 0 || ny < 0 || nx >= W || ny >= H) continue;
        const j = ny * W + nx;
        if (inside[j]) { if (fg < 0 || red(j) > red(fg)) fg = j; } else bg = Math.min(bg, red(j));
      }
      const top = fg < 0 ? 200 : Math.max(90, red(fg));
      a = Math.max(0, Math.min(1, (r - bg) / Math.max(1, top - bg)));
      if (edgeOut && a < 0.08) continue;
      // no blue fringe: the edge takes the neighbouring router colour
      if (fg >= 0 && a < 0.97) { r = d[fg * 4]; g = d[fg * 4 + 1]; b = d[fg * 4 + 2]; }
      // blue light bouncing on the rim
      b = Math.min(b, Math.max(r, g) + 22);
    }
    o[i * 4] = r; o[i * 4 + 1] = g; o[i * 4 + 2] = b; o[i * 4 + 3] = Math.round(a * 255);
  }

  // 5. the Wi-Fi sign (everything above the antenna tips' middle, between them): accent blue
  for (let y = 40; y < 215; y++) for (let x = 250; x < 470; x++) {
    const k = (y * W + x) * 4;
    if (o[k + 3]) { o[k] = 22; o[k + 1] = 139; o[k + 2] = 230; }
  }

  // 6. crop to the content with a small margin, then 720px wide like the other photos
  let x0 = W, y0 = H, x1 = 0, y1 = 0;
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) if (o[(y * W + x) * 4 + 3] > 24) {
    x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
  }
  x0 -= 4; y0 -= 4; x1 += 5; y1 += 5;
  ctx.putImageData(out, 0, 0);
  const cw = x1 - x0, ch = y1 - y0;
  const scaled = document.createElement('canvas');
  scaled.width = 720; scaled.height = Math.round((ch * 720) / cw);
  const s = scaled.getContext('2d');
  s.imageSmoothingQuality = 'high';
  s.drawImage(canvas, x0, y0, cw, ch, 0, 0, scaled.width, scaled.height);
  return { crop: { x: x0, y: y0, w: cw, h: ch }, size: { w: scaled.width, h: scaled.height }, webp: scaled.toDataURL('image/webp', 0.92).split(',')[1] };
}, readFileSync(SRC).toString('base64'));
await browser.close();
writeFileSync(OUT, Buffer.from(result.webp, 'base64'));
console.log('icon1 cut out:', JSON.stringify({ crop: result.crop, size: result.size }));
