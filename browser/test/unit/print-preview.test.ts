/** The print preview without a window: paper, options mapping, page ranges, file names, and temporary file life. */
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {
  defaultPrintOptions,
  paperFor,
  parsePageRanges,
  previewName,
  removePreview,
  sanitizePrintOptions,
  sweepPreviews,
  toPrintToPdfOptions,
  toWebContentsPrintOptions,
  updatePreview,
  writePreview,
} from '../../src/main/ui/print-preview.ts';

let tmp: string;
beforeEach(() => (tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'rp-print-test-'))));
afterEach(() => fs.rmSync(tmp, { recursive: true, force: true }));

describe('print preview', () => {
  it('picks the paper by country', () => {
    expect(paperFor('US')).toBe('Letter');
    expect(paperFor('ca')).toBe('Letter');
    expect(paperFor('EG')).toBe('A4');
    expect(paperFor('')).toBe('A4');
  });

  it('names the file after the router, safe on Windows', () => {
    const day = new Date(2026, 10, 6);
    expect(previewName('Home router', day)).toBe('Home router 2026-11-06.pdf');
    expect(previewName('..\\..\\a:b*c?"<d>|e/', day)).toBe('.. .. a b c d e 2026-11-06.pdf');
    expect(previewName('  ', day)).toBe('Router page 2026-11-06.pdf');
    expect(previewName('x'.repeat(200), day)).toHaveLength(60 + ' 2026-11-06.pdf'.length);
  });

  it('writes into a folder of its own, updates in place, and removes all of it', () => {
    const p = writePreview(tmp, '../outside', Buffer.from('%PDF-1.4'));
    expect(path.dirname(p.file)).toBe(p.dir);
    expect(path.dirname(p.dir)).toBe(tmp);
    expect(fs.readFileSync(p.file, 'utf8')).toBe('%PDF-1.4');
    updatePreview(p, Buffer.from('%PDF-1.7-updated'));
    expect(fs.readFileSync(p.file, 'utf8')).toBe('%PDF-1.7-updated');
    removePreview(p.dir);
    expect(fs.existsSync(p.dir)).toBe(false);
  });

  it('sweeps only the previews of processes that are gone', () => {
    const dead = writePreview(tmp, 'a', Buffer.from('x'), 111);
    const live = writePreview(tmp, 'b', Buffer.from('x'), 222);
    const other = path.join(tmp, 'someone-elses-folder');
    fs.mkdirSync(other);
    sweepPreviews(tmp, (pid) => pid === 222);
    expect([dead.dir, live.dir, other].map((d) => fs.existsSync(d))).toEqual([false, true, true]);
  });

  it('sanitizes untrusted print options from the renderer', () => {
    const fb = defaultPrintOptions('A4', true);
    expect(sanitizePrintOptions(null, fb)).toEqual(fb);
    expect(sanitizePrintOptions([], fb)).toEqual(fb);
    expect(
      sanitizePrintOptions(
        { paper: 'Letter', orientation: 'portrait', margins: 'minimal', scale: 125.6, printBackground: false, pageRanges: ' 1-2 ' },
        fb,
      ),
    ).toEqual({
      paper: 'Letter',
      orientation: 'portrait',
      margins: 'minimal',
      scale: 126,
      printBackground: false,
      pageRanges: '1-2',
    });
    // clamps scale and drops unknown enum values
    expect(
      sanitizePrintOptions(
        { paper: 'Tabloid', orientation: 'sideways', margins: 'huge', scale: 999, printBackground: 'yes', pageRanges: '1'.repeat(200) },
        fb,
      ),
    ).toEqual({
      paper: 'A4',
      orientation: 'landscape',
      margins: 'default',
      scale: 200,
      printBackground: true,
      pageRanges: '1'.repeat(64),
    });
    expect(sanitizePrintOptions({ scale: 10 }, fb).scale).toBe(50);
    expect(sanitizePrintOptions({ scale: Number.NaN }, fb).scale).toBe(100);
  });

  it('parses 1-based page ranges into printToPDF strings and 0-based print ranges', () => {
    expect(parsePageRanges('')).toEqual({ ok: true, normalized: '', ranges: [] });
    expect(parsePageRanges('   ')).toEqual({ ok: true, normalized: '', ranges: [] });
    expect(parsePageRanges('2')).toEqual({ ok: true, normalized: '2', ranges: [{ from: 1, to: 1 }] });
    expect(parsePageRanges('1 - 3, 5, 7-7')).toEqual({
      ok: true,
      normalized: '1-3, 5, 7',
      ranges: [
        { from: 0, to: 2 },
        { from: 4, to: 4 },
        { from: 6, to: 6 },
      ],
    });
    expect(parsePageRanges('1-3', 5).ok).toBe(true);
    expect(parsePageRanges('1-6', 5)).toEqual({ ok: false, error: 'Page 6 is out of range (1–5)' });

    for (const bad of ['0', '0-2', '3-1', '1,', ',2', '1-2-3', 'abc', '-2', '1..3']) {
      expect(parsePageRanges(bad).ok, bad).toBe(false);
    }
  });

  it('maps PrintOptions to Electron 42 (inches) and Electron 22 (marginType) printToPDF options', () => {
    const base = {
      paper: 'A4' as const,
      orientation: 'landscape' as const,
      margins: 'default' as const,
      scale: 100,
      printBackground: true,
      pageRanges: '',
    };

    // Electron 24+ (Modern): margins in inches, default omitted
    expect(toPrintToPdfOptions(base, true)).toEqual({
      pageSize: 'A4',
      landscape: true,
      printBackground: true,
      scale: 1,
    });
    expect(toPrintToPdfOptions({ ...base, margins: 'minimal', scale: 80, pageRanges: '1-2, 4' }, true)).toEqual({
      pageSize: 'A4',
      landscape: true,
      printBackground: true,
      scale: 0.8,
      pageRanges: '1-2, 4',
      margins: { top: 0.2, bottom: 0.2, left: 0.2, right: 0.2 },
    });
    expect(toPrintToPdfOptions({ ...base, margins: 'none', orientation: 'portrait', printBackground: false }, true)).toEqual({
      pageSize: 'A4',
      landscape: false,
      printBackground: false,
      scale: 1,
      margins: { top: 0, bottom: 0, left: 0, right: 0 },
    });

    // Electron 22 (Legacy): margins with marginType
    expect(toPrintToPdfOptions(base, false)).toEqual({
      pageSize: 'A4',
      landscape: true,
      printBackground: true,
      scale: 1,
      margins: { marginType: 'default' },
    });
    expect(toPrintToPdfOptions({ ...base, margins: 'minimal' }, false).margins).toEqual({
      marginType: 'custom',
      top: 0.2,
      bottom: 0.2,
      left: 0.2,
      right: 0.2,
    });
    expect(toPrintToPdfOptions({ ...base, margins: 'none' }, false).margins).toEqual({
      marginType: 'none',
    });
  });

  it('maps PrintOptions to webContents.print options (0-based pageRanges, scaleFactor, margins)', () => {
    expect(
      toWebContentsPrintOptions({
        paper: 'Letter',
        orientation: 'portrait',
        margins: 'default',
        scale: 100,
        printBackground: true,
        pageRanges: '',
      }),
    ).toEqual({
      silent: false,
      printBackground: true,
      landscape: false,
      pageSize: 'Letter',
      scaleFactor: 100,
      margins: { marginType: 'default' },
    });

    expect(
      toWebContentsPrintOptions({
        paper: 'A4',
        orientation: 'landscape',
        margins: 'minimal',
        scale: 75,
        printBackground: false,
        pageRanges: '1, 3-5',
      }),
    ).toEqual({
      silent: false,
      printBackground: false,
      landscape: true,
      pageSize: 'A4',
      scaleFactor: 75,
      margins: { marginType: 'custom', top: 19, bottom: 19, left: 19, right: 19 },
      pageRanges: [
        { from: 0, to: 0 },
        { from: 2, to: 4 },
      ],
    });

    expect(
      toWebContentsPrintOptions({
        paper: 'A4',
        orientation: 'portrait',
        margins: 'none',
        scale: 120,
        printBackground: true,
        pageRanges: '',
      }).margins,
    ).toEqual({ marginType: 'none' });
  });
});
