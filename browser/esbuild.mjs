// Bundles main/preload (CJS, electron external) and the toolbar renderer (IIFE).
import { build } from 'esbuild';
import { cpSync, mkdirSync } from 'node:fs';

const common = { bundle: true, sourcemap: true, logLevel: 'info', target: 'node24' };

await build({ ...common, entryPoints: ['src/main/index.ts'], outfile: 'dist/main/index.js',
  platform: 'node', format: 'cjs', external: ['electron'] });
await build({ ...common, entryPoints: ['src/preload/toolbar.ts'], outfile: 'dist/preload/toolbar.js',
  platform: 'node', format: 'cjs', external: ['electron'] });
await build({ ...common, entryPoints: ['src/renderer/toolbar.ts'], outfile: 'dist/renderer/toolbar.js',
  platform: 'browser', format: 'iife', target: 'chrome140' });

mkdirSync('dist/renderer', { recursive: true });
cpSync('src/renderer/toolbar.html', 'dist/renderer/toolbar.html');
cpSync('src/renderer/toolbar.css', 'dist/renderer/toolbar.css');
