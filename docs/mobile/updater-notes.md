# Android update notifier

The app only **tells** the user about a newer version. It never downloads or installs by itself: no `REQUEST_INSTALL_PACKAGES`, no `POST_NOTIFICATIONS`, no background workers.

## What the app does
- On start, at most once every 24 h (a failed try counts), and only with Settings → General → "Check for updates" on (default): `GET https://api.github.com/repos/<UPDATE_REPO>/releases?per_page=20`.
- About → "Check for updates" asks at once, ignoring the 24 h limit, "Later" and the switch.
- Newer version found: a dialog with Download (opens the APK link in the browser), Release notes and Later (that version is not offered again by itself).
- Any failure means "no update"; only the About row says "Couldn't check".
- `UPDATE_REPO` is a `buildConfigField` in `mobile-app/app/build.gradle.kts`: `Eng-MohamedHosny/router-page-releases`. Debug builds check too. The unit tests use a fake fetch.
- Code: `update/` (parser, rules, fetch), `ui/app/UpdatePrompt.kt`.

## Publishing an Android release
1. In `mobile-app/app/build.gradle.kts`, raise `versionCode` (it alone decides what is newer) and set `versionName`.
2. Build the release APK (`./gradlew assembleRelease`) and name it so that it ends in `-small.apk`, for example `router-page-0.1.0-small.apk`.
3. Publish it in the **public** repo `Eng-MohamedHosny/router-page-releases` (releases only, never source):

```
gh release create "android-v0.1.0+7" router-page-0.1.0-small.apk \
  --repo Eng-MohamedHosny/router-page-releases \
  --title "Router Page for Android 0.1.0" \
  --notes "- What changed" \
  --latest=false
```

## Rules
- **Tag:** `android-v<versionName>+<versionCode>`, matching the APK. Other tags are ignored.
- **Asset:** one file ending in `-small.apk`. If the highest Android release has none, the app offers nothing (not even an older one).
- **Not a draft or pre-release:** the app ignores both.
- **Always `--latest=false`** (web page: untick "Set as the latest release"). The desktop updater shares this repo and reads `releases/latest/download/latest-<channel>.json`; an Android release marked latest would break its check.
- The app reads only 20 releases (one API page), desktop ones included. Keep the newest Android release among them.
- The release notes shown in the dialog are the first 8 lines / 400 characters, as plain text.
- **Same signing key as the installed app**, or Android refuses the update. Release builds are still signed with `mobile-app/signing/debug.keystore`; moving to the owner's release key means one uninstall and reinstall.
