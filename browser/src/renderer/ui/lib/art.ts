// Router art (port of the canvas slot.js): a 2D router image that floats, tilts and catches a sheen on
// hover, with LED patterns (boot / chase / traffic / steps), the gaming light bar and the Wi-Fi glow. The
// start-page hero uses the 3D viewer (Modern only, entries-modern/hero3d.ts) and otherwise the 2D render
// of the same model.
import { type CatalogItem, findArt } from './catalog';

export interface ArtHandle {
  item: CatalogItem;
  /** step-lit LEDs (loading screen): n of 8 */
  setLit(n: number): void;
  dispose(): void;
}

export interface Hero3DApi {
  mount(canvas: HTMLCanvasElement, opts: { model: string; theme: 'light' | 'dark'; view: Record<string, number> }): { dispose(): void; hop(): void };
}
declare global { interface Window { RPHero3D?: Hero3DApi } }

function hexA(hex: string, a: number): string {
  const m = /^#?([0-9a-f]{2})([0-9a-f]{2})([0-9a-f]{2})$/i.exec(hex);
  if (!m) return hex;
  return `rgba(${parseInt(m[1], 16)},${parseInt(m[2], 16)},${parseInt(m[3], 16)},${a})`;
}

function span(cls: string, style: Record<string, string>): HTMLSpanElement {
  const s = document.createElement('span');
  s.className = cls;
  for (const [k, v] of Object.entries(style)) s.style.setProperty(k, v);
  return s;
}

/** The 2D image art (photo/isometric, or the 2D twin of a 3D model). */
function mount2D(el: HTMLElement, src: string, w0: number, h0: number, alt: string, item: CatalogItem, dark: boolean, steps: boolean): ArtHandle {
  const wrap = document.createElement('div');
  wrap.className = 'rs-wrap ' + (dark ? 'rs-dark' : 'rs-light');
  const fl = document.createElement('div');
  fl.className = 'rs-float';
  const fit = document.createElement('div');
  fit.className = 'rs-fit';
  fl.appendChild(fit);
  wrap.appendChild(fl);
  el.appendChild(wrap);

  const shadow = span('rs-shadow', {});
  const img = document.createElement('img');
  img.src = src; img.alt = alt; img.draggable = false;
  const sheen = span('rs-sheen', { '-webkit-mask-image': `url("${src}")`, 'mask-image': `url("${src}")` });
  fit.append(shadow, img, sheen);

  const leds: HTMLSpanElement[] = [];
  if (item.kind === 'img') {
    const pat = steps && item.leds.length ? 'steps' : item.pat;
    item.leds.forEach((L, i) => {
      const led = span('rs-led p-' + pat, { left: L[0] + '%', top: L[1] + '%', '--c': L[3], '--cg': hexA(L[3], 0.55), '--off': L[4], '--i': String(i) });
      led.dataset.d = String(L[2]);
      led.append(document.createElement('i'), document.createElement('b'));
      fit.appendChild(led);
      leds.push(led);
    });
    if (item.bar) fit.appendChild(span('rs-bar', { left: item.bar[0] + '%', top: item.bar[1] + '%', width: item.bar[2] + '%' }));
    if (item.wifi) {
      const pos = { left: item.wifi[0] + '%', top: item.wifi[1] + '%' };
      fit.append(span('rs-wglow', pos), span('rs-wpulse', pos), span('rs-wpulse', pos));
    }
  }

  const layout = () => {
    const W = el.clientWidth, H = el.clientHeight;
    if (!W || !H) return;
    const s = Math.min((W * 0.9) / w0, (H * 0.86) / h0);
    const w = Math.round(w0 * s), h = Math.round(h0 * s);
    fit.style.setProperty('width', w + 'px');
    fit.style.setProperty('height', h + 'px');
    for (const l of leds) {
      const d = Math.max(4, (Number(l.dataset.d) / 100) * w * 1.15).toFixed(1) + 'px';
      l.style.setProperty('width', d); l.style.setProperty('height', d);
    }
  };
  const ro = new ResizeObserver(layout);
  ro.observe(el);
  layout();

  return {
    item,
    setLit(n) {
      const k = Math.round((n / 8) * leds.length);
      leds.forEach((l, i) => l.classList.toggle('on', i < k));
    },
    dispose() { ro.disconnect(); wrap.remove(); },
  };
}

/** Drawn (SVG) routers from the canvas. Their markup carries style attributes, which CSP blocks when
 *  parsed, so they are moved to data-s and applied through CSSOM. */
function mountSvg(el: HTMLElement, item: Extract<CatalogItem, { kind: 'svg' }>, dark: boolean): ArtHandle {
  const wrap = document.createElement('div');
  wrap.className = 'rs-wrap ' + (dark ? 'rs-dark' : 'rs-light');
  const fit = document.createElement('div');
  fit.className = 'art ' + (dark ? 'dark' : 'light');
  fit.innerHTML = item.svg.replace(/\sstyle="/g, ' data-s="');
  fit.querySelectorAll<HTMLElement | SVGElement>('[data-s]').forEach((n) => { n.style.cssText = n.getAttribute('data-s') ?? ''; n.removeAttribute('data-s'); });
  wrap.appendChild(fit);
  el.appendChild(wrap);
  const layout = () => {
    const W = el.clientWidth, H = el.clientHeight;
    fit.style.setProperty('position', 'relative');
    fit.style.setProperty('width', Math.min(W, (H * 600) / 420) + 'px');
    fit.style.setProperty('height', Math.min(H, (W * 420) / 600) + 'px');
  };
  const ro = new ResizeObserver(layout);
  ro.observe(el);
  layout();
  return { item, setLit() { /* no LEDs */ }, dispose() { ro.disconnect(); wrap.remove(); } };
}

/** Saved-router art (always 2D). `steps` makes the LEDs step-lit (loading screen). */
export function mountRouterArt(el: HTMLElement, id: string, dark: boolean, steps = false): ArtHandle {
  const item = findArt(id);
  if (item.kind === 'svg') return mountSvg(el, item, dark);
  if (item.kind === 'img') return mount2D(el, item.src, item.w, item.h, `${item.title} router`, item, dark, steps);
  return mount2D(el, item.twin, 720, 560, `${item.title} router`, item, dark, steps);
}

/** The start-page / onboarding hero: the 3D model when the 3D bundle is present, else its 2D twin. */
export function mountHero(el: HTMLElement, id: string, dark: boolean): ArtHandle {
  const item = findArt(id);
  // low-resource mode has no 3D view: its 2D render takes the place, with the same CSS animations
  if (item.kind !== 'glb' || document.documentElement.classList.contains('rp-lowres')) return mountRouterArt(el, id, dark);
  let current: ArtHandle | null = null;
  let disposed = false;
  const show3D = (api: Hero3DApi) => {
    if (disposed) return;
    const canvas = document.createElement('canvas');
    canvas.className = 'rs-canvas';
    canvas.setAttribute('aria-hidden', 'true');
    el.appendChild(canvas);
    let v: ReturnType<Hero3DApi['mount']>;
    try {
      v = api.mount(canvas, { model: item.model, theme: dark ? 'dark' : 'light', view: item.opts });
    } catch {
      // no WebGL on this PC (blocklisted GPU, driver): the 2D render stays
      canvas.remove();
      current ??= mountRouterArt(el, id, dark);
      return;
    }
    current?.dispose();
    current = { item, setLit() { /* 3D hero has no step lights */ }, dispose() { v.dispose(); canvas.remove(); } };
  };
  if (window.RPHero3D) show3D(window.RPHero3D);
  else {
    current = mountRouterArt(el, id, dark);
    const onReady = () => { if (window.RPHero3D) show3D(window.RPHero3D); };
    window.addEventListener('rp-hero3d-ready', onReady, { once: true });
  }
  return { item, setLit: (n) => current?.setLit(n), dispose() { disposed = true; current?.dispose(); } };
}
