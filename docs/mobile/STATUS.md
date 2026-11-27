# Router Page Android: status (2026-11-27)

The mobile orchestrator's working memory. Desktop status is in `docs/STATUS.md`; the process is in `docs/ORCHESTRATION.md`.

## Scope
- Only `mobile-app/` and `docs/mobile/`. Another orchestrator works on `browser/` and `docs/` in the same checkout.
- Desktop assets and logic (tokens, router art, sign-in scripts, IE shims) are **copied**, never edited in place.

## Fleet
- Debater: Gemini 4 Neon, thought_level high (provider `antigravity`). The ONE mobile debate thread:
  - `thread:delegated-task:command%3Amcp%3A5b0adc61-3294-4254-90ac-f30171bf1637%3Adelegate-task%3A4c2aa127-0fe8-4a5f-8179-06ddbbaf89cc`
- Implementer: Claude Sonnet 5.5 at effort high (`claudeAgent_2`), in worktrees.

## Toolchain on the dev PC
- Android SDK: `F:\Android\Sdk` (`ANDROID_HOME`); adb on PATH.
- JDK: the Android Studio JBR (`JAVA_HOME`).

## Round 0: plan (AGREED 2026-11-27)
- `docs/mobile/android-plan.md` v2 + §16: Neon said AGREED after 2 rounds.
- **Stack:** native Kotlin + Compose + System WebView.
- **Transport:**
  - ProxyController → an in-app loopback MITM proxy (realm-token 407 auth);
  - upstream: the bctls TLS ladder (no-RI);
  - downstream: bctls TLS 1.2 ECDSA.
- **Networking:** Wi-Fi/Ethernet network binding; strict LAN-only.
- **Credentials:** a MessageChannel credential channel; a Keystore vault.
- **Platform and distribution:** minSdk 24; APK ≤ 12 MB; GitHub APK first, then Play.
- Waiting for the owner's go-ahead. Owner actions for M0–M1:
  - choose the package id;
  - start developer verification;
  - generate the release key.
- Next: M0 spike (hard gates in §14).
