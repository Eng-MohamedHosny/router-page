// UI preview: builds the UI entries (same esbuild settings as esbuild.mjs, per channel) plus the mock and
// the preview host into test/ui/.out/, then serves them.
//   node test/ui/preview.mjs            build + serve on http://localhost:5178/
//   node test/ui/preview.mjs --build    build only
// The views' html is served unchanged except for one injected <script src="rp-mock.js"> before the entry, so
// the mock is only ever present in the preview (the app gets the real preload bridge).
import { build } from 'esbuild';
import { cpSync, existsSync, mkdirSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import { createServer } from 'node:http';
import { extname, join, normalize } from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = fileURLToPath(new URL('.', import.meta.url));
const BROWSER = join(HERE, '..', '..');
const OUT = join(HERE, '.out');
const UI = join(BROWSER, 'src/renderer/ui');
const TARGET = { modern: 'chrome140', legacy: 'chrome108' };

export async function buildPreview() {
  rmSync(OUT, { recursive: true, force: true });
  for (const ch of ['modern', 'legacy']) {
    const out = join(OUT, ch, 'ui');
    const common = { bundle: true, sourcemap: true, logLevel: 'warning', platform: 'browser', format: 'iife', target: TARGET[ch], define: { __RP_CHANNEL__: JSON.stringify(ch) } };
    const entries = readdirSync(join(UI, 'entries')).filter((f) => f.endsWith('.ts')).map((f) => join(UI, 'entries', f));
    await build({ ...common, entryPoints: entries, outdir: out, loader: { '.woff2': 'file', '.webp': 'file', '.png': 'file', '.svg': 'text' } });
    if (ch === 'modern' && existsSync(join(UI, 'entries-modern'))) {
      const m = readdirSync(join(UI, 'entries-modern')).filter((f) => f.endsWith('.ts')).map((f) => join(UI, 'entries-modern', f));
      await build({ ...common, entryPoints: m, outdir: out, loader: { '.glb': 'binary', '.webp': 'file', '.png': 'file' } });
    }
    cpSync(join(UI, 'public'), out, { recursive: true });
    await build({ ...common, entryPoints: [join(UI, 'mock/rp-mock.ts')], outfile: join(out, 'rp-mock.js') });
  }
  await build({ bundle: true, sourcemap: true, logLevel: 'warning', platform: 'browser', format: 'iife', target: 'chrome108', entryPoints: [join(HERE, 'host.ts')], outfile: join(OUT, 'host.js') });
  for (const f of ['preview.html', 'preview.css', 'mock-router.html', 'mock-router.css']) cpSync(join(HERE, f), join(OUT, f === 'preview.html' ? 'index.html' : f));
}

const TYPES = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.woff2': 'font/woff2', '.webp': 'image/webp', '.png': 'image/png', '.map': 'application/json', '.svg': 'image/svg+xml', '.txt': 'text/plain', '.md': 'text/plain' };

export function serve(port = 5178) {
  return new Promise((resolve) => {
    const server = createServer((req, res) => {
      const url = new URL(req.url, 'http://x');
      let p = normalize(decodeURIComponent(url.pathname)).replace(/^[\\/]+/, '');
      if (!p) p = 'index.html';
      const file = join(OUT, p);
      if (!file.startsWith(OUT) || !existsSync(file)) { res.writeHead(404); res.end('not found'); return; }
      let body = readFileSync(file);
      if (/[\\/]ui[\\/](chrome|page|overlay)\.html$/.test(file)) {
        body = Buffer.from(body.toString('utf8').replace(/<script src="(chrome|page|overlay)\.js"><\/script>/, '<script src="rp-mock.js"></script>\n$&'));
      }
      res.writeHead(200, { 'content-type': TYPES[extname(file)] ?? 'application/octet-stream', 'cache-control': 'no-store' });
      res.end(body);
    });
    server.listen(port, () => resolve(server));
  });
}

if (process.argv[1] && fileURLToPath(import.meta.url) === normalize(process.argv[1])) {
  await buildPreview();
  if (!process.argv.includes('--build')) {
    await serve();
    console.log('UI preview: http://localhost:5178/   (?channel=legacy&lowres=1&theme=midnight&mode=dark&scenario=routers)');
  }
}
