# Integration report: the designer's UI in the real app

The designer's pages (`src/renderer/ui`) hosted by the core (`src/main`), on both channels, contract **v2.1**.

## How to check it again

From `browser/`:
- `npm run e2e:modern` / `e2e:legacy`: includes `test/e2e/app-ui.e2e.ts`, 20 tests on the real pages (default `ROUTERPAGE_UI=auto`) against mock routers on loopback.
  - It also runs against a packaged build with `ROUTERPAGE_PACKAGED_EXE=...`.
- `npm run shots:modern` / `shots:legacy`: real-app screenshots into `docs/ui-build/screens/app/<screen>-sky-<light|dark>-<channel>.png`.
  - Screens: `start`, `routers`, `loading`, `error`, `router-page`, `menu`, `routers-menu`.
  - Each view is captured with `webContents.capturePage` and composited at the window's bounds.
- `npm run measure -- <channel> --packaged --start`: memory and startup on the start page.

## Real app vs the designer's preview

**Method.**
- Modern shots are compared with `screens/<screen>-sky-<mode>.png`.
- Legacy shots are compared with the **`-lowres-`** preview shots, because a real Legacy build turns low-resource mode on by itself (solid surfaces, no blobs or blur, 2D hero). The preview's `-legacy-` shots show normal mode, which Legacy only has when low-resource is forced off.
- The app is seeded with the preview's seven routers, but on loopback addresses, so IP text differs. Nothing on the LAN is contacted.

**Result.**
- Mean pixel difference (0–255) is **below 2.5** for start, My routers, loading, error and the ⋮ menu: Modern light/dark, Legacy light/dark.
- What remains is IP text, error copy for a refused rather than timed-out address, and live animation (3D turn, LEDs, spinner).
- The router page differs because its content is another mock router; the banner and chrome match.
- `routers-menu` on Modern is 0.5. The preview has no low-resource shot of it, so Legacy was compared by eye.

### Differences found and fixed (all integration causes)

| # | Seen in the real app | Cause | Fix |
|---|---|---|---|
| 1 | The tile **⋯** menu opened at the window's top left | The button was measured after the highlight had re-rendered the screen (anchor 0 × 0). The preview's scenario uses a fixed anchor, so it never showed. | Measure first (`screens-main.ts`) |
| 2 | **Legacy:** My routers drew the router art much smaller, with a short divider | Chromium 108 gives a `<button>` flex column `align-items: flex-start`. The preview's "legacy" shots used a newer Chromium. | `align-items: stretch` on `.tile-open`; no change on Modern |
| 3 | Menus opened from the keyboard (Del, Shift+F10) sat 94px too high | Anchor in view coordinates, not window coordinates | Add the chrome height |
| 4 | Dialogs dimmed but did not blur what was behind | The overlay is a separate view, so its `backdrop-filter` cannot reach the others | Main applies the same 6px blur to the chrome and page views while a dialog is up (not in low-resource mode) |
| 5 | No **TLS 1.0** badge on the loading screen | Main hid the badge while the typed URL was still `http://` | Shown once the TLS stage has really negotiated it (also on a later error) |
| 6 | Copy IP / Check connection / Forget / Remove / Copy report showed no toast | The menu or popover stayed open, and main queues a toast behind it | Close first, then toast (as the preview behaves) |
| 7 | Typing in the address field was lost when the app pushed an update | Re-rendering removes the focused input, which fires `blur`, which dropped the text | Ignore that blur |
| 8 | About listed one 3D model on Modern and none on Legacy | `main/ui/credits.ts` was out of step with `LICENSES.md`; the 2D renders ship on both channels | Credit all three models on both |
| 9 | Diagnostics showed `2026-07-09T00:00:00.000Z` | Main passed the raw timestamp | Date only |
| 10 | Find bar: late results could rewrite the input, and reopening showed the old query | Results arrive asynchronously in the app | The input keeps what was typed; closing resets the result |
| 11 | Settings jumped back to the top on every change (such as picking a router far down the Appearance list), and My routers would have too once it could scroll (15) | Each push rebuilds the screen; in the app the 10 s status poll is one such push | Keep scroll across renders; a status poll re-renders only when a status changes |
| 12 | A PC without WebGL would get an empty hero (checked by blocking context creation) | `WebGLRenderer` throws after the 2D twin was removed | Keep the 2D twin; release the context on dispose |
| 13 | Enter / F2 / Del did nothing in the router menu | No handler (HANDOFF §5) | Added in the overlay |
| 14 | A double click on "Save and open" (onboarding) could save two routers | Saving is asynchronous in the app | One save at a time; open by id |
| 15 | With **more than two rows** of routers, My routers did not scroll: tiles were squashed to about 80px, hiding names and IPs | Grid rows shrink to fit because tiles clip their overflow. Also true of the preview, whose 7 mock routers never reach a third row. | `grid-auto-rows: max-content`; no change for one or two rows |
| 16 | Add/Edit dialog: text meant for the IP field could land in the name field | The overlay autofocuses the first field one frame after opening, even if the user had already moved on (the e2e hit it in 2 of 4 runs) | Autofocus only when nothing in the dialog has the focus |

### Visible differences that remain (not changed)

| Difference | Why it was left |
|---|---|
| The find bar sits 8px higher than in the preview, flush under the chrome | Main follows the contract ("just under the chrome"); `test/ui/host.ts` adds 8px. One of the two should change. |
| The find bar and toast have no drop shadow; on a white router page the find bar's edge is hard to see | Tight view bounds (FIDELITY deviation 9) |
| Over a **router page**, a dialog dims but does not blur | Blurring would mean injecting CSS into the router's own page |
| The error screen has no TLS badge when the router never answered; HANDOFF §4 shows "TLS 1.0" there | Nothing was negotiated, so the badge would be untrue |
| The ⋯ menu reaches 14px past its button | The canvas places it at `button.right - 250`, and its box is 264px wide. Same geometry in the app. |
| Diagnostics "Certificate notes" are main's codes (`expired · self-signed · hostname-mismatch`) | The preview's sentences are mock data; wording them is a design decision |
| The onboarding tab is titled "Welcome"; the preview says "Welcome to Router Page" | Core title, asserted by an existing test |
| The Appearance router picker is 1–4px off between channels | Chromium 108 and 148 scrollbars differ by 2px |
| The preview's ⋮ menu shots do not highlight ⋮ | Shot before `overlay.onOpenChange`; the app highlights it |

### Behaviour that differs from the canvas (needs a decision)

- **Ctrl+click** a router: the canvas and preview open a **background** tab and toast "… opened in a new tab". The core opens it in the foreground with no toast.
- The tile's "menu open" highlight on My routers still clears on the next pointer move: `overlay.onOpenChange` was granted to the chrome only.

## Menu anchors

`test/e2e/app-ui.e2e.ts` checks this on both channels, to 1px (right-click's top to 5px, since the tile is lifting):
- ⋮ and diagnostics: top = button bottom + 4, right edge = button right edge.
- ⋯: top = button bottom + 4 (page coordinates + 94), left = button right − 250.
- Right-click: at the pointer.
- Keyboard: 20px into the tile.

Checked once outside the suite: maximized, the views fill the work area exactly, and router-page zoom does not change the app's own views.

## Keyboard shortcuts

Main handles them all from `before-input-event` on every view; the chrome's own `keydown` handler was removed.

| Keys | chrome | page | overlay (⋮ open) | router view |
|---|---|---|---|---|
| Ctrl+T, Ctrl+W, Ctrl+D, Ctrl+Shift+O, Ctrl+Shift+Del, F1, Ctrl+L, Ctrl+= | ✓ | ✓ | ✓ | ✓ |
| Ctrl+F | ✓ | nothing to search | ✓ | ✓ |
| Ctrl+P | ✓ prints | toast "Open a router page to print it" | ✓ | ✓ |

- The e2e checks that Ctrl+T, Ctrl+W, Ctrl+P, Ctrl+Shift+Del and Ctrl+= act **exactly once**.
- Enter, F2 and Del belong to a router tile or the router menu, not to the whole app. On a focused tile, Del opens the menu rather than removing at once, as designed.
- While the Add/Edit dialog or the sign-in question is open, the app shortcuts are off on purpose: the dialog owns the keyboard.
- Ctrl+L was missing in main before this change.

## Legacy

- No `WebGLRenderer` or `GLTFLoader` in any `.js` or `.html` under `dist/legacy` (asserted by the e2e). On Modern they appear only in `ui/hero3d.js`.
- The start page shows `assets/hero/rezus.webp`, with no canvas and no `hero3d.js` script.

## Memory and startup

- Measured with `npm run measure -- <channel> --packaged --start`: packaged builds, start page, no saved routers, `app.getAppMetrics()` at +12 s, median of 5.
- Host: Windows 11, 14 GB RAM. 6 processes in every case.
- The window must be visible. A window that opens behind another is never painted and reads about 110 MB low, so `--start` disables that backgrounding.

| Channel / mode | Hero | Working set MB | Private MB | app ready ms | window shown ms |
|---|---|---|---|---|---|
| Modern, normal (GPU on) | 3D | **563** | **385** | 93 | **270** |
| Modern, low-resource (GPU off) | 2D | **455** | **192** | 90 | 253 |
| Modern, low-resource, GPU on | 2D | 506 | 381 | 90 | 254 |
| Legacy, normal (GPU on) | 2D | **421** | **241** | 149 | 381 |
| Legacy, low-resource (default) | 2D | **372** | **206** | 142 | 358 |
| Legacy, low-resource, GPU on | 2D | 420 | 242 | 139 | 361 |

- **Cold start** here means a fresh profile with the files already in the disk cache. "Window shown" is when the chrome view has loaded; the 3D model appears after it. A start after a reboot was not measured.
- The platform plan's targets (Modern < 320 MB, Legacy < 200 MB working set, set for a router login page) are **not** met by the start page.

## Open risks

- Memory is above target (see the table), and it has not been measured on a real Windows 7 PC.
- Electron 22 was run on Windows 11 only. Chromium 108 differences on Windows 7 (fonts, blur, GPU) are untested.
- Only one Chromium 108 layout difference showed up in a geometry comparison of the main screens. Hover states, the find bar and the confirm dialog were not part of that comparison.
- 3D model and router-image licences are still open (`LICENSES.md`): the stock images must be replaced before release.
- The scrim blur uses `webContents.insertCSS`. If a future CSS change renames `#root` or `.bgfx`, the blur silently stops; the e2e checks it.
- `test/ui/interactions.mjs` reports CSP violations on PCs where Kaspersky injects its script into HTTP pages (12 here, none from the UI). The app itself loads from `file://` and was clean.
