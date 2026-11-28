/**
 * In-memory record of what the proxy learned about each upstream host, shown in the
 * toolbar diagnostics readout. Contains no credentials or cookies (the proxy never
 * parses the tunnelled HTTP).
 */
import { EventEmitter } from 'node:events';
import type { UpstreamInfo, RungAttempt } from './tls-ladder';
import { normalizeHost } from './scope-policy';

export interface HostDiagnostics {
  host: string;
  port: number;
  ip?: string;
  rung?: number;
  protocol?: string;
  cipher?: string;
  certProblems: string[];
  authorizationError?: string;
  peerSubject?: string;
  peerValidTo?: string;
  /** SHA-256 (hex) of the upstream certificate of the latest connection */
  certSha256?: string;
  /** duration of the successful handshake */
  handshakeMs?: number;
  attempts: RungAttempt[];
  error?: string;
  /** the last oddity of a router that was still reached (short or broken response); not a failure */
  note?: string;
  /** How the most recent connection was carried. */
  mode: 'tls-mitm' | 'raw-tunnel' | 'http-forward' | 'public-tunnel' | 'blocked';
  updatedAt: number;
}

export class DiagnosticsStore extends EventEmitter {
  private readonly entries = new Map<string, HostDiagnostics>();

  private key(host: string, port: number): string {
    return `${normalizeHost(host)}:${port}`;
  }

  get(host: string, port: number): HostDiagnostics | undefined {
    return this.entries.get(this.key(host, port));
  }

  /** Looks up by URL authority, using the scheme's default port. */
  getForUrl(url: string): HostDiagnostics | undefined {
    try {
      const u = new URL(url);
      const port = Number(u.port || (u.protocol === 'https:' ? 443 : 80));
      return this.get(u.hostname, port);
    } catch {
      return undefined;
    }
  }

  all(): HostDiagnostics[] {
    return [...this.entries.values()];
  }

  recordUpstream(host: string, port: number, ip: string, info: UpstreamInfo): void {
    this.put({
      host: normalizeHost(host),
      port,
      ip,
      rung: info.rung,
      protocol: info.protocol,
      cipher: info.cipher,
      certProblems: info.peer?.problems ?? [],
      authorizationError: info.authorizationError,
      peerSubject: info.peer?.subject,
      peerValidTo: info.peer?.validTo,
      certSha256: info.certSha256,
      handshakeMs: [...info.attempts].reverse().find((a) => a.ok)?.ms,
      attempts: info.attempts,
      mode: 'tls-mitm',
      updatedAt: Date.now(),
    });
  }

  recordFailure(host: string, port: number, ip: string | undefined, error: string, attempts: RungAttempt[] = []): void {
    this.put({
      host: normalizeHost(host),
      port,
      ip,
      certProblems: [],
      attempts,
      error,
      mode: 'tls-mitm',
      updatedAt: Date.now(),
    });
  }

  recordMode(host: string, port: number, ip: string | undefined, mode: HostDiagnostics['mode'], error?: string): void {
    const prev = this.get(host, port);
    this.put({
      ...(prev && prev.mode === mode ? prev : { certProblems: [], attempts: [] }),
      host: normalizeHost(host),
      port,
      ip,
      mode,
      error,
      updatedAt: Date.now(),
    });
  }

  recordNote(host: string, port: number, note: string): void {
    const prev = this.get(host, port);
    if (prev) this.put({ ...prev, note, updatedAt: Date.now() });
  }

  private put(entry: HostDiagnostics): void {
    this.entries.set(this.key(entry.host, entry.port), entry);
    this.emit('update', entry);
  }
}
