// Copies the 3D routers' shared files, unchanged, into the app's assets:
//   assets/r3d/router3d.js  the canvas bundle (window.Router3D with three.js), as the boards use it
//   assets/r3d/router.glb   the desktop's `rezus` model (glb:rezus, the 4-antenna gaming router)
//   assets/r3d/we.glb, antennas.glb   the desktop's other two models, under their own names
// index.html and r3d.js next to them are written by hand.
//
//   node mobile-app/tools/copy-r3d.mjs          copy
//   node mobile-app/tools/copy-r3d.mjs --check  fail if a copy drifted from its source
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const repo = join(dirname(fileURLToPath(import.meta.url)), '..', '..');
const out = join(repo, 'mobile-app', 'app', 'src', 'main', 'assets', 'r3d');
const files = [
  ['docs/mobile/design-handoff/assets/d1c4d77189120a2480ed9a6fdc96f63d.js', 'router3d.js'],
  ['browser/src/renderer/ui/assets3d/rezus.glb', 'router.glb'],
  ['browser/src/renderer/ui/assets3d/we.glb', 'we.glb'],
  ['browser/src/renderer/ui/assets3d/antennas.glb', 'antennas.glb'],
];

// the script is text: it is kept with LF endings whatever the checkout of its source uses
const read = (path) => {
  const bytes = readFileSync(path);
  return path.endsWith('.js') ? Buffer.from(bytes.toString('utf8').split(String.fromCharCode(13, 10)).join(String.fromCharCode(10))) : bytes;
};

let drifted = false;
for (const [from, to] of files) {
  const source = read(join(repo, from));
  if (process.argv.includes('--check')) {
    let copy;
    try { copy = read(join(out, to)); } catch { copy = Buffer.alloc(0); }
    if (!source.equals(copy)) { console.error(`drift: ${to} is not ${from}`); drifted = true; }
  } else {
    writeFileSync(join(out, to), source);
    console.log(`${to} <- ${from} (${source.length} bytes)`);
  }
}
if (drifted) process.exit(1);
