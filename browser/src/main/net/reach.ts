/**
 * TCP reachability of a router (is anything listening on 443 / 80?). Only ever called with an
 * address that scope-policy already classified as private (or loopback in test mode).
 */
import net from 'node:net';

export interface Ports {
  https: number;
  http: number;
}

export const DEFAULT_PORTS: Ports = { https: 443, http: 80 };

/**
 * Test mode only: ROUTERPAGE_TEST_PORTS="127.0.0.1=https:5001,http:5002;127.0.0.2=https:5003,http:5004"
 * maps the default ports of a loopback address to the mock router's ephemeral ones.
 */
export function parseTestPorts(value: string | undefined): Map<string, Ports> {
  const out = new Map<string, Ports>();
  for (const entry of (value ?? '').split(';')) {
    const [ip, list] = entry.split('=');
    if (!ip || !list) continue;
    const ports = { ...DEFAULT_PORTS };
    for (const part of list.split(',')) {
      const [name, num] = part.split(':');
      if ((name === 'https' || name === 'http') && Number(num) > 0) ports[name] = Number(num);
    }
    out.set(ip.trim(), ports);
  }
  return out;
}

export interface PortResult {
  port: number;
  ok: boolean;
  /** Node error code, or 'ETIMEDOUT' */
  code?: string;
  ms: number;
}

export type Connect = (options: { host: string; port: number }) => net.Socket;

export function tcpProbe(ip: string, port: number, timeoutMs: number, connect: Connect = net.connect): Promise<PortResult> {
  const started = Date.now();
  return new Promise((resolve) => {
    let done = false;
    let socket: net.Socket | undefined;
    const finish = (ok: boolean, code?: string) => {
      if (done) return;
      done = true;
      clearTimeout(timer);
      socket?.destroy();
      resolve({ port, ok, ms: Date.now() - started, ...(code ? { code } : {}) });
    };
    const timer = setTimeout(() => finish(false, 'ETIMEDOUT'), timeoutMs);
    try {
      socket = connect({ host: ip, port });
      socket.once('connect', () => finish(true));
      socket.on('error', (e: NodeJS.ErrnoException) => finish(false, e.code ?? 'ERROR'));
    } catch (e) {
      finish(false, (e as NodeJS.ErrnoException).code ?? 'ERROR');
    }
  });
}

export interface Reach {
  /** ports that accepted a connection */
  open: number[];
  results: PortResult[];
  /** round trip of the first successful connect */
  ms?: number;
}

/**
 * Probes the ports in parallel. Once one answers, the others get `graceMs` more before they are
 * written off (a router that drops packets to 443 must not stall an http-only open).
 */
export function reach(
  ip: string,
  ports: readonly number[],
  opts: { timeoutMs?: number; graceMs?: number; connect?: Connect } = {},
): Promise<Reach> {
  const timeoutMs = opts.timeoutMs ?? 5000;
  const unique = [...new Set(ports)];
  return new Promise((resolve) => {
    const results: PortResult[] = [];
    let grace: ReturnType<typeof setTimeout> | undefined;
    let settled = false;
    const finish = () => {
      if (settled) return;
      settled = true;
      clearTimeout(grace);
      const ok = results.filter((r) => r.ok);
      resolve({
        open: unique.filter((p) => ok.some((r) => r.port === p)),
        results: [...results],
        ...(ok.length ? { ms: ok[0]!.ms } : {}),
      });
    };
    if (!unique.length) return finish();
    for (const port of unique) {
      void tcpProbe(ip, port, timeoutMs, opts.connect).then((r) => {
        if (settled) return;
        results.push(r);
        if (results.length === unique.length) return finish();
        if (r.ok && !grace) grace = setTimeout(finish, opts.graceMs ?? 700);
      });
    }
  });
}

export type UnreachableCode = 'timeout' | 'refused' | 'unreachable';

export function unreachableCode(results: readonly PortResult[]): UnreachableCode {
  const codes = results.map((r) => r.code);
  if (codes.some((c) => c === 'EHOSTUNREACH' || c === 'ENETUNREACH' || c === 'ENETDOWN' || c === 'EADDRNOTAVAIL')) return 'unreachable';
  if (codes.includes('ECONNREFUSED') && !codes.includes('ETIMEDOUT')) return 'refused';
  return 'timeout';
}
