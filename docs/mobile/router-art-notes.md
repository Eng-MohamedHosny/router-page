# Router art in the Android app

The 2D pictures and their lights are the desktop app's: 22 photos/isometrics and 2 drawn routers.

- Catalog: `ui/components/RouterArtCatalog.kt` and `res/drawable-nodpi/router_art_*.webp` are
  generated. After a desktop catalog change run `node mobile-app/tools/gen-router-art.mjs`;
  `RouterImageTest` fails while the two differ.
- Drawn routers: animated in `DrawnRouterArt.kt`, still twins in `res/drawable/router_art_svg_*.xml`
  (both hand-ported; the still ones have no text labels).
- Drawing: `RouterArt` (lights over the picture); timings in `RouterArtTiming.kt`, from
  `public/css/ui.css` and `drawn.css`. Not ported: the float, shadow and hover effects on photos.
- Lights hold still when system animations are off and on low-RAM phones.
- Plain pictures (no lights): offline routers, the 3D view's fallback still, Settings.
- Behind the sign-in sheet the lights are lit but still (it is blurred).
- Step-lit mode (`step = 0..8`) exists, but no screen uses it: the loading screen shows the 3D router.
- Stored icons are catalog ids; older names are read by `findRouterImage` (`Black3c` -> `black3e`),
  anything unknown is `white2c`.
- Screenshots fix the time with `LocalRouterArtSeconds`.
