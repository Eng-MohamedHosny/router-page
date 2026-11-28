#!/usr/bin/env node
/**
 * Generate an Ed25519 release signing keypair for the Router Page auto-updater.
 *
 * Usage:
 *   node scripts/release-keygen.mjs --out <path-outside-git-repo.key> [--encrypt]
 *
 * Rules (docs/auto-update-design.md §9):
 *  - Refuses to write inside any git work tree.
 *  - Refuses to overwrite an existing file (`wx`).
 *  - Supports passphrase-encrypted PKCS#8 (`--encrypt`, or `ROUTERPAGE_KEY_PASSPHRASE`).
 *  - Prints the keyId and base64 public key snippet to paste into `packaging/update-keys.json`.
 */
import { execFileSync } from 'node:child_process';
import readline from 'node:readline';
import { generateSigningKeyPair, writePrivateKeySafely } from './lib/release-sign.cjs';

function parseArgs(argv) {
  const out = { outPath: '', encrypt: false, help: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--help' || a === '-h') out.help = true;
    else if (a === '--encrypt') out.encrypt = true;
    else if (a === '--out' || a === '-o') out.outPath = argv[++i] ?? '';
    else if (a.startsWith('--out=')) out.outPath = a.slice('--out='.length);
    else throw new Error(`Unknown argument: ${a}`);
  }
  return out;
}

function detectGitRoot() {
  try {
    return execFileSync('git', ['rev-parse', '--show-toplevel'], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
  } catch {
    return undefined;
  }
}

function promptHidden(promptText) {
  return new Promise((resolve, reject) => {
    if (!process.stdin.isTTY) {
      reject(new Error('Cannot prompt for passphrase without a TTY; set ROUTERPAGE_KEY_PASSPHRASE instead'));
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
  if (args.help || !args.outPath) {
    console.log('Usage: node scripts/release-keygen.mjs --out <path-outside-repo.key> [--encrypt]');
    process.exit(args.help ? 0 : 1);
  }

  let passphrase = process.env.ROUTERPAGE_KEY_PASSPHRASE || '';
  if (args.encrypt && !passphrase) {
    const first = await promptHidden('Enter PKCS#8 passphrase: ');
    const second = await promptHidden('Confirm passphrase: ');
    if (!first) throw new Error('Passphrase cannot be empty when --encrypt is used');
    if (first !== second) throw new Error('Passphrases did not match');
    passphrase = first;
  }

  const kp = generateSigningKeyPair({ passphrase: passphrase || undefined });
  const saved = writePrivateKeySafely(args.outPath, kp.privateKeyPem, { gitRoot: detectGitRoot() });

  console.log(`\nSaved ${kp.encrypted ? 'encrypted ' : ''}Ed25519 private key to:\n  ${saved}\n`);
  console.log('Keep that private key OUTSIDE git and back it up securely.');
  console.log('Paste the following into browser/packaging/update-keys.json:\n');
  console.log(JSON.stringify({ [kp.keyId]: kp.publicKeyBase64 }, null, 2));
  console.log(`\nkeyId: ${kp.keyId}`);
}

main().catch((err) => {
  console.error(`release-keygen error: ${err.message}`);
  process.exit(1);
});
