/**
 * The plain-HTTP forward against routers that frame their responses wrongly (field report: ZTE H168N,
 * ERR_CONTENT_LENGTH_MISMATCH). A raw TCP server on 127.0.0.1 plays the router byte for byte; the client
 * is Node's own HTTP parser, which (like Chromium) reports a body that was not framed to its end.
 */
import { describe, it, expect, beforeAll, afterAll } from 'vitest';
import http from 'node:http';
import net from 'node:net';
import { CertAuthority } from '../../src/main/ca.ts';
import { createProxyState, type ProxyState } from '../../src/main/proxy/state.ts';
import { startProxy, type RunningProxy } from '../../src/main/proxy/server.ts';
import { DiagnosticsStore } from '../../src/main/diagnostics.ts';
import { basicAuth } from '../helpers/proxy-client.ts';

const head = (lines: string[]) => `${lines.join('\r\n')}\r\n\r\n`;
const A = 'a'.repeat(200);
const BIG = 'z'.repeat(3 * 1024 * 1024);

/** path -> what the router writes before it closes the connection */
const ROUTES: Record<string, string> = {
  '/short': head(['HTTP/1.1 200 OK', 'Content-Type: text/html', 'Content-Length: 1000']) + A,
  '/short-big': head(['HTTP/1.1 200 OK', 'Content-Length: 4000000']) + BIG,
  '/long': head(['HTTP/1.1 200 OK', 'Content-Length: 100']) + A,
  '/exact': head(['HTTP/1.1 200 OK', 'Content-Length: 200', 'Set-Cookie: a=1', 'Set-Cookie: b=2']) + A,
  '/chunked': head(['HTTP/1.1 200 OK', 'Transfer-Encoding: chunked']) + 'c8\r\n' + A + '\r\n0\r\n\r\n',
  '/chunked-cut': head(['HTTP/1.1 200 OK', 'Transfer-Encoding: chunked']) + 'c8\r\n' + A + '\r\n',
  '/close-delimited': head(['HTTP/1.0 200 OK']) + A,
  '/head': head(['HTTP/1.1 200 OK', 'Content-Length: 1234']),
  '/not-modified': head(['HTTP/1.1 304 Not Modified', 'Content-Length: 1234']),
  '/moved-short': head(['HTTP/1.1 302 Found', 'Location: /exact', 'Content-Length: 50']),
  '/nothing-of-it': head(['HTTP/1.1 200 OK', 'Content-Length: 1000']),
  '/empty': '',
  '/garbage': 'this is not http\r\n\r\n',
};

let router: net.Server;
let routerPort = 0;
let proxy: RunningProxy;
let state: ProxyState;
const diagnostics = new DiagnosticsStore();
const logs: string[] = [];

beforeAll(async () => {
  router = net.createServer((socket) => {
    socket.on('error', () => {});
    socket.once('data', (request: Buffer) => {
      const path = request.toString('latin1').split(' ')[1]!;
      socket.end(ROUTES[path] ?? '');
    });
  });
  await new Promise<void>((resolve) => router.listen(0, '127.0.0.1', resolve));
  routerPort = (router.address() as net.AddressInfo).port;
  state = createProxyState(await CertAuthority.create(), true);
  proxy = await startProxy(state, { diagnostics, log: (m) => logs.push(m) });
});
afterAll(async () => {
  await proxy.close();
  router.close();
});

interface Got {
  status: number;
  headers: http.IncomingHttpHeaders;
  body: string;
  /** false: the response broke off (what Chromium reports as a net error) */
  complete: boolean;
}

function get(path: string, method = 'GET'): Promise<Got> {
  return new Promise((resolve, reject) => {
    const url = `http://127.0.0.1:${routerPort}${path}`;
    const req = http.request(
      { host: '127.0.0.1', port: proxy.port, method, path: url, agent: false, headers: { 'Proxy-Authorization': basicAuth(state.secret) } },
      (res) => {
        const chunks: Buffer[] = [];
        res.on('data', (c: Buffer) => chunks.push(c));
        res.on('error', () => {});
        res.on('close', () =>
          resolve({ status: res.statusCode!, headers: res.headers, body: Buffer.concat(chunks).toString('latin1'), complete: res.complete }),
        );
      },
    );
    req.on('error', reject);
    req.end();
  });
}

describe('lenient plain-HTTP forward', () => {
  it('ends a body shorter than its Content-Length cleanly and notes it', async () => {
    const r = await get('/short');
    expect(r).toMatchObject({ status: 200, body: A, complete: true });
    expect(r.headers['content-length']).toBeUndefined();
    expect(logs.join('\n')).toContain('short body: expected 1000 got 200');
    expect(diagnostics.get('127.0.0.1', routerPort)!.note).toBe('short body: expected 1000 got 200');
    // a note, not a failure: an `error` here would be read as a TLS failure by the error screen
    expect(diagnostics.get('127.0.0.1', routerPort)!.error).toBeUndefined();
  });

  it('loses nothing of a large short body', async () => {
    const r = await get('/short-big');
    expect(r.complete).toBe(true);
    expect(r.body.length).toBe(BIG.length);
  });

  it('cuts a body longer than its Content-Length at that length, without crashing', async () => {
    const r = await get('/long');
    expect(r).toMatchObject({ status: 200, body: 'a'.repeat(100), complete: true });
    expect((await get('/exact')).body).toBe(A); // the proxy is still there
  });

  it('passes correct responses through byte-identical (Content-Length, chunked, close-delimited)', async () => {
    for (const path of ['/exact', '/chunked', '/close-delimited']) {
      const before = logs.length;
      const r = await get(path);
      expect(r, path).toMatchObject({ status: 200, body: A, complete: true });
      expect(logs.slice(before).join('\n'), path).not.toContain('short body');
    }
    expect((await get('/exact')).headers['set-cookie']).toEqual(['a=1', 'b=2']);
  });

  it('ends a cut-off chunked body cleanly', async () => {
    expect(await get('/chunked-cut')).toMatchObject({ status: 200, body: A, complete: true });
    expect(logs.join('\n')).toContain('short body: expected more got 200');
  });

  it('HEAD and 304 keep their Content-Length and no body', async () => {
    const h = await get('/head', 'HEAD');
    expect(h).toMatchObject({ status: 200, body: '', complete: true });
    expect(h.headers['content-length']).toBe('1234');
    const m = await get('/not-modified');
    expect(m).toMatchObject({ status: 304, body: '', complete: true });
    expect(m.headers['content-length']).toBe('1234');
  });

  it('keeps a redirect whose declared body never comes', async () => {
    const r = await get('/moved-short');
    expect(r).toMatchObject({ status: 302, body: '', complete: true });
    expect(r.headers.location).toBe('/exact');
  });

  it('drops a 200 that brought nothing of its body: an error, not a blank page', async () => {
    await expect(get('/nothing-of-it')).rejects.toThrow();
  });

  it('says bad-upstream-response when the router answers nothing usable', async () => {
    for (const path of ['/empty', '/garbage']) {
      const r = await get(path);
      expect(r.status, path).toBe(502);
      expect(r.headers['x-routerpage-reason'], path).toBe('bad-upstream-response');
    }
    expect(diagnostics.get('127.0.0.1', routerPort)!.note).toContain('broken response');
  });

  it('still says upstream-error when nothing listens', async () => {
    const spare = net.createServer();
    await new Promise<void>((resolve) => spare.listen(0, '127.0.0.1', resolve));
    const port = (spare.address() as net.AddressInfo).port;
    await new Promise((resolve) => spare.close(resolve));
    const saved = routerPort;
    routerPort = port;
    try {
      expect((await get('/')).headers['x-routerpage-reason']).toBe('upstream-error');
    } finally {
      routerPort = saved;
    }
  });
});
