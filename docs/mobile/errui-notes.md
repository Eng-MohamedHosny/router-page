# Error screen UI (task C of the ZTE short-body fix)

- `RouterErrorPageState.scheme` keeps the failed page's scheme; `offersHttps` = scheme `http`
  and variant `CantReach` or `BadResponse` (Wi-Fi, VPN, permission, WebView and out-of-scope pages: https cannot help).
- Second action row under Try again / Edit router: "Open https" (when offered) and "Copy report".
- "Open https" = `AppController.openHttps()`: same host and path, port dropped, same tab, saved
  router id kept (the sign-in engine still decides what may be sent).
- "Copy report" = the existing `copyDiagnostics()` (same text, same toast).
- The error screen uses `BrowserTopBar` with `PageSecurity.Error` (ERROR badge, red line):
  pill edits the address, badge opens diagnostics, tabs button opens the switcher.
- Start field hint: board says "Enter the IP of your router — e.g. 192.168.1.1" (cut off on phones).
  "Router IP, e.g. 192.168.1.1" still cut off at 360 dp, so it is now "e.g. 192.168.1.1".
- Open: bad-response copy is unchanged (separate task); no device/emulator check of the taps,
  keyboard or status-bar inset on the error screen.
