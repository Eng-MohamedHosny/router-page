# Router Page for Android

Opens old ISP router admin pages that current mobile browsers refuse. The binding plan is
`docs/mobile/android-plan.md`; what the M0 spike proved is in `docs/mobile/m0-findings.md`.

## How it works
- The system WebView is pointed at an in-app proxy on `127.0.0.1` (`ProxyController`, no direct
  fallback). The proxy asks for a per-launch credential.
- Only private LAN addresses are reachable.
- For https, the proxy answers the WebView with a certificate from a throwaway in-memory CA and
  speaks the router's old TLS itself with Bouncy Castle's `bctls`.
- `onReceivedSslError` proceeds only for the exact certificate the proxy minted for that host.

## Layout
```
app/src/main/java/io/github/engmohamedhosny/routerpage/
  App.kt          Application + the proxy/ProxyController singleton
  proxy/          proxy server, CONNECT/forward handlers, scope, TLS ladder, ephemeral CA (no Android imports)
  web/            WebView settings, client (auth + certificate policy), session wipe
  signin/         the MessageChannel handshake spike (dummy payload only)
  ui/, debug/     the M0 debug screen and device report
app/src/test/     JVM unit tests and the mock routers
tools/m0-gates.sh emulator gate runs
```

## Build and test
Needs JDK 21 (`JAVA_HOME`) and the Android SDK with platform 36 (`ANDROID_HOME`).

```
./gradlew testDebugUnitTest assembleRelease
./gradlew mockRouter                # mock routers on 127.0.0.1 (an emulator reaches them at 10.0.2.2)
tools/m0-gates.sh <serial> <out-dir> http https frames ...
```

`mockRouter` ports: 18080 http (307 to https), 18443 https (silent on TLS 1.3, then TLS 1.0
without RFC 5746), 18444 the same without the silent front, 18445 3DES only.

The release build is signed with the debug key for now; the real key is the owner's and is never
committed.

## Debug test hooks
Debug builds accept these `am start` extras (release builds ignore the intent):
`url`, `rp.deviceReport`, `rp.proxyAuthFault` (`wrongRealm` | `wrongPassword`), `rp.channelProbe`,
`rp.channelOrigins`, `rp.allowLoopback`.
