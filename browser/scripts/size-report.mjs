#!/usr/bin/env node
// node scripts/size-report.mjs <modern|legacy>
// Prints (and saves to release/<channel>/size-report.json) the exact sizes of the release artifacts and of
// the unpacked app, plus the biggest files, so size regressions are visible.
import { readdirSync, statSync, writeFileSync, existsSync } from 'node:fs';
import path from 'node:path';
import { channelOf } from './lib/channels.cjs';
import { releaseDir } from './lib/channels.cjs';

const id = process.argv[2];
const ch = channelOf(id);
const rel = releaseDir(id);
if (!existsSync(rel)) {
  console.error(`no release directory for ${id}: run npm run dist:${id}`);
  process.exit(1);
}

function walk(dir, out = []) {
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) walk(p, out);
    else out.push({ file: p, size: statSync(p).size });
  }
  return out;
}

const fmt = (b) => `${(b / 1048576).toFixed(2)} MB (${b.toLocaleString('en-US')} bytes)`;
const artifacts = readdirSync(rel)
  .filter((n) => /\.(zip|7z|exe)$/i.test(n))
  .map((n) => ({ name: n, bytes: statSync(path.join(rel, n)).size }));
const unpackedDirs = readdirSync(rel, { withFileTypes: true }).filter((d) => d.isDirectory() && d.name.endsWith('-unpacked'));
const report = { channel: id, electron: ch.electron, arch: ch.arch, artifacts, unpacked: [] };

console.log(`\n=== size report: ${id} (Electron ${ch.electron} ${ch.arch}) ===`);
for (const a of artifacts) console.log(`  ${a.name.padEnd(44)} ${fmt(a.bytes)}`);
for (const d of unpackedDirs) {
  const files = walk(path.join(rel, d.name));
  const total = files.reduce((n, f) => n + f.size, 0);
  const top = files
    .sort((a, b) => b.size - a.size)
    .slice(0, 8)
    .map((f) => ({ file: path.relative(path.join(rel, d.name), f.file), bytes: f.size }));
  report.unpacked.push({ dir: d.name, files: files.length, bytes: total, top });
  console.log(`  ${d.name}: ${files.length} files, ${fmt(total)} unpacked`);
  for (const t of top) console.log(`      ${t.file.padEnd(40)} ${(t.bytes / 1048576).toFixed(1)} MB`);
}
writeFileSync(path.join(rel, 'size-report.json'), JSON.stringify(report, null, 2));
