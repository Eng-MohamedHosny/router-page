// Bundles one channel into dist/<channel>/ (main + preloads as CJS with electron external, the
// toolbar renderer as an IIFE) and writes dist/<channel>/package.json so that
// `electron dist/<channel>` runs it and electron-builder packs exactly that directory. It has no
// dependencies (everything is bundled), so "production deps only" is "none".
//   node esbuild.mjs <modern|legacy>      (default: modern)
import { build } from 'esbuild';
import { cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { channelOf } from './scripts/lib/channels.cjs';

const channelId = process.argv[2] ?? 'modern';
const ch = channelOf(channelId);
const out = `dist/${channelId}`;
const pkg = JSON.parse(readFileSync('package.json', 'utf8'));
const updateRepo = (process.env.UPDATE_REPO ?? '').trim();
const updateKeys = existsSync('packaging/update-keys.json')
  ? JSON.parse(readFileSync('packaging/update-keys.json', 'utf8'))
  : {};

rmSync(out, { recursive: true, force: true });
const common = {
  bundle: true,
  sourcemap: true,
  logLevel: 'info',
  target: ch.nodeTarget,
  define: { __RP_CHANNEL__: JSON.stringify(channelId) },
};
const node = {
  ...common,
  platform: 'node',
  format: 'cjs',
  external: ['electron'],
  define: {
    ...common.define,
    __RP_UPDATE_REPO__: JSON.stringify(updateRepo),
    __RP_UPDATE_KEYS__: JSON.stringify(updateKeys),
  },
};

await build({ ...node, entryPoints: ['src/main/index.ts'], outfile: `${out}/main/index.js` });
await build({ ...node, entryPoints: ['src/preload/toolbar.ts'], outfile: `${out}/preload/toolbar.js` });
// router shims: plain script delivered over the DevTools protocol (no preload on router frames)
await build({ ...common, entryPoints: ['src/shims/router-shims.ts'], outfile: `${out}/shims/router-shims.js`,
  platform: 'browser', format: 'iife', target: ch.chromeTarget, sourcemap: false });
await build({ ...common, entryPoints: ['src/renderer/toolbar.ts'], outfile: `${out}/renderer/toolbar.js`,
  platform: 'browser', format: 'iife', target: ch.chromeTarget });

mkdirSync(`${out}/renderer`, { recursive: true });
cpSync('src/renderer/toolbar.html', `${out}/renderer/toolbar.html`);
cpSync('src/renderer/toolbar.css', `${out}/renderer/toolbar.css`);

// ---- new UI (docs/ui-build). Owned by the UI implementer; no edits needed here to add screens:
//   every src/renderer/ui/entries/<name>.ts  -> dist/<channel>/ui/<name>.js   (IIFE, chrome target)
//   everything in src/renderer/ui/public/**  -> dist/<channel>/ui/**          (html, css, fonts, images, glb)
// Each preload in src/preload/ui-*.ts (owned by the core implementer) -> dist/<channel>/preload/<name>.js
if (existsSync('src/renderer/ui/entries')) {
  const entries = readdirSync('src/renderer/ui/entries').filter((f) => f.endsWith('.ts')).map((f) => `src/renderer/ui/entries/${f}`);
  if (entries.length) {
    await build({ ...common, entryPoints: entries, outdir: `${out}/ui`, platform: 'browser', format: 'iife',
      target: ch.chromeTarget, loader: { '.woff2': 'file', '.webp': 'file', '.png': 'file', '.svg': 'text' } });
  }
}
// Modern-only entries (the 3D hero: three.js + the GLB). NEVER built for Legacy, so dist/legacy has zero
// three.js bytes. The GLB is embedded as a Uint8Array (binary loader) and parsed with GLTFLoader.parse(),
// so no fetch is needed and CSP connect-src stays 'none'.
if (channelId === 'modern' && existsSync('src/renderer/ui/entries-modern')) {
  const entries = readdirSync('src/renderer/ui/entries-modern').filter((f) => f.endsWith('.ts')).map((f) => `src/renderer/ui/entries-modern/${f}`);
  if (entries.length) {
    await build({ ...common, entryPoints: entries, outdir: `${out}/ui`, platform: 'browser', format: 'iife',
      target: ch.chromeTarget, loader: { '.glb': 'binary', '.webp': 'file', '.png': 'file' } });
  }
}
if (existsSync('src/renderer/ui/public')) cpSync('src/renderer/ui/public', `${out}/ui`, { recursive: true });
// the window (taskbar) icon, next to main/ (scripts/gen-icon.cjs makes it)
cpSync('build/icon.ico', `${out}/icon.ico`);
for (const f of existsSync('src/preload') ? readdirSync('src/preload') : []) {
  if (/^ui-.*\.ts$/.test(f)) await build({ ...node, entryPoints: [`src/preload/${f}`], outfile: `${out}/preload/${f.replace(/\.ts$/, '.js')}` });
}
writeFileSync(
  `${out}/package.json`,
  JSON.stringify(
    {
      name: channelId === 'legacy' ? `${pkg.name}-legacy` : pkg.name,
      productName: channelId === 'legacy' ? 'Router Page (32-bit)' : 'Router Page',
      version: pkg.version,
      description: pkg.description,
      license: pkg.license,
      author: 'Router Page contributors',
      main: 'main/index.js',
      rpChannel: channelId,
    },
    null,
    2,
  ) + '\n',
);
