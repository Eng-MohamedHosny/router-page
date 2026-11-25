// Launches Playwright's Chromium. Falls back to any already-installed Playwright Chromium build when the
// exact build this playwright-core version wants is not downloaded (no network needed).
import { chromium } from 'playwright-core';
import { existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

export async function launchChromium(opts = {}) {
  try {
    return await chromium.launch(opts);
  } catch (e) {
    const roots = [process.env.PLAYWRIGHT_BROWSERS_PATH, process.env.LOCALAPPDATA && join(process.env.LOCALAPPDATA, 'ms-playwright')].filter(Boolean);
    for (const r of roots) {
      if (!existsSync(r)) continue;
      const dirs = readdirSync(r).filter((d) => /^chromium-\d+$/.test(d)).sort().reverse();
      for (const d of dirs) {
        const exe = join(r, d, 'chrome-win64', 'chrome.exe');
        if (existsSync(exe)) { console.log('using', exe); return chromium.launch({ ...opts, executablePath: exe }); }
      }
    }
    throw e;
  }
}
