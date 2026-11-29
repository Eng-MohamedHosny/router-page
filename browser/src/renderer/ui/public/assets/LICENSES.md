# Shipped UI assets and their licence status

Status values: `licensed`, `CC BY: credit needed`, `stock comp: MUST be licensed/replaced`.

## Fonts

| Asset | Source | Licence | Status |
|---|---|---|---|
| `fonts/plus-jakarta-sans-latin-{400,500,600,700,800}-normal.woff2` | Plus Jakarta Sans by Tokotype, via the `@fontsource/plus-jakarta-sans` npm package | SIL Open Font License 1.1 (`fonts/OFL.txt`) | licensed |
| `fonts/cairo-arabic-{400,500,600,700,800}-normal.woff2` | Cairo by Mohamed Gaber (The Cairo Project Authors), Arabic subset via the `@fontsource/cairo` npm package | SIL Open Font License 1.1 (`fonts/OFL-Cairo.txt`) | licensed |

## 3D models (Modern build only, embedded in `hero3d.js`)

| Asset | Source | Licence | Status |
|---|---|---|---|
| `assets3d/rezus.glb` (default hero, "Gaming · four antennas") | "ROUTER" by ReZuSZverus, Sketchfab | CC BY 4.0 | CC BY: credit needed (shown in About from `app.info().credits`) |
| `assets3d/we.glb` ("Upright · WE style") | "Router We" by AmrTi70, Sketchfab | CC BY 4.0 | CC BY: credit needed |
| `assets3d/antennas.glb` ("Black · two antennas") | "Router with antennas" by assetfactory, Sketchfab | Sketchfab Standard | licensed. Confirm that the purchase/download was made under the Standard licence. |
| `assets/hero/{rezus,we,antennas}.webp` | 2D renders of the three models above, made with `test/ui/gen-twins.mjs` | same as the model each one renders | same as the model |

## Router images (`assets/routers/*.webp`, backgrounds removed with Photoroom)

These are cut-outs of the images in the owner's `router images/` folder, which came from stock sites (iStock comps, pngtree and similar). They were used to explore the design.

| Assets | Source | Status |
|---|---|---|
| `setA1`–`setA6`, `setB1`–`setB4`, `setB6` (isometric) | two watermarked iStock preview sheets ("isometric wireless wifi router…", `istockphoto-*.jpg`) | stock comp: MUST be licensed/replaced |
| `white2a`, `white2c`, `black3a`, `black3b`, `black3d`, `black3e`, `graphite3`, `gaming4`, `slate2`, `front2`, `icon1` (photos) | stock photos (`istockphoto-*.jpg`, `pngtree-*.webp`, `black wi fi router (1).jpg`, `Modern Wi-Fi Router with Glowing LEDs.png`, `new 2d images/`) | stock comp: MUST be licensed/replaced. The original source and licence of each file still needs to be confirmed. |

Curation: `white2b` and `black3c` were removed (they looked the same as `white2c` and `black3e`; saved routers
move to those). `icon1` was cut out of its blue square again with `test/ui/gen-cutout.mjs` (from the canvas
original, not Photoroom) and its Wi-Fi sign recoloured blue. Its licence status is unchanged.

## Drawn routers (`svg:front`, `svg:app` in `lib/catalog.gen.ts`)

| Asset | Source | Status |
|---|---|---|
| Inline SVG drawings | made for this project on the design canvas | licensed (project-owned) |
