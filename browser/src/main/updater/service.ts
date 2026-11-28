/**
 * Electron-side auto-updater service (docs/auto-update-design.md §4, §5, §7, §8).
 *
 * - Keeps idle RAM ~0: when disabled, allocates nothing; when enabled, lazily initializes the
 *   state machine and net client on first check or user action.
 * - Timers (60 s initial delay, then every 24 h) are `.unref()`'d and toggled live when
 *   `settings.autoCheckUpdates` changes.
 * - Cleans up leftover `.part` files and old cached updates on startup.
 * - Installed apply spawns `['/S', '--updated', '--force-run']` detached + `.unref()` + flushes
 *   settings + calls `app.quit()`. Spawn errors keep the app running in error state.
 * - Portable reveal calls `shell.showItemInFolder(verifiedZip)` (never `openPath`).
 */
import { spawn } from 'node:child_process';
import path from 'node:path';
import { app, shell, type Session } from 'electron';
import type { ChannelId, InstallKind } from '../../shared/contract';
import type { UpdaterState } from '../../shared/updater';
import { createUpdaterNetClient } from './net-client';
import type { ResolvedUpdaterConfig } from './overrides';
import { cleanupUpdatesDir, verifyContainedFile } from './paths';
import { UpdaterStateMachine } from './state-machine';
import type { UpdateArch } from './verify';

export const INITIAL_CHECK_DELAY_MS = 60_000;
export const PERIODIC_CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000;
const CLEANUP_DELAY_MS = 5_000;

export interface UpdaterServiceOptions {
  readonly config: ResolvedUpdaterConfig;
  readonly session: Session;
  readonly channel: ChannelId;
  readonly arch: UpdateArch;
  readonly installKind: InstallKind;
  readonly currentVersion: string;
  readonly userDataDir: string;
  readonly initialAutoCheck: boolean;
  readonly flushSettings: () => void;
  readonly log: (msg: string) => void;
}

function spawnDetachedInstaller(exePath: string): Promise<void> {
  return new Promise<void>((resolve, reject) => {
    let settled = false;
    const child = spawn(exePath, ['/S', '--updated', '--force-run'], {
      detached: true,
      shell: false,
      windowsHide: true,
      stdio: 'ignore',
    });
    child.once('error', (err) => {
      if (settled) return;
      settled = true;
      reject(err);
    });
    child.once('spawn', () => {
      if (settled) return;
      settled = true;
      child.unref();
      resolve();
    });
  });
}

export class UpdaterService {
  private machine: UpdaterStateMachine | null = null;
  private state: UpdaterState;
  private readonly listeners = new Set<(state: UpdaterState) => void>();
  private readonly updatesDir: string;

  private initialTimer: ReturnType<typeof setTimeout> | undefined;
  private periodicTimer: ReturnType<typeof setInterval> | undefined;
  private cleanupTimer: ReturnType<typeof setTimeout> | undefined;
  private cleanupRan = false;
  private autoCheck: boolean;
  private disposed = false;

  constructor(private readonly opts: UpdaterServiceOptions) {
    this.updatesDir = path.join(opts.userDataDir, 'updates');
    this.autoCheck = opts.initialAutoCheck;
    this.state = opts.config.enabled
      ? { status: 'idle' }
      : { status: 'disabled', reason: opts.config.reason };

    if (opts.config.enabled) {
      // Deferred startup cleanup of `.part` files and old installers (runs once, unref'd).
      this.cleanupTimer = setTimeout(() => {
        this.cleanupTimer = undefined;
        void this.runCleanupOnce();
      }, CLEANUP_DELAY_MS);
      this.cleanupTimer.unref?.();

      if (this.autoCheck) {
        this.startTimers();
      }
    }
  }

  getState(): UpdaterState {
    return this.machine ? this.machine.getState() : this.state;
  }

  onChange(cb: (state: UpdaterState) => void): () => void {
    this.listeners.add(cb);
    return () => this.listeners.delete(cb);
  }

  /** Live toggle called when `settings.autoCheckUpdates` changes. */
  setAutoCheck(enabled: boolean): void {
    if (this.disposed || !this.opts.config.enabled) return;
    if (this.autoCheck === enabled) return;
    this.autoCheck = enabled;
    if (enabled) {
      this.startTimers();
    } else {
      this.stopTimers();
    }
  }

  private startTimers(): void {
    this.stopTimers();
    if (this.disposed || !this.opts.config.enabled) return;
    this.initialTimer = setTimeout(() => {
      this.initialTimer = undefined;
      if (this.disposed || !this.autoCheck) return;
      void this.checkNow();
      this.periodicTimer = setInterval(() => {
        if (this.disposed || !this.autoCheck) return;
        void this.checkNow();
      }, PERIODIC_CHECK_INTERVAL_MS);
      this.periodicTimer.unref?.();
    }, INITIAL_CHECK_DELAY_MS);
    this.initialTimer.unref?.();
  }

  private stopTimers(): void {
    if (this.initialTimer) clearTimeout(this.initialTimer);
    if (this.periodicTimer) clearInterval(this.periodicTimer);
    this.initialTimer = undefined;
    this.periodicTimer = undefined;
  }

  private async runCleanupOnce(): Promise<void> {
    if (this.cleanupRan || this.disposed) return;
    this.cleanupRan = true;
    try {
      const res = await cleanupUpdatesDir(this.updatesDir, this.opts.currentVersion);
      if (res.removed.length) {
        this.opts.log(`updater: startup cleanup removed ${res.removed.length} file(s)`);
      }
      for (const err of res.errors) {
        this.opts.log(`updater: cleanup error: ${err}`);
      }
    } catch (e) {
      this.opts.log(`updater: cleanup failed: ${(e as Error).message}`);
    }
  }

  /** Lazily build the state machine + net client only when first needed. */
  private ensureMachine(): UpdaterStateMachine | null {
    if (this.disposed || !this.opts.config.enabled) return null;
    if (this.machine) return this.machine;

    const cfg = this.opts.config;
    const netClient = createUpdaterNetClient({
      session: this.opts.session,
      urlPolicy: { repo: cfg.repo, loopbackOrigin: cfg.loopbackOrigin },
      updatesDir: this.updatesDir,
      log: this.opts.log,
    });

    const machine = new UpdaterStateMachine({
      config: cfg,
      channel: this.opts.channel,
      arch: this.opts.arch,
      installKind: this.opts.installKind,
      currentVersion: this.opts.currentVersion,
      adapters: {
        fetchEnvelope: (url, signal) => netClient.fetchEnvelope(url, signal),
        downloadAsset: (req) => netClient.downloadAsset(req),
        verifyCachedFile: (fileName, expected) => verifyContainedFile(this.updatesDir, fileName, expected),
        spawnInstaller: async (verifiedExePath) => {
          await spawnDetachedInstaller(verifiedExePath);
          try {
            this.opts.flushSettings();
          } catch (e) {
            this.opts.log(`updater: flush settings failed before quit: ${(e as Error).message}`);
          }
          app.quit();
        },
        revealInFolder: async (verifiedZipPath) => {
          shell.showItemInFolder(verifiedZipPath);
        },
        openExternal: async (url) => {
          await shell.openExternal(url);
        },
        log: this.opts.log,
      },
    });

    machine.onChange((next) => {
      this.state = next;
      for (const l of this.listeners) {
        try {
          l(next);
        } catch {
          /* ignore */
        }
      }
    });

    this.machine = machine;
    return machine;
  }

  async checkNow(): Promise<UpdaterState> {
    const m = this.ensureMachine();
    if (!m) return this.state;
    await this.runCleanupOnce();
    return m.checkNow();
  }

  async download(): Promise<UpdaterState> {
    const m = this.ensureMachine();
    if (!m) return this.state;
    return m.download();
  }

  cancel(): UpdaterState {
    if (!this.machine) return this.state;
    return this.machine.cancel();
  }

  async apply(): Promise<UpdaterState> {
    if (!this.machine) return this.state;
    return this.machine.apply();
  }

  async reveal(): Promise<UpdaterState> {
    if (!this.machine) return this.state;
    return this.machine.reveal();
  }

  async openNotes(): Promise<void> {
    const m = this.ensureMachine();
    if (!m) return;
    await m.openNotes();
  }

  /** Teardown on `before-quit`: abort active requests and clear all timers. */
  dispose(): void {
    this.disposed = true;
    this.stopTimers();
    if (this.cleanupTimer) clearTimeout(this.cleanupTimer);
    this.cleanupTimer = undefined;
    this.machine?.dispose();
    this.listeners.clear();
  }
}
