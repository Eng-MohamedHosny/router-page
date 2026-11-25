/**
 * The toolbar (ui) and the router page must never share a renderer process (platform plan section
 * 1): the router page is untrusted content (and on the Legacy channel runs on an unpatched
 * Chromium 108), the toolbar holds the only IPC bridge. Low-resource mode lowers the renderer limit
 * and turns site isolation trials off, so this is asserted at startup and the app refuses to run if
 * the two views ever ended up in one process.
 */
export type SeparationResult = { ok: true } | { ok: false; reason: string };

const validPid = (n: unknown): n is number => typeof n === 'number' && Number.isInteger(n) && n > 0;

export function checkProcessSeparation(uiPid: unknown, routerPid: unknown): SeparationResult {
  if (!validPid(uiPid)) return { ok: false, reason: `the ui renderer has no process id yet (${String(uiPid)})` };
  if (!validPid(routerPid)) return { ok: false, reason: `the router renderer has no process id yet (${String(routerPid)})` };
  if (uiPid === routerPid) {
    return { ok: false, reason: `the ui and the router views share renderer process ${uiPid}` };
  }
  return { ok: true };
}

/**
 * Runs the check and, when it fails, calls `fatal` (which must stop the app). Returns whether the
 * views are separated, so callers can bail out immediately.
 */
export function enforceProcessSeparation(
  pids: { ui: unknown; router: unknown },
  fatal: (reason: string) => void,
): boolean {
  const r = checkProcessSeparation(pids.ui, pids.router);
  if (!r.ok) fatal(r.reason);
  return r.ok;
}
