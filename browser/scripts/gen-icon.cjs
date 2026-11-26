// Dev only: build/icon*.svg -> build/icon.ico (16, 24, 32, 48, 64, 128, 256) and build/icon.png (256).
//   npm run icon            (runs under the installed Electron, which does the SVG rasterising: no new dependency)
//   npm run icon -- <dir>   also writes a preview sheet of the sizes to <dir>/icon-preview.png
// ICO entries below 256px are classic 32-bit bitmaps (every Windows reads them), 256px is PNG.
'use strict';
const { app, BrowserWindow } = require('electron');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const BUILD = path.join(__dirname, '..', 'build');
const SIZES = [16, 24, 32, 48, 64, 128, 256];
const previewDir = process.argv.slice(2).find((a) => !a.startsWith('-') && !a.endsWith('.cjs'));
const userData = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-icon-'));
app.setPath('userData', userData);

const svgFor = (size) => {
  const own = path.join(BUILD, `icon-${size}.svg`);
  return fs.readFileSync(fs.existsSync(own) ? own : path.join(BUILD, 'icon.svg'), 'utf8');
};

/** BITMAPINFOHEADER + bottom-up BGRA + an empty AND mask (the alpha channel does the transparency). */
function bitmapEntry(size, rgba) {
  const header = Buffer.alloc(40);
  header.writeUInt32LE(40, 0);
  header.writeInt32LE(size, 4);
  header.writeInt32LE(size * 2, 8); // image + mask
  header.writeUInt16LE(1, 12);
  header.writeUInt16LE(32, 14);
  const pixels = Buffer.alloc(size * size * 4);
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const from = ((size - 1 - y) * size + x) * 4;
      const to = (y * size + x) * 4;
      pixels[to] = rgba[from + 2];
      pixels[to + 1] = rgba[from + 1];
      pixels[to + 2] = rgba[from];
      pixels[to + 3] = rgba[from + 3];
    }
  }
  const mask = Buffer.alloc((((size + 31) >> 5) << 2) * size);
  return Buffer.concat([header, pixels, mask]);
}

function ico(entries) {
  const head = Buffer.alloc(6 + 16 * entries.length);
  head.writeUInt16LE(1, 2); // type: icon
  head.writeUInt16LE(entries.length, 4);
  let offset = head.length;
  entries.forEach(({ size, data }, i) => {
    const at = 6 + 16 * i;
    head.writeUInt8(size % 256, at); // 0 means 256
    head.writeUInt8(size % 256, at + 1);
    head.writeUInt16LE(1, at + 4);
    head.writeUInt16LE(32, at + 6);
    head.writeUInt32LE(data.length, at + 8);
    head.writeUInt32LE(offset, at + 12);
    offset += data.length;
  });
  return Buffer.concat([head, ...entries.map((e) => e.data)]);
}

app.whenReady().then(async () => {
  const win = new BrowserWindow({ show: false, webPreferences: { sandbox: true, offscreen: true } });
  await win.loadURL('data:text/html,<meta charset="utf-8">');
  const draw = (svg, size) =>
    win.webContents.executeJavaScript(`(async () => {
      const img = new Image();
      img.src = 'data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}';
      await img.decode();
      const c = document.createElement('canvas');
      c.width = c.height = ${size};
      const g = c.getContext('2d', { willReadFrequently: true });
      g.drawImage(img, 0, 0, ${size}, ${size});
      return { png: c.toDataURL('image/png').split(',')[1], rgba: Array.from(g.getImageData(0, 0, ${size}, ${size}).data) };
    })()`);

  const entries = [];
  const shown = [];
  for (const size of SIZES) {
    const { png, rgba } = await draw(svgFor(size), size);
    entries.push({ size, data: size === 256 ? Buffer.from(png, 'base64') : bitmapEntry(size, rgba) });
    shown.push({ size, png });
    if (size === 256) fs.writeFileSync(path.join(BUILD, 'icon.png'), Buffer.from(png, 'base64'));
  }
  fs.writeFileSync(path.join(BUILD, 'icon.ico'), ico(entries));
  console.log(`build/icon.ico (${SIZES.join(', ')}) and build/icon.png written`);

  if (previewDir) {
    // actual size and enlarged, on a light and a dark taskbar colour
    const sheet = await win.webContents.executeJavaScript(`(async () => {
      const list = ${JSON.stringify(shown.filter((s) => [16, 24, 32, 48, 256].includes(s.size)))};
      const c = document.createElement('canvas');
      c.width = 960; c.height = 640;
      const g = c.getContext('2d');
      g.imageSmoothingEnabled = false;
      for (const [row, bg, fg] of [[0, '#f3f3f3', '#111'], [1, '#1f1f1f', '#eee']]) {
        const top = row * 320;
        g.fillStyle = bg; g.fillRect(0, top, 960, 320);
        g.fillStyle = fg; g.font = '14px sans-serif';
        let x = 16;
        for (const s of list) {
          const img = new Image();
          img.src = 'data:image/png;base64,' + s.png;
          await img.decode();
          g.fillText(s.size + 'px', x, top + 22);
          if (s.size < 256) { g.drawImage(img, x, top + 32); g.drawImage(img, x, top + 96, Math.min(128, s.size * 6), Math.min(128, s.size * 6)); x += 144; }
          else g.drawImage(img, x, top + 32);
        }
      }
      return c.toDataURL('image/png').split(',')[1];
    })()`);
    fs.writeFileSync(path.join(previewDir, 'icon-preview.png'), Buffer.from(sheet, 'base64'));
  }
  app.exit(0);
}).catch((e) => {
  console.error(e);
  app.exit(1);
});
