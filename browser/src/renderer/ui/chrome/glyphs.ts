// Pixel-exact glyphs of the chrome view. The 24px line icons (lib/icons.ts) smear when a 1px detail has to
// land on the device grid, so the window buttons are drawn per device pixel ratio and the logo at its
// own size.
const SVG_NS = 'http://www.w3.org/2000/svg';

function node<K extends keyof SVGElementTagNameMap>(tag: K, attrs: Record<string, string | number>): SVGElementTagNameMap[K] {
  const el = document.createElementNS(SVG_NS, tag);
  for (const [k, v] of Object.entries(attrs)) el.setAttribute(k, String(v));
  return el;
}

export type Caption = 'minimize' | 'maximize' | 'restore' | 'close';

/**
 * A 10px window-button glyph in DEVICE pixels: the viewBox has one unit per device pixel and lines are a
 * whole number of them, so it stays sharp at 100%, 125% and 150%.
 */
export function captionGlyph(kind: Caption, ratio: number = window.devicePixelRatio || 1): SVGSVGElement {
  const n = Math.round(10 * ratio);
  const t = Math.max(1, Math.floor(ratio));
  const h = t / 2;
  const svg = node('svg', { viewBox: `0 0 ${n} ${n}`, fill: 'none', stroke: 'currentColor', 'stroke-width': t, 'aria-hidden': 'true', class: 'cap-glyph' });
  svg.style.setProperty('width', `${n / ratio}px`);
  svg.style.setProperty('height', `${n / ratio}px`);
  svg.setAttribute('shape-rendering', kind === 'close' ? 'geometricPrecision' : 'crispEdges');
  const path = (d: string) => svg.appendChild(node('path', { d }));
  if (kind === 'minimize') path(`M0 ${Math.floor(n / 2) + h}H${n}`);
  else if (kind === 'maximize') path(`M${h} ${h}H${n - h}V${n - h}H${h}Z`);
  else if (kind === 'close') path(`M0 0L${n} ${n}M${n} 0L0 ${n}`);
  else {
    const o = Math.round(2 * ratio); // how far the back window peeks out
    path(`M${h} ${o + h}H${n - o - h}V${n - h}H${h}Z`);
    path(`M${o + h} ${o}V${h}H${n - h}V${n - o - h}H${n - o}`);
  }
  return svg;
}

/** The app mark (Wi-Fi arcs over a router), drawn on an 18px grid and shown at 18px: no scaling. */
export function logoGlyph(): SVGSVGElement {
  const svg = node('svg', {
    width: 18, height: 18, viewBox: '0 0 18 18', fill: 'none', stroke: 'currentColor', 'stroke-width': 1.5,
    'stroke-linecap': 'round', 'stroke-linejoin': 'round', 'aria-hidden': 'true', class: 'logo-glyph',
  });
  svg.appendChild(node('path', { d: 'M3.5 6.25C6.5 2.75 11.5 2.75 14.5 6.25' }));
  svg.appendChild(node('path', { d: 'M6.25 8.75C7.75 7.25 10.25 7.25 11.75 8.75' }));
  svg.appendChild(node('rect', { x: 2.75, y: 11.25, width: 12.5, height: 4.5, rx: 1.5 }));
  svg.appendChild(node('path', { d: 'M5.75 13.5h.01M8.75 13.5h.01' }));
  return svg;
}
