# Router Page Android: mobile design handoff

**Source:** the owner's Claude Design canvas "Router Page Android — mobile screens" (https://claude.ai/artifact/MG98ywK1oCtEuuZMWLRL16), exported 2026-11-27.
- `project/*.dc.html`: each artboard's full source. All sizes, colours, radii, copy and states are written inline in the markup and in each file's `renderVals()`, so read the source as the spec.
- `project/canvas.json`: the board index (titles and layout).
- The boards can't be rendered outside claude.ai (`support.js` is the canvas runtime). To look at one, ask the orchestrator for a screenshot, or open the canvas link.

## Owner rules
- **Exact numbers, not pictures.** Build from the `.dc.html` source values 1:1. The phone frames are 360×800 px, so 1 px = 1 dp and font px = sp. Copy paddings, gaps, sizes, radii, borders, font size/weight/tracking, colours/alpha, shadows and icon paths exactly. Anything Compose can't express (CSS backdrop-filter) gets as close as possible and goes on a list in the notes.
- **English only for now** (owner, 2026-11-27). Build English strings only. Keep layouts RTL-safe, but don't add Arabic strings or Arabic screens.
- **How to read the rows:** the boards' Arabic rows are drawn in Graphite dark. Use them only as the **dark-mode style reference** and ignore their RTL layout and Arabic copy. Light = the English rows. Dark = the English layout with the Arabic rows' styling.
- Style: `docs/mobile/design-brief.md`. Sky light by default, Graphite dark, Plus Jakarta Sans, glass, the router icon (never a grid).
- The foundation already exists in `ui/theme/**` + `ui/components/**` (M2 foundation). Reuse and extend it; don't fork it.

## Boards
| Board | File | Content |
|---|---|---|
| M1 | `Icon.dc.html` | App icon (adaptive + monochrome) and the splash |
| M1b | `Splash.dc.html` | 3 splash animation concepts (D: the router lands in its start-page spot; E: the loading line draws the browser; F: glass forms the name, then becomes the card). **Owner picks one.** |
| M2 | `Onboarding.dc.html` | Onboarding steps |
| M3 | `Main.dc.html` | Start page = new tab, and the router-view top bar |
| M3b | `TabCount.dc.html` | 3 light-mode options for the tab-count button. **Owner picks one.** Dark uses the current style. |
| M4 | `Tabs.dc.html` | Tab switcher |
| M5 | `Routers.dc.html` | My routers grid, the router menu bottom sheet, search |
| M6 | `AddEdit.dc.html` | Add / Edit router |
| M7 | `Loading.dc.html` | Loading ("the router wakes up"), the sign-in prompts, toasts |
| M8 | `Errors.dc.html` | Error pages |
| M9 | `Sheets.dc.html` | ⋮ menu sheet, diagnostics sheet, find bar |
| M10 | `Settings.dc.html` | Settings, About |
| M11 | `Dialogs.dc.html` | Dialogs, empty states |

## Assets (`assets/`, named by canvas asset id)
| File | Used as |
|---|---|
| `cbecfdde3fe3785cf0c34b68cd497438.webp` | router image `white2c` (the "Home router" tile, menu header) |
| `f8e41e6da24a11c0ebd27082c0a6fc5d.webp` | router image `black3c` |
| `c8b4c7e32f30c51e867b67c0ed77855f.webp` | router image `setA3` |
| `a91439219b25dcf6561badc3bf1bdc8f.webp` | router image `setA6` |
| `fb36575393febc8935506e5b1c8644de.webp` | router image `graphite3` |
| `3b5b009b683b04e87fc47ce4ff009025.webp` | router image `slate2` |
| `1539a80ef8bc07279aa4835e3f099bcf.webp` | router image `setB1` (the add/edit icon row, onboarding, settings) |
| `96ae587ff514ce6ef6c6852e8aee2592.webp` | the router image in onboarding and dialogs |
| `d1c4d77189120a2480ed9a6fdc96f63d.js` | `window.Router3D` (the three.js 3D router used on the canvas: `glb:rezus`) |

- **The 3D hero on the phone:** frames pre-rendered from the same 3D model (plan §8), not live WebGL.
- On low-RAM devices: a single static frame.
