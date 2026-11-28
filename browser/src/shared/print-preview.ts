/**
 * Print preview options and pure option-mapping logic, shared between main, preload, preview UI,
 * and unit tests. No Electron or Node imports.
 */
import type { ColorMode, ResolvedLanguage, ThemeId } from './contract';

export type Paper = 'A4' | 'Letter';
export type Orientation = 'portrait' | 'landscape';
export type MarginPreset = 'default' | 'minimal' | 'none';

export interface PrintOptions {
  paper: Paper;
  orientation: Orientation;
  margins: MarginPreset;
  /** Percentage 50..200 (default 100). */
  scale: number;
  /** Include CSS background colours and images (default true). */
  printBackground: boolean;
  /** Empty string = all pages; otherwise 1-based ranges like "1-3, 5". */
  pageRanges: string;
}

export interface PreviewTheme {
  theme: ThemeId;
  mode: Exclude<ColorMode, 'system'>;
  lowResource: boolean;
  language: ResolvedLanguage;
}

export interface PreviewPayload {
  pdfBytes: Uint8Array;
  title: string;
  filename: string;
  options: PrintOptions;
  theme: PreviewTheme;
  canRerender: boolean;
}

export type PreviewUpdateResult =
  | { ok: true; pdfBytes: Uint8Array; options: PrintOptions }
  | { ok: false; error: string; sourceClosed?: boolean };

export interface PreviewSaveResult {
  saved: boolean;
  canceled?: boolean;
  error?: string;
}

/** Narrow, least-privilege bridge exposed ONLY to print-preview.html (never `window.rp`). */
export interface PreviewBridge {
  getData(): Promise<PreviewPayload>;
  updateOptions(options: PrintOptions): Promise<PreviewUpdateResult>;
  print(options: PrintOptions): Promise<void>;
  savePdf(): Promise<PreviewSaveResult>;
  onTheme(cb: (theme: PreviewTheme) => void): () => void;
  onSourceClosed(cb: () => void): () => void;
}

export const SCALE_MIN = 50;
export const SCALE_MAX = 200;
export const SCALE_STEP = 10;
export const MAX_PAGE_RANGES_LEN = 64;

/** Where Letter is the everyday paper; everywhere else it is A4. */
const LETTER = new Set(['US', 'CA', 'MX', 'PH', 'CL', 'CO', 'VE', 'GT', 'PA', 'SV', 'CR', 'DO', 'PR']);
export const paperFor = (country: string): Paper => (LETTER.has(country.toUpperCase()) ? 'Letter' : 'A4');

export function defaultPrintOptions(paper: Paper, landscape: boolean): PrintOptions {
  return {
    paper,
    orientation: landscape ? 'landscape' : 'portrait',
    margins: 'default',
    scale: 100,
    printBackground: true,
    pageRanges: '',
  };
}

export function clampScale(n: number): number {
  if (!Number.isFinite(n)) return 100;
  return Math.min(SCALE_MAX, Math.max(SCALE_MIN, Math.round(n)));
}

/** Rebuilds PrintOptions from untrusted renderer input, falling back field-by-field. */
export function sanitizePrintOptions(raw: unknown, fallback: PrintOptions): PrintOptions {
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return { ...fallback };
  const o = raw as Record<string, unknown>;
  const paper: Paper = o.paper === 'A4' || o.paper === 'Letter' ? o.paper : fallback.paper;
  const orientation: Orientation = o.orientation === 'portrait' || o.orientation === 'landscape' ? o.orientation : fallback.orientation;
  const margins: MarginPreset = o.margins === 'default' || o.margins === 'minimal' || o.margins === 'none' ? o.margins : fallback.margins;
  const scale = typeof o.scale === 'number' && Number.isFinite(o.scale) ? clampScale(o.scale) : fallback.scale;
  const printBackground = typeof o.printBackground === 'boolean' ? o.printBackground : fallback.printBackground;
  const pageRanges = typeof o.pageRanges === 'string' ? o.pageRanges.trim().slice(0, MAX_PAGE_RANGES_LEN) : fallback.pageRanges;
  return { paper, orientation, margins, scale, printBackground, pageRanges };
}

export type PageRangeParseResult =
  | { ok: true; normalized: string; ranges: Array<{ from: number; to: number }> }
  | { ok: false; error: string };

const RANGE_ERR = {
  en: {
    tooLong: 'Page range is too long',
    format: 'Use numbers or ranges like 1-3, 5',
    startsAt1: 'Page numbers start at 1',
    inverted: (start: number, end: number) => `Invalid range ${start}-${end}`,
    outOfRange: (end: number, maxPages: number) => `Page ${end} is out of range (1–${maxPages})`,
  },
  ar: {
    tooLong: 'نطاق الصفحات طويل جداً',
    format: 'استخدم أرقاماً أو نطاقات مثل 1-3, 5',
    startsAt1: 'أرقام الصفحات تبدأ من 1',
    inverted: (start: number, end: number) => `نطاق غير صالح ${start}-${end}`,
    outOfRange: (end: number, maxPages: number) => `الصفحة ${end} خارج النطاق (1–${maxPages})`,
  },
} as const;

/**
 * Parses a 1-based page range string such as "1-3, 5" into:
 * - `normalized`: canonical 1-based string for `webContents.printToPDF`
 * - `ranges`: 0-based `{ from, to }` array for `webContents.print`
 * Empty input means all pages.
 */
export function parsePageRanges(input: string, maxPages?: number, lang: ResolvedLanguage = 'en'): PageRangeParseResult {
  const e = RANGE_ERR[lang];
  const trimmed = input.trim();
  if (!trimmed) return { ok: true, normalized: '', ranges: [] };
  if (trimmed.length > MAX_PAGE_RANGES_LEN) return { ok: false, error: e.tooLong };

  const parts = trimmed.split(',');
  const normalized: string[] = [];
  const ranges: Array<{ from: number; to: number }> = [];

  for (const rawPart of parts) {
    const part = rawPart.trim();
    if (!part) return { ok: false, error: e.format };
    const m = /^(\d+)(?:\s*-\s*(\d+))?$/.exec(part);
    if (!m) return { ok: false, error: e.format };
    const start = Number(m[1]);
    const end = m[2] !== undefined ? Number(m[2]) : start;
    if (!Number.isSafeInteger(start) || !Number.isSafeInteger(end) || start < 1 || end < 1) {
      return { ok: false, error: e.startsAt1 };
    }
    if (start > end) return { ok: false, error: e.inverted(start, end) };
    if (maxPages !== undefined && end > maxPages) {
      return { ok: false, error: e.outOfRange(end, maxPages) };
    }
    normalized.push(start === end ? String(start) : `${start}-${end}`);
    ranges.push({ from: start - 1, to: end - 1 });
  }

  return { ok: true, normalized: normalized.join(', '), ranges };
}

/** Minimal margin in inches (0.2 in ≈ 5 mm ≈ 19 px at 96 DPI). */
const MINIMAL_MARGIN_INCHES = 0.2;
const MINIMAL_MARGIN_PX = 19;

export interface MappedPdfOptions {
  pageSize: Paper;
  landscape: boolean;
  printBackground: boolean;
  scale: number;
  pageRanges?: string;
  margins?:
    | { top: number; bottom: number; left: number; right: number }
    | { marginType: 'default' | 'none' }
    | { marginType: 'custom'; top: number; bottom: number; left: number; right: number };
}

/**
 * Maps PrintOptions to `webContents.printToPDF()` options.
 * Electron 24+ (`marginsInInches: true`) expects `{ top, bottom, left, right }` in inches;
 * Electron 22 (`marginsInInches: false`) expects `{ marginType, ... }`.
 */
export function toPrintToPdfOptions(opts: PrintOptions, marginsInInches: boolean): MappedPdfOptions {
  const parsed = parsePageRanges(opts.pageRanges);
  const out: MappedPdfOptions = {
    pageSize: opts.paper,
    landscape: opts.orientation === 'landscape',
    printBackground: opts.printBackground,
    scale: clampScale(opts.scale) / 100,
  };
  if (parsed.ok && parsed.normalized) out.pageRanges = parsed.normalized;

  if (marginsInInches) {
    if (opts.margins === 'none') out.margins = { top: 0, bottom: 0, left: 0, right: 0 };
    else if (opts.margins === 'minimal') {
      out.margins = {
        top: MINIMAL_MARGIN_INCHES,
        bottom: MINIMAL_MARGIN_INCHES,
        left: MINIMAL_MARGIN_INCHES,
        right: MINIMAL_MARGIN_INCHES,
      };
    }
  } else {
    if (opts.margins === 'none') out.margins = { marginType: 'none' };
    else if (opts.margins === 'minimal') {
      out.margins = {
        marginType: 'custom',
        top: MINIMAL_MARGIN_INCHES,
        bottom: MINIMAL_MARGIN_INCHES,
        left: MINIMAL_MARGIN_INCHES,
        right: MINIMAL_MARGIN_INCHES,
      };
    } else out.margins = { marginType: 'default' };
  }
  return out;
}

export interface MappedPrintDialogOptions {
  silent: boolean;
  printBackground: boolean;
  landscape: boolean;
  pageSize: Paper;
  scaleFactor: number;
  margins:
    | { marginType: 'default' | 'none' }
    | { marginType: 'custom'; top: number; bottom: number; left: number; right: number };
  pageRanges?: Array<{ from: number; to: number }>;
}

/** Maps PrintOptions to `webContents.print()` options (identical across Electron 22 and 42). */
export function toWebContentsPrintOptions(opts: PrintOptions): MappedPrintDialogOptions {
  const parsed = parsePageRanges(opts.pageRanges);
  const margins: MappedPrintDialogOptions['margins'] =
    opts.margins === 'none'
      ? { marginType: 'none' }
      : opts.margins === 'minimal'
        ? {
            marginType: 'custom',
            top: MINIMAL_MARGIN_PX,
            bottom: MINIMAL_MARGIN_PX,
            left: MINIMAL_MARGIN_PX,
            right: MINIMAL_MARGIN_PX,
          }
        : { marginType: 'default' };

  const out: MappedPrintDialogOptions = {
    silent: false,
    printBackground: opts.printBackground,
    landscape: opts.orientation === 'landscape',
    pageSize: opts.paper,
    scaleFactor: clampScale(opts.scale),
    margins,
  };
  if (parsed.ok && parsed.ranges.length) out.pageRanges = parsed.ranges;
  return out;
}
