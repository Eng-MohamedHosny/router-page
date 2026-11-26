/**
 * IPC sender validation. Router frames get no IPC at all (their preload imports nothing from
 * `electron`), but every handler still verifies WHO is calling: the main frame of one of our own UI
 * views, showing our own file. With nodeIntegrationInSubFrames (legacy) a sub-frame of a view could
 * in principle have an ipcRenderer, so `event.sender` alone is not enough.
 *
 * The new UI has three views per window, each with a ROLE that limits which RpBridge methods it may
 * call (shared/contract.ts ROLE_API). Enforced here, not only by what the preload exposes.
 */
import { ROLE_API, type UiRole } from '../shared/contract';
import { isAppearanceOnly } from './validate';

export interface FrameLike {
  processId: number;
  routingId: number;
  url: string;
}

export interface IpcEventLike {
  sender: unknown;
  senderFrame?: FrameLike | null;
}

export interface TrustedTarget {
  /** the view's webContents */
  contents: unknown;
  mainFrame: FrameLike;
  /** URL of the one file the view may show (a #fragment is ignored) */
  url: string;
}

const stripHash = (u: string) => u.split('#')[0]!;

export function isTrustedSender(event: IpcEventLike, target: TrustedTarget): boolean {
  if (event.sender !== target.contents) return false;
  const f = event.senderFrame;
  if (!f) return false;
  if (f.processId !== target.mainFrame.processId || f.routingId !== target.mainFrame.routingId) return false;
  return stripHash(f.url) === stripHash(target.url);
}

// ------------------------------------------------------------------ roles

export interface ViewIdentity {
  role: UiRole;
  windowId: number;
  /** the one file:// URL this view may show */
  fileUrl: string;
}

interface Registered extends ViewIdentity {
  /** read at check time: the main frame changes when the view reloads */
  mainFrame: () => FrameLike;
}

/** Which webContents are our UI views, and what each one is. Anything not in here gets nothing. */
export class ViewRegistry {
  private readonly views = new Map<unknown, Registered>();

  register(contents: { mainFrame: FrameLike }, identity: ViewIdentity): void {
    this.views.set(contents, { ...identity, mainFrame: () => contents.mainFrame });
  }

  unregister(contents: unknown): void {
    this.views.delete(contents);
  }

  /** The identity of a trusted sender, or null (unknown contents, sub-frame, or another URL). */
  identify(event: IpcEventLike): ViewIdentity | null {
    const v = this.views.get(event.sender);
    if (!v) return null;
    let mainFrame: FrameLike;
    try {
      mainFrame = v.mainFrame();
    } catch {
      return null;
    }
    if (!isTrustedSender(event, { contents: event.sender, mainFrame, url: v.fileUrl })) return null;
    return { role: v.role, windowId: v.windowId, fileUrl: v.fileUrl };
  }
}

/**
 * May `role` call `method` ('area.name') with `args`? Handles the two qualified entries of ROLE_API:
 * 'settings.set:appearance' (theme / mode / zoomPercent / hero only) and 'overlay.open:<kind>'.
 */
export function isMethodAllowed(role: UiRole, method: string, args: readonly unknown[] = []): boolean {
  const api = ROLE_API[role];
  if (!api) return false;
  if (method === 'overlay.open') {
    const kind = (args[0] as { kind?: unknown } | null | undefined)?.kind;
    return typeof kind === 'string' && api.includes(`overlay.open:${kind}`);
  }
  if (method === 'settings.set') {
    if (api.includes('settings.set')) return true;
    return api.includes('settings.set:appearance') && isAppearanceOnly(args[0]);
  }
  return api.includes(method);
}
