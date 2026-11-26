// Modern-only 3D hero (three.js + GLTFLoader + the canvas router3d behaviour: slow turn, drag to turn,
// hover lift, click hop). Built ONLY for the Modern channel (esbuild entries-modern/), so the Legacy build
// carries zero three.js. page.html loads this script only when app.info().webgl3d is true.
// The GLBs are embedded as bytes (binary loader) and parsed in memory: no fetch, CSP connect-src 'none'.
import * as THREE from 'three';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import rezus from '../assets3d/rezus.glb';
import antennas from '../assets3d/antennas.glb';
import we from '../assets3d/we.glb';
import type { Hero3DApi } from '../lib/art';

const MODELS: Record<string, Uint8Array> = { rezus, antennas, we };

const THEMES = {
  light: { exposure: 0.82, env: 0.75, key: 1.8, rim: 0.5, rimColor: 0xffffff, shadow: 0.6 },
  dark: { exposure: 0.85, env: 0.5, key: 2.0, rim: 2.0, rimColor: 0x6fa8ff, shadow: 0.9 },
};

function shadowTexture(): THREE.Texture {
  const c = document.createElement('canvas');
  c.width = c.height = 256;
  const g = c.getContext('2d')!;
  const grd = g.createRadialGradient(128, 128, 0, 128, 128, 128);
  grd.addColorStop(0, 'rgba(0,0,0,0.55)');
  grd.addColorStop(0.45, 'rgba(0,0,0,0.22)');
  grd.addColorStop(1, 'rgba(0,0,0,0)');
  g.fillStyle = grd;
  g.fillRect(0, 0, 256, 256);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  return t;
}

const parsed = new Map<string, Promise<THREE.Group>>();
function load(model: string): Promise<THREE.Group> {
  let p = parsed.get(model);
  if (!p) {
    const bytes = MODELS[model] ?? MODELS.rezus;
    const buf = bytes.buffer.slice(bytes.byteOffset, bytes.byteOffset + bytes.byteLength) as ArrayBuffer;
    const loader = new GLTFLoader();
    // GLTFLoader decodes embedded textures with fetch(blob:) + createImageBitmap, which CSP connect-src 'none'
    // blocks. An <img>-based TextureLoader uses img-src (which allows blob:) instead.
    loader.register((parser: { textureLoader: unknown; options: { manager: THREE.LoadingManager } }) => {
      parser.textureLoader = new THREE.TextureLoader(parser.options.manager);
      return { name: 'rp_img_textures' };
    });
    p = new Promise((res, rej) => loader.parse(buf, '', (g: { scene: THREE.Group }) => res(g.scene), rej));
    parsed.set(model, p);
  }
  return p.then((s) => s.clone(true));
}

const api: Hero3DApi = {
  mount(canvas, o) {
    const view = o.view || {};
    const theme = THEMES[o.theme] || THEMES.light;
    const dark = o.theme === 'dark';
    const exposure = dark ? (view.darkExposure ?? 1) : (view.exposure ?? 1);
    const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true });
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = exposure * theme.exposure;
    renderer.outputColorSpace = THREE.SRGBColorSpace;
    const scene = new THREE.Scene();
    // the reflections the materials are lit by, rendered on the GPU
    const room = () => {
      const pmrem = new THREE.PMREMGenerator(renderer);
      const target = pmrem.fromScene(new RoomEnvironment(), 0.04);
      pmrem.dispose();
      return target;
    };
    let environment = room();
    scene.environment = environment.texture;
    scene.environmentIntensity = theme.env;
    const key = new THREE.DirectionalLight(0xffffff, theme.key);
    key.position.set(-3, 5, 3);
    scene.add(key);
    const rim = new THREE.DirectionalLight(theme.rimColor, theme.rim);
    rim.position.set(-4, 3, -4);
    scene.add(rim);
    scene.add(new THREE.HemisphereLight(0xffffff, 0x8890a0, 0.4));

    const camera = new THREE.PerspectiveCamera(28, 1, 0.1, 100);
    const spin = new THREE.Group();
    const hop = new THREE.Group();
    hop.add(spin);
    scene.add(hop);
    const size = view.size || 2.6;
    const shadow = new THREE.Mesh(new THREE.PlaneGeometry(size * 1.7, size * 1.2), new THREE.MeshBasicMaterial({ map: shadowTexture(), transparent: true, depthWrite: false, opacity: theme.shadow }));
    shadow.rotation.x = -Math.PI / 2;
    scene.add(shadow);

    let ready = false;
    let disposed = false;
    load(o.model).then((m) => {
      if (disposed) return;
      m.updateMatrixWorld(true);
      const box = new THREE.Box3().setFromObject(m);
      const s = size / Math.max(box.max.x - box.min.x, box.max.y - box.min.y, box.max.z - box.min.z);
      const c = box.getCenter(new THREE.Vector3());
      const holder = new THREE.Group();
      m.position.set(-c.x, -box.min.y, -c.z);
      holder.add(m);
      holder.scale.setScalar(s);
      holder.position.y = -((box.max.y - box.min.y) * s) / 2;
      shadow.position.y = holder.position.y + 0.002;
      spin.add(holder);
      ready = true;
      canvas.dispatchEvent(new CustomEvent('rp-hero-ready', { bubbles: true }));
    }).catch(() => { /* keeps the shadow only; the page still works */ });

    const dist = view.distance || 8;
    const elev = view.elevation ?? 0.3;
    camera.position.set(0, Math.sin(elev) * dist, Math.cos(elev) * dist);
    camera.lookAt(0, 0, 0);
    const controls = new OrbitControls(camera, canvas);
    controls.enableZoom = false;
    controls.enablePan = false;
    controls.enableDamping = true;
    controls.minPolarAngle = Math.PI * 0.22;
    controls.maxPolarAngle = Math.PI * 0.52;
    controls.update();

    const still = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
    let rotY = view.startAngle ?? -0.5;
    const speed = 0.35;
    let dragging = false, hover = false, hoverAmt = 0, hopT = -1, spinBoost = 0;
    controls.addEventListener('start', () => { dragging = true; });
    controls.addEventListener('end', () => { dragging = false; });
    const onEnter = () => { hover = true; };
    const onLeave = () => { hover = false; };
    let downAt = 0;
    const onDown = () => { downAt = performance.now(); };
    const onUp = () => { if (performance.now() - downAt < 220) { hopT = 0; spinBoost = 6; } };
    canvas.addEventListener('pointerenter', onEnter);
    canvas.addEventListener('pointerleave', onLeave);
    canvas.addEventListener('pointerdown', onDown);
    canvas.addEventListener('pointerup', onUp);

    // the buffer follows the canvas's CSS size AND the pixel ratio (zooming the screen, or moving to another
    // monitor, changes only the ratio). A new buffer is empty, so it is drawn at once.
    const resize = () => {
      const w = canvas.clientWidth, h = canvas.clientHeight;
      if (!w || !h) return; // not laid out right now: the observer reports the size when it is
      renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
      renderer.setSize(w, h, false);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.render(scene, camera);
    };
    const ro = new ResizeObserver(resize);
    ro.observe(canvas);
    resize();
    window.addEventListener('resize', resize);
    let ratio: MediaQueryList | undefined;
    const onRatio = () => { watchRatio(); resize(); };
    const watchRatio = () => {
      ratio?.removeEventListener('change', onRatio);
      ratio = window.matchMedia(`(resolution: ${window.devicePixelRatio}dppx)`);
      ratio.addEventListener('change', onRatio);
    };
    watchRatio();
    // the view comes back on screen: draw before the next animation frame
    const onVisible = () => { if (!document.hidden) resize(); };
    document.addEventListener('visibilitychange', onVisible);
    // the GPU was reset: three.js restores what it uploaded, but not what it had rendered on the GPU. Without
    // new reflections the router stays flat black.
    const onRestored = () => {
      // the old one died with the context: nothing to free
      environment = room();
      scene.environment = environment.texture;
      resize();
    };
    canvas.addEventListener('webglcontextrestored', onRestored);

    const clock = new THREE.Timer();
    clock.connect(document);
    let raf = 0, visible = true, last = 0;
    const io = new IntersectionObserver((es) => {
      const v = es[0].isIntersecting;
      if (v && !visible) { visible = true; clock.reset(); raf = requestAnimationFrame(frame); }
      else if (!v) { visible = false; cancelAnimationFrame(raf); }
    });
    io.observe(canvas);
    function frame(now?: number) {
      if (!visible || disposed) return;
      if (now && now - last < 32) { raf = requestAnimationFrame(frame); return; }
      last = now || 0;
      clock.update(now);
      const dt = Math.min(clock.getDelta(), 0.05);
      const t = clock.getElapsed();
      if (!dragging && !still) rotY += dt * (hover ? speed * 0.35 : speed) + dt * spinBoost;
      spinBoost *= Math.pow(0.04, dt);
      spin.rotation.y = rotY;
      hoverAmt += ((hover ? 1 : 0) - hoverAmt) * Math.min(1, dt * 8);
      let y = (still ? 0 : Math.sin(t * 1.2) * 0.04) + hoverAmt * (0.12 + Math.abs(Math.sin(t * 5)) * 0.06);
      let sq = 1;
      if (hopT >= 0) {
        hopT += dt;
        const p = hopT / 0.7;
        if (p >= 1) hopT = -1;
        else { y += Math.sin(p * Math.PI) * 0.5 * (1 - p * 0.3); sq = 1 + Math.sin(p * Math.PI * 2) * 0.05 * (1 - p); }
      }
      hop.position.y = y;
      hop.scale.set(1 / Math.sqrt(sq), sq, 1 / Math.sqrt(sq));
      (shadow.material as THREE.MeshBasicMaterial).opacity = theme.shadow * (1 - Math.min(0.6, y * 0.9)) * (ready ? 1 : 0);
      shadow.scale.setScalar(1 - Math.min(0.3, y * 0.4));
      controls.update();
      renderer.render(scene, camera);
      raf = requestAnimationFrame(frame);
    }
    frame();
    return {
      hop() { hopT = 0; spinBoost = 6; },
      dispose() {
        disposed = true; visible = false; cancelAnimationFrame(raf); clock.dispose(); io.disconnect(); ro.disconnect(); window.removeEventListener('resize', resize); ratio?.removeEventListener('change', onRatio); document.removeEventListener('visibilitychange', onVisible); controls.dispose();
        canvas.removeEventListener('webglcontextrestored', onRestored);
        canvas.removeEventListener('pointerenter', onEnter); canvas.removeEventListener('pointerleave', onLeave);
        canvas.removeEventListener('pointerdown', onDown); canvas.removeEventListener('pointerup', onUp);
        environment.dispose(); renderer.dispose();
        renderer.forceContextLoss(); // the canvas is gone: free the GPU context now, not at the next GC
      },
    };
  },
};

window.RPHero3D = api;
window.dispatchEvent(new Event('rp-hero3d-ready'));
