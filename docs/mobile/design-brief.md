# Router Page Android: design brief for Claude Design

Make the mobile screens in the **same design system as the desktop canvas** (`docs/design-handoff/`: `tokens.json`, HANDOFF.md, the boards).
- The same colours, glass cards, router art, wording and tone. Only adapt the layout to a phone.

## Style: the same as the desktop final design (the owner's #1 rule)
The phone must look like the same product as the **final desktop screens the owner chose**. Those are the canvas boards `00 Final` (start), `00b Onboarding`, `00c My routers`, `00d Linked flow` and `00e Loading`. They are exported in `docs/design-handoff/boards/` (`Final`, `Onboarding`, `Routers`, `Flow`, `Loading`).
- Only those boards count. The older boards (01 Orbit, 02 Signal, 04 Glass, 09 Arabic-first, 10 Status Lights and the art galleries) are history. Don't copy them.
- **Glass style:**
  - A soft coloured background with the two large blurred blobs (`blobA`, `blobB`).
  - Frosted glass panels: a semi-transparent fill, a 1px `glassLine` border and the backdrop blur.
  - On low-end phones, the same solid `dialog` fallback the desktop uses.
- **Theme:** `sky` is the default. Light is Sky (bg `#EDF3F9`, accent `#0A7CC2`), dark is Graphite (bg `#0F1115`, accent `#5CC6FF`). Midnight and Violet stay as options. Use less purple: the owner prefers the light blue.
- **Type and icons:**
  - Plus Jakarta Sans, 400–800, with the same weights per role as desktop.
  - 2px-stroke line icons.
  - Routers are always a **router icon**, never a grid.
- **Router art:**
  - The start-page hero is the 4-antenna gaming router (`glb:rezus`), like desktop.
  - There's no purple glow behind routers on cards.
- **Pieces that carry over, restyled only for size:**
  - The address pill with its `TLS 1.0` / `LOCAL` badge.
  - The 2px loading line on the bar's bottom edge, with its soft glow.
  - The status dots, the IP chips and the tile layout (status, image, name, IP, sign-in footer, ⋯).
  - The checklist and LED wake-up of loading idea 1.
  - The error card and tips.
  - The dialog fields.
  - The Theme row in the ⋮ menu.
- **Wording:** the same desktop copy, word for word, where the screen is the same, for example "Let's open your router" and "Opening {name}".
- **Check:** put each phone screen next to its desktop board. Anyone should see they're the same app.

**For every screen:**
- light and dark;
- English (LTR) and Arabic (RTL);
- frame 360×800 (the baseline cheap phone); also check 320×640 for very small phones.
- Android conventions: a system back gesture, a bottom sheet instead of a dropdown where it reads better, touch targets ≥ 48dp.

## Tabs on mobile (confirmed by the owner, 2026-11-27)
The tab switcher cards, the tab-count button and "+ New tab" use the same glass cards, tokens and router icons as the desktop final design (above).
- **Like Chrome on Android, not like the desktop tab strip:**
  - The top bar has a **tab-count button** (a square with the number).
  - Tapping it opens the **tab switcher**: a 2-column grid of cards, each with a page thumbnail, the router icon, name and IP, and ✕. It has a "+ New tab" button.
- **A new tab = the start page** (the same content as desktop 00 Final).
- **There's a tab limit for cheap phones:** 4 tabs, or 2 on low-RAM devices. A background tab may be discarded and reloads when you come back. This needs a small "reloaded" hint.

## Screens
1. **App icon:** the adaptive icon (foreground + background layers) from the lavender router tile, plus a monochrome themed icon. Splash: the icon on `bg`.
2. **Onboarding** (desktop 00b, adapted): Welcome · Why your browser says no · **Local network permission** (new: why we ask, and an "Allow" button) · Let's find your router · Save it for next time · Done.
3. **Start page = new tab** (desktop 00 Final):
   - the hero router;
   - "Let's open your router";
   - the address field + Open;
   - the IP chips (wrapping to 2 rows if needed);
   - a horizontal "Your routers" strip + See all.
4. **Tab switcher** (above).
5. **Router view top bar:**
   - back, the address pill (`TLS 1.0` / `LOCAL` badge), the tab count, ⋮;
   - the 2px loading line;
   - it hides on scroll down and comes back on scroll up.
   - Also the 36px legacy strip ("Opened with legacy TLS 1.0… signed in automatically"), compact.
   - The router page itself is desktop-width with pinch zoom.
6. **My routers:** a 2-column grid of the desktop tiles (status, image, name, IP, sign-in footer, ⋯) + search + Add. A long-press or ⋯ opens the **router menu as a bottom sheet** (desktop §5 router menu, minus "new window").
7. **Add/Edit router:** a full-screen sheet with name, IP, the icon row, and the Remember sign-in switch + username/password.
   - The note reads "Encrypted on this phone".
   - An extra opt-in row, "Sign in silently on this Wi-Fi (needs location)", for http-only routers.
8. **Loading** ("the router wakes up", desktop Idea 1): the large router image with its LEDs, "Opening {name}", the 4-step checklist.
9. **Sign-in prompts and toasts:**
   - a "Sign in to {name}?" bottom sheet (http-only routers, every session);
   - toasts: signed in automatically / not supported yet / wrong password / answered in 3 ms.
10. **HTTP sign-in dialog** (the router asks for a username/password: HTTP 401).
11. **Error pages** (desktop error card + tips), one per case:
    - can't reach {name} (with Scan network);
    - Wi-Fi off / only mobile data;
    - a VPN is blocking local access;
    - the local network permission was denied;
    - Android System WebView too old (with an Update button).
12. **Diagnostics bottom sheet:** TLS version, cipher, certificate issues, shims, ladder rung, network (Wi-Fi/Ethernet, gateway), and "Copy diagnostics".
13. **⋮ menu as a bottom sheet:**
    - New tab, My routers, Add a router;
    - zoom, theme;
    - Find on page;
    - Security, Saved sign-ins, Clear browsing data;
    - Settings, Help, About.
    - No Print or Exit.
14. **Find on page bar** (at the top, with a match count and up/down).
15. **Settings:** a single-column list: General, Appearance (Light / Dark / Match system + the theme swatches), Security for old routers, Saved sign-ins (Forget), My routers, About.
16. **About:** version, links, credits.
17. **Dialogs:**
    - "Open this public link in your browser?";
    - "Save file" / file saved;
    - a pop-up window from the router (a full-screen sheet with ✕).
18. **Empty states:** no routers saved yet; no routers found by the scan.
