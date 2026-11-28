/**
 * Keyboard shortcuts (HANDOFF section 5 plus the usual browser ones), matched in main from
 * before-input-event on every view. Letters are matched on the PHYSICAL key (`code`), so they work
 * with an Arabic keyboard layout. Pure.
 */
export interface KeyInput {
  type: string;
  key: string;
  code?: string;
  control?: boolean;
  shift?: boolean;
  alt?: boolean;
  meta?: boolean;
}

export type Shortcut =
  | 'newTab'
  | 'closeTab'
  | 'nextTab'
  | 'previousTab'
  | 'selectTab1'
  | 'selectTab2'
  | 'selectTab3'
  | 'selectTab4'
  | 'selectTab5'
  | 'selectTab6'
  | 'selectTab7'
  | 'selectTab8'
  | 'selectLastTab'
  | 'moveTabLeft'
  | 'moveTabRight'
  | 'showRouters'
  | 'addRouter'
  | 'focusAddress'
  | 'find'
  | 'print'
  | 'clearData'
  | 'help'
  | 'reload'
  | 'back'
  | 'forward'
  | 'zoomIn'
  | 'zoomOut'
  | 'zoomReset'
  | 'fullscreen'
  | 'devtools';

export function matchShortcut(input: KeyInput): Shortcut | null {
  if (input.type !== 'keyDown' || input.meta) return null;
  const code = input.code ?? '';
  const { control: ctrl, shift, alt } = input;
  if (alt) {
    // Ctrl+Alt is AltGr on Windows: never a shortcut
    if (ctrl || shift) return null;
    if (code === 'ArrowLeft') return 'back';
    if (code === 'ArrowRight') return 'forward';
    return null;
  }
  if (!ctrl) {
    if (shift) return null;
    if (input.key === 'F1') return 'help';
    if (input.key === 'F5') return 'reload';
    if (input.key === 'F11') return 'fullscreen';
    if (input.key === 'F12') return 'devtools';
    return null;
  }
  if (code === 'Tab' || input.key === 'Tab') return shift ? 'previousTab' : 'nextTab';
  if (shift) {
    if (code === 'KeyO') return 'showRouters';
    if (code === 'Delete' || input.key === 'Delete') return 'clearData';
    if (code === 'KeyI') return 'devtools';
    if (code === 'Equal') return 'zoomIn'; // Ctrl+"+" on a US layout
    if (code === 'PageUp' || input.key === 'PageUp') return 'moveTabLeft';
    if (code === 'PageDown' || input.key === 'PageDown') return 'moveTabRight';
    return null;
  }
  switch (code) {
    case 'Digit1':
    case 'Numpad1':
      return 'selectTab1';
    case 'Digit2':
    case 'Numpad2':
      return 'selectTab2';
    case 'Digit3':
    case 'Numpad3':
      return 'selectTab3';
    case 'Digit4':
    case 'Numpad4':
      return 'selectTab4';
    case 'Digit5':
    case 'Numpad5':
      return 'selectTab5';
    case 'Digit6':
    case 'Numpad6':
      return 'selectTab6';
    case 'Digit7':
    case 'Numpad7':
      return 'selectTab7';
    case 'Digit8':
    case 'Numpad8':
      return 'selectTab8';
    case 'Digit9':
    case 'Numpad9':
      return 'selectLastTab';
    case 'KeyT':
      return 'newTab';
    case 'KeyW':
      return 'closeTab';
    case 'KeyD':
      return 'addRouter';
    case 'KeyL':
      return 'focusAddress';
    case 'KeyF':
      return 'find';
    case 'KeyP':
      return 'print';
    case 'KeyR':
      return 'reload';
    case 'Equal':
    case 'NumpadAdd':
      return 'zoomIn';
    case 'Minus':
    case 'NumpadSubtract':
      return 'zoomOut';
    case 'Digit0':
    case 'Numpad0':
      return 'zoomReset';
    default:
      return null;
  }
}
