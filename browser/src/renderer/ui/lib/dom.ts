// Tiny DOM helpers. CSP forbids inline style attributes, so styles are only ever set through CSSOM
// (element.style.setProperty), which CSP allows.
import { ICONS } from './icons';

export type Child = Node | string | number | null | undefined | false | Child[];
type Handler = (e: any) => void;
export interface Attrs {
  class?: string | null | (string | false | null | undefined)[];
  style?: Record<string, string | number | null | undefined>;
  [k: string]: unknown;
}

const SVG_NS = 'http://www.w3.org/2000/svg';

function append(el: Element, c: Child): void {
  if (c == null || c === false) return;
  if (Array.isArray(c)) { c.forEach((x) => append(el, x)); return; }
  el.appendChild(c instanceof Node ? c : document.createTextNode(String(c)));
}

export function setStyle(el: HTMLElement | SVGElement, style: Attrs['style']): void {
  if (!style) return;
  for (const [k, v] of Object.entries(style)) {
    if (v == null) el.style.removeProperty(k);
    else el.style.setProperty(k, String(v));
  }
}

export function h<K extends keyof HTMLElementTagNameMap>(tag: K, attrs?: Attrs | null, ...children: Child[]): HTMLElementTagNameMap[K];
export function h(tag: string, attrs?: Attrs | null, ...children: Child[]): HTMLElement;
export function h(tag: string, attrs?: Attrs | null, ...children: Child[]): HTMLElement {
  const el = document.createElement(tag);
  if (attrs) applyAttrs(el, attrs);
  append(el, children);
  return el;
}

export function applyAttrs(el: HTMLElement | SVGElement, attrs: Attrs): void {
  for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') {
      const cls = Array.isArray(v) ? v.filter(Boolean).join(' ') : String(v);
      if (cls) el.setAttribute('class', cls);
    } else if (k === 'style') setStyle(el, v as Attrs['style']);
    else if (k.startsWith('on') && typeof v === 'function') el.addEventListener(k.slice(2).toLowerCase(), v as Handler);
    else if (k === 'value' && 'value' in el) (el as HTMLInputElement).value = String(v);
    else if (k === 'checked' || k === 'disabled' || k === 'autofocus') { if (v) el.setAttribute(k, ''); }
    else el.setAttribute(k, v === true ? '' : String(v));
  }
}

/** Icons that imply horizontal direction and flip horizontally in RTL (`html[dir="rtl"] svg.rtl-flip`). */
export const DIRECTIONAL_ICONS: ReadonlySet<string> = new Set([
  'back',
  'forward',
  'arrow',
  'chevron',
  'exit',
  'windowOut',
  'windowIn',
]);

/** An icon from the set. `label` makes it role=img with an aria-label; otherwise aria-hidden. */
export function icon(name: string, size = 16, strokeWidth = 2, extra?: { class?: string; label?: string; color?: string }): SVGSVGElement {
  const def = ICONS[name];
  const svg = document.createElementNS(SVG_NS, 'svg');
  svg.setAttribute('width', String(size));
  svg.setAttribute('height', String(size));
  svg.setAttribute('viewBox', '0 0 24 24');
  if (def?.fill) svg.setAttribute('fill', 'currentColor');
  else {
    svg.setAttribute('fill', 'none');
    svg.setAttribute('stroke', 'currentColor');
    svg.setAttribute('stroke-width', String(strokeWidth));
    svg.setAttribute('stroke-linecap', 'round');
    svg.setAttribute('stroke-linejoin', 'round');
  }
  if (extra?.label) { svg.setAttribute('role', 'img'); svg.setAttribute('aria-label', extra.label); }
  else svg.setAttribute('aria-hidden', 'true');
  const cls = [extra?.class, DIRECTIONAL_ICONS.has(name) && 'rtl-flip'].filter(Boolean).join(' ');
  if (cls) svg.setAttribute('class', cls);
  if (extra?.color) svg.style.setProperty('color', extra.color);
  svg.innerHTML = def ? def.d : '';
  return svg;
}

/** Replace the children of `root` with `next`, keeping focus (by data-k), the caret and the scroll position
 *  of [data-scroll] boxes where possible. */
export function morph(root: HTMLElement, next: Child): void {
  const scrolled = [...root.querySelectorAll<HTMLElement>('[data-scroll]')].map((n) => [n.getAttribute('data-scroll')!, n.scrollTop] as const);
  const a = document.activeElement as HTMLElement | null;
  const key = a && root.contains(a) ? a.getAttribute('data-k') : null;
  const sel = a instanceof HTMLInputElement ? [a.selectionStart, a.selectionEnd] : null;
  root.replaceChildren();
  append(root, next);
  for (const [name, top] of scrolled) {
    const n = top ? root.querySelector<HTMLElement>(`[data-scroll="${CSS.escape(name)}"]`) : null;
    if (n) n.scrollTop = top;
  }
  if (key) {
    const n = root.querySelector<HTMLElement>(`[data-k="${CSS.escape(key)}"]`);
    if (n) {
      n.focus({ preventScroll: true });
      if (sel && n instanceof HTMLInputElement && sel[0] != null) { try { n.setSelectionRange(sel[0], sel[1]); } catch { /* not a text input */ } }
    }
  }
}

/** Keeps one DOM node alive across re-renders (e.g. the hero canvas) and returns it. */
export function keep<T extends HTMLElement>(cache: Map<string, HTMLElement>, key: string, make: () => T): T {
  let n = cache.get(key) as T | undefined;
  if (!n) { n = make(); cache.set(key, n); }
  return n;
}

export const isIPv4 = (s: string): boolean => /^(25[0-5]|2[0-4]\d|1?\d?\d)(\.(25[0-5]|2[0-4]\d|1?\d?\d)){3}$/.test(s.trim());
