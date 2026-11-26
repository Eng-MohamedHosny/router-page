/**
 * The mouse's side buttons (XButton1 = back, XButton2 = forward). No runtime Electron import.
 *
 * Chromium takes a side-button click as an ordinary mouse event of whichever view is under the cursor: it
 * moves that view's own page history and nothing else. Windows never turns the click into WM_APPCOMMAND,
 * so Electron's 'app-command' does not fire over the router, page or toolbar. The views do forward the
 * message to the window itself, so WM_XBUTTONUP is read there (Electron 22 has no 'before-mouse-event',
 * and the router view has no preload to ask). 'app-command' still covers the rest: the draggable tab strip,
 * keyboard browser keys, mouse drivers.
 */
import type { BrowserWindow } from 'electron';

export const WM_XBUTTONUP = 0x020c;

export type SideButton = 'back' | 'forward';
/** 'message' = the click also reached the view under the cursor; 'command' = nothing else handled it */
export type SideButtonSource = 'message' | 'command';

/** The high word of WM_XBUTTONUP's wParam names the button. */
export function sideButton(wParam: Buffer): SideButton | null {
  const button = wParam.length >= 4 ? wParam.readUInt32LE(0) >>> 16 : 0;
  return button === 1 ? 'back' : button === 2 ? 'forward' : null;
}

/** one click must navigate once, even if it arrives both as a message and as an app command */
const SAME_CLICK_MS = 250;

export function watchSideButtons(
  win: BrowserWindow,
  handler: (button: SideButton, source: SideButtonSource) => void,
  now: () => number = Date.now,
  platform: string = process.platform,
): void {
  let last: { button: SideButton; source: SideButtonSource; at: number } | undefined;
  const fire = (button: SideButton, source: SideButtonSource) => {
    const at = now();
    const echo = !!last && last.button === button && last.source !== source && at - last.at < SAME_CLICK_MS;
    last = echo ? undefined : { button, source, at };
    // synchronous: the view under the cursor has not acted yet. The handler must defer what it does.
    if (!echo) handler(button, source);
  };
  win.on('app-command', (_event, command) => {
    if (command === 'browser-backward') fire('back', 'command');
    else if (command === 'browser-forward') fire('forward', 'command');
  });
  if (platform === 'win32') {
    win.hookWindowMessage(WM_XBUTTONUP, (wParam: Buffer) => {
      const button = sideButton(wParam);
      if (button) fire(button, 'message');
    });
  }
}
