import * as THREE from 'three';
import { RoundedBoxGeometry } from 'three/examples/jsm/geometries/RoundedBoxGeometry.js';
import { RoomEnvironment } from 'three/examples/jsm/environments/RoomEnvironment.js';
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js';
import * as Slot from './slot.js';
import { GLTFLoader } from 'three/examples/jsm/loaders/GLTFLoader.js';

// ---------- helpers ----------
function canvasTex(w, h, draw) {
  const c = document.createElement('canvas');
  c.width = w; c.height = h;
  const g = c.getContext('2d');
  draw(g, w, h);
  const t = new THREE.CanvasTexture(c);
  t.colorSpace = THREE.SRGBColorSpace;
  t.anisotropy = 8;
  return t;
}

function roundedRectShape(w, h, r, cx = 0, cy = 0) {
  const s = new THREE.Shape();
  const x = cx - w / 2, y = cy - h / 2;
  s.moveTo(x + r, y);
  s.lineTo(x + w - r, y);
  s.quadraticCurveTo(x + w, y, x + w, y + r);
  s.lineTo(x + w, y + h - r);
  s.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  s.lineTo(x + r, y + h);
  s.quadraticCurveTo(x, y + h, x, y + h - r);
  s.lineTo(x, y + r);
  s.quadraticCurveTo(x, y, x + r, y);
  return s;
}
function roundedRectPath(w, h, r, cx, cy) {
  const p = new THREE.Path();
  const x = cx - w / 2, y = cy - h / 2;
  p.moveTo(x + r, y);
  p.lineTo(x + w - r, y);
  p.quadraticCurveTo(x + w, y, x + w, y + r);
  p.lineTo(x + w, y + h - r);
  p.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
  p.lineTo(x + r, y + h);
  p.quadraticCurveTo(x, y + h, x, y + h - r);
  p.lineTo(x, y + r);
  p.quadraticCurveTo(x, y, x + r, y);
  return p;
}

function shadowTexture() {
  return canvasTex(256, 256, (g, w, h) => {
    const grd = g.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, w / 2);
    grd.addColorStop(0, 'rgba(0,0,0,0.55)');
    grd.addColorStop(0.45, 'rgba(0,0,0,0.22)');
    grd.addColorStop(1, 'rgba(0,0,0,0)');
    g.fillStyle = grd; g.fillRect(0, 0, w, h);
  });
}

function glowTexture() {
  return canvasTex(128, 128, (g, w, h) => {
    const grd = g.createRadialGradient(w / 2, h / 2, 0, w / 2, h / 2, w / 2);
    grd.addColorStop(0, 'rgba(255,255,255,1)');
    grd.addColorStop(0.25, 'rgba(255,255,255,0.55)');
    grd.addColorStop(1, 'rgba(255,255,255,0)');
    g.fillStyle = grd; g.fillRect(0, 0, w, h);
  });
}

// ---------- materials ----------
function plastic(color, opts = {}) {
  return new THREE.MeshPhysicalMaterial({
    color, roughness: 0.38, metalness: 0, clearcoat: 0.35, clearcoatRoughness: 0.35, ...opts
  });
}

// ---------- Model B: upright router on a stand (built from the HG531-style reference photos) ----------
function drawRJ45(g, x, y, w, h) {
  // socket opening with the key notch at the bottom and gold pins at the top
  g.fillStyle = '#2a2418';
  g.beginPath();
  g.moveTo(x, y); g.lineTo(x + w, y); g.lineTo(x + w, y + h * 0.78);
  g.lineTo(x + w * 0.68, y + h * 0.78); g.lineTo(x + w * 0.68, y + h);
  g.lineTo(x + w * 0.32, y + h); g.lineTo(x + w * 0.32, y + h * 0.78);
  g.lineTo(x, y + h * 0.78); g.closePath(); g.fill();
  g.fillStyle = '#c9a641';
  for (let i = 0; i < 8; i++) g.fillRect(x + w * 0.12 + i * (w * 0.76 / 8), y + 2, w * 0.05, h * 0.28);
}

function buildUpright(ctx) {
  const root = new THREE.Group();
  const W = 2.4, H = 1.75, D = 0.56;
  const shellMat = plastic(0xf1efea, { roughness: 0.42 });
  const faceMat = plastic(0xf4f2ee, { roughness: 0.36, clearcoat: 0.45 });
  const grooveMat = new THREE.MeshStandardMaterial({ color: 0xc2baad, roughness: 0.85 });
  const green = new THREE.Color(ctx.ledColor || '#7dff3a');

  const body = new THREE.Group();
  body.position.y = 0.2 + H / 2;
  root.add(body);

  // one solid body: flat sides, rounded edges front and back, and only a hairline seam around it
  const R = 0.13;
  const shell = new THREE.Mesh(new RoundedBoxGeometry(W, H, D, 10, R), shellMat);
  body.add(shell);
  const seamShape = roundedRectShape(W + 0.006, H + 0.006, R + 0.003);
  seamShape.holes.push(roundedRectPath(W - 0.03, H - 0.03, R - 0.015, 0, 0));
  const seamGeo = new THREE.ExtrudeGeometry(seamShape, { depth: 0.007, bevelEnabled: false, curveSegments: 24 });
  const seam = new THREE.Mesh(seamGeo, grooveMat);
  seam.position.z = D / 2 - D * 0.3;
  body.add(seam);
  const faceZ = D / 2 + 0.002;

  // labels (7) and LEDs above them, as on the reference: left-aligned in the upper part of the face
  const labels = ['Power', 'ADSL', 'Internet', 'WLAN', 'WPS', 'LAN1', 'LAN2'];
  const pitch = W * 0.068;
  const x0 = -W / 2 + W * 0.17;
  const labelY = H / 2 - H * 0.235;
  const labelTex = canvasTex(1400, 100, (g, w, h) => {
    g.clearRect(0, 0, w, h);
    g.fillStyle = '#5d6168';
    g.font = '500 50px Arial, Helvetica, sans-serif';
    g.textAlign = 'center'; g.textBaseline = 'middle';
    labels.forEach((t, i) => g.fillText(t, (i + 0.5) * (w / labels.length), h / 2));
  });
  const labelW = pitch * labels.length;
  const labelMesh = new THREE.Mesh(new THREE.PlaneGeometry(labelW, labelW * 100 / 1400), new THREE.MeshBasicMaterial({ map: labelTex, transparent: true, toneMapped: false }));
  labelMesh.position.set(x0 - pitch / 2 + labelW / 2, labelY, faceZ);
  body.add(labelMesh);

  const leds = [];
  const glowTex = glowTexture();
  labels.forEach((_, i) => {
    const x = x0 + i * pitch;
    const dot = new THREE.Mesh(new THREE.CircleGeometry(0.022, 24), new THREE.MeshBasicMaterial({ color: 0xe9e6df, toneMapped: false, transparent: true, opacity: 0.0 }));
    dot.position.set(x, labelY + 0.085, faceZ + 0.001);
    body.add(dot);
    const glow = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTex, color: green, transparent: true, depthWrite: false, opacity: 0, toneMapped: false }));
    glow.scale.set(0.15, 0.15, 1);
    glow.position.set(x, labelY + 0.085, faceZ + 0.012);
    body.add(glow);
    leds.push({ dot, glow, green: true });
  });

  // temporary ISP logo (centered, lower half of the face); hidden with opts.logo === false
  if (ctx.logo !== false) {
    const logoTex = canvasTex(512, 512, (g, w, h) => {
      g.clearRect(0, 0, w, h);
      g.fillStyle = '#4f1d63';
      g.beginPath();
      g.moveTo(300, 28);
      g.bezierCurveTo(210, 70, 168, 150, 222, 205);
      g.bezierCurveTo(262, 245, 262, 288, 214, 318);
      g.bezierCurveTo(300, 322, 342, 262, 318, 214);
      g.bezierCurveTo(296, 168, 240, 150, 300, 28);
      g.closePath(); g.fill();
      g.fillStyle = '#7d3f92';
      g.beginPath();
      g.moveTo(288, 60);
      g.bezierCurveTo(250, 100, 246, 150, 282, 190);
      g.bezierCurveTo(300, 210, 312, 240, 300, 270);
      g.bezierCurveTo(328, 236, 320, 200, 292, 172);
      g.bezierCurveTo(262, 140, 262, 100, 288, 60);
      g.closePath(); g.fill();
      g.fillStyle = '#4a4a50';
      g.font = '600 150px "Arial Rounded MT Bold", "Varela Round", Arial, sans-serif';
      g.textAlign = 'center'; g.textBaseline = 'alphabetic';
      g.fillText('we', 262, 470);
    });
    const logo = new THREE.Mesh(new THREE.PlaneGeometry(0.62, 0.62), new THREE.MeshBasicMaterial({ map: logoTex, transparent: true, toneMapped: false }));
    logo.position.set(0, -H * 0.17, faceZ + 0.001);
    body.add(logo);
  }

  // side: round power button + reset pinhole (right side, low, near the front)
  const sideX = W / 2 + 0.001;
  const btn = new THREE.Mesh(new THREE.CylinderGeometry(0.06, 0.06, 0.03, 32), plastic(0xe9dfc4, { roughness: 0.5 }));
  btn.rotation.z = Math.PI / 2;
  btn.position.set(sideX + 0.01, -H / 2 + 0.16, D / 2 - 0.2);
  body.add(btn);
  const pin = new THREE.Mesh(new THREE.CircleGeometry(0.012, 16), new THREE.MeshBasicMaterial({ color: 0x222222 }));
  pin.rotation.y = Math.PI / 2;
  pin.position.set(sideX + 0.002, -H / 2 + 0.34, D / 2 - 0.2);
  body.add(pin);

  // ----- back -----
  const backZ = -D / 2 - 0.001;
  // vent: one long recessed channel with slots
  const ventCh = new THREE.Mesh(new RoundedBoxGeometry(W * 0.74, 0.1, 0.02, 3, 0.045), new THREE.MeshStandardMaterial({ color: 0xe3dfd6, roughness: 0.7 }));
  ventCh.position.set(0, H / 2 - 0.17, backZ + 0.004);
  body.add(ventCh);
  const slotMat = new THREE.MeshStandardMaterial({ color: 0x8f877a, roughness: 0.9 });
  for (let i = 0; i < 6; i++) {
    const v = new THREE.Mesh(new THREE.BoxGeometry(0.2, 0.035, 0.01), slotMat);
    v.position.set(-0.72 + i * 0.29, H / 2 - 0.17, backZ - 0.008);
    body.add(v);
  }
  // sticker (generic, no brand text)
  const stickerTex = canvasTex(1024, 470, (g, w, h) => {
    g.fillStyle = '#ffffff'; g.fillRect(0, 0, w, h);
    g.strokeStyle = '#c9ced6'; g.lineWidth = 6; g.strokeRect(3, 3, w - 6, h - 6);
    g.fillStyle = '#7d838c';
    [[150, 46, 560, 24], [150, 92, 300, 20], [150, 132, 420, 20], [40, 190, 560, 34], [40, 250, 380, 18], [40, 284, 300, 18], [40, 318, 300, 18], [40, 352, 260, 18], [40, 386, 330, 18], [40, 440, 560, 14]].forEach(([x, y, ww, hh]) => g.fillRect(x, y, ww, hh));
    g.fillRect(40, 40, 90, 90);
    g.fillRect(760, 220, 150, 70);
    g.fillRect(760, 320, 200, 60);
  });
  const sticker = new THREE.Mesh(new THREE.PlaneGeometry(1.5, 0.69), new THREE.MeshStandardMaterial({ map: stickerTex, roughness: 0.7 }));
  sticker.rotation.y = Math.PI;
  sticker.position.set(0, H / 2 - 0.64, backZ - 0.002);
  body.add(sticker);

  // port bay: recessed strip at the bottom
  const portY = -H / 2 + 0.3;
  const bayFrame = new THREE.Mesh(new RoundedBoxGeometry(W * 0.86, 0.42, 0.02, 3, 0.04), new THREE.MeshStandardMaterial({ color: 0xc9c3b8, roughness: 0.8 }));
  bayFrame.position.set(0, portY, backZ + 0.004);
  body.add(bayFrame);
  const bay = new THREE.Mesh(new THREE.PlaneGeometry(W * 0.84, 0.39), new THREE.MeshStandardMaterial({ color: 0xe7e3db, roughness: 0.8 }));
  bay.rotation.y = Math.PI;
  bay.position.set(0, portY, backZ - 0.007);
  body.add(bay);
  const bayLabels = canvasTex(1024, 60, (g, w, h) => {
    g.clearRect(0, 0, w, h); g.fillStyle = '#b5ad9f'; g.font = '500 30px Arial'; g.textAlign = 'center';
    ['LAN4', 'LAN3', 'LAN2', 'LAN1'].forEach((t, i) => g.fillText(t, 290 + i * 128, 40));
    g.fillText('DSL', 905, 40);
  });
  const bayLbl = new THREE.Mesh(new THREE.PlaneGeometry(W * 0.84, W * 0.84 * 60 / 1024), new THREE.MeshBasicMaterial({ map: bayLabels, transparent: true }));
  bayLbl.rotation.y = Math.PI;
  bayLbl.position.set(0, portY + 0.165, backZ - 0.009);
  body.add(bayLbl);

  // continuous yellow LAN block with 4 sockets
  const lanTex = canvasTex(1024, 256, (g, w, h) => {
    g.fillStyle = '#f0c419'; g.fillRect(0, 0, w, h);
    g.fillStyle = 'rgba(0,0,0,.12)'; g.fillRect(0, h - 10, w, 10);
    for (let i = 0; i < 4; i++) drawRJ45(g, 34 + i * 250, 46, 190, 170);
  });
  const lanW = 1.08, lanH = 0.27;
  const lanBox = new THREE.Mesh(new THREE.BoxGeometry(lanW, lanH, 0.06), [
    new THREE.MeshStandardMaterial({ color: 0xd9ad12 }), new THREE.MeshStandardMaterial({ color: 0xd9ad12 }),
    new THREE.MeshStandardMaterial({ color: 0xf0c419 }), new THREE.MeshStandardMaterial({ color: 0xc89f10 }),
    new THREE.MeshStandardMaterial({ color: 0xf0c419 }), new THREE.MeshStandardMaterial({ map: lanTex, roughness: 0.5 })
  ]);
  lanBox.position.set(0.06, portY - 0.02, backZ - 0.02);
  body.add(lanBox);
  // power jack (left when seen from the back)
  const jack = new THREE.Mesh(new THREE.BoxGeometry(0.17, 0.22, 0.05), new THREE.MeshStandardMaterial({ color: 0x17181b, roughness: 0.5 }));
  jack.position.set(0.78, portY - 0.02, backZ - 0.015);
  body.add(jack);
  const jackHole = new THREE.Mesh(new THREE.CircleGeometry(0.04, 24), new THREE.MeshBasicMaterial({ color: 0x050505 }));
  jackHole.rotation.y = Math.PI;
  jackHole.position.set(0.78, portY - 0.02, backZ - 0.042);
  body.add(jackHole);
  // grey DSL (RJ11) port (right when seen from the back)
  const dslTex = canvasTex(256, 256, (g, w, h) => {
    g.fillStyle = '#a9adb3'; g.fillRect(0, 0, w, h);
    g.fillStyle = '#3c3f44';
    g.fillRect(50, 60, 156, 120); g.fillRect(100, 180, 56, 30);
    g.fillStyle = '#b8963a'; for (let i = 0; i < 4; i++) g.fillRect(80 + i * 28, 62, 10, 34);
  });
  const dsl = new THREE.Mesh(new THREE.BoxGeometry(0.22, 0.24, 0.05), [
    new THREE.MeshStandardMaterial({ color: 0x9a9ea4 }), new THREE.MeshStandardMaterial({ color: 0x9a9ea4 }),
    new THREE.MeshStandardMaterial({ color: 0xa9adb3 }), new THREE.MeshStandardMaterial({ color: 0x8c9096 }),
    new THREE.MeshStandardMaterial({ color: 0xa9adb3 }), new THREE.MeshStandardMaterial({ map: dslTex })
  ]);
  dsl.position.set(-0.82, portY - 0.02, backZ - 0.015);
  body.add(dsl);

  // ----- stand: flat plate with two cutouts in front of the body -----
  const plateW = 1.6, plateD = 1.02;
  const plateShape = roundedRectShape(plateW, plateD, 0.16);
  plateShape.holes.push(roundedRectPath(0.38, 0.42, 0.08, -0.46, -0.1));
  plateShape.holes.push(roundedRectPath(0.38, 0.42, 0.08, 0.46, -0.1));
  const plateGeo = new THREE.ExtrudeGeometry(plateShape, { depth: 0.05, bevelEnabled: true, bevelThickness: 0.025, bevelSize: 0.03, bevelSegments: 4, curveSegments: 20 });
  plateGeo.rotateX(-Math.PI / 2);
  const plate = new THREE.Mesh(plateGeo, shellMat);
  plate.position.set(0, 0.025, 0.2);
  root.add(plate);
  const neck = new THREE.Mesh(new RoundedBoxGeometry(0.7, 0.18, D * 0.8, 3, 0.04), shellMat);
  neck.position.set(0, 0.14, 0);
  root.add(neck);

  root.userData.leds = leds;
  root.userData.size = { w: W, h: H + 0.3 };
  root.position.y = -(H + 0.2) / 2;
  return root;
}

// ---------- Model A: wide router with two antennas ----------
function buildAntennas(ctx) {
  const root = new THREE.Group();
  const W = 2.7, D = 1.75, H = 0.36;
  const white = plastic(0xf5f6f8);
  const base = plastic(0xe3e7ed, { roughness: 0.55 });

  // body: thick rounded slab with a soft dome on top
  const body = new THREE.Mesh(new RoundedBoxGeometry(W, H, D, 8, 0.16), white);
  body.position.y = 0.16 + H / 2;
  root.add(body);
  const dome = new THREE.Mesh(new RoundedBoxGeometry(W - 0.25, 0.12, D - 0.25, 8, 0.06), white);
  dome.position.y = 0.16 + H - 0.03;
  root.add(dome);
  // base / underside, slightly inset
  const under = new THREE.Mesh(new RoundedBoxGeometry(W - 0.2, 0.14, D - 0.2, 4, 0.05), base);
  under.position.y = 0.1;
  root.add(under);
  // glowing vent strip along the front bottom
  const ventTex = canvasTex(1024, 32, (g, w, h) => {
    g.fillStyle = '#000'; g.fillRect(0, 0, w, h);
    g.fillStyle = '#fff';
    for (let x = 4; x < w; x += 14) g.fillRect(x, 4, 7, h - 8);
  });
  const vent = new THREE.Mesh(new THREE.PlaneGeometry(W - 0.55, 0.075), new THREE.MeshBasicMaterial({ color: ctx.accent, map: ventTex, transparent: true, blending: THREE.AdditiveBlending, toneMapped: false }));
  vent.position.set(0, 0.105, (D - 0.2) / 2 + 0.002);
  root.add(vent);
  const ventGlow = new THREE.Mesh(new THREE.PlaneGeometry(W - 0.45, 0.2), new THREE.MeshBasicMaterial({ map: canvasTex(512, 64, (g, w, h) => { const grd = g.createLinearGradient(0, 0, 0, h); grd.addColorStop(0, 'rgba(255,255,255,0)'); grd.addColorStop(0.5, 'rgba(255,255,255,.5)'); grd.addColorStop(1, 'rgba(255,255,255,0)'); g.fillStyle = grd; g.fillRect(0, 0, w, h); }), color: ctx.accent, transparent: true, blending: THREE.AdditiveBlending, depthWrite: false, toneMapped: false, opacity: 0.35 }));
  ventGlow.position.set(0, 0.1, D / 2 + 0.01);
  root.add(ventGlow);
  // feet
  [[-1, -1], [1, -1], [-1, 1], [1, 1]].forEach(([sx, sz]) => {
    const f = new THREE.Mesh(new THREE.CylinderGeometry(0.07, 0.07, 0.05, 20), base);
    f.position.set(sx * (W / 2 - 0.35), 0.025, sz * (D / 2 - 0.3));
    root.add(f);
  });

  // LEDs on the front face
  const leds = [];
  const glowTex = glowTexture();
  const frontZ = D / 2 + 0.002;
  for (let i = 0; i < 8; i++) {
    const x = (i - 3.5) * 0.13;
    const dot = new THREE.Mesh(new THREE.CircleGeometry(0.022, 24), new THREE.MeshBasicMaterial({ color: 0xdfe3e8, toneMapped: false }));
    dot.position.set(x, 0.16 + H / 2 - 0.02, frontZ);
    root.add(dot);
    const glow = new THREE.Sprite(new THREE.SpriteMaterial({ map: glowTex, color: ctx.accent, transparent: true, depthWrite: false, blending: THREE.AdditiveBlending, opacity: 0 }));
    glow.scale.set(0.17, 0.17, 1);
    glow.position.set(x, 0.16 + H / 2 - 0.02, frontZ + 0.01);
    root.add(glow);
    leds.push({ dot, glow });
  }

  // antennas: hinge knuckle + long capsule, tilted outwards
  const antMat = plastic(0xf2f4f7, { roughness: 0.32 });
  [-1, 1].forEach((sx) => {
    const g = new THREE.Group();
    g.position.set(sx * (W / 2 - 0.32), 0.16 + H - 0.02, -D / 2 + 0.28);
    const knuckle = new THREE.Mesh(new THREE.CylinderGeometry(0.075, 0.075, 0.16, 24), antMat);
    knuckle.rotation.z = Math.PI / 2;
    knuckle.position.y = 0.05;
    g.add(knuckle);
    const blade = new THREE.Mesh(new THREE.CapsuleGeometry(0.06, 1.95, 8, 24), antMat);
    blade.position.y = 0.05 + 1.0;
    blade.scale.set(1.25, 1, 0.8);
    const arm = new THREE.Group();
    arm.rotation.z = -sx * 0.13;
    arm.add(blade);
    g.add(arm);
    root.add(g);
  });

  root.userData.leds = leds;
  root.userData.size = { w: W, h: 2.6 };
  root.position.y = -1.15;
  return root;
}

// ---------- scene ----------
const THEMES = {
  light: { exposure: 0.82, env: 0.75, key: 1.8, rim: 0.5, rimColor: 0xffffff, shadow: 0.6 },
  dark: { exposure: 0.85, env: 0.5, key: 2.0, rim: 2.0, rimColor: 0x6fa8ff, shadow: 0.9 }
};

function mount(canvas, opts = {}) {
  const model = opts.model === 'B' ? 'B' : 'A';
  const theme = THEMES[opts.theme] || THEMES.light;
  const accent = new THREE.Color(opts.accent || '#2f7bff');
  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true, preserveDrawingBuffer: !!opts.preserve });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = theme.exposure;
  renderer.outputColorSpace = THREE.SRGBColorSpace;

  const scene = new THREE.Scene();
  const pmrem = new THREE.PMREMGenerator(renderer);
  scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
  scene.environmentIntensity = theme.env;

  const key = new THREE.DirectionalLight(0xffffff, theme.key);
  key.position.set(-3, 5, 3);
  scene.add(key);
  const rim = new THREE.DirectionalLight(theme.rimColor, theme.rim);
  rim.position.set(-4, 3, -4);
  scene.add(rim);
  scene.add(new THREE.HemisphereLight(0xffffff, 0x8890a0, 0.4));

  const camera = new THREE.PerspectiveCamera(28, 1, 0.1, 100);
  const ctx = { accent, ledColor: opts.ledColor, logo: opts.logo };
  const obj = model === 'B' ? buildUpright(ctx) : buildAntennas(ctx);
  const spin = new THREE.Group();
  spin.add(obj);
  scene.add(spin);

  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(model === 'B' ? 3.4 : 4.2, model === 'B' ? 2.0 : 2.8), new THREE.MeshBasicMaterial({ map: shadowTexture(), transparent: true, depthWrite: false, opacity: theme.shadow }));
  shadow.rotation.x = -Math.PI / 2;
  shadow.position.y = obj.position.y + 0.002;
  scene.add(shadow);

  const target = new THREE.Vector3(0, model === 'B' ? 0.05 : 0.0, 0);
  const dist = opts.distance || (model === 'B' ? 7.6 : 9.6);
  const elev = opts.elevation ?? (model === 'B' ? 0.24 : 0.32);
  camera.position.set(0, target.y + Math.sin(elev) * dist, Math.cos(elev) * dist);
  camera.lookAt(target);

  const controls = new OrbitControls(camera, canvas);
  controls.target.copy(target);
  controls.enableZoom = false;
  controls.enablePan = false;
  controls.enableDamping = true;
  controls.minPolarAngle = Math.PI * 0.28;
  controls.maxPolarAngle = Math.PI * 0.52;
  controls.update();

  // LEDs
  const leds = obj.userData.leds;
  let lit = opts.lit ?? leds.length;
  let mask = opts.litMask || null;
  const flicker = opts.flicker ?? (model === 'A');
  function applyLit() {
    leds.forEach((l, i) => {
      const on = mask ? mask.includes(i) : i < lit;
      l.on = on;
      if (l.green) {
        l.dot.material.opacity = on ? 1 : 0;
        l.dot.material.color.set(on ? 0xc8ff9a : 0xe9e6df);
      } else {
        l.dot.material.color.set(on ? accent : 0xe2e5ea);
        if (on) l.dot.material.color.lerp(new THREE.Color(0xffffff), 0.25);
      }
      l.glow.material.opacity = on ? 1 : 0;
    });
  }
  applyLit();

  let rotY = opts.startAngle ?? 0;
  const speed = opts.speed ?? 0.35;
  let autoRotate = opts.autoRotate !== false;
  const sway = !!opts.sway;
  let dragging = false;
  controls.addEventListener('start', () => { dragging = true; });
  controls.addEventListener('end', () => { dragging = false; });

  function resize() {
    const w = canvas.clientWidth || canvas.width, h = canvas.clientHeight || canvas.height;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  }
  const ro = new ResizeObserver(resize);
  ro.observe(canvas);
  resize();

  const clock = new THREE.Clock();
  let raf = 0;
  let visible = true;
  const io = new IntersectionObserver((es) => { const v = es[0].isIntersecting; if (v && !visible) { visible = true; clock.getDelta(); raf = requestAnimationFrame(frame); } else if (!v) { visible = false; cancelAnimationFrame(raf); } });
  io.observe(canvas);
  let last = 0;
  function frame(now) {
    if (!visible) return;
    if (now && now - last < 32) { raf = requestAnimationFrame(frame); return; }
    last = now || 0;
    const dt = Math.min(clock.getDelta(), 0.05);
    const t = clock.elapsedTime;
    if (sway && !dragging) rotY = Math.sin(t * 0.45) * 0.55;
    else if (autoRotate && !dragging) rotY += dt * speed;
    spin.rotation.y = rotY;
    const facing = Math.max(0, Math.min(1, Math.cos(rotY) * 2.2));
    spin.position.y = Math.sin(t * 1.2) * 0.04;
    leds.forEach((l, i) => { if (l.on) l.glow.material.opacity = facing * (flicker ? 0.55 + 0.45 * Math.abs(Math.sin(t * 2.2 + i * 0.9)) : 1); });
    controls.update();
    renderer.render(scene, camera);
    raf = requestAnimationFrame(frame);
  }
  frame();

  return {
    setLit(n) { lit = n; mask = null; applyLit(); },
    setLitMask(m) { mask = m; applyLit(); },
    setAngle(a) { rotY = a; },
    setAutoRotate(v) { autoRotate = v; },
    dispose() { visible = false; cancelAnimationFrame(raf); io.disconnect(); ro.disconnect(); controls.dispose(); renderer.dispose(); }
  };
}

// ---- Imported GLB models: fit to frame, drag to turn, hover bounce, click hop ----
function mountGLB(canvas, opts = {}) {
  const theme = THEMES[opts.theme] || THEMES.light;
  const renderer = new THREE.WebGLRenderer({ canvas, antialias: true, alpha: true, preserveDrawingBuffer: !!opts.preserve });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, 1.5));
  renderer.toneMapping = THREE.ACESFilmicToneMapping;
  renderer.toneMappingExposure = (opts.exposure ?? 1) * theme.exposure;
  renderer.outputColorSpace = THREE.SRGBColorSpace;
  const scene = new THREE.Scene();
  const pmrem = new THREE.PMREMGenerator(renderer);
  scene.environment = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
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
  const size = opts.size || 2.6;
  const shadow = new THREE.Mesh(new THREE.PlaneGeometry(size * 1.7, size * 1.2), new THREE.MeshBasicMaterial({ map: shadowTexture(), transparent: true, depthWrite: false, opacity: theme.shadow }));
  shadow.rotation.x = -Math.PI / 2;
  scene.add(shadow);

  let ready = false;
  const onModel = (gltf) => {
    const m = gltf.scene;
    if (opts.rotX) m.rotation.x = opts.rotX;
    if (opts.yaw) m.rotation.y = opts.yaw;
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
    m.traverse((o) => { if (o.isMesh && o.material) { (Array.isArray(o.material) ? o.material : [o.material]).forEach((mt) => { if (mt.map) mt.map.anisotropy = 4; }); } });
    spin.add(holder);
    ready = true;
  };
  if (opts.key) {
    const waitKey = () => {
      const b64 = window.__GLB && window.__GLB[opts.key];
      if (!b64) { setTimeout(waitKey, 120); return; }
      const bin = atob(b64); const buf = new Uint8Array(bin.length);
      for (let i = 0; i < bin.length; i++) buf[i] = bin.charCodeAt(i);
      new GLTFLoader().parse(buf.buffer, '', onModel);
    };
    waitKey();
  } else new GLTFLoader().load(opts.url, onModel);

  const dist = opts.distance || 8;
  const elev = opts.elevation ?? 0.3;
  camera.position.set(0, Math.sin(elev) * dist, Math.cos(elev) * dist);
  camera.lookAt(0, 0, 0);
  const controls = new OrbitControls(camera, canvas);
  controls.enableZoom = false;
  controls.enablePan = false;
  controls.enableDamping = true;
  controls.minPolarAngle = Math.PI * 0.22;
  controls.maxPolarAngle = Math.PI * 0.52;
  controls.update();

  let rotY = opts.startAngle ?? -0.5;
  const speed = opts.speed ?? 0.35;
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

  function resize() {
    const w = canvas.clientWidth || canvas.width, h = canvas.clientHeight || canvas.height;
    renderer.setSize(w, h, false);
    camera.aspect = w / h;
    camera.updateProjectionMatrix();
  }
  const ro = new ResizeObserver(resize);
  ro.observe(canvas);
  resize();

  const clock = new THREE.Clock();
  let raf = 0, visible = true, last = 0;
  const io = new IntersectionObserver((es) => { const v = es[0].isIntersecting; if (v && !visible) { visible = true; clock.getDelta(); raf = requestAnimationFrame(frame); } else if (!v) { visible = false; cancelAnimationFrame(raf); } });
  io.observe(canvas);
  function frame(now) {
    if (!visible) return;
    if (now && now - last < 32) { raf = requestAnimationFrame(frame); return; }
    last = now || 0;
    const dt = Math.min(clock.getDelta(), 0.05);
    const t = clock.elapsedTime;
    if (!dragging && opts.autoRotate !== false) rotY += dt * (hover ? speed * 0.35 : speed) + dt * spinBoost;
    spinBoost *= Math.pow(0.04, dt);
    spin.rotation.y = rotY;
    hoverAmt += ((hover ? 1 : 0) - hoverAmt) * Math.min(1, dt * 8);
    let y = Math.sin(t * 1.2) * 0.04 + hoverAmt * (0.12 + Math.abs(Math.sin(t * 5)) * 0.06);
    let sq = 1;
    if (hopT >= 0) {
      hopT += dt;
      const p = hopT / 0.7;
      if (p >= 1) hopT = -1;
      else { y += Math.sin(p * Math.PI) * 0.5 * (1 - p * 0.3); sq = 1 + Math.sin(p * Math.PI * 2) * 0.05 * (1 - p); }
    }
    hop.position.y = y;
    hop.scale.set(1 / Math.sqrt(sq), sq, 1 / Math.sqrt(sq));
    shadow.material.opacity = theme.shadow * (1 - Math.min(0.6, y * 0.9)) * (ready ? 1 : 0);
    shadow.scale.setScalar(1 - Math.min(0.3, y * 0.4));
    controls.update();
    renderer.render(scene, camera);
    raf = requestAnimationFrame(frame);
  }
  frame();
  return {
    hop() { hopT = 0; spinBoost = 6; },
    setAngle(a) { rotY = a; },
    dispose() { visible = false; cancelAnimationFrame(raf); io.disconnect(); ro.disconnect(); controls.dispose(); canvas.removeEventListener('pointerenter', onEnter); canvas.removeEventListener('pointerleave', onLeave); canvas.removeEventListener('pointerdown', onDown); canvas.removeEventListener('pointerup', onUp); renderer.dispose(); }
  };
}

window.Router3D = { mount, mountGLB, catalog: () => Slot.find, slot: (el, o) => Slot.slot(el, o, window.Router3D), picker: Slot.picker };
