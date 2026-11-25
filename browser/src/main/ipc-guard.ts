/**
 * IPC sender validation. Router frames get no IPC at all (their preload imports nothing from
 * `electron`), but every handler still verifies WHO is calling: the main frame of our own toolbar
 * view, showing our own file. With nodeIntegrationInSubFrames (legacy) a sub-frame of the router
 * view could in principle have an ipcRenderer, so `event.sender` alone is not enough.
 */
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
  /** the toolbar webContents */
  contents: unknown;
  mainFrame: FrameLike;
  /** URL of the one file the toolbar may show (a #fragment is ignored) */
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
