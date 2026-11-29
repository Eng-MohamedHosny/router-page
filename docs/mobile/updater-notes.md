# Android update notifier

The app only **tells** the user about a newer version. It never downloads or installs by itself: no `REQUEST_INSTALL_PACKAGES`, no `POST_NOTIFICATIONS`, no background workers.

## What the app does
- On start, at most once every 24 h (a failed try counts), and only with Settings → General → "Check for updates" on (default): `GET https://api.github.com/repos/<UPDATE_REPO>/releases?per_page=20`.
- About → "Check for updates" asks at once, ignoring the 24 h limit, "Later" and the switch.
- Newer version found: a dialog with Download (opens the APK link in the browser), Release notes and Later (that version is not offered again by itself).
- Any failure means "no update"; only the About row says "Couldn't check".
- `UPDATE_REPO` is a `buildConfigField` in `mobile-app/app/build.gradle.kts`: `Eng-MohamedHosny/router-page`. Debug builds check too. The unit tests use a fake fetch.
- Code: `update/` (parser, rules, fetch), `ui/app/UpdatePrompt.kt`.

## Publishing an Android release
Everything lives in the project's one public repo, `Eng-MohamedHosny/router-page`: code, desktop and Android releases.

1. Set `versionName` (plain `x.y.z`) in `mobile-app/app/build.gradle.kts`. `versionCode` follows it: major * 10000 + minor * 100 + patch.
2. `node mobile-app/tools/release-android.mjs` builds, checks the APK is signed with the release key (never the debug key), and writes `mobile-app/dist/RouterPage-<version>-android.apk`.
3. `node mobile-app/tools/release-android.mjs --publish` also creates the release `android-v<version>` with `--latest=false`.

## Rules
- **Tag:** `android-v<major>.<minor>.<patch>`. Other tags (`desktop-v...`) are ignored.
- **Asset:** one file ending in `-android.apk`. If the highest Android release has none, the app offers nothing (not even an older one).
- **Not a draft or pre-release:** the app ignores both.
- **Always `--latest=false`.** The desktop updater reads `releases/latest/download/latest-<channel>.json` from the same repo, so only desktop releases may be "latest".
- The app reads only 20 releases (one API page), desktop ones included. Keep the newest Android release among them.
- The release notes shown in the dialog are the first 8 lines / 400 characters, as plain text.
- **Signing:** the release key is the owner's (`C:\Users\emoha\routerpage-signing\android-release.jks`), wired through `~/.gradle/gradle.properties` (`rpReleaseStoreFile`, `rpReleaseStorePassword`, `rpReleaseKeyAlias`, `rpReleaseKeyPassword`). Without them release builds fall back to the debug key and the script refuses to publish. Lose the key and no update can ever install over existing installs.
