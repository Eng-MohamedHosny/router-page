import { stripBrackets } from '../scope-policy';

export interface Authority {
  host: string; // brackets stripped
  port: number;
}

/** Parses `host:port` / `[v6]:port` (CONNECT authority) -> null when malformed. */
export function parseAuthority(input: string, defaultPort?: number): Authority | null {
  let host: string;
  let portStr: string | undefined;
  if (input.startsWith('[')) {
    const end = input.indexOf(']');
    if (end < 0) return null;
    host = input.slice(1, end);
    const rest = input.slice(end + 1);
    if (rest) {
      if (!rest.startsWith(':')) return null;
      portStr = rest.slice(1);
    }
  } else {
    const i = input.lastIndexOf(':');
    if (i >= 0) {
      host = input.slice(0, i);
      portStr = input.slice(i + 1);
    } else host = input;
  }
  host = stripBrackets(host);
  if (!host || /[\s/\\@?#]/.test(host)) return null;
  let port = defaultPort;
  if (portStr !== undefined && portStr !== '') {
    if (!/^\d{1,5}$/.test(portStr)) return null;
    port = Number(portStr);
  }
  if (port === undefined || port < 1 || port > 65535) return null;
  return { host, port };
}
