# UI fidelity report: the app vs the canvas

Branch `ui/design`. The canvas is the Claude Design artifact "Router Browser — Final + 5 kept screens"; its exported boards are in `docs/design-handoff/boards`.

## Owner decisions (HANDOFF §9)

Settled with the owner on 2026-11-25.

1. **Hero router:** the gaming router with 4 antennas, catalog id `glb:rezus`.
   - Modern renders it in 3D. Legacy and low-resource mode show its 2D render, `assets/hero/rezus.webp`.
   - **The hero picker stays.** Users can switch the start-page router at any time in Settings → Appearance → "Start page router".
     - It offers all three approved 3D models (`glb:rezus`, `glb:antennas`, `glb:we`) plus every approved 2D router: 13 photos, 11 isometric and 2 drawn.
     - On Legacy, a 3D choice shows its 2D render.
   - The owner chose to ship all three GLBs. That overrides the brief's "exactly one 3D model" rule, so `hero3d.js` is about 5.6 MB.
2. **Default theme:** `sky`, light sky with a Graphite dark mode.
3. **Loading screen:** idea 1, "The router wakes up": the saved router's lights come on stage by stage, with the 4-stage checklist.
4. **Onboarding:** runs on first launch (`settings.onboardingDone === false`), and the owner can reopen it later.
   - It's reachable from Settings → General → "Show the welcome tour", and Settings → About.
   - `⋮ → Help and feedback` is `browser.help()`, which belongs to main. The core agent's help page should link to `nav.showPage('onboarding')`.

## How the comparison was made

- **Canvas references:** `node test/ui/canvas-ref.mjs` renders the exported boards with a small runtime (`test/ui/dc-runtime.js`) that evaluates each board's own template and logic. The output is `docs/ui-build/screens/canvas/<screen>-<theme>-<mode>.png`.
  - The canvas mounted the router art at runtime, so the hero area is empty in these references.
- **App screenshots:** `npm run ui:shots` writes `docs/ui-build/screens/<screen>-<theme>-<mode>.png`.
- **Side by side:** `node test/ui/compare.mjs` writes `docs/ui-build/screens/compare/<screen>-<theme>-<mode>.png`: canvas on the left, app on the right, and a difference map underneath.
  - `compare.json` holds the mean absolute pixel difference for each pair, with the hero art area masked out.

## Screens

| Screen (app shot) | Canvas board | Worst diff (0–255), 6 combos | Status |
|---|---|---|---|
| `start` | 00d start + 00 Final | 5.13 | differs because the 00 Final chips row is added (deviation 1) |
| `routers` | 00d My routers / 00c | 6.27 | differs because of the 00c search field (deviation 2); the mock has 7 routers vs 4 on the board |
| `routers-menu` | 00d router menu | 5.46 | matches canvas (menu, header, tiles); mock data has more routers |
| `menu` | 00d ⋮ menu | 5.46 | matches canvas |
| `dialog-add` | 00d Add router | 2.82 | matches canvas |
| `dialog-edit` | 00d Edit router | 2.75 | matches canvas |
| `loading` | 00d loading (idea 1) | 2.39 | matches canvas |
| `error` | 00d error | 3.15 | matches canvas |
| `error-details` | 00d error, Details | 4.55 | matches canvas |
| `error-found` | 00d error, scan found | 3.33 | matches canvas |
| `router-page` | 00d router page + banner | 3.03 | matches canvas (banner); the router page itself belongs to the router view |
| `settings-security` | 00d Settings · Security | 3.64 | matches canvas; address shows routerpage://settings (deviation 3) |
| `onboarding-1` | 00b step 1 | 2.04 | matches canvas |
| `onboarding-2` | 00b step 2 | 2.09 | matches canvas |
| `onboarding-3` | 00b step 3 | 2.34 | matches canvas |
| `onboarding-4` | 00b step 4 | 1.92 | matches canvas |
| `onboarding-4-signin` | 00b step 4, sign-in on | 2.00 | matches canvas |
| `onboarding-5` | 00b done | 1.67 | matches canvas, except the button label (deviation 10) |

Screens with no canvas board, designed in the canvas style (deviations 7 and 8): `settings-general`, `settings-appearance` (incl. the hero picker), `settings-signins`, `settings-routers`, `settings-about`, `diagnostics`, `diagnostics-internal`, `find`, `toast`, `toast-bad`, `confirm-ask`, `confirm-cert`, `routers-search`, `dialog-add-error`.

- **Legacy** (`*-legacy-*.png`): built with target `chrome108`. It shows the 2D hero render, and `hero3d.js` is neither built nor loaded. It renders the same as Modern.
  - These were rendered in Playwright's Chromium (build 1243), **not** a real Chromium 108, because Electron 22 is not installed here. Only APIs available in Chrome ≤ 108 are used.
- **Low-resource** (`*-lowres-*.png`): solid surfaces, no blobs or blur, 2D hero; only the router art keeps animating.
- **Totals:** 224 PNGs in `docs/ui-build/screens` (32 screens × 3 themes × light/dark, plus 8 screens × Legacy/low-resource × light/dark).
- **CSP:** zero violations in every view (checked by `test/ui/interactions.mjs`).

## Deviations from the canvas

Each item says what differs and why. Anything not listed matches the canvas boards value for value: sizes, radii, colours, shadows, fonts, spacing, icons and animations.

1. **Start page = 00d start view + the 00 Final chips row.**
   - The 00d board has no IP chips; the 00 Final board does. HANDOFF §4 asks for both, so the chips row (last 2 opened IPs with a clock, then common ones, at most 5) sits inside the card, above the "Your routers" strip.
   - As a result the strip starts 42px lower than on 00d.
2. **My routers header has the 00c search field.** The 00d board has no search; 00c does, and HANDOFF §4 lists it.
3. **The address pill is an input.**
   - On the canvas it's static text. In the app you can type an IP and press Enter (Ctrl+L focuses it). It looks identical when not focused.
   - Internal pages show `routerpage://routers`, as on the canvas. Settings shows `routerpage://settings` without the section, because `TabInfo` doesn't carry the section (contract change 4).
4. **Chrome height is 94px, not 95px.**
   - On the canvas the toolbar's 1px bottom border sits outside its 52px. The contract fixes the chrome view at 94px, so the border is drawn inside.
   - The router banner is likewise 36px including its border (chrome 130px).
5. **Tile and ⋮ "menu open" highlight.** As on the canvas, the tile and the ⋮ button stay highlighted while their menu is open.
   - The page and chrome views can't observe the overlay (no `overlay.onRequest` in their roles), so the highlight clears on the next pointer or focus activity in the view.
   - The overlay covers the window while a menu is open, so the next activity always comes after the menu has closed.
6. **Hover states the canvas doesn't show** (it's static): tab close, new tab, toolbar buttons, menu items, and the window close button turning Windows red (#E81123).
7. **Settings sections other than Security & TLS aren't on the canvas.**
   - General, Appearance (theme, light/dark/Match Windows, and the start-page router picker), Saved sign-ins, My routers and About are designed in the same card style as the canvas Security section.
   - The canvas Security section is matched exactly: its two cards, the "Security for old routers" switches and "Saved sign-ins".
8. **Designed in the canvas style because the canvas doesn't have them:**
   - Diagnostics popover (menu panel style).
   - Find bar (dialog surface, filling the contract's 380×56 rect).
   - Confirm sign-in dialog for both reasons, 'ask' and 'cert-changed' (Add/Edit dialog style).
9. **Toast** uses the canvas toast's surface, dot, type and radius, but fills the contract's fixed 360×56 rect instead of fitting its text.
   - Its drop shadow is dropped, because a shadow can't paint outside a tight view.
10. **Onboarding step 5:** the canvas button "Start over" was a design-demo control. The app shows "Open router" and opens the saved router after 2.6 s.
    - Skip jumps to step 4, as on the canvas.
11. **Saved password in the Edit dialog** shows `••••••••` as the placeholder, not as a value. Passwords are write-only (contract): leaving it empty keeps the stored one.
12. **Low-resource mode** (`.rp-lowres`): solid `dialog` surfaces instead of blur, no background blobs, no 3D turn, no continuous animation outside the router art (its float, shadow, LED loops, light bar and Wi-Fi glow keep running).
    - The 3D hero is replaced by its 2D render. Spinners still turn.
    - Normal mode isn't simplified anywhere.
13. **Hero area on Legacy** shows the 2D render of the chosen 3D model, generated from the same GLB with the same camera. It floats, tilts and catches the sheen, like the canvas 2D art.
14. **3D textures** load through `<img>` (GLTFLoader's default `fetch(blob:)` is blocked by `connect-src 'none'`). The result looks identical and the CSP is unchanged.
15. **Keyboard shortcuts** (Ctrl+T, Ctrl+W, Ctrl+L, Ctrl+Shift+O) work while the chrome view has focus. App-wide accelerators (Ctrl+F, Ctrl+D, Ctrl+P, F1, and these, while a router page has focus) belong to main's menu.
16. **Focus return** after a menu or dialog closes is main's job: the overlay is a separate view. Inside the overlay, menus take focus on open (arrow keys move into the items), dialogs trap Tab, and Esc closes.

## Owner feedback after testing the app (2026-11-26)

These override the canvas where they differ.
- **Copy:** the product is "a browser for your router's settings page, old or new" (start lead, onboarding step 1, About). The onboarding example address is 192.168.1.1.
- **Start page:** the chips are the real history plus 192.168.1.1 only, and "Find my router" lists what a network scan finds. Onboarding step 3 has "Scan again".
- **Small windows:** every page screen scrolls; the footer stays. My routers drops to 4 / 3 / 2 columns on narrow windows.
- **Menus:** one line per item (the router menu is 282px wide instead of 264), "Add a router…" has a router-plus icon, and tall menus and dialogs scroll.
- **Tiles:** a larger ⋯; the grid has room for the hover lift and shadows.
- **Router pictures:** `white2b` and `black3c` removed (saved routers move to `white2c` / `black3e`), `icon1` is a transparent cut-out with LEDs, and the dialog's "More" shows the whole set. The preview screenshots in `screens/` predate these changes.

## Contract changes requested (made in v2.1)

**Update:** 1–4, 6 and 7 are done in contract v2.1, and 5 is done for the chrome view only (`overlay.onOpenChange`). Deviations 3 (section), 5 (⋮ highlight) and 15 (shortcuts now all handled by main) are resolved with them. See `INTEGRATION.md`. The original requests:

1. **Add `'routers.save'` to `ROLE_API.page`.** Onboarding step 4 (00b) saves the router inline in the page view. Without it, onboarding would have to open the overlay dialog, which isn't the canvas design.
2. **Add `hero: string` to `Settings` and `SettingsPatch`** (a catalog id; default `'glb:rezus'`) for the owner-requested start-page router picker.
   - Until then the choice lives in the UI session's `localStorage` (`rp.hero`) and syncs between views through the `storage` event.
3. **Every `on*()` subscription should fire once immediately with the current value** (tabs, banner, route, overlay request, find, status, maximized).
   - `ScreenState` has no route, so a freshly mounted page view can't know which internal screen to show until the first `onRoute` push. Either add `route: { page; section? }` to `ScreenState`, or guarantee the immediate push.
4. **Add `section?: SettingsSection` to `TabInfo`**, so the address pill can show `routerpage://settings/security` like the canvas.
5. *(optional)* **Let chrome and page observe the overlay** (a read-only `overlay.onRequest`), for an exact "menu open" highlight instead of the pointer heuristic in deviation 5.
6. **The core agent's help page** (`browser.help()`) should link to `nav.showPage('onboarding')` (owner decision 4).
7. **Main must register app-wide accelerators** for the ⋮ menu shortcuts: Ctrl+T, Ctrl+Shift+O, Ctrl+D, Ctrl+F, Ctrl+P, Ctrl+Shift+Del, F1, Ctrl+L, Ctrl+W.

## How to run

From `browser/`:
- `npm run ui:preview`: builds and serves the preview at http://localhost:5178/. Controls at the top select the screen, theme, light/dark, channel (`modern`/`legacy`) and low-resource mode. URL params work too: `?scenario=routers:routerMenu&theme=midnight&mode=dark&channel=legacy&lowres=1`.
- `npm run ui:shots`: writes all screenshots to `docs/ui-build/screens/`. Pass a name prefix (for example `-- error onboarding`) to re-shoot only those screens.
- `node test/ui/canvas-ref.mjs`: renders the canvas reference images. Then `node test/ui/compare.mjs` writes the side-by-side images and scores.
- `node test/ui/interactions.mjs`: runs the 23 user-level interaction checks, including role enforcement and zero CSP violations.
- `node test/ui/gen-assets.mjs`: regenerates the tokens, catalog and drawn CSS from `docs/design-handoff`. `node test/ui/gen-twins.mjs` regenerates the 2D renders of the 3D models.

The remaining pixel differences in the table come from live animation (LED loops, float, background blur), the 3D/2D hero (empty on the canvas references), and the mock's larger router list. They are not layout differences.
