/**
 * The overlay layer of one window: what it shows, where, for how long, and where the focus goes back.
 * One view serves everything, so there is an order of precedence:
 *   sign-in confirmation > menus / dialogs / find > toast (queued while something else is open).
 * No Electron imports: the window implements `OverlayHost`.
 */
import { randomBytes } from 'node:crypto';
import type { OverlayRequest, SignInAnswer, Toast } from '../../shared/contract';

export const TOAST_MS = 2600;
/** a toast that waited longer than this behind a dialog is no longer news */
const TOAST_STALE_MS = 15_000;

export interface OverlayHost {
  /** what the overlay view must render (null = nothing) */
  send(request: OverlayRequest | null): void;
  /** attach on top with the bounds of this kind; `focus` moves the keyboard there */
  show(kind: OverlayRequest['kind'], focus: boolean): void;
  /** detach */
  hide(): void;
  /** remember who has the focus now / give it back */
  rememberFocus(): void;
  restoreFocus(): void;
}

type ConfirmRequest = Extract<OverlayRequest, { kind: 'confirmSignIn' }>;

export class OverlayController {
  private request: OverlayRequest | null = null;
  private toastTimer: ReturnType<typeof setTimeout> | undefined;
  private queued: { toast: Toast; at: number } | undefined;
  private pending: { requestId: string; resolve: (a: SignInAnswer) => void } | undefined;
  private onClosed: ((kind: OverlayRequest['kind']) => void) | undefined;

  constructor(
    private readonly host: OverlayHost,
    private readonly now: () => number = Date.now,
  ) {}

  /** called whenever an overlay goes away (the window stops find sessions / diagnostics pushes) */
  onClose(cb: (kind: OverlayRequest['kind']) => void): void {
    this.onClosed = cb;
  }

  get current(): OverlayRequest | null {
    return this.request;
  }

  get kind(): OverlayRequest['kind'] | null {
    return this.request?.kind ?? null;
  }

  /** Menus, dialogs, diagnostics, find. Refused while a sign-in confirmation waits for its answer. */
  open(request: Exclude<OverlayRequest, { kind: 'toast' | 'confirmSignIn' }>): boolean {
    if (this.pending) return false;
    this.present(request, true);
    return true;
  }

  toast(toast: Toast): void {
    if (this.request && this.request.kind !== 'toast') {
      this.queued = { toast, at: this.now() };
      return;
    }
    this.present({ kind: 'toast', toast }, false);
    clearTimeout(this.toastTimer);
    this.toastTimer = setTimeout(() => this.close(), TOAST_MS);
  }

  confirm(fields: Omit<ConfirmRequest, 'kind' | 'requestId'>): Promise<SignInAnswer> {
    this.resolvePending('deny'); // a newer question replaces an unanswered one
    const requestId = `c${randomBytes(9).toString('hex')}`;
    return new Promise<SignInAnswer>((resolve) => {
      this.pending = { requestId, resolve };
      this.present({ kind: 'confirmSignIn', requestId, ...fields }, true);
    });
  }

  /** The overlay view's answer. Only the id of the question on screen counts. */
  respond(requestId: string, answer: SignInAnswer): boolean {
    if (!this.pending || this.pending.requestId !== requestId) return false;
    this.resolvePending(answer);
    this.close();
    return true;
  }

  /** overlay.close(), Esc, outside click, tab switch... A pending confirmation counts as "deny". */
  close(): void {
    const closing = this.request;
    if (!closing) return;
    this.request = null;
    clearTimeout(this.toastTimer);
    this.resolvePending('deny');
    this.host.send(null);
    this.host.hide();
    if (closing.kind !== 'toast') this.host.restoreFocus();
    this.onClosed?.(closing.kind);
    const next = this.queued;
    this.queued = undefined;
    if (next && this.now() - next.at <= TOAST_STALE_MS) this.toast(next.toast);
  }

  /** The window moved on (tab switch / close): close menus and dialogs, keep a toast. */
  dismiss(): void {
    if (this.request && this.request.kind !== 'toast') this.close();
  }

  dispose(): void {
    clearTimeout(this.toastTimer);
    this.queued = undefined;
    this.request = null;
    this.resolvePending('deny');
  }

  private resolvePending(answer: SignInAnswer): void {
    const p = this.pending;
    this.pending = undefined;
    p?.resolve(answer);
  }

  private present(request: OverlayRequest, focus: boolean): void {
    const previous = this.request;
    const hadFocus = !!previous && previous.kind !== 'toast';
    if (focus && !hadFocus) this.host.rememberFocus();
    if (!focus && hadFocus) this.host.restoreFocus();
    if (previous && previous.kind !== request.kind) {
      this.request = null;
      this.onClosed?.(previous.kind);
    }
    clearTimeout(this.toastTimer);
    this.request = request;
    this.host.send(request);
    this.host.show(request.kind, focus);
  }
}
