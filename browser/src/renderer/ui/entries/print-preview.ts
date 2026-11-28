/**
 * Print preview view entry (lazy-loaded ONLY inside print-preview.html, never in idle UI views).
 * Renders Chromium's `printToPDF` output onto canvases using the PDF.js legacy build (compatible
 * with both Chromium 108 on Legacy and Chromium 140+ on Modern), with zero Web Workers and zero
 * eval so strict CSP stays intact and no extra worker thread/process RAM is spent.
 */
import * as pdfjsWorker from 'pdfjs-dist/legacy/build/pdf.worker.min.js';
import * as pdfjsLib from 'pdfjs-dist/legacy/build/pdf.min.js';

(globalThis as unknown as { pdfjsWorker?: unknown }).pdfjsWorker = pdfjsWorker;
import {
  SCALE_MAX,
  SCALE_MIN,
  SCALE_STEP,
  parsePageRanges,
  type MarginPreset,
  type Orientation,
  type Paper,
  type PreviewBridge,
  type PreviewTheme,
  type PrintOptions,
} from '../../../shared/print-preview';
import type { ResolvedLanguage } from '../../../shared/contract';
import { dirFor } from '../../../shared/locale';
import { h, icon, setStyle } from '../lib/dom';
import { stringsFor } from '../lib/strings';

declare global {
  interface Window {
    rpPreview?: PreviewBridge;
  }
}

type PdfDoc = {
  numPages: number;
  getPage(n: number): Promise<PdfPage>;
  destroy(): Promise<void>;
};

type PdfPage = {
  getViewport(opts: { scale: number }): { width: number; height: number };
  render(opts: { canvasContext: CanvasRenderingContext2D; viewport: { width: number; height: number } }): {
    promise: Promise<void>;
    cancel(): void;
  };
};

const ZOOM_STEPS = [0.5, 0.75, 1, 1.25, 1.5, 2] as const;

function applyTheme(t: PreviewTheme): void {
  const root = document.documentElement;
  const lang: ResolvedLanguage = t.language ?? 'en';
  root.setAttribute('data-theme', t.theme);
  root.setAttribute('data-mode', t.mode);
  root.setAttribute('lang', lang);
  root.setAttribute('dir', dirFor(lang));
  root.classList.toggle('rp-lowres', t.lowResource);
}

async function start(): Promise<void> {
  const rawBridge = window.rpPreview;
  if (!rawBridge) throw new Error('window.rpPreview is missing');
  const bridge: PreviewBridge = rawBridge;

  const root = document.getElementById('root')!;
  const initial = await bridge.getData();
  let lang: ResolvedLanguage = initial.theme.language ?? 'en';
  const P = () => stringsFor(lang).print;
  applyTheme(initial.theme);

  let options: PrintOptions = { ...initial.options };
  let canRerender = initial.canRerender;
  let rangeMode: 'all' | 'custom' = options.pageRanges ? 'custom' : 'all';
  let rangeDraft = options.pageRanges;
  let rangeError = '';
  let updating = false;
  let saving = false;
  let loadError = '';

  let pdfDoc: PdfDoc | null = null;
  let numPages = 0;
  let currentPage = 1;
  let zoomMode: 'fit' | 'fixed' = 'fit';
  let zoomScale = 1;
  let renderSeq = 0;
  const activeTasks = new Set<{ cancel(): void }>();
  const pageWrappers: HTMLElement[] = [];

  // ---- persistent DOM scaffolding (controls update without recreating canvases)
  const docNameEl = h('span', { class: 'pp-doc-name', title: initial.title }, initial.title);
  const docSubEl = h('span', { class: 'pp-doc-sub', dir: 'ltr' }, initial.filename);
  const prevBtn = h('button', { type: 'button' }, icon('chevronUp', 14, 2.2));
  const nextBtn = h('button', { type: 'button' }, icon('chevronDown', 14, 2.2));
  const pageCountEl = h('span', { class: 'pp-page-count', 'data-testid': 'page-count', dir: 'ltr' }, '—');
  const pagerGrp = h('div', { class: 'pp-pager', role: 'group' }, prevBtn, pageCountEl, nextBtn);
  const zoomOutBtn = h('button', { type: 'button' }, '−');
  const zoomValBtn = h('button', { type: 'button', class: 'pp-zoom-val' }, P().fit);
  const zoomInBtn = h('button', { type: 'button' }, '+');
  const zoomGrp = h('div', { class: 'pp-zoom', role: 'group' }, zoomOutBtn, zoomValBtn, zoomInBtn);
  const saveLabelEl = h('span', null);
  const printLabelEl = h('span', null);
  const saveBtn = h('button', { type: 'button', class: 'btn-secondary', 'data-testid': 'save-pdf' }, icon('download', 15, 2.2), saveLabelEl);
  const printBtn = h('button', { type: 'button', class: 'btn-primary', 'data-testid': 'print-btn' }, icon('print', 15, 2.2), printLabelEl);

  const topBar = h('header', { class: 'pp-bar' },
    h('div', { class: 'pp-title-grp' },
      h('span', { class: 'pp-title-ic' }, icon('print', 16, 2)),
      h('div', { class: 'pp-title-text' }, docNameEl, docSubEl)),
    h('div', { class: 'pp-mid' }, pagerGrp, zoomGrp),
    h('div', { class: 'pp-actions' }, saveBtn, printBtn));

  // ---- sidebar controls
  const paperBtns = new Map<Paper, HTMLButtonElement>();
  const orientBtns = new Map<Orientation, HTMLButtonElement>();
  const marginBtns = new Map<MarginPreset, HTMLButtonElement>();

  const makeSeg = <T extends string>(
    optKey: string,
    items: readonly T[],
    map: Map<T, HTMLButtonElement>,
    onPick: (val: T) => void,
  ) => {
    const seg = h('div', { class: 'seg', role: 'radiogroup' });
    for (const val of items) {
      const btn = h('button', {
        type: 'button',
        role: 'radio',
        'aria-checked': 'false',
        'data-opt': `${optKey}-${val}`,
        onClick: () => onPick(val),
      });
      map.set(val, btn);
      seg.appendChild(btn);
    }
    return seg;
  };

  const paperLblEl = h('span', { class: 'lbl' });
  const paperSeg = makeSeg<Paper>('paper', ['A4', 'Letter'], paperBtns, (paper) => void applyOptions({ ...options, paper }));
  const orientLblEl = h('span', { class: 'lbl' });
  const orientSeg = makeSeg<Orientation>('orientation', ['portrait', 'landscape'], orientBtns, (orientation) =>
    void applyOptions({ ...options, orientation }));
  const marginLblEl = h('span', { class: 'lbl' });
  const marginSeg = makeSeg<MarginPreset>('margins', ['default', 'minimal', 'none'], marginBtns, (margins) =>
    void applyOptions({ ...options, margins }));

  const scaleLblEl = h('span', { class: 'lbl' });
  const scaleDownBtn = h('button', { type: 'button' }, '−');
  const scaleValEl = h('span', { 'data-testid': 'print-scale', dir: 'ltr' }, '100%');
  const scaleUpBtn = h('button', { type: 'button' }, '+');

  const pagesLblEl = h('span', { class: 'lbl' });
  const rangeModeBtns = new Map<'all' | 'custom', HTMLButtonElement>();
  const rangeModeSeg = makeSeg<'all' | 'custom'>('pages', ['all', 'custom'], rangeModeBtns, (mode) => {
    rangeMode = mode;
    rangeError = '';
    if (mode === 'all') {
      rangeDraft = '';
      if (options.pageRanges) void applyOptions({ ...options, pageRanges: '' });
      else syncControls();
    } else {
      syncControls();
      rangeInput.focus();
    }
  });
  const rangeInput = h('input', {
    type: 'text',
    dir: 'ltr',
    class: 'field sm',
    spellcheck: 'false',
    autocomplete: 'off',
  });
  const rangeApplyBtn = h('button', { type: 'button', class: 'pp-range-apply' });
  const rangeErrEl = h('div', { class: 'pp-err', role: 'alert' });
  const rangeWrap = h('div', { class: 'pp-range-wrap' },
    h('div', { class: 'pp-range-row' }, rangeInput, rangeApplyBtn),
    rangeErrEl);

  const bgTitleEl = h('b', null);
  const bgSubEl = h('span', null);
  const bgSwitch = h('button', {
    type: 'button',
    class: 'switch',
    role: 'switch',
    'aria-checked': 'true',
    'data-testid': 'bg-switch',
  }, h('span'));

  const sourceNoteEl = h('div', { class: 'pp-note' });

  const sidebar = h('aside', { class: 'pp-side' },
    h('div', { class: 'pp-group' }, paperLblEl, paperSeg),
    h('div', { class: 'pp-group' }, orientLblEl, orientSeg),
    h('div', { class: 'pp-group' }, marginLblEl, marginSeg),
    h('div', { class: 'pp-group' },
      h('div', { class: 'pp-scale-row' },
        scaleLblEl,
        h('div', { class: 'zoom-grp' }, scaleDownBtn, scaleValEl, scaleUpBtn))),
    h('div', { class: 'pp-group' }, pagesLblEl, rangeModeSeg, rangeWrap),
    h('div', { class: 'pp-switch-row' }, h('div', { class: 't' }, bgTitleEl, bgSubEl), bgSwitch),
    sourceNoteEl);

  const busyTextEl = h('span', null);
  const busyBadge = h('div', { class: 'pp-busy', role: 'status' }, icon('spinner', 14, 2.4, { class: 'spin' }), busyTextEl);
  const stage = h('main', { class: 'pp-stage', tabindex: '0' });
  const stageWrap = h('div', { class: 'pp-stage-wrap' }, busyBadge, stage);

  root.replaceChildren(h('div', { class: 'pp-app' }, topBar, h('div', { class: 'pp-body' }, sidebar, stageWrap)));

  function syncLabels(): void {
    const p = P();
    document.title = p.title;
    prevBtn.setAttribute('aria-label', p.prevPage);
    prevBtn.title = p.prevPage;
    nextBtn.setAttribute('aria-label', p.nextPage);
    nextBtn.title = p.nextPage;
    pagerGrp.setAttribute('aria-label', p.pageNav);
    zoomOutBtn.setAttribute('aria-label', p.zoomOut);
    zoomOutBtn.title = p.zoomOutTitle;
    zoomValBtn.setAttribute('aria-label', p.zoomFitToggle);
    zoomValBtn.title = p.zoomFitTitle;
    zoomInBtn.setAttribute('aria-label', p.zoomIn);
    zoomInBtn.title = p.zoomInTitle;
    zoomGrp.setAttribute('aria-label', p.previewZoom);
    saveLabelEl.textContent = p.savePdf;
    printLabelEl.textContent = p.print;
    sidebar.setAttribute('aria-label', p.settings);

    paperLblEl.textContent = p.paperSize;
    paperSeg.setAttribute('aria-label', p.paperLabel);
    paperBtns.get('A4')!.textContent = 'A4';
    paperBtns.get('Letter')!.textContent = 'Letter';

    orientLblEl.textContent = p.orientation;
    orientSeg.setAttribute('aria-label', p.orientation);
    orientBtns.get('portrait')!.textContent = p.portrait;
    orientBtns.get('landscape')!.textContent = p.landscape;

    marginLblEl.textContent = p.margins;
    marginSeg.setAttribute('aria-label', p.margins);
    marginBtns.get('default')!.textContent = p.marginDefault;
    marginBtns.get('minimal')!.textContent = p.marginMinimal;
    marginBtns.get('none')!.textContent = p.marginNone;

    scaleLblEl.textContent = p.scale;
    scaleDownBtn.setAttribute('aria-label', p.scaleDown);
    scaleUpBtn.setAttribute('aria-label', p.scaleUp);

    pagesLblEl.textContent = p.pages;
    rangeModeSeg.setAttribute('aria-label', p.pages);
    rangeModeBtns.get('all')!.textContent = p.pagesAll;
    rangeModeBtns.get('custom')!.textContent = p.pagesCustom;
    rangeInput.placeholder = p.rangePh;
    rangeInput.setAttribute('aria-label', p.rangeLabel);
    rangeApplyBtn.textContent = p.apply;

    bgTitleEl.textContent = p.bgTitle;
    bgSubEl.textContent = p.bgSub;
    bgSwitch.setAttribute('aria-label', p.bgTitle);
    sourceNoteEl.textContent = p.sourceClosedNote;
    busyTextEl.textContent = p.updating;
    stage.setAttribute('aria-label', p.previewPages);
  }
  syncLabels();

  // ---- helpers
  function syncControls(): void {
    const disabled = !canRerender || updating;
    for (const [k, b] of paperBtns) {
      b.setAttribute('aria-checked', String(options.paper === k));
      b.disabled = disabled;
    }
    for (const [k, b] of orientBtns) {
      b.setAttribute('aria-checked', String(options.orientation === k));
      b.disabled = disabled;
    }
    for (const [k, b] of marginBtns) {
      b.setAttribute('aria-checked', String(options.margins === k));
      b.disabled = disabled;
    }
    scaleValEl.textContent = `${options.scale}%`;
    scaleDownBtn.disabled = disabled || options.scale <= SCALE_MIN;
    scaleUpBtn.disabled = disabled || options.scale >= SCALE_MAX;

    for (const [k, b] of rangeModeBtns) {
      b.setAttribute('aria-checked', String(rangeMode === k));
      b.disabled = disabled;
    }
    setStyle(rangeWrap, { display: rangeMode === 'custom' ? 'flex' : 'none' });
    rangeInput.value = rangeDraft;
    rangeInput.disabled = disabled;
    rangeInput.classList.toggle('err', !!rangeError);
    rangeApplyBtn.disabled = disabled;
    rangeErrEl.textContent = rangeError;
    setStyle(rangeErrEl, { display: rangeError ? 'block' : 'none' });

    bgSwitch.setAttribute('aria-checked', String(options.printBackground));
    bgSwitch.disabled = disabled;
    setStyle(sourceNoteEl, { display: canRerender ? 'none' : 'block' });
    setStyle(busyBadge, { display: updating ? 'inline-flex' : 'none' });

    pageCountEl.textContent = numPages > 0 ? `${currentPage} / ${numPages}` : '—';
    prevBtn.disabled = numPages <= 1 || currentPage <= 1;
    nextBtn.disabled = numPages <= 1 || currentPage >= numPages;
    zoomValBtn.textContent = zoomMode === 'fit' ? P().fit : `${Math.round(zoomScale * 100)}%`;
    zoomOutBtn.disabled = zoomMode === 'fixed' && zoomScale <= ZOOM_STEPS[0];
    zoomInBtn.disabled = zoomMode === 'fixed' && zoomScale >= ZOOM_STEPS[ZOOM_STEPS.length - 1];
    saveBtn.disabled = saving || updating || numPages === 0;
    printBtn.disabled = updating || numPages === 0;
  }

  function cancelRenderTasks(): void {
    for (const t of activeTasks) {
      try { t.cancel(); } catch { /* already finished */ }
    }
    activeTasks.clear();
  }

  function clearCanvases(): void {
    for (const c of stage.querySelectorAll('canvas')) {
      c.width = 0;
      c.height = 0;
    }
    stage.replaceChildren();
    pageWrappers.length = 0;
  }

  async function destroyDocument(): Promise<void> {
    cancelRenderTasks();
    const prev = pdfDoc;
    pdfDoc = null;
    if (prev) {
      try { await prev.destroy(); } catch { /* ignore */ }
    }
  }

  async function renderPages(): Promise<void> {
    const doc = pdfDoc;
    if (!doc) return;
    const mySeq = ++renderSeq;
    cancelRenderTasks();
    clearCanvases();

    // Leave room for stage horizontal padding (28px * 2) plus a 12px vertical scrollbar lane so Fit never overflows horizontally.
    const availW = Math.max(320, stage.clientWidth - 72);
    // cap backing store DPR to 2 to keep canvas memory bounded on HiDPI / weak GPUs
    const dpr = Math.min(window.devicePixelRatio || 1, 2);

    for (let i = 1; i <= doc.numPages; i++) {
      if (mySeq !== renderSeq || pdfDoc !== doc) return;
      const page = await doc.getPage(i);
      if (mySeq !== renderSeq || pdfDoc !== doc) return;
      const base = page.getViewport({ scale: 1 });
      const cssScale = zoomMode === 'fit' ? Math.min(1.5, Math.max(0.4, availW / base.width)) : zoomScale;
      const cssVp = page.getViewport({ scale: cssScale });
      const drawVp = page.getViewport({ scale: cssScale * dpr });

      const canvas = h('canvas', { 'data-page': String(i) }) as HTMLCanvasElement;
      canvas.width = Math.max(1, Math.floor(drawVp.width));
      canvas.height = Math.max(1, Math.floor(drawVp.height));
      setStyle(canvas, { width: `${Math.round(cssVp.width)}px`, height: `${Math.round(cssVp.height)}px` });

      const wrapper = h('div', { class: 'pp-page', 'data-page-box': String(i) }, canvas);
      pageWrappers.push(wrapper);
      stage.appendChild(wrapper);

      const ctx = canvas.getContext('2d');
      if (!ctx) continue;
      const task = page.render({ canvasContext: ctx, viewport: drawVp });
      activeTasks.add(task);
      try {
        await task.promise;
      } catch (e) {
        if ((e as { name?: string })?.name !== 'RenderingCancelledException') throw e;
      } finally {
        activeTasks.delete(task);
      }
    }
  }

  async function loadPdf(bytes: Uint8Array): Promise<void> {
    loadError = '';
    await destroyDocument();
    try {
      const task = (pdfjsLib as unknown as {
        getDocument(src: {
          data: Uint8Array;
          isEvalSupported: boolean;
          useSystemFonts: boolean;
          disableRange: boolean;
          disableStream: boolean;
          disableAutoFetch: boolean;
        }): { promise: Promise<PdfDoc> };
      }).getDocument({
        data: bytes,
        isEvalSupported: false,
        useSystemFonts: true,
        disableRange: true,
        disableStream: true,
        disableAutoFetch: true,
      });
      pdfDoc = await task.promise;
      numPages = pdfDoc.numPages;
      currentPage = 1;
      syncControls();
      await renderPages();
    } catch (e) {
      loadError = (e as Error).message || P().renderError;
      numPages = 0;
      clearCanvases();
      stage.appendChild(h('div', { class: 'pp-empty' }, h('b', null, P().cannotShow), h('span', null, loadError)));
      syncControls();
    }
  }

  async function applyOptions(next: PrintOptions): Promise<void> {
    if (!canRerender || updating) return;
    updating = true;
    rangeError = '';
    syncControls();
    try {
      const res = await bridge.updateOptions(next);
      if (!res.ok) {
        rangeError = res.error;
        if (res.sourceClosed || /closed/i.test(res.error)) canRerender = false;
        return;
      }
      options = res.options;
      rangeDraft = options.pageRanges;
      await loadPdf(res.pdfBytes);
    } finally {
      updating = false;
      syncControls();
    }
  }

  function submitRange(): void {
    const parsed = parsePageRanges(rangeInput.value, undefined, lang);
    if (!parsed.ok) {
      rangeError = parsed.error;
      syncControls();
      return;
    }
    rangeDraft = parsed.normalized;
    rangeError = '';
    if (parsed.normalized !== options.pageRanges) void applyOptions({ ...options, pageRanges: parsed.normalized });
    else syncControls();
  }

  function stepZoom(dir: -1 | 0 | 1): void {
    if (dir === 0) {
      zoomMode = zoomMode === 'fit' ? 'fixed' : 'fit';
      zoomScale = 1;
    } else {
      const current = zoomMode === 'fit' ? 1 : zoomScale;
      const idx = ZOOM_STEPS.findIndex((s) => s >= current - 0.001);
      const base = idx < 0 ? ZOOM_STEPS.length - 1 : idx;
      const next = Math.min(ZOOM_STEPS.length - 1, Math.max(0, base + dir));
      zoomMode = 'fixed';
      zoomScale = ZOOM_STEPS[next]!;
    }
    syncControls();
    void renderPages();
  }

  function scrollToPage(n: number): void {
    const target = Math.min(numPages, Math.max(1, n));
    currentPage = target;
    pageWrappers[target - 1]?.scrollIntoView({ behavior: 'auto', block: 'start' });
    syncControls();
  }

  function updateCurrentPageOnScroll(): void {
    if (pageWrappers.length <= 1) return;
    const mid = stage.getBoundingClientRect().top + stage.clientHeight * 0.35;
    let best = 1;
    for (let i = 0; i < pageWrappers.length; i++) {
      const r = pageWrappers[i]!.getBoundingClientRect();
      if (r.top <= mid) best = i + 1;
    }
    if (best !== currentPage) {
      currentPage = best;
      syncControls();
    }
  }

  // ---- event wiring
  prevBtn.addEventListener('click', () => scrollToPage(currentPage - 1));
  nextBtn.addEventListener('click', () => scrollToPage(currentPage + 1));
  zoomOutBtn.addEventListener('click', () => stepZoom(-1));
  zoomValBtn.addEventListener('click', () => stepZoom(0));
  zoomInBtn.addEventListener('click', () => stepZoom(1));

  scaleDownBtn.addEventListener('click', () => void applyOptions({ ...options, scale: Math.max(SCALE_MIN, options.scale - SCALE_STEP) }));
  scaleUpBtn.addEventListener('click', () => void applyOptions({ ...options, scale: Math.min(SCALE_MAX, options.scale + SCALE_STEP) }));
  bgSwitch.addEventListener('click', () => void applyOptions({ ...options, printBackground: !options.printBackground }));

  rangeInput.addEventListener('input', () => {
    rangeDraft = rangeInput.value;
    if (rangeError) {
      rangeError = '';
      syncControls();
    }
  });
  rangeInput.addEventListener('keydown', (e) => {
    if (e.key === 'Enter') {
      e.preventDefault();
      submitRange();
    }
  });
  rangeApplyBtn.addEventListener('click', () => submitRange());

  saveBtn.addEventListener('click', async () => {
    if (saving) return;
    saving = true;
    syncControls();
    try {
      await bridge.savePdf();
    } finally {
      saving = false;
      syncControls();
    }
  });

  const triggerPrint = () => {
    if (updating || numPages === 0) return;
    void bridge.print(options);
  };
  printBtn.addEventListener('click', triggerPrint);

  stage.addEventListener('scroll', updateCurrentPageOnScroll, { passive: true });

  let resizeTimer: ReturnType<typeof setTimeout> | undefined;
  window.addEventListener('resize', () => {
    if (zoomMode !== 'fit') return;
    clearTimeout(resizeTimer);
    resizeTimer = setTimeout(() => void renderPages(), 120);
  });

  document.addEventListener('keydown', (e) => {
    if (!e.ctrlKey || e.altKey || e.metaKey) return;
    if (e.code === 'KeyP') {
      e.preventDefault();
      triggerPrint();
    } else if (e.code === 'KeyS') {
      e.preventDefault();
      saveBtn.click();
    } else if (e.code === 'Equal' || e.code === 'NumpadAdd') {
      e.preventDefault();
      stepZoom(1);
    } else if (e.code === 'Minus' || e.code === 'NumpadSubtract') {
      e.preventDefault();
      stepZoom(-1);
    } else if (e.code === 'Digit0' || e.code === 'Numpad0') {
      e.preventDefault();
      stepZoom(0);
    }
  });

  bridge.onTheme((t) => {
    lang = t.language ?? 'en';
    applyTheme(t);
    syncLabels();
    syncControls();
  });
  bridge.onSourceClosed(() => {
    canRerender = false;
    syncControls();
  });

  // Free PDF.js document + canvas bitmaps immediately on close/unload.
  const cleanup = () => {
    clearTimeout(resizeTimer);
    cancelRenderTasks();
    clearCanvases();
    void destroyDocument();
  };
  window.addEventListener('pagehide', cleanup);
  window.addEventListener('beforeunload', cleanup);

  syncControls();
  await loadPdf(initial.pdfBytes);
}

void start().catch((e) => {
  const root = document.getElementById('root');
  if (root) {
    const fallbackLang: ResolvedLanguage = document.documentElement.getAttribute('lang') === 'ar' ? 'ar' : 'en';
    root.replaceChildren(h('div', { class: 'pp-empty' }, h('b', null, stringsFor(fallbackLang).print.loadFailed), h('span', null, String((e as Error)?.message ?? e))));
  }
});
