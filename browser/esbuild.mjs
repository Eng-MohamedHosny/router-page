// Bundles one channel into dist/<channel>/ (main + preloads as CJS with electron external, the
// toolbar renderer as an IIFE) and writes dist/<channel>/package.json so that
// `electron dist/<channel>` runs it and electron-builder packs exactly that directory. It has no
// dependencies (everything is bundled), so "production deps only" is "none".
//   node esbuild.mjs <modern|legacy>      (default: modern)
import { build } from 'esbuild';
import { cpSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { channelOf } from './scripts/lib/channels.cjs';

const channelId = process.argv[2] ?? 'modern';
const ch = channelOf(channelId);
const out = `dist/${channelId}`;
const pkg = JSON.parse(readFileSync('package.json', 'utf8'));

rmSync(out, { recursive: true, force: true });
const common = {
  bundle: true,
  sourcemap: true,
  logLevel: 'info',
  target: ch.nodeTarget,
  define: { __RP_CHANNEL__: JSON.stringify(channelId) },
};
const node = { ...common, platform: 'node', format: 'cjs', external: ['electron'] };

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
writeFileSync(
  `${out}/package.json`,
  JSON.stringify(
    {
      name: pkg.name,
      productName: 'Router Page',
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
