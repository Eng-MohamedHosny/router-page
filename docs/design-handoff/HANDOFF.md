# Router Page browser UI: design handoff

This is the brief for building the new browser UI in `browser/`. The live design is a claude.ai Design canvas: https://claude.ai/artifact/1214CG81EFxJnCcJGe5ZYa. It is private to the owner's account, so open it from that account, or ask the owner to share it.

This folder is the offline copy of everything the implementer needs:

| Path | What it is |
|---|---|
| `HANDOFF.md` | This brief: screens, behaviour, tokens, components and implementation notes |
| `tokens.json` | Every colour token for each theme (`sky`, `midnight`, `violet`) in light and dark, generated from the design |
| `boards/*.dc.html` | The source of the five final boards. They are a markup and CSS spec (`{{…}}` are template holes, `sc-for` and `sc-if` are loops and conditionals, and the class at the bottom holds all the logic). They do not run outside the canvas, because they need the canvas runtime. |
| `assets/routers/*.webp` | The 24 approved router images, background removed (Photoroom). The file names are the catalog ids used below. |
| `reference/router-art/` | The canvas helpers for the router art: `router3d.js` (three.js viewer for GLB and the built model), `slot.js` (2D image animations: LED patterns, float, tilt, sheen), `catalog.js` (all 30 approved routers with LED positions) and `manifest.json` (LED positions per image) |
| `../../router images/3d routers/` | The original GLB files for the 3D options |

**Boards to build, in priority order:** 00d Linked flow (the whole browser), 00 Final (start page), 00c My routers, 00b Onboarding and 00e Loading.

The older boards on the canvas (01 Orbit, 02 Signal, 04 Glass, 09 Arabic-first, 10 Status Lights and the art galleries) are history. Don't build them.

---

## 1. Product in one paragraph

Router Page is a Windows browser that only opens router admin pages on the local network. Old ISP routers, the Huawei HG531 for example, use TLS 1.0 and 1.1 and self-signed certificates that Chrome and Edge refuse. The UI has to make three things obvious:
- Type your router's IP, or pick a saved router, and it opens.
- The relaxed security only applies to local addresses.
- Your routers are remembered with a name, an icon and an optional saved sign-in.

## 2. Look and feel

- **Style:** "Glass". There's a soft coloured background with two large blurred colour blobs. The surfaces are frosted glass panels: semi-transparent fill, a 1px light border and `backdrop-filter: blur(24–30px)`.
- **Font:** Plus Jakarta Sans, weights 400, 500, 600, 700 and 800. The renderer's CSP is `default-src 'none'`, so **bundle the font files locally**; don't load Google Fonts.

| Role | Size and weight |
|---|---|
| Page title (h1) | 38–44px, 800, letter-spacing −0.03em |
| Section title | 24–34px, 800 |
| Body | 15–15.5px, line-height 1.6, `muted` colour |
| Labels | 11.5–12px, 700, uppercase, letter-spacing .08em |
| Buttons | 14.5–15px, 700 |

- **Radii:**

| Element | Radius |
|---|---|
| Window | 14px |
| Main card | 32px |
| Tiles | 22px |
| Dialogs | 26px |
| Inputs and buttons | 13–18px |
| Chips | 10px |
| Menus | 16px |
| Menu items | 10px |

- **Icons:** 2px-stroke line icons on a 24px grid. The app icon is a router with two Wi-Fi arcs (see the tab strip in any board). Routers are always shown with a **router icon**, never a grid.
- **Shadows:** cards use `0 40px 80px {cardShadow}` and menus use `0 24px 60px rgba(10,8,30,.28)`. Glows are soft and low-opacity. The owner disliked strong glows and the purple halo behind routers on cards, so on tiles a router sits on a small neutral floor shadow only.

### Themes

The user picks one in the **⋮ menu → Theme**. All three have a light and a dark mode, and the sun/moon button in the toolbar flips between them.

| Theme id | Light | Dark | Notes |
|---|---|---|---|
| `sky` (default) | Sky: bg `#EDF3F9`, accent `#0A7CC2` | Graphite: bg `#0F1115`, accent `#5CC6FF` | The owner prefers the light-blue accent and wants less purple |
| `midnight` | Same Sky light | Midnight navy: bg `#081120`, accent `#6CC4FF` | |
| `violet` | bg `#EEEBF8`, accent `#5B3DF5` | bg `#0B0A18`, accent `#9D8CFF` | The original concept, kept as an option |

`tokens.json` has the full set of 33 tokens per mode: `bg fg muted accent onAccent soft glass glassLine glassChrome field dialog divider tabBar toolbar iconBg glow blobA blobB cardShadow ok okSoft okBar bad badSoft warn warnSoft track floor hover off scrim chip edge`. Use them as CSS custom properties, for example `--rp-accent`.

## 3. Window chrome (every screen)

The current code uses a toolbar view with `TOOLBAR_HEIGHT = 92` (`browser/src/main/shell.ts`). The design needs **94px**: a 42px tab strip plus a 52px toolbar.

1. **Tab strip** (`tabBar` background):
   - App icon in a 26px rounded square.
   - Tabs are 210–230px wide with a 10px top radius. The active tab is filled with the `toolbar` colour and set in bold; inactive tabs use the `muted` colour.
   - A tab shows a router icon, its title and a close button. While a page loads, the icon is a spinner.
   - Then a "+" new-tab button, and Windows min/max/close buttons on the right (46px wide each).
2. **Toolbar** (`toolbar` background, bottom border `glassLine`), left to right:
   - Back, Forward, Reload and Home (start page) buttons.
   - The **My routers** button: router icon plus label. It's highlighted with `soft` / `accent` while My routers is open.
   - The **address pill**:
     - A badge on the left: `LOCAL` with a shield (accent) on internal pages, or `TLS 1.0` in `warn` colours on a router page.
     - Then the address or placeholder "Router IP or address".
   - The sun/moon theme toggle, Connection diagnostics (a pulse icon) and ⋮.
   - **The loading bar** is a 2px line on the toolbar's bottom edge, across the full window width. It's `accent` while loading, turns `bad` on error and hides when the page is done. It is not inside the address pill: the owner rejected that.
3. **Footer bar** (start page and My routers only): a 42px strip with "Legacy TLS 1.0 – 1.2 · Old and self-signed certificates · Local addresses only".

## 4. Screens

Each screen is shown in light and dark side by side on the canvas. Ids are the canvas board titles.

### 00 Final: start page (`boards/Final.dc.html`; also the `start` view of `Flow`)

- **The glass card** is 760px wide and centred.
  - A router floats half out of the card's top edge (360×220), with a soft radial `glow` behind it. Which router is the owner's choice (§6). The default is the 3D gaming router `glb:rezus`.
  - Inside the card:
    - h1 "Let's open your router" and the muted line "Built for old ISP routers that newer browsers block with security errors."
    - The **address field**: 58–62px tall, 18px radius, router icon on the left, placeholder "Enter the IP of your router — e.g. 192.168.1.1", and an accent **Open →** button. Enter opens too.
    - **IP chips**: one row of at most 5. First the last 2 opened IPs, each with a small clock icon; then common ones (192.168.1.1, 192.168.0.1, 192.168.1.254, 10.0.0.1). No section labels. The owner found labelled groups too crowded.
- **"Your routers" strip** below the card (Flow board): 4 small glass tiles (icon, name, status dot, IP) and **See all N →**, which opens My routers.

### 00c My routers (`Routers.dc.html`; `routers` view of `Flow`)

- **Header:** h1 "My routers", the count line, search (by name or IP) and an accent **Add router** button.
- **Grid:** 5 columns of glass tiles. Each tile has:
  - A status line: green dot "Online" or grey "Offline".
  - The router image at 104px, with a neutral floor shadow only.
  - The name (16.5px, 700) and the IP (muted).
  - A footer: a key icon and "Signs in as admin" (accent), or a lock icon and "Asks for sign-in" (`off`).
  - A **⋯** button in the top-right corner.
  - On hover the tile lifts 4px and the image scales to 1.06 with a −2° turn.
- The last cell is a dashed "Add a router" tile.
- **Click** opens the router in the current tab. **Ctrl+click** opens it in a new tab. **Right-click** or **⋯** opens the router menu (§5).

### Add or edit router window (`Flow`)

- A modal over a `scrim` with a 6px blur. The dialog is 580px wide, 26px radius, `dialog` background.
- Fields:
  - Name and IP address.
  - Icon: a row of 8 router thumbnails; the selected one gets a 2px accent ring.
  - A "Remember sign-in" switch. When it's on, Username and Password fields appear, with the note "Encrypted on this PC with Windows."
- Buttons: Remove (edit mode only), Cancel, and **Save changes** or **Add router**.
- Validation: name and IP are required, and the IP must be IPv4. Errors show in `bad`, inline next to the buttons.
- **Opened from:** My routers → Add router; ⋮ → Add a router…; the router menu → Edit…; and the error page → Edit router.

### Loading (`loading` view of `Flow`; ideas in 00e `Loading.dc.html`)

- **Used in the flow (Idea 1, "The router wakes up"):** the saved router's own image appears large, and its LEDs light up step by step (LED positions are in `catalog.js` and `manifest.json`, pattern `steps`). Below it is "Opening {name}", the IP, and a glass checklist of 4 stages:
  1. Finding {ip} on your network
  2. Agreeing on the router's old security (TLS 1.0)
  3. Signing in as admin, or Loading the sign-in page
  4. Opening the page

  The 2px toolbar bar fills as the stages pass.
- **Idea 2, "The handshake"** is an alternative the owner may pick. Packets fly along a dashed curve from "This PC" to the router. The router refuses TLS 1.3 and 1.2 (crossed out), accepts 1.0, takes the saved sign-in, and sends the page back.

### Router page (`page` view of `Flow`)

The router's own admin page fills the content area. A 36px themed strip sits above it: a green shield, "Opened with legacy TLS 1.0 on your local network · signed in as admin automatically", and "This is the router's own page" on the right.

### Error page (`error` view of `Flow`)

Shown when the router doesn't answer.

- **Card:** the router image greyed out with a red ✕ badge, then "Can't reach {name}" and "{ip} didn't answer. Router Page waited 5 seconds."
- **Three numbered tips:**
  1. Is it switched on?
  2. Are you on the same network? (Show the PC's Wi-Fi name and subnet.)
  3. Did its address change? → **Scan network**. When the scan finds the router, the tip becomes "Found a router at x.x.x.x" with **Use x.x.x.x**, which updates the saved router and retries.
- **Actions:** Try again (accent), Edit router, and a Details toggle. Details shows the technical error in a mono box, for example `ERR_CONNECTION_TIMED_OUT`, ports tried, and the PC's address and gateway.

The toolbar loading bar turns red and the badge shows `TLS 1.0`.

### Settings (`settings` view of `Flow`, from ⋮ → Settings)

- **Left nav:** General, Appearance, Security & TLS (active), Saved sign-ins, My routers, About.
- **Card "Security for old routers"**, with switches:
  - Allow TLS 1.0 and 1.1
  - Accept old and self-signed certificates
  - Keep public websites fully secure (always on and locked)
  - Ask before using a saved sign-in
- **Card "Saved sign-ins":** each router's icon, name, IP and user, with a **Forget** button.

### 00b Onboarding (`Onboarding.dc.html`, first run)

The same glass card with the router on top. "Step n of 4" is at the top left, **Skip** at the top right, and Back, progress dots (the active dot is a 22px pill) and the primary button at the bottom.

1. **Welcome:** 3 feature tiles: Opens old routers, Local only, Remembers your routers. Button: "Get started".
2. **Why your browser says no:** side by side, Chrome/Edge with `ERR_SSL_VERSION_OR_CIPHER_MISMATCH` (bad) and Router Page "Connected to 192.168.1.250" (ok). Button: "Got it".
3. **Let's find your router:** a radio list of found routers (IP, name, TLS badge), or "Or type an IP". Button: "Use this router".
4. **Save it for next time:** name, icon row, and the Remember sign-in switch with username and password. Button: "Save and open". This saves to My routers.
5. **Done:** "You're all set". Button: "Start over" (design demo only).

## 5. Menus

Both menus are 16px-radius `dialog` panels with 36px items: icon, label and a shortcut on the right in `muted`. Hover uses the `hover` background. Separators are 1px `divider`. They pop in over 140ms.

**Browser ⋮ menu** (310px, anchored under ⋮):

| Item | Shortcut |
|---|---|
| New router tab | Ctrl+T |
| My routers | Ctrl+Shift+O |
| Add a router… | Ctrl+D |
| *(separator)* | |
| Zoom row: − 100% + and full screen | |
| **Theme row:** three swatch buttons (Graphite, Midnight, Violet); the selected one has a 2px accent border | |
| Find on page… | Ctrl+F |
| Print… | Ctrl+P |
| *(separator)* | |
| Security for old routers… | |
| Saved sign-ins | |
| Clear browsing data… | Ctrl+Shift+Del |
| *(separator)* | |
| Settings | |
| Help and feedback | F1 |
| About Router Page | |
| *(separator)* | |
| Exit | |

**Router menu** (250px): opened by right-click on a tile or mini tile, or by the tile's **⋯**. The header is "{name} · {ip}".

| Item | Shortcut |
|---|---|
| Open | Enter |
| Open in new tab | Ctrl+click |
| Open in new window | Shift+click |
| *(separator)* | |
| Copy IP address | |
| Check connection | Shows a toast "answered in 3 ms" or "not answering" |
| Save sign-in… or Forget saved sign-in | |
| Edit… | F2 |
| *(separator)* | |
| Remove | Del, in `bad` colour |

Both ⋯ and right-click open the same menu: ⋯ is for people who don't know about right-click.

**Toasts:** a pill at the bottom centre, 60px up, with a coloured dot (`ok` or `bad`). It shows for 2.6s.

## 6. Router art

- **Two different jobs:**
  - **Hero router** (start page, onboarding, loading idea 1): the owner picks one from 30 approved options. The canvas has a picker for this. It is a design-time choice, not a user setting: ship one default, and ask the owner which.
  - **Saved router icons** (tiles, dialog, menus): user-selectable images from `assets/routers/`.
- **Animations** (see `slot.js`):
  - The 2D image floats ±4px over about 6s.
  - Hover tilts it in 3D, with a sheen.
  - LEDs light by pattern: `boot`, `chase`, `traffic` or `steps`. Positions are percentages in `catalog.js`.
  - Respect `prefers-reduced-motion`.
- **3D options** use three.js with GLB. You drag to turn, hover to lift, and click to hop. GLBs are in `router images/3d routers/`: `router.glb` (gaming, `glb:rezus`), `router_we.glb` (`glb:we`) and `router_with_antennas.glb` (`glb:antennas`). `wi-fi_router.glb` was excluded by the owner.
- **Licences: check them before shipping.**
  - "Router We" (AmrTi70) and "ROUTER" (ReZuSZverus) are **CC BY 4.0**, so they need visible credit, for example in About.
  - "Router with antennas" (assetfactory) is under the **Sketchfab Standard** licence.
  - Several 2D images came from stock sites (iStock comps, pngtree). The isometric sheets were watermarked previews. They were used to explore the design and **must be licensed or replaced before release.**

## 7. Data and behaviour

```ts
type SavedRouter = {
  id: number; name: string; ip: string;          // IPv4, private ranges only
  icon: string;                                    // catalog id, e.g. 'white2c', 'setA3'
  creds: boolean; user: string;                    // the password itself lives in the OS vault, never in this object
  status: 'online' | 'offline' | 'checking';      // from a reachability check, not stored
};
```

- **Passwords:** store them with Electron `safeStorage` (Windows DPAPI). Never put them in renderer storage. The design's mock never stores them.
- **Settings:** the theme (`sky`, `midnight` or `violet`), dark mode (light, dark or system), the four security switches, and the recent IPs (the last 3).
- **Opening a router:** reachability check, then the TLS ladder (`src/main/tls-ladder.ts`), then the sign-in (if saved), then the page. Each step drives one loading stage. A failure at any step leads to the error page with the right message.
- **Network scan:** for "Did its address change?" and onboarding step 3. Probe the gateway and the common router IPs on the current subnet.

## 8. Fitting this into the current code

- **Toolbar:** `src/renderer/toolbar.html`, `.css` and `.ts` is the current minimal toolbar, a separate `WebContentsView`. Rebuild it as the tab strip plus toolbar above, and grow the view to 94px.
- **Menus can't be drawn inside the toolbar view,** because they would be clipped at 94px. Either:
  - (a) draw them in a transparent overlay `WebContentsView` above the page, or
  - (b) temporarily grow the toolbar view while a menu is open.

  Native `Menu.popup` is the fallback if needed, but it loses the look.
- **Internal pages** (start page, My routers, onboarding, settings, loading and error) should be local pages served from the app, not from the network. Keep them inside the existing security boundaries (`ipc-guard.ts`, `scope-policy.ts`, `net-policy.ts`), and expose only narrow IPC: list, save and remove routers; open a router; scan; and get or set settings.
- **Both channels have to work:** Modern (Electron 42) and Legacy (Electron 22 / Chrome 108, Windows 7 and 32-bit). Chrome 108 supports everything used here (`backdrop-filter`, CSS variables, `inset`, `gap`).
  - Avoid newer CSS such as `:has()` heavy use, `@container` or `color-mix()`, or check it against Chrome 108 first.
  - Test the glass blur on Windows 7, where it can be slow. Fall back to solid surfaces (`dialog` colours) if it's slow.
- **Accessibility:**
  - Every icon button needs an `aria-label`.
  - Menus use `role="menu"` and `menuitem`, with arrow-key navigation, Esc to close and focus return.
  - Dialogs trap focus.
  - Switches use `role="switch"`.
  - Visible focus rings use the 2px accent colour.

## 9. Open decisions for the owner

1. Which hero router ships by default.
2. Which theme is the default: `sky` (Graphite dark) or `midnight`.
3. Which loading idea to use: 1 (router lights) or 2 (handshake).
4. Whether Onboarding runs only on first launch or can also be opened again from Help.
