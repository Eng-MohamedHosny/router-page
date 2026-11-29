# Desktop auto-update: release guide

Router Page for Windows updates itself from signed manifests published as GitHub Releases of the code repo, **`Eng-MohamedHosny/router-page`**. Desktop releases are tagged `desktop-v<version>`; Android releases (`android-v…`) live in the same repo.

How it works for users: the app checks once a day (Settings → About → Updates, on by default). When a newer signed release exists it shows a notice; nothing downloads until the user clicks **Download**. Installed builds then upgrade silently and relaunch. Portable builds download the zip and open its folder.

---

## One-time setup (done 2026-11-29)
- **Signing key:** encrypted Ed25519 private key, kept OFF the repo. keyId `rp-aab6728a267e7e64`. The owner keeps a backup in 1Password.
- **Public key:** committed in `browser/packaging/update-keys.json`.
- **Feed repo:** `npm run dist:*` bakes `Eng-MohamedHosny/router-page` into release builds (`RELEASE_UPDATE_REPO` in `browser/scripts/channel.mjs`; `UPDATE_REPO` in the environment overrides it). Dev and e2e builds have no repo, so tests never reach GitHub.

---

## Publishing a desktop release

Use a strict `MAJOR.MINOR.PATCH` version in `browser/package.json`.

### 1. Build both channels on Windows (from `browser/`)
```powershell
npm run dist:modern
npm run dist:legacy
```
This produces:
- `release/modern/RouterPage-X.Y.Z-windows-x64-setup.exe`
- `release/modern/RouterPage-X.Y.Z-windows-x64-portable.zip`
- `release/legacy/RouterPage-X.Y.Z-windows-x86-setup.exe`
- `release/legacy/RouterPage-X.Y.Z-windows-x86-portable.zip`

x64 is the 64-bit build for Windows 10/11. x86 is the 32-bit build for Windows 7/8 and 32-bit Windows (internal channel id `legacy`).

### 2. Sign both channel manifests
```powershell
$env:ROUTERPAGE_KEY_PASSPHRASE = "<passphrase>"   # or let the script prompt
node scripts/release-sign.mjs --key "C:\Users\<you>\routerpage-signing\update-v1.key" --repo Eng-MohamedHosny/router-page
```
This writes `release/latest-modern.json` and `release/latest-legacy.json`, signed for tag `desktop-vX.Y.Z`. A release must always carry both.

### 3. Publish on GitHub
Create release **`desktop-vX.Y.Z`** in `Eng-MohamedHosny/router-page`, attach all 6 files, and mark it **Latest**. The app reads `releases/latest/download/latest-<channel>.json`, so:
- **Desktop releases must be the Latest release.**
- **Every Android release must be published with `--latest=false`.** Otherwise desktop builds stop seeing updates.

After `gh release create`, check that all 6 assets are listed and that the release is not left as a draft. Large uploads can drop on a flaky connection.

---

## History: the 0.1.0 bridge
0.1.0 was published to the separate repo `Eng-MohamedHosny/router-page-releases` with tag `v0.1.0`, and its updater only reads that repo and only accepts `v<version>` tags. 0.1.1 bridges it:
- `desktop-v0.1.1` in `router-page` (normal manifests).
- `v0.1.1` in `router-page-releases`, with manifests signed by `release-sign.mjs --tag-style legacy --repo Eng-MohamedHosny/router-page-releases` (same binaries).

0.1.0 installs update to 0.1.1, which reads `router-page` from then on. Keep `router-page-releases` (archived) while 0.1.0 installs may still be around. Deleting it is the owner's call.

---

## Key rotation
1. Generate a new keypair with `node scripts/release-keygen.mjs --out <path outside git> --encrypt`.
2. Add the new `keyId` next to the old one in `browser/packaging/update-keys.json`, and ship a release signed with the OLD key, so installed clients learn the new public key.
3. Sign later releases with the new key. Once users have upgraded, remove the old key.
