# Desktop auto-update — owner release guide

Router Page's desktop updater uses signed manifests hosted on a separate **public releases-only** GitHub repository so the main source repository stays private.

By default, `UPDATE_REPO` is empty and `browser/packaging/update-keys.json` is `{}`, so updates are disabled in unconfigured builds.

---

## One-time setup

### 1. Create the public releases-only repository
Create a new **public** GitHub repository (for example, `Eng-MohamedHosny/router-page-releases`) with just a README. Never push source code or secrets to it — it holds only GitHub Releases and their attached binaries/manifests.

### 2. Generate the signing keypair (outside the git repo)
On your release PC, run:

```bash
cd browser
node scripts/release-keygen.mjs --out "C:\Users\<you>\routerpage-signing\update-v1.key" --encrypt
```

- Pick a path **outside** any git repository (`release-keygen.mjs` refuses to write inside a git work tree or overwrite an existing key).
- Use `--encrypt` so the private key is stored as passphrase-encrypted PKCS#8. Back it up in a password manager / offline backup.
- Copy the printed JSON snippet (`{ "<keyId>": "<base64-public-key>" }`).

### 3. Configure the public key and `UPDATE_REPO`
1. Paste the printed key entry into `browser/packaging/update-keys.json` and commit it:
   ```json
   {
     "rp-xxxxxxxxxxxxxxxx": "<base64-spki-public-key>"
   }
   ```
2. When building release bundles, pass `UPDATE_REPO` in the environment (matching the exact GitHub `<owner>/<repo>` casing):
   - PowerShell:
     ```powershell
     $env:UPDATE_REPO = "Eng-MohamedHosny/router-page-releases"
     ```
   - bash:
     ```bash
     export UPDATE_REPO="Eng-MohamedHosny/router-page-releases"
     ```

---

## Publishing a release (`vX.Y.Z`)

Use a strict `MAJOR.MINOR.PATCH` version (no prerelease suffix) in `browser/package.json`.

### 1. Build both channels on Windows
From `browser/` with `UPDATE_REPO` set:

```powershell
$env:UPDATE_REPO = "Eng-MohamedHosny/router-page-releases"
npm run dist:modern
npm run dist:legacy
```

This produces 4 release assets (`x64` is the modern channel, `x86` the legacy one, for Windows 7/8 and 32-bit Windows):
- `release/modern/RouterPage-X.Y.Z-x64-setup.exe`
- `release/modern/RouterPage-X.Y.Z-x64-portable.zip`
- `release/legacy/RouterPage-X.Y.Z-x86-setup.exe`
- `release/legacy/RouterPage-X.Y.Z-x86-portable.zip`

### 2. Sign both channel manifests
```powershell
node scripts/release-sign.mjs `
  --key "C:\Users\<you>\routerpage-signing\update-v1.key" `
  --repo "Eng-MohamedHosny/router-page-releases"
```
(You can also pass `--release-dir <dir>` if `ROUTERPAGE_RELEASE_DIR` was used, or set `ROUTERPAGE_UPDATE_KEY` instead of `--key`.)

This writes:
- `latest-modern.json`
- `latest-legacy.json`

> **Note:** Every GitHub release **must** include both `latest-modern.json` and `latest-legacy.json` (`release-sign.mjs` refuses to emit only one). For a single-channel hotfix, re-upload the unchanged channel's envelope alongside the updated one.

### 3. Upload and publish on GitHub
1. In your public releases-only repo, create a new release with tag **`vX.Y.Z`** (must match `v` + `version` in `package.json`).
2. Attach **all 6 files**:
   - `latest-modern.json`
   - `latest-legacy.json`
   - `RouterPage-X.Y.Z-x64-setup.exe`
   - `RouterPage-X.Y.Z-x64-portable.zip`
   - `RouterPage-X.Y.Z-x86-setup.exe`
   - `RouterPage-X.Y.Z-x86-portable.zip`
3. Write release notes and click **Publish release** (mark as Latest).

---

## Key rotation
To rotate keys without breaking existing users:
1. Generate a new keypair with `release-keygen.mjs`.
2. Add the new `keyId` alongside the old one in `browser/packaging/update-keys.json` and ship a release signed with the old key first (so installed clients learn the new public key).
3. On subsequent releases, sign with the new key. Once users have upgraded, you can remove the old key from `update-keys.json`.
