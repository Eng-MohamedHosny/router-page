// Preview host: composes the three UI views like the real window (1280x800 frame; chrome on top, page below,
// overlay above, router pages in their own frame) around one shared mock Hub, with preview controls.
import { Hub, type Layout } from '../../src/renderer/ui/mock/hub';
import type { ThemeId } from '../../src/shared/contract';

const q = new URLSearchParams(location.search);
const channel = q.get('channel') === 'legacy' ? 'legacy' : 'modern';
const lowres = q.get('lowres') === '1';
const hub = new Hub({ channel, lowResource: lowres });
window.__rpHub = hub;
if (q.get('theme')) hub.settings.theme = q.get('theme') as ThemeId;
if (q.get('mode')) hub.settings.mode = q.get('mode') as 'light' | 'dark';
if (q.get('onboarding') === '1') hub.settings.onboardingDone = false;
if (q.get('ask') === '1') hub.settings.security.askBeforeSavedSignIn = true;
const scenario = q.get('scenario');
if (scenario) hub.scenario(scenario);

// ?w=900&h=560 previews a small window
const W = Number(q.get('w')) || 1280, H = Number(q.get('h')) || 800;
const base = `${channel}/ui/`;
const frame = document.getElementById('frame')!;
frame.style.width = W + 'px';
frame.style.height = H + 'px';
const mk = (id: string, src: string) => {
  const f = document.createElement('iframe');
  f.id = id; f.src = src; f.title = id;
  frame.appendChild(f);
  return f;
};
const router = mk('router', 'mock-router.html');
const page = mk('page', base + 'page.html');
const chrome = mk('chrome', base + 'chrome.html');
const overlay = mk('overlay', base + 'overlay.html');

// main zooms the page view: a smaller viewport scaled back up behaves the same (media queries included)
const zoomPage = (x: number, y: number, w: number, height: number, show: boolean) => {
  const z = hub.settings.zoomPercent / 100;
  place(page, x, y, w / z, height / z, show);
  page.style.transformOrigin = '0 0';
  page.style.transform = z === 1 ? '' : `scale(${z})`;
};
const place = (f: HTMLIFrameElement, x: number, y: number, w: number, h: number, show = true) => {
  f.style.left = x + 'px'; f.style.top = y + 'px'; f.style.width = w + 'px'; f.style.height = h + 'px';
  f.style.display = show ? 'block' : 'none';
};
function layout(l: Layout): void {
  place(chrome, 0, 0, W, l.chromeH);
  zoomPage(0, 94, W, H - 94, !l.showRouter);
  place(router, 0, l.chromeH, W, H - l.chromeH, l.showRouter);
  const o = l.overlay;
  // main sizes the overlay view per request kind (contract OverlayRequest)
  if (!o) place(overlay, 0, 0, 0, 0, false);
  else if (o.kind === 'find') place(overlay, W - 12 - 380, l.chromeH + 8, 380, 56);
  else if (o.kind === 'toast') place(overlay, (W - 360) / 2, H - 60 - 56, 360, 56);
  else place(overlay, 0, 0, W, H);
}
hub.onLayout(layout);
// a zoom change resizes the page frame too
hub.on('settings', () => layout(hub.layout()));

// ---- controls
const sel = (id: string) => document.getElementById(id) as HTMLSelectElement;
sel('theme').value = hub.settings.theme;
sel('mode').value = hub.settings.mode;
sel('channel').value = channel;
(document.getElementById('lowres') as HTMLInputElement).checked = lowres;
sel('scenario').value = scenario ?? '';
sel('theme').onchange = () => hub.api['settings.set']({ theme: sel('theme').value });
sel('mode').onchange = () => hub.api['settings.set']({ mode: sel('mode').value });
const reloadWith = (k: string, v: string) => { q.set(k, v); location.search = q.toString(); };
sel('channel').onchange = () => reloadWith('channel', sel('channel').value);
sel('scenario').onchange = () => reloadWith('scenario', sel('scenario').value);
(document.getElementById('lowres') as HTMLInputElement).onchange = (e) => reloadWith('lowres', (e.target as HTMLInputElement).checked ? '1' : '0');
document.getElementById('live')!.onclick = () => { hub.live(); };

// ready flag for the screenshot script: every view loaded + fonts + a beat for art to settle
const views = [page, chrome, overlay, router];
let loaded = 0;
views.forEach((v) => v.addEventListener('load', () => { if (++loaded === views.length) setTimeout(() => { (window as unknown as { __ready: boolean }).__ready = true; }, 900); }));
