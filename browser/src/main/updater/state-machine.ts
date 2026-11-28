/**
 * Pure, Electron-free auto-updater state machine (docs/auto-update-design.md §4, §5, §7).
 *
 * States: disabled | idle | checking | available | downloading(pct) | ready | error(msg)
 * Single-flight rules:
 *  - concurrent `checkNow()` calls share the active check promise;
 *  - concurrent `download()` calls share the active download promise;
 *  - concurrent `apply()` calls are locked by `applying` so two installers can never spawn.
 */
import type { ChannelId, InstallKind } from '../../shared/contract';
import type { UpdaterErrorCode, UpdaterState } from '../../shared/updater';
import type { ResolvedUpdaterConfig } from './overrides';
import type { FileVerifyResult } from './paths';
import { buildAssetUrl, buildManifestUrl, buildReleasesPageUrl } from './url-policy';
import { verifyEnvelopeAndManifest, type UpdateArch, type UpdateAssetInfo, type VerifiedUpdateManifest } from './verify';

export class UpdaterNetworkError extends Error {
  constructor(
    readonly code: UpdaterErrorCode,
    message: string,
  ) {
    super(message);
    this.name = 'UpdaterNetworkError';
  }
}

export interface DownloadRequest {
  readonly url: string;
  readonly fileName: string;
  readonly expectedSize: number;
  readonly expectedSha256: string;
  readonly signal: AbortSignal;
  readonly onProgress: (downloadedBytes: number, totalBytes: number) => void;
}

export interface UpdaterAdapters {
  /** Fetch the raw signed envelope bytes (at most 64 KB). */
  fetchEnvelope(url: string, signal: AbortSignal): Promise<Buffer>;
  /** Stream-download, verify SHA-256 + size, fsync + rename into updatesDir. Returns verified path. */
  downloadAsset(req: DownloadRequest): Promise<string>;
  /** Re-verify a file inside updatesDir (lstat + realpath + size + sha256). */
  verifyCachedFile(fileName: string, expected: { size: number; sha256: string }): Promise<FileVerifyResult>;
  /** Spawn the NSIS installer detached, unref, flush settings, quit app. Throws on spawn failure. */
  spawnInstaller(verifiedExePath: string): Promise<void>;
  /** Reveal the verified portable zip in Explorer (shell.showItemInFolder, never openPath). */
  revealInFolder(verifiedZipPath: string): Promise<void>;
  /** Open a validated GitHub release notes / releases page URL in the system browser. */
  openExternal(url: string): Promise<void>;
  /** Optional logger. */
  log?: (msg: string) => void;
  /** Clock override for tests. */
  now?: () => string;
}

export interface UpdaterMachineOptions {
  readonly config: ResolvedUpdaterConfig;
  readonly channel: ChannelId;
  readonly arch: UpdateArch;
  readonly installKind: InstallKind;
  readonly currentVersion: string;
  readonly adapters: UpdaterAdapters;
}

function classifyError(err: unknown): { code: UpdaterErrorCode; message: string } {
  if (err instanceof UpdaterNetworkError) {
    return { code: err.code, message: err.message };
  }
  const e = err as NodeJS.ErrnoException | Error | undefined;
  const msg = e?.message || String(err);
  if (e && 'code' in e && typeof e.code === 'string') {
    if (['ENOSPC', 'EACCES', 'EPERM', 'EROFS', 'EBUSY', 'EIO'].includes(e.code)) {
      return { code: 'io', message: msg };
    }
  }
  if (/ERR_CERT|ERR_SSL|TLS|CERTIFICATE/i.test(msg)) {
    return { code: 'tls', message: msg };
  }
  return { code: 'unknown', message: msg };
}

export class UpdaterStateMachine {
  private state: UpdaterState;
  private manifest: VerifiedUpdateManifest | null = null;
  private readyFileName: string | null = null;
  private readonly listeners = new Set<(state: UpdaterState) => void>();

  private checkPromise: Promise<UpdaterState> | null = null;
  private checkAbort: AbortController | null = null;
  private downloadPromise: Promise<UpdaterState> | null = null;
  private downloadAbort: AbortController | null = null;
  private applying = false;
  private disposed = false;

  constructor(private readonly opts: UpdaterMachineOptions) {
    this.state = opts.config.enabled
      ? { status: 'idle' }
      : { status: 'disabled', reason: opts.config.reason };
  }

  getState(): UpdaterState {
    return this.state;
  }

  onChange(cb: (state: UpdaterState) => void): () => void {
    this.listeners.add(cb);
    return () => this.listeners.delete(cb);
  }

  private emit(next: UpdaterState): UpdaterState {
    if (this.disposed) return this.state;
    this.state = next;
    for (const l of this.listeners) {
      try {
        l(next);
      } catch {
        /* listener errors must not break the updater */
      }
    }
    return next;
  }

  private selectedAsset(manifest: VerifiedUpdateManifest): UpdateAssetInfo {
    return this.opts.installKind === 'installed' ? manifest.assets.installer : manifest.assets.portable;
  }

  private hasNotes(manifest: VerifiedUpdateManifest | null): boolean {
    if (!this.opts.config.enabled) return false;
    return Boolean(manifest?.notesUrl || buildReleasesPageUrl(this.opts.config.repo, manifest?.tag));
  }

  private availableState(manifest: VerifiedUpdateManifest): UpdaterState {
    const asset = this.selectedAsset(manifest);
    return {
      status: 'available',
      version: manifest.version,
      tag: manifest.tag,
      releasedAt: manifest.releasedAt,
      size: asset.size,
      hasNotes: this.hasNotes(manifest),
    };
  }

  /**
   * Check for updates (check-only, never auto-downloads).
   * Single-flight: concurrent calls share the in-flight check.
   */
  checkNow(): Promise<UpdaterState> {
    if (this.disposed || !this.opts.config.enabled) {
      return Promise.resolve(this.state);
    }
    if (this.checkPromise) return this.checkPromise;
    if (this.downloadPromise || this.applying || this.state.status === 'ready') {
      return Promise.resolve(this.state);
    }

    const cfg = this.opts.config;
    const abort = new AbortController();
    this.checkAbort = abort;
    this.emit({ status: 'checking' });

    const run = (async (): Promise<UpdaterState> => {
      const url = buildManifestUrl(cfg.repo, this.opts.channel, cfg.feedBaseUrl);
      try {
        const raw = await this.opts.adapters.fetchEnvelope(url, abort.signal);
        if (abort.signal.aborted || this.disposed) {
          return this.state;
        }
        const verified = verifyEnvelopeAndManifest(raw, {
          keys: cfg.keys,
          expectedChannel: this.opts.channel,
          expectedArch: this.opts.arch,
          currentVersion: this.opts.currentVersion,
          repo: cfg.repo,
        });
        if (!verified.ok) {
          if (verified.code === 'version-not-newer') {
            if (verified.comparison === -1) {
              this.opts.adapters.log?.(`updater: ignoring manifest older than ${this.opts.currentVersion}`);
            }
            this.manifest = null;
            this.readyFileName = null;
            const checkedAt = (this.opts.adapters.now ?? (() => new Date().toISOString()))();
            return this.emit({ status: 'idle', checkedAt });
          }
          this.opts.adapters.log?.(`updater: manifest rejected (${verified.code}): ${verified.reason}`);
          return this.emit({
            status: 'error',
            code: 'verify',
            message: verified.reason,
            canOpenReleases: true,
          });
        }

        const manifest = verified.manifest;
        this.manifest = manifest;
        this.readyFileName = null;

        // If the asset is already cached and passes full re-verification, go straight to ready.
        const asset = this.selectedAsset(manifest);
        const cached = await this.opts.adapters.verifyCachedFile(asset.name, {
          size: asset.size,
          sha256: asset.sha256,
        });
        if (abort.signal.aborted || this.disposed) return this.state;
        if (cached.ok) {
          this.readyFileName = asset.name;
          return this.emit({
            status: 'ready',
            version: manifest.version,
            tag: manifest.tag,
            releasedAt: manifest.releasedAt,
            fileName: asset.name,
            hasNotes: this.hasNotes(manifest),
          });
        }

        return this.emit(this.availableState(manifest));
      } catch (err) {
        if (abort.signal.aborted || this.disposed) {
          return this.state;
        }
        const { code, message } = classifyError(err);
        this.opts.adapters.log?.(`updater: check failed (${code}): ${message}`);
        return this.emit({
          status: 'error',
          code,
          message,
          canOpenReleases: true,
        });
      } finally {
        if (this.checkAbort === abort) this.checkAbort = null;
        this.checkPromise = null;
      }
    })();

    this.checkPromise = run;
    return run;
  }

  /**
   * User-initiated download of the verified update asset.
   * Single-flight: concurrent calls share the active download.
   */
  download(): Promise<UpdaterState> {
    if (this.disposed || !this.opts.config.enabled) {
      return Promise.resolve(this.state);
    }
    if (this.downloadPromise) return this.downloadPromise;
    if (this.applying || !this.manifest) {
      return Promise.resolve(this.state);
    }
    if (this.state.status !== 'available' && this.state.status !== 'error') {
      return Promise.resolve(this.state);
    }

    const cfg = this.opts.config;
    const manifest = this.manifest;
    const asset = this.selectedAsset(manifest);
    const abort = new AbortController();
    this.downloadAbort = abort;

    this.emit({
      status: 'downloading',
      version: manifest.version,
      tag: manifest.tag,
      pct: 0,
      downloadedBytes: 0,
      totalBytes: asset.size,
      hasNotes: this.hasNotes(manifest),
    });

    const run = (async (): Promise<UpdaterState> => {
      try {
        // Re-check cache before hitting the network.
        const cached = await this.opts.adapters.verifyCachedFile(asset.name, {
          size: asset.size,
          sha256: asset.sha256,
        });
        if (abort.signal.aborted || this.disposed) return this.state;
        if (cached.ok) {
          this.readyFileName = asset.name;
          return this.emit({
            status: 'ready',
            version: manifest.version,
            tag: manifest.tag,
            releasedAt: manifest.releasedAt,
            fileName: asset.name,
            hasNotes: this.hasNotes(manifest),
          });
        }

        const url = buildAssetUrl(cfg.repo, manifest.tag, asset.name, cfg.feedBaseUrl);
        let lastPct = 0;
        await this.opts.adapters.downloadAsset({
          url,
          fileName: asset.name,
          expectedSize: asset.size,
          expectedSha256: asset.sha256,
          signal: abort.signal,
          onProgress: (downloadedBytes, totalBytes) => {
            if (abort.signal.aborted || this.disposed) return;
            const pct = totalBytes > 0 ? Math.min(100, Math.floor((downloadedBytes / totalBytes) * 100)) : 0;
            if (pct !== lastPct || downloadedBytes === totalBytes) {
              lastPct = pct;
              this.emit({
                status: 'downloading',
                version: manifest.version,
                tag: manifest.tag,
                pct,
                downloadedBytes,
                totalBytes,
                hasNotes: this.hasNotes(manifest),
              });
            }
          },
        });

        if (abort.signal.aborted || this.disposed) return this.state;

        // Final containment + lstat + sha256 verification after rename.
        const verified = await this.opts.adapters.verifyCachedFile(asset.name, {
          size: asset.size,
          sha256: asset.sha256,
        });
        if (!verified.ok) {
          throw new UpdaterNetworkError('verify', `downloaded file verification failed: ${verified.reason}`);
        }

        this.readyFileName = asset.name;
        return this.emit({
          status: 'ready',
          version: manifest.version,
          tag: manifest.tag,
          releasedAt: manifest.releasedAt,
          fileName: asset.name,
          hasNotes: this.hasNotes(manifest),
        });
      } catch (err) {
        if (abort.signal.aborted || this.disposed) {
          return this.state;
        }
        const { code, message } = classifyError(err);
        this.opts.adapters.log?.(`updater: download failed (${code}): ${message}`);
        return this.emit({
          status: 'error',
          code,
          message,
          canOpenReleases: true,
          version: manifest.version,
          tag: manifest.tag,
          hasNotes: this.hasNotes(manifest),
        });
      } finally {
        if (this.downloadAbort === abort) this.downloadAbort = null;
        this.downloadPromise = null;
      }
    })();

    this.downloadPromise = run;
    return run;
  }

  /** Cancel an in-flight download (returns to `available`) or check (returns to `idle`). */
  cancel(): UpdaterState {
    if (this.disposed || !this.opts.config.enabled) return this.state;
    if (this.downloadAbort) {
      this.downloadAbort.abort();
      this.downloadAbort = null;
      this.downloadPromise = null;
      if (this.manifest) {
        return this.emit(this.availableState(this.manifest));
      }
      return this.emit({ status: 'idle' });
    }
    if (this.checkAbort) {
      this.checkAbort.abort();
      this.checkAbort = null;
      this.checkPromise = null;
      if (this.manifest) {
        return this.emit(this.availableState(this.manifest));
      }
      return this.emit({ status: 'idle' });
    }
    return this.state;
  }

  /**
   * Installed copy: re-verify the downloaded NSIS installer and spawn it under a single-flight lock.
   * On spawn failure: release the lock, move to error state, keep the app running.
   */
  async apply(): Promise<UpdaterState> {
    if (this.disposed || !this.opts.config.enabled) return this.state;
    if (this.opts.installKind !== 'installed') return this.state;
    if (this.applying) return this.state;
    if (this.state.status !== 'ready' || !this.manifest || !this.readyFileName) {
      return this.state;
    }

    const manifest = this.manifest;
    const asset = this.selectedAsset(manifest);
    this.applying = true;
    try {
      const check = await this.opts.adapters.verifyCachedFile(this.readyFileName, {
        size: asset.size,
        sha256: asset.sha256,
      });
      if (!check.ok) {
        this.readyFileName = null;
        return this.emit({
          status: 'error',
          code: 'verify',
          message: `installer verification failed: ${check.reason}`,
          canOpenReleases: true,
          version: manifest.version,
          tag: manifest.tag,
          hasNotes: this.hasNotes(manifest),
        });
      }
      await this.opts.adapters.spawnInstaller(check.filePath);
      return this.state;
    } catch (err) {
      const msg = (err as Error)?.message || String(err);
      this.opts.adapters.log?.(`updater: apply failed: ${msg}`);
      return this.emit({
        status: 'error',
        code: 'apply',
        message: msg,
        canOpenReleases: true,
        version: manifest.version,
        tag: manifest.tag,
        hasNotes: this.hasNotes(manifest),
      });
    } finally {
      this.applying = false;
    }
  }

  /**
   * Portable copy: re-verify the downloaded zip and reveal it in Explorer (`showItemInFolder`).
   */
  async reveal(): Promise<UpdaterState> {
    if (this.disposed || !this.opts.config.enabled) return this.state;
    if (this.opts.installKind !== 'portable') return this.state;
    if (this.state.status !== 'ready' || !this.manifest || !this.readyFileName) {
      return this.state;
    }

    const manifest = this.manifest;
    const asset = this.selectedAsset(manifest);
    const check = await this.opts.adapters.verifyCachedFile(this.readyFileName, {
      size: asset.size,
      sha256: asset.sha256,
    });
    if (!check.ok) {
      this.readyFileName = null;
      return this.emit({
        status: 'error',
        code: 'verify',
        message: `archive verification failed: ${check.reason}`,
        canOpenReleases: true,
        version: manifest.version,
        tag: manifest.tag,
        hasNotes: this.hasNotes(manifest),
      });
    }
    try {
      await this.opts.adapters.revealInFolder(check.filePath);
    } catch (err) {
      const msg = (err as Error)?.message || String(err);
      this.opts.adapters.log?.(`updater: reveal failed: ${msg}`);
      return this.emit({
        status: 'error',
        code: 'io',
        message: msg,
        canOpenReleases: true,
        version: manifest.version,
        tag: manifest.tag,
        hasNotes: this.hasNotes(manifest),
      });
    }
    return this.state;
  }

  /** Open the validated release notes URL (or the pinned GitHub releases page). */
  async openNotes(): Promise<void> {
    if (this.disposed || !this.opts.config.enabled) return;
    const url =
      this.manifest?.notesUrl ??
      buildReleasesPageUrl(this.opts.config.repo, this.manifest?.tag) ??
      buildReleasesPageUrl(this.opts.config.repo);
    if (!url) return;
    await this.opts.adapters.openExternal(url);
  }

  /** Abort all in-flight operations on shutdown (`before-quit`). */
  dispose(): void {
    this.disposed = true;
    this.checkAbort?.abort();
    this.checkAbort = null;
    this.downloadAbort?.abort();
    this.downloadAbort = null;
    this.listeners.clear();
  }
}
