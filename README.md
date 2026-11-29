# Router Page

**A browser built for one job: opening your router's settings page.**

Many ISP routers still serve their admin page over old TLS (1.0/1.1), weak ciphers or self-signed certificates. Modern browsers block those pages with security errors, so you can't reach your own router. Router Page opens them safely: it only talks to addresses on your local network, so the old protocols it allows never reach the internet.

## Download

Get the latest version from **[Releases](https://github.com/Eng-MohamedHosny/router-page/releases)**.

| Platform | File |
|---|---|
| Windows 10/11 (64-bit) | `RouterPage-<version>-windows-x64-setup.exe` (installer) or `-windows-x64-portable.zip` |
| Windows 7/8 or 32-bit | `RouterPage-<version>-windows-x86-setup.exe` or `-windows-x86-portable.zip` |
| Android 7.0+ | `RouterPage-<version>-android.apk` |

Both apps check for updates themselves and only tell you when there is one. Updates are signed: Windows builds verify an Ed25519 signature, and Android only installs an update signed with the same key.

## Features

- Opens router pages that Chrome, Edge and Firefox refuse (legacy TLS 1.0–1.2, old ciphers, self-signed certificates)
- Local addresses only (192.168.x.x, 10.x.x.x, …): nothing on the internet is reachable through it
- Finds your router on the network and remembers your routers
- Optional saved sign-in, stored encrypted on your device
- Tabs, find on page, zoom, downloads
- Light and dark themes, English and Arabic

## Repository layout

| Folder | What it is |
|---|---|
| `browser/` | Windows desktop app (Electron, TypeScript) |
| `mobile-app/` | Android app (Kotlin, Jetpack Compose) |
| `docs/` | Design notes, specs and project status |

## Building from source

**Windows app**

```sh
cd browser
npm run install:modern
npm run build
npm test
```

**Android app** (JDK 17+, Android SDK 36)

```sh
cd mobile-app
./gradlew testDebugUnitTest assembleDebug
```

Release builds are signed with keys that are not in this repository.

## Author

Created by **Eng. Mohamed Hosny**: [GitHub](https://github.com/Eng-MohamedHosny)
