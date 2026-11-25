// Router slot (renders any approved router: built 3D, imported GLB, cut-out photo, isometric or drawn SVG)
// and a compact picker to switch between them on each screen.
import { CATALOG, DRAWN_CSS } from './catalog.js';

const CSS = `
.rs-wrap{position:absolute;inset:0;display:flex;align-items:center;justify-content:center}
.rs-float{position:relative;animation:rsfloat 6s ease-in-out infinite}
@keyframes rsfloat{0%,100%{transform:translateY(0)}50%{transform:translateY(-6px)}}
.rs-fit{position:relative;transition:transform .8s cubic-bezier(.2,.8,.2,1)}
.rs-wrap:hover .rs-fit{transform:perspective(900px) rotateX(7deg) rotateY(-9deg) translateY(-6px) scale(1.03)}
.rs-fit img{position:absolute;inset:0;width:100%;height:100%;display:block;user-select:none;-webkit-user-drag:none}
.rs-shadow{position:absolute;left:12%;right:12%;bottom:-4%;height:9%;border-radius:50%;background:radial-gradient(closest-side,rgba(10,14,30,.28),rgba(10,14,30,0));animation:rsshadow 6s ease-in-out infinite}
.rs-dark .rs-shadow{background:radial-gradient(closest-side,rgba(0,0,0,.6),rgba(0,0,0,0))}
@keyframes rsshadow{0%,100%{transform:scaleX(1);opacity:1}50%{transform:scaleX(.9);opacity:.7}}
.rs-sheen{position:absolute;inset:0;-webkit-mask-size:100% 100%;mask-size:100% 100%;background:linear-gradient(105deg,transparent 30%,rgba(255,255,255,.55) 45%,transparent 60%);background-size:300% 100%;background-position:120% 0;opacity:0;pointer-events:none;mix-blend-mode:soft-light}
.rs-wrap:hover .rs-sheen{animation:rssheen 1.4s ease-out forwards}
@keyframes rssheen{0%{opacity:1;background-position:120% 0}100%{opacity:1;background-position:-40% 0}}
.rs-led{position:absolute;transform:translate(-50%,-50%);border-radius:50%;pointer-events:none}
.rs-led i,.rs-led b{position:absolute;border-radius:50%;transition:opacity .35s}
.rs-led i{inset:-15%;background:var(--off)}
.rs-led b{inset:-180%;background:radial-gradient(closest-side,var(--c) 0,color-mix(in srgb,var(--c) 55%,transparent) 22%,transparent 70%);mix-blend-mode:screen}
.p-boot i{animation:rsbootoff 7s infinite;animation-delay:calc(var(--i) * .38s)}
.p-boot b{animation:rsbooton 7s infinite;animation-delay:calc(var(--i) * .38s)}
@keyframes rsbootoff{0%,6%{opacity:1}12%,84%{opacity:0}90%,100%{opacity:1}}
@keyframes rsbooton{0%,6%{opacity:0}10%{opacity:1}14%,84%{opacity:.55}88%,100%{opacity:0}}
.p-chase i{opacity:.55}
.p-chase b{opacity:0;animation:rschase 1.9s infinite;animation-delay:calc(var(--i) * .16s)}
@keyframes rschase{0%,100%{opacity:0}8%{opacity:1}30%{opacity:0}}
.p-traffic b{opacity:.5;animation:rstraffic calc(.8s + var(--i) * .23s) steps(1) infinite}
.p-traffic i{opacity:0;animation:rstrafficoff calc(.8s + var(--i) * .23s) steps(1) infinite}
@keyframes rstraffic{0%{opacity:.9}35%{opacity:.25}55%{opacity:.8}70%{opacity:.15}85%{opacity:.7}}
@keyframes rstrafficoff{0%{opacity:0}35%{opacity:.6}55%{opacity:0}70%{opacity:.8}85%{opacity:0}}
.p-steps i,.p-steps b{animation:none}
.p-steps.on i{opacity:0}.p-steps.on b{opacity:.85}
.p-steps:not(.on) i{opacity:1}.p-steps:not(.on) b{opacity:0}
.rs-bar{position:absolute;height:2.2%;transform:translate(-50%,-50%);border-radius:9px;background:linear-gradient(90deg,transparent,#fff 20%,#dff3ff 50%,#fff 80%,transparent);filter:drop-shadow(0 0 6px #9fd8ff) drop-shadow(0 0 14px #5fb6ff);mix-blend-mode:screen;animation:rsbar 3.2s ease-in-out infinite}
@keyframes rsbar{0%,100%{opacity:.35}50%{opacity:1}}
.rs-wglow{position:absolute;width:34%;aspect-ratio:1;transform:translate(-50%,-50%);border-radius:50%;background:radial-gradient(closest-side,rgba(160,215,255,.75),rgba(80,160,255,0));mix-blend-mode:screen;animation:rswglow 2.6s ease-in-out infinite}
.rs-wpulse{position:absolute;width:30%;aspect-ratio:1;transform:translate(-50%,-50%) scale(.3);border-radius:50%;border:2px solid rgba(190,230,255,.9);opacity:0;animation:rswpulse 2.6s ease-out infinite}
.rs-wpulse+.rs-wpulse{animation-delay:1.3s}
@keyframes rswglow{0%,100%{opacity:.25}50%{opacity:.9}}
@keyframes rswpulse{0%{transform:translate(-50%,-50%) scale(.3);opacity:.9}100%{transform:translate(-50%,-50%) scale(1.6);opacity:0}}
.rs-svg{position:relative;width:100%;height:100%}
.rs-canvas{position:absolute;inset:0;width:100%;height:100%;display:block;cursor:grab}
.rs-canvas:active{cursor:grabbing}
/* picker */
.rp-pick{position:relative;font:500 13px/1 Inter,system-ui,sans-serif;color:#12141A;display:flex;align-items:center;gap:6px}
.rp-pick button{font:inherit;cursor:pointer}
.rp-pill{height:30px;display:flex;align-items:center;gap:8px;padding:0 6px 0 12px;border-radius:15px;border:1px solid rgba(18,20,26,.14);background:#fff;box-shadow:0 2px 8px rgba(15,18,30,.08);color:#12141A}
.rp-pill b{font-weight:600}
.rp-pill span{color:#5b6170}
.rp-arrow{width:30px;height:30px;border-radius:15px;border:1px solid rgba(18,20,26,.14);background:#fff;display:flex;align-items:center;justify-content:center;color:#12141A;box-shadow:0 2px 8px rgba(15,18,30,.08)}
.rp-arrow:hover,.rp-pill:hover{background:#f3f4f7}
.rp-pop{position:absolute;top:38px;left:0;width:860px;max-height:640px;overflow:auto;padding:16px 18px 18px;border-radius:16px;background:#fff;border:1px solid rgba(18,20,26,.12);box-shadow:0 24px 60px rgba(15,18,30,.25);z-index:1000}
.rp-pop h4{margin:14px 0 8px;font:600 11.5px Inter,sans-serif;letter-spacing:.08em;text-transform:uppercase;color:#6b7182}
.rp-pop h4:first-child{margin-top:0}
.rp-grid{display:grid;grid-template-columns:repeat(6,1fr);gap:8px}
.rp-item{display:flex;flex-direction:column;align-items:center;gap:6px;padding:8px 6px 7px;border-radius:12px;border:1.5px solid transparent;background:#f4f5f8;color:#12141A;text-align:center}
.rp-item:hover{border-color:#c9cdd6}
.rp-item.sel{border-color:#2f7bff;background:#eef4ff}
.rp-item .th{width:100%;height:64px;display:flex;align-items:center;justify-content:center}
.rp-item .th img{max-width:100%;max-height:100%;object-fit:contain}
.rp-item .th em{font:700 15px 'Space Grotesk',Inter,sans-serif;font-style:normal;color:#2f7bff;border:1.5px solid #2f7bff;border-radius:8px;padding:5px 7px}
.rp-item small{font-size:11px;line-height:1.25;color:#3a3f4b}
`;
let cssDone = false;
function ensureCss() {
  if (cssDone) return;
  cssDone = true;
  const s = document.createElement('style');
  s.textContent = CSS + '\n' + DRAWN_CSS.replace(/\.art\b/g, '.art');
  document.head.appendChild(s);
}

const scriptLoads = {};
function loadScript(src) {
  if (!scriptLoads[src]) scriptLoads[src] = new Promise((res, rej) => { const s = document.createElement('script'); s.src = src; s.onload = res; s.onerror = rej; document.head.appendChild(s); });
  return scriptLoads[src];
}

export function find(id) { return CATALOG.find((c) => c.id === id) || CATALOG[0]; }

// opts: { id, theme, accent, builtOpts (for model B), lit (number, for step-lit screens) }
export function slot(el, opts, R3) {
  ensureCss();
  const item = find(opts.id);
  const dark = opts.theme === 'dark';
  el.innerHTML = '';
  let inner = null, leds = [];
  if (item.kind === '3d') {
    const c = document.createElement('canvas'); c.className = 'rs-canvas'; el.appendChild(c);
    inner = R3.mount(c, Object.assign({ model: 'B', theme: opts.theme, accent: opts.accent }, opts.builtOpts || {}));
    if (opts.lit != null) inner.setLit(opts.lit);
  } else if (item.kind === 'glb') {
    const c = document.createElement('canvas'); c.className = 'rs-canvas'; el.appendChild(c);
    const o = Object.assign({}, item.opts);
    const ex = dark ? (o.darkExposure || 1) : (o.exposure || 1);
    delete o.darkExposure;
    inner = R3.mountGLB(c, Object.assign(o, { key: item.key, theme: opts.theme, exposure: ex, speed: 0.35 }));
    loadScript(item.script);
  } else {
    const wrap = document.createElement('div');
    wrap.className = 'rs-wrap ' + (dark ? 'rs-dark' : 'rs-light');
    el.appendChild(wrap);
    const W = el.clientWidth || 400, H = el.clientHeight || 260;
    if (item.kind === 'svg') {
      const fit = document.createElement('div');
      fit.className = 'art ' + (dark ? 'dark' : 'light');
      fit.style.cssText = 'position:relative;width:' + Math.min(W, H * 600 / 420) + 'px;height:' + Math.min(H, W * 420 / 600) + 'px';
      fit.innerHTML = item.svg;
      wrap.appendChild(fit);
    } else {
      const s = Math.min(W * 0.9 / item.w, H * 0.86 / item.h);
      const w = Math.round(item.w * s), h = Math.round(item.h * s);
      const fl = document.createElement('div'); fl.className = 'rs-float';
      const fit = document.createElement('div'); fit.className = 'rs-fit'; fit.style.cssText = 'width:' + w + 'px;height:' + h + 'px';
      let html = '<div class="rs-shadow"></div><img src="' + item.src + '" alt="' + item.title + ' router" draggable="false">' +
        '<div class="rs-sheen" style="-webkit-mask-image:url(' + item.src + ');mask-image:url(' + item.src + ')"></div>';
      const pat = opts.steps && item.leds.length ? 'steps' : item.pat;
      item.leds.forEach((L, i) => {
        const d = Math.max(4, L[2] / 100 * w * 1.15);
        html += '<span class="rs-led p-' + pat + '" style="left:' + L[0] + '%;top:' + L[1] + '%;width:' + d.toFixed(1) + 'px;height:' + d.toFixed(1) + 'px;--c:' + L[3] + ';--off:' + L[4] + ';--i:' + i + '"><i></i><b></b></span>';
      });
      if (item.bar) html += '<span class="rs-bar" style="left:' + item.bar[0] + '%;top:' + item.bar[1] + '%;width:' + item.bar[2] + '%"></span>';
      if (item.wifi) html += '<span class="rs-wglow" style="left:' + item.wifi[0] + '%;top:' + item.wifi[1] + '%"></span><span class="rs-wpulse" style="left:' + item.wifi[0] + '%;top:' + item.wifi[1] + '%"></span><span class="rs-wpulse" style="left:' + item.wifi[0] + '%;top:' + item.wifi[1] + '%"></span>';
      fit.innerHTML = html;
      fl.appendChild(fit); wrap.appendChild(fl);
      leds = [...fit.querySelectorAll('.rs-led')];
    }
  }
  const api = {
    item,
    setLit(n) {
      if (inner && inner.setLit) inner.setLit(n);
      if (leds.length) { const k = Math.round(n / 7 * leds.length); leds.forEach((l, i) => l.classList.toggle('on', i < k)); }
    },
    dispose() { if (inner && inner.dispose) inner.dispose(); el.innerHTML = ''; }
  };
  if (opts.lit != null) api.setLit(opts.lit);
  return api;
}

// Compact picker: pill with the current router, prev/next arrows, and a popover grid of every approved router.
export function picker(el, opts) {
  ensureCss();
  let value = opts.value;
  el.innerHTML = '';
  const root = document.createElement('div'); root.className = 'rp-pick';
  root.innerHTML = '<button class="rp-arrow" data-d="-1" aria-label="Previous router">&#8249;</button>' +
    '<button class="rp-pill" aria-haspopup="true" aria-expanded="false"><span>Router</span><b></b><span>&#9662;</span></button>' +
    '<button class="rp-arrow" data-d="1" aria-label="Next router">&#8250;</button>';
  el.appendChild(root);
  const pill = root.querySelector('.rp-pill');
  let pop = null;
  const label = () => { const it = find(value); pill.querySelector('b').textContent = it.title + ' · ' + it.group; };
  label();
  const choose = (id) => { value = id; label(); if (pop) render(); opts.onChange && opts.onChange(id); };
  root.querySelectorAll('.rp-arrow').forEach((b) => b.addEventListener('click', (e) => {
    e.stopPropagation();
    const i = CATALOG.findIndex((c) => c.id === value);
    choose(CATALOG[(i + +b.dataset.d + CATALOG.length) % CATALOG.length].id);
  }));
  function render() {
    const groups = ['3D', 'Photo', 'Isometric', 'Drawn'];
    pop.innerHTML = groups.map((g) => '<h4>' + g + '</h4><div class="rp-grid">' + CATALOG.filter((c) => c.group === g).map((c) => {
      const th = c.kind === 'img' ? '<img src="' + c.src + '" alt="">' : c.kind === 'svg' ? '<div style="width:100%;height:100%" class="art light">' + c.svg + '</div>' : '<em>3D</em>';
      return '<button class="rp-item' + (c.id === value ? ' sel' : '') + '" data-id="' + c.id + '"><span class="th">' + th + '</span><small>' + c.title + '</small></button>';
    }).join('') + '</div>').join('');
    pop.querySelectorAll('.rp-item').forEach((b) => b.addEventListener('click', (e) => { e.stopPropagation(); choose(b.dataset.id); }));
  }
  const close = () => { if (pop) { pop.remove(); pop = null; pill.setAttribute('aria-expanded', 'false'); } };
  pill.addEventListener('click', (e) => {
    e.stopPropagation();
    if (pop) return close();
    pop = document.createElement('div'); pop.className = 'rp-pop';
    pop.addEventListener('click', (ev) => ev.stopPropagation());
    root.appendChild(pop); render(); pill.setAttribute('aria-expanded', 'true');
  });
  const outside = () => close();
  document.addEventListener('click', outside);
  return { set(v) { value = v; label(); if (pop) render(); }, dispose() { document.removeEventListener('click', outside); el.innerHTML = ''; } };
}
