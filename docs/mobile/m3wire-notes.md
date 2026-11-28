# M3-wire notes: instrumented sign-in suite (`SignInFlowTest`)

## Root causes found

1. **Modal system ANR dialogs & screen sleep on headless `rp-api36` (the 9 `no view tagged <tag>` failures)**
   - Pulling `/data/local/tmp/rp-missing.png` from the failing run showed **"System UI isn't responding"** (`Close app` / `Wait`, `package="android"`) sitting directly on top of the app's confirmation dialog (`Sign in to basic-plain?`).
   - Subsequent `uiautomator dump` checks on cold-booted `rp-api36` (`-no-snapshot`, `hw.ramSize=2G`, software Vulkan `llvmpipe`, HDD-backed AVD on `F:`) also showed **"Pixel Launcher isn't responding"** and screen sleep (`mCurrentFocus=null`).
   - Whenever a modal system dialog in `package="android"` is focused, UiAutomator's active hierarchy exposes only that dialog (`android:id/alertTitle`, `android:id/aerr_wait`, `android:id/aerr_close`) and hides all views in `io.github.engmohamedhosny.routerpage`.
   - `DebugScreen` (`testTagsAsResourceId = true` on both `Surface` and `ConfirmDialog`) was already emitting the exact `resource-id` values (`rp-add`, `rp-reload`, `rp-confirm-allow`, `rp-confirm-update`, `rp-auth-ok`, etc.); the only two tests that had passed before (`c2` and `z1`) were the only two that never called `RouterHarness.view()` / `click()`.

2. **Real bug in `SignInOrchestrator.findForm()` under cold WebView renderer stalls (first-test `a1` false `NotSupported`)**
   - On the very first WebView page load of a process on a software-rendered emulator (or slow device), `HWUI` took 4.47 s to compile shaders and render the first frame (`Davey! duration=4474ms`), causing the first `evaluate(model.probeScript)` call for `huawei-hg531` to exceed `evaluateTimeoutMs` (2000 ms) and return `null`.
   - Because `now - since` had already exceeded `detectWindowMs` (2500 ms) by the end of that single stalled iteration, `findForm()` exited the loop without ever getting a non-null answer from `huawei-hg531`, then ran `passwordBoxScript` (which succeeded immediately once the renderer warmed up) and falsely emitted `SignInEvent.NotSupported` on a supported HG531 login page.

## Fixes

- **`mobile-app/app/src/androidTest/java/io/github/engmohamedhosny/routerpage/RouterHarness.kt`**
  - `launch()` wakes the screen (`device.wakeUp()`), dismisses the keyguard (`wm dismiss-keyguard`), and clears unrelated system ANR/crash overlays.
  - `view()` polls in 2 s slices up to the existing 20 s timeout (timeout unchanged), keeping the screen awake and dismissing foreign system ANR/crash dialogs (`package="android"`, tapping `android:id/aerr_wait` or `android:id/aerr_close`) while refusing to dismiss any dialog whose `alertTitle` mentions `Router Page` (failing fast with `screenshot("app-anr")` instead).
  - `shows()` dismisses foreign system dialogs before checking `By.res(tag)` so negative assertions cannot falsely pass while covered by a system overlay.
- **`mobile-app/app/src/main/java/io/github/engmohamedhosny/routerpage/signin/SignInOrchestrator.kt`**
  - In `findForm()`, track whether at least one complete probe pass without `evaluate()` timeouts (`value == null`) has completed for the current origin (`probed`). Skip `generic-form` during a pass where an earlier model timed out, start the `detectWindowMs` window once the first complete pass succeeds, and still enforce the `detectMaxMs` (20 s) overall cap.
- **`mobile-app/app/src/test/java/io/github/engmohamedhosny/routerpage/signin/FormSignInTest.kt`**
  - Added `aTimedOutFirstProbeDoesNotSkipAKnownModel` to cover timed-out probes exceeding `detectWindowMs`.

## How to run `SignInFlowTest`

Only run **one emulator at a time** (check `adb devices` first) and avoid running a persistent Gradle daemon at the same time as an emulator on low-RAM hosts (`--no-daemon`).

### 1. Build APKs and mock classpath

From `mobile-app/` in PowerShell:

```powershell
.\gradlew.bat --no-daemon "-Dorg.gradle.jvmargs=-Xmx1536m" mockRouterLibs assembleDebug assembleDebugAndroidTest
```

### 2. Start the JVM sign-in mocks (host `127.0.0.1`, reachable from emulator at `10.0.2.2`)

On Windows, the mock classpath can exceed the process command-line length limit; pass it via a Java `@argfile`:

```powershell
$cp = (Get-Content -Raw "app\build\mock-router\classpath.txt").Trim().Replace('\', '\\')
Set-Content -NoNewline -Path "$env:TEMP\rp-mock.argfile" -Value "-cp `"$cp`""
& "$env:JAVA_HOME\bin\java.exe" "@$env:TEMP\rp-mock.argfile" io.github.engmohamedhosny.routerpage.mock.SignInMockMainKt
```

Wait for `sign-in mocks up: control 18609`.

### 3. Boot one AVD and prepare it

- **API 36 (`rp-api36`):**
  ```powershell
  $env:ANDROID_AVD_HOME = "F:\DevCaches\rp-avd"
  & "$env:ANDROID_HOME\emulator\emulator.exe" -avd rp-api36 -no-window -no-audio -no-snapshot -no-boot-anim
  ```
- **API 24 (`rp-api24`):** pass `-writable-system` so the AVD's WebView 113 `framework-res.apk` overlay is mounted (without it, API 24 falls back to Chrome 69 / WebView 53, which lacks `PROXY_OVERRIDE`):
  ```powershell
  $env:ANDROID_AVD_HOME = "F:\DevCaches\rp-avd"
  & "$env:ANDROID_HOME\emulator\emulator.exe" -avd rp-api24 -writable-system -no-window -no-audio -no-snapshot -no-boot-anim
  ```

After `sys.boot_completed == 1` (plus ~15–20 s for cold-boot I/O to settle on HDD-backed AVDs):

```powershell
adb shell svc power stayon true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
```

### 4. Install and run the suite

```powershell
adb install -r -t app\build\outputs\apk\debug\app-debug.apk
adb install -r -t app\build\outputs\apk\androidTest\debug\app-debug-androidTest.apk
# Wait a few seconds after install on HDD-backed API 36 so package-scan I/O settles.
adb shell am instrument -w -r --no-window-animation `
  -e directDial true `
  -e class io.github.engmohamedhosny.routerpage.SignInFlowTest `
  io.github.engmohamedhosny.routerpage.test/androidx.test.runner.AndroidJUnitRunner
```

Stop the emulator (`adb emu kill`) and the `SignInMockMainKt` JVM process when finished.

## Verified results (2026-11-28)

| Test | `rp-api36` Run 1 (187.8 s) | `rp-api36` Run 2 (205.7 s) | `rp-api24` WebView 113 (156.9 s) |
| --- | --- | --- | --- |
| `a1_hg531RightPasswordSignsInOnceThroughTheForm` | PASS | PASS | PASS |
| `a2_hg531WrongPasswordFailsWithoutARetry` | PASS | PASS | PASS |
| `b1_zyxelRightPasswordSignsInOnce` | PASS | PASS | PASS |
| `b2_zyxelWrongPasswordFailsWithoutARetry` | PASS | PASS | PASS |
| `c1_plainHttpAsksBeforeEverySignIn` | PASS | PASS | PASS |
| `c2_switchingRoutersCancelsThePendingQuestion` | PASS | PASS | PASS |
| `d1_aChangedCertificateAsksAndCanBeTrustedAgain` | PASS | PASS | PASS |
| `e1_basicRightPasswordIsAnsweredOnceAfterTheRedirect` | PASS | PASS | PASS |
| `e2_basicWrongPasswordFailsOnceAndOffersTheDialog` | PASS | PASS | PASS |
| `e3_basicOverPlainHttpAsksFirst` | PASS | PASS | PASS |
| `z1_thePasswordIsInNeitherLogcatNorTheStoredFiles` | PASS | PASS | PASS |
