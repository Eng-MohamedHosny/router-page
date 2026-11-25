import net from 'node:net';
import { PROXY_USERNAME } from '../../src/main/proxy/state.ts';

export function basicAuth(secret: string): string {
  return 'Basic ' + Buffer.from(`${PROXY_USERNAME}:${secret}`).toString('base64');
}

export interface ConnectResult {
  status: number;
  headers: Record<string, string>;
  socket: net.Socket;
  /** bytes received after the response head */
  rest: Buffer;
}

/** Issues `CONNECT authority` to the proxy and returns the parsed response head + the live socket. */
export function proxyConnect(port: number, authority: string, proxyAuth?: string): Promise<ConnectResult> {
  return new Promise((resolve, reject) => {
    const socket = net.connect(port, '127.0.0.1');
    let buf = Buffer.alloc(0);
    socket.once('error', reject);
    const onData = (c: Buffer) => {
      buf = Buffer.concat([buf, c]);
      const end = buf.indexOf('\r\n\r\n');
      if (end < 0) return;
      socket.removeListener('data', onData);
      const lines = buf.subarray(0, end).toString('latin1').split('\r\n');
      const status = Number(/^HTTP\/1\.[01] (\d+)/.exec(lines[0]!)?.[1]);
      const headers: Record<string, string> = {};
      for (const l of lines.slice(1)) {
        const i = l.indexOf(':');
        if (i > 0) headers[l.slice(0, i).toLowerCase()] = l.slice(i + 1).trim();
      }
      socket.pause();
      resolve({ status, headers, socket, rest: buf.subarray(end + 4) });
    };
    socket.on('data', onData);
    socket.write(
      `CONNECT ${authority} HTTP/1.1\r\nHost: ${authority}\r\n` +
        (proxyAuth ? `Proxy-Authorization: ${proxyAuth}\r\n` : '') +
        '\r\n',
    );
  });
}

export interface ForwardResult {
  status: number;
  /** raw header pairs as received (multi-value preserved) */
  rawHeaders: string[];
  body: Buffer;
}

/** Sends an absolute-form request through the proxy and reads the close-delimited response. */
export function proxyForward(
  port: number,
  absoluteUrl: string,
  opts: { method?: string; headers?: string[]; proxyAuth?: string; body?: Buffer } = {},
): Promise<ForwardResult> {
  return new Promise((resolve, reject) => {
    let host = 'localhost';
    try {
      host = new URL(absoluteUrl).host;
    } catch {
      /* relative target: sent as-is to test non-absolute-form handling */
    }
    const socket = net.connect(port, '127.0.0.1');
    const chunks: Buffer[] = [];
    socket.on('error', reject);
    socket.on('data', (c: Buffer) => chunks.push(c));
    socket.on('close', () => {
      const all = Buffer.concat(chunks);
      const end = all.indexOf('\r\n\r\n');
      const lines = all.subarray(0, end).toString('latin1').split('\r\n');
      const status = Number(/^HTTP\/1\.[01] (\d+)/.exec(lines[0]!)?.[1]);
      const rawHeaders: string[] = [];
      for (const l of lines.slice(1)) {
        const i = l.indexOf(':');
        if (i > 0) rawHeaders.push(l.slice(0, i), l.slice(i + 1).trim());
      }
      let body: Buffer = all.subarray(end + 4);
      if (rawHeaders.some((h, i) => i % 2 === 0 && h.toLowerCase() === 'transfer-encoding')) body = dechunk(body);
      resolve({ status, rawHeaders, body });
    });
    const extra = opts.headers ?? [];
    let head = `${opts.method ?? 'GET'} ${absoluteUrl} HTTP/1.1\r\nHost: ${host}\r\nConnection: close\r\n`;
    if (opts.proxyAuth) head += `Proxy-Authorization: ${opts.proxyAuth}\r\n`;
    for (let i = 0; i < extra.length; i += 2) head += `${extra[i]}: ${extra[i + 1]}\r\n`;
    if (opts.body) head += `Content-Length: ${opts.body.length}\r\n`;
    socket.write(head + '\r\n');
    if (opts.body) socket.write(opts.body);
  });
}

export function dechunk(buf: Buffer): Buffer {
  const out: Buffer[] = [];
  let p = 0;
  while (p < buf.length) {
    const eol = buf.indexOf('\r\n', p);
    if (eol < 0) break;
    const size = parseInt(buf.subarray(p, eol).toString('latin1'), 16);
    if (!size) break;
    out.push(buf.subarray(eol + 2, eol + 2 + size));
    p = eol + 2 + size + 2;
  }
  return Buffer.concat(out);
}

export function header(r: ForwardResult, name: string): string[] {
  const out: string[] = [];
  for (let i = 0; i < r.rawHeaders.length; i += 2) {
    if (r.rawHeaders[i]!.toLowerCase() === name.toLowerCase()) out.push(r.rawHeaders[i + 1]!);
  }
  return out;
}
