/**
 * The card that follows the cursor while a tab is held outside its strip: its own small window, so it can
 * leave the app's windows. Frameless, never focused, click-through, on top. It shows a static document with
 * no preload and no IPC; main writes into it. It exists only around a drag.
 */
import { BrowserWindow, screen } from 'electron';
import os from 'node:os';
import path from 'node:path';
import { pathToFileURL } from 'node:url';
import { backgroundFor, isDark } from './theme';
import { previewPosition, type DragAction, type Point } from './tab-drag';
import type { Services } from './services';

/** the card (drag.css) and the room around it for its shadow */
export const PREVIEW_CARD = { width: 248, height: 66 } as const;
const SHADOW = 14;
const RADIUS = 14;
const FRAME_MS = 16;
/** a hidden card is kept this long: the pointer often goes back and forth over the edge of the strip */
const LINGER_MS = 1500;
/** a drag whose end was never reported (a dead renderer) must not leave the card on screen */
const MAX_DRAG_MS = 120_000;

export interface PreviewTab {
  title: string;
  icon: 'router' | 'gear';
}

export interface PreviewFrame {
  cursor: Point;
  /** null = nothing to show here */
  action: DragAction | null;
}

/** Rows that leave out the corners: how an opaque window gets rounded ones. */
function roundedShape(width: number, height: number, radius: number): { x: number; y: number; width: number; height: number }[] {
  const rows = [{ x: 0, y: radius, width, height: height - 2 * radius }];
  for (let y = 0; y < radius; y++) {
    const inset = Math.round(radius - Math.sqrt(radius * radius - (radius - y - 0.5) ** 2));
    for (const row of [y, height - 1 - y]) rows.push({ x: inset, y: row, width: width - 2 * inset, height: 1 });
  }
  return rows;
}

export class DragPreview {
  private win: BrowserWindow | undefined;
  private loaded = false;
  private frameTimer: ReturnType<typeof setInterval> | undefined;
  private idleTimer: ReturnType<typeof setTimeout> | undefined;
  private watchdog: ReturnType<typeof setTimeout> | undefined;
  /** the content the document shows (serialised), so a frame that changes nothing writes nothing */
  private written = '';
  private writing = false;
  /** where the window was last put, so a still cursor moves nothing */
  private placed = '';
  private data: (PreviewTab & { action: DragAction }) | undefined;
  /** the window whose tab is being dragged */
  owner: object | undefined;

  constructor(private readonly s: Services) {}

  /** Transparent windows need desktop composition: not a given on Windows 7, or without a working GPU. */
  get solid(): boolean {
    return this.s.test.solidPreview === true || Number(os.release().split('.')[0]) < 10 || !this.s.tuning.hardwareAcceleration;
  }

  private get size(): { width: number; height: number } {
    const pad = this.solid ? 0 : 2 * SHADOW;
    return { width: PREVIEW_CARD.width + pad, height: PREVIEW_CARD.height + pad };
  }

  /** Starts (or retargets) the drag of `owner`'s tab. `frame` is asked about 60 times a second until hide(). */
  follow(owner: object, tab: PreviewTab, frame: () => PreviewFrame | null): void {
    this.stopTimers();
    this.owner = owner;
    const tick = () => {
      const f = frame();
      if (!f) return this.hide();
      this.show(tab, f);
    };
    this.frameTimer = setInterval(tick, FRAME_MS);
    this.watchdog = setTimeout(() => this.destroy(), MAX_DRAG_MS);
    tick();
  }

  /** The tab is back in its strip, or was let go. */
  hide(): void {
    this.stopTimers();
    this.owner = undefined;
    this.data = undefined;
    const win = this.win;
    if (!win || win.isDestroyed()) return;
    win.hide();
    this.idleTimer = setTimeout(() => this.destroy(), LINGER_MS);
  }

  destroy(): void {
    this.stopTimers();
    this.owner = undefined;
    this.data = undefined;
    const win = this.win;
    this.win = undefined;
    this.loaded = false;
    this.written = '';
    this.writing = false;
    this.placed = '';
    if (win && !win.isDestroyed()) win.destroy();
  }

  private stopTimers(): void {
    clearInterval(this.frameTimer);
    clearTimeout(this.idleTimer);
    clearTimeout(this.watchdog);
    this.frameTimer = this.idleTimer = this.watchdog = undefined;
  }

  /** test hook */
  state(): { exists: boolean; visible: boolean; focusable: boolean; focused: boolean; solid: boolean; action: DragAction | null; title: string | null; bounds: Electron.Rectangle | null } {
    const win = this.win && !this.win.isDestroyed() ? this.win : undefined;
    return {
      exists: !!win,
      visible: !!win?.isVisible(),
      focusable: !!win?.isFocusable(),
      focused: !!win?.isFocused(),
      solid: this.solid,
      action: this.data?.action ?? null,
      title: this.data?.title ?? null,
      bounds: win?.getBounds() ?? null,
    };
  }

  /** test hook */
  get window(): BrowserWindow | undefined {
    return this.win;
  }

  private create(): BrowserWindow {
    const solid = this.solid;
    const win = new BrowserWindow({
      ...this.size,
      show: false,
      frame: false,
      transparent: !solid,
      backgroundColor: solid ? backgroundFor(this.s.settings.get()) : '#00000000',
      hasShadow: false,
      // no invisible resize frame: it would shift the window shape away from the content
      thickFrame: false,
      focusable: false,
      resizable: false,
      movable: false,
      minimizable: false,
      maximizable: false,
      fullscreenable: false,
      skipTaskbar: true,
      alwaysOnTop: true,
      title: 'Router Page',
      webPreferences: {
        session: this.s.sessions.ui,
        contextIsolation: true,
        sandbox: true,
        nodeIntegration: false,
        spellcheck: false,
      },
    });
    win.setIgnoreMouseEvents(true);
    if (solid) {
      // click-through makes the window "layered", and Windows draws a layered window only once it has an opacity
      win.setOpacity(1);
      (win as unknown as { setShape?: (r: unknown[]) => void }).setShape?.(roundedShape(PREVIEW_CARD.width, PREVIEW_CARD.height, RADIUS));
    }
    const wc = win.webContents;
    wc.on('will-navigate', (e) => e.preventDefault());
    wc.setWindowOpenHandler(() => ({ action: 'deny' }));
    wc.once('did-finish-load', () => {
      if (this.win === win) this.loaded = true;
    });
    wc.once('render-process-gone', () => {
      if (this.win === win) this.destroy();
    });
    void win.loadURL(pathToFileURL(path.join(this.s.uiDir, 'drag.html')).href).catch((e) => this.s.log(`drag preview failed to load: ${(e as Error).message}`));
    return win;
  }

  private show(tab: PreviewTab, f: PreviewFrame): void {
    clearTimeout(this.idleTimer);
    if (!f.action) {
      this.data = undefined;
      if (this.win && !this.win.isDestroyed() && this.win.isVisible()) this.win.hide();
      return;
    }
    if (!this.win || this.win.isDestroyed()) {
      this.loaded = false;
      this.written = '';
      this.writing = false;
      this.placed = '';
      this.win = this.create();
    }
    const win = this.win;
    this.data = { ...tab, action: f.action };
    const size = this.size;
    const at = previewPosition(f.cursor, PREVIEW_CARD, screen.getDisplayNearestPoint(f.cursor).workArea);
    const pad = this.solid ? 0 : SHADOW;
    const bounds = { x: at.x - pad, y: at.y - pad, ...size };
    const placed = JSON.stringify(bounds);
    // setBounds (not setPosition): across screens of different scale the size would otherwise drift
    if (placed !== this.placed) win.setBounds(bounds);
    this.placed = placed;
    if (!this.loaded) return;
    const settings = this.s.settings.get();
    const content = JSON.stringify({
      ...this.data,
      theme: settings.theme,
      mode: isDark(settings) ? 'dark' : 'light',
      language: this.s.settings.resolvedLanguage(),
      solid: this.solid,
    });
    if (content === this.written) {
      // only once the document shows the content: no empty or stale card flashes up
      if (!this.writing && !win.isVisible()) win.showInactive();
      return;
    }
    this.written = content;
    this.writing = true;
    void win.webContents
      .executeJavaScript(`window.rpDrag(${content})`)
      .then(() => {
        if (this.win === win && this.written === content) this.writing = false;
      })
      .catch((e) => {
        if (this.win !== win) return; // destroyed on the way: the drag is over
        this.written = '';
        this.writing = false;
        this.s.log(`drag preview: ${(e as Error).message}`);
      });
  }
}
