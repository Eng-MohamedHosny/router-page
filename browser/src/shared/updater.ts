/**
 * Shared auto-updater types used by both the main process and the UI renderers.
 * Pure types only — zero runtime code, zero Electron imports.
 */

export type UpdaterErrorCode =
  | 'network'
  | 'tls'
  | 'verify'
  | 'download'
  | 'io'
  | 'apply'
  | 'unknown';

export type UpdaterState =
  | {
      status: 'disabled';
      reason: 'no-repo' | 'no-keys' | 'unconfigured';
    }
  | {
      status: 'idle';
      /** ISO timestamp of the last completed check, if any. */
      checkedAt?: string;
    }
  | {
      status: 'checking';
    }
  | {
      status: 'available';
      version: string;
      tag: string;
      releasedAt: string;
      size: number;
      hasNotes: boolean;
    }
  | {
      status: 'downloading';
      version: string;
      tag: string;
      /** Integer 0..100 */
      pct: number;
      downloadedBytes: number;
      totalBytes: number;
      hasNotes: boolean;
    }
  | {
      status: 'ready';
      version: string;
      tag: string;
      releasedAt: string;
      fileName: string;
      hasNotes: boolean;
    }
  | {
      status: 'error';
      code: UpdaterErrorCode;
      message: string;
      /** True when the user can open the GitHub releases page to download manually. */
      canOpenReleases: boolean;
      version?: string;
      tag?: string;
      hasNotes?: boolean;
    };

/** Format a compact, non-sensitive summary string for selftest.log and Copy report. */
export function formatUpdaterDiagnostics(state: UpdaterState): string {
  switch (state.status) {
    case 'disabled':
      return `disabled (${state.reason})`;
    case 'idle':
      return state.checkedAt ? `idle (last check ${state.checkedAt})` : 'idle';
    case 'checking':
      return 'checking';
    case 'available':
      return `available ${state.version}`;
    case 'downloading':
      return `downloading ${state.version} (${state.pct}%)`;
    case 'ready':
      return `ready ${state.version}`;
    case 'error':
      return `error (${state.code})`;
  }
}
