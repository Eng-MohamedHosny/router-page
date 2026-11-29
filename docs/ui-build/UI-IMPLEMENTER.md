# Brief for the UI implementer (the designer of the canvas)

You designed the Router Page UI on the Claude Design canvas and wrote `docs/design-handoff/HANDOFF.md`. You now **build that UI in the app, exactly as you designed it**. Visual fidelity is the owner's #1 requirement: every screen, icon, theme, spacing, radius, colour, shadow, animation, and every interaction must match the canvas boards. When the brief and the canvas disagree, **the canvas wins**. Write the difference down in your report.

A second implementer (the "core" agent) builds the main-process side in parallel: tabs, the overlay layer, router storage, safeStorage passwords, the network scan and auto sign-in. The planner (Opus, orchestrator) owns the contract between you and reviews both.

---

## 1. Your boundaries (strict)

| You own (create/edit freely) | You must NOT edit |
|---|---|
| `browser/src/renderer/ui/**` (new UI: entries, components, styles, assets, mock) | `browser/src/main/**`, `browser/src/preload/**`, `browser/src/shims/**` |
| `browser/test/ui/**` (your preview and screenshot scripts) | `browser/src/shared/contract.ts`. To change it, ask the planner and the owner relays it. |
| `docs/ui-build/screens/**` (screenshots you produce) | `browser/esbuild.mjs`, `browser/package.json` (except adding devDependencies for your preview tooling; note them in the report), `test/unit`, `test/e2e`, `test/mock-router`, the old `src/renderer/toolbar.*` |

The old minimal toolbar (`src/renderer/toolbar.*`) stays until the core agent switches the window to your UI. Don't delete it.

**Git:** work in your own worktree and branch so you never collide with the core agent:
```
cd "H:\Side Projects\Router Page"
git worktree add ../RouterPage-ui -b ui/design main
cd ../RouterPage-ui/browser && npm ci
```
Commit in small logical commits on `ui/design`. End each message with your Co-Authored-By line. **Don't push. Don't merge.** The planner merges after review.

## 2. How the window is layered (what the core agent will host your pages in)

The window is **frameless**: you draw the tab strip and the min/max/close buttons. Three kinds of views, all using the trusted `ui` session, `contextIsolation`, `sandbox`, and no Node:

| View | File (built from your sources) | Size and position | Shows |
|---|---|---|---|
| **chrome** | `ui/chrome.html` | full width × **94px** at the top. It grows to **130px** (94 + the 36px banner) while the active tab shows a router page. | Tab strip (42px) + toolbar (52px) + the 2px loading bar on its bottom edge. On router pages it also shows the 36px "Opened with legacy TLS…" banner under the toolbar (from `screen.onBanner`). |
| **page** | `ui/page.html` | the content area under the chrome | The internal screens: start, routers, settings, onboarding, loading, error. **ONE shared page view per window** is reused by every tab that shows an internal screen. The screen comes from `screen.onRoute` (+ `section` for settings), not from the URL. On mount, call `screen.getCurrent()` and render from it, then follow the pushes. Switching screens must be instant and must reset per-screen UI state. The footer bar on start/routers is part of this page. |
| **overlay** | `ui/overlay.html` | on top of everything. **Main sizes it per request kind** (see `OverlayRequest` in the contract): FULL window for menus, dialogs, diagnostics and confirmSignIn; a tight **380×56** rect top-right for `find`; a tight **360×56** rect bottom-centre (60px up) for `toast`; detached when idle. | Renders whatever `overlay.onRequest` gives it, laid out to fit those bounds. In toast/find bounds, the panel fills the view exactly with a transparent background around its radius. It calls `overlay.close()` on Esc, outside click or when done. |

Router admin pages render in a separate sandboxed router view that you never touch. Menus open **over** router pages because the overlay sits above everything. A transparent view still swallows clicks, which is why toasts and find use tight bounds instead of the full window. Design the toast and find panels to look exactly as on the canvas inside their rect.

Drag regions: the empty parts of the tab strip use `-webkit-app-region: drag`. Tabs and buttons use `no-drag`.

## 3. The contract: `browser/src/shared/contract.ts`

- Read it fully. Every screen talks to the app **only** through `window.rp` (`RpBridge`). Import the types from it in your code.
- **Roles:** each view may call only what `ROLE_API[role]` lists. Your mock must enforce it (throw on any other call), so a wrong call fails in the preview already.
  - Example: the Add/Edit dialog lives in the **overlay**, so `routers.save` is called from the overlay, never from the page.
  - The security switches in Settings are a **page** call.
  - The theme swatches in ⋮ are `settings.set` limited to theme/mode/zoom.
- Events push the full current state. Re-render from it; don't keep a second source of truth.
- **Passwords are write-only:** you send them in `routers.save(draft)` and never get them back.
- Saved router icons are catalog ids (`icon: 'white2c'`) that map to `ui/public/assets/routers/<id>.webp`. Copy the 24 approved images from `docs/design-handoff/assets/routers/`.

### Build against a mock first
Create `src/renderer/ui/mock/rp-mock.ts`, a full in-memory `RpBridge`:
- 6–8 saved routers (mixed online/offline, with/without creds) and recent IPs
- a fake `openRouter` that walks the 4 loading stages, then shows a page or an error
- a fake scan result
- settings that persist in memory

Your pages must run with **either** the mock (preview) **or** the real bridge (app) without code changes. Pick the mock only when `window.rp` is absent.

### Preview harness (your main tool)
`npm run ui:preview` (add it with your own script under `test/ui/`):
- builds your entries with the mock
- serves a `preview.html` that composes the three layers exactly like the real window: a 1280×800 frame, chrome on top, page below, overlay above
- has controls for the screen, theme (`sky`/`midnight`/`violet`), light/dark, channel (`modern`/`legacy`) and low-resource on/off

**Screenshot script:** `npm run ui:shots` renders every screen × 3 themes × light/dark, plus open menus, the dialog, the error page with Details open, and each onboarding step. It writes PNGs to `docs/ui-build/screens/<screen>-<theme>-<mode>.png`. You and the planner compare these against the canvas boards side by side. Use Playwright's bundled Chromium (it's already a devDependency).

## 4. Hard technical constraints

1. **CSP** for every UI html: `default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data: blob:; font-src 'self'; connect-src 'none'`. (`blob:` is only for GLTFLoader's embedded textures.) That means:
   - no inline scripts and no inline `<style>` blocks (inline `style=` attributes are blocked too)
   - set dynamic values from JS via `element.style.setProperty(...)`, which CSP allows
2. **No network:**
   - **Bundle Plus Jakarta Sans locally** as woff2 (400/500/600/700/800, OFL licence; put the licence file next to it).
   - Bundle three.js locally. No CDNs.
   - Everything lives under `ui/public/` or is imported through esbuild.
3. **Chromium 108 (Legacy, Windows 7) must render it correctly:**
   - OK to use: CSS variables, `backdrop-filter`, `inset`, `gap`, grid, `:is()`/`:where()`, and `:has()` lightly.
   - **Avoid:** native CSS nesting, `@container`, `color-mix()`, `@layer` (you may use it, but test it), `text-wrap: balance`, View Transitions, the `popover` attribute, anchor positioning.
   - Your entries are built with target `chrome108` on Legacy, so modern JS syntax is down-levelled automatically. Browser APIs are not.
4. **Router art:**
   - **Modern hero:** **one** 3D model only, the one you and the owner chose (the default in the brief is `glb:rezus`). Ship only that GLB, with your `router3d.js` behaviour (drag to turn, hover lift, click hop).
   - **Legacy hero:** the matching **2D image**, with the `slot.js` float, tilt and sheen.
   - **No three.js in the Legacy build at all.** Put the 3D hero (three.js + GLTFLoader + your router3d behaviour) in **`src/renderer/ui/entries-modern/hero3d.ts`**. The build compiles that folder **only for Modern** (dynamic `import()` would be inlined by the IIFE build, so don't rely on it).
   - `page.html` adds `<script src="hero3d.js">` from JS only when `app.info().webgl3d` is true. Otherwise it shows the 2D hero.
   - Import the GLB as bytes: `import glb from '../../assets/hero.glb'` (the build gives you a `Uint8Array`). Then call `new GLTFLoader().parse(glb.buffer.slice(glb.byteOffset, glb.byteOffset + glb.byteLength), '', onLoad, onError)`. No fetch, so CSP `connect-src 'none'` holds.
   - Keep the shipped GLB small: report its size, and prefer the smallest of the approved files.
   - Saved-router icons are always the 2D images.
   - LED patterns come from `catalog.js` / `manifest.json`.
   - Respect `prefers-reduced-motion`.
5. **Low-resource mode:** when `app.info().lowResource` is true (Legacy or ≤ 4 GB RAM), swap `backdrop-filter` blur for the solid `dialog` colours and stop continuous animations. The router art is the exception (owner, later): its float, shadow, sheen, LED loops, light bar and Wi-Fi glow keep running. Do it with one class on `<html>`, like `.rp-lowres`, so the full design stays untouched everywhere else. In normal mode **nothing** is simplified.
6. **Themes:**
   - All 33 tokens from `docs/design-handoff/tokens.json` become CSS custom properties `--rp-<token>`.
   - Selection: `html[data-theme="sky|midnight|violet"][data-mode="light|dark"]`.
   - `settings.mode === 'system'` follows `settings.systemDark`.
   - Theme changes come from `settings.onChange` and apply to all three views live.
7. **Accessibility** (from HANDOFF §8): `aria-label` on every icon button; menus with `role=menu`/`menuitem`, arrow keys, Esc and focus return; dialogs trap focus; switches use `role=switch`; 2px accent focus rings.
8. **Language:** the canvas is English. Keep every user-facing string in one `strings.ts` (en) so Arabic can be added later without touching components. Keep the layout direction-agnostic where it costs nothing: logical properties (`margin-inline-start` etc.). Don't build RTL now.

## 5. Licences: needed before release, not blocking your work
- Use the approved images and the GLB freely during development.
- In `ui/public/assets/LICENSES.md`, list every asset you ship: its source and its licence status (`licensed`, `CC BY: credit needed`, or `stock comp: MUST be licensed/replaced`).
- The About page shows the credits from `app.info().credits`. Also hard-code the CC BY credit for the shipped GLB in your mock so About renders.

## 6. Order of work (small commits, screenshots at each step)
1. **Foundation:** tokens → CSS variables for all themes/modes, the local font, the icon set (2px stroke, 24px grid, the router + Wi-Fi app icon), base components (glass card, button, input, chip, switch, tile, menu, dialog, toast), the mock, the preview and screenshot scripts.
2. **chrome:** tab strip, toolbar, address pill and badges, the loading bar, the sun/moon toggle, window buttons, the router banner.
3. **page:** the `start` screen with the hero (3D on Modern, 2D on Legacy) and the "Your routers" strip, then `routers` (the 5-column grid and its interactions).
4. **overlay:**
   - ⋮ menu (including the Theme row), router menu, add/edit dialog with validation
   - toasts and the find bar, each in its tight bounds
   - the diagnostics popover (data from `diagnostics.get/onChange`, plus a "Copy report" action)
   - the **confirmSignIn** dialog for both reasons: 'ask', and 'cert-changed' ("This router's certificate changed. Sign in anyway / update it / don't"). It isn't on the canvas, so design it in the same dialog style as Add/Edit and note it in FIDELITY.md.
5. **page:** `loading` (the idea you and the owner chose), `error` (scan, "Use x.x.x.x", Details), `settings`, `onboarding` (4 steps + done).
6. **Legacy and low-resource pass:** preview everything with channel=legacy and low-resource=on.

## 7. Definition of done (what the planner checks)
- [ ] Every board you listed in HANDOFF ("00d Linked flow", "00 Final", "00c My routers", "00b Onboarding", "00e Loading") is matched screen by screen in **all 3 themes × light/dark**. The PNGs are in `docs/ui-build/screens/`, and a short `docs/ui-build/FIDELITY.md` lists each screen as `matches canvas` or `differs because …`.
- [ ] Every interaction in HANDOFF §4–§5 works in the preview against the mock: click, Ctrl+click, right-click, ⋯, shortcuts, hover lift, validation, toasts and scan.
- [ ] Legacy preview (Chromium 108 behaviour, 2D hero, no three.js loaded) and low-resource preview both render correctly.
- [ ] No inline script/style. The CSP above holds in every html, with zero CSP violations in the console.
- [ ] `npx tsc --noEmit` passes on your branch.
- [ ] `LICENSES.md` is complete.
- [ ] Your final report lists:
  - the branch and head SHA
  - the file map
  - how to run the preview and the shots
  - every place you deviated from the canvas, and why
  - any contract change you need. **List it; don't make it.**

## 8. Open decisions you settle with the owner in your chat
1. The hero router (one 3D model on Modern plus its 2D twin on Legacy).
2. The default theme: `sky` or `midnight`.
3. The loading idea: 1 (router lights) or 2 (handshake).
4. Onboarding: first launch only, or also reachable from Help.

Write the answers at the top of `FIDELITY.md`.
