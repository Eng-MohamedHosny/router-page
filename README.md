<div align="center">

<img src="browser/build/icon.svg" width="112" alt="Router Page icon">

# Router Page

**The browser that opens your router's settings page, even when Chrome refuses.**

<a href="https://github.com/Eng-MohamedHosny/router-page/releases/download/desktop-v0.1.0/RouterPage-0.1.0-windows-x64-setup.exe"><img src="https://img.shields.io/badge/Windows%2010%20%2F%2011-Download%2064--bit-0078D4?style=for-the-badge&logo=data:image/svg%2bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZmlsbD0id2hpdGUiIGQ9Ik0zIDUuMSAxMC40IDR2Ny4ySDN6TTExLjQgMy45IDIxIDIuNXY4LjdoLTkuNnpNMyAxMi4yaDcuNHY3LjJMMyAxOC4zek0xMS40IDEyLjJIMjF2OC43bC05LjYtMS40eiIvPjwvc3ZnPg==" alt="Download for Windows 10/11 (64-bit)"></a>
<a href="https://github.com/Eng-MohamedHosny/router-page/releases/download/desktop-v0.1.0/RouterPage-0.1.0-windows-x86-setup.exe"><img src="https://img.shields.io/badge/Windows%207%20%2F%208-Download%2032--bit-5E6C84?style=for-the-badge&logo=data:image/svg%2bxml;base64,PHN2ZyB4bWxucz0iaHR0cDovL3d3dy53My5vcmcvMjAwMC9zdmciIHZpZXdCb3g9IjAgMCAyNCAyNCI+PHBhdGggZmlsbD0id2hpdGUiIGQ9Ik0zIDUuMSAxMC40IDR2Ny4ySDN6TTExLjQgMy45IDIxIDIuNXY4LjdoLTkuNnpNMyAxMi4yaDcuNHY3LjJMMyAxOC4zek0xMS40IDEyLjJIMjF2OC43bC05LjYtMS40eiIvPjwvc3ZnPg==" alt="Download for Windows 7/8 (32-bit)"></a>
<a href="https://github.com/Eng-MohamedHosny/router-page/releases/download/android-v0.1.0/RouterPage-0.1.0-android.apk"><img src="https://img.shields.io/badge/Android-Download%20APK-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Download for Android"></a>

<sub>The buttons download the installer directly. Portable ZIPs and older versions are on the <a href="https://github.com/Eng-MohamedHosny/router-page/releases">Releases</a> page.</sub>

<br>

<img src="docs/readme/compat.svg" width="860" alt="Chrome, Edge, Brave and Firefox can't open an old router admin page; Router Page opens it">

</div>

## The problem

Many ISP routers still serve their admin page over **old TLS (1.0/1.1), weak ciphers or self-signed certificates**. Every modern browser blocks those pages with security errors such as `ERR_SSL_VERSION_OR_CIPHER_MISMATCH`, so you can't change your own Wi-Fi password or settings.

**Router Page** opens them. It only connects to addresses on your local network, so the old protocols it allows never reach the internet.

<div align="center">
<img src="docs/readme/how-it-works.svg" width="860" alt="How it works: join your router's network, open Router Page, the admin page opens">
</div>

## Screenshots

<table>
  <tr>
    <td width="68%" align="center"><img src="docs/readme/windows.png" alt="Router Page on Windows"><br><sub><b>Windows</b></sub></td>
    <td width="16%" align="center"><img src="docs/readme/android-start.png" alt="Router Page on Android"><br><sub><b>Android</b></sub></td>
    <td width="16%" align="center"><img src="docs/readme/android-about.png" alt="About screen on Android"><br><sub><b>About</b></sub></td>
  </tr>
</table>

## Features

| | |
|---|---|
| 🔓 **Opens blocked router pages** | Legacy TLS 1.0–1.2, old ciphers and self-signed certificates |
| 🏠 **Local network only** | 192.168.x.x, 10.x.x.x and other private addresses; nothing on the internet is reachable |
| 📡 **Finds your router** | Detects the router on your network and keeps a list of your routers with their status |
| 🔑 **Saved sign-in** | Optional, encrypted on your device |
| 🗂️ **A real browser** | Tabs, find on page, zoom and downloads |
| 🎨 **Looks good** | Light and dark themes, three colour schemes, English and Arabic |
| 🔄 **Safe updates** | Tells you when a new version is out; updates are signed |

## Download

Get the latest version from **[Releases](https://github.com/Eng-MohamedHosny/router-page/releases)**.

| Platform | File |
|---|---|
| Windows 10/11 (64-bit) | `RouterPage-<version>-windows-x64-setup.exe` (installer) or `-windows-x64-portable.zip` |
| Windows 7/8 or 32-bit | `RouterPage-<version>-windows-x86-setup.exe` or `-windows-x86-portable.zip` |
| Android 7.0+ | `RouterPage-<version>-android.apk` |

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

<a href="https://github.com/Eng-MohamedHosny"><img src="https://github.com/Eng-MohamedHosny.png" width="56" align="left" style="border-radius:50%" alt=""></a>

Created by **Eng. Mohamed Hosny**<br>
[GitHub](https://github.com/Eng-MohamedHosny) · [LinkedIn](https://www.linkedin.com/in/eng-mohamedhosny)
