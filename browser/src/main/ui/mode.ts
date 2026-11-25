/**
 * Which UI the app hosts:
 *   ROUTERPAGE_UI=new      the designer's UI (ui/chrome.html, page.html, overlay.html)
 *   ROUTERPAGE_UI=toolbar  the minimal M1 toolbar (the original e2e suite drives it)
 *   unset / auto           the new UI as soon as the build contains its three pages, else the toolbar
 */
import fs from 'node:fs';
import path from 'node:path';

export type UiMode = 'new' | 'toolbar';

export const UI_PAGES = ['chrome.html', 'page.html', 'overlay.html'] as const;

/**
 * The folder of the UI pages. An override (placeholder pages in tests) is honoured ONLY for an
 * unpackaged build with test hooks: these pages get the privileged bridge.
 */
export function resolveUiDir(opts: { bundled: string; override?: string; allowOverride: boolean }): string {
  return opts.allowOverride && opts.override ? path.resolve(opts.override) : opts.bundled;
}

export function decideUiMode(value: string | undefined, uiDir: string, exists: (file: string) => boolean = fs.existsSync): UiMode {
  if (value === 'new' || value === 'toolbar') return value;
  return UI_PAGES.every((f) => exists(path.join(uiDir, f))) ? 'new' : 'toolbar';
}
