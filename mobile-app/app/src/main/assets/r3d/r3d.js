// Mounts one of the desktop's 3D routers (its `glb:*` catalog options, the same Router3D code:
// float, drag to turn, tap to hop, the model's lights). The app reads the page's state from its title,
// so it needs no JavaScript interface:
//   r3d:loading -> r3d:ready | r3d:nowebgl | r3d:error | r3d:lost
//
// Query: model=rezus|we|antennas, theme=light|dark, motion=reduce (no turning on its own).
(function () {
  'use strict';

  var query = new URLSearchParams(location.search);
  var dark = query.get('theme') === 'dark';
  var still = query.get('motion') === 'reduce';
  // The `opts` of the desktop catalog's entries "glb:rezus", "glb:we" and "glb:antennas"
  // (browser/src/renderer/ui/lib/catalog.gen.ts); what is left out is the bundle's own default, which
  // is hero3d.ts's too. Plain JSON: Router3DModelTest compares it with the catalog.
  var MODELS = {
    "rezus": { "url": "router.glb", "startAngle": -0.5, "distance": 7, "exposure": 1.1, "darkExposure": 1.7 },
    "we": { "url": "we.glb", "startAngle": 2.64, "distance": 6.4, "size": 2.4 },
    "antennas": { "url": "antennas.glb", "startAngle": 2.64, "distance": 7.6, "elevation": 0.22, "exposure": 1.1, "darkExposure": 1.7 }
  };
  var name = query.get('model');
  var model = Object.prototype.hasOwnProperty.call(MODELS, name) ? MODELS[name] : MODELS.rezus;
  var START_ANGLE = model.startAngle;
  // the empty scene is one draw (the shadow); the smallest model (antennas) adds five
  var MODEL_DRAWS = 2;

  var pace = window.R3DPace;
  var canvas = document.getElementById('router');
  var router = null;
  var touches = 0;
  var boosted = false;
  var calm = 0;
  // Held at its first pose (it still floats) until the app lets it turn: the app's still of that pose
  // can then stand in, unnoticed, while the view moves from one screen to the next.
  var held = true;

  function state(name) { document.title = 'r3d:' + name; }

  function apply() { pace.smooth(boosted || touches > 0); }

  // 60 fps while a finger is on the router, and for a moment after (the damping and the hop)
  function down() {
    clearTimeout(calm);
    touches = 1;
    apply();
  }
  function up() {
    clearTimeout(calm);
    calm = setTimeout(function () { touches = 0; apply(); }, 1200);
  }
  canvas.addEventListener('pointerdown', down);
  canvas.addEventListener('pointerup', up);
  canvas.addEventListener('pointercancel', up);
  canvas.addEventListener('webglcontextlost', function () { state('lost'); });
  canvas.addEventListener('contextmenu', function (e) { e.preventDefault(); });

  window.addEventListener('error', function () {
    if (document.title !== 'r3d:ready') state('error');
  });

  window.R3D = {
    /** The app asks for 60 fps while the router flies in. */
    boost: function (on) { boosted = !!on; apply(); },
    /** true: stay at the first pose; false: turn. */
    hold: function (on) { held = !!on; },
    pause: function () { pace.pause(); },
    resume: function () { pace.resume(); },
  };

  try {
    router = window.Router3D.mountGLB(canvas, {
      url: model.url,
      theme: dark ? 'dark' : 'light',
      exposure: (dark ? model.darkExposure : model.exposure) || 1,
      startAngle: START_ANGLE,
      distance: model.distance,
      elevation: model.elevation,
      size: model.size,
      speed: 0.35,
      autoRotate: !still,
    });
  } catch (e) {
    state('nowebgl');
    return;
  }

  pace.before(function () { if (held) router.setAngle(START_ANGLE); });

  // The model is in the picture: put it back in its first pose (it matches the app's still of it),
  // let that frame reach the screen, then say so.
  pace.watch(function (draws) {
    if (draws < MODEL_DRAWS) return;
    pace.watch(null);
    router.setAngle(START_ANGLE);
    var frames = 0;
    var wait = function () {
      frames += 1;
      if (frames < 4) window.requestAnimationFrame(wait);
      else state('ready');
    };
    window.requestAnimationFrame(wait);
  });
})();
