#!/usr/bin/env node
// Builds and publishes an Android release in the project's one repo (docs/mobile/updater-notes.md).
//
//   node tools/release-android.mjs            build + check + copy to dist/ (no publishing)
//   node tools/release-android.mjs --publish  ... and create the GitHub release (asks gh, never --latest)
//
// Names: tag android-v<version>, asset RouterPage-<version>-android.apk. The version is versionName in
// app/build.gradle.kts. Refuses an APK signed with the debug key: the release key lives outside the repo
// (~/.gradle/gradle.properties rpRelease*), see mobile-app/README.md.
import { execFileSync } from 'node:child_process';
import { copyFileSync, mkdirSync, readFileSync, writeFileSync, existsSync, readdirSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = join(dirname(fileURLToPath(import.meta.url)), '..');
const REPO = 'Eng-MohamedHosny/router-page';
const gradle = readFileSync(join(root, 'app/build.gradle.kts'), 'utf8');
const version = /versionName = "(\d+\.\d+\.\d+)"/.exec(gradle)?.[1];
if (!version) throw new Error('versionName in app/build.gradle.kts must be plain x.y.z');
const publish = process.argv.includes('--publish');
const win = process.platform === 'win32';
const run = (cmd, args, opts = {}) => execFileSync(cmd, args, { cwd: root, stdio: 'inherit', shell: win, ...opts });

run(win ? `"${join(root, 'gradlew.bat')}"` : join(root, 'gradlew'), ['-q', 'assembleRelease']);
const apk = join(root, 'app/build/outputs/apk/release/app-release.apk');

// the debug key's certificate must not sign a published build
const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT;
const tools = sdk && join(sdk, 'build-tools');
const latest = tools && existsSync(tools) ? readdirSync(tools).sort().pop() : null;
const apksigner = latest ? join(tools, latest, win ? 'apksigner.bat' : 'apksigner') : null;
if (apksigner) {
  const certs = execFileSync(win ? `"${apksigner}"` : apksigner, ['verify', '--print-certs', win ? `"${apk}"` : apk], { shell: win }).toString();
  if (/CN=Android Debug/i.test(certs)) throw new Error('signed with the debug key: set rpRelease* in ~/.gradle/gradle.properties');
  console.log(certs.split('\n').find((l) => l.includes('certificate DN')));
} else {
  console.warn('apksigner not found (set ANDROID_HOME): the signing key was NOT checked');
  if (publish) throw new Error('refusing to publish without checking the signing key');
}

const dist = join(root, 'dist');
mkdirSync(dist, { recursive: true });
const name = `RouterPage-${version}-android.apk`;
copyFileSync(apk, join(dist, name));
console.log(`dist/${name}`);

if (publish) {
  const tag = `android-v${version}`;
  run('gh', ['release', 'create', tag, join(dist, name), '--repo', REPO, '--title', `Router Page for Android ${version}`,
    '--generate-notes', '--latest=false']);

  // the README's "Download APK" button links straight to the newest APK
  const readme = join(root, '..', 'README.md');
  const text = readFileSync(readme, 'utf8');
  const next = text.replace(/releases\/download\/android-v[0-9.]+\/RouterPage-[0-9.]+-android\.apk/g,
    `releases/download/${tag}/${name}`);
  if (next !== text) {
    writeFileSync(readme, next);
    console.log('README.md: the Android download button now points to', tag, '(commit and push it)');
  }
}
