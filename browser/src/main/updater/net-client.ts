/**
 * Electron `net.request` transport for the auto-updater (docs/auto-update-design.md §3, §4).
 *
 * Uses `net.request({ session, redirect: 'manual', useSessionCookies: false })` so it works identically
 * on Electron 22 (Legacy / Node 16 / Win7) and Electron 42 (Modern).
 * - Validates initial URL and every redirect hop with `validateUpdateUrl` / `validateRedirectHop` (max 5 hops).
 * - Requires HTTP 200 on the final response.
 * - Enforces per-chunk byte caps: 64 KB for envelopes, min(200 MiB, expectedSize) for assets.
 * - Enforces timeouts: 15 s manifest, 30 s stall, 10 min total download.
 * - Streams assets to `<updatesDir>/<name>.part` with incremental SHA-256, fsync, close, and atomic rename.
 */
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { net, type ClientRequest, type IncomingMessage, type Session } from 'electron';
import { isPathStrictlyInside, isSafeAssetFileName } from './paths';
import { UpdaterNetworkError, type DownloadRequest } from './state-machine';
import {
  MAX_REDIRECT_HOPS,
  validateRedirectHop,
  validateUpdateUrl,
  type UpdateUrlPolicyOptions,
} from './url-policy';
import { MAX_ASSET_BYTES, MAX_ENVELOPE_BYTES } from './verify';

export const MANIFEST_TIMEOUT_MS = 15_000;
export const DOWNLOAD_STALL_TIMEOUT_MS = 30_000;
export const DOWNLOAD_TOTAL_TIMEOUT_MS = 10 * 60 * 1000;

export interface UpdaterNetClientOptions {
  readonly session: Session;
  readonly urlPolicy: UpdateUrlPolicyOptions;
  readonly updatesDir: string;
  readonly log?: (msg: string) => void;
}

function classifyNetError(err: unknown): UpdaterNetworkError {
  if (err instanceof UpdaterNetworkError) return err;
  const msg = (err as Error)?.message || String(err);
  if (/ERR_CERT|ERR_SSL|ERR_TLS|CERTIFICATE|SSL_PROTOCOL/i.test(msg)) {
    return new UpdaterNetworkError('tls', msg);
  }
  const code = (err as NodeJS.ErrnoException | undefined)?.code;
  if (code && ['ENOSPC', 'EACCES', 'EPERM', 'EROFS', 'EBUSY', 'EIO'].includes(code)) {
    return new UpdaterNetworkError('io', msg);
  }
  return new UpdaterNetworkError('network', msg);
}

function firstHeader(headers: Record<string, string | string[]>, name: string): string | undefined {
  const lower = name.toLowerCase();
  for (const [k, v] of Object.entries(headers)) {
    if (k.toLowerCase() === lower) {
      return Array.isArray(v) ? v[0] : v;
    }
  }
  return undefined;
}

type HopOutcome<T> =
  | { kind: 'redirect'; nextUrl: string }
  | { kind: 'done'; value: T };

/**
 * Execute one HTTP GET hop using `net.request` with `redirect: 'manual'`.
 * If a redirect is returned (via Electron's `'redirect'` event OR a 3xx response), validates the
 * target with `validateRedirectHop` and returns `{ kind: 'redirect', nextUrl }`.
 */
function runSingleHop<T>(params: {
  url: string;
  hopCount: number;
  session: Session;
  urlPolicy: UpdateUrlPolicyOptions;
  signal: AbortSignal;
  stallTimeoutMs: number;
  totalDeadlineMs: number;
  handleResponse: (res: IncomingMessage, req: ClientRequest, resetStall: () => void) => Promise<T>;
}): Promise<HopOutcome<T>> {
  const { url, hopCount, session, urlPolicy, signal, stallTimeoutMs, totalDeadlineMs, handleResponse } = params;

  const initialCheck = validateUpdateUrl(url, urlPolicy);
  if (!initialCheck.ok) {
    return Promise.reject(new UpdaterNetworkError('network', `blocked update URL: ${initialCheck.reason}`));
  }

  return new Promise<HopOutcome<T>>((resolve, reject) => {
    if (signal.aborted) {
      return reject(new UpdaterNetworkError('network', 'request aborted'));
    }

    let settled = false;
    let redirected = false;
    let stallTimer: ReturnType<typeof setTimeout> | undefined;
    let totalTimer: ReturnType<typeof setTimeout> | undefined;

    const req = net.request({
      method: 'GET',
      url: initialCheck.url.toString(),
      session,
      redirect: 'manual',
      useSessionCookies: false,
    });

    const cleanup = () => {
      if (stallTimer) clearTimeout(stallTimer);
      if (totalTimer) clearTimeout(totalTimer);
      stallTimer = undefined;
      totalTimer = undefined;
      signal.removeEventListener('abort', onAbort);
    };

    const fail = (err: unknown) => {
      if (settled) return;
      settled = true;
      cleanup();
      try {
        req.abort();
      } catch {
        /* ignore */
      }
      reject(classifyNetError(err));
    };

    const succeed = (out: HopOutcome<T>) => {
      if (settled) return;
      settled = true;
      cleanup();
      resolve(out);
    };

    const resetStall = () => {
      if (stallTimer) clearTimeout(stallTimer);
      stallTimer = setTimeout(() => {
        fail(new UpdaterNetworkError('network', 'update request stalled'));
      }, stallTimeoutMs);
      stallTimer.unref?.();
    };

    const remainingTotal = Math.max(1, totalDeadlineMs - Date.now());
    totalTimer = setTimeout(() => {
      fail(new UpdaterNetworkError('network', 'update request timed out'));
    }, remainingTotal);
    totalTimer.unref?.();
    resetStall();

    const onAbort = () => fail(new UpdaterNetworkError('network', 'request aborted'));
    signal.addEventListener('abort', onAbort, { once: true });

    const handleRedirect = (location: string) => {
      if (settled) return;
      const nextHop = hopCount + 1;
      const check = validateRedirectHop(initialCheck.url.toString(), location, nextHop, urlPolicy);
      if (!check.ok) {
        fail(new UpdaterNetworkError('network', `redirect blocked: ${check.reason}`));
        return;
      }
      redirected = true;
      try {
        req.abort();
      } catch {
        /* ignore */
      }
      succeed({ kind: 'redirect', nextUrl: check.url.toString() });
    };

    req.on('redirect', (_statusCode, _method, redirectUrl) => {
      handleRedirect(redirectUrl);
    });

    req.on('response', (res) => {
      if (settled) return;
      resetStall();
      const status = res.statusCode;
      if (status >= 300 && status < 400) {
        const loc = firstHeader(res.headers as Record<string, string | string[]>, 'location');
        if (!loc) {
          fail(new UpdaterNetworkError('network', `HTTP ${status} redirect without Location header`));
          return;
        }
        handleRedirect(loc);
        return;
      }
      if (status !== 200) {
        fail(new UpdaterNetworkError('network', `unexpected HTTP status ${status}`));
        return;
      }
      handleResponse(res, req, resetStall).then(
        (value) => succeed({ kind: 'done', value }),
        (err) => fail(err),
      );
    });

    req.on('error', (err) => {
      if (redirected) return;
      fail(err);
    });

    req.on('abort', () => {
      if (redirected) return;
      fail(new UpdaterNetworkError('network', 'request aborted'));
    });

    req.end();
  });
}

async function followRedirects<T>(params: {
  url: string;
  session: Session;
  urlPolicy: UpdateUrlPolicyOptions;
  signal: AbortSignal;
  stallTimeoutMs: number;
  totalTimeoutMs: number;
  handleResponse: (res: IncomingMessage, req: ClientRequest, resetStall: () => void) => Promise<T>;
}): Promise<T> {
  const totalDeadlineMs = Date.now() + params.totalTimeoutMs;
  let currentUrl = params.url;
  for (let hop = 0; hop <= MAX_REDIRECT_HOPS; hop++) {
    const out = await runSingleHop({
      url: currentUrl,
      hopCount: hop,
      session: params.session,
      urlPolicy: params.urlPolicy,
      signal: params.signal,
      stallTimeoutMs: params.stallTimeoutMs,
      totalDeadlineMs,
      handleResponse: params.handleResponse,
    });
    if (out.kind === 'done') return out.value;
    currentUrl = out.nextUrl;
  }
  throw new UpdaterNetworkError('network', 'redirect blocked: too-many-redirects');
}

export function createUpdaterNetClient(opts: UpdaterNetClientOptions) {
  /** Fetch the signed envelope with a hard 64 KB per-chunk byte cap and 15 s timeout. */
  async function fetchEnvelope(url: string, signal: AbortSignal): Promise<Buffer> {
    return followRedirects<Buffer>({
      url,
      session: opts.session,
      urlPolicy: opts.urlPolicy,
      signal,
      stallTimeoutMs: MANIFEST_TIMEOUT_MS,
      totalTimeoutMs: MANIFEST_TIMEOUT_MS,
      handleResponse: (res, req, resetStall) =>
        new Promise<Buffer>((resolve, reject) => {
          const chunks: Buffer[] = [];
          let total = 0;
          let failed = false;

          res.on('data', (chunk) => {
            if (failed) return;
            resetStall();
            const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
            total += buf.byteLength;
            if (total > MAX_ENVELOPE_BYTES) {
              failed = true;
              try {
                req.abort();
              } catch {
                /* ignore */
              }
              reject(new UpdaterNetworkError('verify', 'envelope exceeded 64 KB limit'));
              return;
            }
            chunks.push(buf);
          });

          res.on('error', (err) => {
            if (!failed) {
              failed = true;
              reject(classifyNetError(err));
            }
          });

          res.on('end', () => {
            if (!failed) resolve(Buffer.concat(chunks, total));
          });
        }),
    });
  }

  /**
   * Stream-download an asset to `<updatesDir>/<name>.part`, enforcing per-chunk byte caps,
   * computing SHA-256 incrementally, fsyncing, closing, and atomically renaming on exact match.
   * Any failure deletes `.part`.
   */
  async function downloadAsset(reqInfo: DownloadRequest): Promise<string> {
    if (!isSafeAssetFileName(reqInfo.fileName)) {
      throw new UpdaterNetworkError('verify', 'unsafe asset file name');
    }
    const maxBytes = Math.min(MAX_ASSET_BYTES, reqInfo.expectedSize);
    if (!Number.isInteger(maxBytes) || maxBytes < 1) {
      throw new UpdaterNetworkError('verify', 'invalid expected asset size');
    }

    await fs.promises.mkdir(opts.updatesDir, { recursive: true });
    const dirStat = await fs.promises.lstat(opts.updatesDir);
    if (dirStat.isSymbolicLink() || !dirStat.isDirectory()) {
      throw new UpdaterNetworkError('io', 'updates directory is not a real directory');
    }

    const partPath = path.join(opts.updatesDir, `${reqInfo.fileName}.part`);
    const finalPath = path.join(opts.updatesDir, reqInfo.fileName);
    if (!isPathStrictlyInside(opts.updatesDir, partPath) || !isPathStrictlyInside(opts.updatesDir, finalPath)) {
      throw new UpdaterNetworkError('verify', 'download path escapes updates directory');
    }

    const removePart = async () => {
      try {
        await fs.promises.unlink(partPath);
      } catch {
        /* ignore ENOENT or cleanup error */
      }
    };

    await removePart();

    let fh: fs.promises.FileHandle | null = null;
    try {
      fh = await fs.promises.open(partPath, 'wx', 0o600);
      const handle = fh;

      await followRedirects<void>({
        url: reqInfo.url,
        session: opts.session,
        urlPolicy: opts.urlPolicy,
        signal: reqInfo.signal,
        stallTimeoutMs: DOWNLOAD_STALL_TIMEOUT_MS,
        totalTimeoutMs: DOWNLOAD_TOTAL_TIMEOUT_MS,
        handleResponse: (res, req, resetStall) =>
          new Promise<void>((resolve, reject) => {
            const hash = crypto.createHash('sha256');
            let downloaded = 0;
            let writeChain = Promise.resolve();
            let settled = false;

            const abortWith = (err: unknown) => {
              if (settled) return;
              settled = true;
              try {
                req.abort();
              } catch {
                /* ignore */
              }
              reject(classifyNetError(err));
            };

            res.on('data', (chunk) => {
              if (settled) return;
              resetStall();
              const buf = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
              downloaded += buf.byteLength;
              if (downloaded > maxBytes) {
                abortWith(new UpdaterNetworkError('download', 'download exceeded expected byte cap'));
                return;
              }
              hash.update(buf);
              const bytesSoFar = downloaded;
              // Pause while writing so memory usage stays bounded even on slow disks (Win7).
              const stream = res as unknown as { pause?: () => void; resume?: () => void };
              stream.pause?.();
              writeChain = writeChain.then(async () => {
                if (settled) return;
                await handle.write(buf, 0, buf.byteLength);
                reqInfo.onProgress(bytesSoFar, reqInfo.expectedSize);
                stream.resume?.();
              });
              writeChain.catch(abortWith);
            });

            res.on('error', abortWith);

            res.on('end', () => {
              writeChain
                .then(() => {
                  if (settled) return;
                  if (downloaded !== reqInfo.expectedSize) {
                    abortWith(
                      new UpdaterNetworkError(
                        'download',
                        `download size mismatch: got ${downloaded}, expected ${reqInfo.expectedSize}`,
                      ),
                    );
                    return;
                  }
                  const digest = hash.digest('hex');
                  if (digest !== reqInfo.expectedSha256) {
                    abortWith(new UpdaterNetworkError('verify', 'download SHA-256 mismatch'));
                    return;
                  }
                  settled = true;
                  resolve();
                })
                .catch(abortWith);
            });
          }),
      });

      await fh.sync();
      await fh.close();
      fh = null;

      // Remove any stale final file (if present and unverified) before atomic rename.
      try {
        const st = await fs.promises.lstat(finalPath);
        if (st.isSymbolicLink() || st.isFile()) {
          await fs.promises.unlink(finalPath);
        }
      } catch {
        /* ENOENT is normal */
      }

      await fs.promises.rename(partPath, finalPath);
      return finalPath;
    } catch (err) {
      if (fh) {
        try {
          await fh.close();
        } catch {
          /* ignore */
        }
        fh = null;
      }
      await removePart();
      throw classifyNetError(err);
    }
  }

  return { fetchEnvelope, downloadAsset };
}
