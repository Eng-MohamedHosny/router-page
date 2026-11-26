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
 * A 10px window-button glyph in DEVICE pixels, drawn like Windows 11's: thin strokes, softly rounded corners.
 * The viewBox has one unit per device pixel and lines are a whole number of them with their centre half a line
 * in, so every straight edge fills whole pixels at any scale; only the corners (and the cross) are antialiased.
 */
export function captionGlyph(kind: Caption, ratio: number = window.devicePixelRatio || 1): SVGSVGElement {
  const n = Math.round(10 * ratio);
  const t = Math.max(1, Math.floor(ratio));
  const h = t / 2;
  const svg = node('svg', { viewBox: `0 0 ${n} ${n}`, fill: 'none', stroke: 'currentColor', 'stroke-width': t, 'aria-hidden': 'true', class: 'cap-glyph' });
  svg.style.setProperty('width', `${n / ratio}px`);
  svg.style.setProperty('height', `${n / ratio}px`);
  svg.setAttribute('shape-rendering', kind === 'minimize' ? 'crispEdges' : 'geometricPrecision');
  const path = (d: string) => svg.appendChild(node('path', { d }));
  // corner radius of the stroke's centre line: 2px on the outside at 100%
  const r = 1.5 * ratio;
  if (kind === 'minimize') path(`M0 ${Math.floor(n / 2) + h}H${n}`);
  else if (kind === 'maximize') svg.appendChild(node('rect', { x: h, y: h, width: n - t, height: n - t, rx: r }));
  else if (kind === 'close') {
    svg.setAttribute('stroke-linecap', 'round');
    path(`M${h} ${h}L${n - h} ${n - h}M${n - h} ${h}L${h} ${n - h}`);
  } else {
    const o = Math.round(2 * ratio); // how far the back window peeks out
    const R = r + ratio; // the back window's outer corner is the rounder one, as on Windows
    const arc = (radius: number, x: number, y: number) => `A${radius} ${radius} 0 0 1 ${x} ${y}`;
    svg.appendChild(node('rect', { x: h, y: o + h, width: n - o - t, height: n - o - t, rx: r }));
    path(
      `M${o + h} ${o}${arc(r, o + h + r, h)}H${n - h - R}${arc(R, n - h, h + R)}V${n - o - h - r}${arc(r, n - h - r, n - o - h)}H${n - o}`,
    );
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
