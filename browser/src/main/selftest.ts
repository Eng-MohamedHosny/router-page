/**
 * Self-test log (docs/platform-plan.md section 6): a small plain-text file written on every launch,
 * next to the app (fallback: userData) so that someone testing on an old PC can just send it back.
 * It holds versions and measurements only: no URLs, no cookies, no credentials; private IPv4
 * addresses are masked to their /24 (192.168.1.x).
 */
import fs from 'node:fs';
import path from 'node:path';
import type { InstallKind } from '../shared/contract';
import { isDirWritable } from './paths';

export const SELFTEST_FILE = 'RouterPage-selftest.log';

export interface LogPathInput {
  /** explicit file (ROUTERPAGE_SELFTEST_LOG) */
  override?: string;
  isPackaged: boolean;
  /** Installed copies write to userData to keep the installation folder clean. */
  installKind?: InstallKind;
  exeDir: string;
  userDataDir: string;
  isWritable?: (dir: string) => boolean;
}

/**
 * Portable packaged: next to the exe, if that folder is writable, else userData.
 * Installed packaged & unpackaged dev runs: userData (keeps the install folder clean
 * and avoids writing into node_modules/electron).
 */
export function resolveSelfTestLogPath(i: LogPathInput): string {
  if (i.override) return i.override;
  const writable = i.isWritable ?? isDirWritable;
  if (i.isPackaged && i.installKind !== 'installed' && writable(i.exeDir)) return path.join(i.exeDir, SELFTEST_FILE);
  return path.join(i.userDataDir, 'selftest.log');
}

export interface MetricLike {
  pid: number;
  type: string;
  name?: string;
  sandboxed?: boolean;
  memory: { workingSetSize: number; privateBytes?: number };
}

export interface MetricsSummary {
  processes: number;
  workingSetMB: number;
  privateMB: number;
  rows: string[];
}

const mb = (kb: number) => Math.round((kb / 1024) * 10) / 10;

/** app.getAppMetrics() reports kilobytes. */
export function summarizeMetrics(metrics: readonly MetricLike[]): MetricsSummary {
  let ws = 0;
  let priv = 0;
  const rows = metrics.map((m) => {
    ws += m.memory.workingSetSize;
    priv += m.memory.privateBytes ?? 0;
    const label = m.name ? `${m.type}:${m.name}` : m.type;
    return `${label} pid=${m.pid} ws=${mb(m.memory.workingSetSize)}MB private=${mb(m.memory.privateBytes ?? 0)}MB sandboxed=${m.sandboxed ?? 'n/a'}`;
  });
  return { processes: metrics.length, workingSetMB: mb(ws), privateMB: mb(priv), rows };
}

/** 192.168.1.250 -> 192.168.1.x ; everything else is left alone (names are not secrets, public IPs never get here). */
export function maskHost(host: string): string {
  return host.replace(/^(\d{1,3}\.\d{1,3}\.\d{1,3})\.\d{1,3}$/, '$1.x');
}

export class SelfTestLog {
  constructor(readonly file: string) {
    try {
      fs.mkdirSync(path.dirname(file), { recursive: true });
      if (fs.existsSync(file)) fs.renameSync(file, `${file}.prev`);
    } catch {
      /* a log must never stop the app */
    }
  }

  /** `key: value` line with an elapsed-ms stamp. */
  add(key: string, value: unknown): void {
    const v = typeof value === 'string' ? value : JSON.stringify(value);
    this.raw(`[+${Math.round(process.uptime() * 1000)}ms] ${key}: ${v}`);
  }

  raw(line: string): void {
    try {
      fs.appendFileSync(this.file, line + '\n');
    } catch {
      /* ignore */
    }
  }
}
