# P-UX notes (sheets, motion, tab swipe/undo, address editing, suggestions, onboarding fields)

Branch `mobile/pux-finish` = P-UX (`t3/75fb9488`) merged onto main with P-3D. StartScreen auto-merged
(3D hero + suggestion chips both kept). Snapshots re-recorded: `start_light`, `start_dark`,
`address_editing_dark` (the start page now shows 2 chips instead of 3: only opened/found addresses, no
"common" list).

## Verified
- JVM: 203/203 targeted (Motion, Navigator, PageModel, PendingClose, all *ScreenshotTest with Roborazzi verify),
  debug + release build OK (release 3,549,892 B). On the PC before the move: 224/224 UI unit + Roborazzi.
- Revyl cloud Android emulator (2026-11-28, build `pux-3e1160f-debug`), videos in `docs/mobile/pux/`:
  - onboarding 1→5, typed IP, "Remember sign-in" shows user + password fields, Save and open stores it
    (Vault path as Add router), "You're all set" → Open router → error page for the unreachable test IP;
  - address bar: tap the pill on the start page → focused field over a dimmed page, typing works, back cancels;
  - tabs: swipe a card off → "Closed New tab · Undo" bar; Undo brings it back in place; a second close commits;
  - menu sheet opens with motion and a drag down dismisses it.

## Not done / follow-ups
- `SignInFlowTest` (instrumented, needs the m3wire mock classpath + an emulator): no KVM on the instabox
  machine. Run it once when an emulator or the owner's phone is available (steps in `m3wire-notes.md`).
- The error screen has its own top bar: tapping the address there does nothing (no edit, no tabs button).
  Folded into the error-screen task (ZTE C).
- Start-field placeholder cut off ("Enter the IP of your router — e.g"), on main too: same task.
- Undo bar lasts 3 s (`UNDO_MS`); fine by hand, too short for scripted taps on Revyl (use coordinates).
