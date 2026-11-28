// Loaded before the 3D bundle. The bundle stays as the boards ship it; what the app needs on top
// (frame rate, pause, "the model is on screen") is done here, around requestAnimationFrame.
//
// The bundle draws a frame when at least 32 ms passed since the last one (about 30 fps, the
// desktop's rate). It reads the time from requestAnimationFrame, so handing it a clock that runs
// twice as fast makes it draw every 16 ms (60 fps) while the router is being dragged or flown in.
// Its motion comes from its own THREE.Clock, so the speed of the animation does not change.
(function () {
  'use strict';

  var nativeFrame = window.requestAnimationFrame.bind(window);
  var rate = 1;
  var virtual = 1;
  var previous = 0;
  var paused = false;
  var held = [];
  var draws = 0;
  var watcher = null;
  var preparer = null;

  // draw calls per frame: the empty scene has one (the shadow), the router adds about twenty
  ['WebGLRenderingContext', 'WebGL2RenderingContext'].forEach(function (name) {
    var proto = window[name] && window[name].prototype;
    if (!proto) return;
    ['drawElements', 'drawArrays'].forEach(function (method) {
      var real = proto[method];
      proto[method] = function () {
        draws += 1;
        return real.apply(this, arguments);
      };
    });
  });

  function schedule(callback) {
    return nativeFrame(function (now) {
      if (paused) {
        held.push(callback);
        return;
      }
      if (now > previous) {
        if (previous > 0) virtual += (now - previous) * rate;
        previous = now;
      }
      draws = 0;
      if (preparer) preparer();
      callback(virtual);
      if (watcher && draws > 0) watcher(draws);
    });
  }

  window.requestAnimationFrame = schedule;

  // The router is drawn a few hundred pixels wide: the model's 1024 px textures look the same at
  // half the size, for a quarter of their memory.
  var MAX_TEXTURE = 512;
  var decode = window.createImageBitmap;
  if (decode) {
    window.createImageBitmap = function (source, options) {
      return decode.apply(window, arguments).then(function (full) {
        var side = Math.max(full.width, full.height);
        if (!(source instanceof Blob) || side <= MAX_TEXTURE) return full;
        var size = {
          resizeWidth: Math.round(full.width * MAX_TEXTURE / side),
          resizeHeight: Math.round(full.height * MAX_TEXTURE / side),
          resizeQuality: 'high',
        };
        return decode.call(window, full, Object.assign({}, options, size)).then(function (small) {
          full.close();
          return small;
        });
      });
    };
  }

  window.R3DPace = {
    /** true: 60 fps; false: the bundle's own 30 fps. */
    smooth: function (on) { rate = on ? 2 : 1; },
    pause: function () { paused = true; },
    resume: function () {
      if (!paused) return;
      paused = false;
      previous = 0;
      held.splice(0).forEach(schedule);
    },
    /** Calls [fn] with the draw count of every frame that drew; null to stop. */
    watch: function (fn) { watcher = fn; },
    /** Calls [fn] before every frame is drawn. */
    before: function (fn) { preparer = fn; },
  };
})();
