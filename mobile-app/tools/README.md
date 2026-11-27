# Mobile App Asset & Token Tools

Node ESM scripts (no extra npm dependencies at the repo root; `copy-assets.mjs` reuses `esbuild` from `browser/node_modules`) that keep Android assets and theme tokens in sync with `browser/` and `docs/design-handoff/`.

## Tools

### `copy-assets.mjs`
Extracts shared desktop browser assets into `mobile-app/app/src/main/assets/`:
- `signin/models.json` — deterministic sign-in model definitions generated from `browser/src/main/signin/models/*.ts` (registry order preserved, generic last), with `"__RP_ORIGIN__"` as `originPlaceholder` in `probeScript`, `observeScript`, and `verifyStateScript`.
- `compat/ie-shims.js` — Chrome-108-compatible IIFE built from `browser/src/shims/router-shims.ts` and wrapped via `buildShimSource` from `browser/src/main/shim-injector.ts` (`probe: false`).
- `signin/SOURCE.json` — LF-normalised SHA-256 digests of every source file used and generated output for drift detection.

```sh
node mobile-app/tools/copy-assets.mjs          # regenerate assets
node mobile-app/tools/copy-assets.mjs --check  # fail if sources or outputs drifted
```

### `tokens-to-kotlin.mjs`
Generates `mobile-app/app/src/main/java/io/github/engmohamedhosny/routerpage/ui/theme/Tokens.kt` from `docs/design-handoff/tokens.json`:
- Typed Compose `Color(0xAARRGGBB)` palettes (`RpPalette`, `RpTheme`, per-theme `SkyTheme` / `MidnightTheme` / `VioletTheme`, and `RpThemes` registry).
- Any non-colour token sections (`radii`, `sizes`, `fonts`, etc.) added to `tokens.json` are emitted as Kotlin `const val` objects.

```sh
node mobile-app/tools/tokens-to-kotlin.mjs          # regenerate Tokens.kt
node mobile-app/tools/tokens-to-kotlin.mjs --check  # fail if tokens.json or Tokens.kt drifted
```

## When to rerun
- Rerun `copy-assets.mjs` after any edit to `browser/src/main/signin/models/**`, `browser/src/main/shim-injector.ts`, or `browser/src/shims/router-shims.ts`.
- Rerun `tokens-to-kotlin.mjs` after any edit to `docs/design-handoff/tokens.json`.
- Both `--check` commands are intended for CI and pre-release gates.

## Tests

```sh
node --test mobile-app/tools/test/*.test.mjs
```
