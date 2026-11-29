#!/usr/bin/env node
/**
 * Sign BOTH Modern and Legacy Router Page release manifests (docs/auto-update-design.md §1, §2, §9).
 *
 * Usage:
 *   node scripts/release-sign.mjs --key <path.key> [--version X.Y.Z] [--repo owner/repo]
 *                                 [--release-dir <dir>] [--modern-dir <dir>] [--legacy-dir <dir>]
 *                                 [--out <dir>] [--key-id <id>]
 *
 * The private key path comes ONLY from `--key` or `ROUTERPAGE_UPDATE_KEY`.
 * Refuses to emit only one channel: both modern and legacy portable (.zip) and installer (.exe)
 * artifacts must exist.
 */
import fs from 'node:fs';
import path from 'node:path';
import readline from 'node:readline';
import { appDir, releaseDir } from './lib/channels.cjs';
import { loadPrivateKey, signBothChannels } from './lib/release-sign.cjs';

function parseArgs(argv) {
  const out = {
    keyPath: process.env.ROUTERPAGE_UPDATE_KEY || '',
    version: '',
    repo: process.env.UPDATE_REPO || '',
    releaseRoot: '',
    modernDir: '',
    legacyDir: '',
    outDir: '',
    keyId: '',
    tagStyle: 'desktop',
    help: false,
  };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--help' || a === '-h') out.help = true;
    else if (a === '--key' || a === '-k') out.keyPath = argv[++i] ?? '';
    else if (a === '--version' || a === '-v') out.version = argv[++i] ?? '';
    else if (a === '--repo') out.repo = argv[++i] ?? '';
    else if (a === '--release-dir') out.releaseRoot = argv[++i] ?? '';
    else if (a === '--modern-dir') out.modernDir = argv[++i] ?? '';
    else if (a === '--legacy-dir') out.legacyDir = argv[++i] ?? '';
    else if (a === '--out' || a === '-o') out.outDir = argv[++i] ?? '';
    else if (a === '--key-id') out.keyId = argv[++i] ?? '';
    else if (a === '--tag-style') out.tagStyle = argv[++i] ?? '';
    else throw new Error(`Unknown argument: ${a}`);
  }
  return out;
}

function promptHidden(promptText) {
  return new Promise((resolve, reject) => {
    if (!process.stdin.isTTY) {
      reject(new Error('Encrypted key requires ROUTERPAGE_KEY_PASSPHRASE in non-interactive shells'));
      return;
    }
    process.stdout.write(promptText);
    const rl = readline.createInterface({ input: process.stdin, output: process.stdout, terminal: true });
    rl._writeToOutput = () => {};
    rl.question('', (answer) => {
      rl.close();
      process.stdout.write('\n');
      resolve(answer);
    });
  });
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (args.help) {
    console.log(
      'Usage: node scripts/release-sign.mjs --key <path.key> [--version X.Y.Z] [--repo owner/repo] [--release-dir <dir>] [--out <dir>] [--tag-style desktop|legacy]',
    );
    process.exit(0);
  }
  if (!args.keyPath) {
    throw new Error('Private key path is required via --key <path> or ROUTERPAGE_UPDATE_KEY');
  }
  if (!fs.existsSync(args.keyPath)) {
    throw new Error(`Private key file not found: ${args.keyPath}`);
  }

  const pkg = JSON.parse(fs.readFileSync(path.join(appDir, 'package.json'), 'utf8'));
  const version = args.version || pkg.version;
  const modernDir = args.modernDir || (args.releaseRoot ? path.join(args.releaseRoot, 'modern') : releaseDir('modern'));
  const legacyDir = args.legacyDir || (args.releaseRoot ? path.join(args.releaseRoot, 'legacy') : releaseDir('legacy'));
  const outDir = args.outDir || (args.releaseRoot || path.dirname(modernDir));

  const pem = fs.readFileSync(args.keyPath, 'utf8');
  const isEncrypted = pem.includes('BEGIN ENCRYPTED PRIVATE KEY');
  let passphrase = process.env.ROUTERPAGE_KEY_PASSPHRASE || undefined;
  if (isEncrypted && !passphrase) {
    passphrase = await promptHidden('Enter private key passphrase: ');
  }
  const privateKey = loadPrivateKey(pem, passphrase);
  // desktop: `desktop-v<ver>` in the code repo (0.1.1+ clients). legacy: `v<ver>`, only for the old
  // router-page-releases bridge that 0.1.0 clients read.
  if (args.tagStyle !== 'desktop' && args.tagStyle !== 'legacy') throw new Error('--tag-style must be desktop or legacy');
  const tagPrefix = args.tagStyle === 'legacy' ? 'v' : 'desktop-v';

  const result = await signBothChannels({
    modernDir,
    legacyDir,
    version,
    privateKey,
    keyId: args.keyId || undefined,
    repo: args.repo || undefined,
    tagPrefix,
    outDir,
  });

  console.log(`\nSigned Router Page v${version} with keyId "${result.keyId}".\n`);
  console.log(`Upload ALL 6 files to GitHub release tag ${tagPrefix}${version}${args.repo ? ` in ${args.repo}` : ''}:`);
  console.log(`  1. ${result.modernEnvelopePath}`);
  console.log(`  2. ${result.legacyEnvelopePath}`);
  console.log(`  3. ${result.modernAssets.installer.path}`);
  console.log(`  4. ${result.modernAssets.portable.path}`);
  console.log(`  5. ${result.legacyAssets.installer.path}`);
  console.log(`  6. ${result.legacyAssets.portable.path}`);
}

main().catch((err) => {
  console.error(`release-sign error: ${err.message}`);
  process.exit(1);
});
