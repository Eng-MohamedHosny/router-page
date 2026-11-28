/**
 * "Print…" on a router page: the page is rendered to a PDF via `webContents.printToPDF` and shown in
 * a "Print preview" tab rendered onto canvases by our bundled PDF.js viewer. This module is the
 * main-process part without a window: measuring initial orientation, rendering PDFs with mapped
 * options, and managing the temporary file's lifetime (never outlives its tab).
 */
import type { PrintToPDFOptions, WebContents } from 'electron';
import fs from 'node:fs';
import path from 'node:path';
import {
  defaultPrintOptions,
  paperFor,
  parsePageRanges,
  sanitizePrintOptions,
  toPrintToPdfOptions,
  toWebContentsPrintOptions,
  type MarginPreset,
  type Orientation,
  type Paper,
  type PrintOptions,
} from '../../shared/print-preview';

export {
  defaultPrintOptions,
  paperFor,
  parsePageRanges,
  sanitizePrintOptions,
  toPrintToPdfOptions,
  toWebContentsPrintOptions,
  type MarginPreset,
  type Orientation,
  type Paper,
  type PrintOptions,
};

const RENDER_TIMEOUT_MS = 20_000;
const MEASURE_TIMEOUT_MS = 2_000;
const PREFIX = 'routerpage-print-';

function within<T>(work: Promise<T>, ms: number, what: string): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`${what} took longer than ${ms} ms`)), ms);
    work.then(
      (v) => (clearTimeout(timer), resolve(v)),
      (e) => (clearTimeout(timer), reject(e)),
    );
  });
}

/** Is the page, as laid out now, wider than it is tall? Unknown (a page that does not answer) = portrait. */
export async function isWide(wc: WebContents): Promise<boolean> {
  const code = '[document.documentElement.scrollWidth, document.documentElement.scrollHeight]';
  try {
    const [width, height] = (await within(wc.executeJavaScript(code), MEASURE_TIMEOUT_MS, 'measuring the page')) as number[];
    return Number(width) > Number(height);
  } catch {
    return false;
  }
}

export async function renderPdf(wc: WebContents, opts: PrintOptions, marginsInInches: boolean): Promise<Buffer> {
  const pdfOpts = toPrintToPdfOptions(opts, marginsInInches) as unknown as PrintToPDFOptions;
  const data = await within(wc.printToPDF(pdfOpts), RENDER_TIMEOUT_MS, 'rendering the PDF');
  if (!data.length) throw new Error('the PDF came out empty');
  return data;
}

/** The name Save PDF offers: "<router> 2026-11-26.pdf", safe on Windows. */
export function previewName(title: string, now: Date = new Date()): string {
  const clean = title.replace(/[<>:"/\\|?*\u0000-\u001f]+/g, ' ').replace(/\s+/g, ' ').trim().slice(0, 60).replace(/[. ]+$/, '');
  const two = (n: number) => String(n).padStart(2, '0');
  return `${clean || 'Router page'} ${now.getFullYear()}-${two(now.getMonth() + 1)}-${two(now.getDate())}.pdf`;
}

export interface PreviewFile {
  /** a folder of its own: removing it removes the preview */
  dir: string;
  file: string;
}

/** The folder name carries this process id, so a later start can tell what a crash left behind. */
export function writePreview(tempRoot: string, title: string, data: Buffer, pid: number = process.pid): PreviewFile {
  const dir = fs.mkdtempSync(path.join(tempRoot, `${PREFIX}${pid}-`));
  const file = path.join(dir, previewName(title));
  try {
    fs.writeFileSync(file, data);
  } catch (e) {
    removePreview(dir);
    throw e;
  }
  return { dir, file };
}

/** Replaces the bytes of an already-created preview file (e.g. after changing print options). */
export function updatePreview(preview: PreviewFile, data: Buffer): void {
  fs.writeFileSync(preview.file, data);
}

export function removePreview(dir: string): void {
  try {
    fs.rmSync(dir, { recursive: true, force: true, maxRetries: 5, retryDelay: 100 });
  } catch {
    /* still locked: the next start sweeps it */
  }
}

function running(pid: number): boolean {
  try {
    process.kill(pid, 0);
    return true;
  } catch (e) {
    return (e as NodeJS.ErrnoException).code === 'EPERM';
  }
}

/** Removes the previews of runs that are gone (a crash or a kill never closed their tabs). */
export function sweepPreviews(tempRoot: string, alive: (pid: number) => boolean = running): void {
  let names: string[];
  try {
    names = fs.readdirSync(tempRoot);
  } catch {
    return;
  }
  for (const name of names) {
    const owner = name.startsWith(PREFIX) ? Number(name.slice(PREFIX.length).split('-')[0]) : 0;
    if (owner > 0 && !alive(owner)) removePreview(path.join(tempRoot, name));
  }
}
