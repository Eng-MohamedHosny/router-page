/** The print preview without a window: paper, file names, and the temporary file's life. */
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { paperFor, previewName, removePreview, sweepPreviews, writePreview } from '../../src/main/ui/print-preview.ts';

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

  it('writes into a folder of its own and removes all of it', () => {
    const p = writePreview(tmp, '../outside', Buffer.from('%PDF-1.4'));
    expect(path.dirname(p.file)).toBe(p.dir);
    expect(path.dirname(p.dir)).toBe(tmp);
    expect(fs.readFileSync(p.file, 'utf8')).toBe('%PDF-1.4');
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
});
