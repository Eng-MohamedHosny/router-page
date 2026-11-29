# About, Help, Privacy, Licences, General

- Screens: `ui/screens/settings/InfoScreens.kt` (new) and `AboutScreen` in `SettingsScreens.kt`.
  Wording: `res/values/strings_info.xml` (English only).
- Navigation: `screenFor(...)` in `ui/app/Navigator.kt`. The menu's "Help and feedback" opens Help.
- General holds only the welcome tour: the app has no zoom default, and the splash choice is debug only.
- Author links: `AuthorLink`, opened with `ExternalLinks` (ACTION_VIEW). No email address anywhere.
- "Copy report" is the existing `copyDiagnostics` (current tab; with no router open it says plain HTTP).
- Privacy says what the code does: a password does go to its own router (unencrypted over plain http),
  and recent addresses stay until "Clear browsing data". Keep the text true when that changes.
- Licences: `ShippedLicences` is a hand-kept list; add to it with every new dependency or asset.
  The 3D credit is the one embedded in `assets/r3d/router.glb`. Full licence texts are not bundled
  yet (Apache 2.0, MIT and OFL ask for them): worth doing before a public release.
